package nexus.load;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import nexus.api.NexusContext;
import nexus.api.NexusMod;
import nexus.core.CompatVerdict;
import nexus.core.ModArtifact;

/**
 * 入口点探测执行器。
 *
 * 承袭 Paperclip 的「专线程 + setContextClassLoader + 反射调入口」模式
 * （nexus-design-reference.md §4），并叠加看门狗：每个探测在独立单线程
 * executor 中执行，超时即放弃（守护线程留存但宿主进程无恙）。
 */
public final class EntrypointInvoker {

    public static final class ProbeResult {
        public final CompatVerdict verdict;
        public final String diagnostic;

        ProbeResult(CompatVerdict verdict, String diagnostic) {
            this.verdict = verdict;
            this.diagnostic = diagnostic;
        }
    }

    private EntrypointInvoker() {
    }

    /**
     * 在隔离舱中真实调用 mod 入口。
     *
     * @param artifact      元数据
     * @param loader        隔离类加载器（mod jar + 基础设施 jar）
     * @param context       交给 NexusMod 实现的上下文
     * @param timeoutMs     看门狗超时
     * @param selfJar       NexusLoader 自身 jar（供 NexusMod 探测）
     */
    public static ProbeResult probe(ModArtifact artifact, URLClassLoader loader,
            NexusContext context, long timeoutMs, java.nio.file.Path selfJar) {
        // SA-3.4（CLIENT_ONLY 攻坚）：入口选择与执行分离——选择结果（选中/跳过/依据）
        // 先于执行落 [ENTRYPOINT] 证据行，使"服务端入口被侧别门/生态规则跳过"
        // 与"服务端入口执行异常"在日志/诊断两面可区分（dual_1.21.1 四槽服务端
        // diagnostic 为空的直接教训：没有选择证据就无法判定入口是否被执行过）。
        EntrySelection sel = selectEntries(artifact);
        lastSelectionEvidence = sel.evidence();
        nexus.core.NexusLogger.result(sel.evidence());
        List<String> entries = sel.selected;
        if (entries.isEmpty()) {
            // R8-1（A 簇 11 槽/轮，本轮最大收益）：无 entrypoint 不再直判
            // RECOGNIZED_ISOLATED——mixin-only 模组（starlight/ferritecore/
            // lazydfu/sodium 服务端视角等：元数据无 entrypoints 但声明
            // mixins）的装载语义 = 装载 mixin 配置本身：真实注册
            // （MixinSupport.registerThirdPartyConfig 统一注册面）+ 配置资源
            // 解析验证 + plugin 预载，按验证深度分档，见 invokeMixinOnlyLoad。
            if (!artifact.mixinConfigs.isEmpty()) {
                return runWatchdog(artifact, sel,
                        () -> invokeMixinOnlyLoad(artifact, loader), timeoutMs);
            }
            // 真纯库/容器 jar（无 entrypoints 亦无 mixins 声明：qfapi 库聚合 /
            // fixture-sharedlib 类库场景位）保持原语义，诊断附分类依据。
            // SA-3.4：本侧无选中入口但元数据有 entrypoints（如服务端视角下仅声明
            // client 键）不再误报"no entrypoint in metadata"——诊断如实写明被门控的
            // 入口集（verdict 不变：容器可识别，仅本侧无初始化语义）。
            boolean sideGated = !sel.skipped.isEmpty();
            return new ProbeResult(CompatVerdict.RECOGNIZED_ISOLATED,
                    (sideGated
                            ? "no entrypoint selected for side=" + sel.env.label
                                    + " (side-gated " + sel.skipped + ")"
                            : "no entrypoint in metadata")
                            + " (recognized, isolated; no mixins declared — "
                            + (sideGated ? "entrypoints declared but gated off on this side"
                                    : "library/container jar")
                            + ")" + sel.suffix());
        }
        return runWatchdog(artifact, sel,
                () -> invoke(artifact, entries, loader, context, selfJar), timeoutMs);
    }

    /** SA-3.4：最近一次 [ENTRYPOINT] 证据行（与日志行逐字一致；纯 JVM 冒烟/报告面读取）。 */
    private static volatile String lastSelectionEvidence = "";

    /** SA-3.4：最近一次入口选择证据行（空串 = 本 JVM 尚未执行 probe）。 */
    public static String lastSelectionEvidence() {
        return lastSelectionEvidence;
    }

    /**
     * R8-1：看门狗探测统一面（原 probe 内联 executor 逻辑提取，行为等价）——
     * 专线程 + 超时即放弃（守护线程留存但宿主进程无恙）。entrypoint 探测与
     * mixin-only 装载探测同走本面（plugin onLoad 可能阻塞，同需看门狗）。
     *
     * <p>SA-3.4 加固：三个"未得到判定"的出口（超时 / 中断 / 任务抛出）诊断必须
     * 带入口选择证据与异常分类——超时写明卡在哪些入口；中断恢复中断位；任务
     * 抛出（含 {@link NoClassDefFoundError} 等 Error，经 ExecutionException 包装）
     * 全链跟因落诊断并落 [ENTRYPOINT-ABORT] 日志行，绝不吞。</p>
     */
    private static ProbeResult runWatchdog(ModArtifact artifact, EntrySelection sel,
            Callable<ProbeResult> task, long timeoutMs) {
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "nexus-probe-" + artifact.modId);
            t.setDaemon(true);
            return t;
        });
        try {
            Future<ProbeResult> future = executor.submit(task);
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException te) {
            return new ProbeResult(CompatVerdict.TIMEOUT,
                    "entrypoint watchdog timeout after " + timeoutMs + "ms"
                            + " (no verdict from entries; probe thread left as daemon,"
                            + " static state may be half-initialized)" + sel.suffix());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED,
                    "[INTERRUPTED] entrypoint probe interrupted before verdict :: "
                            + diagnosticOf(ie) + sel.suffix());
        } catch (ExecutionException ee) {
            Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
            nexus.core.NexusLogger.result("[ENTRYPOINT-ABORT] side=" + sel.env.label
                    + " file=" + sel.fileName() + " class=" + classify(cause)
                    + " :: " + diagnosticOf(cause));
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED,
                    "[ENTRYPOINT-ABORTED " + classify(cause) + "] entrypoint probe"
                            + " threw before per-entry notes were collected :: "
                            + diagnosticOf(cause) + sel.suffix());
        } catch (Exception e) {
            // RejectedExecutionException 等提交面异常（罕见）：同样不吞。
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED,
                    "[ENTRYPOINT-SUBMIT-FAILED " + classify(e) + "] :: "
                            + diagnosticOf(e) + sel.suffix());
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * SA-3.4：入口选择结果面——选中（有序去重）/ 跳过（"键:类名"）/ 依据（生态规则 +
     * 侧别门 + 环境证据）。一次构造、三处消费：[ENTRYPOINT] 证据行（RESULT 级，
     * stdout + nexus-loader.log，与 NEXUS-MOD 判定行同面）、看门狗三出口诊断后缀、
     * 零选中诊断后缀。
     */
    private static final class EntrySelection {
        final ModArtifact artifact;
        final nexus.load.SideDetector.Env env;
        /** 本侧真实执行的入口（有序去重，与既有 LinkedHashSet 语义一致）。 */
        final List<String> selected = new ArrayList<>();
        /** 侧别账中存在、但未以任何键进入选中集的入口（"client:x.Y" / "server:x.Y"）。 */
        final List<String> skipped = new ArrayList<>();
        /** 选择依据（生态规则 + 侧别门 + 环境证据），证据行 reason= 字段。 */
        String rule = "";

        EntrySelection(ModArtifact artifact, nexus.load.SideDetector.Env env) {
            this.artifact = artifact;
            this.env = env;
        }

        String fileName() {
            return artifact.file.getFileName().toString();
        }

        /** 证据行：[ENTRYPOINT] side=X selected=Y skipped=Z reason=... */
        String evidence() {
            return "[ENTRYPOINT] side=" + env.label + " file=" + fileName()
                    + " selected=" + selected + " skipped=" + skipped
                    + " reason=" + rule;
        }

        /** 诊断后缀（紧凑，不含 reason）：未得到判定的出口必须附带。 */
        String suffix() {
            return " [ENTRYPOINT side=" + env.label + " selected=" + selected
                    + " skipped=" + skipped + "]";
        }
    }

    /**
     * 按生态挑选探测入口顺序（v4 F7：侧别感知——client 入口仅客户端环境、server 入口仅服务端环境）。
     * SA-3.4：返回 {@link EntrySelection}（选中 + 跳过 + 依据），取代裸 List——
     * 旧实现对 server 键入口"客户端跳过"只有一行注释没有代码，skipped 集合从不
     * 可观测；现按"侧别账中存在、但未进入选中集"的朴素定义如实记账。
     */
    private static EntrySelection selectEntries(ModArtifact artifact) {
        nexus.load.SideDetector.Env env = nexus.load.SideDetector.env();
        EntrySelection sel = new EntrySelection(artifact, env);
        String ecoRule;
        if (artifact.ecosystem.isFabricLike()) {
            // ModScanner.applyFabricEntrypoints：main → entrypoints 主列表；server →
            // entrypoints 主列表 + serverEntrypoints 侧别账；client → clientEntrypoints。
            sel.selected.addAll(artifact.entrypoints);
            ecoRule = "fabric-like: main+server keys merged in entrypoints list";
        } else if (artifact.ecosystem.isBukkitLike()) {
            sel.selected.addAll(artifact.entrypoints);
            ecoRule = "bukkit-like: plugin.yml main";
        } else if (artifact.ecosystem.isForgeLike()) {
            // SA-4.8（Mekanism SERVER_ONLY 根修）：@Mod 类按 dist 选类——显式匹配本侧的类优先、
            // 无 dist 的 common 主类次之、对侧类（如 @Mod(dist=DEDICATED_SERVER)）在客户端
            // 剔除并如实入 skipped（真实 FMLJavaModLanguageProvider dist 过滤同义）。
            // 执行侧（invoke 客户端分支 -> ForgeKernel.loadModClient）消费同一份类序。
            List<String> forSide = nexus.forge.ForgeKernel.selectModClassesForSide(artifact, env);
            sel.selected.addAll(forSide);
            for (String cls : artifact.modAnnotatedClasses) {
                if (!forSide.contains(cls)) {
                    sel.skipped.add("dist-opposite:" + cls);
                }
            }
            ecoRule = "forge-like: @Mod annotated classes (no static entrypoints)"
                    + (env == nexus.load.SideDetector.Env.CLIENT
                            ? "; client env: full client lifecycle via ForgeKernel"
                                    + " (construct -> static subscribe -> common setup -> client setup)"
                            : "; env=" + env.label + ": ForgeKernel server path (first @Mod class)");
        } else {
            // V9.4：RIFT/Meddle/Kaolin 等历史加载器的监听器/tweak 类也必须执行
            sel.selected.addAll(artifact.entrypoints);
            ecoRule = "unknown/legacy: entrypoints + bytecode legacy scan";
            // V9.6 R1-9 接线：UNKNOWN/drop-in 工件并入远古入口候选（mod_<Name>/
            // BaseMod/cpw.mods.fml 等字节码级扫描，去重、原版槽位不入表）
            try {
                sel.selected.addAll(nexus.load.DropInSandbox.legacyEntryCandidates(artifact.file));
            } catch (Throwable legacyScanFailure) {
                ecoRule += " (legacy scan failed: "
                        + legacyScanFailure.getClass().getSimpleName() + ")";
                nexus.core.NexusLogger.warn("legacy entry scan failed for "
                        + sel.fileName() + ": "
                        + legacyScanFailure.getClass().getSimpleName());
            }
        }
        // v4 F7：双端入口真实选择（与 Fabric Loader 环境语义一致）
        String gate;
        if (env == nexus.load.SideDetector.Env.CLIENT) {
            sel.selected.addAll(artifact.clientEntrypoints);
            // 既有语义保留：fabric server 键入口由 ModScanner 并入主列表，客户端环境
            // 仍会执行（v4 注释所述"客户端跳过"从未落地，见 SA-3.4 REQUESTS）。
            gate = "client key selected; server-key entries stay via merged main list";
        } else if (env == nexus.load.SideDetector.Env.SERVER_DEDICATED) {
            sel.selected.addAll(artifact.serverEntrypoints);
            gate = "server key selected; client key gated off on server-dedicated";
        } else {
            // 注意：server 键入口在 v3 曾并入 entrypoints 主列表（carpet 案例语义）；
            // 非 client/server-dedicated 环境下仅侧别账不叠加，主列表部分照旧。
            gate = "client/server keys withheld (env neither client nor server-dedicated);"
                    + " server-key entries stay via merged main list";
        }
        // R8-1：去重保序——server 键入口同时入 entrypoints 主列表与
        // serverEntrypoints 侧别账（v4 F7 记账双通路），SERVER_DEDICATED 环境
        // 叠加后会致同一入口二次 invoke（krypton 双入口 jar 实测形态：
        // main KryptonSharedInitializer + server KryptonServerInitializer →
        // server 入口双计）。LinkedHashSet 去重后单一入口单次调用，与
        // Fabric Loader 环境语义一致（每个 entrypoint 恰一次）。
        List<String> deduped = new ArrayList<>(new java.util.LinkedHashSet<>(sel.selected));
        sel.selected.clear();
        sel.selected.addAll(deduped);
        // SA-3.4：skipped = 侧别账中存在、但未进入选中集的入口（真实被跳过的集合）
        for (String e : artifact.clientEntrypoints) {
            if (!sel.selected.contains(e)) {
                sel.skipped.add("client:" + e);
            }
        }
        for (String e : artifact.serverEntrypoints) {
            if (!sel.selected.contains(e)) {
                sel.skipped.add("server:" + e);
            }
        }
        sel.rule = "eco=" + artifact.ecosystem + " (" + ecoRule + "); env=" + env.label
                + " evidence=" + nexus.load.SideDetector.evidence() + "; " + gate;
        return sel;
    }

    private static ProbeResult invoke(ModArtifact artifact, List<String> entries,
            URLClassLoader loader, NexusContext context, java.nio.file.Path selfJar) throws Exception {
        Thread.currentThread().setContextClassLoader(loader);
        List<String> notes = new ArrayList<>();
        // SA-3.4：容器注入失败不再只留 WARN——落诊断（信息性附注，不改判定；真实
        // 后果由后续入口的 init failed 证据承载）。
        String registryNote = prepareFabricRegistry(artifact, loader);
        if (registryNote != null) {
            notes.add(registryNote);
        }
        // SA-3.4：mixin plugin 预载失败在入口路径不再被吞（旧实现忽略返回值，
        // 仅 mixin-only 路径消费 failures——同一异常两条路径两种口径）。预载失败
        // 含 "failed" 字样，按既有 anyFailure 判定规则计入 ISOLATED_PROBED，与
        // invokeMixinOnlyLoad 同语义（诚实边界：plugin 未初始化 = mixin 不会生效）。
        MixinPluginPreload preload = preloadMixinPlugins(artifact, loader);
        notes.addAll(preload.failures);
        // v5 取证：入口调用前在 mod 上下文读回容器（区分注入丢失 vs 上下文差异）
        if (artifact.ecosystem.isFabricLike()) {
            try {
                Class<?> fl = Class.forName("net.fabricmc.loader.api.FabricLoader",
                        true, loader);
                Object inst = fl.getMethod("getInstance").invoke(null);
                Object opt = inst.getClass().getMethod("getModContainer", String.class)
                        .invoke(inst, artifact.modId);
                nexus.core.NexusLogger.info("FabricModRegistry pre-invoke: '"
                        + artifact.modId + "' via mod-loader=" + inst.getClass().getClassLoader()
                        + " -> " + (String.valueOf(opt).contains("Optional[") ? "PRESENT" : "ABSENT"));
            } catch (Throwable preCheck) {
                nexus.core.NexusLogger.warn("FabricModRegistry pre-invoke check failed: "
                        + preCheck.getClass().getSimpleName() + ": " + preCheck.getMessage());
            }
        }
        // SA-4.8（Mekanism SERVER_ONLY 根修）：forge-like 在 CLIENT 环境走 ForgeKernel 完整客户端
        // 生命周期——旧路径对 @Mod 类只做无参构造浅实例化（注入式构造器形态恒 NoSuchMethodException，
        // 无静态订阅 / 无 FMLClientSetupEvent 分发），客户端 verdict 恒 ISOLATED_PROBED ->
        // 双端判 SERVER_ONLY。现：@Mod 类按 dist 选类 -> FMLEnvironment.dist=CLIENT ->
        // construct -> static subscribe -> common setup -> client setup -> 批次级阶段，
        // 证据行 [ENTRYPOINT] side=client ... client lifecycle executed。
        if (artifact.ecosystem.isForgeLike()
                && nexus.load.SideDetector.env() == nexus.load.SideDetector.Env.CLIENT
                && loader instanceof nexus.load.NexusClassLoader bay) {
            return invokeForgeClientLifecycle(artifact, entries, bay, notes);
        }
        int invoked = 0;
        for (String entry : entries) {
            // 热修复 #4（Round 1 真实案例）：fabric "Class::method" 方法引用入口形态
            if (entry.contains("::")) {
                try {
                    String[] parts = entry.split("::");
                    Class<?> refClass = Class.forName(parts[0], true, loader);
                    Method ref = null;
                    // 热修复 #6（Round 2：carpet SERVER_INITIALIZER 形态）：
                    // 同名方法优先 0 参静态，其次任意参数的静态（可空实参），
                    // 最后实例方法（先构造实例）。
                    for (Method m : refClass.getDeclaredMethods()) {
                        if (m.getName().equals(parts[1]) && m.getParameterCount() == 0) {
                            ref = m;
                            break;
                        }
                    }
                    Object target = null;
                    if (ref == null) {
                        for (Method m : refClass.getDeclaredMethods()) {
                            if (m.getName().equals(parts[1])) {
                                ref = m;
                                if (!Modifier.isStatic(m.getModifiers())) {
                                    target = refClass.getDeclaredConstructor().newInstance();
                                }
                                break;
                            }
                        }
                    }
                    if (ref == null) {
                        // 热修复 #10（Round 3 实查：carpet.CarpetServer::SERVER_INITIALIZER
                        // 是 net.fabricmc.api.DedicatedServerModInitializer 类型的静态字段，
                        // 非方法引用）：静态字段入口——读字段实例并调用其 onInitialize 形态
                        try {
                            java.lang.reflect.Field field = null;
                            for (java.lang.reflect.Field f : refClass.getDeclaredFields()) {
                                if (f.getName().equals(parts[1]) && Modifier.isStatic(f.getModifiers())) {
                                    field = f;
                                    break;
                                }
                            }
                            if (field == null) {
                                notes.add(entry + " -> method-ref/field not found");
                                continue;
                            }
                            field.setAccessible(true);
                            Object initializer = field.get(null);
                            invoked++;
                            invokeInitializer(initializer, notes, entry);
                            continue;
                        } catch (Throwable t) {
                            notes.add(entry + " -> field-ref failed: " + classified(t));
                            continue;
                        }
                    }
                    ref.setAccessible(true);
                    Object[] args = new Object[ref.getParameterCount()];
                    invoked++;
                    ref.invoke(target, args);
                    notes.add(entry + " -> method-ref invoked OK (" + ref + ")");
                    continue;
                } catch (Throwable t) {
                    notes.add(entry + " -> method-ref failed: " + classified(t));
                    continue;
                }
            }
            Class<?> clazz;
            try {
                clazz = Class.forName(entry, true, loader);
            } catch (nexus.api.NexusProbeExitException blocked) {
                notes.add(entry + " -> exit attempt blocked by Nexus ExitGuard");
                continue;
            } catch (Throwable t) {
                // SA-3.4：类加载失败带分类标签（[CNFE]/[NCDFE]/[STATIC_INIT]…），
                // 服务端探测线程的 ClassNotFoundException/NoClassDefFoundError 从此
                // 在诊断串内可按标签聚合（不再混在裸堆栈文本里）。
                notes.add(entry + " -> classload failed: " + classified(t));
                continue;
            }
            // Nexus Shim 优先：实现了 nexus.api.NexusMod 即真实初始化
            if (NexusMod.class.isAssignableFrom(clazz)) {
                // SA-3.4：按入口隔离——旧实现无 try/catch，onNexusLoad 抛出即中止
                // 整个 probe（经看门狗落诊断，但其余入口不再被评估、也不知道是哪个
                // 入口抛的）。现单入口失败记 note 并继续，证据不吞。
                try {
                    NexusMod mod = (NexusMod) clazz.getDeclaredConstructor().newInstance();
                    String status = mod.onNexusLoad(context);
                    invoked++;
                    notes.add(entry + " -> NexusMod.onNexusLoad OK: " + status);
                } catch (Throwable t) {
                    notes.add(entry + " -> NexusMod.onNexusLoad failed: " + classified(t));
                }
                continue;
            }
            // Fabric ModInitializer 形态：无参构造 + onInitialize()
            try {
                Object instance = clazz.getDeclaredConstructor().newInstance();
                Method onInit = null;
                for (Method m : clazz.getMethods()) {
                    if (m.getName().equals("onInitialize") && m.getParameterCount() == 0
                            && Modifier.isPublic(m.getModifiers())) {
                        onInit = m;
                        break;
                    }
                }
                boolean serverInit = false;
                if (onInit != null) {
                    onInit.invoke(instance);
                    invoked++;
                    notes.add(entry + " -> onInitialize OK");
                    // SA-3.4（服务端入口选择缺陷）：main+server 双键登记的同一类
                    // （真实 Fabric Loader：两键各调一次 onInitialize / onInitializeServer）
                    // 旧实现只调 onInitialize——onInitializeServer 仅在"无 onInitialize"
                    // 分支查找，双键类的服务端初始化在专用服务端环境从未执行。
                    if (nexus.load.SideDetector.env()
                            == nexus.load.SideDetector.Env.SERVER_DEDICATED
                            && artifact.serverEntrypoints.contains(entry)) {
                        serverInit = invokeServerInitializer(clazz, instance, notes, entry);
                    }
                } else if (nexus.load.SideDetector.env()
                        == nexus.load.SideDetector.Env.SERVER_DEDICATED) {
                    // V9.5-R2：DedicatedServerModInitializer.onInitializeServer 此前从不
                    // 被调用（fabric.mod.json "server" 键入口类通常只实现该接口）。
                    int notesBefore = notes.size();
                    serverInit = invokeServerInitializer(clazz, instance, notes, entry);
                    if (!serverInit && notes.size() > notesBefore) {
                        // onInitializeServer 抛出：保持 V9.5-R2 原语义——不再走
                        // quilt/实例化回退（失败证据已记，不叠加"instantiated"附注）。
                        continue;
                    }
                }
                if (onInit != null || serverInit) {
                    continue;
                }
                // v3 生态补全：Quilt QSL ModInitializer（onInitialize(ModContainer)，真实签名）
                Method quiltInit = null;
                for (Method m : clazz.getMethods()) {
                    if (m.getName().equals("onInitialize") && m.getParameterCount() == 1
                            && Modifier.isPublic(m.getModifiers())
                            && m.getParameterTypes()[0].getName()
                                    .equals("org.quiltmc.loader.api.ModContainer")) {
                        quiltInit = m;
                        break;
                    }
                }
                if (quiltInit != null) {
                    Class<?> containerClass = quiltInit.getParameterTypes()[0];
                    // V9（T2-E）Quilt 垫片：留痕 + 语义默认值，绝不抛 UOE。
                    // 历史根因：v3-v8 的裸代理对 id() 之外的任何方法（metadata()/
                    // getRootPaths()/…）一律抛 UnsupportedOperationException，
                    // Quilt 模组在 onInitialize(ModContainer) 内首次触碰容器即瞬崩。
                    // 现按 V9 共享契约引用 nexus.runtime.BehaviorProbe（全 no-throw）：
                    // record("nexus.load.EntrypointInvoker.quiltModContainer", …) 留痕后
                    // 返回 instance()/typedDefault() 语义默认值。
                    Object container = java.lang.reflect.Proxy.newProxyInstance(
                            containerClass.getClassLoader(), new Class[] {containerClass},
                            (proxy, method, args) ->
                                    quiltContainerInvoke(artifact, proxy, method, args));
                    quiltInit.invoke(instance, container);
                    invoked++;
                    notes.add(entry + " -> QSL ModInitializer.onInitialize(ModContainer) OK");
                    continue;
                }
                invoked++;
                // SA-3.4：forge-like @Mod 类经本路径只做无参构造（无 Forge 生命周期总线）
                // ——dual_1.21.1 四槽客户端 NEXUS_LOADED 的真实依据即此行，诊断如实标注
                // 浅层语义，便于双端对照时识别"客户端能载"的含金量。
                // SA-4.8：客户端环境 + NexusClassLoader 舱已改走 invokeForgeClientLifecycle（完整
                // 客户端生命周期）；本分支仅剩非 client 环境 / 非 Nexus 舱的回退语义。
                notes.add(entry + " -> instantiated (no onInitialize method)"
                        + (artifact.ecosystem.isForgeLike()
                                ? " [forge-like @Mod entry: construction only,"
                                        + " no Forge lifecycle bus on entrypoint path]"
                                : ""));
            } catch (Throwable t) {
                notes.add(entry + " -> init failed: " + classified(t));
            }
        }
        if (invoked == 0) {
            // SA-3.4：零入口成功也要带选择证据（哪些入口被选中/跳过），服务端
            // "入口未被执行"与"入口执行全部失败"在报告面可区分。
            nexus.load.SideDetector.Env envNow = nexus.load.SideDetector.env();
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED, String.join("; ", notes)
                    + " [ENTRYPOINT side=" + envNow.label + " selected=" + entries
                    + " invoked=0]");
        }
        boolean anyFailure = notes.stream().anyMatch(n -> n.contains("failed"));
        return new ProbeResult(anyFailure ? CompatVerdict.ISOLATED_PROBED : CompatVerdict.NEXUS_LOADED,
                String.join("; ", notes));
    }

    /**
     * SA-4.8：forge-like 客户端环境完整客户端生命周期（真实 FML 客户端阶段序）：
     * NSME 种子预注入（SA-7.6，先于任何舱内类解析）-> construct（注入式构造器逐尝试）->
     * static subscribe -> FMLCommonSetupEvent ->
     * FMLClientSetupEvent（两代 MOD 总线）-> 批次级 LOAD_REGISTRIES / LOAD_COMPLETE。
     *
     * <p>判定口径：代表 @Mod 实例构造成功即 NEXUS_LOADED（与服务端 forge 批次收尾
     * 「constructed -> NEXUS_LOADED」同构；诊断逐类附 [FORGE] 证据行，静态订阅 / 处理器
     * 失败不吞）；全部 @Mod 类构造失败 -> ISOLATED_PROBED（EntrypointInvoker 既有语义：
     * 入口被真实调用但抛出跨版本诊断异常，已捕获——与改造前客户端 harness 的标签族
     * 一致，judge/报告面无标签漂移；服务端 forge 批次同况记 FAILED_DIAGNOSED，差异
     * 见 progress REQUESTS）；内核自身异常 -> FAILED_DIAGNOSED。
     * 证据行 {@code [ENTRYPOINT] side=client .. client lifecycle executed} 以 RESULT 级落
     * stdout + nexus-loader.log（冒烟 / judge 直接 grep）。</p>
     */
    private static ProbeResult invokeForgeClientLifecycle(ModArtifact artifact, List<String> entries,
            nexus.load.NexusClassLoader bay, List<String> notes) {
        // SA-7.6（SA-6.16 R6-16-3(b)）：客户端 forge-like 生命周期入口的 NSME 种子预注入。
        // SA-5.3 的 predefineInto 只挂服务端 ForgeKernel 批次（NexusKernel.buildLoader 建舱
        // define 时），ClientHarness 单舱路径不经 buildLoader → 种子面全冷，FD-1.21.1 客户端
        // defineList / registerComponentType NSME 每轮冷启动必现。此处与服务端同语义：按本舱
        // mod 字节需求门控注入实证种子影子（+ -Dnexus.home 学习面恢复），且必须先于
        // loadModClient 的任何舱内类解析（父链副本入舱字典后影子静默失效）。全量容错：
        // 预注入失败只记 note，不阻断生命周期（判定口径不变）。
        int nsmePredefined = 0;
        try {
            nsmePredefined = nexus.translate.nsme.NsmeBridgeConsumption
                    .predefineIntoClientLifecycle(bay, artifact.file.getFileName().toString());
        } catch (Throwable nsmeBridgeFailure) {
            nexus.core.NexusLogger.warn("NSME bridge client predefine skipped for "
                    + artifact.file.getFileName() + ": "
                    + nsmeBridgeFailure.getClass().getSimpleName());
        }
        if (nsmePredefined > 0) {
            notes.add("nsme-bridge client predefine=" + nsmePredefined + " shadow(s)");
        }
        nexus.forge.ForgeKernel.ModLoadResult r;
        try {
            r = nexus.forge.ForgeKernel.get().loadModClient(artifact, bay, entries);
        } catch (Throwable kernelFailure) {
            notes.add("client lifecycle kernel failure: " + classified(kernelFailure));
            nexus.core.NexusLogger.result("[ENTRYPOINT] side=client file=" + artifact.file.getFileName()
                    + " mod=" + artifact.modId + " client lifecycle executed=false reason=kernel-failure "
                    + classified(kernelFailure));
            return new ProbeResult(CompatVerdict.FAILED_DIAGNOSED, String.join("; ", notes)
                    + " [ENTRYPOINT side=client client-lifecycle=KERNEL_FAILURE]");
        }
        boolean ok = r.constructed();
        String line = "[ENTRYPOINT] side=client file=" + artifact.file.getFileName()
                + " mod=" + r.modId + " client lifecycle executed=true stages=CLASS_LOAD,CONSTRUCT,"
                + "STATIC_SUBSCRIBE,COMMON_SETUP,CLIENT_SETUP,LOAD_REGISTRIES,LOAD_COMPLETE"
                + " classes=" + r.classesConstructed + "/" + r.classesAttempted
                + " staticSubscribers=" + r.busSubscribers + " commonSetupHandlers=" + r.setupHandlers
                + " clientSetupHandlers=" + r.clientSetupHandlers
                + " verdict=" + (ok ? "OK" : "CONSTRUCT_FAILED");
        nexus.core.NexusLogger.result(line);
        notes.add(line);
        notes.add(r.diagnostic);
        String diagnostic = String.join("; ", notes);
        return new ProbeResult(ok ? CompatVerdict.NEXUS_LOADED : CompatVerdict.ISOLATED_PROBED, diagnostic);
    }

    /**
     * V9.5-R2 / SA-3.4：DedicatedServerModInitializer.onInitializeServer() 真实调用。
     * 返回是否真实调用；抛出记 note（含分类标签）并返回 false——调用方按既有
     * anyFailure 规则判 ISOLATED_PROBED，不吞证据。
     */
    private static boolean invokeServerInitializer(Class<?> clazz, Object instance,
            List<String> notes, String entry) {
        for (Method m : clazz.getMethods()) {
            if (m.getName().equals("onInitializeServer") && m.getParameterCount() == 0
                    && Modifier.isPublic(m.getModifiers())) {
                try {
                    m.invoke(instance);
                } catch (Throwable t) {
                    notes.add(entry + " -> onInitializeServer failed: " + classified(t));
                    return false;
                }
                notes.add(entry + " -> onInitializeServer OK (dedicated env)");
                return true;
            }
        }
        return false;
    }

    /**
     * v5（R8-1 提取面）：真实 fabric-loader 的 ModContainer 注入
     * （lithium/carpet/c2me 的 getModContainer(id).orElseThrow() 空容器
     * NPE —— v4 轮真实堆栈）。invoke 与 invokeMixinOnlyLoad 共用。
     *
     * <p>R8-1 增补：FabricLoaderImpl.gameDir/configDir 回填——真实 fabric
     * loader 在启动 init 时必置两字段（mod 契约面：ferritecore
     * ConfigFileHandler.finish 直接 Files.exists(getConfigDir())，null 即
     * NPE）；内核注入面此前只置 modMap/mods，configDir 恒 null → 服务端
     * ferritecore 类 mixin 插件构造即 NPE。现按 nexus.home（> cwd 回退）
     * 幂等回填 gameDir 与 configDir（best-effort 建目录），与真实 loader
     * 保证的契约对齐，mod 读写真实配置文件。</p>
     * <p>SA-3.4：返回 null = 注入链无异常；否则返回信息性附注（落诊断，不改判定）——
     * 旧实现只留 WARN，容器注入丢失在报告面不可见。</p>
     */
    private static String prepareFabricRegistry(ModArtifact artifact, URLClassLoader loader) {
        if (artifact.ecosystem.isFabricLike()) {
            try {
                String hostVer = null;
                nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
                if (engine != null) {
                    hostVer = engine.hostVersion();
                }
                nexus.load.FabricModRegistry.registerHost(hostVer);
                nexus.load.FabricModRegistry.register(artifact.modId, artifact.version,
                        artifact.file);
            } catch (Throwable injectFailed) {
                nexus.core.NexusLogger.warn("FabricModRegistry inject skipped: "
                        + injectFailed.getClass().getSimpleName());
                return "FabricModRegistry inject skipped (container lookups may NPE): "
                        + classified(injectFailed);
            }
            backfillFabricLoaderDirs();
        }
        return null;
    }

    /** R8-1：FabricLoaderImpl.gameDir/configDir 幂等回填（null 时才置，绝不覆盖既有值）。 */
    private static void backfillFabricLoaderDirs() {
        try {
            Class<?> impl = Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl",
                    true, EntrypointInvoker.class.getClassLoader());
            Object inst = impl.getField("INSTANCE").get(null);
            if (inst == null) {
                return;
            }
            java.nio.file.Path home = java.nio.file.Paths.get(
                    System.getProperty("nexus.home",
                            java.nio.file.Paths.get("").toAbsolutePath().toString()));
            java.lang.reflect.Field gameDir = findFieldUpChain(impl, "gameDir");
            java.lang.reflect.Field configDir = findFieldUpChain(impl, "configDir");
            if (gameDir != null && gameDir.get(inst) == null) {
                gameDir.set(inst, home);
            }
            if (configDir != null && configDir.get(inst) == null) {
                java.nio.file.Path cfg = home.resolve("config");
                configDir.set(inst, cfg);
                try {
                    java.nio.file.Files.createDirectories(cfg);
                } catch (Throwable dirFailed) {
                    nexus.core.NexusLogger.warn("fabric config dir create failed: "
                            + dirFailed.getClass().getSimpleName());
                }
                nexus.core.NexusLogger.info("FabricLoaderImpl dirs backfilled: gameDir="
                        + home + ", configDir=" + cfg);
            }
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn("FabricLoaderImpl dir backfill skipped: "
                    + t.getClass().getSimpleName());
        }
    }

    /** R8-1：字段沿类层级查找（FabricModRegistry.findField 同型，本类私有副本）。 */
    private static java.lang.reflect.Field findFieldUpChain(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                java.lang.reflect.Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException deeper) {
                // 继续向上
            }
        }
        return null;
    }

    /**
     * R8-1（A 簇 11 槽/轮·核心）：mixin-only 模组的真实装载执行器。
     *
     * <p>装载语义（与 Fabric Loader 真实行为对齐）：fabric.mod.json 无
     * entrypoints 但声明 mixins 的模组（starlight / ferritecore / lazydfu /
     * sodium 服务端视角等），其全部功能由 mixin 配置承载——装载 = 注册 mixin
     * 配置进 transformer 会话 + 配置资源真实解析 + plugin 类 onLoad 预载。</p>
     *
     * <p>验证深度分档（诚实边界，绝不虚记 LOADED）：</p>
     * <ul>
     *   <li><b>NEXUS_LOADED</b>：mixin 会话在线（MixinSupport.isActive：boot
     *       成功且 transformer 已捕获），每个声明配置均注册成功或按冲突决策
     *       门禁跳过（MIXIN-SKIP 是仲裁决策非失败），且配置资源全部可读、
     *       JSON 可解析，plugin 预载无异常——装载 mixin 配置即该模组的全部
     *       装载语义，真实执行完毕；</li>
     *   <li><b>RECOGNIZED_ISOLATED</b>：mixin 会话不在线（宿主委托 /
     *       管线离线降级），配置资源验证通过但无法真实注册——识别即隔离
     *       （不虚记装载，保持原 RECOGNIZED_ISOLATED 家族语义）；</li>
     *   <li><b>ISOLATED_PROBED</b>：任一配置资源缺失 / 不可解析 / plugin
     *       预载真实抛错——完整失败证据保留。</li>
     * </ul>
     */
    private static ProbeResult invokeMixinOnlyLoad(ModArtifact artifact,
            URLClassLoader loader) throws Exception {
        Thread.currentThread().setContextClassLoader(loader);
        // ModContainer 注入面与 entrypoint 探测同构（plugin onLoad 可能回查容器）
        prepareFabricRegistry(artifact, loader);
        int total = artifact.mixinConfigs.size();
        int registered = 0;
        int gated = 0;
        List<String> problems = new ArrayList<>();
        for (String configName : artifact.mixinConfigs) {
            // (1) 配置资源真实读取 + JSON 解析验证（配置面即模组面）
            String problem = verifyMixinConfigResource(loader, configName);
            if (problem != null) {
                problems.add(problem);
                continue;
            }
            // (2) 统一注册面（与 preloadMixinPlugins 同一注册点；幂等 +
            //     MIXIN-SKIP 冲突门禁语义一致）
            nexus.mixin.MixinSupport.registerThirdPartyConfig(configName);
            if (nexus.mixin.MixinSupport.skippedConfigs().contains(configName)) {
                gated++;
            } else {
                registered++;
            }
        }
        // (3) plugin 类 onLoad 真实预载（热修复 #7 同链路：lithium
        //     "The mixin plugin did not initialize the config!"）
        MixinPluginPreload preload = preloadMixinPlugins(artifact, loader);
        problems.addAll(preload.failures);
        if (!problems.isEmpty()) {
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED,
                    "MIXIN-ONLY load failed (real evidence): "
                            + String.join("; ", problems));
        }
        if (!nexus.mixin.MixinSupport.isActive()) {
            return new ProbeResult(CompatVerdict.RECOGNIZED_ISOLATED,
                    "MIXIN-ONLY recognized: " + total + " mixin config(s) validated"
                            + " readable+parseable; mixin subsystem inactive"
                            + " (host delegation / offline pipeline) — registration"
                            + " left to host loader (recognized, isolated)");
        }
        return new ProbeResult(CompatVerdict.NEXUS_LOADED,
                "MIXIN-ONLY load OK: " + total + " mixin config(s) declared -> "
                        + "registered=" + registered + ", conflict-gated=" + gated
                        + ", plugins-preloaded=" + preload.pluginsOk
                        + "; no entrypoints in metadata (mixin config load IS the"
                        + " mod's load path — R8-1)");
    }

    /** R8-1：mixin 配置资源验证——可读 + JSON 对象可解析（null = 通过）。 */
    private static String verifyMixinConfigResource(URLClassLoader loader, String configName) {
        try (java.io.InputStream in = loader.getResourceAsStream(configName)) {
            if (in == null) {
                return "mixin config resource not found in jar: " + configName;
            }
            String json = new String(in.readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonElement parsed =
                    com.google.gson.JsonParser.parseString(json);
            if (parsed == null || !parsed.isJsonObject()) {
                return "mixin config not a JSON object: " + configName;
            }
            return null;
        } catch (Throwable t) {
            return "mixin config unreadable/unparseable: " + configName
                    + " -> " + diagnosticOf(t);
        }
    }

    /**
     * V9（T2-E）：Quilt ModContainer 垫片回调 —— 留痕 + 语义默认值，绝不抛 UOE。
     *
     * 语义分层：
     *  - id()：真实 modId（真实数据，非垫片）；
     *  - Object 方法：hashCode/equals/toString 常规语义；
     *  - 其余方法：nexus.runtime.BehaviorProbe.record("nexus.load.
     *    EntrypointInvoker.quiltModContainer", 方法名->返回类型) 留痕后返回
     *    instance()/typedDefault() 语义默认值（全 no-throw 契约）。
     */
    private static Object quiltContainerInvoke(ModArtifact artifact, Object proxy,
            Method method, Object[] args) {
        String name = method.getName();
        if (name.equals("id")) {
            return artifact.modId;
        }
        if (method.getDeclaringClass() == Object.class) {
            if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (name.equals("equals")) {
                return proxy == args[0];
            }
            if (name.equals("toString")) {
                return "NexusQuiltModContainer(" + artifact.modId + ")";
            }
        }
        try {
            nexus.runtime.BehaviorProbe.record(
                    "nexus.load.EntrypointInvoker.quiltModContainer",
                    name + " -> " + method.getReturnType().getName());
        } catch (Throwable probeDown) {
            // 契约上 record 全 no-throw；此 catch 仅为极端防御（探针缺失/早期阶段），
            // 绝不改变垫片行为（仍返回语义默认值）。
            nexus.core.NexusLogger.warn("BehaviorProbe.record unavailable on Quilt shim: "
                    + probeDown.getClass().getSimpleName());
        }
        return quiltShimDefault(method.getReturnType());
    }

    /**
     * V9：返回类型的语义默认值。
     * 主径 typedDefault()（原生/包装零值、零长数组、List/Set/Map 空集合、
     * Optional.empty、其余类型内部本身会委托 instance() 反射尽力构造）；
     * 兜底径 instance()；契约上全 no-throw，双重 catch 后最终退 null
     * （引用类型 null 即 ABSENT 语义默认值，绝不抛）。
     * 原生类型本地零值兜底：代理层对原生返回 null 会直接 NPE，违反绝不抛铁律。
     */
    private static Object quiltShimDefault(Class<?> type) {
        if (type == void.class) {
            return null;
        }
        Object v = null;
        try {
            v = nexus.runtime.BehaviorProbe.typedDefault(type);
        } catch (Throwable primaryDown) {
            try {
                v = nexus.runtime.BehaviorProbe.instance(type);
            } catch (Throwable downToo) {
                v = null;
            }
        }
        if (v != null || !type.isPrimitive()) {
            return v;
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        if (type == double.class) {
            return Double.valueOf(0d);
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        return Integer.valueOf(0);
    }

    /** 字段/方法引用持有的初始化器真实调用（onInitialize / onServerStartup / accept 形态探测）。 */
    private static void invokeInitializer(Object initializer, List<String> notes, String entry) {
        if (initializer == null) {
            notes.add(entry + " -> initializer field is null");
            return;
        }
        Class<?> c = initializer.getClass();
        for (Class<?> iface = c; iface != null; iface = iface.getSuperclass()) {
            for (Method m : iface.getMethods()) {
                String n = m.getName();
                if ((n.equals("onInitialize") || n.equals("onServerStartup"))
                        && m.getParameterCount() == 0) {
                    try {
                        m.invoke(initializer);
                        notes.add(entry + " -> initializer " + n + "() OK (" + c.getName() + ")");
                        return;
                    } catch (Throwable t) {
                        notes.add(entry + " -> initializer " + n + "() failed: " + diagnosticOf(t));
                        return;
                    }
                }
            }
        }
        notes.add(entry + " -> initializer has no onInitialize/onServerStartup");
    }

    /**
     * 热修复 #7（Round 2 真实案例：lithium "The mixin plugin did not initialize
     * the config!"）：mixin 配置的 plugin 类在入口点执行前真实预载——
     * 反射调用其 onLoad(String)（真实 mod 代码执行，配置状态由插件自身初始化，
     * 非任何伪造）。解析失败/无 plugin 静默跳过（真实路径维持）。
     *
     * <p>R4-9（R3-10 REQUESTS 1 落地）：本方法是第三方 mod mixin 配置的唯一
     * 流入点（artifact.mixinConfigs）——每个配置在插件预载前先经
     * MixinSupport.registerThirdPartyConfig 统一注册面（全仓唯一
     * Mixins.addConfiguration 收敛点，注册前 isRegistrationBlocked 门禁：
     * 冲突败方 MIXIN-SKIP 真跳过）。探测时序天然晚于 Guard.collect/analyze +
     * Handler.reconcile（NexusKernel boot 先扫描分析后启动探测线程），门禁对
     * 第三方同时可见持久化决策与本会话首轮仲裁败方；fabric 宿主委托形态由
     * 包装内 booted 判定自守（不重复注册宿主自管配置）。</p>
     *
     * <p>R8-1：返回 {@link MixinPluginPreload} 结果面（日志输出与既有行为完全
     * 一致）——entrypoint 探测路径（invoke）忽略返回值，行为不变；mixin-only
     * 装载路径（invokeMixinOnlyLoad）消费 pluginsOk/failures 作为验证深度依据。</p>
     */
    private static MixinPluginPreload preloadMixinPlugins(ModArtifact artifact, URLClassLoader loader) {
        MixinPluginPreload result = new MixinPluginPreload();
        for (String configName : artifact.mixinConfigs) {
            // R4-9：第三方 mixin 配置统一注册（addConfig 门禁 + MIXIN-SKIP 败方真跳过）
            nexus.mixin.MixinSupport.registerThirdPartyConfig(configName);
            try {
                java.io.InputStream in = loader.getResourceAsStream(configName);
                if (in == null) {
                    continue;
                }
                byte[] all = in.readAllBytes();
                in.close();
                String json = new String(all, java.nio.charset.StandardCharsets.UTF_8);
                // 极简提取 "plugin": "com.foo.Bar"（gson 不引入依赖面）
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"plugin\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                if (!m.find()) {
                    continue;
                }
                Class<?> pluginClass = Class.forName(m.group(1), true, loader);
                // R8-1：onLoad 沿类层级查找（ferritecore 实测形态：Config 子类仅
                // 声明构造器，onLoad(String) 在抽象基类 FerriteMixinConfig——
                // 旧版只查 getDeclaredMethods() 首层，继承形态静默漏载）。静态
                // 优先语义不变（热修复 #6/#7 同链），实例方法用具体类构造。
                java.lang.reflect.Method onLoad = null;
                for (Class<?> c = pluginClass; c != null && onLoad == null;
                        c = c.getSuperclass()) {
                    for (Method mm : c.getDeclaredMethods()) {
                        if (mm.getName().equals("onLoad") && mm.getParameterCount() == 1
                                && Modifier.isStatic(mm.getModifiers())) {
                            onLoad = mm;
                            break;
                        }
                    }
                }
                Object target = null;
                if (onLoad == null) {
                    for (Class<?> c = pluginClass; c != null && onLoad == null;
                            c = c.getSuperclass()) {
                        for (Method mm : c.getDeclaredMethods()) {
                            if (mm.getName().equals("onLoad") && mm.getParameterCount() == 1) {
                                onLoad = mm;
                                if (!Modifier.isStatic(mm.getModifiers())) {
                                    target = pluginClass.getDeclaredConstructor().newInstance();
                                }
                                break;
                            }
                        }
                    }
                }
                if (onLoad != null) {
                    onLoad.setAccessible(true);
                    onLoad.invoke(target, configName);
                    result.pluginsOk++;
                    System.out.println("[NexusLoader] MixinPlugin preloaded for real: "
                            + pluginClass.getName() + ".onLoad(" + configName + ") static="
                            + Modifier.isStatic(onLoad.getModifiers()));
                }
            } catch (Throwable t) {
                result.failures.add("mixin plugin preload failed: " + configName
                        + " -> " + diagnosticOf(t));
                System.out.println("[NexusLoader] MixinPlugin preload diagnostic (real state): "
                        + configName + " -> " + diagnosticOf(t));
            }
        }
        return result;
    }

    /** R8-1：preloadMixinPlugins 结果面（pluginsOk=onLoad 真实预载成功数；failures=真实抛错清单）。 */
    private static final class MixinPluginPreload {
        int pluginsOk;
        final List<String> failures = new ArrayList<>();
    }

    /**
     * SA-3.4：异常链分类标签（探测线程 ClassNotFoundException / NoClassDefFoundError
     * 分类记录面）。沿 cause 链（上限 10 层）查找最具体的链接期/符号失败：
     * CNFE / NCDFE / NSFE / NSME / VERIFY（VerifyError）——链上任一层命中即为标签
     * （InvocationTargetException 包装的 NCDFE 仍归 NCDFE）；无链接期失败时按
     * STATIC_INIT（ExceptionInInitializerError，<clinit> 内非链接期异常）/
     * EXIT_BLOCKED（ExitGuard 拦截）/ INTERRUPTED / TIMEOUT / ERROR / EXCEPTION 归类。
     * 恒非 null，绝不抛。
     */
    public static String classify(Throwable t) {
        if (t == null) {
            return "UNKNOWN";
        }
        Throwable cur = t;
        int depth = 0;
        boolean staticInit = false;
        boolean interrupted = false;
        boolean timeout = false;
        while (cur != null && depth < 10) {
            if (cur instanceof ClassNotFoundException) {
                return "CNFE";
            }
            if (cur instanceof NoClassDefFoundError) {
                return "NCDFE";
            }
            if (cur instanceof NoSuchFieldError) {
                return "NSFE";
            }
            if (cur instanceof NoSuchMethodError) {
                return "NSME";
            }
            if (cur.getClass().getName().equals("java.lang.VerifyError")) {
                return "VERIFY";
            }
            if (cur instanceof ExceptionInInitializerError) {
                staticInit = true;
            }
            if (cur instanceof nexus.api.NexusProbeExitException) {
                return "EXIT_BLOCKED";
            }
            if (cur instanceof InterruptedException) {
                interrupted = true;
            }
            if (cur instanceof TimeoutException) {
                timeout = true;
            }
            cur = cur.getCause();
            depth++;
        }
        if (staticInit) {
            return "STATIC_INIT";
        }
        if (timeout) {
            return "TIMEOUT";
        }
        if (interrupted) {
            return "INTERRUPTED";
        }
        return t instanceof Error ? "ERROR" : "EXCEPTION";
    }

    /** SA-3.4：带分类标签的诊断串——"[TAG] <全链跟因诊断>"（note 文本统一入口）。 */
    public static String classified(Throwable t) {
        return "[" + classify(t) + "] " + diagnosticOf(t);
    }

    /**
     * v6：诊断串（VerifyError 详情保真版）。
     * VerifyError 的 Location/Reason/Expected/Found 是多行消息——v5 只取首行导致
     * “Bad return type”定位无从下手（create/Jade/Mekanism-1.21 全家族卡在这）。
     * 现保留完整消息（去换行压缩为 "; "，上限 700 字），前几层跟因帧数加大。
     */
    public static String diagnosticOf(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        // 热修复 #4b/#24（Round 1：InvocationTargetException 解包；Round 6：
        // servercore 的 ServiceConfigurationError 深链根因被吞）：全链跟因至根，
        // 输出按"层因"逐层拼接（绝不只留一层）。
        StringBuilder chain = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 10) {
            if (chain.length() > 0) {
                chain.append(" <- ");
            }
            chain.append(classAndMsg(cur));
            chain.append(frames(cur, depth >= 3 ? 4 : (depth == 0 ? 6 : 2)));
            cur = cur.getCause();
            depth++;
        }
        return chain.toString();
    }

    /** v6：完整消息（多行压缩为 "; "，上限 700 字——VerifyError 的
     *  Location/Reason/Expected/Found 段全部保留）。 */
    private static String classAndMsg(Throwable t) {
        String msg = String.valueOf(t.getMessage()).replace("\r\n", "\n");
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.replace('\n', ';');
        }
        if (msg.length() > 700) {
            msg = msg.substring(0, 700);
        }
        return t.getClass().getName() + ": " + msg;
    }

    private static String frames(Throwable t, int n) {
        StringBuilder sb = new StringBuilder();
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(n, frames.length); i++) {
            sb.append(" | ").append(frames[i]);
        }
        return sb.toString();
    }

    /** 兼容旧调用点（BukkitKernel 等经反射使用）。 */
    private static String legacySingleDiagnostic(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        String msg = String.valueOf(t.getMessage());
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.substring(0, nl);
        }
        if (msg.length() > 180) {
            msg = msg.substring(0, 180);
        }
        StringBuilder sb = new StringBuilder(t.getClass().getName()).append(": ").append(msg);
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(5, frames.length); i++) {
            sb.append(" | ").append(frames[i]);
        }
        return sb.toString();
    }
}
