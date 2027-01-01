package nexus.load;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import nexus.api.NexusContext;
import nexus.core.ModArtifact;
import nexus.core.NexusKernel;
import nexus.core.NexusLogger;
import nexus.scan.ModScanner;

/**
 * F7 双端加载：客户端 harness（无头）。
 *
 * 真实执行链：
 *  1. -Dnexus.side=client（由启动脚本强制声明 = 客户端 harness 身份）
 *  2. SideDetector.detect() -> CLIENT
 *  3. 真实客户端 jar（Mojang client.jar，launcher mainClass 不可混淆）经
 *     extras 上隔离舱类路径
 *  4. EntrypointInvoker 侧别选口：client 入口在 CLIENT 环境被选中执行，
 *     server 入口被跳过（真实 Fabric 环境语义）
 *  5. 产出 client-harness-report.json（真实探测 verdict + 侧别证据）
 *
 * 启动：java -Dnexus.side=client -cp nexus-loader.jar nexus.load.ClientHarness <modJar> [client.jar ...]
 */
public final class ClientHarness {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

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

        Map<String, Object> report = new LinkedHashMap<>();
        SideDetector.Env env = SideDetector.detect();
        report.put("env", env.label);
        report.put("envEvidence", SideDetector.evidence());
        report.put("forcedSide", System.getProperty("nexus.side"));
        System.out.println("CLIENT-HARNESS env=" + env.label + " evidence=" + SideDetector.evidence());
        if (env != SideDetector.Env.CLIENT) {
            report.put("fatal", "env is not CLIENT (start with -Dnexus.side=client)");
            System.out.println("CLIENT-HARNESS FATAL: env not CLIENT");
            System.exit(1);
        }

        ModArtifact artifact = ModScanner.scanDeep(modJar);
        report.put("mod", artifact.file.getFileName().toString());
        report.put("ecosystem", artifact.ecosystem.toString());
        report.put("modId", artifact.modId);
        report.put("entrypointsMain", artifact.entrypoints);
        report.put("entrypointsClient", artifact.clientEntrypoints);
        report.put("entrypointsServer", artifact.serverEntrypoints);

        // T3-L：客户端端 dropin 沙箱对齐（服务端同语义，NexusKernel 分流口同款判据）。
        // before：3 参构造 → dropInSandbox 恒 false，MITE/BTW/fixture-dropin 经本入口
        // 时其 net/minecraft 替换类会以子优先遮蔽舱内 client.jar 真类（modJar URL 在前）。
        // after：判为 dropin → 4 参构造传沙箱标记 + DROPIN-DETECTED 同款留痕 + 报告证据字段。
        boolean dropIn = nexus.scan.DropInDetector.isDropIn(artifact);
        if (dropIn) {
            nexus.scan.DropInDetector.sandboxPolicyReport(artifact, modJar);
            artifact.markDropIn();
        }
        report.put("dropInSandbox", dropIn);

        NexusClassLoader loader = new NexusClassLoader(
                "client-harness-" + (artifact.modId.isEmpty()
                        ? modJar.getFileName().toString() : artifact.modId),
                modJar, null, dropIn, extras.toArray(new Path[0]));
        NexusContext context = new NexusContext("client-harness", "client-host", NexusKernel.eventBus());
        EntrypointInvoker.ProbeResult r = EntrypointInvoker.probe(
                artifact, loader, context, 20000L, null);
        report.put("verdict", r.verdict.label);
        report.put("diagnostic", r.diagnostic);
        System.out.println("CLIENT-HARNESS verdict=" + r.verdict.label);
        System.out.println("CLIENT-HARNESS diagnostic=" + r.diagnostic);
        loader.unload();

        // 侧别选择证据：客户端环境的入口选择日志回显
        report.put("sideSelectionNote", "client entrypoints invoked on CLIENT env; "
                + "server entrypoints skipped (see EntrypointInvoker SIDE log lines)");

        Path out = Paths.get("").toAbsolutePath().resolve("client-harness-report.json");
        java.nio.file.Files.write(out, GSON.toJson(report).getBytes());
        System.out.println("CLIENT-HARNESS report written: " + out);
        System.exit(r.verdict.isLoadedOk() ? 0 : 1);
    }
}
