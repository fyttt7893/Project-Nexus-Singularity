package nexus.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 *       命名空间 nexus/nexus-* 或配置 nexus.mixins.json / nexus-presence.mixins.json 等
 *       内核分片白名单 MixinConflictGuard.KERNEL_MIXIN_CONFIGS——R5-10 起内核分片
 *       更是不参与仲裁、永不被禁用）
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
 * reconcile；NexusKernel 无需改动即可生效）。R2-10 会话内执行面：auto 败方
 * 经 disableMixin 同步落持久化后，本会话内即时可查（Guard.isDisabled /
 * isDisabledConfig / 本类 sessionLosers）。R3-10 织入侧落地：MixinSupport.addConfig
 * 已在 Mixins.addConfiguration 之前消费 Guard.isRegistrationBlocked（被禁配置
 * 跳过注册 + MIXIN-SKIP 日志）；决策记录带 decidedBy 标签（builtin|priority|
 * order|user，arbitrationRecords()）；本类另提供 removeDecisionByFingerprint
 * （重装清理精细面，Guard.pruneStaleDisables 已接入目标级陈旧决策物理删除）。
 * R4-9 消账：① 第三方配置注册统一走 MixinSupport.registerThirdPartyConfig
 * （→ addConfig 门禁，接线点 EntrypointInvoker.preloadMixinPlugins）；② 本类
 * removeDecisionByFingerprint 换 ConflictResolver 公开 removeDecision 直调
 * （反射桥退役）；③ auto 仲裁败方落盘改 3 参 disableMixin 携
 * {@link #DECIDED_BY_RECONCILE_AUTO} 标签（与菜单 user-menu 区分，
 * Guard.pruneStaleDisables 双标签识别面预兼容）。
 *
 * <p><b>R5-10 内核分片红线（SA-1.10 冲突处置加固）</b>：<b>内核 title 分片是 GUI
 * 红线面，禁用 = 菜单消失</b>——内核分片（nexus.mixins.json / nexus-title-*.mixins.json /
 * nexus-server-obf.mixins.json / nexus-presence.mixins.json，{@link MixinConflictGuard#isKernelShard}）
 * 在本层：① 永不为仲裁当事方（{@link #detectCollisions} 排除；Guard.register 亦已把
 * 第三方同名声明排除出矩阵——以内核为准）；② auto 仲裁永不对其落 disableMixin
 * （败方若为内核名则拒绝禁用 + 一行 {@code [MIXIN-GUARD]}）；③ {@link #isNexusBuiltin}
 * 对内核分片名恒 true。另：败方落盘 disableMixin 全程容错（持久化面任何异常只告警、
 * 绝不令 reconcile 崩溃宿主；决策文件损坏的读取侧回退在 Guard.safePersistedSnapshot）。</p>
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

    /**
     * R3-10 决策记录（含 decidedBy 标签域：builtin|priority|order|user）。
     * auto 仲裁一条一记（keep=胜方、drop=败方）；user 策略移交一条一记
     * （keep=null——决策权在用户通道，本层不裁定）。
     */
    public static final class Arbitration {
        /** 冲突目标类。 */
        public final String targetClass;
        /** 冲突方法（"*" = 类级不透明）。 */
        public final String method;
        /** 类级不透明冲突。 */
        public final boolean opaque;
        /** 胜方 modId::configName；user 移交记录为 null（未裁定）。 */
        public final String keep;
        /** decidedBy 标签：builtin（内建优先序）/ priority（priority 高者）/ order（平秩登记序）/ user（用户通道）。 */
        public final String decidedBy;
        /** auto 仲裁败方（modId::configName）；user 移交为空。 */
        public final List<String> drop;
        public final long decidedAt;

        Arbitration(String targetClass, String method, boolean opaque, String keep,
                String decidedBy, List<String> drop, long decidedAt) {
            this.targetClass = targetClass;
            this.method = method;
            this.opaque = opaque;
            this.keep = keep;
            this.decidedBy = decidedBy;
            this.drop = Collections.unmodifiableList(new ArrayList<>(drop));
            this.decidedAt = decidedAt;
        }

        @Override
        public String toString() {
            return "target=" + targetClass + (opaque ? " (class-level)" : " method=" + method)
                    + " keep=" + (keep == null ? "<user-pending>" : keep)
                    + " decidedBy=" + decidedBy
                    + (drop.isEmpty() ? "" : " drop=" + drop);
        }
    }

    /** 内建判定前缀（modId 命名空间 nexus / nexus-星号 / nexusloader；配置 nexus.mixins.json 类）。 */
    private static final String[] DEFAULT_BUILTIN_PREFIXES = { "nexus", "nexusloader" };

    /**
     * R4-9：auto 仲裁败方落盘来源标签（经 R3-2 的 3 参
     * {@code ConflictResolver.disableMixin(String, String, String)} 写入）。
     * 与菜单/GUI 手禁（"user-menu"）区分：Guard.pruneStaleDisables 的配置级键
     * 识别面（.json 后缀 + 双标签）预兼容。标签域与结构化仲裁记录的 decidedBy
     * （builtin|priority|order|user，仲裁维度）分属两层——本标签是持久化条目的
     * 来源层（reconcile-auto vs user-menu），两层经 selfTest rb 场景交叉断言
     * 一致性；ConflictResolver 重载对 null/空标签回退 "user-menu"。
     */
    public static final String DECIDED_BY_RECONCILE_AUTO = "reconcile-auto";

    private static final List<Collision> LAST_COLLISIONS =
            Collections.synchronizedList(new ArrayList<>());
    private static final List<String> ARBITRATIONS =
            Collections.synchronizedList(new ArrayList<>());
    /** 未知策略值只告警一次（避免每次 policy() 刷屏）。 */
    private static final Set<String> WARNED_BAD_POLICY = ConcurrentHashMap.newKeySet();
    /**
     * R2-10 会话内执行面：本会话 auto 仲裁败方（modId::configName，跨多次
     * reconcile 累积）。仅是记账面；实时生效判定以
     * {@link MixinConflictGuard#isDisabled}（含菜单 enable 后回滚）为准。
     */
    private static final Set<String> SESSION_DISABLED = ConcurrentHashMap.newKeySet();

    /**
     * R3-10 结构化决策记录（含 decidedBy 标签；auto 仲裁 + user 移交，时间序）。
     * 与 ARBITRATIONS 字串面分账：字串面仅收 auto 仲裁行（d 场景「零仲裁增量」
     * 语义不变），结构面额外收 user 移交记录（decidedBy=user，keep=null）。
     */
    private static final List<Arbitration> ARBITRATION_RECORDS =
            Collections.synchronizedList(new ArrayList<>());
    /** R3-10：removeDecisionByFingerprint 累计物理删除条数（报告面）。 */
    private static volatile int fingerprintRemovals;

    private MixinConflictHandler() {
    }

    /**
     * 当前策略：-Dnexus.mixin.conflict=auto|strict|user（默认 auto；缺省/空/未知值
     * 回退 auto 并告警一次）。每次调用实时解析（无类初始化缓存）——调和/报告
     * /自检各决策点现场读取，测试与运行期改属性即时生效（R2-10 读取时机契约）。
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
        // R5-10：内核分片配置名恒为内建（内核 title 分片是 GUI 红线面，禁用 = 菜单消失；
        // 内核分片不参与仲裁，此判定为语义兜底——用户 -Dnexus.mixin.builtinPrefixes
        // 覆盖亦不能把内核分片降为第三方）。
        if (MixinConflictGuard.isKernelShard(configName)) {
            return true;
        }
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
                if (MixinConflictGuard.isKernelShard(c.configName)) {
                    // R5-10：内核分片永不为仲裁当事方（内核 title 分片是 GUI 红线面，
                    // 禁用 = 菜单消失；Guard.register 已排除第三方同名声明，此处为跨层兜底）
                    continue;
                }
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
            // R2-10 读取时机可观测：零冲突也不沉默——每次调和单行输出生效策略
            // 与来源（default / explicit；非法值在 policy() 内回退 auto + 单次告警）。
            NexusLogger.result("MIXIN-RECONCILE(" + p.name().toLowerCase(Locale.ROOT) + ", "
                    + policySource() + "): 0 target+method collisions"
                    + (guardConflicts == null || guardConflicts.isEmpty() ? ""
                            : " (" + guardConflicts.size()
                                    + " guard conflict(s) left to ConflictResolver flow)"));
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
                    // R3-10 决策记录：移交面一条一记（decidedBy=user、keep=null——
                    // 决策权在用户通道，本层不裁定；不计入 ARBITRATIONS 字串面，
                    // d 场景「零仲裁增量」语义不变）
                    ARBITRATION_RECORDS.add(new Arbitration(c.targetClass, c.method,
                            c.opaque, null, "user", List.of(), System.currentTimeMillis()));
                }
                break;
            }
            case AUTO:
            default: {
                for (Collision c : collisions) {
                    Party winner = c.parties.get(0);
                    Party runnerUp = c.parties.size() > 1 ? c.parties.get(1) : null;
                    String decidedBy = deriveDecidedBy(winner, runnerUp);
                    StringBuilder dropped = new StringBuilder();
                    List<String> droppedList = new ArrayList<>();
                    for (int i = 1; i < c.parties.size(); i++) {
                        Party loser = c.parties.get(i);
                        // R5-10 红线：内核分片永不被仲裁禁用（内核 title 分片是 GUI 红线面，
                        // 禁用 = 菜单消失）。detectCollisions 已排除内核名为当事方，此处为
                        // 最后一道兜底——败方若为内核分片名，拒绝落盘 + 一行 [MIXIN-GUARD]。
                        if (MixinConflictGuard.isKernelShard(loser.configName)) {
                            NexusLogger.warn("[MIXIN-GUARD] refusing to disable kernel shard '"
                                    + loser.configName + "' of '" + loser.modId + "' (auto"
                                    + " arbitration loser on target=" + c.targetClass
                                    + ") -> kernel shard stays enabled (kernel title shard is"
                                    + " the GUI red line: disabling it = menu gone)");
                            continue;
                        }
                        // R4-9：3 参重载落 reconcile-auto 标签（与菜单 user-menu 区分；
                        // 历史条目由 Guard.pruneStaleDisables 的 .json 后缀识别面兼容）
                        // R5-10：落盘全程容错——持久化面任何异常只告警，reconcile 绝不崩溃宿主
                        try {
                            ConflictResolver.disableMixin(loser.modId, loser.configName,
                                    DECIDED_BY_RECONCILE_AUTO);
                        } catch (Throwable t) {
                            NexusLogger.warn("MixinConflictHandler: disableMixin(" + loser.modId
                                    + ", " + loser.configName + ") failed: " + t
                                    + " (loser NOT persisted-disabled; it stays a conflict"
                                    + " party next boot and the menu/GUI channel remains"
                                    + " available)");
                        }
                        SESSION_DISABLED.add(loser.modId + "::" + loser.configName);
                        if (dropped.length() > 0) {
                            dropped.append(", ");
                        }
                        dropped.append(loser.modId).append("::").append(loser.configName);
                        droppedList.add(loser.modId + "::" + loser.configName);
                    }
                    String why = winner.nexusBuiltin
                            ? "nexus built-in precedence"
                            : "highest priority (" + winner.priority + ", registration order)";
                    String rec = "target=" + c.targetClass
                            + (c.opaque ? " (class-level)" : " method=" + c.method)
                            + " keep=" + winner.modId + "::" + winner.configName
                            + " [" + why + "] drop=[" + dropped + "]"
                            + " decidedBy=" + decidedBy;
                    ARBITRATIONS.add(rec);
                    ARBITRATION_RECORDS.add(new Arbitration(c.targetClass, c.method, c.opaque,
                            winner.modId + "::" + winner.configName, decidedBy, droppedList,
                            System.currentTimeMillis()));
                    NexusLogger.result("MIXIN-RECONCILE(auto): " + rec);
                }
                MixinConflictGuard.refreshDisabled();
                NexusLogger.result("MIXIN-RECONCILE(auto): " + collisions.size()
                        + " collision(s) arbitrated; losers persisted-disabled"
                        + " (config/nexus-conflicts.json), re-excluded next boot;"
                        + " in-session skip: consult MixinConflictGuard.isDisabled"
                        + " / isDisabledConfig / sessionLosers()");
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

    /** R3-10：结构化决策记录（含 decidedBy；auto 仲裁 + user 移交，时间序，副本）。 */
    public static List<Arbitration> arbitrationRecords() {
        synchronized (ARBITRATION_RECORDS) {
            return new ArrayList<>(ARBITRATION_RECORDS);
        }
    }

    /** 最近一条指定目标类的决策记录（selfTest 断言用；decidedBy 过滤可空；无则 null）。 */
    private static Arbitration lastRecordFor(String targetClass, String decidedBy) {
        List<Arbitration> all = arbitrationRecords();
        for (int i = all.size() - 1; i >= 0; i--) {
            Arbitration r = all.get(i);
            if (r.targetClass.equals(targetClass)
                    && (decidedBy == null || decidedBy.equals(r.decidedBy))) {
                return r;
            }
        }
        return null;
    }

    /**
     * R3-10 decidedBy 标签推导（胜方 vs 次方逐维比较，与 {@link #ARBITRATION_ORDER}
     * 裁定序一致）：内建胜第三方 = builtin；同建制的 priority 高者 = priority；
     * 完全平秩 = order（稳定排序登记序兜底）。与 why 文案一一对应（文案为
     * 历史兼容面，保持不变；a3/b1/e1 断言子串不受追加影响）。
     */
    private static String deriveDecidedBy(Party winner, Party runnerUp) {
        if (winner.nexusBuiltin && (runnerUp == null || !runnerUp.nexusBuiltin)) {
            return "builtin";
        }
        if (runnerUp != null && winner.priority > runnerUp.priority) {
            return "priority";
        }
        return "order";
    }

    /**
     * R3-10 按指纹删除持久化决策（重装清理精细面；R2-10 REQUESTS 3a 落地）。
     * 指纹 = {@link ConflictResolver.Conflict#fingerprint()} 形（= persistedSnapshot
     * 的键，如 {@code MIXIN_TARGET|mixin:<target>|modA,modB}）。精确匹配、命中
     * 即删并落盘（persist()）。消费方：Guard.pruneStaleDisables（全当事方离场的
     * 目标级陈旧决策）、菜单/重装精细清理通道。
     *
     * <p>实现注记（R4-9，R3-10 REQUESTS 2c 消账）：ConflictResolver 已公开
     * {@link ConflictResolver#removeDecision(String)}（R3-2 落地：返回被删
     * Decision / 未命中 null，synchronized + persist 自持）——反射桥退役换直调。
     * 公开面失败（抛出）时告警并返回 0（调用方回退旧语义：Guard 回退计数+聚合
     * 告警）。纯 JVM（ConflictResolver 未 init）下 persist() 自动跳过，删除仅
     * 影响内存表。</p>
     *
     * @return 实际删除条数（0 = 未命中 / 入参空 / 公开面失败）
     */
    public static int removeDecisionByFingerprint(String modFingerprint) {
        if (modFingerprint == null || modFingerprint.isEmpty()) {
            return 0;
        }
        try {
            // R4-9：直调公开 API（锁面/落盘/RESULT 日志均由 ConflictResolver 自持）
            boolean removed = ConflictResolver.removeDecision(modFingerprint) != null;
            if (removed) {
                fingerprintRemovals++;
            }
            return removed ? 1 : 0;
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictHandler.removeDecisionByFingerprint('"
                    + modFingerprint + "') failed: " + t
                    + " (ConflictResolver.removeDecision public surface, R4-9)");
            return 0;
        }
    }

    /**
     * R2-10 会话内执行面：本会话 auto 仲裁已败方清单（modId::configName，排序）。
     * 供 MixinSupport/NexusMixinService 的注册/PREPARE 钩子决定同会话跳过织入
     * （SA-2.1 领地接线，见 progress/round_2_agent_10.md REQUESTS）。注意：这是
     * 记账面；菜单 enableMixin 回滚后的实时判定以
     * {@link MixinConflictGuard#isDisabled}/{@link MixinConflictGuard#isDisabledConfig}
     * 为准（同步读持久化表，含本会话新写入）。
     */
    public static List<String> sessionLosers() {
        List<String> out = new ArrayList<>(SESSION_DISABLED);
        Collections.sort(out);
        return out;
    }

    /** 策略来源标注（读取时机可观测：现场读取、无缓存；非法值回退由 policy() 负责）。 */
    private static String policySource() {
        String raw = System.getProperty("nexus.mixin.conflict");
        return raw == null || raw.trim().isEmpty()
                ? "default=auto (property unset)"
                : "explicit -Dnexus.mixin.conflict=" + raw.trim();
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
        m.put("sessionDisabled", sessionLosers());
        // R3-10：结构化决策记录（decidedBy 标签面）+ 指纹删除计数
        List<Arbitration> records = arbitrationRecords();
        List<String> recordLines = new ArrayList<>();
        for (int i = Math.max(0, records.size() - 20); i < records.size(); i++) {
            recordLines.add(records.get(i).toString());
        }
        m.put("decisionRecords", recordLines);
        m.put("fingerprintRemovals", fingerprintRemovals);
        return m;
    }

    // ---------------- R2-10 纯 JVM 自检面 ----------------

    /** 自检断言记账（selfTest 内部用）。 */
    private static void recordCheck(List<String> report, int[] score, String name,
            boolean ok, String detail) {
        score[1]++;
        if (ok) {
            score[0]++;
        }
        report.add(String.format(Locale.ROOT, "[%s] %s%s", ok ? "PASS" : "FAIL", name,
                detail == null ? "" : "  (" + detail + ")"));
    }

    /** 合成冲突注册项（排他织入同目标同方法，跨 mod 真冲突形态）并登记进 Guard 矩阵。 */
    private static MixinConflictGuard.MixinConfig syntheticConfig(String modId, String configName,
            int priority, String target, String method, String kind) {
        MixinConflictGuard.MixinConfig cfg =
                new MixinConflictGuard.MixinConfig(modId, configName, priority);
        cfg.targets.add(target);
        cfg.methodWeaves.computeIfAbsent(target, k -> new LinkedHashMap<>())
                .computeIfAbsent(method, k -> new LinkedHashSet<>()).add(kind);
        MixinConflictGuard.register(cfg);
        return cfg;
    }

    /** 清除自检写入的合成禁用键（重装清理验证外的全部败方）。 */
    private static void selfTestCleanup(String prevProp) {
        if (prevProp == null) {
            System.clearProperty("nexus.mixin.conflict");
        } else {
            System.setProperty("nexus.mixin.conflict", prevProp);
        }
        for (String m : new String[] { "stmodb", "stmodi", "stmodd", "stmodf", "stmodg" }) {
            ConflictResolver.enableMixin(m, m + ".mixins.json");
        }
        // R4-9：第三方统一注册面 / 标签一致性场景的合成条目清场
        ConflictResolver.enableMixin("sttpmody", "sttpmody.mixins.json"); // rb4 已直删，此处兑底
        ConflictResolver.enableMixin("sttpmodz", "sttpmodz.mixins.json");
        ConflictResolver.enableMixin("rb-user", "rb-user.mixins.json");
        // R5-10：内核分片红线场景的合成条目清场（ks-poison 正常已由 ks5 对账清除，此处兜底）
        ConflictResolver.enableMixin("ks-poison", "nexus-title-obf.mixins.json");
        ConflictResolver.enableMixin("ks-valid", "ks-valid.mixins.json");
        MixinConflictGuard.resetMatrixForSelfTest();
        MixinConflictGuard.refreshDisabled();
        MixinSupport.resetRegistrationForSelfTest(); // R3-10：注册/跳过账本复位
        MixinSupport.markBootedForSelfTest(false);    // R4-9：boot 标记复位（fabric 委托判定还原）
    }

    /**
     * R2-10/R3-10/R4-9 纯 JVM 自检（不依赖真实游戏/文件系统——ConflictResolver 未 init 时
     * persist() 自动跳过；/tmp 临时 main 调用，输出贴 progress/round_4_agent_9.md）。
     * 场景与断言：
     *  a. auto：仲裁序保留首方 + 败方记录（arbitrations）+ 败方<b>会话内</b>即时
     *     可查（执行面）+ 胜方不受影响；
     *  b. 同 priority 平秩：登记序（稳定排序）保留首个注册方；
     *  c. strict：真冲突抛 {@link MixinConflictException}，消息含双方、目标与方法；
     *  d. user：交互通道占位——列出冲突但不决策（双方均不被禁用、零仲裁增量、
     *     移交日志可见）；
     *  e. 内建优先序：低 priority 内建胜高 priority 第三方；
     *  f. 策略属性读取时机：现场读取即时生效 + 非法值回退 auto 且只告警一次 + 缺省 auto；
     *  g. 重装场景清理：陈旧配置级禁用（mod 不在扫描）被对账清除；目标级决策
     *     在对手方离场后不再压制唯一幸存者、对手在场时照常执行。
     *  db. R3-10 decidedBy 标签：priority/order/builtin/user 四值场景断言 + 域完整性；
     *  w.  R3-10 织入跳过接线：MixinSupport.addConfig 门禁（矩阵未知持久化键 /
     *     矩阵已知败方 / 胜方放行 / 菜单回滚实时翻转 / 未知配置名放行）；
     *  tp. R4-9 第三方统一注册面：registerThirdPartyConfig 公开包装（not-booted
     *     fabric 委托自守 / 矩阵已知第三方 auto 败方 MIXIN-SKIP / 败方落盘 /
     *     胜方放行 / 幂等 / 矩阵未知持久化键阻断）——门禁对第三方同效；
     *  rb. R4-9 reconcile-auto 落盘标签一致性：auto 败方条目 reconcile-auto /
     *     2 参菜单通道仍 user-menu / 仲裁记录 drop 与落盘标签交叉一致 /
     *     ConflictResolver.removeDecision 直删 reconcile-auto 条目；
     *  fp. R3-10 按指纹删除：精确命中删除 + 未知指纹 no-op；
     *  h.  R3-10 陈旧目标级决策物理删除：全当事方离场 → pruneStaleDisables 经
     *     removeDecisionByFingerprint 真删（R2-10 REQUESTS 3b 落地面）。
     *  ks. R5-10 内核分片红线：白名单覆盖 5 分片 + title 命名模式 / 持久化毒化条目
     *     不阻断注册与禁用判定 + 门禁 WARN / 对账自愈清除 + RESULT / 第三方同名声明
     *     排除出矩阵 + [MIXIN-GUARD] / 同名第三方注册被门禁阻断（内核为准）/
     *     无同名声明的真实内核分片恒放行 / isNexusBuiltin 内核名恒 true / describeMap
     *     报告面 / 非 kernel 名持久化禁用无回归 / 畸变条目（null 值·空 action）
     *     安全回退不抛。
     *
     * @return 多行报告；末行 SELFTEST PASS n/n 或 SELFTEST FAIL n/m
     */
    public static String selfTest() {
        List<String> report = new ArrayList<>();
        int[] score = { 0, 0 };
        String prevProp = System.getProperty("nexus.mixin.conflict");
        MixinConflictGuard.resetMatrixForSelfTest();
        MixinSupport.resetRegistrationForSelfTest(); // R3-10：注册/跳过账本隔离

        // ---- a. auto：priority 高者保留，败方持久化 + 会话内可查 ----
        System.clearProperty("nexus.mixin.conflict");
        syntheticConfig("stmoda", "stmoda.mixins.json", 1500,
                "net.st.SelfTestHostA", "tickServer", "overwrite");
        syntheticConfig("stmodb", "stmodb.mixins.json", 1000,
                "net.st.SelfTestHostA", "tickServer", "overwrite");
        int arbBase = arbitrations().size();
        List<Collision> s1 = null;
        try {
            s1 = reconcile(null);
            recordCheck(report, score, "a1 auto: reconcile never crashes the host", true, null);
        } catch (RuntimeException e) {
            recordCheck(report, score, "a1 auto: reconcile never crashes the host", false, e.toString());
        }
        if (s1 != null) {
            recordCheck(report, score, "a2 auto: collision detected (target+method)",
                    !s1.isEmpty() && "net.st.SelfTestHostA".equals(s1.get(0).targetClass)
                            && "tickServer".equals(s1.get(0).method), String.valueOf(s1));
            List<String> arbs = arbitrations();
            boolean keepFirst = arbs.size() == arbBase + 1
                    && arbs.get(arbs.size() - 1).contains(
                            "keep=stmoda::stmoda.mixins.json [highest priority (1500, registration order)]")
                    && arbs.get(arbs.size() - 1).contains("drop=[stmodb::stmodb.mixins.json]");
            recordCheck(report, score, "a3 auto: keeps first (highest priority), loser recorded",
                    keepFirst, arbs.size() > arbBase ? arbs.get(arbs.size() - 1) : "no record");
            recordCheck(report, score, "a4 auto: winner NOT disabled",
                    !MixinConflictGuard.isDisabled("stmoda", "stmoda.mixins.json"), null);
            recordCheck(report, score, "a5 auto: loser disabled IN-SESSION (execution plane)",
                    MixinConflictGuard.isDisabled("stmodb", "stmodb.mixins.json"), null);
            recordCheck(report, score, "a6 auto: loser visible in sessionLosers()",
                    sessionLosers().contains("stmodb::stmodb.mixins.json"), null);
        }

        // ---- b. auto：同 priority 平秩 -> 登记序（稳定排序）保留首个注册方 ----
        syntheticConfig("stmodh", "stmodh.mixins.json", 1000,
                "net.st.SelfTestHostA2", "tickServer", "overwrite");
        syntheticConfig("stmodi", "stmodi.mixins.json", 1000,
                "net.st.SelfTestHostA2", "tickServer", "overwrite");
        try {
            reconcile(null);
            List<String> arbs = arbitrations();
            recordCheck(report, score, "b1 auto: equal priority keeps registration order",
                    arbs.size() >= 1 && arbs.get(arbs.size() - 1).contains(
                            "keep=stmodh::stmodh.mixins.json")
                            && arbs.get(arbs.size() - 1).contains(
                                    "drop=[stmodi::stmodi.mixins.json]"),
                    arbs.isEmpty() ? "no record" : arbs.get(arbs.size() - 1));
        } catch (RuntimeException e) {
            recordCheck(report, score, "b1 auto: equal priority keeps registration order",
                    false, e.toString());
        }

        // ---- c. strict：真冲突抛异常且消息含双方与目标 ----
        System.setProperty("nexus.mixin.conflict", "strict");
        syntheticConfig("stmodc", "stmodc.mixins.json", 1500,
                "net.st.SelfTestHostB", "stop", "redirect");
        syntheticConfig("stmodd", "stmodd.mixins.json", 1000,
                "net.st.SelfTestHostB", "stop", "overwrite");
        try {
            reconcile(null);
            recordCheck(report, score, "c1 strict: throws MixinConflictException", false,
                    "no exception thrown");
        } catch (MixinConflictException expected) {
            String msg = expected.getMessage();
            recordCheck(report, score, "c1 strict: throws MixinConflictException", true, null);
            recordCheck(report, score, "c2 strict: message lists both parties + target + method",
                    msg.contains("stmodc") && msg.contains("stmodd")
                            && msg.contains("net.st.SelfTestHostB") && msg.contains("stop")
                            && msg.contains("takeover"), msg);
        }
        System.clearProperty("nexus.mixin.conflict");

        // ---- d. user：交互通道占位（列出但不决策） ----
        System.setProperty("nexus.mixin.conflict", "user");
        syntheticConfig("stmode", "stmode.mixins.json", 1500,
                "net.st.SelfTestHostC", "tickServer", "overwrite");
        syntheticConfig("stmodf", "stmodf.mixins.json", 1000,
                "net.st.SelfTestHostC", "tickServer", "overwrite");
        int arbBeforeUser = arbitrations().size();
        int losersBeforeUser = sessionLosers().size();
        try {
            List<Collision> s3 = reconcile(null);
            recordCheck(report, score, "d1 user: no crash, defers decision", true, null);
            recordCheck(report, score, "d2 user: collisions listed for interactive channel",
                    !s3.isEmpty() && !lastCollisions().isEmpty(), null);
            recordCheck(report, score, "d3 user: NO auto arbitration / no new session loser",
                    arbitrations().size() == arbBeforeUser
                            && sessionLosers().size() == losersBeforeUser, null);
            recordCheck(report, score, "d4 user: NEITHER party disabled",
                    !MixinConflictGuard.isDisabled("stmode", "stmode.mixins.json")
                            && !MixinConflictGuard.isDisabled("stmodf", "stmodf.mixins.json"),
                    null);
            recordCheck(report, score, "d5 user: handover log emitted (deferred channel)",
                    NexusLogger.containsMarker("MIXIN-RECONCILE(user):"), null);
        } catch (RuntimeException e) {
            recordCheck(report, score, "d1 user: no crash, defers decision", false, e.toString());
        }
        System.clearProperty("nexus.mixin.conflict");

        // ---- e. 内建优先序：低 priority 内建胜高 priority 第三方 ----
        syntheticConfig("nexus-selftest", "nexus-selftest.mixins.json", 500,
                "net.st.SelfTestHostD", "tickServer", "overwrite");
        syntheticConfig("stmodg", "stmodg.mixins.json", 1500,
                "net.st.SelfTestHostD", "tickServer", "overwrite");
        try {
            reconcile(null);
            List<String> arbs = arbitrations();
            recordCheck(report, score, "e1 builtin precedence beats higher-priority third party",
                    !arbs.isEmpty() && arbs.get(arbs.size() - 1).contains(
                            "keep=nexus-selftest::nexus-selftest.mixins.json [nexus built-in precedence]"),
                    arbs.isEmpty() ? "no record" : arbs.get(arbs.size() - 1));
            recordCheck(report, score, "e2 builtin-loser third party disabled",
                    MixinConflictGuard.isDisabled("stmodg", "stmodg.mixins.json"), null);
        } catch (RuntimeException e) {
            recordCheck(report, score, "e1 builtin precedence beats higher-priority third party",
                    false, e.toString());
        }

        // ---- f. 策略属性读取时机 + 非法值回退 auto + 单次告警 ----
        System.setProperty("nexus.mixin.conflict", "strict");
        recordCheck(report, score, "f1 policy live read: strict visible immediately",
                policy() == Policy.STRICT, null);
        String bogus = "bogus-" + System.nanoTime();
        System.setProperty("nexus.mixin.conflict", bogus);
        int w1 = WARNED_BAD_POLICY.size();
        policy();
        int w2 = WARNED_BAD_POLICY.size();
        policy();
        int w3 = WARNED_BAD_POLICY.size();
        recordCheck(report, score, "f2 invalid policy falls back to auto (single warn)",
                policy() == Policy.AUTO && w2 == w1 + 1 && w3 == w2
                        && WARNED_BAD_POLICY.contains(bogus),
                "warned " + w1 + "->" + w2 + "->" + w3);
        System.clearProperty("nexus.mixin.conflict");
        recordCheck(report, score, "f3 unset property defaults to auto",
                policy() == Policy.AUTO, null);

        // ---- g. 重装场景清理 ----
        ConflictResolver.disableMixin("st-gone-mod", "gone.mixins.json");
        String staleKey = "MIXIN_TARGET|mixin:gone.mixins.json|st-gone-mod";
        boolean hadStale = ConflictResolver.persistedSnapshot().containsKey(staleKey);
        MixinConflictGuard.pruneStaleDisables();
        recordCheck(report, score, "g1 stale disable (mod absent from scan) pruned on analyze",
                hadStale && !ConflictResolver.persistedSnapshot().containsKey(staleKey),
                "hadStale=" + hadStale);
        // 目标级决策：对手离场 -> 唯一幸存者解禁；对手在场 -> 照常执行。
        // 注：ConflictResolver.resolve 纯 JVM（未 init）下在末行 RESULT 日志 NPE
        // （configPath==null；属 ConflictResolver 预存缺口，R2-10 REQUESTS 已提
        // 归属代理）——条目先落 PERSISTED 后抛出，按落库事实继续，两态皆可测。
        syntheticConfig("stlivemod", "stlivemod.mixins.json", 1000,
                "net.st.SelfTestHostE", "tickServer", "overwrite");
        String targetKey = "MIXIN_TARGET|mixin:net.st.SelfTestHostE|stwinmod,stlivemod";
        boolean decisionSeeded = false;
        String seedNote = null;
        try {
            ConflictResolver.resolve(new ConflictResolver.Conflict(
                    ConflictResolver.Type.MIXIN_TARGET, "mixin:net.st.SelfTestHostE",
                    List.of("stwinmod", "stlivemod"), "selfTest reinstall scenario"));
            decisionSeeded = ConflictResolver.persistedSnapshot().containsKey(targetKey);
        } catch (Throwable resolverPureJvmGap) {
            decisionSeeded = ConflictResolver.persistedSnapshot().containsKey(targetKey);
            seedNote = resolverPureJvmGap.toString();
        }
        recordCheck(report, score, "g0 target-level DISABLE_MIXIN decision seeded",
                decisionSeeded, decisionSeeded ? null : seedNote);
        if (decisionSeeded) {
            MixinConflictGuard.refreshDisabled();
            recordCheck(report, score, "g2 sole survivor NOT suppressed by departed opponent",
                    !MixinConflictGuard.isDisabled("stlivemod", "stlivemod.mixins.json"), null);
            syntheticConfig("stwinmod", "stwinmod.mixins.json", 1500,
                    "net.st.SelfTestHostE", "tickServer", "overwrite");
            MixinConflictGuard.refreshDisabled();
            recordCheck(report, score, "g3 opponent present -> target decision still enforced",
                    MixinConflictGuard.isDisabled("stlivemod", "stlivemod.mixins.json"), null);
        }

        // ---- db. R3-10 decidedBy 标签断言（结构化决策记录，四值场景 + 域完整性）----
        Arbitration dbA = lastRecordFor("net.st.SelfTestHostA", null);
        recordCheck(report, score, "db1 decidedBy=priority on higher-priority win",
                dbA != null && "priority".equals(dbA.decidedBy)
                        && "stmoda::stmoda.mixins.json".equals(dbA.keep),
                dbA == null ? "no record" : dbA.toString());
        Arbitration dbB = lastRecordFor("net.st.SelfTestHostA2", null);
        recordCheck(report, score, "db2 decidedBy=order on equal-rank tie-break",
                dbB != null && "order".equals(dbB.decidedBy)
                        && "stmodh::stmodh.mixins.json".equals(dbB.keep),
                dbB == null ? "no record" : dbB.toString());
        Arbitration dbE = lastRecordFor("net.st.SelfTestHostD", null);
        recordCheck(report, score, "db3 decidedBy=builtin on builtin precedence win",
                dbE != null && "builtin".equals(dbE.decidedBy)
                        && "nexus-selftest::nexus-selftest.mixins.json".equals(dbE.keep),
                dbE == null ? "no record" : dbE.toString());
        Arbitration dbD = lastRecordFor("net.st.SelfTestHostC", "user");
        recordCheck(report, score, "db4 decidedBy=user on policy handover (keep undecided)",
                dbD != null && dbD.keep == null && dbD.drop.isEmpty(),
                dbD == null ? "no record" : dbD.toString());
        boolean dbDomainOk = true;
        List<Arbitration> allRecords = arbitrationRecords();
        for (Arbitration r : allRecords) {
            if (!"priority".equals(r.decidedBy) && !"builtin".equals(r.decidedBy)
                    && !"order".equals(r.decidedBy) && !"user".equals(r.decidedBy)) {
                dbDomainOk = false;
                break;
            }
        }
        recordCheck(report, score, "db5 every decision record tagged within decidedBy domain",
                dbDomainOk, allRecords.size() + " records");

        // ---- w. R3-10 织入跳过接线（MixinSupport.addConfig 门禁，注册前判定）----
        // 矩阵未知（内核分片同型）+ 持久化配置级禁用键 → addConfig 跳过注册
        ConflictResolver.disableMixin("nexus-stskip", "stskip-kernel.mixins.json");
        boolean wBlocked = MixinConflictGuard.isRegistrationBlocked("stskip-kernel.mixins.json");
        MixinSupport.addConfig("stskip-kernel.mixins.json");
        recordCheck(report, score, "w1 blocked config NOT registered (MIXIN-SKIP logged)",
                wBlocked
                        && MixinSupport.skippedConfigs().contains("stskip-kernel.mixins.json")
                        && !MixinSupport.registeredConfigsSnapshot()
                                .contains("stskip-kernel.mixins.json")
                        && NexusLogger.containsMarker("MIXIN-SKIP(stskip-kernel.mixins.json)"),
                "blocked=" + wBlocked);
        ConflictResolver.enableMixin("nexus-stskip", "stskip-kernel.mixins.json");
        recordCheck(report, score, "w2 menu enable rollback flips gate in real time",
                !MixinConflictGuard.isRegistrationBlocked("stskip-kernel.mixins.json"), null);
        recordCheck(report, score, "w3 matrix-known auto loser blocked (isDisabled semantics)",
                MixinConflictGuard.isRegistrationBlocked("stmodb.mixins.json"), null);
        recordCheck(report, score, "w4 matrix-known winner NOT blocked",
                !MixinConflictGuard.isRegistrationBlocked("stmoda.mixins.json"), null);
        recordCheck(report, score, "w5 unknown/null config names pass through (false)",
                !MixinConflictGuard.isRegistrationBlocked("no-such-config.json")
                        && !MixinConflictGuard.isRegistrationBlocked(null), null);

        // ---- tp. R4-9 第三方统一注册面（registerThirdPartyConfig → addConfig 门禁）----
        // tp0: booted=false（纯 JVM 未走 boot = fabric 宿主委托同型分支）→ 不入注册面
        MixinSupport.markBootedForSelfTest(false);
        int tpRegBefore = MixinSupport.registeredConfigsSnapshot().size();
        int tpSkipBefore = MixinSupport.skippedConfigs().size();
        MixinSupport.registerThirdPartyConfig("sttp-early.mixins.json");
        recordCheck(report, score, "tp0 not-booted (fabric delegation) NOT routed to gate",
                MixinSupport.registeredConfigsSnapshot().size() == tpRegBefore
                        && MixinSupport.skippedConfigs().size() == tpSkipBefore
                        && NexusLogger.containsMarker("MIXIN-TP-SKIP(sttp-early.mixins.json)"),
                null);
        // tp1: 矩阵已知第三方 auto 败方（第三方形冲突对）→ 门禁真跳过（R3-10 REQ1 兑现）
        MixinSupport.markBootedForSelfTest(true);
        syntheticConfig("sttpmodx", "sttpmodx.mixins.json", 1500,
                "net.st.SelfTestHostTP", "tickServer", "overwrite");
        syntheticConfig("sttpmody", "sttpmody.mixins.json", 1000,
                "net.st.SelfTestHostTP", "tickServer", "overwrite");
        try {
            reconcile(null); // auto：sttpmodx 胜出，sttpmody 持久化禁用（reconcile-auto）
        } catch (RuntimeException ignored) {
            // 仲裁失败不阻断 tp 断言（后续按落盘事实断言）
        }
        MixinSupport.registerThirdPartyConfig("sttpmody.mixins.json");
        recordCheck(report, score, "tp1 matrix-known third-party auto loser MIXIN-SKIP'd",
                MixinSupport.skippedConfigs().contains("sttpmody.mixins.json")
                        && !MixinSupport.registeredConfigsSnapshot()
                                .contains("sttpmody.mixins.json")
                        && NexusLogger.containsMarker("MIXIN-SKIP(sttpmody.mixins.json)"),
                null);
        recordCheck(report, score, "tp2 third-party loser persisted via unified surface",
                ConflictResolver.persistedSnapshot()
                        .containsKey("MIXIN_TARGET|mixin:sttpmody.mixins.json|sttpmody"),
                null);
        boolean tp3Gate = !MixinConflictGuard.isRegistrationBlocked("sttpmodx.mixins.json");
        boolean tp3NoSkip = !MixinSupport.skippedConfigs().contains("sttpmodx.mixins.json")
                && !NexusLogger.containsMarker("MIXIN-SKIP(sttpmodx.mixins.json)");
        MixinSupport.registerThirdPartyConfig("sttpmodx.mixins.json"); // 非阻断：真注册尝试（纯 JVM 资源缺失由 addConfig 容错降级）
        recordCheck(report, score, "tp3 third-party winner NOT blocked by gate",
                tp3Gate && tp3NoSkip, "notBlocked=" + tp3Gate);
        MixinSupport.registerThirdPartyConfig("sttpmody.mixins.json"); // 幂等二连：账本不增
        int tpYCount = java.util.Collections.frequency(
                MixinSupport.skippedConfigs(), "sttpmody.mixins.json");
        recordCheck(report, score, "tp4 blocked third-party re-registration idempotent",
                tpYCount == 1 && !MixinSupport.registeredConfigsSnapshot()
                        .contains("sttpmody.mixins.json"),
                "skippedCount=" + tpYCount);
        // tp5: 矩阵未知 + 持久化配置级键（菜单手禁形）→ 直查键形阻断（同 w1 但经公开包装）
        ConflictResolver.disableMixin("sttpmodz", "sttpmodz.mixins.json");
        MixinSupport.registerThirdPartyConfig("sttpmodz.mixins.json");
        recordCheck(report, score, "tp5 matrix-unknown persisted-disable blocked via wrapper",
                MixinSupport.skippedConfigs().contains("sttpmodz.mixins.json")
                        && !MixinSupport.registeredConfigsSnapshot()
                                .contains("sttpmodz.mixins.json")
                        && NexusLogger.containsMarker("MIXIN-SKIP(sttpmodz.mixins.json)"),
                null);

        // ---- rb. R4-9 reconcile-auto 落盘标签一致性（3 参 disableMixin vs 仲裁记录）----
        ConflictResolver.Decision rbLoser = ConflictResolver.persistedSnapshot()
                .get("MIXIN_TARGET|mixin:stmodb.mixins.json|stmodb");
        recordCheck(report, score, "rb1 auto loser persisted with decidedBy=reconcile-auto",
                rbLoser != null && "DISABLE_MIXIN".equals(rbLoser.action)
                        && DECIDED_BY_RECONCILE_AUTO.equals(rbLoser.decidedBy),
                rbLoser == null ? "no entry" : "decidedBy=" + rbLoser.decidedBy);
        ConflictResolver.disableMixin("rb-user", "rb-user.mixins.json"); // 2 参：菜单通道
        ConflictResolver.Decision rbUser = ConflictResolver.persistedSnapshot()
                .get("MIXIN_TARGET|mixin:rb-user.mixins.json|rb-user");
        recordCheck(report, score, "rb2 2-arg disableMixin keeps user-menu label",
                rbUser != null && "user-menu".equals(rbUser.decidedBy),
                rbUser == null ? "no entry" : "decidedBy=" + rbUser.decidedBy);
        boolean rbConsistent = false;
        Arbitration rbRec = lastRecordFor("net.st.SelfTestHostA", null);
        if (rbRec != null && rbRec.drop.size() == 1
                && rbRec.drop.get(0).contains("::")) {
            String[] rbParts = rbRec.drop.get(0).split("::");
            ConflictResolver.Decision rbDrop = ConflictResolver.persistedSnapshot()
                    .get("MIXIN_TARGET|mixin:" + rbParts[1] + "|" + rbParts[0]);
            rbConsistent = rbDrop != null && DECIDED_BY_RECONCILE_AUTO.equals(rbDrop.decidedBy);
        }
        recordCheck(report, score, "rb3 arbitration record drop <-> persisted label consistent",
                rbConsistent, rbRec == null ? "no record" : rbRec.toString());
        ConflictResolver.Decision rbRemoved = ConflictResolver.removeDecision(
                "MIXIN_TARGET|mixin:sttpmody.mixins.json|sttpmody");
        recordCheck(report, score, "rb4 direct removeDecision deletes reconcile-auto entry",
                rbRemoved != null && DECIDED_BY_RECONCILE_AUTO.equals(rbRemoved.decidedBy)
                        && "DISABLE_MIXIN".equals(rbRemoved.action)
                        && !ConflictResolver.persistedSnapshot()
                                .containsKey("MIXIN_TARGET|mixin:sttpmody.mixins.json|sttpmody"),
                rbRemoved == null ? "no entry removed" : "decidedBy=" + rbRemoved.decidedBy);

        // ---- fp. R3-10 按指纹删除 API 面 ----
        ConflictResolver.disableMixin("stfpx", "stfpx.mixins.json");
        String fpKey = "MIXIN_TARGET|mixin:stfpx.mixins.json|stfpx";
        boolean fpSeeded = ConflictResolver.persistedSnapshot().containsKey(fpKey);
        int fpRemoved = removeDecisionByFingerprint(fpKey);
        recordCheck(report, score, "fp1 removeDecisionByFingerprint removes exact match",
                fpSeeded && fpRemoved == 1
                        && !ConflictResolver.persistedSnapshot().containsKey(fpKey),
                "removed=" + fpRemoved);
        int fpBefore = ConflictResolver.persistedSnapshot().size();
        int fpMiss = removeDecisionByFingerprint("MIXIN_TARGET|mixin:no.such.Target|nobody");
        recordCheck(report, score, "fp2 unknown fingerprint no-op (0, no side effect)",
                fpMiss == 0 && ConflictResolver.persistedSnapshot().size() == fpBefore, null);

        // ---- h. R3-10 陈旧目标级决策按指纹物理删除（R2-10 REQUESTS 3b 落地）----
        // 须在 w3/w4（依赖矩阵已知面）之后：全当事方离场需复位矩阵
        if (decisionSeeded) {
            MixinConflictGuard.resetMatrixForSelfTest(); // 全部当事方离场（含 stwinmod/stlivemod）
            MixinConflictGuard.pruneStaleDisables();
            recordCheck(report, score, "h1 stale target-level decision REMOVED by fingerprint",
                    !ConflictResolver.persistedSnapshot().containsKey(targetKey), null);
            recordCheck(report, score, "h2 removal marker logged",
                    NexusLogger.containsMarker("MIXIN-DECISION-REMOVED(stale-target): "
                            + "MIXIN_TARGET|mixin:net.st.SelfTestHostE"), null);
            Object removedCount = MixinConflictGuard.describeMap()
                    .get("staleTargetDecisionsRemoved");
            recordCheck(report, score, "h3 describeMap exposes staleTargetDecisionsRemoved",
                    removedCount instanceof Number && ((Number) removedCount).intValue() >= 1,
                    String.valueOf(removedCount));
        }

        // ---- ks. R5-10 内核分片红线（白名单早退 / 毒化条目自愈 / 第三方同名以内核为准）----
        // 内核 title 分片是 GUI 红线面，禁用 = 菜单消失：持久化表里针对内核名的
        // DISABLE_MIXIN 条目（菜单手禁 / 畸变文件 / 旧版本）对门禁与禁用判定恒无效。
        recordCheck(report, score, "ks1 whitelist covers all 5 kernel shards + title pattern",
                MixinConflictGuard.isKernelShard("nexus.mixins.json")
                        && MixinConflictGuard.isKernelShard("nexus-title-obf.mixins.json")
                        && MixinConflictGuard.isKernelShard("nexus-title-mojmap.mixins.json")
                        && MixinConflictGuard.isKernelShard("nexus-server-obf.mixins.json")
                        && MixinConflictGuard.isKernelShard("nexus-presence.mixins.json")
                        && MixinConflictGuard.isKernelShard("nexus-title-future.mixins.json")
                        && !MixinConflictGuard.isKernelShard("stmoda.mixins.json")
                        && !MixinConflictGuard.isKernelShard("nexus-title-.mixins.json")
                        && !MixinConflictGuard.isKernelShard(null), null);
        ConflictResolver.disableMixin("ks-poison", "nexus-title-obf.mixins.json");
        String poisonKey = "MIXIN_TARGET|mixin:nexus-title-obf.mixins.json|ks-poison";
        boolean poisonSeeded = ConflictResolver.persistedSnapshot().containsKey(poisonKey);
        MixinConflictGuard.refreshDisabled();
        recordCheck(report, score, "ks2 poisoned kernel-shard disable does NOT block registration",
                poisonSeeded
                        && !MixinConflictGuard.isRegistrationBlocked("nexus-title-obf.mixins.json")
                        && !MixinConflictGuard.isRegistrationBlocked("nexus.mixins.json"),
                "seeded=" + poisonSeeded);
        recordCheck(report, score, "ks3 poisoned kernel-shard disable does NOT mark isDisabled",
                !MixinConflictGuard.isDisabled("ks-poison", "nexus-title-obf.mixins.json")
                        && !MixinConflictGuard.isDisabledConfig("nexus-title-obf.mixins.json"),
                null);
        recordCheck(report, score, "ks4 gate warned about ignored poisoned entry",
                NexusLogger.containsMarker("[MIXIN-GUARD] kernel shard 'nexus-title-obf.mixins.json'"), null);
        int ksPruned = MixinConflictGuard.pruneStaleDisables();
        recordCheck(report, score, "ks5 poisoned kernel-shard entry pruned (self-heal) + RESULT log",
                !ConflictResolver.persistedSnapshot().containsKey(poisonKey) && ksPruned >= 1
                        && NexusLogger.containsMarker("MIXIN-DISABLE-PRUNED(kernel-shard): ks-poison"),
                "pruned=" + ksPruned);
        // 第三方同名声明：以内核为准——不入矩阵/仲裁 + 一行 [MIXIN-GUARD] + 门禁阻断第三方注册
        syntheticConfig("ksthird", "nexus-title-fake.mixins.json", 1500,
                "net.st.SelfTestTitleScreen", "init", "overwrite");
        List<MixinConflictGuard.MixinConfig> ksMatrixTenants = MixinConflictGuard.matrixSnapshot()
                .get("net.st.SelfTestTitleScreen");
        recordCheck(report, score, "ks6 third-party same-name declaration EXCLUDED from matrix",
                (ksMatrixTenants == null || ksMatrixTenants.isEmpty())
                        && MixinConflictGuard.configsOf("ksthird").isEmpty()
                        && MixinConflictGuard.kernelNameShadows().contains("nexus-title-fake.mixins.json")
                        && NexusLogger.containsMarker(
                                "[MIXIN-GUARD] third-party mod 'ksthird' declares mixin config"
                                        + " 'nexus-title-fake.mixins.json'"),
                String.valueOf(ksMatrixTenants));
        boolean ksGate = MixinConflictGuard.isRegistrationBlocked("nexus-title-fake.mixins.json");
        recordCheck(report, score, "ks7 same-name third-party registration BLOCKED (kernel wins)",
                ksGate && NexusLogger.containsMarker(
                        "[MIXIN-GUARD] same-name registration of kernel shard 'nexus-title-fake.mixins.json'"),
                "blocked=" + ksGate);
        recordCheck(report, score, "ks8 real kernel shards (no third-party shadow) always pass",
                !MixinConflictGuard.isRegistrationBlocked("nexus-title-obf.mixins.json")
                        && !MixinConflictGuard.isRegistrationBlocked("nexus-server-obf.mixins.json")
                        && !MixinConflictGuard.isRegistrationBlocked("nexus-presence.mixins.json"),
                null);
        recordCheck(report, score, "ks9 isNexusBuiltin: kernel shard names are builtin regardless of prefixes",
                isNexusBuiltin("some-third-party", "nexus-title-obf.mixins.json"), null);
        boolean ksDesc = MixinConflictGuard.describeMap().get("kernelNameShadows") instanceof List
                && ((List<?>) MixinConflictGuard.describeMap().get("kernelNameShadows"))
                        .contains("nexus-title-fake.mixins.json");
        recordCheck(report, score, "ks10 describeMap exposes kernelShardWhitelist/kernelNameShadows", ksDesc, null);
        // 常规路径回归：白名单早退不得放宽第三方配置的持久化禁用（矩阵未知配置级键直查仍生效）
        ConflictResolver.disableMixin("ks-valid", "ks-valid.mixins.json");
        recordCheck(report, score, "ks11 non-kernel persisted disable still blocks registration (no regression)",
                MixinConflictGuard.isRegistrationBlocked("ks-valid.mixins.json")
                        && MixinConflictGuard.isDisabledConfig("ks-valid.mixins.json") == false,
                null);
        // 损坏/畸变持久化条目安全回退：模拟 Gson 对 {"k": null} / {"k": {}} 不报错的
        // 落盘形态（反射注入 PERSISTED，纯 JVM），safePersistedSnapshot 必须丢弃畸变条目、
        // 不抛异常，门禁/对账面对其亦不抛（旧实现在 d.action 处 NPE）。
        boolean ksMalformedOk = false;
        String ksMalformedNote = null;
        try {
            java.lang.reflect.Field persistedField = ConflictResolver.class.getDeclaredField("PERSISTED");
            persistedField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, ConflictResolver.Decision> persisted =
                    (Map<String, ConflictResolver.Decision>) persistedField.get(null);
            String nullValueKey = "MIXIN_TARGET|mixin:ks-corrupt.mixins.json|ks-corrupt";
            String blankActionKey = "MIXIN_TARGET|mixin:ks-corrupt2.mixins.json|ks-corrupt2";
            persisted.put(nullValueKey, null);
            persisted.put(blankActionKey, new ConflictResolver.Decision());
            Map<String, ConflictResolver.Decision> safe = MixinConflictGuard.safePersistedSnapshot();
            boolean filtered = !safe.containsKey(nullValueKey) && !safe.containsKey(blankActionKey);
            for (ConflictResolver.Decision d : safe.values()) {
                if (d == null || d.action == null || d.action.isBlank()) {
                    filtered = false;
                }
            }
            boolean noThrow = !MixinConflictGuard.isRegistrationBlocked("ks-corrupt.mixins.json")
                    && !MixinConflictGuard.isDisabled("ks-corrupt", "ks-corrupt.mixins.json");
            // 对账面对畸变条目亦不抛（快照已过滤；返回值只要求非负）
            int ksPrune2 = MixinConflictGuard.pruneStaleDisables();
            boolean untouched = persisted.containsKey(nullValueKey)
                    && persisted.containsKey(blankActionKey);
            persisted.remove(nullValueKey);
            persisted.remove(blankActionKey);
            ksMalformedOk = filtered && noThrow && untouched && ksPrune2 >= 0;
            ksMalformedNote = "filtered=" + filtered + " noThrow=" + noThrow
                    + " untouched=" + untouched + " pruneReturned=" + ksPrune2;
        } catch (Throwable t) {
            ksMalformedNote = t.toString();
        }
        recordCheck(report, score, "ks12 malformed persisted entries (null value / blank action) safely ignored, never throw",
                ksMalformedOk, ksMalformedNote);

        // ---- 清场（恢复属性 / 清除合成禁用 / 矩阵+注册账本复位）----
        selfTestCleanup(prevProp);

        report.add(0, "R5-10 MixinConflictHandler pure-JVM self-test: "
                + score[0] + "/" + score[1] + " checks passed"
                + " (policy now=" + policy().name() + ", sessionLosers=" + sessionLosers().size()
                + ", cleanup=done)");
        report.add("SELFTEST " + (score[0] == score[1] ? "PASS" : "FAIL")
                + " " + score[0] + "/" + score[1]);
        return String.join("\n", report);
    }
}
