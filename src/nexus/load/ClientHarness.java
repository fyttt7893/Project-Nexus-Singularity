package nexus.load;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import nexus.api.NexusContext;
import nexus.api.NexusProbeExitException;
import nexus.core.ModArtifact;
import nexus.core.NexusKernel;
import nexus.core.NexusLogger;
import nexus.scan.ModScanner;

/**
 * F7 双端加载：客户端 harness（无头）。
 *
 * 真实执行链：
 *  1. -Dnexus.side=client（由启动脚本强制声明 = 客户端 harness 身份）
 *  2. SideDetector.detect() -> CLIENT（SA-3.9：三级证据链 L1/L2/L3 全落 envEvidence）
 *  3. 真实客户端 jar（Mojang client.jar，launcher mainClass 不可混淆）经
 *     extras 上隔离舱类路径
 *  4. EntrypointInvoker 侧别选口：client 入口在 CLIENT 环境被选中执行，
 *     server 入口被跳过（真实 Fabric 环境语义）
 *  5. 产出 client-harness-report.json（真实探测 verdict + 侧别证据 + 崩溃/退出/超时信号）
 *
 * <p>SA-3.9 崩溃采集加固（BOTH_FAIL 归因不全根因：verdict 非 LOADED_OK 时
 * clientCrashed 恒 false——UncaughtExceptionHandler 未装、System.exit 观测缺失、
 * 超时混入笼统失败）：</p>
 * <ul>
 *   <li><b>UEH 装备</b>：进程级 default UncaughtExceptionHandler——mod 自起线程 /
 *       main 线程的未捕获异常记入报告（crashed=true + crashTrace 摘要 +
 *       crashThread），并即时紧急落盘（进程可能随后死亡，报告不能等 main 收尾）。</li>
 *   <li><b>exit 观测（SecurityManager 已废弃，JDK21 无替代拦截面）</b>：三级可重入观测——
 *     E1 字节码级：ExitGuardTransformer 把舱内 System.exit/Runtime.halt 重写为
 *        {@link NexusProbeExitException}（不依赖 harness，天然可重入）；
 *     E2 进程级：shutdown hook——报告未完整落盘即进入 JVM shutdown ⇒
 *        exitBeforeReport=true + 紧急报告 + client-harness-exit.marker 标记文件
 *        （标记文件独立于报告解析，runner 可直接 glob）；
 *     E3 诊断级：ProbeResult.diagnostic 中的 ExitGuard 标记回扫 ⇒
 *        exitAttempted=true + exitStatus/exitSource（mod 真实调用点）。</li>
 *   <li><b>超时显式化</b>：verdict==ISOLATED_TIMEOUT ⇒ timeout=true（不再与普通
 *       失败混同；judge 面可直接按字段分档）。</li>
 * </ul>
 *
 * 启动：java -Dnexus.side=client -cp nexus-loader.jar nexus.load.ClientHarness <modJar> [client.jar ...]
 */
public final class ClientHarness {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 探测看门狗时长（与报告 timeoutMs 字段同源）。 */
    private static final long PROBE_TIMEOUT_MS = 20000L;

    // ==================== SA-3.9 崩溃采集状态（跨线程：UEH / shutdown hook / main） ====================

    /** 报告字段写入锁（UEH 线程与 main 并发写时保证无 CME / 字段完整）。 */
    private static final Object REPORT_LOCK = new Object();
    /** 报告本体（所有读写经 REPORT_LOCK；Gson 快照在锁内拷贝）。 */
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    /** 报告是否已完整落盘（main 收尾置位；shutdown hook 据此判定 exit-before-report）。 */
    private static final AtomicBoolean COMPLETED = new AtomicBoolean(false);
    /** 未捕获异常采集器（可重入：synchronized + 首次记录为准）。 */
    private static final CrashCapture CRASHES = new CrashCapture();
    /** exit 观测状态（E3 诊断回扫 / UEH 捕获 ExitGuard 异常时置位）。 */
    private static final AtomicBoolean EXIT_ATTEMPTED = new AtomicBoolean(false);
    private static volatile String exitStatus;
    private static volatile String exitSource;
    private static volatile Path reportPath;
    private static volatile Path exitMarkerPath;

    /** ExitGuard 异常消息中的调用点：attempted JVM exit(N) from &lt;who&gt;。 */
    private static final Pattern EXIT_SOURCE =
            Pattern.compile("attempted JVM exit\\((-?\\d+)\\) from ([^\\s,;:]+)");

    private ClientHarness() {
    }

    public static void main(String[] args) throws Exception {
        // V9.2：F3 GUI 注入验证模式（无头；MixinTitleScreen 对桩 TitleScreen 的
        // init() TAIL 真实织入，标记行由 NexusLogger 写出，测试脚本据此断言）。
        if (args.length >= 1 && "--verify-gui".equals(args[0])) {
            NexusLogger.init(Paths.get("").toAbsolutePath());
            nexus.mixin.MixinSupport.boot();
            boolean injected = nexus.mixin.MixinSupport.verifyTitleScreen();
            System.out.println("NEXUS-GUI-VERIFY: " + (injected ? "PASS" : "FAIL"));
            System.exit(injected ? 0 : 1);
        }
        if (args.length < 1) {
            System.err.println("usage: ClientHarness <modJar> [extraJars...]");
            System.exit(2);
        }
        Path modJar = Paths.get(args[0]).toAbsolutePath();
        if (!Files.isRegularFile(modJar)) {
            System.err.println("mod jar not found: " + modJar);
            System.exit(2);
        }
        List<Path> extras = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            Path p = Paths.get(args[i]).toAbsolutePath();
            if (Files.isRegularFile(p)) {
                extras.add(p);
            }
        }
        NexusLogger.init(Paths.get("").toAbsolutePath());

        // SA-3.9：报告骨架 + 崩溃采集装备先于一切可抛点（scanDeep/jarjar/probe）。
        initCrashCapture(modJar);

        int exit;
        try {
            exit = run(modJar, extras);
        } catch (Throwable fatal) {
            // main 线程兜底：UEH 之外的最终防线（保证报告必达 + 非零退出码）。
            CRASHES.record(Thread.currentThread(), fatal);
            System.err.println("CLIENT-HARNESS FATAL(main): " + fatal);
            exit = 1;
        }
        // SA-3.9：崩溃信号与退出码对齐——报告 crashed=true 则进程必非零退出
        //（runner/judge 仅凭 exit.code 也不会漏判崩溃）。
        if (finalizeReport()) {
            exit = 1;
        }
        System.exit(exit);
    }

    /** 主探测流程（返回进程退出码；报告字段经 put 写入）。 */
    private static int run(Path modJar, List<Path> extras) throws Exception {
        // R6-4 REQUEST #1（R7-9 落地）：jarjar 链——客户端舱缺失 buildLoader 的
        // jarjar extras 装配语义（create client NCDFE CreateRegistrate ×4 根因：
        // META-INF/jarjar/ 内嵌库从未提取入 bay）。与 NexusKernel.buildLoader
        // 的 collectJarJar 同语义，同包直调免 import。-Dnexus.home 优先，cwd 回退
        // （dual_end/modpack runner 两家均已传该属性；报告与 nexus-loader.log
        // 落点仍凭进程 cwd——runner 读取契约，不随 home 走）。
        Path home = Paths.get(System.getProperty(
                "nexus.home", Paths.get("").toAbsolutePath().toString()));
        java.util.List<Path> jarJarExtras = new ArrayList<>();
        JarJarExtractor.collectJarJar(modJar, home, jarJarExtras, new java.util.HashSet<>());
        extras.addAll(jarJarExtras);

        SideDetector.Env env = SideDetector.detect();
        put("env", env.label);
        put("envEvidence", SideDetector.evidence());
        put("forcedSide", System.getProperty("nexus.side"));
        System.out.println("CLIENT-HARNESS env=" + env.label + " evidence=" + SideDetector.evidence());
        if (env != SideDetector.Env.CLIENT) {
            put("fatal", "env is not CLIENT (start with -Dnexus.side=client)");
            System.out.println("CLIENT-HARNESS FATAL: env not CLIENT");
            return 1;
        }

        ModArtifact artifact = ModScanner.scanDeep(modJar);
        put("mod", artifact.file.getFileName().toString());
        put("ecosystem", artifact.ecosystem.toString());
        put("modId", artifact.modId);
        put("entrypointsMain", artifact.entrypoints);
        put("entrypointsClient", artifact.clientEntrypoints);
        put("entrypointsServer", artifact.serverEntrypoints);

        // T3-L：客户端端 dropin 沙箱对齐（服务端同语义，NexusKernel 分流口同款判据）。
        // before：3 参构造 → dropInSandbox 恒 false，MITE/BTW/fixture-dropin 经本入口
        // 时其 net/minecraft 替换类会以子优先遮蔽舱内 client.jar 真类（modJar URL 在前）。
        // after：判为 dropin → 4 参构造传沙箱标记 + DROPIN-DETECTED 同款留痕 + 报告证据字段。
        boolean dropIn = nexus.scan.DropInDetector.isDropIn(artifact);
        if (dropIn) {
            nexus.scan.DropInDetector.sandboxPolicyReport(artifact, modJar);
            artifact.markDropIn();
        }
        put("dropInSandbox", dropIn);

        NexusClassLoader loader = new NexusClassLoader(
                "client-harness-" + (artifact.modId.isEmpty()
                        ? modJar.getFileName().toString() : artifact.modId),
                modJar, null, dropIn, extras.toArray(new Path[0]));
        NexusContext context = new NexusContext("client-harness", "client-host", NexusKernel.eventBus());
        EntrypointInvoker.ProbeResult r = EntrypointInvoker.probe(
                artifact, loader, context, PROBE_TIMEOUT_MS, null);
        put("verdict", r.verdict.label);
        put("diagnostic", r.diagnostic);
        System.out.println("CLIENT-HARNESS verdict=" + r.verdict.label);
        System.out.println("CLIENT-HARNESS diagnostic=" + r.diagnostic);
        loader.unload();

        // SA-3.9 信号 1：超时显式化——verdict==ISOLATED_TIMEOUT ⇒ timeout=true，
        // 与普通加载失败分档（judge 面免把看门狗超时混入笼统 FAILED）。
        boolean timedOut = r.verdict == nexus.core.CompatVerdict.TIMEOUT;
        put("timeout", timedOut);
        put("timeoutMs", timedOut ? PROBE_TIMEOUT_MS : 0L);

        // SA-3.9 信号 2：exit 观测 E3——诊断串回扫 ExitGuard 拦截痕迹
        // （invoke 各失败分支经 diagnosticOf 全链拼接，NexusProbeExitException
        // 类型名/消息必含于其中；E1 字节码重写 + E2 shutdown hook 见类注释）。
        scanExitEvidence(r.diagnostic);

        // 侧别选择证据：客户端环境的入口选择日志回显
        put("sideSelectionNote", "client entrypoints invoked on CLIENT env; "
                + "server entrypoints skipped (see EntrypointInvoker SIDE log lines)");

        return r.verdict.isLoadedOk() ? 0 : 1;
    }

    // ==================== SA-3.9 崩溃采集 / exit 观测 ====================

    /** 报告骨架 + 标记文件路径 + stale 标记清理 + UEH + shutdown hook 装备。 */
    private static void initCrashCapture(Path modJar) {
        synchronized (REPORT_LOCK) {
            REPORT.clear();
            REPORT.put("mod", modJar.getFileName().toString());
            // 信号字段骨架先行（紧急落盘时 schema 完整，judge 免判缺字段）
            REPORT.put("crashed", false);
            REPORT.put("timeout", false);
            REPORT.put("timeoutMs", 0L);
            REPORT.put("exitAttempted", false);
        }
        reportPath = Paths.get("").toAbsolutePath().resolve("client-harness-report.json");
        exitMarkerPath = Paths.get("").toAbsolutePath().resolve("client-harness-exit.marker");
        try {
            Files.deleteIfExists(exitMarkerPath);
        } catch (Throwable ignoredCleanup) {
            // 清理失败不阻断探测（写入时覆盖）
        }

        // 信号 3：进程级 default UEH——mod 自起线程 / main 线程未捕获异常全量采集。
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            CRASHES.record(thread, error);
            if (error instanceof NexusProbeExitException) {
                markExitAttempt(error.getMessage(), "ExitGuard(asm-rewrite)");
            }
            System.err.println("CLIENT-HARNESS UNCAUGHT on thread " + thread.getName()
                    + ": " + error);
            // 报告未完整落盘 ⇒ 紧急落盘（进程可能随后死亡，证据不能等 main 收尾）
            if (!COMPLETED.get()) {
                writeReport("emergency(uncaught-exception)");
            }
        });

        // 信号 2：exit 观测 E2——shutdown hook（可重入：COMPLETED 双检 + REPORT_LOCK）。
        // 报告未完整落盘即进入 shutdown（mod 的 System.exit 逃逸字节码重写、外部
        // SIGTERM 等）⇒ 紧急报告 + 进程级标记文件，exit-before-report 不再无迹可寻。
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (COMPLETED.get()) {
                    return;
                }
                synchronized (REPORT_LOCK) {
                    if (COMPLETED.get()) {
                        return; // 双检（main 收尾与 hook 竞态时以完整报告为准）
                    }
                    put("crashed", true);
                    put("crashType", "JVM_SHUTDOWN_BEFORE_REPORT_COMPLETE");
                    put("exitBeforeReport", true);
                    CRASHES.applyTo(ClientHarness::put);
                    writeReport("emergency(jvm-shutdown-before-report)");
                    writeExitMarker("exit-before-report-complete");
                }
            }, "nexus-client-harness-exit-watch"));
        } catch (Throwable hookRejected) {
            // shutdown 已开始等极端场景：UEH + main 兜底仍在
        }
        System.out.println("CLIENT-HARNESS crash-capture armed (default-UEH + shutdown-hook exit-watch)");
    }

    /** E3：诊断串回扫 ExitGuard 拦截痕迹 ⇒ exitAttempted/exitStatus/exitSource。 */
    private static void scanExitEvidence(String diagnostic) {
        String d = diagnostic == null ? "" : diagnostic;
        if (d.contains("NexusProbeExitException") || d.contains("attempted JVM exit")
                || d.contains("exit attempt blocked")) {
            markExitAttempt(d, "ExitGuard(asm-rewrite)");
        }
    }

    /** exit 观测置位（可重入：首记优先，后续调用仅补充缺失字段）。 */
    private static void markExitAttempt(String message, String blockedBy) {
        EXIT_ATTEMPTED.set(true);
        synchronized (REPORT_LOCK) {
            put("exitAttempted", true);
            put("exitBlockedBy", blockedBy);
            if (message != null) {
                Matcher m = EXIT_SOURCE.matcher(message);
                if (m.find()) {
                    if (exitStatus == null) {
                        exitStatus = m.group(1);
                        put("exitStatus", exitStatus);
                    }
                    if (exitSource == null) {
                        exitSource = m.group(2);
                        put("exitSource", exitSource);
                    }
                }
            }
        }
        System.out.println("CLIENT-HARNESS EXIT-ATTEMPT observed: blockedBy=" + blockedBy
                + " status=" + exitStatus + " source=" + exitSource);
    }

    /** 收尾：崩溃/exit 信号汇总 + 完整落盘 +（有 exit 痕迹时）标记文件；返回 crashed。 */
    private static boolean finalizeReport() {
        synchronized (REPORT_LOCK) {
            CRASHES.applyTo(ClientHarness::put);
            // crashed 三源合成：未捕获异常 / JVM 提前 shutdown / System.exit 企图（被拦）。
            // shutdown hook 与 main 收尾竞态时不得丢失 hook 已落盘的 exitBeforeReport 证据。
            boolean crashed = CRASHES.hasCrash()
                    || Boolean.TRUE.equals(REPORT.get("exitBeforeReport"))
                    || EXIT_ATTEMPTED.get();
            put("crashed", crashed);
            if (!CRASHES.hasCrash() && EXIT_ATTEMPTED.get()
                    && !Boolean.TRUE.equals(REPORT.get("exitBeforeReport"))) {
                put("crashType", "SYSTEM_EXIT_ATTEMPT_BLOCKED");
            }
            writeReport("complete");
            // 完整落盘后置位：正常 System.exit(exit) 触发的 shutdown hook 据此静默退出
            //（双检锁第二道在 hook 内，置位必须在锁内——先写报告后置位，hook 不会覆盖完整报告）
            COMPLETED.set(true);
            if (EXIT_ATTEMPTED.get()) {
                writeExitMarker("exit-attempt-blocked");
            }
            return crashed;
        }
    }

    /** 报告落盘（自带 REPORT_LOCK 全程锁——UEH 线程锁外直调也安全；Gson 锁内序列化杜绝 CME）。 */
    private static void writeReport(String state) {
        synchronized (REPORT_LOCK) {
            CRASHES.applyTo(ClientHarness::put);
            put("reportState", state);
            try {
                Path out = reportPath;
                if (out == null) {
                    return;
                }
                byte[] bytes = GSON.toJson(REPORT).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                Files.write(out, bytes);
                System.out.println("CLIENT-HARNESS report written: " + out + " (" + state + ")");
            } catch (Throwable ioFail) {
                System.err.println("CLIENT-HARNESS report write FAILED: " + ioFail);
            }
        }
    }

    /** 进程级 exit 标记文件（独立于报告解析的 exit 证据面）。 */
    private static void writeExitMarker(String reason) {
        try {
            Path marker = exitMarkerPath;
            if (marker == null) {
                return;
            }
            String body = "nexus-client-harness-exit-marker v1\n"
                    + "reason=" + reason + "\n"
                    + "at=" + java.time.OffsetDateTime.now() + "\n"
                    + "exitAttempted=" + EXIT_ATTEMPTED.get() + "\n"
                    + "exitStatus=" + exitStatus + "\n"
                    + "exitSource=" + exitSource + "\n"
                    + "uncaughtExceptions=" + CRASHES.count() + "\n"
                    + "crashType=" + CRASHES.firstType() + "\n";
            Files.write(marker, body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            System.out.println("CLIENT-HARNESS exit-marker written: " + marker + " (" + reason + ")");
        } catch (Throwable ioFail) {
            System.err.println("CLIENT-HARNESS exit-marker write FAILED: " + ioFail);
        }
    }

    /** 报告字段写入（统一锁面）。 */
    private static void put(String key, Object value) {
        synchronized (REPORT_LOCK) {
            REPORT.put(key, value);
        }
    }

    /** 未捕获异常采集器（可重入：synchronized 全程，首记为准、计数累加）。 */
    private static final class CrashCapture {
        private Throwable first;
        private Thread firstThread;
        private String firstTrace;
        private final AtomicInteger counter = new AtomicInteger();

        synchronized void record(Thread thread, Throwable error) {
            if (error == null) {
                return;
            }
            counter.incrementAndGet();
            if (first == null) {
                first = error;
                firstThread = thread;
                firstTrace = summarize(error);
                NexusLogger.error("CLIENT-HARNESS uncaught exception captured (crashed=true)", error);
            }
        }

        synchronized boolean hasCrash() {
            return first != null;
        }

        int count() {
            return counter.get();
        }

        synchronized String firstType() {
            return first == null ? "none" : first.getClass().getName();
        }

        /** 崩溃字段写入报告（锁内调用；无崩溃时仅写 crashed=false）。 */
        synchronized void applyTo(java.util.function.BiConsumer<String, Object> sink) {
            if (first == null) {
                return;
            }
            sink.accept("crashThread", firstThread == null ? "unknown" : firstThread.getName());
            sink.accept("crashType", first.getClass().getName());
            sink.accept("crashMessage", String.valueOf(first.getMessage()));
            sink.accept("crashTrace", firstTrace);
            sink.accept("uncaughtExceptions", counter.get());
        }

        /** 崩溃堆栈摘要（异常链全保留、每层帧数递减，上限 4000 字符）。 */
        private static String summarize(Throwable error) {
            StringBuilder sb = new StringBuilder(512);
            Throwable cur = error;
            int depth = 0;
            while (cur != null && depth < 8) {
                if (depth > 0) {
                    sb.append("Caused by: ");
                }
                sb.append(cur.getClass().getName())
                        .append(": ").append(cur.getMessage()).append('\n');
                StackTraceElement[] frames = cur.getStackTrace();
                int limit = Math.min(frames.length, depth == 0 ? 24 : 8);
                for (int i = 0; i < limit; i++) {
                    sb.append("  at ").append(frames[i]).append('\n');
                }
                if (frames.length > limit) {
                    sb.append("  ... ").append(frames.length - limit).append(" more\n");
                }
                cur = cur.getCause();
                depth++;
            }
            if (sb.length() > 4000) {
                sb.setLength(3997);
                sb.append("...");
            }
            return sb.toString();
        }
    }
}
