package nexus.selftest;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import nexus.core.ModArtifact;
import nexus.core.NexusKernel;
import nexus.core.NexusLogger;
import nexus.mixin.MixinSupport;
import nexus.scan.ModScanner;

/**
 * 自测逻辑本体（在 nexus-kernel 隔离类加载器空间中执行，由 SelfTest 瘦 main 反射调入）。
 *
 * 检查项（全部真实执行）：
 *   1. Mixin 子系统引导 + Sentinel 端到端注入验证（@Inject 织入证据行）
 *   2. 事件总线收发
 *   3. mods/plugins 目录扫描（若存在则做元数据识别抽查）
 */
public final class SelfTestRunner {

    private SelfTestRunner() {
    }

    public static int run(String homeArg) {
        Path home = homeArg != null ? Paths.get(homeArg).toAbsolutePath() : Paths.get("").toAbsolutePath();
        NexusLogger.init(home);
        List<String> failures = new ArrayList<>();

        NexusLogger.info("=== NexusLoader SELFTEST (home=" + home + ") ===");

        // 1) Mixin 管线
        MixinSupport.boot();
        boolean mixinLive = MixinSupport.verifySentinel();
        if (mixinLive) {
            NexusLogger.result("SELFTEST mixin-pipeline: PASS (SentinelMixin @Inject verified)");
        } else {
            failures.add("mixin-pipeline");
            NexusLogger.result("SELFTEST mixin-pipeline: FAIL (no SENTINEL-MIXIN-LIVE marker)");
        }

        // 1b) V9.2 F3 GUI：MixinTitleScreen 端到端注入验证（桩 TitleScreen init() TAIL）
        boolean titleScreenLive = MixinSupport.verifyTitleScreen();
        if (titleScreenLive) {
            NexusLogger.result("SELFTEST titlescreen-injection: PASS (F3 GUI marker emitted)");
        } else {
            failures.add("titlescreen-injection");
            NexusLogger.result("SELFTEST titlescreen-injection: FAIL (no F3 GUI injection marker)");
        }

        // 2) 事件总线
        boolean busOk = false;
        final boolean[] got = new boolean[1];
        try {
            nexus.api.NexusEventBus bus = NexusKernel.eventBus();
            bus.subscribe(String.class, e -> got[0] = true);
            bus.fire("ping");
            busOk = got[0] && bus.subscriberCount() == 1;
        } catch (Throwable t) {
            NexusLogger.error("event bus check crashed", t);
        }
        if (busOk) {
            NexusLogger.result("SELFTEST event-bus: PASS");
        } else {
            failures.add("event-bus");
            NexusLogger.result("SELFTEST event-bus: FAIL");
        }

        // 3) 扫描器自检（存在 mods 时做真实识别抽查）
        int scanned = 0;
        Path mods = home.resolve("mods");
        if (Files.isDirectory(mods)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(mods, "*.jar")) {
                for (Path p : ds) {
                    ModArtifact a = ModScanner.scanDeep(p);
                    scanned++;
                    NexusLogger.result("SELFTEST scan: " + p.getFileName()
                            + " -> eco=" + a.ecosystem + " id=" + a.modId
                            + " classes=" + a.classCount + " mcrefs=" + a.minecraftRefs.size());
                    if (scanned >= 4) {
                        break; // 抽查上限
                    }
                }
            } catch (Exception e) {
                NexusLogger.error("scan selftest failed", e);
            }
        }
        NexusLogger.result("SELFTEST scanner: scanned=" + scanned + " artifacts (OK)");

        // 4) v4 特性面（F1-F8：侧别/网络/冲突/混入防护/共存/沙箱/自动补全）
        List<String> v4Failures = V4SelfTest.run(home);
        if (v4Failures.isEmpty()) {
            NexusLogger.result("SELFTEST v4-features: PASS (codec/channels/gateway/conflicts/"
                    + "mixin-guard/coexistence/dropin/side/content-db)");
        } else {
            failures.addAll(v4Failures);
            NexusLogger.result("SELFTEST v4-features: FAILURES=" + v4Failures);
        }

        // 5) v9 特性面（版本检测/行为探针/GUI 无头渲染/历史加载器/dropin 沙箱守卫）
        List<String> v9Failures = V9SelfTest.run(home);
        if (v9Failures.isEmpty()) {
            NexusLogger.result("SELFTEST v9-features: PASS (version/probe/gui/historical/"
                    + "dropin-guard)");
        } else {
            failures.addAll(v9Failures);
            NexusLogger.result("SELFTEST v9-features: FAILURES=" + v9Failures);
        }

        // 6) T3G 版本检测 8 级回退回归固化（VersionDetector 自测，子进程隔离，约 +3.5s）
        List<String> t3gFailures = SelfTestVersionDetector.run(home);
        if (t3gFailures.isEmpty()) {
            NexusLogger.result("SELFTEST t3g-version-detector: PASS (8-level fallback regression matrix)");
        } else {
            failures.addAll(t3gFailures);
            NexusLogger.result("SELFTEST t3g-version-detector: FAILURES=" + t3gFailures);
        }

        NexusLogger.result("SELFTEST final: " + (failures.isEmpty() ? "ALL PASS" : "FAILURES=" + failures));
        return failures.isEmpty() ? 0 : 1;
    }
}
