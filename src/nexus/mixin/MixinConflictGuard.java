package nexus.mixin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import nexus.conflict.ConflictResolver;
import nexus.core.ModArtifact;
import nexus.core.NexusLogger;

/**
 * F4 Mixin 冲突不崩溃 + 手动接管。
 *
 * 三层防线（全部真实生效）：
 *  1. 事前矩阵：collect() 从每个 mod jar 读取 *.mixins.json / 混入配置，
 *     构建 target -> [modId...] 矩阵；analyze() 找出多租户目标，
 *     交给 ConflictResolver（交互询问 / 持久化决策 / 自动禁用冲突方）。
 *  2. 事中防护：safeTransform() 包装 MixinSupport.transform —— 应用失败
 *     抛出的任何 Throwable 都被捕获（真实堆栈完整落日志），返回未织入的
 *     原始字节码，加载继续（绝不因单个 mixin 崩溃宿主）。
 *  3. 事后接管：被禁用的配置（ConflictResolver 持久化决策，菜单/GUI 通道
 *     disableMixin/enableMixin 写入）在下次启动 analyze() 时自动退出冲突
 *     当事方集合（不再作为冲突方参与仲裁）；NexusMenu 提供实时控制面。
 *  4. R1-10 调和层：analyze() 末尾移交 MixinConflictHandler.reconcile ——
 *     -Dnexus.mixin.conflict=auto（默认）按内建优先 > priority > 登记序保留
 *     首方并持久化禁用败方；strict 直接抛 MixinConflictException（列出双方
 *     与目标，用户接管 fail-fast）；user 移交交互/菜单决策。
 *  5. R2-10 会话内执行面 + 重装场景清理：analyze() 首先对账持久化禁用表
 *     （pruneStaleDisables：mod 已不在当前扫描的配置级禁用即清除；目标级
 *     决策的对手方全部离场时经 isDisabled 精化判定自动解禁唯一幸存者），
 *     并暴露 isDisabledConfig(configName)（配置插件/注册钩子按配置名单查）。
 *  6. R3-10 织入侧接线：isRegistrationBlocked(configName) 供 MixinSupport.addConfig
 *     在 Mixins.addConfiguration 之前判定（矩阵已知走 isDisabled 全语义；矩阵
 *     未知——内核分片——按持久化配置级键直查，时序契约见 MixinSupport.addConfig）；
 *     pruneStaleDisables 的全当事方离场目标级陈旧决策经
 *     MixinConflictHandler.removeDecisionByFingerprint 按指纹物理删除
 *     （R2-10 REQUESTS 3a/3b 落地，删除面不可用时回退计数+告警旧语义）。
 *  7. R4-9 第三方统一注册面：isRegistrationBlocked 门禁经公开包装
 *     MixinSupport.registerThirdPartyConfig 对第三方 mod 配置同效（接线点
 *     EntrypointInvoker.preloadMixinPlugins，探测时序晚于本类 collect/analyze
 *     ——门禁同时可见持久化决策与本会话首轮仲裁败方）；auto 仲裁败方落盘
 *     标签 reconcile-auto（MixinConflictHandler.DECIDED_BY_RECONCILE_AUTO），
 *     本类配置级键识别面（.json 后缀 + user-menu/reconcile-auto 双标签）兼容。
 *  8. R5-10 内核分片红线（SA-1.10 冲突处置加固）：<b>内核 title 分片是 GUI 红线面，
 *     禁用 = 菜单消失</b>——nexus.mixins.json / nexus-title-*.mixins.json /
 *     nexus-server-obf.mixins.json / nexus-presence.mixins.json 永不参与仲裁、
 *     永不被 {@link #isRegistrationBlocked}/{@link #isDisabled} 判禁（白名单早退，
 *     先于矩阵与持久化键查询）；第三方 mod 声明与内核同名配置时以内核为准
 *     （collect/register 排除出矩阵 + 一行 {@code [MIXIN-GUARD]} 日志 + 门禁阻断
 *     第三方侧同名注册）；持久化决策文件损坏/条目畸变时安全回退（不抛异常、
 *     全量放行 + WARN，见 {@link #safePersistedSnapshot}）。
 *
 * 目标类采集优先级（T3-M 修复：sponge 标准配置没有顶层 "targets" 字段，
 * 真实目标只存在于 mixin 类字节码的 @Mixin 注解里，必须读 class 文件）：
 *  a. 配置 JSON 的显式 "targets" 数组（非标准声明面，fixtures 使用）；
 *  b. 标准面："package" + "mixins"/"client"/"server" 类清单 + 包内其他
 *     class 文件 —— ASM 解析每个 mixin 类的 @Mixin(value/targets) 注解，
 *     记录真实被织入类（同时提取方法级织入面，见下）；
 *  c. 兜底：以上全部无果的不透明配置，退回包内类名登记（保持旧登记语义，
 *     配置不至于从矩阵里消失）。
 *
 * 冲突判定优先级（analyze）：
 *  1. 持久化禁用清单 > 一切（被禁配置不参与仲裁）；
 *  2. 方法级排他碰撞：overwrite/redirect/modify 家族（ModifyArg/
 *     ModifyVariable/ModifyConstant/ModifyExpressionValue）同目标同方法
 *     跨 mod —— sponge 语义下无法共存（Applicator 直接抛 InvalidMixinException
 *     级冲突），报 MIXIN_TARGET 冲突交 ConflictResolver 仲裁禁用；
 *  3. 仅可链式织入（@Inject/@Accessor/@Invoker/@WrapOperation）：多份处理
 *     器顺序注入（sponge HandlerList 链式语义），判定共存、不仲裁；
 *  4. 无方法级数据的不透明配置（fixture targets 数组 / 读不到注解）：
 *     保守类级仲裁（沿用旧行为，不能证明安全即报冲突）。
 *
 * mixin JSON 内目标类名（字符串值）在 v3 曾不参与重映射 —— 本类同时把
 * 采集到的 mojmap 类名记录进矩阵，供翻译管线核对（report 中可见）。
 */
public final class MixinConflictGuard {

    /** 单个 mixin 配置的解析结果。 */
    public static final class MixinConfig {
        public final String modId;
        public final String configName;
        public final int priority;
        public final List<String> targets = new ArrayList<>();
        /**
         * 方法级织入面（T3-M：从 mixin 类字节码方法注解提取）：
         * target -> (被织入方法名 -> 织入种类集合)。
         * 空映射 = 不透明配置（无法做方法级安全判定）。
         */
        public final Map<String, Map<String, Set<String>>> methodWeaves = new LinkedHashMap<>();

        MixinConfig(String modId, String configName, int priority) {
            this.modId = modId;
            this.configName = configName;
            this.priority = priority;
        }
    }

    /** mixin 类方法注解描述符 -> 织入种类（排他性判定用）。 */
    private static final Map<String, String> WEAVE_KINDS = Map.ofEntries(
            Map.entry("Lorg/spongepowered/asm/mixin/injection/Inject;", "inject"),
            Map.entry("Lorg/spongepowered/asm/mixin/Overwrite;", "overwrite"),
            Map.entry("Lorg/spongepowered/asm/mixin/injection/Redirect;", "redirect"),
            Map.entry("Lorg/spongepowered/asm/mixin/injection/ModifyArg;", "modifyarg"),
            Map.entry("Lorg/spongepowered/asm/mixin/injection/ModifyVariable;", "modifyvariable"),
            Map.entry("Lorg/spongepowered/asm/mixin/injection/ModifyConstant;", "modifyconstant"),
            Map.entry("Lorg/spongepowered/asm/mixin/Accessor;", "accessor"),
            Map.entry("Lorg/spongepowered/asm/mixin/GenAccessor;", "accessor"),
            Map.entry("Lorg/spongepowered/asm/mixin/Invoker;", "invoker"),
            Map.entry("Lorg/spongepowered/asm/mixin/GenInvoker;", "invoker"),
            Map.entry("Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;", "modifyexpressionvalue"),
            Map.entry("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", "wrapoperation"));

    /**
     * 可链式共存（顺序注入即可，无排他）：@Inject 处理器链、@Accessor/@Invoker
     * 接口面、MixinExtras WrapOperation 显式链式。其余（overwrite/redirect/
     * modify 家族）为排他织入，同方法跨 mod 即真冲突。
     */
    private static final Set<String> CHAINABLE_WEAVES =
            Set.of("inject", "accessor", "invoker", "wrapoperation");

    // ---------------- R5-10：内核分片红线（SA-1.10 冲突处置加固） ----------------
    // 内核 title 分片是 GUI 红线面，禁用 = 菜单消失：nexus-title-*.mixins.json 织入
    // TitleScreen.init（F3 菜单 / 标题屏入口），一旦被仲裁败方落盘、持久化文件里
    // 畸变/人工编辑的 DISABLE_MIXIN 键、或第三方同名配置遮蔽矩阵条目而禁用，真实
    // 客户端的主菜单与 F3 控制面将整体消失——而用户唯一的接管面（菜单）恰恰依赖
    // 该分片，损失不可自愈。故内核分片在本类恒为"不可仲裁、不可禁用"的白名单面。
    /**
     * 内核 mixin 分片白名单（配置名精确匹配；资源根级名称，与 MixinSupport.boot
     * 注册名逐字一致）。注意：白名单只放宽"禁用"判定，不放宽"第三方同名声明"——
     * 第三方 jar 内出现这些名字的配置以内核为准（见 {@link #noteKernelNameShadow}）。
     */
    public static final Set<String> KERNEL_MIXIN_CONFIGS = Set.of(
            "nexus.mixins.json",
            "nexus-title-obf.mixins.json",
            "nexus-title-mojmap.mixins.json",
            "nexus-server-obf.mixins.json",
            "nexus-presence.mixins.json");
    /** 版本化 title 分片命名模式前缀（未来新增 nexus-title-&lt;profile&gt;.mixins.json 自动入白名单）。 */
    private static final String KERNEL_TITLE_PREFIX = "nexus-title-";
    private static final String MIXINS_JSON_SUFFIX = ".mixins.json";
    /** 内核自身的 modId 命名空间（内核 jar 不经 mods/ 扫描，仅作语义兜底）。 */
    private static final String[] KERNEL_OWNER_MOD_IDS = { "nexus", "nexusloader" };
    /**
     * R5-10 第三方同名声明登记：第三方 mod（非内核命名空间）在 jar 内声明了与内核
     * 分片同名的配置 → 名字进入本集合（排除出矩阵/仲裁；门禁据此阻断第三方侧的
     * 同名注册，内核自身注册恒放行）。
     */
    private static final Set<String> KERNEL_NAME_SHADOWS = ConcurrentHashMap.newKeySet();
    /** 同名声明日志去重键（modId::configName，每对一行 [MIXIN-GUARD]）。 */
    private static final Set<String> KERNEL_SHADOW_NOTED = ConcurrentHashMap.newKeySet();
    /** 持久化表中毒化内核分片的 DISABLE_MIXIN 条目（内核名）单次告警去重。 */
    private static final Set<String> KERNEL_POISON_NOTED = ConcurrentHashMap.newKeySet();
    /** 门禁面阻断第三方同名注册的单次告警去重（按配置名）。 */
    private static final Set<String> KERNEL_GATE_NOTED = ConcurrentHashMap.newKeySet();
    /** R5-10 持久化决策表读取失败/畸变条目的单次聚合告警开关（避免逐查询刷屏）。 */
    private static volatile boolean persistedUnreadableNoted;
    private static volatile boolean persistedMalformedNoted;
    private static volatile boolean persistedDisabledLookupNoted;
    /** R5-10 报告面：最近一次 safePersistedSnapshot 被丢弃的畸变条目数 / 读取失败标记。 */
    private static volatile int lastPersistedMalformedEntries;
    private static volatile boolean lastPersistedReadFailed;

    /** target class -> configs（多租户即冲突候选）。 */
    private static final Map<String, List<MixinConfig>> MATRIX =
            new TreeMap<>();
    /** configName -> config（禁用判定用）。 */
    private static final Map<String, MixinConfig> BY_NAME = new LinkedHashMap<>();

    // ---- R1-10：safeTransform 毒化审计（14:10 教训）修复面 ----
    // 审计结论：旧 safeTransform 逐次捕获 Throwable 并返回原字节码，本身不直接
    // 毒化会话，但存在三个真实缺口：(a) 同类/毒化会话下每次失败都整段堆栈落日志
    // （若底层 transformer 会话被一个 mixin PREPARE 失败打穿——旧日志实证：一个
    // PREPARE 失败即可令整个配置对后续所有类失效——则每个类变换都刷一次 ERROR）；
    // (b) TRANSFORM_FAILURES 为无界非线程安全 ArrayList（NexusClassLoader 多线程
    // 逐类 define 并发 add，并发损坏时 safeTransform 自身会抛出，反而毒化类装载
    // 会话）；(c) 无熔断，反复敲打已毒化的 transformer。修复：逐类单次告警 +
    // 全局熔断 + 有界线程安全台账（详见 safeTransform javadoc）。
    /** 已失败类集合（逐类单次告警：首次失败后该类直接返回原字节码，不再重试/刷屏）。 */
    private static final Set<String> FAILED_CLASSES = ConcurrentHashMap.newKeySet();
    /** safeTransform 失败台账（真实堆栈诊断，永不吞首因；有界、线程安全）。 */
    private static final List<String> TRANSFORM_FAILURES =
            Collections.synchronizedList(new ArrayList<>());
    private static final int FAILURE_LEDGER_CAP = 64;
    private static volatile boolean failureLedgerFullNoted;
    /** 熔断状态：sponge transformer 会话判定已毒化，全部变换原字节码直通。 */
    private static volatile boolean pipelineDegraded;
    private static final Map<String, Boolean> DISABLED_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean matrixBuilt;
    /** 最近一次 analyze 的分类计数（报告面）。 */
    private static volatile int lastCoExistTargets;
    private static volatile int lastMethodLevelConflicts;
    private static volatile int lastOpaqueConflicts;
    /** R2-10：上次对账清除的陈旧配置级禁用条数（重装/卸载场景；报告面）。 */
    private static volatile int lastStaleDisabledPruned;
    /** R2-10：上次对账发现但暂无删除 API 可清除的陈旧目标级决策条数。 */
    private static volatile int lastStaleTargetDecisions;
    /** R3-10：上次对账经 Handler.removeDecisionByFingerprint 物理删除的陈旧目标级决策条数。 */
    private static volatile int lastStaleTargetRemoved;

    private MixinConflictGuard() {
    }

    /** 收集一个组件的全部 mixin 配置（jar 内 *.mixins.json + fabric.mod.json 引用）。 */
    public static void collect(ModArtifact artifact, Path jar) {
        if (artifact == null || jar == null || !Files.isRegularFile(jar)) {
            return;
        }
        List<String> configs = new ArrayList<>(artifact.mixinConfigs);
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String n = je.getName();
                if (!je.isDirectory() && n.endsWith(".mixins.json")
                        && !configs.contains(n)) {
                    configs.add(n);
                }
            }
            for (String cfg : configs) {
                JarEntry e = jf.getJarEntry(cfg);
                if (e == null) {
                    NexusLogger.warn("MixinConflictGuard: " + jar.getFileName()
                            + " references mixin config '" + cfg
                            + "' not present in jar (skipped, mod load continues)");
                    continue;
                }
                String modId = artifact.modId.isEmpty()
                        ? jar.getFileName().toString() : artifact.modId;
                // R5-10：第三方 jar 内声明与内核分片同名的配置 → 以内核为准，不入矩阵
                //（也不做无意义的 ASM 解析）。内核 title 分片是 GUI 红线面，禁用 = 菜单消失；
                // 同名条目一旦入矩阵会遮蔽 BY_NAME 的内核名键，使内核自身注册被第三方的
                // 仲裁败诉态误伤。
                if (isKernelShard(cfg) && !isKernelOwner(modId)) {
                    noteKernelNameShadow(modId, cfg, jar.getFileName().toString());
                    continue;
                }
                parseConfig(jf, e, modId, cfg);
            }
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: cannot read " + jar.getFileName() + ": "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /**
     * 配置入矩阵（parseConfig 与 R2-10 selfTest 合成注册共用登记面；幂等性由
     * 调用方保证——parseConfig 按 jar 内唯一配置名登记，selfTest 用全新合成名）。
     *
     * <p>R5-10：第三方（非内核命名空间）以内核分片名登记 → 以内核为准：不登记、
     * 不遮蔽内核名键（BY_NAME/MATRIX 均不进），仅登记同名声明并打一行
     * {@code [MIXIN-GUARD]}（见 {@link #noteKernelNameShadow}）。内核 title 分片是
     * GUI 红线面，禁用 = 菜单消失——同名第三方条目若入矩阵，会以第三方的仲裁败诉态
     * 污染内核名的禁用判定。</p>
     */
    static void register(MixinConfig cfg) {
        if (cfg == null) {
            return;
        }
        if (isKernelShard(cfg.configName) && !isKernelOwner(cfg.modId)) {
            noteKernelNameShadow(cfg.modId, cfg.configName, null);
            return;
        }
        BY_NAME.put(cfg.configName, cfg);
        for (String t : cfg.targets) {
            MATRIX.computeIfAbsent(t, k -> new ArrayList<>()).add(cfg);
        }
    }

    // ---------------- R5-10：内核分片白名单 / 同名声明处置面 ----------------

    /**
     * 是否内核 mixin 分片（白名单精确名 或 版本化 title 分片命名模式
     * {@code nexus-title-<profile>.mixins.json}）。配置名按资源根级名称精确比较
     * （内核分片均为 jar 根级资源；带路径的同名第三方资源是另一个配置，不在此列）。
     */
    public static boolean isKernelShard(String configName) {
        if (configName == null) {
            return false;
        }
        String n = configName.trim();
        if (KERNEL_MIXIN_CONFIGS.contains(n)) {
            return true;
        }
        return n.length() > KERNEL_TITLE_PREFIX.length() + MIXINS_JSON_SUFFIX.length()
                && n.startsWith(KERNEL_TITLE_PREFIX) && n.endsWith(MIXINS_JSON_SUFFIX);
    }

    /** 内核自身命名空间判定（modId nexus / nexusloader；内核 jar 实际不经 mods/ 扫描）。 */
    private static boolean isKernelOwner(String modId) {
        if (modId == null) {
            return false;
        }
        String m = modId.trim().toLowerCase(java.util.Locale.ROOT);
        for (String k : KERNEL_OWNER_MOD_IDS) {
            if (k.equals(m)) {
                return true;
            }
        }
        return false;
    }

    /**
     * R5-10 第三方同名声明登记（以内核为准）：记入 {@link #KERNEL_NAME_SHADOWS}
     * （门禁据此阻断第三方侧的同名注册）并打一行 {@code [MIXIN-GUARD]} 说明
     * （每 modId::configName 一行，重启不重复刷屏以外的重复调用静默）。
     */
    private static void noteKernelNameShadow(String modId, String configName, String source) {
        KERNEL_NAME_SHADOWS.add(configName);
        String key = modId + "::" + configName;
        if (KERNEL_SHADOW_NOTED.add(key)) {
            NexusLogger.warn("[MIXIN-GUARD] third-party mod '" + modId + "'"
                    + (source == null ? "" : " (" + source + ")")
                    + " declares mixin config '" + configName
                    + "' named like a kernel shard -> kernel shard wins: third-party entry"
                    + " EXCLUDED from conflict matrix/arbitration and its same-name registration"
                    + " is gated (kernel title shard is the GUI red line: disabling it = menu gone)");
        }
    }

    /** R5-10 报告/自检面：本会话观测到的第三方同名声明配置名（排序副本）。 */
    public static List<String> kernelNameShadows() {
        List<String> out = new ArrayList<>(KERNEL_NAME_SHADOWS);
        Collections.sort(out);
        return out;
    }

    /**
     * R5-10 持久化决策表安全读取：<b>决策文件损坏时安全回退——不抛异常、全量放行
     * + WARN</b>。ConflictResolver.init 已对整文件解析失败做 warn+空表；本面补齐
     * 读取侧的两类残余缺口：(a) 快照读取抛出（任何 Throwable）→ 返回空表 + 单次 WARN
     * （空表 = 无任何禁用键 = 全部 mixin 配置放行）；(b) 条目畸变（null 键/值、
     * action 空——Gson 对 {@code {"k": null}} / {@code {"k": {}}} 不报错，但下游
     * {@code d.action} 会 NPE）→ 逐条丢弃 + 单次聚合 WARN（被丢弃条目视为"无决策"
     * = 该配置放行）。绝不抛出。
     */
    static Map<String, ConflictResolver.Decision> safePersistedSnapshot() {
        lastPersistedMalformedEntries = 0;
        lastPersistedReadFailed = false;
        Map<String, ConflictResolver.Decision> raw;
        try {
            raw = ConflictResolver.persistedSnapshot();
        } catch (Throwable t) {
            lastPersistedReadFailed = true;
            if (!persistedUnreadableNoted) {
                persistedUnreadableNoted = true;
                NexusLogger.warn("MixinConflictGuard: persisted conflict decisions UNREADABLE ("
                        + t.getClass().getName() + ": " + t.getMessage()
                        + ") -> safe fallback: no config treated as disabled (all mixin"
                        + " configs pass through); inspect config/nexus-conflicts.json");
            }
            return Collections.emptyMap();
        }
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, ConflictResolver.Decision> out = new LinkedHashMap<>();
        int malformed = 0;
        for (Map.Entry<String, ConflictResolver.Decision> e : raw.entrySet()) {
            String k = e.getKey();
            ConflictResolver.Decision d = e.getValue();
            if (k == null || k.isEmpty() || d == null || d.action == null || d.action.isBlank()) {
                malformed++;
                continue;
            }
            out.put(k, d);
        }
        lastPersistedMalformedEntries = malformed;
        if (malformed > 0 && !persistedMalformedNoted) {
            persistedMalformedNoted = true;
            NexusLogger.warn("MixinConflictGuard: " + malformed + " malformed persisted"
                    + " decision entry/entries ignored (null key/decision or blank action;"
                    + " treated as NO decision -> affected mixin configs pass through);"
                    + " inspect config/nexus-conflicts.json");
        }
        return out;
    }

    /**
     * R5-10 持久化表中是否存在毒化内核分片的配置级 DISABLE_MIXIN 键
     * （{@code MIXIN_TARGET|mixin:<kernelShard>|<anyMod>}）。用于早退放行时的
     * 单次 WARN（条目随后由 {@link #pruneStaleDisables} 对账清除）。
     */
    private static boolean hasPoisonedKernelDisable(String configName) {
        String prefix = "MIXIN_TARGET|mixin:" + configName + "|";
        for (Map.Entry<String, ConflictResolver.Decision> e : safePersistedSnapshot().entrySet()) {
            if (e.getKey().startsWith(prefix)
                    && "DISABLE_MIXIN".equals(e.getValue().action)) {
                return true;
            }
        }
        return false;
    }

    /**
     * R2-10 自检专用：清空矩阵/登记表/禁用缓存（纯 JVM selfTest 隔离生产状态；
     * 生产路径禁用——矩阵只能由 collect() 从真实 mod jar 构建）。
     */
    static void resetMatrixForSelfTest() {
        MATRIX.clear();
        BY_NAME.clear();
        DISABLED_CACHE.clear();
        matrixBuilt = false;
        lastCoExistTargets = 0;
        lastMethodLevelConflicts = 0;
        lastOpaqueConflicts = 0;
        // R5-10：同名声明登记面同步复位（selfTest 跨场景隔离）
        KERNEL_NAME_SHADOWS.clear();
        KERNEL_SHADOW_NOTED.clear();
        KERNEL_GATE_NOTED.clear();
        KERNEL_POISON_NOTED.clear();
    }

    /**
     * 当前扫描在册的全部 modId（目标级决策精化判定的在场依据）。
     * BY_NAME 按配置名键可能被同名配置遮蔽（后注册覆盖），故并入 MATRIX 侧
     * 全量并集——"在当前扫描"以任一登记面出现为准。
     */
    private static Set<String> registeredModIds() {
        Set<String> out = new TreeSet<>();
        for (MixinConfig c : BY_NAME.values()) {
            out.add(c.modId);
        }
        for (List<MixinConfig> cs : MATRIX.values()) {
            for (MixinConfig c : cs) {
                out.add(c.modId);
            }
        }
        return out;
    }

    /** 当前扫描在册的 (modId::configName) 对（配置级禁用陈旧判定用；含 MATRIX 侧并集）。 */
    private static Set<String> registeredConfigKeys() {
        Set<String> out = new TreeSet<>();
        for (MixinConfig c : BY_NAME.values()) {
            out.add(c.modId + "::" + c.configName);
        }
        for (List<MixinConfig> cs : MATRIX.values()) {
            for (MixinConfig c : cs) {
                out.add(c.modId + "::" + c.configName);
            }
        }
        return out;
    }

    /**
     * R2-10 重装场景清理：持久化禁用表与当前扫描对账（analyze() 首步调用，
     * 先于一切 isDisabled 消费）。清理语义：
     *  <ul>
     *   <li><b>配置级键</b>（disableMixin 写入 {@code MIXIN_TARGET|mixin:&lt;configName&gt;|&lt;modId&gt;}）
     *       ——主体 (modId, configName) 不在当前扫描（mod 已卸载/配置已改名）即
     *       经 enableMixin 清除 + RESULT 日志：重装后的会话不再被旧决策压制；</li>
     *   <li><b>目标级键</b>（resolve 写入 {@code MIXIN_TARGET|mixin:&lt;target&gt;|&lt;parties&gt;}）
     *       ——全部当事 mod 离场时条目陈旧：R3-10 起经
     *       {@link MixinConflictHandler#removeDecisionByFingerprint} 按指纹物理删除
     *       （+ RESULT 日志，持久化文件不再只增不减）；删除面不可用时回退旧语义
     *       （仅计数 + 单次聚合 warn）。其禁用效果由 {@link #isDisabled}
     *       精化判定自动失效（对手方全部离场 = 不再压制）。</li>
     *  </ul>
     * 契约：清理发生在启动对账时——卸载后至少启动一次，陈旧禁用即被清除；
     * 卸载与重装之间未启动则旧决策保留（auto 幂等仲裁语义所需，非缺陷）。
     * 幂等；纯 JVM（ConflictResolver 未 init）下 persist 落盘自动跳过。
     *
     * <p>R5-10 加固：(a) <b>内核分片毒化条目自愈</b>——配置级键的 configName 命中
     * 内核分片白名单（{@link #isKernelShard}）的 DISABLE_MIXIN 条目一律清除 + RESULT
     * {@code MIXIN-DISABLE-PRUNED(kernel-shard)}（内核 title 分片是 GUI 红线面，禁用 =
     * 菜单消失；该类条目无论来源——畸变文件/人工编辑/旧版本同名遮蔽——永不生效）；
     * (b) <b>决策文件损坏安全回退</b>——快照经 {@link #safePersistedSnapshot}（读取
     * 抛出 → 空表 + WARN = 全量放行；畸变条目丢弃），对账过程任何 Throwable 被捕获
     * + 单次 WARN，计数归零返回 0，绝不阻断 analyze/boot。</p>
     *
     * @return 本次清除的陈旧配置级禁用条数
     */
    public static int pruneStaleDisables() {
        lastStaleDisabledPruned = 0;
        lastStaleTargetDecisions = 0;
        lastStaleTargetRemoved = 0;
        try {
            int pruned = pruneStaleDisables0();
            lastStaleDisabledPruned = pruned;
            return pruned;
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: pruneStaleDisables failed ("
                    + t.getClass().getName() + ": " + t.getMessage()
                    + ") -> safe fallback: persisted decisions left untouched, no config"
                    + " treated as disabled by this reconciliation step (all mixin configs"
                    + " pass through); inspect config/nexus-conflicts.json");
            return 0;
        }
    }

    private static int pruneStaleDisables0() {
        Map<String, ConflictResolver.Decision> snapshot = safePersistedSnapshot();
        int pruned = 0;
        int staleTargets = 0;
        int staleRemoved = 0;
        if (snapshot.isEmpty()) {
            return 0;
        }
        Set<String> configKeys = registeredConfigKeys();
        Set<String> modIds = registeredModIds();
        for (Map.Entry<String, ConflictResolver.Decision> e : snapshot.entrySet()) {
            String key = e.getKey();
            ConflictResolver.Decision d = e.getValue();
            if (!key.startsWith("MIXIN_TARGET|mixin:") || !"DISABLE_MIXIN".equals(d.action)) {
                continue; // 非混入禁用决策（KEEP_FIRST 等不产生禁用效果）：不动
            }
            String rest = key.substring("MIXIN_TARGET|mixin:".length());
            int bar = rest.lastIndexOf('|');
            if (bar <= 0) {
                continue; // 键形不符（人工编辑的文件等）：保守不动
            }
            String xName = rest.substring(0, bar);
            String partiesField = rest.substring(bar + 1);
            // R5-10：内核分片毒化条目——无论当事 mod 是否在扫描、无论来源标签，一律
            // 清除。内核 title 分片是 GUI 红线面，禁用 = 菜单消失；isRegistrationBlocked
            // / isDisabled 已对内核名早退放行（条目本就不生效），此处把文件里的毒化
            // 条目物理清掉，避免持续误导诊断。
            if (isKernelShard(xName) && partiesField.indexOf(',') < 0) {
                ConflictResolver.enableMixin(partiesField, xName);
                pruned++;
                NexusLogger.result("MIXIN-DISABLE-PRUNED(kernel-shard): " + partiesField + " :: "
                        + xName + " is a kernel shard (GUI red line: disabling the title shard"
                        + " = menu gone) and is never arbitrable -> poisoned persisted entry"
                        + " cleared");
                continue;
            }
            // 配置级键形（disableMixin 写入）：xName=configName、parties=单一 modId。
            // 识别面：.json 后缀（目标类名不可能）+ decidedBy 标签（user-menu/
            // reconcile-auto——后者是 R1-10 REQ2 落地后的预期标签，见 REQUESTS）。
            boolean configShaped = xName.endsWith(".json")
                    || "user-menu".equals(d.decidedBy) || "reconcile-auto".equals(d.decidedBy);
            if (configShaped) {
                String modId = partiesField;
                if (!modId.isEmpty() && !configKeys.contains(modId + "::" + xName)) {
                    ConflictResolver.enableMixin(modId, xName);
                    pruned++;
                    NexusLogger.result("MIXIN-DISABLE-PRUNED(stale): " + modId + " :: " + xName
                            + " not in current scan (mod removed or config renamed on"
                            + " reinstall) -> persisted decision cleared");
                }
            } else {
                // 目标级键形（resolve 持久化）：全部当事 mod 离场 = 永不再现的陈旧决策
                boolean anyPresent = false;
                for (String p : partiesField.split(",")) {
                    if (modIds.contains(p)) {
                        anyPresent = true;
                        break;
                    }
                }
                if (!anyPresent) {
                    staleTargets++;
                    // R3-10（R2-10 REQUESTS 3b 落地）：全部当事方离场 = 永不再现的
                    // 陈旧决策，经 Handler.removeDecisionByFingerprint 按指纹物理
                    // 删除（重装清理精细面）——持久化文件不再只增不减；删除面
                    // 不可用（反射桥失效等）时回退旧计数+告警语义。
                    if (MixinConflictHandler.removeDecisionByFingerprint(key) > 0) {
                        staleRemoved++;
                        NexusLogger.result("MIXIN-DECISION-REMOVED(stale-target): " + key
                                + " (all parties absent from current scan; removed by fingerprint)");
                    }
                }
            }
        }
        if (pruned > 0) {
            refreshDisabled();
        }
        if (staleTargets > staleRemoved) {
            NexusLogger.warn("MixinConflictGuard: " + (staleTargets - staleRemoved)
                    + " stale target-level mixin decision(s) (all parties absent from"
                    + " current scan) could NOT be deleted (fingerprint removal"
                    + " unavailable — see MixinConflictHandler.removeDecisionByFingerprint);"
                    + " they stay inert (isDisabled refinement never matches an absent party)");
        }
        lastStaleDisabledPruned = pruned;
        lastStaleTargetDecisions = staleTargets;
        lastStaleTargetRemoved = staleRemoved;
        return pruned;
    }

    /**
     * R2-10 会话内执行面查询（SA-2.1 配置插件/注册钩子接线用）：按配置名单查
     * 禁用态。IMixinConfigPlugin 侧只有配置名上下文（onLoad 注入），modId 由
     * 注册表补齐。未知配置名返回 false（放行，交由上游防线）。
     */
    public static boolean isDisabledConfig(String configName) {
        if (isKernelShard(configName)) {
            return false; // R5-10：内核分片永不禁用（GUI 红线面）
        }
        MixinConfig c = configName == null ? null : BY_NAME.get(configName);
        return c != null && isDisabled(c.modId, c.configName);
    }

    /**
     * R3-10 织入跳过门禁（MixinSupport.addConfig 在 Mixins.addConfiguration
     * 之前调用；boot 次序时序契约见 MixinSupport.addConfig 注释）。语义：
     *  <ul>
     *   <li><b>R5-10 内核分片白名单早退</b>（先于矩阵与持久化键查询）：<b>内核 title
     *       分片是 GUI 红线面，禁用 = 菜单消失</b>——nexus.mixins.json /
     *       nexus-title-*.mixins.json / nexus-server-obf.mixins.json /
     *       nexus-presence.mixins.json 永不被任何持久化决策（菜单手禁 / 仲裁败方 /
     *       畸变或人工编辑的条目）阻断注册，恒放行；唯一例外是"第三方同名声明且
     *       内核本会话未注册该分片"的注册尝试（以内核为准，见
     *       {@link #kernelShardBlockedForThirdParty}）；</li>
     *   <li><b>矩阵已知配置</b>（当前扫描在册）→ {@link #isDisabled} 全语义：
     *       持久化配置级禁用 + 目标级决策（对手方在场的精化判定）；</li>
     *   <li><b>矩阵未知配置</b>（boot 早期矩阵未建）→ 持久化配置级键直查
     *       （{@code MIXIN_TARGET|mixin:<configName>|<modId>}，任意当事 modId，
     *       action=DISABLE_MIXIN）。目标级键以目标类名为键、无法从配置名反查，
     *       矩阵未知时不判定（返回 false 放行）——内核分片恒为仲裁胜方
     *       （MixinConflictHandler 内建优先序），从不产生目标级败诉键。</li>
     *  </ul>
     * 未知/空/非 .json 键形配置名返回 false（放行，交由上游防线）。实时语义：
     *  菜单 enableMixin 回滚即刻生效（R2-10 契约）。
     *  R5-10：持久化表经 {@link #safePersistedSnapshot} 读取——决策文件损坏时
     *  安全回退（不抛异常、全量放行 + WARN）。
     */
    public static boolean isRegistrationBlocked(String configName) {
        if (configName == null || configName.isEmpty()) {
            return false;
        }
        // R5-10 内核分片早退：内核 title 分片是 GUI 红线面，禁用 = 菜单消失。
        // 必须先于 BY_NAME（第三方同名条目可能遮蔽内核名键）与持久化键直查——
        // 持久化文件里任何针对内核名的 DISABLE_MIXIN 条目一律忽略（analyze() 对账清除）。
        if (isKernelShard(configName)) {
            return kernelShardBlockedForThirdParty(configName);
        }
        MixinConfig known = BY_NAME.get(configName);
        if (known != null) {
            return isDisabled(known.modId, known.configName);
        }
        if (!configName.endsWith(".json")) {
            return false; // 配置名键形不符（目标类名形）：无矩阵上下文不猜
        }
        String prefix = "MIXIN_TARGET|mixin:" + configName + "|";
        for (Map.Entry<String, ConflictResolver.Decision> e
                : safePersistedSnapshot().entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(prefix) || !"DISABLE_MIXIN".equals(e.getValue().action)) {
                continue;
            }
            String modId = key.substring(prefix.length());
            // 只认配置级键形：当事方字段必须是单一 modId（无 '|'、无 ','——
            // 目标级键形 MIXIN_TARGET|mixin:<target>|<parties> 的 parties 含
            // 逗号，且目标类名不以 .json 结尾，天然被双重排除）。
            if (!modId.isEmpty() && modId.indexOf('|') < 0 && modId.indexOf(',') < 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * R5-10 内核分片名的门禁分支（{@link #isRegistrationBlocked} 白名单早退面）。
     * 返回 false = 放行（内核自身注册的常态）；唯一返回 true 的情形是
     * <b>第三方同名声明 + 内核本会话未注册该分片</b>——以内核为准：第三方不得借
     * 内核名把内核按宿主配置刻意不注册的分片（如混淆宿主上的 nexus-title-mojmap）
     * 拉入 transformer 会话（同名资源由内核 classloader 优先解析 = 注册的是内核分片，
     * 目标不可见会 PREPARE 毒化；见 MixinSupport.boot 的分片注册门控）。
     * 三重保护确保内核自身注册永不被此分支误伤：
     *  <ol>
     *   <li>无第三方同名声明（KERNEL_NAME_SHADOWS 不含）→ 恒放行；</li>
     *   <li>调用发生在 MixinSupport.boot() 同步区内（内核分片注册的唯一调用点，
     *       持有 MixinSupport.class 监视器）→ 恒放行；</li>
     *   <li>内核已注册该分片（MixinSupport 注册账本含该名）→ 放行（第三方同名
     *       注册由 addConfig 幂等面吸收，不会重复进入会话）。</li>
     *  </ol>
     * 另：持久化表存在针对内核名的 DISABLE_MIXIN 条目时打一行 WARN（条目被忽略，
     * 随后由 {@link #pruneStaleDisables} 清除）——内核 title 分片是 GUI 红线面，
     * 禁用 = 菜单消失，此类条目永不做数。
     */
    private static boolean kernelShardBlockedForThirdParty(String configName) {
        if (hasPoisonedKernelDisable(configName) && KERNEL_POISON_NOTED.add(configName)) {
            NexusLogger.warn("[MIXIN-GUARD] kernel shard '" + configName
                    + "' has a persisted DISABLE_MIXIN entry -> IGNORED (kernel title shard"
                    + " is the GUI red line: disabling it = menu gone); shard registers"
                    + " unconditionally and the poisoned entry is pruned on next analyze()");
        }
        if (!KERNEL_NAME_SHADOWS.contains(configName)) {
            return false;
        }
        if (Thread.holdsLock(MixinSupport.class)) {
            return false; // 内核 boot() 同步区内注册：内核自身，恒放行
        }
        boolean kernelRegistered;
        try {
            kernelRegistered = MixinSupport.registeredConfigsSnapshot().contains(configName);
        } catch (Throwable t) {
            kernelRegistered = false; // 账本不可读：按"未注册"处理（下方仍受同名声明前置约束）
        }
        if (kernelRegistered) {
            return false;
        }
        if (KERNEL_GATE_NOTED.add(configName)) {
            NexusLogger.warn("[MIXIN-GUARD] same-name registration of kernel shard '"
                    + configName + "' by a third-party mod BLOCKED -> kernel shard wins"
                    + " (the kernel did not register this shard on the current host by"
                    + " design; a third-party declaration must not pull it into the"
                    + " transformer session — kernel title shard is the GUI red line)");
        }
        return true;
    }

    /**
     * 解析单个 mixin 配置（sponge MixinConfig JSON）。
     * 任何格式问题（根非对象 / 字段类型不符 / 单条目类型不符）都按
     * 条目粒度跳过并 warn，绝不抛出阻断 mod 加载。
     */
    private static void parseConfig(JarFile jf, JarEntry entry, String modId, String name) {
        try (InputStream in = jf.getInputStream(entry)) {
            JsonElement root = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            if (root == null || !root.isJsonObject()) {
                NexusLogger.warn("MixinConflictGuard: cannot parse " + name
                        + ": root is " + (root == null ? "null" : root.getClass().getSimpleName())
                        + " (object expected, config skipped)");
                return;
            }
            JsonObject o = root.getAsJsonObject();
            int priority = o.has("priority") && o.get("priority").isJsonPrimitive()
                    && o.get("priority").getAsJsonPrimitive().isNumber()
                    ? o.get("priority").getAsInt() : 1000;
            MixinConfig cfg = new MixinConfig(modId, name, priority);
            // (a) 显式 targets 数组（非标准声明面）
            if (o.has("targets") && o.get("targets").isJsonArray()) {
                JsonArray arr = o.getAsJsonArray("targets");
                for (int i = 0; i < arr.size(); i++) {
                    JsonElement el = arr.get(i);
                    if (el != null && el.isJsonPrimitive()
                            && el.getAsJsonPrimitive().isString()) {
                        cfg.targets.add(el.getAsString());
                    } else {
                        NexusLogger.warn("MixinConflictGuard: " + name
                                + " targets[" + i + "] is not a string (entry skipped)");
                    }
                }
            }
            // (b) 标准面：package + mixins/client/server 类清单 -> @Mixin 注解真目标
            String pkg = o.has("package") && o.get("package").isJsonPrimitive()
                    && o.get("package").getAsJsonPrimitive().isString()
                    ? o.get("package").getAsString() : null;
            List<String> mixinClasses = new ArrayList<>();
            readStringArray(o, "mixins", name, mixinClasses);
            readStringArray(o, "client", name, mixinClasses);
            readStringArray(o, "server", name, mixinClasses);
            if (pkg != null) {
                String prefix = pkg.replace('.', '/') + "/";
                // 包内全部 class（清单遗漏的嵌套类兜底；同时为 (c) 兜底备料）
                List<String> pkgClasses = new ArrayList<>();
                Enumeration<JarEntry> entries = jf.entries();
                while (entries.hasMoreElements()) {
                    JarEntry je = entries.nextElement();
                    String n = je.getName();
                    if (!je.isDirectory() && n.startsWith(prefix) && n.endsWith(".class")) {
                        String cls = n.substring(prefix.length(), n.length() - 6);
                        pkgClasses.add(cls);
                    }
                }
                for (String cls : pkgClasses) {
                    if (!mixinClasses.contains(cls)) {
                        mixinClasses.add(cls);
                    }
                }
                for (String cls : mixinClasses) {
                    parseMixinClass(jf, prefix + cls + ".class", cfg);
                }
                // (c) 兜底：注解目标全无（不透明配置）—— 退回原始类名登记
                if (cfg.targets.isEmpty() && !pkgClasses.isEmpty()) {
                    for (String cls : pkgClasses) {
                        cfg.targets.add(pkg.replace('.', '/') + "/" + cls);
                    }
                }
            }
            if (!cfg.targets.isEmpty()) {
                register(cfg);
                NexusLogger.info("MixinGuard: " + modId + " config=" + name
                        + " priority=" + priority + " targets=" + cfg.targets.size()
                        + " methodWeaves=" + countWeaves(cfg)
                        + (cfg.methodWeaves.isEmpty() ? " (opaque)" : ""));
            } else {
                NexusLogger.warn("MixinConflictGuard: " + name + " of " + modId
                        + " yields no targets (not registered to matrix)");
            }
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: cannot parse " + name + ": "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** 读字符串数组（mixins/client/server）；非字符串条目逐条跳过 + warn。 */
    private static void readStringArray(JsonObject o, String member, String name, List<String> out) {
        if (!o.has(member) || !o.get(member).isJsonArray()) {
            return;
        }
        JsonArray arr = o.getAsJsonArray(member);
        for (int i = 0; i < arr.size(); i++) {
            JsonElement el = arr.get(i);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                out.add(el.getAsString());
            } else {
                NexusLogger.warn("MixinConflictGuard: " + name
                        + " " + member + "[" + i + "] is not a string (entry skipped)");
            }
        }
    }

    /**
     * 解析单个 mixin 类字节码：@Mixin(value/targets) 注解真目标入矩阵，
     * 方法注解（@Inject/@Overwrite/... ）提取方法级织入面。
     * sponge 全系注解为 RetentionPolicy.CLASS —— 落在 invisibleAnnotations，
     * 两个注解面都查。读不到/无注解返回 0（不透明，由调用方兜底），绝不抛出。
     */
    private static int parseMixinClass(JarFile jf, String entryName, MixinConfig cfg) {
        JarEntry e = jf.getJarEntry(entryName);
        if (e == null) {
            return 0;
        }
        try (InputStream in = jf.getInputStream(e)) {
            ClassNode cn = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(cn,
                    ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            List<AnnotationNode> classAnnotations = annotationsOf(cn.invisibleAnnotations,
                    cn.visibleAnnotations);
            List<String> mixinTargets = new ArrayList<>();
            for (AnnotationNode an : classAnnotations) {
                if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(an.desc)
                        || an.values == null) {
                    continue;
                }
                for (int i = 0; i + 1 < an.values.size(); i += 2) {
                    String key = (String) an.values.get(i);
                    Object val = an.values.get(i + 1);
                    if ("value".equals(key)) {
                        collectClassRefs(val, mixinTargets);
                    } else if ("targets".equals(key)) {
                        collectStringRefs(val, mixinTargets);
                    }
                }
            }
            if (mixinTargets.isEmpty()) {
                return 0;
            }
            for (String t : mixinTargets) {
                if (!cfg.targets.contains(t)) {
                    cfg.targets.add(t);
                }
            }
            if (cn.methods != null) {
                for (MethodNode m : cn.methods) {
                    collectMethodWeaves(m, annotationsOf(m.invisibleAnnotations,
                            m.visibleAnnotations), cfg, mixinTargets);
                }
            }
            return 1;
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: cannot read mixin class " + entryName
                    + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
            return 0;
        }
    }

    /**
     * 方法级织入面采集：以**目标方法名**为键（不是 mixin 自身方法名）。
     * 显式选择器（@Inject(method=...)/@Redirect/@ModifyArg/... 的 method 属性）
     * 支持 "tick" / "tick()V" / "net.example.Host.tick()V" / ';'-多选择器；
     * 无显式选择器（@Overwrite/@Accessor/@Invoker）时 mixin 方法名即目标名。
     */
    private static void collectMethodWeaves(MethodNode m, List<AnnotationNode> annotations,
            MixinConfig cfg, List<String> mixinTargets) {
        for (AnnotationNode an : annotations) {
            String kind = WEAVE_KINDS.get(an.desc);
            if (kind == null) {
                continue;
            }
            List<String> names = targetMethodNames(annotationValue(an, "method"));
            if (names.isEmpty()) {
                names = new ArrayList<>();
                names.add(m.name);
            }
            for (String t : mixinTargets) {
                Map<String, Set<String>> byMethod =
                        cfg.methodWeaves.computeIfAbsent(t, k -> new LinkedHashMap<>());
                for (String mn : names) {
                    byMethod.computeIfAbsent(mn, k -> new LinkedHashSet<>()).add(kind);
                }
            }
        }
    }

    /** 注解键值读取（values 为 [k1,v1,k2,v2,...] 交替表）。 */
    private static Object annotationValue(AnnotationNode an, String key) {
        if (an.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < an.values.size(); i += 2) {
            if (key.equals(an.values.get(i))) {
                return an.values.get(i + 1);
            }
        }
        return null;
    }

    /**
     * method 选择器 -> 目标方法名集合。
     * "tick" -> tick；"tick()V" -> tick；"a.b.Host.tick(Lfoo/Bar;)V" -> tick；
     * "tick;stop" -> [tick, stop]（多选择器：仅切分括号外的 ';'，
     * 描述符内的 Lfoo/Bar; 不切）。
     */
    private static List<String> targetMethodNames(Object methodValue) {
        List<String> raw = new ArrayList<>();
        collectStringRefs(methodValue, raw);
        List<String> out = new ArrayList<>();
        for (String sel : raw) {
            if (sel == null || sel.isEmpty()) {
                continue;
            }
            for (String seg : splitSelectors(sel)) {
                String s = seg.trim();
                int paren = s.indexOf('(');
                if (paren >= 0) {
                    s = s.substring(0, paren);
                }
                int dot = s.lastIndexOf('.');
                if (dot >= 0) {
                    s = s.substring(dot + 1);
                }
                if (!s.isEmpty() && !out.contains(s)) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    /** 选择器切分：括号外 ';' 才是分隔符（括号内的是描述符 Lfoo/Bar;）。 */
    private static List<String> splitSelectors(String sel) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < sel.length(); i++) {
            char c = sel.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            }
            if (c == ';' && depth == 0) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    /** 合并不可见（RetentionPolicy.CLASS，sponge 全系在此）与可见注解面。 */
    private static List<AnnotationNode> annotationsOf(List<AnnotationNode> invisible,
            List<AnnotationNode> visible) {
        List<AnnotationNode> out = new ArrayList<>();
        if (invisible != null) {
            out.addAll(invisible);
        }
        if (visible != null) {
            out.addAll(visible);
        }
        return out;
    }

    /** @Mixin(value=...) 类引用（ASM 以 Type 交付，防御性兼容描述符字符串）。 */
    private static void collectClassRefs(Object val, List<String> out) {
        if (val instanceof List) {
            for (Object x : (List<?>) val) {
                collectClassRefs(x, out);
            }
        } else if (val instanceof org.objectweb.asm.Type) {
            out.add(((org.objectweb.asm.Type) val).getClassName());
        } else if (val instanceof String) {
            String s = (String) val;
            if (s.startsWith("L") && s.endsWith(";")) {
                s = s.substring(1, s.length() - 1);
            }
            out.add(s.replace('/', '.'));
        }
    }

    /** @Mixin(targets=...) 字符串引用（混淆名照录，供翻译管线核对）。 */
    private static void collectStringRefs(Object val, List<String> out) {
        if (val instanceof List) {
            for (Object x : (List<?>) val) {
                collectStringRefs(x, out);
            }
        } else if (val instanceof String) {
            out.add(((String) val).replace('/', '.'));
        }
    }

    private static int countWeaves(MixinConfig cfg) {
        int n = 0;
        for (Map<String, Set<String>> w : cfg.methodWeaves.values()) {
            n += w.size();
        }
        return n;
    }

    /**
     * 分析冲突矩阵（判定优先级见类注释）。
     * 幂等：已有持久化决策的冲突只返回（内核 resolve() 自动应用并记 RESOLVED），
     * 不再入 PENDING —— 重启后不重复报告/询问。
     */
    public static List<ConflictResolver.Conflict> analyze() {
        // R2-10 重装场景清理（先于一切 isDisabled 消费）：持久化禁用表与当前
        // 扫描对账——mod 已不在/配置已改名的陈旧禁用即刻清除，绝不压制重装后
        // 的新会话；目标级陈旧决策计数 + 精化判定（见 pruneStaleDisables）。
        pruneStaleDisables();
        List<ConflictResolver.Conflict> conflicts = new ArrayList<>();
        int coExist = 0;
        int methodLevel = 0;
        int opaque = 0;
        for (Map.Entry<String, List<MixinConfig>> e : MATRIX.entrySet()) {
            String target = e.getKey();
            // 持久化禁用清单自动应用：被禁配置不作为冲突当事方
            Map<String, List<MixinConfig>> byMod = new TreeMap<>();
            for (MixinConfig c : e.getValue()) {
                if (isKernelShard(c.configName)) {
                    continue; // R5-10 兜底：内核分片永不为仲裁当事方（register 已排除同名第三方）
                }
                if (isDisabled(c.modId, c.configName)) {
                    continue;
                }
                byMod.computeIfAbsent(c.modId, k -> new ArrayList<>()).add(c);
            }
            if (byMod.size() < 2) {
                continue; // 同一 mod 的多配置不算跨组件冲突；仅剩单租户（其余被禁）亦无冲突
            }
            List<String> parties = new ArrayList<>(byMod.keySet());
            MethodScan scan = scanWeaves(target, byMod);
            String evidence;
            if (scan.evidence != null) {
                evidence = scan.evidence;
                methodLevel++;
            } else if (!scan.anyData) {
                evidence = "class-level co-tenancy (no method-level weave data; conservative arbitration)";
                opaque++;
            } else {
                // 仅可链式织入：顺序注入共存，不仲裁（@Inject 处理器链语义）
                coExist++;
                NexusLogger.info("MIXIN-GUARD: target=" + target + " parties=" + parties
                        + " -> CO-EXIST (chainable weaves only, handlers chain sequentially)");
                continue;
            }
            StringBuilder detail = new StringBuilder();
            detail.append("target=").append(target);
            detail.append(" priorities=");
            for (List<MixinConfig> cs : byMod.values()) {
                detail.append(cs.get(0).modId).append('(').append(cs.get(0).priority).append(") ");
            }
            detail.append("evidence=").append(evidence);
            ConflictResolver.Conflict c = new ConflictResolver.Conflict(
                    ConflictResolver.Type.MIXIN_TARGET,
                    "mixin:" + target,
                    parties,
                    detail.toString());
            if (ConflictResolver.hasPersistedDecision(c)) {
                NexusLogger.info("MIXIN-GUARD: " + c.fingerprint()
                        + " already decided (persisted) -> auto-apply, not re-recorded");
            } else {
                ConflictResolver.record(c);
            }
            conflicts.add(c);
        }
        lastCoExistTargets = coExist;
        lastMethodLevelConflicts = methodLevel;
        lastOpaqueConflicts = opaque;
        matrixBuilt = true;
        if (!MATRIX.isEmpty()) {
            NexusLogger.result("MIXIN-MATRIX: " + MATRIX.size() + " targets, "
                    + conflicts.size() + " cross-mod conflicts detected (" + coExist
                    + " co-exist injector-only targets, " + methodLevel
                    + " method-level, " + opaque + " opaque; see CONFLICT-*)");
        }
        // R1-10 调和层接管（-Dnexus.mixin.conflict=auto|strict|user，默认 auto）。
        // strict：冲突清单直接抛 MixinConflictHandler.MixinConflictException
        //（boot 显式失败，消息列出双方与目标）；auto：内建优先 > priority >
        // 登记序保留首方，败方 disableMixin 持久化禁用 + RESULT 日志；user：
        // 列出冲突并移交 ConflictResolver 交互/菜单通道。auto 仲裁后败方自动
        // 退出下次 analyze() 的当事方集合（幂等）。
        MixinConflictHandler.reconcile(conflicts);
        return conflicts;
    }

    /** 方法级排他碰撞扫描结果。evidence 非空 = 真冲突证据；anyData=false = 完全不透明。 */
    private static final class MethodScan {
        final boolean anyData;
        final String evidence;

        MethodScan(boolean anyData, String evidence) {
            this.anyData = anyData;
            this.evidence = evidence;
        }
    }

    /**
     * 扫描同一 target 上各配置的方法织入面：
     *  - 排他织入（overwrite/redirect/modify 家族）同方法上出现 2 个及以上
     *    不同 mod -> 真冲突（排他织入彼此不能共存，无论种类是否相同）；
     *  - 全部为可链式织入 -> 共存（anyData=true, evidence=null）；
     *  - 任一配置无方法级数据 -> 不可证明安全（anyData=false，上层保守仲裁）。
     */
    private static MethodScan scanWeaves(String target, Map<String, List<MixinConfig>> byMod) {
        boolean allHaveData = true;
        // method -> mod -> 排他织入种类（仅排他织入）
        Map<String, Map<String, Set<String>>> exclusive = new TreeMap<>();
        for (Map.Entry<String, List<MixinConfig>> me : byMod.entrySet()) {
            for (MixinConfig c : me.getValue()) {
                Map<String, Set<String>> weaves = c.methodWeaves.get(target);
                if (weaves == null) {
                    allHaveData = false;
                    continue;
                }
                for (Map.Entry<String, Set<String>> w : weaves.entrySet()) {
                    for (String kind : w.getValue()) {
                        if (CHAINABLE_WEAVES.contains(kind)) {
                            continue;
                        }
                        exclusive.computeIfAbsent(w.getKey(), k -> new TreeMap<>())
                                .computeIfAbsent(me.getKey(), k -> new TreeSet<>()).add(kind);
                    }
                }
            }
        }
        if (!allHaveData) {
            return new MethodScan(false, null);
        }
        for (Map.Entry<String, Map<String, Set<String>>> em : exclusive.entrySet()) {
            Map<String, Set<String>> modKinds = em.getValue();
            if (modKinds.size() < 2) {
                continue;
            }
            StringBuilder kinds = new StringBuilder();
            for (Map.Entry<String, Set<String>> mk : modKinds.entrySet()) {
                if (kinds.length() > 0) {
                    kinds.append(' ');
                }
                kinds.append(mk.getKey()).append(':').append(mk.getValue());
            }
            return new MethodScan(true, "exclusive weave collision: method="
                    + em.getKey() + " " + kinds);
        }
        return new MethodScan(true, null);
    }

    /**
     * R1-10：织入种类是否可链式共存（@Inject 处理器链 / @Accessor / @Invoker /
     * WrapOperation）。MixinConflictHandler 方法级冲突判定共用此语义，避免双处漂移。
     */
    static boolean isChainableWeave(String kind) {
        return CHAINABLE_WEAVES.contains(kind);
    }

    /**
     * 配置当前是否被禁用（持久化决策自动应用路径）。
     * R5-10：内核分片白名单早退——内核 title 分片是 GUI 红线面，禁用 = 菜单消失，
     * 任何持久化键/目标级决策对内核名恒返回 false；持久化表查询全程容错
     * （读取抛出 → 视为未禁用 = 放行 + 单次 WARN）。
     */
    public static boolean isDisabled(String modId, String configName) {
        if (isKernelShard(configName)) {
            return false; // R5-10：内核分片永不禁用（GUI 红线面）
        }
        String mid = modId == null ? "" : modId;
        String key = mid + "::" + configName;
        Boolean cached = DISABLED_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        boolean disabled;
        try {
            disabled = ConflictResolver.mixinDisabled(mid, configName);
        } catch (Throwable t) {
            disabled = false; // 决策表不可读：安全回退 = 放行
            if (!persistedDisabledLookupNoted) {
                persistedDisabledLookupNoted = true;
                NexusLogger.warn("MixinConflictGuard: mixinDisabled lookup failed ("
                        + t.getClass().getName() + ": " + t.getMessage()
                        + ") -> safe fallback: config treated as NOT disabled (passes through)");
            }
        }
        if (!disabled) {
            // v9.1-t3M 修复：自动仲裁键按 target 持久化（与 configName 键断裂）——
            // 该 config 覆盖的任一 target 上本 mod 仲裁败诉即视为禁用。
            // R2-10 精化：改走 disabledByTargetDecision——对手方全部离场（卸载/
            // 重装）的陈旧目标级决策不再压制唯一幸存者（原 mixinDisabledByTarget
            // 盲信持久化条目，败方会被早已卸载的对手方永久禁用）。
            for (Map.Entry<String, List<MixinConfig>> e : MATRIX.entrySet()) {
                for (MixinConfig c : e.getValue()) {
                    if (configName.equals(c.configName) && mid.equals(c.modId)
                            && disabledByTargetDecision(mid, e.getKey())) {
                        disabled = true;
                        break;
                    }
                }
                if (disabled) {
                    break;
                }
            }
        }
        DISABLED_CACHE.put(key, disabled);
        return disabled;
    }

    /**
     * R2-10 目标级禁用精化判定（替代直调 {@link ConflictResolver#mixinDisabledByTarget}
     * 的盲信持久化条目）。一条 {@code MIXIN_TARGET|mixin:<target>|<parties>} 禁用决策
     * 对 modId 生效的前提 = 决策的<b>其他</b>当事 mod 至少一个仍在当前扫描（冲突
     * 仍可能再现）。败方成为唯一幸存者（对手方全部卸载/重装消失）时自动解禁——
     * 不再被早已离开的对手方留下的决策永久压制。决策不存在或无其他当事方在
     * 场时返回 false。语义与原 mixinDisabledByTarget 在"对手方在场"时完全一致
     * （严格子集收紧：仅解除对手方全离场场景）。
     */
    private static boolean disabledByTargetDecision(String modId, String target) {
        String prefix = "MIXIN_TARGET|mixin:" + target + "|";
        Set<String> present = registeredModIds();
        for (Map.Entry<String, ConflictResolver.Decision> e
                : safePersistedSnapshot().entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(prefix)) {
                continue;
            }
            ConflictResolver.Decision d = e.getValue();
            if (d == null || !"DISABLE_MIXIN".equals(d.action) || modId.equals(d.winner)) {
                continue;
            }
            boolean self = false;
            boolean otherPresent = false;
            for (String p : key.substring(prefix.length()).split(",")) {
                if (modId.equals(p)) {
                    self = true;
                } else if (present.contains(p)) {
                    otherPresent = true;
                }
            }
            if (self && otherPresent) {
                return true;
            }
        }
        return false;
    }

    /** 菜单 / 交互路径改写后刷新缓存。 */
    public static void refreshDisabled() {
        DISABLED_CACHE.clear();
    }

    public static Map<String, List<MixinConfig>> matrixSnapshot() {
        return new TreeMap<>(MATRIX);
    }

    public static List<MixinConfig> configsOf(String modId) {
        List<MixinConfig> out = new ArrayList<>();
        for (MixinConfig c : BY_NAME.values()) {
            if (c.modId.equals(modId)) {
                out.add(c);
            }
        }
        return out;
    }

    public static List<String> transformFailures() {
        synchronized (TRANSFORM_FAILURES) {
            return new ArrayList<>(TRANSFORM_FAILURES);
        }
    }

    /** R1-10：transform 失败台账条数（含被有界截断前的首因记录）。 */
    public static int transformFailureCount() {
        synchronized (TRANSFORM_FAILURES) {
            return TRANSFORM_FAILURES.size();
        }
    }

    /** R1-10：已失败（降级原字节码直通）的不同类数。 */
    public static int transformFailureClassCount() {
        return FAILED_CLASSES.size();
    }

    /** R1-10：mixin 变换管线是否已被熔断（毒化会话降级态）。 */
    public static boolean pipelineDegraded() {
        return pipelineDegraded;
    }

    /**
     * 熔断阈值：不同类失败数达到阈值即判定底层 transformer 会话毒化。
     * -Dnexus.mixin.breakerThreshold 覆盖（默认 8；&lt;=0 关闭熔断）。
     */
    private static int breakerThreshold() {
        String v = System.getProperty("nexus.mixin.breakerThreshold");
        if (v == null) {
            return 8;
        }
        try {
            int n = Integer.parseInt(v.trim());
            return n <= 0 ? Integer.MAX_VALUE : n;
        } catch (NumberFormatException e) {
            NexusLogger.warn("MixinConflictGuard: bad -Dnexus.mixin.breakerThreshold='"
                    + v + "' (int expected) -> default 8");
            return 8;
        }
    }

    public static boolean matrixBuilt() {
        return matrixBuilt;
    }

    /**
     * 事中防护（F4 核心）：MixinSupport.transform 的永不崩溃包装（R1-10 强化）。
     *
     * 降级路径（14:10 真实日志教训：一个 mixin PREPARE 失败曾令整个配置对后续
     * 所有类失效——transformer 会话级毒化）：
     *  1. 逐类单次告警：某类首次织入失败才落完整堆栈（首因永不吞）；该类后续
     *     变换直接返回原字节码，不再重试、不再刷屏；
     *  2. 全局熔断：不同类失败数达阈值（默认 8，-Dnexus.mixin.breakerThreshold
     *     覆盖，&lt;=0 关闭）即判定会话毒化——熔断后所有变换原字节码直通 +
     *     单次聚合告警（不再逐类刷 ERROR、不再反复敲打已毒化的 transformer；
     *     宿主存活优先，毒化态经 pipelineDegraded()/报告暴露）；
     *  3. 台账线程安全且有界（旧无界 ArrayList 并发 add 可自爆，反而毒化类装载）。
     *
     * 契约不变：永不抛出、永不返回 null；失败一律返回未织入的原始字节码。
     */
    public static byte[] safeTransform(String className, byte[] bytes, String modId) {
        if (bytes == null) {
            return bytes;
        }
        if (pipelineDegraded) {
            return bytes; // 熔断直通：原字节码返回（毒化会话不再被敲打）
        }
        if (FAILED_CLASSES.contains(className)) {
            return bytes; // 该类已失败过：单次告警语义，直接降级
        }
        try {
            return MixinSupport.transform(className, bytes);
        } catch (Throwable t) {
            if (!FAILED_CLASSES.add(className)) {
                // 并发同抢：先到线程已完成告警，其余线程静默降级
                return bytes;
            }
            String diag = "safeTransform(" + className + ", mod=" + modId + "): mixin apply "
                    + "FAILED -> falling back to un-woven bytecode (host kept alive): "
                    + t.getClass().getName() + ": " + t.getMessage();
            recordFailure(diag);
            NexusLogger.error("MIXIN-CONFLICT-GUARD: " + diag, t);
            if (FAILED_CLASSES.size() >= breakerThreshold()) {
                tripBreaker();
            }
            return bytes;
        }
    }

    /** 有界台账写入（首因优先保留；满后单次标注）。 */
    private static void recordFailure(String diag) {
        synchronized (TRANSFORM_FAILURES) {
            if (TRANSFORM_FAILURES.size() < FAILURE_LEDGER_CAP) {
                TRANSFORM_FAILURES.add(diag);
            } else if (!failureLedgerFullNoted) {
                failureLedgerFullNoted = true;
                TRANSFORM_FAILURES.add("(failure ledger full at " + FAILURE_LEDGER_CAP
                        + "; further diagnostics suppressed — see MIXIN-CONFLICT-GUARD lines)");
            }
        }
    }

    /** 熔断（单次聚合告警；幂等）。 */
    private static void tripBreaker() {
        synchronized (MixinConflictGuard.class) {
            if (pipelineDegraded) {
                return;
            }
            pipelineDegraded = true;
        }
        NexusLogger.error("MIXIN-CONFLICT-GUARD: mixin pipeline DEGRADED (circuit breaker OPEN): "
                + FAILED_CLASSES.size() + " distinct classes failed transform — underlying "
                + "transformer session poisoned (14:10 lesson: one mixin PREPARE failure can "
                + "kill a whole config for every subsequent class). All further transforms now "
                + "return original bytecode with this single aggregate warning (host stays "
                + "alive). Locate/disable the offending mixin config, or take over with "
                + "-Dnexus.mixin.conflict=auto|strict|user.", null);
    }

    /** 报告序列化。 */
    public static Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("targetsTracked", MATRIX.size());
        m.put("configs", BY_NAME.size());
        m.put("conflictsFound", ConflictResolver.pending().size());
        m.put("coExistTargets", lastCoExistTargets);
        m.put("methodLevelConflicts", lastMethodLevelConflicts);
        m.put("opaqueConflicts", lastOpaqueConflicts);
        m.put("transformFailures", transformFailures());
        // R1-10：毒化审计面 + 调和层状态（nexus-report.json 可见）
        m.put("conflictPolicy", MixinConflictHandler.policy().name());
        m.put("pipelineDegraded", pipelineDegraded);
        m.put("transformFailureClasses", FAILED_CLASSES.size());
        // R2-10：重装场景对账结果（陈旧禁用清理面）
        m.put("staleDisabledPruned", lastStaleDisabledPruned);
        m.put("staleTargetDecisions", lastStaleTargetDecisions);
        // R3-10：按指纹物理删除面 + 织入跳过账本（MixinSupport 侧）
        m.put("staleTargetDecisionsRemoved", lastStaleTargetRemoved);
        m.put("registrationSkipped", MixinSupport.skippedConfigs());
        // R5-10：内核分片红线面（白名单 / 第三方同名声明 / 持久化表健康度）
        m.put("kernelShardWhitelist", new TreeSet<>(KERNEL_MIXIN_CONFIGS));
        m.put("kernelNameShadows", kernelNameShadows());
        m.put("persistedDecisionsMalformed", lastPersistedMalformedEntries);
        m.put("persistedDecisionsReadFailed", lastPersistedReadFailed);
        m.put("reconciler", MixinConflictHandler.describeMap());
        List<Map<String, Object>> matrix = new ArrayList<>();
        int shown = 0;
        for (Map.Entry<String, List<MixinConfig>> e : MATRIX.entrySet()) {
            if (e.getValue().size() < 2 || shown >= 20) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("target", e.getKey());
            List<String> tenants = new ArrayList<>();
            for (MixinConfig c : e.getValue()) {
                tenants.add(c.modId + ":" + c.configName + "(" + c.priority + ")"
                        + (isDisabled(c.modId, c.configName) ? "[DISABLED]" : ""));
            }
            row.put("tenants", tenants);
            matrix.add(row);
            shown++;
        }
        m.put("conflictMatrix", matrix);
        return m;
    }
}
