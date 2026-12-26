package nexus.selftest;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import nexus.core.NexusLogger;
import nexus.load.NexusClassLoader;
import nexus.translate.HostBridge;
import nexus.translate.ProguardMappings;
import nexus.translate.TranslationEngine;

/**
 * 引擎端到端预验证（真实 1.20.4 服务端 jar 类路径上，不启动完整服务端）：
 *   1. 官方映射解析（HostBridge）
 *   2. vanilla 注册表真实 Bootstrap（Blocks.STONE 等非空）
 *   3. nexus-verifier（1.16.5 mojmap 签名编译）经隔离加载器加载
 *   4. BlockState.getMaterial() 跨版本翻译链真实执行
 *
 * 参数：<mappingsFile> <verifierJar> [expectedBase=1.20.4]
 */
public final class EngineSelfTest {

    public static void main(String[] args) throws Exception {
        Path mappings = Paths.get(args[0]);
        Path verifier = Paths.get(args[1]);
        String base = args.length > 2 ? args[2] : "1.20.4";
        if (!Files.isRegularFile(mappings) || !Files.isRegularFile(verifier)) {
            System.err.println("usage: EngineSelfTest <mappings> <verifier.jar> [baseVersion]");
            System.exit(2);
        }

        // 1) 引擎引导（独立宿主加载器：仅含签名服务端 jar，避免默认包跨 jar 签名冲突）
        java.util.List<java.net.URL> urls = new java.util.ArrayList<>();
        for (String part : args[3].split(":")) {
            if (!part.isEmpty()) {
                urls.add(Paths.get(part).toUri().toURL());
            }
        }
        java.net.URLClassLoader serverLoader = new java.net.URLClassLoader(
                urls.toArray(new java.net.URL[0]), ClassLoader.getPlatformClassLoader());
        TranslationEngine engine = TranslationEngine.boot(mappings, base, serverLoader);
        if (engine == null) {
            System.err.println("SELFTEST engine: FAIL (engine boot failed)");
            System.exit(1);
        }
        HostBridge bridge = engine.bridge();

        // 2) vanilla 注册表 Bootstrap（真实宿主初始化：Blocks.STONE 等全部生效）
        Method detect = bridge.mcMethod("net.minecraft.SharedConstants", "tryDetectVersion", "");
        if (detect != null) {
            detect.invoke(null);
        }
        Method boot = bridge.mcMethod("net.minecraft.server.Bootstrap", "bootStrap", "");
        if (boot == null) {
            System.err.println("SELFTEST bootstrap: FAIL (Bootstrap.bootStrap not resolvable)");
            System.exit(1);
        }
        boot.invoke(null);
        Object stone = bridge.staticField("net.minecraft.world.level.block.Blocks", "STONE");
        if (stone == null) {
            System.err.println("SELFTEST bootstrap: FAIL (Blocks.STONE null after bootstrap)");
            System.exit(1);
        }
        NexusLogger.result("SELFTEST bootstrap: PASS (Blocks.STONE = " + stone + ")");

        // 3) verifier 隔离加载 + 旧版 API 面预定义
        TranslationEngine.TranslationSession session = engine.newLegacySession(null);
        NexusClassLoader loader = new NexusClassLoader(
                "nexus-verifier-selftest", verifier, session);
        session.attachLoader(loader);
        loader.defineGenerated("nexus/translate/generated/NxAdapters",
                engine.rewriteGenerated("nexus/translate/generated/NxAdapters",
                        engine.adapterClassBytes(), session));
        loader.defineGenerated("net/minecraft/world/level/material/Material",
                nexus.translate.LegacySurface.materialClassBytes());

        // 4) 跨版本翻译链真实执行
        Class<?> verifierClass = Class.forName("nexus.verifier.NexusVerifierMod", true, loader);
        String result = (String) verifierClass.getMethod("verify").invoke(null);
        System.out.println("== NEXUS-VERIFY RESULT ==");
        System.out.print(result);
        int ok = 0;
        int mismatch = 0;
        int failed = 0;
        for (String line : result.split("\n")) {
            if (line.contains(" [ OK]")) {
                ok++;
            } else if (line.contains(" [ MISMATCH]")) {
                mismatch++;
            } else if (line.contains("TRANSLATION FAILED")) {
                failed++;
            }
        }
        NexusLogger.result("SELFTEST translation-engine: " + (ok > 0 && mismatch == 0 && failed == 0
                ? "PASS (" + ok + " blocks translated with legacy-correct return values)"
                : "FAIL (ok=" + ok + " mismatch=" + mismatch + " failed=" + failed + ")"));
        int code = (ok > 0 && mismatch == 0 && failed == 0) ? 0 : 1;
        System.out.println("== VERIFY SUMMARY: " + ok + " OK / " + mismatch + " MISMATCH / " + failed + " FAILED ==");
        System.exit(code);
    }
}
