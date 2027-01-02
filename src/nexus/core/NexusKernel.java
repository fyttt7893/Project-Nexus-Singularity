package nexus.core;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
import nexus.report.ReportState;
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

    /** v9：boot 前占位与检测终值均不使用 "unknown"（VersionDetector 契约）。 */
    private static String baseVersion = VersionDetector.UNRESOLVED;
    private static boolean fabricHost;
    private static boolean mixinOnline;
    private static String homeDir = "unknown";

    /**
     * R8-11：探测相存活标志（HOST-RESOURCE-WATCHDOG 生命周期锚点——
     * 探测线程启动前置 true、finally 清零，看门狗据此退场）。
     */
    static final AtomicBoolean PROBES_LIVE = new AtomicBoolean(false);

    /**
     * R8-11：看门狗置位的探测节流标志（hostResourceGate 读取）。置位时探测
     * 线程在工件之间让出调度窗口（CPU/GC/宿主 worldgen 缓冲），清除即恢复。
     */
    static volatile boolean probeThrottleEngaged;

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
        // R9-10 / SA-9.10 派生（R9-13 勘验）：NSME 桥学习决策跨 JVM 持久化——
        // data/nsme_decisions.json 幂等恢复进 LEARNED_GAPS（GAP_DEFS 白名单过滤
        // 旧引擎决策），使 GAP-LEARNED 自愈面跨轮/跨 boot 存活（chaos 每轮独立
        // JVM，此前每轮重学）。必须在 runProbes 前，首个舱即享恢复面；内部全量
        // 容错（缺文件=冷启动常态零行，损坏=warn 空面继续，绝不阻断 boot）。
        nexus.translate.nsme.NsmeBridgeConsumption.init(home);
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
        // ---- SA-3.3：报告账本——分流即登记全部工件，判定逐舱即时落盘 ----
        // 旧实现把全部判定攒到探测收尾才一次性写报告：探测环抛出 / harness 900s 窗口
        // 到期停止服务端 / JVM 被 kill → 磁盘上没有报告 → 全槽 ABSENT_FROM_REPORT。
        // 账本语义见 nexus.report.ReportState：host 委托在分流时即为终态、直接入账；
        // 隔离舱与不可读工件登记为待探（unprobedArtifacts 带原因），判定一出即入账
        // + 原子写盘；harness 任意时刻停止服务端，磁盘上都是「已完成判定 + 未探清单」。
        final ReportState report = new ReportState(home.resolve("nexus-report.json"),
                staticReportHeader(hostDelegated, quarantined));
        for (ModArtifact a : hostDelegated) {
            report.record(a, CompatVerdict.HOST_DELEGATED, hostDelegatedDiagnostic());
        }
        for (ModArtifact a : unreadable) {
            report.expect(a, "awaiting probe (routed unreadable: no readable classes or metadata)");
        }
        for (ModArtifact a : quarantined) {
            report.expect(a, "awaiting probe (isolated bay)");
        }
        report.persistQuietly(ReportState.PHASE_TRIAGE);
        // JVM 退出兜底：harness 在探测收尾前停止服务端（SIGTERM 触发钩子；SIGKILL 无法
        // 兜底——逐舱落盘已把损失压到「当前舱」）。已完成（complete=true）时零操作。
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(
                    () -> report.shutdownFlush("JVM shutdown before this artifact was probed "
                            + "(harness stop / host exit while probes were running)"),
                    "nexus-report-shutdown-flush"));
        } catch (Throwable shutdownHookFailure) {
            NexusLogger.warn("report shutdown hook not registered: " + shutdownHookFailure);
        }
        // R7-4 probe 心跳：probe 线程静默死亡时 harness 只能等满 900s 超时窗口才能
        // 判定失败。每 15s 一条 NEXUS-PROBE-BEAT <done>/<total>（NexusLogger.result，
        // 对齐 SENTINEL-BEAT 内存快照标记行模式）。done 从日志快照数 NEXUS-MOD
        // 判定行（分流 HOST_DELEGATED + 逐舱探测各发一条，与 runProbes 内部逻辑零
        // 耦合），total = 三路分流总和。
        final int beatTotal = hostFinal.size() + quarantineFinal.size() + unreadableFinal.size();
        Thread probeThread = new Thread(() -> {
            Thread beat = new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        Thread.sleep(15_000L);
                    } catch (InterruptedException e) {
                        return;
                    }
                    NexusLogger.result("NEXUS-PROBE-BEAT "
                            + countProbedFromSnapshot() + "/" + beatTotal);
                }
            }, "nexus-probes-beat");
            beat.setDaemon(true);
            beat.start();
            // R8-11 HOST-RESOURCE-WATCHDOG：探测相资源压力看门狗（启动/退场随
            // 探测相；详见 startHostResourceWatchdog 注释——R04 1.18.2 spawn
            // 卡死根因承接：探测相重映射峰值 × 外部 javac → 全局 OOM 杀宿主）。
            PROBES_LIVE.set(true);
            Thread resourceWatchdog = startHostResourceWatchdog();
            Throwable fatal = null;
            try {
                runProbes(home, quarantineFinal, unreadableFinal, report);
                // SA-3.3：终态快照先原子落盘，再发 NEXUS-ROUND-SUMMARY——harness grep 到
                // SUMMARY 行时报告必然已在磁盘（旧序：SUMMARY 在 runProbes 内先发、报告
                // 在其后才写，harness 命中即 stop 存在竞态；探测环抛出时更是整份不落盘）。
                report.finish(NexusKernel::richSections);
                NexusLogger.result("nexus-report.json written to " + home.resolve("nexus-report.json")
                        + " (" + report.judged() + "/" + report.expected() + " judged, "
                        + report.persistStats() + ")");
                NexusLogger.result("NEXUS-ROUND-SUMMARY: " + report.summaryLine());
            } catch (Throwable t) {
                fatal = t;
                // SA-3.3：探测环异常不再吞掉已完成判定——未探工件标注中止原因后照常落盘
                report.abort(t);
            } finally {
                PROBES_LIVE.set(false);
                probeThrottleEngaged = false;
                resourceWatchdog.interrupt();
                beat.interrupt();
                // R7-4 终态行：正常 = runProbes 尾部既有 NEXUS-ROUND-SUMMARY（不重复发）；
                // 异常 = 同前缀 ERROR 行，harness 对 NEXUS-ROUND-SUMMARY 的 grep 仍命中，
                // 免得 900s 后只见超时不见原因（R6-13 premain 栈教训的 probe 侧镜像）。
                if (fatal != null) {
                    NexusLogger.error("probe thread died", fatal);
                    NexusLogger.result("NEXUS-ROUND-SUMMARY: ERROR=" + fatal.getClass().getSimpleName()
                            + ": " + fatal.getMessage() + " — nexus-probes thread aborted, "
                            + countProbedFromSnapshot() + "/" + beatTotal + " artifacts judged; "
                            + "check nexus-boot-failed.txt (premain side) and nexus-loader.log for the full stack");
                }
            }
        }, "nexus-probes");
        probeThread.setDaemon(true);
        probeThread.setPriority(Thread.NORM_PRIORITY - 1);
        probeThread.start();
    }

    /**
     * R7-4：从 NexusLogger 内存快照统计已出判定行（NEXUS-MOD）的工件数，供
     * nexus-probes 心跳/终态行报告 <done>。匹配含完整日志前缀（"] [RESULT] [NexusLoader] "）
     * 的 NEXUS-MOD 行，避免误计诊断文本中的偶然子串；与 runProbes 内部逻辑零耦合。
     */
    static int countProbedFromSnapshot() {
        int done = 0;
        for (String line : NexusLogger.tail()) {
            if (line.contains("] [RESULT] [NexusLoader] NEXUS-MOD ")) {
                done++;
            }
        }
        return done;
    }

    /**
     * 顺序探测隔离舱内全部 jar；每个判定经 {@link ReportState} 入账并即时落盘
     * （SA-3.3：报告不再依赖探测环走到最后一行；返回 void，终态快照由调用方 finish）。
     */
    private static void runProbes(Path home, List<ModArtifact> quarantined,
            List<ModArtifact> unreadable, ReportState report) {
        NexusContext context = new NexusContext(baseVersion, fabricHost ? "fabric-host" : "vanilla-host", EVENT_BUS);
        Path infraJar = findInfraJar(home);
        // R2-4：NSME/NSFE 诊断亚族计数（R1-5 五亚族，报告维度 nsmeFamilyCounts）
        final Map<String, Integer> nsmeFamilyCounts = new LinkedHashMap<>();
        report.setNsmeFamilyCounts(nsmeFamilyCounts);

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
            String diagnostic = "no readable classes or metadata";
            report.record(a, CompatVerdict.UNREADABLE, diagnostic);
            report.persistQuietly(ReportState.PHASE_PROBING);
            NexusLogger.result("NEXUS-MOD " + describe(a) + " -> " + CompatVerdict.UNREADABLE.label
                    + " :: " + diagnostic);
        }
        for (ModArtifact a : quarantined) {
            hostResourceGate(); // R8-11：看门狗压力置位时工件间让出调度窗口
            CompatVerdict verdict = CompatVerdict.ISOLATED_PROBED;
            String diagnostic = "";
            NexusClassLoader loader = null;
            boolean isVerifier = a.file.getFileName().toString().startsWith("nexus-verifier");
            // SA-6.7：forge 批次舱铉钉标记——批次收尾（RegisterCommandsEvent 派发）前保持存活
            boolean forgeBayPinned = false;
            try {
                loader = buildLoader(a, infraJar, home);
                // 热修复 #13（Round 3 真实案例：Chunky/任何调用 getWorlds() 的插件在
                // 世界加载前 onEnable -> IndexOutOfBounds）：真实 Bukkit 语义中
                // 插件在世界加载完成后启用——bukkit 系等待 worlds 就绪。
                if (a.ecosystem.isBukkitLike()) {
                    awaitWorldsReady(engineRef(), hostReadinessWaitSeconds());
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
                    awaitHostCapture();
                    // v4 F7/F8：宿主捕获完成 -> 侧别补判 + 注册表指纹重算
                    nexus.load.SideDetector.refreshFromRuntime();
                    nexus.net.RegistrySyncEngine.invalidateCache();
                    // V9.6 R5-14 修正：setVerifierLoader 只能由 verifier 工件设置——
                    // 旧实现对每个 bukkit/fabric/forge 工件覆写，/nexus-verify 查错 bay
                    // 致 CNFE（round_16 日志实证：verifier 已 FUNCTIONAL_VERIFIED 但
                    // 探针查的是最后覆写者的加载器）。Bukkit 插件的宿主访问走
                    // BukkitKernel.loadPlugin(a, loader) 自身的 loader，不依赖此处。
                    if (isVerifier) {
                        nexus.bukkit.BukkitKernel bkV = nexus.bukkit.BukkitKernel.get();
                        if (bkV != null) {
                            bkV.hostBridge().setVerifierLoader(loader);
                        }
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
                    // SA-6.7：舱铉钉至批次收尾——RegisterCommandsEvent 必须在 mod 监听器存活期
                    // 派发（真实 FML 服务端启动时序）；此前的逐舱 finally 卸载是 SA-5.12 发现的
                    // “mods registered 0 real command(s)” 根因（总线订阅先被 unregisterAll 清空）
                    forgeBayPinned = true;
                    // SA-3.3：账本标注该舱处于 forge 批次等待（宿主生命周期投递后才定
                    // verdict）——探测环若在批次收尾前中止，报告如实说明其未判原因。
                    report.expectReason(a, "forge batch: constructed, awaiting host lifecycle events "
                            + "for verdict (batch finalization)");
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
                if (forgeBayPinned && loader != null) {
                    // SA-6.7：forge 批次舱保持完全存活（不 unload、不 close——关 jar 句柄会断
                    // handler 惰性类装载）至批次收尾：awaitLifecycle 在此主动驱动宿主生命周期
                    // （RegisterCommandsEvent 派发）后再按 verdict 统一卸载/保留。
                } else if (loader != null && !isVerifier && verdict != CompatVerdict.FUNCTIONAL_VERIFIED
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
            // SA-3.3：判定链尾部（亚族标注 / 入账 / 日志）逐项容错——单舱任何一步抛出
            // 不再击穿探测环（旧实现此处抛出 = runProbes 整体死亡 = 报告永不落盘）。
            try {
                // R2-4：NSME/NSFE 家族诊断亚族接线（parse+classify+annotate，文本前缀
                // "SRG_MEMBER: ..." 形态 + nsmeFamilyCounts 计数；不可解析保留原始诊断）。
                // 置于全部内容判定（F1 自动补全等）之后，不扰动既有分支。
                diagnostic = annotateNsmeSubfamily(diagnostic, nsmeFamilyCounts);
            } catch (Throwable annotateFailure) {
                diagnostic = diagnostic + " [nsme-annotate failed: " + annotateFailure + "]";
            }
            // SA-3.3：三态必落盘——判定即入账 + 原子写盘（计数由账本从 verdict 推导）
            report.record(a, verdict, diagnostic);
            report.persistQuietly(ReportState.PHASE_PROBING);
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
            boolean fired = false;
            List<String> forgeCommands;
            try {
                // SA-6.7：批次收尾主动驱动宿主生命周期（forge 舱仍全部存活）——awaitLifecycle
                // 在宿主就绪时同步投递 ServerAboutToStart -> ServerStarting ->
                // REGISTER_COMMANDS -> ServerStarted（幂等，与 waiter 竞争只投一份），
                // RegisterCommandsEvent 派发确定性地先于下方逐舱 unload。
                fired = fk.awaitLifecycle(240_000L);
                forgeCommands = fk.commandsRegistered();
            } catch (Throwable batchFailure) {
                // SA-3.3：批次等待/命令表自身异常不击穿收尾——按「宿主生命周期未投递」
                // 继续逐舱判定（诊断保留真实异常，不伪造 executed 计数）
                NexusLogger.error("forge batch finalization degraded (awaitLifecycle/commandsRegistered threw)",
                        batchFailure);
                forgeCommands = new ArrayList<>();
            }
            for (int i = 0; i < forgePendingArtifacts.size(); i++) {
                ModArtifact a = forgePendingArtifacts.get(i);
                nexus.forge.ForgeKernel.ModLoadResult r = forgePendingResults.get(i);
                NexusClassLoader loader = forgePendingLoaders.get(i);
                CompatVerdict verdict;
                String diagnostic;
                try {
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
                    // R2-4：NSME/NSFE 亚族接线（forge 批次收尾路径，同主循环）
                    diagnostic = annotateNsmeSubfamily(diagnostic, nsmeFamilyCounts);
                } catch (Throwable finalizeFailure) {
                    // SA-3.3：单舱收尾异常 → 该舱记 FAILED_DIAGNOSED（诊断保真），其余舱照常
                    verdict = CompatVerdict.FAILED_DIAGNOSED;
                    diagnostic = "forge batch finalization exception: " + finalizeFailure
                            + "; " + r.diagnostic;
                }
                // SA-3.3：批次判定同样即时入账落盘（计数由账本从 verdict 推导）
                report.record(a, verdict, diagnostic);
                report.persistQuietly(ReportState.PHASE_PROBING);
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
    }

    /**
     * SA-3.3：终态快照的子系统维度（旧 runProbes 尾部 results.put 面，键名不变）。
     * 逐项容错：单个 describeMap 抛出只把该项降级为 unavailable 说明，不再击穿整份
     * 报告（旧实现任一抛出 = 探测线程死亡 = 零报告）。
     */
    private static Map<String, Object> richSections() {
        Map<String, Object> m = new LinkedHashMap<>();
        // v4 报告面：F7 侧别 / F8 网络 / F2 冲突 / F4 混入 / F1 自动补全
        putSection(m, "sideDetection", nexus.load.SideDetector::describe);
        putSection(m, "channels", nexus.net.NexusChannels::describeMap);
        putSection(m, "registrySync", nexus.net.RegistrySyncEngine::describeMap);
        putSection(m, "conflicts", nexus.conflict.ConflictResolver::describeMap);
        putSection(m, "mixinMatrix", nexus.mixin.MixinConflictGuard::describeMap);
        putSection(m, "autoContent", nexus.translate.ContentInjector::describeMap);
        return m;
    }

    /** 单维度容错装配（richSections 子项）。 */
    private static void putSection(Map<String, Object> target, String key,
            java.util.function.Supplier<Object> section) {
        try {
            target.put(key, section.get());
        } catch (Throwable t) {
            target.put(key, "unavailable: " + t.getClass().getName() + ": " + t.getMessage());
        }
    }

    /**
     * SA-3.3：分流时已知的静态报告头（键名与旧报告一致；每次快照原样并入，
     * generatedAt 由账本逐次打戳）。drop-in 清单在分流阶段已定（markDropIn 于分流）。
     */
    private static Map<String, Object> staticReportHeader(List<ModArtifact> host,
            List<ModArtifact> quarantined) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("nexusLoaderVersion", version());
        h.put("baseGameVersion", baseVersion);
        h.put("hostMode", fabricHost ? "fabric" : "vanilla");
        h.put("mixinPipeline", fabricHost
                ? "DELEGATED_TO_HOST (fabric-loader)"
                : (mixinOnline ? "ONLINE" : "OFFLINE"));
        h.put("javaVersion", System.getProperty("java.version"));
        List<String> dropInNames = new ArrayList<>();
        for (ModArtifact a : quarantined) {
            if (a.isDropIn()) {
                dropInNames.add(a.file.getFileName().toString());
            }
        }
        for (ModArtifact a : host) {
            if (a.isDropIn()) {
                dropInNames.add(a.file.getFileName().toString());
            }
        }
        h.put("dropInSandboxed", dropInNames);
        return h;
    }

    /** 宿主委托舱的诊断文本（分流即终态；与旧报告文案一致）。 */
    private static String hostDelegatedDiagnostic() {
        return "version-matched for " + baseVersion
                + "; initialization by host fabric-loader (see latest.log)";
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
        // R5-3（R4-2 产物落地·消费点 1）：可桥接缺员学习——NSME/NSFE/ICCE 诊断经
        // NsmeBridgeConsumption（内部 parse+dispatch）匹配 Builder.configure /
        // Lazy.of 两族时记入学习集，供后续隔离舱 define 时预定义桥类（消费点 2 =
        // buildLoader）。链路详见 NsmeBridgeConsumption 类注释；本调用自带全量
        // try/catch，绝不向诊断路径扩散。
        nexus.translate.nsme.NsmeBridgeConsumption.learnFromDiagnostic(diagnostic);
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

    /**
     * R8-11：探测相资源节流门（看门狗置位时让出调度窗口）。
     *
     * <p>R04（1.18.2）实锤链：2 核/4GB 无 swap 沙箱，探测相 71 舱重映射与宿主
     * spawn worldgen 并发 → JVM anon-rss 2.6GB 顶格 + 并行 javac 触发全局 OOM
     * → 宿主被 SIGKILL（dmesg 14:53:19Z == run.out 末行 14:53:18）→ harness
     * Done-watch 以进程死亡提前 FATAL。每工件之间最多让出 4×750ms，健康轮次
     * 标志不置位时零开销直接返回。</p>
     */
    static void hostResourceGate() {
        if (!probeThrottleEngaged) {
            return;
        }
        for (int i = 0; i < 4 && probeThrottleEngaged && PROBES_LIVE.get(); i++) {
            try {
                Thread.sleep(750L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * R8-11 HOST-RESOURCE-WATCHDOG：探测相期间的宿主资源压力看门狗。
     *
     * <p>每 15s 采样 heap 占用与 /proc/meminfo MemAvailable（Linux；不可读跳过）：</p>
     * <ul>
     *   <li>首拍越线（heap ≥ 90% max 或 OS 可用 &lt; 400MB）→ NEXUS-RESOURCE-WARN
     *       结果行 + 探测节流置位（hostResourceGate 生效）；</li>
     *   <li>连续 2 拍越线 → 一次性 NEXUS-RESOURCE-DIAG + 全线程栈 dump
     *       （R04 式「spawn 0% 静默卡死 + 外部 OOM-kill」复发即有证据面）；</li>
     *   <li>探测相结束（PROBES_LIVE 清零/中断）即退场；健康轮次零输出。</li>
     * </ul>
     */
    static Thread startHostResourceWatchdog() {
        Thread t = new Thread(() -> {
            int breachStreak = 0;
            boolean dumpTaken = false;
            while (PROBES_LIVE.get() && !Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(15_000L);
                } catch (InterruptedException e) {
                    return;
                }
                if (!PROBES_LIVE.get()) {
                    return;
                }
                java.lang.management.MemoryUsage heap =
                        java.lang.management.ManagementFactory.getMemoryMXBean()
                                .getHeapMemoryUsage();
                long heapPct = heap.getMax() > 0L
                        ? Math.max(0L, Math.min(100L, heap.getUsed() * 100L / heap.getMax()))
                        : 0L;
                long osAvailMb = osMemAvailableMb();
                boolean breach = heapPct >= 90L || (osAvailMb >= 0L && osAvailMb < 400L);
                if (breach) {
                    breachStreak++;
                    probeThrottleEngaged = true;
                    NexusLogger.result("NEXUS-RESOURCE-WARN: probe phase under memory "
                            + "pressure (heap=" + heapPct + "% of " + (heap.getMax() >> 20)
                            + "MB, osAvailable=" + (osAvailMb < 0L ? "n/a" : osAvailMb + "MB")
                            + ") — probe throttling engaged; host spawn worldgen may "
                            + "stall and JVM is at OOM-kill risk (R8-11: R04 1.18.2 form)");
                    if (breachStreak >= 2 && !dumpTaken) {
                        dumpTaken = true;
                        dumpAllThreadsOnce();
                    }
                } else {
                    breachStreak = 0;
                    probeThrottleEngaged = false;
                }
            }
        }, "nexus-hostgen-watchdog");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
        return t;
    }

    /** /proc/meminfo MemAvailable（MB）；非 Linux/不可读返回 -1（不参与判定）。 */
    static long osMemAvailableMb() {
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(java.nio.file.Files.newInputStream(
                        java.nio.file.Paths.get("/proc/meminfo")),
                        java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("MemAvailable:")) {
                    String[] parts = line.split("\\s+");
                    if (parts.length >= 2) {
                        return Long.parseLong(parts[1]) / 1024L; // kB -> MB
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
            // 非 Linux 或不可读：不参与判定（返回 -1）
        }
        return -1L;
    }

    /**
     * R8-11 一次性全线程栈 dump（资源压力持续 2 拍时触发；每 JVM 一次）。
     * 每线程 ≤12 帧，输出前缀 NEXUS-RESOURCE-DIAG-*，供轮次复盘直接定位
     * 阻塞者（R04 形态复发时不再依赖 dmesg 反推）。
     */
    static void dumpAllThreadsOnce() {
        try {
            java.lang.management.ThreadInfo[] infos =
                    java.lang.management.ManagementFactory.getThreadMXBean()
                            .dumpAllThreads(true, true);
            NexusLogger.result("NEXUS-RESOURCE-DIAG: sustained memory pressure during "
                    + "probe phase — full thread dump (" + infos.length + " threads) follows");
            for (java.lang.management.ThreadInfo info : infos) {
                StringBuilder sb = new StringBuilder(96);
                sb.append("NEXUS-RESOURCE-DIAG-THREAD: \"").append(info.getThreadName())
                        .append("\" ").append(info.getThreadState());
                if (info.getLockName() != null) {
                    sb.append(" on lock ").append(info.getLockName());
                }
                NexusLogger.result(sb.toString());
                StackTraceElement[] frames = info.getStackTrace();
                for (int i = 0; i < frames.length && i < 12; i++) {
                    NexusLogger.result("NEXUS-RESOURCE-DIAG-FRAME:     at " + frames[i]);
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("NEXUS-RESOURCE-DIAG: thread dump failed ("
                    + t.getClass().getSimpleName() + ")");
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
        hostReadinessWaitExpired = true;
    }

    /** 宿主就绪等待的首次完整上限（秒；与旧实现逐舱 180s 一致）。 */
    private static final long HOST_READINESS_FULL_SECONDS = 180L;
    /** 某次完整等待耗尽后，后续舱的就绪等待宽限（秒）。 */
    private static final long HOST_READINESS_GRACE_SECONDS = 15L;
    /** 某次宿主就绪等待已耗尽完整上限（此后逐舱只给宽限）。 */
    private static volatile boolean hostReadinessWaitExpired;
    /** 引擎缺席跳过等待的一次性日志标记。 */
    private static volatile boolean captureSkipLogged;

    /** 当前舱的宿主就绪等待上限：首次完整上限，已耗尽过则宽限。 */
    private static long hostReadinessWaitSeconds() {
        return hostReadinessWaitExpired ? HOST_READINESS_GRACE_SECONDS : HOST_READINESS_FULL_SECONDS;
    }

    /**
     * SA-3.3：等待 DedicatedServer 捕获（{@code bridge().dedicatedServer()} 非空），
     * 上限受 {@link #hostReadinessWaitSeconds()} 约束。
     *
     * <p>根因背景（「探测超时未落盘」族）：每个 fabric / forge / bukkit / verifier 舱
     * 探测前都空等宿主捕获最多 180s（awaitWorldsReady 同为 180s）。宿主捕获不发生时
     * （mappings 缺失 → TranslationEngine 为 null；或 bundler 宿主捕获 Mixin 被跳过
     * ——R4 capture 域），16 舱 × 180s 远超 harness 900s 探测窗口：NEXUS-ROUND-SUMMARY
     * 永不到达 → harness 停服 → 旧实现一份报告都不落盘 → 全槽 ABSENT_FROM_REPORT
     * （dual 1.21.1 4/4 ABSENT 即此形态）。</p>
     *
     * <p>策略：① 引擎为 null 时捕获面根本不存在（instance 仅在 premain boot 赋值），
     * 直接不等待、日志一次；② 首次等待保持 180s 完整上限（慢启动宿主语义不变）；
     * ③ 一旦某次等待耗尽仍未捕获，后续舱只给 15s 宽限——宿主捕获是一次性事件，此前
     * 已耗尽完整窗口仍未发生，再为每舱重复整窗等待只会拖垮探测相。</p>
     */
    private static void awaitHostCapture() throws InterruptedException {
        nexus.translate.TranslationEngine eng = nexus.translate.TranslationEngine.get();
        if (eng == null) {
            if (!captureSkipLogged) {
                captureSkipLogged = true;
                NexusLogger.warn("awaitHostCapture: TranslationEngine unavailable (mappings missing for "
                        + baseVersion + ") — DedicatedServer capture cannot occur; per-artifact capture "
                        + "wait skipped (host fallback unavailable, probes continue)");
            }
            return;
        }
        long limit = hostReadinessWaitSeconds();
        long deadline = System.currentTimeMillis() + limit * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (eng.bridge().dedicatedServer() != null) {
                return;
            }
            Thread.sleep(1000);
        }
        if (!hostReadinessWaitExpired) {
            hostReadinessWaitExpired = true;
            NexusLogger.warn("awaitHostCapture: timeout after " + limit
                    + "s without host capture — later artifacts get a "
                    + HOST_READINESS_GRACE_SECONDS + "s grace instead of repeating the full wait");
        }
    }

    /**
     * v6 依赖池回退：声明的依赖 jar 池探测（真实验证 modId；未找到返回 null，
     * 不伪造依赖存在）。v9.6 R5-6 双池：① data/external/index.json——modId→file→
     * version 索引，键取自外部 jar 真实元数据（fabric.mod.json /
     * META-INF/neoforge.mods.toml / mods.toml，生成探针走 ModScanner.scanDeep
     * 同源链——不凭文件名断言），查 index 后核验文件存在，并按声明方生态选
     * 变体（REI forge/fabric/neoforge 三变体；CC-Tweaked 真实 modId 为
     * computercraft，文件名 cc-tweaked 前缀永不命中——索引化正是为此）；
     * ② data/components 按文件名前缀探测 + scanDeep 验证（v6 原路径，行为不变）。
     * external 先查：同 modId 双池冲突时 external 仅在持有同生态变体时命中
     * （严格优于 components 的生态无感首中——真实案例 cloth_config：FORGE 声明
     * 方应得 external forge 11.1.165 而非 components 的 neoforge 15.0.166）；
     * external 无同生态变体时原样回落 components，v6 行为完全保留。
     */
    private static Path findPoolDependency(Path home, String depId,
            nexus.core.Ecosystem eco) {
        // ---- v9.6 R5-6：data/external 外部库索引（R4-5 下载 jar 的挂载链落地）。
        // 跨生态不挂载（v6 语义保持），fabric 系请求方互通 FABRIC 变体（buildLoader
        // 对 fabricLike 走 fabric 重映射会话，FABRIC 变体 API 面语义一致）。
        try {
            Path extIdx = home.resolve("data").resolve("external").resolve("index.json");
            if (Files.isRegularFile(extIdx)) {
                com.google.gson.JsonObject entries = com.google.gson.JsonParser
                        .parseReader(new java.io.InputStreamReader(Files.newInputStream(extIdx),
                                StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("entries");
                if (entries != null && entries.size() > 0) {
                    com.google.gson.JsonArray variants = null;
                    // 查找次序：原样 modId → 下划线/连字符互通（fabric modid 允许连字符、
                    // forge 取下划线，同族跨生态声明两种拼写都出现——仅键名归一，
                    // 变体生态过滤仍保真 modId 语义）
                    for (String key : new String[] {depId,
                            depId.replace('_', '-'), depId.replace('-', '_')}) {
                        if (key != null && entries.has(key) && entries.get(key).isJsonArray()) {
                            variants = entries.getAsJsonArray(key);
                            break;
                        }
                    }
                    if (variants == null) {
                        for (Map.Entry<String, com.google.gson.JsonElement> e : entries.entrySet()) {
                            if (depId.equalsIgnoreCase(e.getKey()) && e.getValue().isJsonArray()) {
                                variants = e.getValue().getAsJsonArray();
                                break;
                            }
                        }
                    }
                    if (variants != null) {
                        Path extDir = extIdx.getParent();
                        for (com.google.gson.JsonElement ve : variants) {
                            if (ve == null || !ve.isJsonObject() || !ve.getAsJsonObject().has("file")) {
                                continue;
                            }
                            String file = ve.getAsJsonObject().get("file").getAsString();
                            // 防路径逃逸：仅接受 external 同目录纯文件名
                            if (file == null || file.isEmpty()
                                    || file.indexOf('/') >= 0 || file.indexOf('\\') >= 0
                                    || file.contains("..")) {
                                continue;
                            }
                            Path cand = extDir.resolve(file);
                            if (!Files.isRegularFile(cand)) {
                                continue; // 核验文件存在（缺失/被清理：跳过该条目）
                            }
                            String varEco = ve.getAsJsonObject().has("ecosystem")
                                    ? ve.getAsJsonObject().get("ecosystem").getAsString() : "";
                            boolean exact = eco != null
                                    && eco.name().equalsIgnoreCase(varEco);
                            boolean fabricBridge = eco != null && eco.isFabricLike()
                                    && "FABRIC".equalsIgnoreCase(varEco);
                            if (exact || fabricBridge) {
                                return cand;
                            }
                            // 生态不符：继续看下一变体；external 无同生态变体则回落 components
                        }
                    }
                }
            }
        } catch (Throwable extFailure) {
            // external 索引缺失/损坏：直接回落 components 主路径（无回退）
        }
        // ---- v6 原路径：data/components 按文件名前缀探测（scanDeep 真实验证） ----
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
        // R9-4：depJarSeen——同一物理依赖 jar（不同 depId 解析到同一槽，或路径变体）
        // 只挂载/收集一次，防 extras 重复项。
        java.util.Set<Path> depJarSeen = new java.util.HashSet<>();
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
                    // R9-4（C 簇 aeronautics）：挂载依赖 jar 后补提其自身 jarjar 内嵌
                    // 链（真实 Forge 语义：任一已装载 mod 的 jar-in-jar 均展开可见）。
                    // 不补则依赖方舱内 create 类可达而 registrate/flywheel 不可达——
                    // aeronautics 构造链 AeroRegistrate→CreateRegistrate→
                    // AbstractRegistrate NCDFE（chaos2 R01 实栈形态预判）。提取幂等
                    // （JarJarExtractor SHA-256 去重 + 共享 nexus-remapped/jarjar
                    // 目录）；同一物理依赖 jar 仅收集一次（depJarSeen 判重）。
                    if (depJarSeen.add(depJar.toAbsolutePath().normalize())) {
                        collectJarJar(depJar, home, extras, new java.util.HashSet<>());
                    }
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
        // R4-3：fabricLike 冷桥用——remapForHost 前的原始 jar 路径（sidecar 查找需
        // 原始路径：remapForHost 产物在 nexus-remapped/，其旁无 .nexus-meta）。
        Path preFabricRemap = null;
        if (engine != null && !fabricHost) {
            if (fileName.startsWith("nexus-verifier")) {
                session = engine.newLegacySession(null); // loader 在构造后回填
            } else if (a.ecosystem.isFabricLike()) {
                session = engine.newFabricSession(null);
                // v3 Fix 1（用户指令）：intermediary -> official 链式实时重映射
                // （TinyRemapper 0.15.0 真实库，mcp 官方 tiny + 宿主 server.jar classpath）
                preFabricRemap = file;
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
            // R4-3（R3-5 REQUESTS #3）：fabricLike 冷桥——multiloader jar（FABRIC 判定
            // 但字节码引用 SRG 形成员名，R3-5 实测 collective-1.20.1-9.8.jar 1140 条
            // m_/f_ 引用）的 SRG 链挂载。原实现仅 FORGE 生态挂链 → TranslationEngine
            // 命名空间回退（session.srgChain()）与 NsmeBridgeSrgMember 对此类 jar 全冷
            // （R3-5 FABRIC_ECO_SRG_COLD 1140 条）。判定三重门：① jar 引用面含 SRG 形
            // 成员名（常量池级扫描；ModArtifact.minecraftRefs 非空才扫——零 MC 类引用
            // 的 jar 不可能有 SRG 成员引用）；② sidecar modVersion 在位；③ srgEra
            // （<1.20.2，同 Forge 分支语义）。链构建走 remapForgeSrgForHost
            // （SRG_CHAINS 唯一公开构建面，同 Forge 语义；对 SRG 形引用做 jar 级
            // srg->obf(宿主) 重映射）后 attachSrgChain。
            if (!fabricHost && a.ecosystem.isFabricLike() && !a.minecraftRefs.isEmpty()
                    && preFabricRemap != null) {
                String fabricSrgVersion = readSidecarVersion(preFabricRemap);
                if (fabricSrgVersion != null
                        && ModArtifact.compareMc(fabricSrgVersion, "1.20.2") < 0
                        && jarHasSrgMemberRefs(preFabricRemap)) {
                    file = nexus.translate.TinyRemapperIntegration
                            .remapForgeSrgForHost(file, home, fabricSrgVersion);
                    session.attachSrgChain(
                            nexus.translate.TinyRemapperIntegration.srgChainFor(fabricSrgVersion));
                    NexusLogger.info("SrgColdBridge: " + fileName + " (fabric-eco jar with "
                            + "SRG member refs, modVersion=" + fabricSrgVersion
                            + ") — Forge SRG chain attached + jar remapped srg->obf(host)");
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
        // R5-3（R4-2 产物落地·消费点 2）：已学习缺员（消费点 1 记录的两族）在本舱
        // define 时预定义桥类影子（Builder.configure / Lazy.of 缺员 → 内核桩副本 +
        // 真实签名成员，经 defineGenerated 进 generated 缓存——NxAdapters 模式；
        // 真类优先：可解析副本已含该成员则跳过）。predefineInto 内部全量容错。
        try {
            nexus.translate.nsme.NsmeBridgeConsumption.predefineInto(loader);
        } catch (Throwable nsmeBridgeFailure) {
            NexusLogger.warn("NSME bridge predefine skipped for " + fileName + ": "
                    + nsmeBridgeFailure.getClass().getSimpleName());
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

    /**
     * R4-3（fabricLike SRG 冷桥检测面）：jar 引用面是否含 SRG 形成员名
     * （func_\d+_ / field_\d+_ / m_\d+_ / f_\d+_，与 ForgeSrgRemapper.isSrgMemberName
     * 同形态判定）。常量池级扫描——NameAndType 的 name 即池内 CONSTANT_Utf8 串
     * （JVMS §4.4.7），无需 ASM 类模型开销；首个命中即返回（早退）。
     * 调用方门控：仅 fabricLike + minecraftRefs 非空 + sidecar srgEra 时进入——
     * 纯 intermediary/mojmap jar 的 UTF8 串（method_/class_/普通标识符）不匹配
     * 上述形态，误报面趋零；即使误挂链，链仅对 SRG 形名解析、未命中保留原名，
     * 无行为回归。坏 jar/坏 class 条目跳过（返回 false = 无 SRG，链不挂，
     * 错误面保持真实）。
     */
    private static boolean jarHasSrgMemberRefs(Path jar) {
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.Enumeration<java.util.jar.JarEntry> en = jf.entries();
            while (en.hasMoreElements()) {
                java.util.jar.JarEntry e = en.nextElement();
                String n = e.getName();
                if (e.isDirectory() || !n.endsWith(".class")) {
                    continue;
                }
                byte[] bytes;
                try (java.io.InputStream in = jf.getInputStream(e)) {
                    bytes = in.readAllBytes();
                }
                if (classBytesHaveSrgName(bytes)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            return false; // 读失败 = 按无 SRG 处理（链不挂，保持既有行为）
        }
        return false;
    }

    /** 单 class 字节码常量池扫描（JVMS §4.1 格式；池内 Utf8 串直查）。 */
    private static boolean classBytesHaveSrgName(byte[] b) {
        try {
            if (b == null || b.length < 10
                    || (b[0] & 0xFF) != 0xCA || (b[1] & 0xFF) != 0xFE
                    || (b[2] & 0xFF) != 0xBA || (b[3] & 0xFF) != 0xBE) {
                return false;
            }
            int pos = 8; // magic + minor_version + major_version
            int count = u2(b, pos);
            pos += 2;
            for (int i = 1; i < count; i++) {
                int tag = b[pos] & 0xFF;
                pos++;
                switch (tag) {
                    case 1: // CONSTANT_Utf8: u2 length + bytes
                        int len = u2(b, pos);
                        pos += 2;
                        if (isSrgMemberNameUtf8(b, pos, len)) {
                            return true;
                        }
                        pos += len;
                        break;
                    case 7: case 8: case 16: case 19: case 20: // u2 定长
                        pos += 2;
                        break;
                    case 15: // CONSTANT_MethodHandle: u1 kind + u2 ref
                        pos += 3;
                        break;
                    case 5: case 6: // Long/Double: 8 字节且占两个槽位
                        pos += 8;
                        i++;
                        break;
                    case 3: case 4: // Integer/Float: u4
                        pos += 4;
                        break;
                    case 9: case 10: case 11: case 12: case 17: case 18: // u2+u2
                        pos += 4;
                        break;
                    default:
                        return false; // 未知 tag = 结构损坏，按无 SRG 处理
                }
            }
            return false;
        } catch (Throwable t) {
            return false; // 越界等 = 损坏字节码，按无 SRG 处理
        }
    }

    /** 大端 u2 读取。 */
    private static int u2(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    /** Utf8 区间是否为 SRG 成员名形态：^(func_|field_|m_|f_)\d+_ （与
     * ForgeSrgRemapper.isSrgMemberName 的前缀集合一致 + 数字段 + 尾下划线，
     * 比运行时判定更严——多出的数字段校验把 "f_x" 之类的普通串排除）。 */
    private static boolean isSrgMemberNameUtf8(byte[] b, int off, int len) {
        if (len < 4) {
            return false; // 最短形态 "m_0_" = 4
        }
        char c0 = (char) (b[off] & 0xFF);
        char c1 = (char) (b[off + 1] & 0xFF);
        int skip;
        if (c0 == 'f' && c1 == '_') {
            skip = 2;
        } else if (c0 == 'm' && c1 == '_') {
            skip = 2;
        } else if (c0 == 'f' && c1 == 'u' && len > 5
                && b[off + 2] == 'n' && b[off + 3] == 'c' && b[off + 4] == '_') {
            skip = 5;
        } else if (c0 == 'f' && c1 == 'i' && len > 6
                && b[off + 2] == 'e' && b[off + 3] == 'l'
                && b[off + 4] == 'd' && b[off + 5] == '_') {
            skip = 6;
        } else {
            return false;
        }
        int p = off + skip;
        int end = off + len;
        int digits = 0;
        while (p < end && b[p] >= '0' && b[p] <= '9') {
            p++;
            digits++;
        }
        return digits > 0 && p < end && (b[p] & 0xFF) == '_';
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

    private static String describe(ModArtifact a) {
        String targets = a.declaredMcVersions.isEmpty()
                ? String.join(",", a.versionRanges)
                : String.join(",", a.declaredMcVersions);
        return String.format("%s [%s %s %s targets=%s]", a.file.getFileName(),
                a.ecosystem, a.modId, a.version, targets.isEmpty() ? "?" : targets);
    }

    /**
     * SA-3.3：mods/ 与 plugins/ 扫描——每个 jar 必须进入探测队列（报告 per-mod 判定的
     * 前提）。
     * <ul>
     *   <li>扩展名大小写不敏感：旧实现 {@code DirectoryStream(dir, "*.{jar,litemod}")}
     *       的 glob 匹配大小写敏感，{@code Foo.JAR} 被静默跳过 → 永不探测 → 报告缺席；</li>
     *   <li>一层子目录兼容：{@code mods/<sub>/x.jar} 同样入队（旧实现只看顶层）；
     *       只下探一层，不做无限递归（防符号链接环 / 隔离舱目录误扫）；</li>
     *   <li>{@code .jar.disabled} 仍不入队（禁用语义保持）；</li>
     *   <li>scanDeep 自身抛出（非 zip / IO 错误）不再丢弃工件：构造 UNKNOWN / 0 class
     *       的占位工件，分流归入 unreadable → 报告落 UNREADABLE 判定（旧实现仅记日志，
     *       该 jar 在报告中缺席）。</li>
     * </ul>
     */
    private static void scanDirectory(Path dir, List<ModArtifact> out) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> jars = new ArrayList<>();
        collectModFiles(dir, jars, 1);
        jars.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
        for (Path p : jars) {
            try {
                out.add(ModScanner.scanDeep(p));
            } catch (Exception e) {
                NexusLogger.error("scan crashed on " + p.getFileName(), e);
                ModArtifact.Builder fallbackArtifact = ModArtifact.builder(p);
                fallbackArtifact.source = "scan crashed: " + e.getClass().getSimpleName() + ": " + e.getMessage();
                out.add(fallbackArtifact.build());
            }
        }
    }

    /** 递归收集 mod 文件（depth = 允许下探的子目录层数；1 = 一层）。 */
    private static void collectModFiles(Path dir, List<Path> out, int depth) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (Files.isRegularFile(p)) {
                    if (isModFile(p)) {
                        out.add(p);
                    }
                } else if (depth > 0 && Files.isDirectory(p)) {
                    collectModFiles(p, out, depth - 1);
                }
            }
        } catch (Exception e) {
            NexusLogger.error("cannot scan " + dir, e);
        }
    }

    /** 扩展名判定（大小写不敏感）：.jar / .litemod；.jar.disabled 等变体不入队。 */
    static boolean isModFile(Path p) {
        String name = p.getFileName().toString();
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".litemod");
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
        // R4-1：显式 home 缺席时的 cwd 回退不再是「cwd 即 home」，而是定位
        // 模组实例根（cwd 自身或其祖先中第一个含 mods/ 或 plugins/ 的目录）。
        return locateInstanceRoot(Paths.get("").toAbsolutePath());
    }

    /**
     * R4-1 目录约定修正：cwd 回退时的实例根定位（仅此约定点，runProbes 语义不变）。
     *
     * <p>真实证据链（2027-01-01 真实 HMCL 客户端 8 次启动，crash1410）：
     * 启动器版本隔离使 JVM cwd = {@code .minecraft/versions/<id>}，而模组位于实例根
     * {@code .minecraft/mods}（HMCL 自身报告 game mod directory=
     * {@code versions/<id>/mods} 为 nonexistent）。旧约定 home=cwd 使扫描面
     * {@code versions/<id>/mods} 落空 → SCAN 0 项 →
     * {@code NEXUS-ROUND-SUMMARY: total=0}。修复后：cwd 自身含 mods/plugins 时保持
     * 原语义（隔离模组优先——同日 08:32 真实案例 versions/1.21.1/mods 内 Jade 被
     * SCAN 命中）；否则向上（≤4 级）找第一个含 mods/ 或 plugins/ 的祖先作实例根
     * （versions/&lt;id&gt; → .minecraft）。</p>
     *
     * <p>显式 -Dnexus.home / agent 参数路径不受影响（harness 精确 stage 语义，
     * dual_end / run_round / modpack runner 均显式传 home）。找不到任何含
     * mods/plugins 的祖先时保持旧行为返回 cwd。</p>
     */
    private static Path locateInstanceRoot(Path cwd) {
        if (Files.isDirectory(cwd.resolve("mods"))
                || Files.isDirectory(cwd.resolve("plugins"))) {
            return cwd;
        }
        Path p = cwd.getParent();
        for (int i = 0; i < 4 && p != null; i++, p = p.getParent()) {
            if (Files.isDirectory(p.resolve("mods"))
                    || Files.isDirectory(p.resolve("plugins"))) {
                return p;
            }
        }
        return cwd;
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
