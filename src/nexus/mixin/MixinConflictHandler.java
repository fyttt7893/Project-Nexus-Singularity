package nexus.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import nexus.conflict.ConflictResolver;
import nexus.core.NexusLogger;

/**
 * R1-10 Mixin 冲突调和器 + 用户接管面（第四层防线，接在 MixinConflictGuard 检测之后）。
 *
 * <p>数据来源（零 sponge 内部类硬依赖）：全部取自 MixinConflictGuard 的注册表
 * （collect/parseMixinClass 产出的 MixinConfig：target -> 方法织入面
 * method -&gt; 织入种类集合，由 mixin 类字节码 @Mixin/@Inject/... 注解经 ASM 提取，
 * 不触碰 org.spongepowered.* 运行时类；若未来必须读取 sponge 活跃状态，统一走
 * 反射 + 容错，绝不 import 内部类）。方法签名键说明：注册表可得的最强签名键是
 * 目标方法名（描述符在 mixin 注解 method 选择器里通常缺省，Guard 已归一化为名），
 * "同目标类 + 同注入方法签名集合" 即按此键求交。
 *
 * <p>调和策略（用户可经 -Dnexus.mixin.conflict=&lt;auto|strict|user&gt; 接管，默认 auto）：
 * <ul>
 *   <li><b>strict</b>：存在真冲突（同目标同方法排他织入跨 mod，或类级不透明共存）
 *       时直接抛 {@link MixinConflictException}——清晰列出冲突双方、目标类与方法，
 *       启动显式失败（用户主动选择 fail-fast）。</li>
 *   <li><b>auto</b>（默认）：降级保留首个 + 日志。仲裁序 = nexus 内建 mixin（modId
 *       命名空间 nexus/nexus-* 或配置 nexus.mixins.json / nexus-presence.mixins.json）
 *       绝对优先于第三方 &gt; sponge priority 高者优先 &gt; 矩阵登记序。败方经
 *       ConflictResolver.disableMixin 持久化禁用（下次启动自动退出当事方集合），
 *       每条仲裁一行 RESULT 日志（grep 面）。</li>
 *   <li><b>user</b>：本层不做自动决策——列出冲突并移交 ConflictResolver 既有
 *       交互/持久化/菜单通道（-Dnexus.menu 控制台询问 / NexusMenu / F3 GUI）。</li>
 * </ul>
 *
 * <p>冲突判定语义与 Guard.analyze 对齐：
 *  - 排他织入（overwrite/redirect/modify 家族）同目标同方法跨 mod（≥2 个 mod）
 *    = 真冲突（sponge 语义下无法共存）；仅可链式织入（@Inject/@Accessor/@Invoker/
 *    @WrapOperation）= 共存，不仲裁；
 *  - 任一当事配置对该目标无方法级数据（不透明）= 保守类级冲突（不能证明安全即仲裁）；
 *  - 已被持久化禁用的配置不作为当事方（幂等：auto 仲裁后的败方下次自动退出）。
 *
 * <p>接线（本文件与 MixinConflictGuard 同属 R1-10，Guard.analyze 末尾调用
 * reconcile；NexusKernel 无需改动即可生效）。当前会话内"败方配置真正跳过织入"
 * 需 MixinSupport/NexusMixinService 的配置插件钩子配合——见 progress/round_1_agent_10.md
 * 的 REQUESTS（SA-1.1 领地）。
 */
public final class MixinConflictHandler {

    /** 调和策略。 */
    public enum Policy {
        /** 默认：降级保留首个（内建优先）+ 日志，宿主绝不因冲突崩溃。 */
        AUTO,
        /** 用户接管（fail-fast）：冲突直接抛清晰错误，列出双方与目标。 */
        STRICT,
        /** 用户接管（交互）：列出冲突，决策走 ConflictResolver 交互/菜单通道。 */
        USER
    }

    /** strict 模式下的冲突错误（消息含冲突双方、目标类与方法 + 接管提示）。 */
    public static final class MixinConflictException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public MixinConflictException(String message) {
            super(message);
        }
    }

    /** 冲突当事方（一个 mod 的代表配置；已含仲裁所需全部信息）。 */
    public static final class Party {
        public final String modId;
        public final String configName;
        public final int priority;
        /** 是否 nexus 内建（仲裁绝对优先）。 */
        public final boolean nexusBuiltin;
        /** 该当事方在冲突点上的排他织入种类（类级不透明冲突时为空）。 */
        public final Set<String> weaveKinds;

        Party(String modId, String configName, int priority,
                boolean nexusBuiltin, Set<String> weaveKinds) {
            this.modId = modId;
            this.configName = configName;
            this.priority = priority;
            this.nexusBuiltin = nexusBuiltin;
            this.weaveKinds = Collections.unmodifiableSet(new TreeSet<>(weaveKinds));
        }

        @Override
        public String toString() {
            return modId + " (config=" + configName + ", priority=" + priority
                    + ", weaves=" + weaveKinds + (nexusBuiltin ? ", NEXUS-BUILTIN" : "") + ")";
        }
    }

    /** 单条冲突：同目标类 + 同注入方法（"*" = 类级不透明，保守仲裁）。parties 已按仲裁序排列。 */
    public static final class Collision {
        public final String targetClass;
        public final String method;
        public final boolean opaque;
        public final List<Party> parties;

        Collision(String targetClass, String method, boolean opaque, List<Party> parties) {
            this.targetClass = targetClass;
            this.method = method;
            this.opaque = opaque;
            this.parties = Collections.unmodifiableList(new ArrayList<>(parties));
        }

        @Override
        public String toString() {
            return "target=" + targetClass + (opaque ? " (class-level, opaque)" : " method=" + method)
                    + " parties=" + parties;
        }
    }

    /** 仲裁序：内建绝对优先 &gt; priority 高者优先；完全同秩按登记序（稳定排序保留）。 */
    private static final Comparator<Party> ARBITRATION_ORDER =
            Comparator.comparingInt((Party p) -> p.nexusBuiltin ? 0 : 1)
                    .thenComparing(p -> -p.priority);

    /** 内建判定前缀（modId 命名空间 nexus / nexus-星号 / nexusloader；配置 nexus.mixins.json 类）。 */
    private static final String[] DEFAULT_BUILTIN_PREFIXES = { "nexus", "nexusloader" };

    private static final List<Collision> LAST_COLLISIONS =
            Collections.synchronizedList(new ArrayList<>());
    private static final List<String> ARBITRATIONS =
            Collections.synchronizedList(new ArrayList<>());
    /** 未知策略值只告警一次（避免每次 policy() 刷屏）。 */
    private static final Set<String> WARNED_BAD_POLICY = ConcurrentHashMap.newKeySet();

    private MixinConflictHandler() {
    }

    /**
     * 当前策略：-Dnexus.mixin.conflict=auto|strict|user（默认 auto；缺省/空/未知值
     * 回退 auto 并告警一次）。每次调用实时解析——测试与运行期改属性即时生效。
     */
    public static Policy policy() {
        String raw = System.getProperty("nexus.mixin.conflict");
        String v = raw == null ? "auto" : raw.trim().toLowerCase(Locale.ROOT);
        switch (v) {
            case "auto":
                return Policy.AUTO;
            case "strict":
                return Policy.STRICT;
            case "user":
                return Policy.USER;
            default:
                if (WARNED_BAD_POLICY.add(v)) {
                    NexusLogger.warn("MixinConflictHandler: unknown -Dnexus.mixin.conflict='"
                            + raw + "' (expected auto|strict|user) -> defaulting to auto");
                }
                return Policy.AUTO;
        }
    }

    /**
     * nexus 内建判定（内建 mixin 仲裁绝对优先于第三方）：
     *  - modId == 前缀 或 modId 以前缀+"-" 开头（命名空间语义，如 nexus-gui）；
     *  - 配置名以前缀+"." 或前缀+"-" 开头（nexus.mixins.json / nexus-presence.mixins.json）。
     * 用户接管：-Dnexus.mixin.builtinPrefixes=a,b,c 显式前缀清单替换内建判定
     * （清空即全部按第三方处理）。
     */
    public static boolean isNexusBuiltin(String modId, String configName) {
        String[] prefixes = DEFAULT_BUILTIN_PREFIXES;
        String override = System.getProperty("nexus.mixin.builtinPrefixes");
        if (override != null && !override.trim().isEmpty()) {
            List<String> parsed = new ArrayList<>();
            for (String p : override.split(",")) {
                String s = p.trim().toLowerCase(Locale.ROOT);
                if (!s.isEmpty()) {
                    parsed.add(s);
                }
            }
            if (!parsed.isEmpty()) {
                prefixes = parsed.toArray(new String[0]);
            }
        }
        String m = modId == null ? "" : modId.trim().toLowerCase(Locale.ROOT);
        String c = configName == null ? "" : configName.trim().toLowerCase(Locale.ROOT);
        for (String p : prefixes) {
            if (m.equals(p) || m.startsWith(p + "-")) {
                return true;
            }
            if (c.startsWith(p + ".") || c.startsWith(p + "-")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 冲突清单构建（同目标类 + 同注入方法签名集合）：
     * 遍历 Guard 矩阵（矩阵键即目标类；methodWeaves 键为目标类上被织入方法名，
     * 即注册表可得的注入点签名键），排除已禁用配置、同 mod 多配置不算跨方冲突。
     * 返回的每个 Collision 的 parties 已按仲裁序排列（首位即 auto 策略保留方）。
     * 幂等：auto 仲裁败方禁用后，下次 detectCollisions 不再包含其当事方。
     */
    public static List<Collision> detectCollisions() {
        List<Collision> out = new ArrayList<>();
        Map<String, List<MixinConflictGuard.MixinConfig>> matrix = MixinConflictGuard.matrixSnapshot();
        for (Map.Entry<String, List<MixinConflictGuard.MixinConfig>> e : matrix.entrySet()) {
            String target = e.getKey();
            Map<String, List<MixinConflictGuard.MixinConfig>> byMod = new LinkedHashMap<>();
            for (MixinConflictGuard.MixinConfig c : e.getValue()) {
                if (MixinConflictGuard.isDisabled(c.modId, c.configName)) {
                    continue;
                }
                byMod.computeIfAbsent(c.modId, k -> new ArrayList<>()).add(c);
            }
            if (byMod.size() < 2) {
                continue; // 同一 mod 的多配置不算跨组件冲突
            }
            // 方法级排他碰撞扫描（语义与 Guard.scanWeaves 一致）
            Map<String, Map<String, Set<String>>> exclusive = new TreeMap<>();
            boolean opaque = false;
            for (Map.Entry<String, List<MixinConflictGuard.MixinConfig>> me : byMod.entrySet()) {
                for (MixinConflictGuard.MixinConfig c : me.getValue()) {
                    Map<String, Set<String>> weaves = c.methodWeaves.get(target);
                    if (weaves == null) {
                        opaque = true; // 该配置对此目标无方法级数据（不透明）
                        continue;
                    }
                    for (Map.Entry<String, Set<String>> w : weaves.entrySet()) {
                        for (String kind : w.getValue()) {
                            if (MixinConflictGuard.isChainableWeave(kind)) {
                                continue; // 可链式织入：多份处理器顺序注入，共存
                            }
                            exclusive.computeIfAbsent(w.getKey(), k -> new TreeMap<>())
                                    .computeIfAbsent(me.getKey(), k -> new TreeSet<>()).add(kind);
                        }
                    }
                }
            }
            boolean methodCollision = false;
            for (Map.Entry<String, Map<String, Set<String>>> em : exclusive.entrySet()) {
                Map<String, Set<String>> modKinds = em.getValue();
                if (modKinds.size() < 2) {
                    continue; // 排他织入只此一方：无冲突
                }
                List<Party> parties = new ArrayList<>();
                for (Map.Entry<String, Set<String>> mk : modKinds.entrySet()) {
                    parties.add(partyOf(mk.getKey(), byMod.get(mk.getKey()), target,
                            em.getKey(), mk.getValue()));
                }
                parties.sort(ARBITRATION_ORDER); // 稳定排序：同秩保持登记序
                out.add(new Collision(target, em.getKey(), false, parties));
                methodCollision = true;
            }
            if (opaque && !methodCollision) {
                // 与 Guard.analyze 的保守仲裁一致：不透明共存（不能证明安全）按类级冲突
                List<Party> parties = new ArrayList<>();
                for (Map.Entry<String, List<MixinConflictGuard.MixinConfig>> me : byMod.entrySet()) {
                    parties.add(partyOf(me.getKey(), me.getValue(), target, null, Set.of()));
                }
                parties.sort(ARBITRATION_ORDER);
                out.add(new Collision(target, "*", true, parties));
            }
        }
        return out;
    }

    /** 选 mod 的代表配置：优先携带该目标/该方法织入数据的配置，兜底登记序第一个。 */
    private static Party partyOf(String modId, List<MixinConflictGuard.MixinConfig> configs,
            String target, String method, Set<String> kinds) {
        MixinConflictGuard.MixinConfig rep = null;
        for (MixinConflictGuard.MixinConfig c : configs) {
            Map<String, Set<String>> weaves = c.methodWeaves.get(target);
            if (weaves != null && method != null && weaves.containsKey(method)) {
                rep = c;
                break;
            }
            if (rep == null) {
                rep = c;
            }
        }
        if (rep == null) {
            rep = configs.get(0);
        }
        return new Party(modId, rep.configName, rep.priority,
                isNexusBuiltin(modId, rep.configName), kinds);
    }

    /**
     * 调和入口（由 MixinConflictGuard.analyze 末尾调用；guardConflicts 为 Guard
     * 检出的目标级冲突清单，仅用于日志对照，不参与决策）。
     * <ul>
     *   <li>strict：真冲突存在即抛 {@link MixinConflictException}（消息列出冲突
     *       双方与目标；全部明细先行落 nexus-loader.log）；</li>
     *   <li>auto：按仲裁序保留首方，败方 ConflictResolver.disableMixin 持久化禁用
     *       + 每条一行 RESULT 日志（绝不崩溃宿主）；</li>
     *   <li>user：列出冲突，移交 ConflictResolver 交互/持久化/菜单通道。</li>
     * </ul>
     * 幂等：败方禁用后自动退出后续 detectCollisions 的当事方集合。
     */
    public static synchronized List<Collision> reconcile(
            List<ConflictResolver.Conflict> guardConflicts) {
        List<Collision> collisions = detectCollisions();
        LAST_COLLISIONS.clear();
        LAST_COLLISIONS.addAll(collisions);
        Policy p = policy();
        if (collisions.isEmpty()) {
            if (guardConflicts != null && !guardConflicts.isEmpty()) {
                NexusLogger.result("MIXIN-RECONCILE(" + p.name().toLowerCase() + "): 0 "
                        + "target+method collisions (" + guardConflicts.size()
                        + " guard conflict(s) left to ConflictResolver flow)");
            }
            return collisions;
        }
        switch (p) {
            case STRICT: {
                for (Collision c : collisions) {
                    NexusLogger.error("MIXIN-RECONCILE(strict): " + c
                            + " -> boot will abort (fail-fast by user policy)", null);
                }
                throw new MixinConflictException(formatStrict(collisions));
            }
            case USER: {
                for (Collision c : collisions) {
                    NexusLogger.warn("MIXIN-RECONCILE(user): " + c
                            + " -> awaiting user decision (console -Dnexus.menu / NexusMenu"
                            + " / F3 GUI / persisted config/nexus-conflicts.json)");
                }
                break;
            }
            case AUTO:
            default: {
                for (Collision c : collisions) {
                    Party winner = c.parties.get(0);
                    StringBuilder dropped = new StringBuilder();
                    for (int i = 1; i < c.parties.size(); i++) {
                        Party loser = c.parties.get(i);
                        ConflictResolver.disableMixin(loser.modId, loser.configName);
                        if (dropped.length() > 0) {
                            dropped.append(", ");
                        }
                        dropped.append(loser.modId).append("::").append(loser.configName);
                    }
                    String why = winner.nexusBuiltin
                            ? "nexus built-in precedence"
                            : "highest priority (" + winner.priority + ", registration order)";
                    String rec = "target=" + c.targetClass
                            + (c.opaque ? " (class-level)" : " method=" + c.method)
                            + " keep=" + winner.modId + "::" + winner.configName
                            + " [" + why + "] drop=[" + dropped + "]";
                    ARBITRATIONS.add(rec);
                    NexusLogger.result("MIXIN-RECONCILE(auto): " + rec);
                }
                MixinConflictGuard.refreshDisabled();
                NexusLogger.result("MIXIN-RECONCILE(auto): " + collisions.size()
                        + " collision(s) arbitrated; losers persisted-disabled"
                        + " (config/nexus-conflicts.json), re-excluded next boot");
                break;
            }
        }
        return collisions;
    }

    /** strict 错误消息：逐条列出冲突双方与目标 + 接管提示。 */
    private static String formatStrict(List<Collision> collisions) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("NEXUS mixin conflict under strict policy (-Dnexus.mixin.conflict=strict): ")
                .append(collisions.size()).append(" collision(s):\n");
        int i = 1;
        for (Collision c : collisions) {
            sb.append("  [").append(i++).append("] target=").append(c.targetClass);
            if (c.opaque) {
                sb.append(" (class-level co-tenancy, opaque config)");
            } else {
                sb.append(" method=").append(c.method);
            }
            sb.append('\n');
            for (Party p : c.parties) {
                sb.append("      - ").append(p).append('\n');
            }
        }
        sb.append("  takeover: -Dnexus.mixin.conflict=auto keeps the highest-priority party ")
                .append("(nexus built-in first) and disables the rest; ")
                .append("-Dnexus.mixin.conflict=user defers to the interactive/menu decision flow.");
        return sb.toString();
    }

    /** 最近一次 reconcile 检出的冲突清单（报告/自检面）。 */
    public static List<Collision> lastCollisions() {
        synchronized (LAST_COLLISIONS) {
            return new ArrayList<>(LAST_COLLISIONS);
        }
    }

    /** auto 模式已作出的仲裁记录（报告/自检面）。 */
    public static List<String> arbitrations() {
        synchronized (ARBITRATIONS) {
            return new ArrayList<>(ARBITRATIONS);
        }
    }

    /** 报告序列化。 */
    public static Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("policy", policy().name());
        List<Collision> collisions = lastCollisions();
        m.put("collisions", collisions.size());
        List<String> detail = new ArrayList<>();
        for (int i = 0; i < collisions.size() && i < 20; i++) {
            detail.add(collisions.get(i).toString());
        }
        m.put("collisionDetail", detail);
        m.put("arbitrations", arbitrations());
        return m;
    }
}
