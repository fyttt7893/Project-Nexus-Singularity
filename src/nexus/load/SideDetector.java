package nexus.load;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import nexus.core.ModArtifact;
import nexus.core.NexusLogger;

/**
 * F7 双端通用加载：侧边（客户端/服务端）检测引擎。
 *
 * 三层证据链（全部真实探测，无硬编码假设）：
 *  1. 显式声明：-Dnexus.side=client|server（客户端 harness / 服务端 runner 均可声明）
 *  2. 类存在性探测：net.minecraft.client.main.Main / net.minecraft.client.Minecraft
 *     -> CLIENT；net.minecraft.server.dedicated.DedicatedServer / net.minecraft.server.MinecraftServer
 *     -> SERVER_DEDICATED。探测链 = 引擎宿主加载器 -> 系统加载器（1.20.5+ 未混淆宿主直接命中；
 *     混淆宿主由 TranslationEngine 捕获 DedicatedServer 后 refreshEnv 补判）。
 *  3. 运行时宿主捕获：engine.bridge().dedicatedServer() != null -> SERVER_DEDICATED。
 *
 * 侧边注解（字节码层）：
 *  - Fabric:  @net.fabricmc.api.Environment(EnvType.CLIENT / SERVER)
 *  - Forge:    @net.minecraftforge.api.distmarker.OnlyIn(Dist.CLIENT / Dist.DEDICATED_SERVER)
 *  注解描述符在 JarIntrospector 的类字节串中原样可见，本类提供描述符 -> Side 的判别。
 */
public final class SideDetector {

    /** 运行环境（当前 JVM 侧）。 */
    public enum Env {
        CLIENT("client"),
        SERVER_DEDICATED("server-dedicated"),
        STANDALONE("standalone"),
        UNKNOWN("unknown");

        public final String label;

        Env(String label) {
            this.label = label;
        }

        public boolean isServer() {
            return this == SERVER_DEDICATED;
        }

        public boolean isClient() {
            return this == CLIENT;
        }
    }

    /** 代码侧别（注解 / 入口键语义）。 */
    public enum Side {
        CLIENT, SERVER, COMMON;

        static Side of(String s) {
            if (s == null) {
                return COMMON;
            }
            switch (s) {
                case "client":
                case "CLIENT":
                    return CLIENT;
                case "server":
                case "SERVER":
                case "dedicated_server":
                case "DEDICATED_SERVER":
                    return SERVER;
                default:
                    return COMMON;
            }
        }
    }

    private static final String[] CLIENT_PROBES = {
            "net.minecraft.client.main.Main",
            "net.minecraft.client.Minecraft",
    };
    private static final String[] SERVER_PROBES = {
            "net.minecraft.server.dedicated.DedicatedServer",
            "net.minecraft.server.MinecraftServer",
    };

    private static volatile Env current = Env.UNKNOWN;
    private static volatile String evidence = "not probed yet";

    private SideDetector() {
    }

    /** 启动期探测（NexusKernel.boot 最早调用）。 */
    public static Env detect() {
        String forced = System.getProperty("nexus.side");
        if ("client".equals(forced)) {
            current = Env.CLIENT;
            evidence = "forced by -Dnexus.side=client";
            return current;
        }
        if ("server".equals(forced)) {
            current = Env.SERVER_DEDICATED;
            evidence = "forced by -Dnexus.side=server";
            return current;
        }
        ClassLoader host = null;
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine != null && engine.bridge() != null) {
                host = engine.bridge().hostLoader();
            }
        } catch (Throwable ignored) {
            // 引擎未启动：仅系统链探测
        }
        for (String probe : CLIENT_PROBES) {
            if (probeClass(probe, host)) {
                current = Env.CLIENT;
                evidence = probe + " resolvable (host=" + host + ")";
                return current;
            }
        }
        for (String probe : SERVER_PROBES) {
            if (probeClass(probe, host)) {
                current = Env.SERVER_DEDICATED;
                evidence = probe + " resolvable (host=" + host + ")";
                return current;
            }
        }
        current = Env.STANDALONE;
        evidence = "no client/server probe class resolvable";
        return current;
    }

    /** 宿主 DedicatedServer 捕获后的补判（NexusKernel 探测线程调用，幂等）。 */
    public static Env refreshFromRuntime() {
        if (current == Env.CLIENT) {
            return current; // 客户端 harness 声明优先
        }
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine != null && engine.bridge() != null
                    && engine.bridge().dedicatedServer() != null) {
                current = Env.SERVER_DEDICATED;
                evidence = "DedicatedServer instance captured at runtime";
            }
        } catch (Throwable ignored) {
            // 保持原判定
        }
        return current;
    }

    private static boolean probeClass(String fqn, ClassLoader host) {
        try {
            Class.forName(fqn, false, SideDetector.class.getClassLoader());
            return true;
        } catch (Throwable ignoredProbeSelf) {
            // 内核链没有：继续
        }
        if (host != null) {
            try {
                Class.forName(fqn, false, host);
                return true;
            } catch (Throwable ignoredProbeHost) {
                return false;
            }
        }
        return false;
    }

    public static Env env() {
        return current;
    }

    public static String evidence() {
        return evidence;
    }

    /** 字节码注解描述符 -> 侧别（null = 无侧别信息）。 */
    public static Side annotationSide(String annotationDescriptor) {
        if (annotationDescriptor == null) {
            return null;
        }
        if (annotationDescriptor.contains("net/fabricmc/api/Environment")) {
            return annotationDescriptor.contains("CLIENT") ? Side.CLIENT : Side.SERVER;
        }
        if (annotationDescriptor.contains("net/minecraftforge/api/distmarker/OnlyIn")) {
            return annotationDescriptor.contains("CLIENT") ? Side.CLIENT : Side.SERVER;
        }
        if (annotationDescriptor.contains("EnvType;") || annotationDescriptor.contains("Dist;")) {
            return annotationDescriptor.contains("CLIENT") ? Side.CLIENT : Side.SERVER;
        }
        return null;
    }

    /** fabric.mod.json / quilt.mod.json 入口键 -> 侧别。 */
    public static Side entrypointSide(String key) {
        if (key == null) {
            return Side.COMMON;
        }
        switch (key) {
            case "main":
            case "init":
            case "common":
            case "preLaunch":
                return Side.COMMON;
            case "client":
                return Side.CLIENT;
            case "server":
                return Side.SERVER;
            default:
                return Side.COMMON;
        }
    }

    /**
     * 双端入口选择（F7 核心）：按当前环境过滤入口。
     * 规则与真实 Fabric Loader 语义一致：
     *   CLIENT 环境    -> main + client 入口生效，server 入口跳过
     *   SERVER 环境    -> main + server 入口生效，client 入口跳过
     *   STANDALONE     -> main 入口生效，client/server 均跳过
     * 返回因侧别被跳过的入口列表（用于真实报告）。
     */
    public static List<String> filterForEnv(ModArtifact artifact, List<String> entrypoints,
            List<String> clientEntrypoints, List<String> serverEntrypoints) {
        List<String> skipped = new ArrayList<>();
        Env env = current == Env.UNKNOWN ? detect() : current;
        if (clientEntrypoints != null && clientEntrypoints.size() > 0) {
            if (env != Env.CLIENT) {
                skipped.addAll(clientEntrypoints);
                NexusLogger.info("SideDetector: " + artifact.file.getFileName()
                        + " client entrypoints " + clientEntrypoints
                        + " SKIPPED on " + env.label + " env (real Fabric env semantics)");
            }
        }
        if (serverEntrypoints != null && serverEntrypoints.size() > 0) {
            if (env != Env.SERVER_DEDICATED) {
                skipped.addAll(serverEntrypoints);
                NexusLogger.info("SideDetector: " + artifact.file.getFileName()
                        + " server entrypoints " + serverEntrypoints
                        + " SKIPPED on " + env.label + " env");
            }
        }
        return skipped;
    }

    /** 报告用环境摘要。 */
    public static String describe() {
        return current.label + " (" + evidence + "); probes="
                + Arrays.toString(CLIENT_PROBES) + "/" + Arrays.toString(SERVER_PROBES);
    }
}
