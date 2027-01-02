package nexus.mixin;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import nexus.core.NexusLogger;
import nexus.core.Sentinel;
import nexus.load.NexusClassLoader;

/**
 * Mixin 子系统门面。
 *
 * <p>引导序列与 FabricMixinBootstrap.init 逐字对应
 * （nexus-design-reference.md §1.1）：</p>
 * <pre>
 *   System.setProperty("mixin.bootstrapService", ...)   // NexusServiceBootstrap
 *   System.setProperty("mixin.service", ...)            // NexusMixinService
 *   MixinBootstrap.init()
 *   Mixins.addConfiguration("nexus.mixins.json")        // core 分片（仅 Sentinel）
 *   + 按宿主形态动态注册 title-obf / title-mojmap / server-obf / presence 分片
 * </pre>
 *
 * <p>R1-1 根治（14:10 真实 1.21.1 混淆宿主崩溃复盘）：</p>
 * <ul>
 *   <li><b>任务 A 配置分片</b>：旧单配置 nexus.mixins.json 混载 mojmap 目标与
 *       obf 目标 mixin，混淆宿主上 mojmap 目标类不存在 →
 *       {@code MixinApplyError: FAILED during PREPARE} 粘性毒化整个 transformer
 *       会话，连坐 Sentinel（"Sentinel beat executed but injected marker MISSING"）。
 *       现按宿主检测只注册目标确实存在的分片，从注册面杜绝毒化（插件
 *       shouldApplyMixin 门控属事后 skip，救不了整配置先期 PREPARE 失败）。</li>
 *   <li><b>任务 B 运行时重映射</b>：混淆宿主挂载
 *       {@link nexus.translate.NexusIRemapper}（RemapperChain 标准入口；javap
 *       实测 IRemapper 不 extends IMixinInternal，故不走 offer 路径），mojmap
 *       类/成员运行时映射到宿主 obf 名，NexusMixinService 的资源读取兜底层
 *       消灭 "target was not found"。</li>
 *   <li><b>任务 C 重入根治</b>：transform 变换路径加同线程重入防护（嵌套
 *       transformClassBytes 直接放行原始字节码，消除
 *       {@code ReEntrantTransformerError}）；Sentinel 首次真实织入完成即置位
 *       静态标记，verifySentinel 后续调用只读标记、绝不重入变换路径。</li>
 *   <li><b>任务 D 应用日志</b>：织入真实发生（字节码被改写）时打印
 *       {@code [NEXUS] Mixin applied to <目标类名>}（如 fof），供测试 grep。</li>
 * </ul>
 *
 * <p>R3-10 织入跳过接线（R1-10 REQ1 / R2-10 REQUESTS 1 的 MixinSupport 侧落地）：
 * {@link #addConfig} 是全仓唯一 {@code Mixins.addConfiguration} 注册入口，在注册
 * 之前咨询 {@link MixinConflictGuard#isRegistrationBlocked}——被冲突决策（持久化
 * auto 败方 / 菜单 disableMixin / 目标级仲裁）禁用的配置直接跳过注册并打一行
 * {@code MIXIN-SKIP(<config>)} RESULT 日志，绝不进入 sponge transformer 会话。
 * 时序契约（boot 次序约束）见 {@link #addConfig} 方法注释。</p>
 *
 * <p>R4-9 第三方统一注册面（R3-10 REQUESTS 1 消账）：第三方 mod 的 mixin 配置
 * 同样必须经 {@link #addConfig} 门禁注册——公开包装
 * {@link #registerThirdPartyConfig(String)} 供 nexus.load
 * {@code EntrypointInvoker}（mod 探测路径，配置资源经 mod 加载器可见）接线。
 * 全仓无任何其他 {@code Mixins.addConfiguration} 直调点（R4-9 grep 实证）；
 * fabric 宿主委托形态（MixinSupport.boot 未执行）由包装内 booted 判定自守，
 * 绝不重复注册宿主 fabric-loader 自管的配置。</p>
 */
public final class MixinSupport {

    private static volatile IMixinTransformer transformer;
    private static volatile boolean active;
    private static volatile boolean booted;

    /** R1-1 任务 A：已注册 mixin 配置（防重复注册；R3-10 起仅记注册成功面）。 */
    private static final Set<String> REGISTERED_CONFIGS = ConcurrentHashMap.newKeySet();

    /**
     * R3-10：已被冲突决策跳过注册的配置（MIXIN-SKIP 面）。与 REGISTERED_CONFIGS
     * 分账——注册成功 / 决策跳过各记各的，两账并集即幂等防重入面（跳过语义
     * 会话内粘滞：菜单 enable 回滚后下一启动生效——与 Guard 重装清理
     * 「卸载后至少启动一次即清除」契约一致）。
     */
    private static final Set<String> SKIPPED_CONFIGS = ConcurrentHashMap.newKeySet();

    /**
     * R1-1 任务 C：Sentinel 首次真实织入静态标记位。置位条件 = transform 完成
     * 且字节码被真实改写，或端到端验证标记通过；verifySentinel 只读不重入。
     */
    private static volatile boolean sentinelWoven;

    /**
     * R1-1 任务 C：同线程变换重入防护。transformClassBytes 执行期间任何嵌套
     * transform 调用（历史 ReEntrantTransformerError 根因）直接放行原始字节。
     */
    private static final ThreadLocal<Object> IN_TRANSFORM = new ThreadLocal<>();

    /**
     * 本加载器声明织入目标的白名单：
     *  - 自有验证类（Sentinel：端到端织入验证）
     *  - mojmap 名（现代未混淆宿主 / 隔离舱桩类）
     *  - 按宿主版本解析的混淆名（fof / apn 等，见 {@link #detectHostProfile}）
     */
    private static final Set<String> TRANSFORM_TARGETS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** V9.3：混淆宿主 TitleScreen 的类名与 init() 名（按宿主版本解析）。 */
    private static volatile String obfTitleScreen;
    private static volatile String obfInit;

    static {
        TRANSFORM_TARGETS.add(nexus.core.Sentinel.class.getName());
        TRANSFORM_TARGETS.add("net.minecraft.client.Minecraft");
        TRANSFORM_TARGETS.add("net.minecraft.server.dedicated.DedicatedServer");
        // V9.2 F3 GUI：mojmap 宿主 TitleScreen init() 注入目标（MixinTitleScreen）
        TRANSFORM_TARGETS.add("net.minecraft.client.gui.screens.TitleScreen");
    }

    private MixinSupport() {
    }

    /** 引导 Mixin（幂等；失败降级为仅隔离模式，绝不抛出）。 */
    public static synchronized void boot() {
        if (booted) {
            return;
        }
        booted = true;
        HostProfile host = detectHostProfile();
        registerObfuscatedTargets(host);
        // v9 真实修复（fat-jar selftest 两次运行真实堆栈驱动）：
        // MixinEnvironment 的「当前环境兼容级别」在 mixin.env.compatLevel 未显式
        // 设置时默认 JAVA_13，而内核自有配置 nexus.mixins.json 声明 JAVA_17 ->
        // MixinConfig 直接抛 MixinInitialisationError。用户显式配置优先。
        if (System.getProperty("mixin.env.compatLevel") == null) {
            System.setProperty("mixin.env.compatLevel", "JAVA_17");
            NexusLogger.info("mixin.env.compatLevel pinned to JAVA_17 "
                    + "(kernel boot requirement, user override respected)");
        }
        try {
            System.setProperty("mixin.bootstrapService", "nexus.mixin.NexusServiceBootstrap");
            System.setProperty("mixin.service", "nexus.mixin.NexusMixinService");

            // 热修复(真实堆栈驱动)：fabric sponge-mixin fork 的 GlobalProperties 硬连到
            // FabricLauncherBase -> 非 Fabric launcher 环境下该 map 为 null ->
            // MixinBootstrap.start NPE。修复：反射调用 protected setProperties 预置空映射。
            try {
                Class<?> flb = Class.forName("net.fabricmc.loader.impl.launch.FabricLauncherBase");
                java.lang.reflect.Method setProps = flb.getDeclaredMethod("setProperties", java.util.Map.class);
                setProps.setAccessible(true);
                setProps.invoke(null, new java.util.concurrent.ConcurrentHashMap<String, Object>());
                NexusLogger.info("FabricLauncherBase properties pre-initialized for fork GlobalProperties bridge");
            } catch (Throwable t) {
                NexusLogger.warn("FabricLauncherBase.setProperties unavailable: " + t
                        + " (may be a non-fork Mixin build, continuing)");
            }

            MixinBootstrap.init();

            // V9.7 红线 4：refmap 运行时重映射主路径激活。
            // 机制（javap 实测 sponge-mixin）：DeclaredTarget.of(String) ->
            // MixinInfo.remapClassName -> MixinConfig.remapClassName ->
            // RemappingReferenceMapper（仅当 REFMAP_REMAP=true 且配置带非默认
            // refmap JSON 时由 MixinConfig 包装）-> RemapperChain ->
            // NexusIRemapper.map/mapMethodName。mojmap 目标 TitleScreen 与
            // 注入方法 init 在此双重重映射为宿主 obf 名（fof/aT_），
            // "target ... was not found" 在 PREPARE 期根除。
            if (System.getProperty("mixin.env.remapRefMap") == null) {
                System.setProperty("mixin.env.remapRefMap", "true");
                NexusLogger.info("mixin.env.remapRefMap pinned to true "
                        + "(V9.7 IRemapper target-remap path)");
            }

            // R1-1 任务 B：混淆宿主挂载运行时 IRemapper（mojmap→obf 类/成员重映射，
            // 须先于任何配置 PREPARE）。非混淆宿主绝不挂载（前向方向无意义且危险）。
            if (host.obfuscated()) {
                nexus.translate.NexusIRemapper.activate(host.version);
            } else {
                NexusLogger.info("Runtime IRemapper not mounted (non-obfuscated host: "
                        + host.summary() + ")");
            }

            // V9.7：trampoline 内核加载器注入（真实客户端按钮注入的最后一环）。
            // 注入代码调用的是 bootstrap 副本 NexusHooks（appendBootstrapHooks），
            // 其 kernelLoader 字段必须反射写入——bootstrap 副本优先，无 agent 模式
            // （ClientHarness 直跑）回退内核加载器副本。
            try {
                Class<?> hooks = null;
                try {
                    hooks = Class.forName("nexus.hooks.NexusHooks", true, null);
                } catch (Throwable noBootstrapCopy) {
                    hooks = Class.forName("nexus.hooks.NexusHooks");
                }
                hooks.getMethod("setKernelLoader", ClassLoader.class)
                        .invoke(null, MixinSupport.class.getClassLoader());
            } catch (Throwable t) {
                NexusLogger.warn("TitleScreen trampoline kernel loader arm failed: " + t);
            }

            // ---------------- 任务 A：配置分片动态注册 ----------------
            // core 分片：仅 SentinelMixin（任何宿主都存在，永不毒化）
            addConfig("nexus.mixins.json");

            // V9.7 红线 4：title 分片三态决策（单路径注入，杜绝双按钮）：
            //   ① 混淆宿主 + IRemapper 已挂载 + refmap 资源在位 → mojmap 分片
            //      （目标名经 RemapperChain 解析为 fof——IRemapper 主路径）；
            //   ② 混淆宿主但重映射前置缺失（IRemapper 未挂载/refmap 缺失）→ obf
            //      分片（硬 obf 目标直击 fof.aT_()，向后兼容兜底）；
            //   ③ mojmap 桩宿主 → mojmap 分片（无重映射，直击桩 init()）。
            boolean remapPathReady = host.obfuscated()
                    && nexus.translate.NexusIRemapper.active() != null
                    && refmapResourceVisible("nexus-title-mojmap.refmap.json");
            if (remapPathReady) {
                addConfig("nexus-title-mojmap.mixins.json");
                NexusLogger.info("title shard registered: nexus-title-mojmap.mixins.json "
                        + "(V9.7 IRemapper path: targets remapped "
                        + "net.minecraft.client.gui.screens.TitleScreen -> "
                        + (host.obfTitle == null ? "obf" : host.obfTitle)
                        + ", init -> " + (host.obfTitleVersion == null ? "obf" : host.obfTitleVersion)
                        + "; obf shard NOT registered — single-injection invariant)");
            } else if (host.obfTitle != null) {
                addConfig("nexus-title-obf.mixins.json");
                NexusLogger.info("title shard registered: nexus-title-obf.mixins.json "
                        + "(obf host, TitleScreen=" + host.obfTitle
                        + ", target=" + host.obfTitleVersion
                        + "; mojmap shard NOT registered"
                        + (host.obfuscated() ? "; IRemapper path prerequisites missing: active="
                                + (nexus.translate.NexusIRemapper.active() != null)
                                + ", refmap=" + refmapResourceVisible("nexus-title-mojmap.refmap.json")
                                : "") + ")");
            } else if (host.mojmapTitleVisible) {
                addConfig("nexus-title-mojmap.mixins.json");
                NexusLogger.info("title shard registered: nexus-title-mojmap.mixins.json "
                        + "(mojmap/stub host, no obf TitleScreen visible; "
                        + "obf shard NOT registered)");
            } else {
                NexusLogger.warn("no TitleScreen target visible on this host ("
                        + host.summary() + ") — title shards NOT registered "
                        + "(no target-resolution surface, PREPARE poisoning impossible)");
            }

            // server-obf 分片：仅服务端宿主注册（ DedicatedServer 构造器捕获；
            // 缺席 obf 目标按 required:false + defaultRequire:0 日志跳过，绝不毒化）
            if ("SERVER".equals(host.side)) {
                addConfig("nexus-server-obf.mixins.json");
                NexusLogger.info("server shard registered: nexus-server-obf.mixins.json "
                        + "(side=SERVER, obf DedicatedServer target="
                        + (host.obfDedicated == null ? "pending (bundler host, late visibility)"
                                : host.obfDedicated) + ")");
            }

            // presence 分片（F7 双端被动确认）：同 PREPARE 毒化风险面治理——仅当前
            // 侧别对应 mojmap 目标类可见时注册（配置的 client[]/server[] 数组仍由
            // MixinEnvironment 侧别二次过滤；PresenceConfigPlugin 语义不变）
            if (presenceApplicable(host)) {
                addConfig("nexus-presence.mixins.json");
                // 注意：acceptance_v8.sh 断言本行存在（"presence mixins INSTALLED"）
                NexusLogger.info("presence mixins INSTALLED (nexus-presence.mixins.json: "
                        + "client.MixinClientPresence / server.MixinDedicatedServerPresence; "
                        + "host=" + host.summary() + ", absent targets tolerated)");
            } else {
                // V9.6 R5 集成：obf 宿主的等价捕获通道 = nexus-server-obf 分片
                // （MixinDedicatedServer_V* 直击 apn/doy/... 混淆构造器）——
                // presence 分片目标是 mojmap 名，注册只会 PREPARE 毒化。显式正向
                // 标记行（acceptance_v8.sh F7 断言接受 INSTALLED 或本行二选一）。
                NexusLogger.info("presence mixins SKIPPED (obfuscated host="
                        + host.version + " — versioned capture shard (nexus-server-obf) active)");
                NexusLogger.info("presence config NOT registered (no side-appropriate "
                        + "mojmap presence target visible, host=" + host.summary()
                        + " — obf-host capture stays with nexus-server-obf shard "
                        + "+ SideDetector channels)");
            }

            // 热修复(真实源码驱动)：fabric-loader 的 FabricLauncherBase.finishMixinBootstrapping
            // 在注册配置后反射调用包私有 gotoPhase(INIT) -> gotoPhase(DEFAULT)，
            // PREINIT 注册的配置只有在相位推进后才会被织入管线应用。
            try {
                java.lang.reflect.Method m = org.spongepowered.asm.mixin.MixinEnvironment.class
                        .getDeclaredMethod("gotoPhase", org.spongepowered.asm.mixin.MixinEnvironment.Phase.class);
                m.setAccessible(true);
                m.invoke(null, org.spongepowered.asm.mixin.MixinEnvironment.Phase.INIT);
                m.invoke(null, org.spongepowered.asm.mixin.MixinEnvironment.Phase.DEFAULT);
                NexusLogger.info("Mixin phases advanced INIT -> DEFAULT (FabricLauncherBase.finishMixinBootstrapping pattern)");
            } catch (Throwable t) {
                NexusLogger.warn("gotoPhase advance failed: " + t);
            }

            active = true;
            NexusLogger.info("Mixin subsystem BOOTED via NexusServiceBootstrap/NexusMixinService "
                    + "(standalone service, shards=" + REGISTERED_CONFIGS
                    + (SKIPPED_CONFIGS.isEmpty() ? "" : ", skipped=" + SKIPPED_CONFIGS)
                    + ")");
        } catch (Throwable t) {
            active = false;
            NexusLogger.error("Mixin subsystem boot FAILED (degraded to isolation-only mode)", t);
            // v9.1：全链堆栈直印（历史该处只留一行 ExceptionInInitializerError: null，
            // 真实根因被吞——回归定位必须看到完整 cause chain）
            Throwable root = t;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            System.err.println("[MIXIN-BOOT-ROOT] " + root);
            root.printStackTrace(System.err);
        }
    }

    /**
     * R1-1 任务 A：注册配置（幂等，绝不重复注册；失败降级为告警）。
     *
     * <p>R3-10 织入跳过门禁——<b>时序契约：判定必须发生在
     * {@code Mixins.addConfiguration} 之前</b>，本方法即唯一注册入口：</p>
     * <ul>
     *   <li><b>注册即入场</b>：addConfiguration 使配置进入 sponge transformer
     *       会话（PREPARE 随后发生）；已被仲裁/菜单禁用的配置一旦注册，会话内
     *       无配置粒度摘除面——门禁必须前置于注册点，被禁配置在此直接 return；</li>
     *   <li><b>boot 次序</b>（NexusKernel，不可调换的时序约束）：L88
     *       ConflictResolver.init 先装载上一会话持久化决策 → L113
     *       MixinSupport.boot()/本方法 → L141 扫描 → L151-155 Guard.collect/
     *       analyze + Handler.reconcile。因此本门禁在注册时刻可见的是<b>上一会话
     *       持久化决策</b>（含菜单 disableMixin 与历次 auto 仲裁败方——正是
     *       「下次启动自动退出」语义的注册面兑现）；首轮会话内新产生的 auto
     *       败方此刻尚不可见（矩阵未建、analyze 未跑），其退出面在 Guard.isDisabled
     *       的消费方（analyze/detectCollisions 当事方排除）与 SA 侧第三方注册
     *       接线（经同一门禁复检，见 progress/round_2_agent_10.md REQUESTS 1）；</li>
     *   <li><b>矩阵未知配置</b>（内核分片：内核 jar 不经 mods/ 扫描，永不入
     *       Guard 矩阵；或 boot 早期矩阵未建）：isRegistrationBlocked 按持久化
     *       配置级键直查（任意当事 modId）——内核分片的菜单禁用由此生效。</li>
     * </ul>
     */
    static void addConfig(String name) {
        if (REGISTERED_CONFIGS.contains(name) || SKIPPED_CONFIGS.contains(name)) {
            return; // 已成功注册 / 已按决策跳过：幂等（防重复注册与重复 MIXIN-SKIP 日志）
        }
        if (MixinConflictGuard.isRegistrationBlocked(name)) {
            SKIPPED_CONFIGS.add(name);
            NexusLogger.result("MIXIN-SKIP(" + name + "): conflict decision active"
                    + " (MixinConflictGuard.isRegistrationBlocked) — config NOT registered"
                    + " into transformer session; re-enable via menu/GUI then reboot");
            return;
        }
        try {
            Mixins.addConfiguration(name);
            REGISTERED_CONFIGS.add(name);
        } catch (Throwable t) {
            NexusLogger.warn("mixin config registration failed: " + name + ": " + t);
        }
    }

    /**
     * R4-9 第三方 mixin 配置统一注册面（R3-10 REQUESTS 1 落地；公开包装，跨包
     * 接线点 {@code EntrypointInvoker.preloadMixinPlugins}）。
     *
     * <p>语义与门禁时序（第三方路径的真实序，与 {@link #addConfig} 注释的内核
     * 分片序互补）：</p>
     * <ul>
     *   <li><b>统一收敛</b>：全仓无任何 {@code Mixins.addConfiguration} 直调
     *       （R4-9 grep 实证）——第三方配置此前<b>不经注册</b>（仅
     *       Guard.collect 分析面可见），本包装使其与内核分片同走
     *       {@link #addConfig} 唯一注册点，MIXIN-SKIP 门禁（注册前
     *       {@link MixinConflictGuard#isRegistrationBlocked} 判定）对第三方
     *       同样生效：冲突败方（持久化 auto 败方 / 菜单 disableMixin / 本会话
     *       仲裁败方）的配置真跳过注册；</li>
     *   <li><b>时序优势</b>：mod 探测在 NexusKernel boot 扫描 + Guard.collect/
     *       analyze + Handler.reconcile <b>之后</b>（后台探测线程晚于 boot 主线），
     *       门禁对第三方同时可见<b>上一会话持久化决策与本会话首轮仲裁败方</b>
     *       ——无内核分片的首轮陈旧态缺口；</li>
     *   <li><b>资源可见性</b>：调用点处于 mod 探测上下文（TCCL = mod 隔离加载器），
     *       NexusMixinService.getResourceAsStream 的宿主回退链可见 mod jar 内
     *       配置 JSON——这是第三方配置唯一可真实 PREPARE 的注册时机；</li>
     *   <li><b>fabric 宿主委托自守</b>：MixinSupport.boot 未执行（宿主自有
     *       fabric-loader 管 Mixin，NexusKernel DELEGATED 分支）时不注册——
     *       重复注册只会毒化宿主会话；打一行 MIXIN-TP-SKIP info 供对账。</li>
 * </ul>
     */
    public static void registerThirdPartyConfig(String name) {
        if (name == null || name.isEmpty()) {
            return;
        }
        if (!booted) {
            NexusLogger.info("MIXIN-TP-SKIP(" + name + "): mixin subsystem not booted"
                    + " (fabric-host delegation) — third-party config left to host loader;");
            return;
        }
        addConfig(name);
    }

    /**
     * R4-9 自检专用：翻转 boot 标记以覆盖 registerThirdPartyConfig 的两个分支
     * （自持 Mixin 面委托自守 / 门禁转发；纯 JVM selfTest 未走 boot()）。生产
     * 禁调——boot 幂等面由本标记守卫，误置会绕过 fabric 委托判定。
     */
    static void markBootedForSelfTest(boolean value) {
        booted = value;
    }

    /** R3-10：被冲突决策跳过注册的配置清单（报告/GUI 面，排序副本）。 */
    public static List<String> skippedConfigs() {
        List<String> out = new ArrayList<>(SKIPPED_CONFIGS);
        Collections.sort(out);
        return out;
    }

    /** R3-10 自检专用：注册账本快照（纯 JVM selfTest 断言用；生产禁调）。 */
    static Set<String> registeredConfigsSnapshot() {
        return new HashSet<>(REGISTERED_CONFIGS);
    }

    /**
     * R3-10 自检专用：清空注册/跳过账本（同 JVM 连续自检隔离；生产路径禁调——
     * boot 幂等面由此复位，与 Guard.resetMatrixForSelfTest 同型）。
     */
    static void resetRegistrationForSelfTest() {
        REGISTERED_CONFIGS.clear();
        SKIPPED_CONFIGS.clear();
    }

    /** 当前侧别是否注册 presence 分片（客户端：mojmap Minecraft 可见；服务端：mojmap DedicatedServer 可见）。 */
    private static boolean presenceApplicable(HostProfile host) {
        if ("CLIENT".equals(host.side)) {
            return host.mojmapClientVisible;
        }
        return "SERVER".equals(host.side) && host.mojmapDedicatedVisible;
    }

    /** 由 NexusMixinService.offer(IMixinTransformerFactory) 捕获（与 MixinServiceKnot 相同）。 */
    static void onTransformerReady(IMixinTransformer t) {
        transformer = t;
        NexusLogger.info("Mixin transformer captured: " + t.getClass().getName());
    }

    public static boolean isActive() {
        return active && transformer != null;
    }

    public static boolean isTransformTarget(String binaryClassName) {
        return TRANSFORM_TARGETS.contains(binaryClassName);
    }

    /**
     * V9.5：当前宿主版本（显式属性优先，回退 VersionDetector；无解析返回 null）。
     */
    private static String hostVersion() {
        String version = System.getProperty("nexus.baseGameVersion");
        if (version == null || version.isEmpty()) {
            version = nexus.core.VersionDetector.detect();
        }
        return (version == null || version.isEmpty() || "unresolved".equals(version))
                ? null : version;
    }

    /**
     * R1-1 任务 A：宿主形态检测（一次快照，分片注册 + 目标白名单的统一依据）。
     * 检测优先级：宿主版本精确匹配 > 全已知版本 obf 类资源可见性扫描；
     * obf 可见优先于 mojmap 桩可见（真实客户端类路径同时含 agent 内置 mojmap 桩，
     * 必须以宿主 obf 类存在性判定混淆宿主）。
     */
    static HostProfile detectHostProfile() {
        String version = hostVersion();
        String side;
        try {
            side = new NexusMixinService().getSideName();
        } catch (Throwable t) {
            side = "SERVER";
        }
        // 混淆 TitleScreen：先按检测版本精确匹配，再全已知版本扫描
        String obfTitle = null;
        String obfTitleVersion = null;
        if (version != null) {
            String target = TitleScreenMappings.target(version);
            if (target != null && hostResourceVisible(target.replace('.', '/') + ".class")) {
                obfTitle = target;
                obfTitleVersion = version;
            }
        }
        if (obfTitle == null) {
            for (String v : TitleScreenMappings.knownVersions()) {
                String target = TitleScreenMappings.target(v);
                if (target != null && hostResourceVisible(target.replace('.', '/') + ".class")) {
                    obfTitle = target;
                    obfTitleVersion = v;
                    break;
                }
            }
        }
        // 混淆 DedicatedServer：同序
        String obfDedicated = null;
        if (version != null) {
            String target = DedicatedServerMappings.target(version);
            if (target != null && hostResourceVisible(target.replace('.', '/') + ".class")) {
                obfDedicated = target;
            }
        }
        if (obfDedicated == null) {
            for (String v : TitleScreenMappings.knownVersions()) {
                String target = DedicatedServerMappings.target(v);
                if (target != null && hostResourceVisible(target.replace('.', '/') + ".class")) {
                    obfDedicated = target;
                    break;
                }
            }
        }
        return new HostProfile(version, side, obfTitle, obfTitleVersion, obfDedicated,
                hostResourceVisible("net/minecraft/client/gui/screens/TitleScreen.class"),
                hostResourceVisible("net/minecraft/client/Minecraft.class"),
                hostResourceVisible("net/minecraft/server/dedicated/DedicatedServer.class"));
    }

    /** 资源对本加载器链可见（自身/上下文/系统加载器，不触发类初始化）。 */
    private static boolean hostResourceVisible(String resource) {
        ClassLoader cl = MixinSupport.class.getClassLoader();
        if (cl != null && cl.getResource(resource) != null) {
            return true;
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx.getResource(resource) != null) {
            return true;
        }
        ClassLoader sys = ClassLoader.getSystemClassLoader();
        return sys != null && sys.getResource(resource) != null;
    }

    /**
     * V9.7 红线 4：refmap 资源在位性判定（重映射主路径前置条件之一）。
     * 混淆宿主上若 refmap JSON 缺失，MixinConfig 得到默认 mapper（readOnly），
     * RemappingReferenceMapper 不会包装 → mojmap 目标名不可解析 → 必须回退 obf 分片。
     */
    private static boolean refmapResourceVisible(String resource) {
        try {
            return hostResourceVisible(resource);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * V9.3/V9.5/R1-1：当前宿主对应的织入目标白名单注册（检测版本目标 + 可见性
     * 扫描命中的 obf 目标；bundler 宿主类晚可见，白名单无害预置）。
     */
    private static void registerObfuscatedTargets(HostProfile host) {
        try {
            String version = host.version;
            if (version != null) {
                String target = TitleScreenMappings.target(version);
                String init = TitleScreenMappings.init(version);
                if (target != null && init != null) {
                    obfTitleScreen = target;
                    obfInit = init;
                    TRANSFORM_TARGETS.add(obfTitleScreen);
                    NexusLogger.info("F3 GUI target registered: " + obfTitleScreen
                            + "." + obfInit + "() for " + version
                            + " (applied by MixinTitleScreen_* via TitleScreenConfigPlugin)");
                }
                String dsTarget = DedicatedServerMappings.target(version);
                if (dsTarget != null) {
                    TRANSFORM_TARGETS.add(dsTarget);
                    NexusLogger.info("DedicatedServer target registered: " + dsTarget
                            + " for " + version
                            + " (applied by MixinDedicatedServer_* via TitleScreenConfigPlugin)");
                }
            }
            // 可见性扫描命中但版本未报告的目标同样入白名单（真实混淆宿主无版本线索场景）
            if (host.obfTitle != null) {
                TRANSFORM_TARGETS.add(host.obfTitle);
            }
            if (host.obfDedicated != null) {
                TRANSFORM_TARGETS.add(host.obfDedicated);
            }
        } catch (Throwable t) {
            NexusLogger.warn("obfuscated target resolution failed: " + t);
        }
    }

    /**
     * 织入（含降级语义：非目标类直通；织入异常回退原始字节码）。
     *
     * <p>R1-1 任务 C：同线程嵌套调用直接放行原始字节码——transformClassBytes
     * 执行期间（含 PREPARE 期配置读取触发的类装载）任何再入 transform 的路径
     * 都会以 ReEntrantTransformerError 失败（真实 fof 宿主 100% 复现），此处
     * 在入口即消解；真正的织入只发生在最外层变换。</p>
     */
    public static byte[] transform(String className, byte[] bytes) {
        if (!isActive() || !isTransformTarget(className)) {
            return bytes;
        }
        if (IN_TRANSFORM.get() != null) {
            NexusLogger.warn("nested mixin transform suppressed for " + className
                    + " (invoked from inside active transformClassBytes on this thread; "
                    + "raw bytes returned — ReEntrantTransformerError impossible)");
            return bytes;
        }
        IN_TRANSFORM.set(Boolean.TRUE);
        try {
            byte[] out = transformer.transformClassBytes(className, className, bytes);
            byte[] result = out != null ? out : bytes;
            boolean changed = result != bytes;
            if (changed) {
                // R1-1 任务 D：织入真实发生（字节码被改写）才打印，供测试 grep
                NexusLogger.info("[NEXUS] Mixin applied to " + className);
                if (Sentinel.class.getName().equals(className)) {
                    // R1-1 任务 C：Sentinel 首次真实变换完成，置位静态标记
                    sentinelWoven = true;
                }
            }
            NexusLogger.info("Mixin transform " + className + ": " + bytes.length + "B -> "
                    + result.length + "B (changed=" + changed + ")");
            return result;
        } catch (Throwable t) {
            NexusLogger.error("Mixin transform failed for " + className + " (degraded: original bytes kept)", t);
            return bytes;
        } finally {
            IN_TRANSFORM.remove();
        }
    }

    /** vanilla 环境经 javaagent Instrumentation 挂全局桥（仅作用于白名单目标）。 */
    public static void installBridge(Instrumentation inst) {
        if (inst == null || !isActive()) {
            return;
        }
        inst.addTransformer(new MixinBridge(), true);
        NexusLogger.info("Instrumentation bridge installed (whitelist: " + TRANSFORM_TARGETS + ")");
    }

    /** NexusLoader 自身 jar 路径。 */
    public static Path selfJarPath() {
        try {
            return Paths.get(MixinSupport.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception e) {
            throw new IllegalStateException("cannot locate nexus-loader jar", e);
        }
    }

    /**
     * 端到端验证：在全新隔离舱类加载器中加载 Sentinel（其字节码经 IMixinTransformer 织入），
     * 调用 beat()，检查注入标记是否经由共享 NexusLogger 写出。
     *
     * <p>R1-1 任务 C：首次真实织入完成即置位 {@link #sentinelWoven} 静态标记位；
     * 后续验证只读标记（含首次端到端通过后的重复调用），绝不从验证路径再次
     * 触发 transform（历史链：verifySentinel → transform → 错误处理 → 再次
     * transform → ReEntrantTransformerError，在此闭环）。</p>
     */
    public static boolean verifySentinel() {
        if (sentinelWoven) {
            return true;
        }
        try {
            NexusClassLoader loader = new NexusClassLoader("nexus-sentinel-verify", selfJarPath(), null);
            Class<?> sentinelClass = loader.loadClass(Sentinel.class.getName());
            Object instance = sentinelClass.getDeclaredConstructor().newInstance();
            sentinelClass.getMethod("beat").invoke(instance);
            boolean live = NexusLogger.containsMarker(Sentinel.INJECTED_MARKER);
            if (!live) {
                NexusLogger.warn("Sentinel beat executed but injected marker MISSING: "
                        + "Mixin transform was not applied (plain beat only)");
            } else {
                sentinelWoven = true;
            }
            return live;
        } catch (Throwable t) {
            NexusLogger.error("Sentinel verification failed", t);
            return false;
        }
    }

    /**
     * V9.2 F3 GUI 端到端验证：在全新隔离舱类加载器中加载桩 TitleScreen（其字节码经
     * IMixinTransformer 织入 MixinTitleScreen），调用 init()，检查强制注入标记是否
     * 经由共享 NexusLogger 写出。标记缺失即代表 Mixin 未真正应用。
     */
    public static boolean verifyTitleScreen() {
        try {
            NexusClassLoader loader = new NexusClassLoader("nexus-titlescreen-verify", selfJarPath(), null);
            Class<?> titleScreen = loader.loadClass("net.minecraft.client.gui.screens.TitleScreen");
            Object instance = titleScreen.getDeclaredConstructor().newInstance();
            titleScreen.getMethod("init").invoke(instance);
            boolean live = NexusLogger.containsMarker(
                    "F3 GUI: TitleScreen init() injected successfully. Nexus button added.");
            if (!live) {
                NexusLogger.warn("TitleScreen init() executed but injected F3 GUI marker MISSING: "
                        + "MixinTitleScreen transform was not applied");
            }
            return live;
        } catch (Throwable t) {
            NexusLogger.error("TitleScreen verification failed", t);
            return false;
        }
    }

    /** Instrumentation 桥：仅放行白名单目标类。 */
    static final class MixinBridge implements ClassFileTransformer {
        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                ProtectionDomain protectionDomain, byte[] classfileBuffer) {
            if (className == null || classfileBuffer == null) {
                return null;
            }
            String binary = className.replace('/', '.');
            if (!isActive() || !isTransformTarget(binary)) {
                return null;
            }
            try {
                return MixinSupport.transform(binary, classfileBuffer);
            } catch (Throwable t) {
                return null;
            }
        }
    }

    /** R1-1 任务 A：宿主形态检测快照（不可变）。 */
    static final class HostProfile {
        final String version;
        final String side;
        /** 可见的混淆 TitleScreen 类名（任一已知版本），无则 null。 */
        final String obfTitle;
        final String obfTitleVersion;
        /** 可见的混淆 DedicatedServer 类名，无则 null。 */
        final String obfDedicated;
        final boolean mojmapTitleVisible;
        final boolean mojmapClientVisible;
        final boolean mojmapDedicatedVisible;

        HostProfile(String version, String side, String obfTitle, String obfTitleVersion,
                String obfDedicated, boolean mojmapTitleVisible, boolean mojmapClientVisible,
                boolean mojmapDedicatedVisible) {
            this.version = version;
            this.side = side;
            this.obfTitle = obfTitle;
            this.obfTitleVersion = obfTitleVersion;
            this.obfDedicated = obfDedicated;
            this.mojmapTitleVisible = mojmapTitleVisible;
            this.mojmapClientVisible = mojmapClientVisible;
            this.mojmapDedicatedVisible = mojmapDedicatedVisible;
        }

        /** 混淆宿主（任一 obf 目标类可见）。 */
        boolean obfuscated() {
            return obfTitle != null || obfDedicated != null;
        }

        String summary() {
            return "version=" + (version == null ? "unresolved" : version)
                    + ", side=" + side
                    + ", obfTitle=" + (obfTitle == null ? "none" : obfTitle)
                    + ", obfDedicated=" + (obfDedicated == null ? "none" : obfDedicated)
                    + ", mojmapTitle=" + mojmapTitleVisible;
        }
    }
}
