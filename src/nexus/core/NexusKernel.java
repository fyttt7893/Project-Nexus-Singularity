package nexus.core;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import nexus.api.NexusContext;
import nexus.api.NexusEventBus;
import nexus.load.EntrypointInvoker;
import nexus.load.NexusClassLoader;
import nexus.mixin.MixinSupport;
import nexus.report.JsonReport;
import nexus.scan.ModScanner;

/**
 * NexusLoader 内核：premain 编排。
 *
 * 处置矩阵（nexus-design-reference.md §5、§7）：
 *  A. fabric 宿主 + fabric 系 mod + 版本匹配   -> HOST_DELEGATED（留在 mods/ 由 fabric-loader 真实初始化）
 *  B. 其余全部                                 -> 移入 nexus-quarantine/，隔离舱类加载 + 入口点看门狗探测
 *  C. vanilla 宿主                              -> 自有 Mixin 引导 + Instrumentation 桥 + Sentinel 验证
 */
public final class NexusKernel {

    private static final AtomicBoolean BOOTED = new AtomicBoolean(false);
    private static final NexusEventBus EVENT_BUS = new NexusEventBus();
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    /** v9：boot 前占位与检测终值均不使用 "unknown"（VersionDetector 契约）。 */
    private static String baseVersion = VersionDetector.UNRESOLVED;
    private static boolean fabricHost;
    private static boolean mixinOnline;
    private static String homeDir = "unknown";

    private NexusKernel() {
    }

    /** agent premain 入口（NexusAgent 调用）。 */
    public static void boot(String agentArgs, Instrumentation inst) {
        if (!BOOTED.compareAndSet(false, true)) {
            NexusLogger.warn("NexusKernel.boot called twice, ignoring");
            return;
        }
        Path home = resolveHome(agentArgs);
        NexusLogger.init(home);
        homeDir = home.toString();
        baseVersion = readBaseVersion(home);
        fabricHost = Files.exists(home.resolve("server").resolve("fabric-server-launch.jar"));

        // ---- v4 F7：双端侧别检测（最早完成，供全部后续路径使用） ----
        nexus.load.SideDetector.detect();
        NexusLogger.result("SIDE-DETECTION: env=" + nexus.load.SideDetector.env().label
                + " evidence=" + nexus.load.SideDetector.evidence());
        // ---- v8 F10：协议伪装配置（-Dnexus.gateway.spoof / -Dnexus.gateway.clientVersion） ----
        if (Boolean.getBoolean("nexus.gateway.spoof")) {
            nexus.net.ProtocolSpoofingHandler.configure(true,
                    System.getProperty("nexus.gateway.clientVersion", "unknown-client"));
        }
        // ---- v8 F10：资源补全下发自启（-Dnexus.assets.serve=true / .port） ----
        if (Boolean.getBoolean("nexus.assets.serve")) {
            try {
                int servePort = nexus.net.AssetAutoCompleter.serveHttp(
                        System.getProperty("nexus.assets.bind", "127.0.0.1"),
                        Integer.getInteger("nexus.assets.port", 8801), home);
                NexusLogger.result("F10-ASSET-AUTOCOMPLETE serving assets on port " + servePort);
            } catch (Throwable assetServeFailure) {
                NexusLogger.warn("F10 asset serve failed: " + assetServeFailure);
            }
        }
        // ---- v8 F11：Java 跨版本字节码转译就绪（boot 证据面）----
        // R2-4 / R1-12 收尾：切换到 canonical 实现（nexus.load，NexusClassLoader
        // 同源；nexus.compat 旧类仍在编译域，保留不动——内核域引用内核域，安全）。
        NexusLogger.result("F11-TRANSPILER " + nexus.load.JavaVersionTranspiler.describe());
        // ---- v8 F12：OpenGL 渲染器转移（LWJGL2 影子垫片 + GLFW 反射桥/无头后端） ----
        nexus.render.opengl.OpenGLRendererBridge.install(home);
        // ---- v4 F2：冲突持久化 + F3 菜单初始化 ----
        nexus.conflict.ConflictResolver.init(home);
        nexus.ui.NexusMenu.init(home);
        nexus.ui.NexusMenu.startInteractive();
        // ---- v4 F8：网络通道面（真实 TCP 监听，loopback） ----
        nexus.net.NexusChannels.registerBuiltinChannels(baseVersion);
        nexus.net.NexusChannels.startListener();
        int gwClientProto = Integer.getInteger("nexus.gateway.clientProto", -1);
        int gwServerProto = Integer.getInteger("nexus.gateway.serverProto", -1);
        if (gwClientProto > 0 && gwServerProto > 0) {
            nexus.net.ProtocolGateway.start(Integer.getInteger("nexus.gateway.port", 25564),
                    "127.0.0.1", Integer.getInteger("nexus.server.port", 25565),
                    gwClientProto, gwServerProto);
        }

        NexusLogger.info("NexusLoader " + version() + " booting: home=" + homeDir
                + " baseGameVersion=" + baseVersion
                + " hostMode=" + (fabricHost ? "fabric" : "vanilla")
                + " java=" + System.getProperty("java.vm.name") + " " + System.getProperty("java.version"));

        // ---- Mixin 子系统 ----
        if (fabricHost) {
            NexusLogger.info("Host owns fabric-loader: Mixin subsystem DELEGATED to host "
                    + "(fabric-loader will manage Mixin for the version-matched mods)");
            mixinOnline = false; // 宿主在线性由宿主日志证明（latest.log 的 fabric mixin 条目）
        } else {
            MixinSupport.boot();
            if (inst != null) {
                MixinSupport.installBridge(inst);
            }
            mixinOnline = MixinSupport.verifySentinel();
            NexusLogger.result("MIXIN-PIPELINE " + (mixinOnline
                    ? "ONLINE (runtime injection verified end-to-end)"
                    : "OFFLINE (boot failed or transform not applied, isolation-only mode)"));
        }

        // ---- DFU-Bytecode 转换引擎 + BukkitKernel（R-01 修复；R1-1 删除 HostWeaver：手写 ASM 织入 MC/混淆类违反红线 1，DedicatedServer 捕获全部回归 nexus-server-obf.mixins.json 版本化 Mixin） ----
        if (!fabricHost) {
            Path mappingFile = home.resolve("data").resolve("mappings")
                    .resolve(baseVersion + "_server_mappings.txt");
            nexus.translate.TranslationEngine engine = !Files.isRegularFile(mappingFile)
                    ? null
                    : nexus.translate.TranslationEngine.boot(mappingFile, baseVersion);
            if (engine == null) {
                NexusLogger.warn("TranslationEngine unavailable (mappings missing for "
                        + baseVersion + "): cross-version rewrite DISABLED, calls fail with REAL errors");
            }
            nexus.bukkit.BukkitKernel.boot();
        } else {
            nexus.bukkit.BukkitKernel.boot(); // fabric 宿主同样提供 Bukkit 面（类路径隔离，不冲突）
        }

        // ---- 扫描 ----
        List<ModArtifact> artifacts = new ArrayList<>();
        scanDirectory(home.resolve("mods"), artifacts);
        scanDirectory(home.resolve("plugins"), artifacts);
        for (ModArtifact a : artifacts) {
            NexusLogger.info(String.format("SCAN %s: eco=%s id=%s v=%s mc=%s ranges=%s entrypoints=%d classes=%d mcrefs=%d",
                    a.file.getFileName(), a.ecosystem, a.modId, a.version,
                    a.declaredMcVersions, a.versionRanges, a.entrypoints.size(),
                    a.classCount, a.minecraftRefs.size()));
        }

        // ---- v4 F4：混入矩阵（事前冲突分析 + 持久化决策自动应用） ----
        for (ModArtifact a : artifacts) {
            nexus.mixin.MixinConflictGuard.collect(a, a.file);
        }
        for (nexus.conflict.ConflictResolver.Conflict c
                : nexus.mixin.MixinConflictGuard.analyze()) {
            nexus.conflict.ConflictResolver.resolve(c);
        }

        // ---- 分流 ----
        List<ModArtifact> hostDelegated = new ArrayList<>();
        List<ModArtifact> quarantined = new ArrayList<>();
        List<ModArtifact> unreadable = new ArrayList<>();
        Path quarantineDir = home.resolve("nexus-quarantine");
        try {
            Files.createDirectories(quarantineDir);
        } catch (Exception e) {
            NexusLogger.error("cannot create quarantine dir, probes continue from original location", e);
        }
        for (ModArtifact a : artifacts) {
            if (a.classCount == 0 && a.ecosystem == Ecosystem.UNKNOWN) {
                unreadable.add(a);
                continue;
            }
            // v4 F6：无元数据 + 含 net/minecraft 替换类 = drop-in，沙箱化路由
            boolean dropIn = nexus.scan.DropInDetector.isDropIn(a);
            if (dropIn) {
                nexus.scan.DropInDetector.sandboxPolicyReport(a, a.file);
                a.markDropIn();
            }
            boolean infraJar = a.file.getFileName().toString().startsWith("infra-");
            if (fabricHost && (infraJar || (a.ecosystem.isFabricLike() && a.supports(baseVersion)))) {
                hostDelegated.add(a);
                // 关键：fabric-loader 扫描的是服务端 CWD 下的 mods/（server/mods/），
                // 而轮次 jar 位于轮次根 mods/ —— 委托必须同步复制到宿主扫描目录
                try {
                    Path serverMods = home.resolve("server").resolve("mods");
                    Files.createDirectories(serverMods);
                    Files.copy(a.file, serverMods.resolve(a.file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) {
                    NexusLogger.error("host delegation copy failed for " + a.file.getFileName(), e);
                }
                NexusLogger.result("NEXUS-MOD " + describe(a) + " -> HOST_DELEGATED "
                        + "(version-matched, copied into server/mods for fabric-loader native initialization)");
                continue;
            }
            Path target = quarantineDir.resolve(a.file.getFileName());
            try {
                if (Files.exists(target)) {
                    Files.move(target, quarantineDir.resolve(
                            System.nanoTime() + "-" + target.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(a.file, target, StandardCopyOption.REPLACE_EXISTING);
                a.setQuarantineFile(target);
                // 热修复 #1b（Round 2 真实案例：ForgeSrgRemapper 从未触发——
                // sidecar .nexus-meta 没随 jar 移动，readSidecarVersion 找不到）
                try {
                    Path sidecar = a.file.resolveSibling(a.file.getFileName().toString() + ".nexus-meta");
                    if (Files.isRegularFile(sidecar)) {
                        Files.move(sidecar, quarantineDir.resolve(
                                target.getFileName().toString() + ".nexus-meta"),
                                StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (Exception sidecarMoveFailure) {
                    NexusLogger.warn("sidecar move failed: " + sidecarMoveFailure);
                }
                quarantined.add(a);
            } catch (Exception e) {
                NexusLogger.error("quarantine move failed for " + a.file.getFileName()
                        + ", probing in place", e);
                a.setQuarantineFile(a.file);
                quarantined.add(a);
            }
        }

        // ---- 后台探测（不阻塞宿主 main） ----
        final List<ModArtifact> hostFinal = hostDelegated;
        final List<ModArtifact> quarantineFinal = quarantined;
        final List<ModArtifact> unreadableFinal = unreadable;
        Thread probeThread = new Thread(() -> {
            Map<String, Object> report = runProbes(home, hostFinal, quarantineFinal, unreadableFinal);
            try {
                JsonReport.write(home.resolve("nexus-report.json"), report);
                NexusLogger.result("nexus-report.json written to " + home.resolve("nexus-report.json"));
            } catch (Exception e) {
                NexusLogger.error("report write failed", e);
            }
        }, "nexus-probes");
        probeThread.setDaemon(true);
        probeThread.setPriority(Thread.NORM_PRIORITY - 1);
        probeThread.start();
    }

    /** 顺序探测隔离舱内全部 jar 并返回结构化结果。 */
    private static Map<String, Object> runProbes(Path home, List<ModArtifact> host,
            List<ModArtifact> quarantined, List<ModArtifact> unreadable) {
        NexusContext context = new NexusContext(baseVersion, fabricHost ? "fabric-host" : "vanilla-host", EVENT_BUS);
        Path infraJar = findInfraJar(home);
        Map<String, Object> results = new LinkedHashMap<>();
        List<Map<String, Object>> entries = new ArrayList<>();
        int nexusLoaded = 0;
        int isolatedProbed = 0;
        int recognized = 0;
        int timeout = 0;
        // R2-4：NSME/NSFE 诊断亚族计数（R1-5 五亚族，报告维度 nsmeFamilyCounts）
        final Map<String, Integer> nsmeFamilyCounts = new LinkedHashMap<>();

        // v3 生态补全：forge-like 批次声明 + 宿主生命周期等待器
        int forgeCount = 0;
        for (ModArtifact a : quarantined) {
            if (a.ecosystem.isForgeLike()) {
                forgeCount++;
            }
        }
        nexus.forge.ForgeKernel.get().beginBatch(forgeCount);
        if (forgeCount > 0) {
            nexus.forge.ForgeKernel.get().bootLifecycleWaiter();
        }
        // forge-like 待定条目（构造完成后等待宿主生命周期事件投递再定 verdict）
        final List<ModArtifact> forgePendingArtifacts = new ArrayList<>();
        final List<nexus.forge.ForgeKernel.ModLoadResult> forgePendingResults = new ArrayList<>();
        final List<NexusClassLoader> forgePendingLoaders = new ArrayList<>();


        for (ModArtifact a : unreadable) {
            Map<String, Object> m = artifactEntry(a, CompatVerdict.UNREADABLE, "no readable classes or metadata");
            entries.add(m);
            NexusLogger.result("NEXUS-MOD " + describe(a) + " -> UNREADABLE");
        }
        for (ModArtifact a : quarantined) {
            CompatVerdict verdict = CompatVerdict.ISOLATED_PROBED;
            String diagnostic = "";
            NexusClassLoader loader = null;
            boolean isVerifier = a.file.getFileName().toString().startsWith("nexus-verifier");
            try {
                loader = buildLoader(a, infraJar, home);
                // 热修复 #13（Round 3 真实案例：Chunky/任何调用 getWorlds() 的插件在
                // 世界加载前 onEnable -> IndexOutOfBounds）：真实 Bukkit 语义中
                // 插件在世界加载完成后启用——bukkit 系等待 worlds 就绪。
                if (a.ecosystem.isBukkitLike()) {
                    awaitWorldsReady(engineRef(), 180);
                }
                boolean needsHostCapture = isVerifier
                        || a.ecosystem.isFabricLike()
                        || a.ecosystem.isForgeLike()
                        || a.ecosystem.isBukkitLike(); // 热修复 #19：guava/宿主库依赖（真实 Bukkit 语义：插件在服务端初始化后加载）
                if (needsHostCapture) {
                    // 热修复 #6（Round 1 真实案例：krypton <clinit> 里 org.apache.logging.log4j
                    // 在宿主捕获前探测 → hostLoader 仍为 system → NCDFE）：
                    // verifier / fabric / quilt / forge 的探测必须等待 DedicatedServer
                    // 捕获（宿主 bundler 加载器就绪，MC/log4j/brigadier 可经宿主回退解析）。
                    for (int i = 0; i < 180; i++) {
                        nexus.translate.TranslationEngine eng = nexus.translate.TranslationEngine.get();
                        if (eng != null && eng.bridge().dedicatedServer() != null) {
                            break;
                        }
                        Thread.sleep(1000);
                    }
                    // v4 F7/F8：宿主捕获完成 -> 侧别补判 + 注册表指纹重算
                    nexus.load.SideDetector.refreshFromRuntime();
                    nexus.net.RegistrySyncEngine.invalidateCache();
                    nexus.bukkit.BukkitKernel bk = nexus.bukkit.BukkitKernel.get();
                    if (bk != null) {
                        bk.hostBridge().setVerifierLoader(loader);
                    }
                }
                if (a.ecosystem.isBukkitLike() && nexus.bukkit.BukkitKernel.get() != null) {
                    // Bukkit 系：真实生命周期 + 命令注册（R-01 修复：取代"识别后放弃"）
                    nexus.bukkit.BukkitKernel.PluginLoadResult r =
                            nexus.bukkit.BukkitKernel.get().loadPlugin(a, loader);
                    if (r.plugin == null) {
                        verdict = CompatVerdict.FAILED_DIAGNOSED;
                        diagnostic = r.diagnostic;
                    } else if (!r.commandLabels.isEmpty()) {
                        verdict = CompatVerdict.FUNCTIONAL_VERIFIED;
                        diagnostic = "onEnable executed; commands [/" + r.commandLabels
                                + "] registered into host Brigadier (round harness dispatches them via console)";
                    } else {
                        verdict = CompatVerdict.NEXUS_LOADED;
                        diagnostic = "onEnable executed; no commands declared in plugin.yml";
                    }
                } else if (a.ecosystem.isForgeLike()) {
                    // v3 生态补全：Forge / NeoForge 真实加载（构造 + 静态订阅 + MOD 总线 setup）
                    nexus.forge.ForgeKernel.ModLoadResult r = nexus.forge.ForgeKernel.get().loadMod(a, loader);
                    // verdict 在批次尾部（宿主生命周期事件真实投递后）统一计算
                    forgePendingArtifacts.add(a);
                    forgePendingResults.add(r);
                    forgePendingLoaders.add(loader);
                    continue;
                } else {
                    EntrypointInvoker.ProbeResult r = EntrypointInvoker.probe(
                            a, loader, context, 8000L, MixinSupport.selfJarPath());
                    verdict = r.verdict;
                    diagnostic = r.diagnostic;
                    if (isVerifier && verdict == CompatVerdict.NEXUS_LOADED
                            && diagnostic.contains(" OK") && !diagnostic.contains("MISMATCH")
                            && !diagnostic.contains("FAILED")) {
                        verdict = CompatVerdict.FUNCTIONAL_VERIFIED;
                        diagnostic = "cross-version getMaterial() translation verified: "
                                + diagnostic;
                    }
                    // v4 F1：跨版本自动补全（缺失内容 -> donor 内容库注入 -> 重试一次）
                    if ((verdict == CompatVerdict.ISOLATED_PROBED
                            || verdict == CompatVerdict.FAILED_DIAGNOSED
                            || verdict == CompatVerdict.TIMEOUT)
                            && nexus.translate.ContentInjector
                                    .isMissingContentDiagnostic(diagnostic)
                            && !isVerifier) {
                        String contentKey = nexus.translate.ContentInjector
                                .extractContentKey(diagnostic);
                        if (contentKey != null
                                && nexus.translate.ContentInjector.inject(contentKey, home)) {
                            EntrypointInvoker.ProbeResult retry = EntrypointInvoker.probe(
                                    a, loader, context, 8000L, MixinSupport.selfJarPath());
                            verdict = retry.verdict;
                            diagnostic = "[AUTO-CONTENT-INJECTED " + contentKey + "] "
                                    + retry.diagnostic;
                        } else if (contentKey != null) {
                            diagnostic = "[AUTO-CONTENT-INJECT-FAILED for " + contentKey
                                    + "] " + diagnostic;
                        }
                    }
                    // R3-6（R2-6 REQUEST #1 落地）：Fabric 成员 NSFE/NSME 反射重试消费点。
                    // 面板：ISOLATED_PROBED + 诊断含 NoSuchFieldError/NoSuchMethodError
                    // + Fabric 会话（buildLoader 对 !fabricHost 的 fabric-like mod 建
                    // FABRIC_CHAIN_TINYREMAPPER 会话）→ NsmeBridgeFabricMember 解析后
                    // 反射重试一次。成功改判 RECOGNIZED_ISOLATED（成员级桥验证成功 ≠
                    // 整舱功能验证，FUNCTIONAL_VERIFIED 保留给整舱真实执行面——诚实
                    // 边界）+ 诊断附桥证据；失败保持原诊断（不吞证据）；全程 try/catch
                    // 不扩散。叠加于 annotateNsmeSubfamily 之前——后者对增强后诊断仍
                    // 按原文解析计数（前缀无引号/"Class "，不扰动 parse），不替换其逻辑。
                    if (verdict == CompatVerdict.ISOLATED_PROBED && !isVerifier
                            && loader != null && isFabricSession(loader)
                            && (diagnostic.contains("NoSuchFieldError")
                                    || diagnostic.contains("NoSuchMethodError"))) {
                        NsmeRetryOutcome retry = nsmeFabricMemberRetry(diagnostic, loader);
                        if (retry.upgraded) {
                            verdict = CompatVerdict.RECOGNIZED_ISOLATED;
                            diagnostic = retry.diagnostic;
                        }
                    }
                }
            } catch (Throwable t) {
                verdict = CompatVerdict.FAILED_DIAGNOSED;
                diagnostic = "loader construction failed: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            } finally {
                if (loader != null && !isVerifier && verdict != CompatVerdict.FUNCTIONAL_VERIFIED
                        && verdict != CompatVerdict.NEXUS_LOADED) {
                    // R-02：失败舱卸载；成功舱保留（命令桥与控制台验收仍在引用）
                    try {
                        loader.unload();
                    } catch (Exception ignored) {
                    }
                } else if (loader != null) {
                    try {
                        loader.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            switch (verdict) {
                case NEXUS_LOADED:
                    nexusLoaded++;
                    break;
                case FUNCTIONAL_VERIFIED:
                    nexusLoaded++; // 归入加载成功计数 + 单独 functional 计数
                    break;
                case FAILED_DIAGNOSED:
                    isolatedProbed++;
                    break;
                case ISOLATED_PROBED:
                    isolatedProbed++;
                    break;
                case RECOGNIZED_ISOLATED:
                    recognized++;
                    break;
                case TIMEOUT:
                    timeout++;
                    break;
                default:
                    break;
            }
            // R2-4：NSME/NSFE 家族诊断亚族接线（parse+classify+annotate，文本前缀
            // "SRG_MEMBER: ..." 形态 + nsmeFamilyCounts 计数；不可解析保留原始诊断）。
            // 置于全部内容判定（F1 自动补全等）之后，不扰动既有分支。
            diagnostic = annotateNsmeSubfamily(diagnostic, nsmeFamilyCounts);
            entries.add(artifactEntry(a, verdict, diagnostic));
            NexusLogger.result("NEXUS-MOD " + describe(a) + " -> " + verdict.label
                    + (diagnostic.isEmpty() ? "" : " :: " + diagnostic));
            if (verdict.isLoadedOk() && verdict != CompatVerdict.HOST_DELEGATED) {
                NexusLogger.result("Loaded successfully: " + a.file.getFileName()
                        + " (" + verdict.label + ", " + a.ecosystem + ")");
            }
        }
        // v3：forge-like 批次收尾——宿主生命周期事件投递后统一计算 verdict
        if (!forgePendingArtifacts.isEmpty()) {
            nexus.forge.ForgeKernel fk = nexus.forge.ForgeKernel.get();
            boolean fired = fk.awaitLifecycle(240_000L);
            List<String> forgeCommands = fk.commandsRegistered();
            for (int i = 0; i < forgePendingArtifacts.size(); i++) {
                ModArtifact a = forgePendingArtifacts.get(i);
                nexus.forge.ForgeKernel.ModLoadResult r = forgePendingResults.get(i);
                NexusClassLoader loader = forgePendingLoaders.get(i);
                CompatVerdict verdict;
                String diagnostic;
                long executed = fk.handlersExecutedBy(a.modId);
                if (r.constructed() && executed > 0) {
                    verdict = CompatVerdict.FUNCTIONAL_VERIFIED;
                    diagnostic = "lifecycle handlers real-executed " + executed
                            + "x on host events; " + r.diagnostic;
                } else if (r.constructed()) {
                    verdict = CompatVerdict.NEXUS_LOADED;
                    diagnostic = "constructed + setup OK; no lifecycle handlers executed"
                            + (fired ? "" : " (host lifecycle not fired in 240s window)") + "; " + r.diagnostic;
                } else {
                    verdict = CompatVerdict.FAILED_DIAGNOSED;
                    diagnostic = r.diagnostic;
                }
                switch (verdict) {
                    case NEXUS_LOADED:
                    case FUNCTIONAL_VERIFIED:
                        nexusLoaded++;
                        break;
                    default:
                        isolatedProbed++;
                        break;
                }
                // R2-4：NSME/NSFE 亚族接线（forge 批次收尾路径，同主循环）
                diagnostic = annotateNsmeSubfamily(diagnostic, nsmeFamilyCounts);
                entries.add(artifactEntry(a, verdict, diagnostic));
                NexusLogger.result("NEXUS-MOD " + describe(a) + " -> " + verdict.label
                        + (diagnostic.isEmpty() ? "" : " :: " + diagnostic));
                if (verdict.isLoadedOk() && verdict != CompatVerdict.HOST_DELEGATED) {
                    NexusLogger.result("Loaded successfully: " + a.file.getFileName()
                            + " (" + verdict.label + ", " + a.ecosystem + ")");
                } else {
                    try {
                        loader.unload();
                    } catch (Exception ignored) {
                    }
                }
            }
            if (!forgeCommands.isEmpty()) {
                NexusLogger.result("NEXUS-FORGE-COMMANDS: " + forgeCommands
                        + " (real labels in host Brigadier dispatcher)");
            }
        }
        for (ModArtifact a : host) {
            entries.add(artifactEntry(a, CompatVerdict.HOST_DELEGATED,
                    "version-matched for " + baseVersion + "; initialization by host fabric-loader (see latest.log)"));
        }

        results.put("generatedAt", OffsetDateTime.now().format(TS));
        results.put("nexusLoaderVersion", version());
        results.put("baseGameVersion", baseVersion);
        results.put("hostMode", fabricHost ? "fabric" : "vanilla");
        results.put("mixinPipeline", fabricHost
                ? "DELEGATED_TO_HOST (fabric-loader)"
                : (mixinOnline ? "ONLINE" : "OFFLINE"));
        results.put("javaVersion", System.getProperty("java.version"));
        // v4 报告面：F7 侧别 / F8 网络 / F2 冲突 / F4 混入 / F1 自动补全
        results.put("sideDetection", nexus.load.SideDetector.describe());
        results.put("channels", nexus.net.NexusChannels.describeMap());
        results.put("registrySync", nexus.net.RegistrySyncEngine.describeMap());
        results.put("conflicts", nexus.conflict.ConflictResolver.describeMap());
        results.put("mixinMatrix", nexus.mixin.MixinConflictGuard.describeMap());
        results.put("autoContent", nexus.translate.ContentInjector.describeMap());
        List<String> dropInNames = new ArrayList<>();
        for (ModArtifact a : quarantined) {
            if (a.isDropIn()) {
                dropInNames.add(a.file.getFileName().toString());
            }
        }
        if (!host.isEmpty()) {
            for (ModArtifact a : host) {
                if (a.isDropIn()) {
                    dropInNames.add(a.file.getFileName().toString());
                }
            }
        }
        results.put("dropInSandboxed", dropInNames);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", host.size() + quarantined.size() + unreadable.size());
        summary.put("hostDelegated", host.size());
        summary.put("nexusLoaded", nexusLoaded);
        summary.put("isolatedProbed", isolatedProbed);
        summary.put("recognizedIsolated", recognized);
        summary.put("timeout", timeout);
        summary.put("unreadable", unreadable.size());
        // R2-4：NSME/NSFE 亚族维度（R1-5 五亚族；空 map = 本轮无该家族诊断）
        summary.put("nsmeFamilyCounts", nsmeFamilyCounts);
        results.put("summary", summary);
        results.put("artifacts", entries);
        NexusLogger.result("NEXUS-ROUND-SUMMARY: total=" + summary.get("total")
                + " host=" + summary.get("hostDelegated")
                + " loaded=" + summary.get("nexusLoaded")
                + " probed=" + summary.get("isolatedProbed")
                + " recognized=" + summary.get("recognizedIsolated")
                + " timeout=" + summary.get("timeout")
                + " unreadable=" + summary.get("unreadable")
                + (nsmeFamilyCounts.isEmpty() ? "" : " nsmeFamilyCounts=" + nsmeFamilyCounts));
        return results;
    }

    static nexus.translate.TranslationEngine engineRef() {
        return nexus.translate.TranslationEngine.get();
    }

    /**
     * R2-4：NSME/NSFE 家族诊断亚族接线（R1-5 NsmeBridgeRegistry 收尾）。
     *
     * 流程 = parse + classify + annotate：诊断文本含 NoSuchMethodError /
     * NoSuchFieldError 且可解析（真实 JVM 消息形态 A/B/E，见 NsmeBridgeRegistry
     * 类注释）时，亚族短名并入诊断文本前缀（如 "SRG_MEMBER: ..."）并附
     * annotate 的完整标注（含解析出的符号），同时累入 nsmeFamilyCounts
     * （runProbes 报告 summary 维度 + NEXUS-ROUND-SUMMARY 行）。
     * 不可解析（parse 返回 null）保留原始诊断不吞证据；非 NSME/NSFE 家族
     * 诊断原样返回（零扰动）。
     */
    private static String annotateNsmeSubfamily(String diagnostic,
            Map<String, Integer> nsmeFamilyCounts) {
        if (diagnostic == null || diagnostic.isEmpty()
                || !(diagnostic.contains("NoSuchMethodError")
                        || diagnostic.contains("NoSuchFieldError"))) {
            return diagnostic;
        }
        nexus.translate.nsme.NsmeBridgeRegistry.MissingSymbol symbol =
                nexus.translate.nsme.NsmeBridgeRegistry.parse(diagnostic);
        if (symbol == null) {
            return diagnostic; // R1-5 契约：无法解析不吞证据，保留原始诊断
        }
        String subfamily = nsmeSubfamilyShort(
                nexus.translate.nsme.NsmeBridgeRegistry.classify(symbol));
        nsmeFamilyCounts.merge(subfamily, 1, Integer::sum);
        return subfamily + ": " + diagnostic + " "
                + nexus.translate.nsme.NsmeBridgeRegistry.annotate(diagnostic);
    }

    /** 亚族短名（R1-5 Top5 五亚族命名；与 NsmeBridgeRegistry.Namespace 一一对应）。 */
    private static String nsmeSubfamilyShort(
            nexus.translate.nsme.NsmeBridgeRegistry.Namespace ns) {
        switch (ns) {
            case FORGE_SRG_MEMBER:
                return "SRG_MEMBER";
            case FABRIC_INTERMEDIARY_MEMBER:
                return "INTERMEDIARY_MEMBER";
            case MOJMAP_MEMBER_ON_OBF_OWNER:
                return "SIGNATURE_POLLUTION";
            case BUKKIT_API:
                return "BUKKIT_API";
            case MODLIB_API:
                return "MODLIB_API";
            default:
                return "UNKNOWN";
        }
    }

    // ================= R3-6：Fabric 成员 NSFE/NSME 反射重试（R2-6 REQUEST #1 落地） =================

    /** 重试结果：upgraded + 诊断（未升级时 diagnostic 原样返回，不吞证据）。 */
    static final class NsmeRetryOutcome {
        final boolean upgraded;
        final String diagnostic;

        NsmeRetryOutcome(boolean upgraded, String diagnostic) {
            this.upgraded = upgraded;
            this.diagnostic = diagnostic;
        }
    }

    /** R3-6：隔离舱会话是否为 Fabric 会话（buildLoader 对 !fabricHost 的 fabric-like
     * mod 建 mode=FABRIC_CHAIN_TINYREMAPPER 会话，与 TranslationEngine
     * .newFabricSession 同步；fabricHost 上版本不匹配的 fabric mod 无会话，不含）。 */
    static boolean isFabricSession(NexusClassLoader loader) {
        try {
            nexus.translate.TranslationEngine.TranslationSession session = loader.session();
            return session != null && "FABRIC_CHAIN_TINYREMAPPER".equals(session.mode);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * R3-6：Fabric 成员 NSFE/NSME 反射重试（诊断原文 → 桥解析 → 反射定位，一次）。
     *
     * 链：NsmeBridgeFabricMember.resolveDiagnostic（parse + dispatch，tiny 源自动
     * 携带——R2-6 已由 TinyRemapperIntegration.remapForHost 挂载宿主版数据）→
     * BridgePlan.resolved 时 Class.forName(plan.hostOwner, loader)（舱 host 回退链
     * 解析宿主类）+ getDeclaredField（NSFE 面）/ 方法名扫描（NSME 面）+ setAccessible。
     * 成员定位成功 → upgraded=true + "[NSME-BRIDGE <id> owner.member retry-verified
     * via reflection]" 前缀诊断（原诊断保留在后——不吞证据；前缀无引号与 "Class "，
     * 不扰动 annotateNsmeSubfamily 的 parse）。未解析 / 定位失败 / 异常 → upgraded=false
     * + 原诊断。全程 try/catch，绝不向探测循环扩散。
     */
    static NsmeRetryOutcome nsmeFabricMemberRetry(String diagnostic, NexusClassLoader loader) {
        try {
            if (diagnostic == null || loader == null) {
                return new NsmeRetryOutcome(false, diagnostic);
            }
            nexus.translate.nsme.NsmeBridgeRegistry.MissingSymbol symbol =
                    nexus.translate.nsme.NsmeBridgeRegistry.parse(diagnostic);
            nexus.translate.nsme.NsmeBridgeRegistry.BridgePlan plan =
                    nexus.translate.nsme.NsmeBridgeFabricMember.resolveDiagnostic(diagnostic);
            if (plan == null || !plan.resolved()) {
                return new NsmeRetryOutcome(false, diagnostic);
            }
            Class<?> hostClass = Class.forName(
                    plan.hostOwner.replace('/', '.'), false, loader);
            boolean located;
            if (symbol != null && symbol.field) {
                try {
                    java.lang.reflect.Field field =
                            hostClass.getDeclaredField(plan.hostMemberName);
                    field.setAccessible(true); // 反射型 mod 路径可用的访问面（R2-6 REQUEST (b)）
                    located = true;
                } catch (NoSuchFieldException notLocated) {
                    located = false;
                }
            } else {
                located = false;
                for (java.lang.reflect.Method m : hostClass.getDeclaredMethods()) {
                    if (m.getName().equals(plan.hostMemberName)) {
                        m.setAccessible(true);
                        located = true;
                        break;
                    }
                }
            }
            if (located) {
                NexusLogger.info("NSME-FABRIC-RETRY: member " + plan.hostOwner + "."
                        + plan.hostMemberName + " located via bridge " + plan.bridgeId
                        + " (" + plan.resolutionPath + ")"
                        + " -> verdict ISOLATED_PROBED -> RECOGNIZED_ISOLATED");
                return new NsmeRetryOutcome(true,
                        "[NSME-BRIDGE " + plan.bridgeId + " " + plan.hostOwner + "."
                                + plan.hostMemberName + " retry-verified via reflection] "
                                + diagnostic);
            }
            NexusLogger.info("NSME-FABRIC-RETRY: bridge resolved " + plan.hostOwner + "."
                    + plan.hostMemberName + " but member not located on host"
                    + " (diagnostic kept)");
            return new NsmeRetryOutcome(false, diagnostic);
        } catch (Throwable retryFailure) {
            // 重试失败：保持原诊断（不吞证据、不扩散）
            NexusLogger.info("NSME-FABRIC-RETRY: skipped ("
                    + retryFailure.getClass().getSimpleName() + ")");
            return new NsmeRetryOutcome(false, diagnostic);
        }
    }

    /** 等待宿主世界加载完成（getAllLevels 非空；超时返回——真实状态由后续调用暴露）。 */
    private static void awaitWorldsReady(nexus.translate.TranslationEngine engine, long timeoutSeconds) {
        if (engine == null) {
            return;
        }
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        boolean logged = false;
        while (System.currentTimeMillis() < deadline) {
            try {
                Object server = engine.bridge().dedicatedServer();
                if (server == null) {
                    Thread.sleep(1000);
                    continue;
                }
                java.lang.reflect.Method all = engine.bridge().mcMethod(
                        "net.minecraft.server.MinecraftServer", "getAllLevels", "");
                if (all == null) {
                    return; // 映射缺失：不阻塞（真实错误后续暴露）
                }
                Object levels = all.invoke(server);
                if (levels instanceof Iterable && ((Iterable<?>) levels).iterator().hasNext()) {
                    if (logged) {
                        NexusLogger.info("awaitWorldsReady: worlds now available");
                    }
                    return;
                }
                if (!logged) {
                    NexusLogger.info("awaitWorldsReady: worlds not loaded yet (real Bukkit "
                            + "lifecycle waits for level load)");
                    logged = true;
                }
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                return; // 解析失败：不阻塞
            }
        }
        NexusLogger.warn("awaitWorldsReady: timeout after " + timeoutSeconds + "s (probing continues)");
    }

    /**
     * v6 依赖池回退：data/components 按文件名前缀探测声明的依赖 jar（真实扫描
     * 验证 modId 匹配；同生态优先）。未找到返回 null（不伪造依赖存在）。
     */
    private static Path findPoolDependency(Path home, String depId,
            nexus.core.Ecosystem eco) {
        try {
            java.nio.file.DirectoryStream<Path> ds = java.nio.file.Files.newDirectoryStream(
                    home.resolve("data").resolve("components"), "*.jar");
            java.util.List<Path> candidates = new ArrayList<>();
            for (Path p : ds) {
                String fn = p.getFileName().toString();
                String norm = fn.toLowerCase(java.util.Locale.ROOT);
                String dep = depId.toLowerCase(java.util.Locale.ROOT).replace('_', '-');
                String depUs = depId.toLowerCase(java.util.Locale.ROOT);
                if (norm.startsWith(dep + "-") || norm.startsWith(depUs + "-")
                        || norm.contains(dep + "-") || norm.contains(depUs + "-")) {
                    candidates.add(p);
                }
            }
            for (Path p : candidates) {
                try {
                    ModArtifact scanned = nexus.scan.ModScanner.scanDeep(p);
                    if (depId.equals(scanned.modId)
                            || depId.equalsIgnoreCase(scanned.modId)) {
                        return p;
                    }
                } catch (Throwable scanFailure) {
                    // 池内坏 jar：跳过（不阻断）
                }
            }
        } catch (Throwable t) {
            // 池不存在或读失败：无回退
        }
        return null;
    }

    private static NexusClassLoader buildLoader(ModArtifact a, Path infraJar, Path home) throws Exception {
        Path file = a.quarantineFile() != null ? a.quarantineFile() : a.file;
        java.util.List<Path> extras = new ArrayList<>();
        if (infraJar != null) {
            extras.add(infraJar);
        }
        // v5 架构：MC 类型 API 面下沉 bay 本地（nexus-api.jar 与 mod 同命名空间重映射装载
        // ——VerifyError 根治，见 scripts/split-kernel-api.py）
        Path apiJar = home.resolve("dist").resolve("lib").resolve("nexus-api.jar");
        if (Files.isRegularFile(apiJar)) {
            extras.add(apiJar);
        }
        // v4 JarJar：META-INF/jarjar/ 内嵌依赖 jar 真实提取（真实 Forge jar-in-jar 语义；
        // Round 1 v4 真实案例：create-1.20.1 NCDFE com/tterrag/registrate/AbstractRegistrate）
        // V9.4：递归提取 JarJar（嵌套的嵌套）并单独记账，供 SRG 重映射循环使用
        java.util.List<Path> jarJarExtras = new ArrayList<>();
        collectJarJar(file, home, jarJarExtras, new java.util.HashSet<>());
        int jarJarBase = extras.size();
        extras.addAll(jarJarExtras);
        // v6 F5：声明的同生态 mod 依赖 jar 挂载（waystones->balm v5 16 轮真实 NCDFE 家族：
        // balm 作为独立 DEPENDENCY 槽存在，但从未挂到依赖方舱内 -> net.blay09.mods.balm.api.* 永远不可见）。
        // 同生态优先；未找到仅记录日志（不伪造依赖存在）。
        for (String depId : a.modDependencies) {
            java.util.List<ModArtifact> candidates;
            synchronized (ModArtifact.BY_MODID) {
                java.util.List<ModArtifact> raw = ModArtifact.BY_MODID.get(depId);
                candidates = raw == null ? java.util.List.of() : new ArrayList<>(raw);
            }
            ModArtifact chosen = null;
            for (ModArtifact cand : candidates) {
                if (cand.file.equals(a.file)) {
                    continue; // 自引用防护
                }
                if (cand.ecosystem == a.ecosystem) {
                    chosen = cand;
                    break;
                }
                // v6 修复：跨生态依赖不挂载（v6 冒烟实证：mekanism-neoforge 曾挂上
                // jei-forge（无同生态 jei 槽）——错误生态的 API 面会污染舱内命名空间）。
            }
            if (chosen != null) {
                Path depJar = chosen.quarantineFile() != null ? chosen.quarantineFile()
                        : chosen.file;
                if (java.nio.file.Files.isRegularFile(depJar)) {
                    extras.add(depJar);
                    NexusLogger.info("DependencyMount: " + a.modId + " bay += "
                            + depJar.getFileName() + " (declared dep '" + depId + "', "
                            + chosen.ecosystem + ")");
                }
            } else {
                // v6 依赖池回退：data/components 中按文件名前缀探测（jei->mezz_config
                // 等未入配额的库依赖；真实扫描验证 modId，不凭文件名断言）。
                Path poolHit = findPoolDependency(home, depId, a.ecosystem);
                if (poolHit != null) {
                    extras.add(poolHit);
                    NexusLogger.info("DependencyMount: " + a.modId + " bay += "
                            + poolHit.getFileName() + " (declared dep '" + depId
                            + "', resolved from component pool)");
                } else {
                    NexusLogger.info("DependencyMount: declared dep '" + depId
                            + "' for " + a.modId + " not present in batch (no jar mounted)");
                }
            }
        }
        // v5 修复：fabric-loader 不再作为 bay extra（内核加载器 KERNEL_LIBS 已提供——
        // bay 内子优先重复定义会产生第二个 FabricLoaderImpl 实例（空 modMap），
        // mod 侧 getModContainer 永远 ABSENT：lithium/carpet/c2me NPE 真实根因，
        // pre-invoke PRESENT/ABSENT 分裂证据 2026-12-26）。
        if (false && !fabricHost) {
            Path fl = home.resolve("dist").resolve("lib").resolve("fabric-loader.jar");
            if (Files.isRegularFile(fl)) {
                extras.add(fl);
            }
        }
        String name = "nexus-probe-" + (a.modId.isEmpty() ? file.getFileName().toString() : a.modId);
        nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
        String fileName = file.getFileName().toString();
        nexus.translate.TranslationEngine.TranslationSession session = null;
        if (engine != null && !fabricHost) {
            if (fileName.startsWith("nexus-verifier")) {
                session = engine.newLegacySession(null); // loader 在构造后回填
            } else if (a.ecosystem.isFabricLike()) {
                session = engine.newFabricSession(null);
                // v3 Fix 1（用户指令）：intermediary -> official 链式实时重映射
                // （TinyRemapper 0.15.0 真实库，mcp 官方 tiny + 宿主 server.jar classpath）
                file = nexus.translate.TinyRemapperIntegration.remapForHost(file, home, a.minecraftRefs);
            } else {
                // 热修复 #5/#25（Round 2：Forge mojmap 引用 NCDFE；Round 6：bukkit 插件的
                // 宿主库依赖（guava/brigadier）需 hostFallback——无会话=禁用宿主解析）：
                // Forge/NeoForge/Bukkit 系一律挂 LEGACY_MOJMAP 会话（翻译管线 + 宿主回退）。
                session = engine.newLegacySession(null);
            }
            if (a.ecosystem == Ecosystem.FORGE && !fabricHost) {
                // v3 生态补全：Forge 1.20.1- 的 SRG 命名空间三段链
                // srg -> obf(mod 版) -> mojmap -> obf(宿主)
                String modVersion = readSidecarVersion(file);
                // 热修复 #8（Round 1 真实案例：Clumps 1.16.5 引用 net/minecraft/entity/Entity——
                // tsrg 的 srg 侧本就是 MCP 包名结构，不能以 net.minecraft. 前缀判定 mojmap 时代）：
                // 判定依据 = sidecar 目标版本：Forge 1.20.2 起运行时为 mojmap（此前为 SRG）。
                boolean srgEra = modVersion != null && ModArtifact.compareMc(modVersion, "1.20.2") < 0;
                if (modVersion != null && srgEra) {
                    file = nexus.translate.TinyRemapperIntegration
                            .remapForgeSrgForHost(file, home, modVersion);
                    // V9.4：JarJar 内嵌库（Registrate/Ponder/flywheel）同样含 SRG 成员引用，
                    // 旧实现只重映射主 jar -> Create 的 f_256750_ NoSuchFieldError。
                    // V9.5 修复：旧循环只改写 jarJarExtras 局部表，装载器仍拿到
                    // extras 里的原始 jar（重映射从未生效）——同步回写 extras。
                    for (int i = 0; i < jarJarExtras.size(); i++) {
                        jarJarExtras.set(i, nexus.translate.TinyRemapperIntegration
                                .remapForgeSrgForHost(jarJarExtras.get(i), home, modVersion));
                        extras.set(jarJarBase + i, jarJarExtras.get(i));
                    }
                    // V9.5-R2：SRG 链挂到会话——加载期 NamespaceRemapper 对残留
                    // func_/m_、field_/f_ 引用按全局部键回退解析。
                    session.attachSrgChain(
                            nexus.translate.TinyRemapperIntegration.srgChainFor(modVersion));
                }
            }
        }
        NexusClassLoader loader = new NexusClassLoader(name, file, session,
                a.isDropIn(), extras.toArray(new Path[0]));
        // 翻译会话回填 + 生成类（旧版 Material 面 + NxAdapters）预定义
        if (session != null) {
            session.attachLoader(loader);
            loader.defineGenerated("nexus/translate/generated/NxAdapters",
                    engine.rewriteGenerated("nexus/translate/generated/NxAdapters",
                            engine.adapterClassBytes(), session));
            loader.defineGenerated("net/minecraft/world/level/material/Material",
                    nexus.translate.LegacySurface.materialClassBytes());
            NexusLogger.info("TranslationSession " + session.mode + " attached to " + fileName
                    + " (legacy API surface + adapters pre-defined)");
        }
        // V9.6 R1-9 接线：远古模组旧 API 桩层注入（.litemod/Rift/Meddle/1.6.4-Forge
        // 入口类加载可见性保证；真类优先，纯 drop-in 语料零注入零开销）
        try {
            int shims = nexus.load.DropInSandbox.installLegacyShims(loader, file);
            if (shims > 0) {
                NexusLogger.info("LegacyRedirectTable: " + shims
                        + " old-API shims injected into " + fileName + " bay");
            }
        } catch (Throwable shimFailure) {
            NexusLogger.warn("legacy shim install skipped for " + fileName + ": "
                    + shimFailure.getClass().getSimpleName());
        }
        return loader;
    }

    /** v4：JarJar 内嵌依赖提取（真实 Forge jar-in-jar + Fabric jij 双语义）。
     * META-INF/jarjar/*.jar（Forge JarJar）+ META-INF/jars/*.jar（Fabric jij）
     * -> nexus-remapped/jarjar/<mod>/ 展开，作为舱 extras 挂载。
     * Round 1 v4 真实案例：create-1.20.1 NCDFE com/tterrag/registrate/AbstractRegistrate。
     * v5 真实案例：krypton-0.2.8 CNFE com/velocitypowered/natives/util/Natives
     * （Fabric jij：velocity-native-3.3.0-SNAPSHOT.jar）。 */
    /** V9.4：递归收集 JarJar（含嵌套的嵌套），已访问 jar 去重。
     *  V9.6 R1-8 接线：委托 nexus.load.JarJarExtractor（深度防护/SHA 去重/
     *  条目级容错/[JARJAR] extracted 清单日志），签名与语义完全一致。 */
    private static void collectJarJar(Path jar, Path home, java.util.List<Path> out,
            java.util.Set<Path> seen) {
        nexus.load.JarJarExtractor.collectJarJar(jar, home, out, seen);
    }

    static java.util.List<Path> extractJarJar(Path modJar, Path home) {
        return nexus.load.JarJarExtractor.extractJarJar(modJar, home);
    }

    /** sidecar 元数据（fetch_round 脚本写入 <jar>.nexus-meta，JSON {"modVersion":...}）。 */
    private static String readSidecarVersion(Path jar) {
        try {
            Path meta = jar.resolveSibling(jar.getFileName().toString() + ".nexus-meta");
            if (!java.nio.file.Files.isRegularFile(meta)) {
                meta = jar.getParent() == null ? null
                        : jar.getParent().getParent() == null ? null
                        : jar.getParent().getParent().resolve("mods")
                                .resolve(jar.getFileName().toString() + ".nexus-meta");
                if (meta == null || !java.nio.file.Files.isRegularFile(meta)) {
                    return null;
                }
            }
            String json = new String(java.nio.file.Files.readAllBytes(meta), StandardCharsets.UTF_8);
            int idx = json.indexOf("\"modVersion\"");
            if (idx < 0) {
                return null;
            }
            int colon = json.indexOf(':', idx);
            int q1 = json.indexOf('"', colon + 1);
            int q2 = json.indexOf('"', q1 + 1);
            return q1 > 0 && q2 > q1 ? json.substring(q1 + 1, q2) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Forge SRG 时代判定：mojmap 时代的 mod 引用 net.minecraft.* 类（内省可见），SRG 时代引用短 obf 名（不可见）。 */
    private static boolean hasMojmapRefs(ModArtifact a) {
        for (String ref : a.minecraftRefs) {
            if (ref.startsWith("net.minecraft.")) {
                return true;
            }
        }
        return false;
    }

    /** mods/ 下版本匹配的 fabric 基础设施 jar（infra-fabric-api-*），供隔离舱 mod 解析 Fabric API 依赖。 */
    private static Path findInfraJar(Path home) {
        Path mods = home.resolve("mods");
        if (!Files.isDirectory(mods)) {
            return null;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(mods, "infra-*.jar")) {
            for (Path p : ds) {
                return p;
            }
        } catch (Exception ignored) {
            // 基础设施 jar 缺失不致命
        }
        return null;
    }

    private static Map<String, Object> artifactEntry(ModArtifact a, CompatVerdict verdict, String diagnostic) {
        Map<String, Object> m = new LinkedHashMap<>(a.toMap());
        m.put("verdict", verdict.label);
        m.put("diagnostic", diagnostic);
        m.put("quarantined", a.quarantineFile() != null);
        return m;
    }

    private static String describe(ModArtifact a) {
        String targets = a.declaredMcVersions.isEmpty()
                ? String.join(",", a.versionRanges)
                : String.join(",", a.declaredMcVersions);
        return String.format("%s [%s %s %s targets=%s]", a.file.getFileName(),
                a.ecosystem, a.modId, a.version, targets.isEmpty() ? "?" : targets);
    }

    private static void scanDirectory(Path dir, List<ModArtifact> out) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{jar,litemod}")) {
            List<Path> jars = new ArrayList<>();
            for (Path p : ds) {
                jars.add(p);
            }
            jars.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
            for (Path p : jars) {
                try {
                    out.add(ModScanner.scanDeep(p));
                } catch (Exception e) {
                    NexusLogger.error("scan crashed on " + p.getFileName(), e);
                }
            }
        } catch (Exception e) {
            NexusLogger.error("cannot scan " + dir, e);
        }
    }

    /** agent 参数 "k=v,k2=v2" 中解析 nexus.home。 */
    static Path resolveHome(String agentArgs) {
        String prop = System.getProperty("nexus.home");
        if (prop != null && !prop.isEmpty()) {
            return Paths.get(prop).toAbsolutePath();
        }
        if (agentArgs != null && !agentArgs.isEmpty()) {
            for (String kv : agentArgs.split(",")) {
                int eq = kv.indexOf('=');
                if (eq > 0 && "nexus.home".equals(kv.substring(0, eq).trim())) {
                    return Paths.get(kv.substring(eq + 1).trim()).toAbsolutePath();
                }
            }
        }
        return Paths.get("").toAbsolutePath();
    }

    /**
     * v9：baseGameVersion 检测委托 nexus.core.VersionDetector（8 级回退，
     * 绝不返回 "unknown"）。detect() 返回 null（或空串）时取 UNRESOLVED。
     * 日志：BASE-VERSION 一行 + 每条 diagnostics() 证据一行（NexusLogger.result，
     * 供脚本化 grep，跟随 SIDE-DETECTION 惯例）。
     * 方法签名不变（boot 调用方兼容）；检测器自行解析属性/文件/清单等环境来源。
     */
    private static String readBaseVersion(Path home) {
        String v = null;
        try {
            v = VersionDetector.detect();
        } catch (Throwable t) {
            NexusLogger.warn("VersionDetector.detect() crashed: " + t
                    + " (baseGameVersion falls back to " + VersionDetector.UNRESOLVED + ")");
        }
        if (v == null || v.isEmpty()) {
            v = VersionDetector.UNRESOLVED;
        }
        NexusLogger.result("BASE-VERSION: " + v + " (from " + detectorSource() + ")");
        try {
            for (String evidence : VersionDetector.diagnostics()) {
                if (evidence != null && !evidence.isEmpty()) {
                    NexusLogger.result("BASE-VERSION-EVIDENCE: " + evidence);
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("VersionDetector.diagnostics() unavailable: " + t);
        }
        return v;
    }

    /** 检测来源描述（VersionDetector.detectedFrom 不可用时退省略值，不阻断启动）。 */
    private static String detectorSource() {
        try {
            String from = VersionDetector.detectedFrom();
            return from != null && !from.isEmpty() ? from : "unknown-source";
        } catch (Throwable t) {
            return "unknown-source";
        }
    }

    static String version() {
        return NexusKernel.class.getPackage().getImplementationVersion() == null
                ? "1.0.0" : NexusKernel.class.getPackage().getImplementationVersion();
    }

    /** 独立自测入口（nexus.selftest.SelfTest 调用）。 */
    static String baseVersion() {
        return baseVersion;
    }

    /** v4：公开只读访问（NexusChannels / 菜单 / 网络栈使用）。 */
    public static String baseVersionSafe() {
        return baseVersion;
    }

    static boolean mixinOnline() {
        return mixinOnline;
    }

    /** 共享事件总线（自测与隔离舱 Mod 均可使用）。 */
    public static NexusEventBus eventBus() {
        return EVENT_BUS;
    }

    static String homeDir() {
        return homeDir;
    }
}
