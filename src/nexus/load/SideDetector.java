package nexus.load;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import nexus.core.ModArtifact;
import nexus.core.NexusLogger;

/**
 * F7 双端通用加载：侧边（客户端/服务端）检测引擎 v8。
 *
 * v8 证据链（按优先级，全部真实探测；v5 的裸 Class.forName 探测降级为最后兜底）：
 *  1. 显式声明：-Dnexus.side=client|server
 *  2. 【被动 Mixin 确认】presence mixin 注入宿主入口类构造器：
 *     net.minecraft.client.Minecraft.&lt;init&gt; -> {@link #noteClientLoaded}
 *     net.minecraft.server.dedicated.DedicatedServer.&lt;init&gt; -> {@link #noteServerLoaded}
 *     （nexus-presence.mixins.json，defaultRequire=0：混淆宿主上目标类名不匹配时
 *     静默容忍，绝不崩溃——版本化 server Mixin 兜底通道继续工作）
 *  3. 【启动参数解析】sun.java.command / Application CommandLine：
 *     nogui / --universe / --world / server.jar 家族 -> SERVER；
 *     --accessToken / --assetIndex / --username / --versionType 家族 -> CLIENT
 *  4. 类存在性探测（仅当 1-3 全部无证据）：宿主加载器 + 内核链双链探测
 *  5. 版本化 Mixin 运行时捕获（nexus-server-obf.mixins.json →
 *     MixinDedicatedServer_V* → NexusHooks → engine.bridge().dedicatedServer()）补判
 *
 * <p>SA-3.9 证据增强：客户端判定无论命中哪条通道，三级证据
 * （L1 -Dnexus.side / L2 sun.java.command 特征 / L3 宿主类存在性）全部落入
 * evidence 字符串（{@link #clientEvidenceChain}）——判定可复核，单通道命中不再
 * 掩盖其余通道状态。</p>
 *
 * 任一通道命中即 reconfirm：输出 SIDE-DETECTION-CONFIRMED（一次性）与
 * SIDE-DETECTION 状态行——env=standalone 只在全部通道确实无证据时出现。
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

    /** presence mixin 命中通道（被动确认；v8 核心）。 */
    private static volatile Env mixinConfirmed;
    private static volatile String mixinEvidence;
    /** SIDE-DETECTION-CONFIRMED 只输出一次。 */
    private static volatile boolean confirmedLogged;

    private SideDetector() {
    }

    // ==================== SA-3.9 客户端判定三级证据链 ====================

    /**
     * 客户端判定三级证据链（全部真实探测，不猜测）：
     *  L1 显式声明：-Dnexus.side 实际值（client=HIT / server / unset / 其他值原样）；
     *  L2 启动参数特征：sun.java.command 中命中的客户端特征参数集
     *     （--username/--accessToken/--assetIndex 家族；无命中如实记 none）+ 命令串摘要；
     *  L3 宿主类存在性：net.minecraft.client.main.Main /
     *     net.minecraft.client.Minecraft 在 内核链/线程上下文/宿主桥 三链上的
     *     可解析性（initialize=false，无静态初始化副作用）。
     * 任一通道判出 CLIENT 时整串并入 evidence，供 harness 报告与日志回溯复核。
     */
    static String clientEvidenceChain() {
        StringBuilder sb = new StringBuilder(160);
        // L1：显式声明
        String forced = System.getProperty("nexus.side");
        sb.append("L1[-Dnexus.side=").append(forced == null ? "unset" : forced).append(']');
        // L2：启动参数特征
        String cmd = System.getProperty("sun.java.command", "");
        List<String> hits = new ArrayList<>();
        for (String marker : CLIENT_ARG_MARKERS) {
            if (cmd != null && cmd.contains(marker)) {
                hits.add(marker);
            }
        }
        sb.append(" | L2[sun.java.command client-markers=")
                .append(hits.isEmpty() ? "none" : hits.toString());
        if (cmd != null && !cmd.isEmpty()) {
            sb.append(" cmd=").append(abbreviate(cmd));
        }
        sb.append(']');
        // L3：宿主类存在性
        sb.append(" | L3[").append(clientClassPresence()).append(']');
        return sb.toString();
    }

    /** L3：客户端入口类三链存在性探测（内核链 -> 线程上下文 -> 宿主桥；均不初始化）。 */
    static String clientClassPresence() {
        ClassLoader kernel = SideDetector.class.getClassLoader();
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        ClassLoader host = hostLoader();
        for (String probe : CLIENT_PROBES) {
            if (probeOn(probe, kernel)) {
                return probe + " resolvable via kernel-loader";
            }
            if (probeOn(probe, context)) {
                return probe + " resolvable via context-loader(" + context + ")";
            }
            if (probeOn(probe, host)) {
                return probe + " resolvable via host-loader(" + host + ")";
            }
        }
        return "client classes unresolved on kernel/context/host chains"
                + " (obfuscated-or-absent host; no false positive)";
    }

    /** 宿主桥加载器（TranslationEngine 未启动时 null——仅内核/上下文链探测）。 */
    private static ClassLoader hostLoader() {
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine != null && engine.bridge() != null) {
                return engine.bridge().hostLoader();
            }
        } catch (Throwable ignored) {
            // 引擎未启动：无宿主链
        }
        return null;
    }

    /** 单加载器类存在性探测（initialize=false，绝无静态初始化副作用）。 */
    private static boolean probeOn(String fqn, ClassLoader loader) {
        if (loader == null) {
            return false;
        }
        try {
            Class.forName(fqn, false, loader);
            return true;
        } catch (Throwable absent) {
            return false;
        }
    }

    // ==================== presence mixin 回调（被动确认） ====================

    /**
     * 宿主客户端入口类构造器被执行（MixinClientPresence 注入点调用）。
     * 类加载即触发的被动确认——绝无 Class.forName 副作用。
     */
    public static void noteClientLoaded(String source) {
        if (mixinConfirmed != Env.CLIENT) {
            mixinConfirmed = Env.CLIENT;
            mixinEvidence = "presence mixin: " + source + " <init> executed";
            NexusLogger.result("F7-PRESENCE client entry class loaded via " + source);
            if (current != Env.CLIENT) {
                // SA-3.9：mixin 命中同样落三级证据链（L3 此时必命中——入口类已被执行）
                reconfirm(Env.CLIENT, mixinEvidence + " || " + clientEvidenceChain());
            }
        }
    }

    /** 宿主专用服务端类构造器被执行（MixinDedicatedServerPresence 注入点调用）。 */
    public static void noteServerLoaded(String source) {
        if (mixinConfirmed != Env.SERVER_DEDICATED) {
            mixinConfirmed = Env.SERVER_DEDICATED;
            mixinEvidence = "presence mixin: " + source + " <init> executed";
            NexusLogger.result("F7-PRESENCE dedicated server entry class loaded via " + source);
            if (current != Env.SERVER_DEDICATED) {
                reconfirm(Env.SERVER_DEDICATED, mixinEvidence);
            }
        }
    }

    /** presence mixin 通道证据（报告面；无命中 null）。 */
    public static Env mixinConfirmed() {
        return mixinConfirmed;
    }

    // ==================== 启动参数解析 ====================

    /** 服务端特征参数（vanilla dedicated 惯例集；1.6.4 至 1.21+ 稳定）。 */
    private static final String[] SERVER_ARG_MARKERS = {
            "nogui", "--universe", "--world", "--max-tick-time", "--server-port",
            "--init-settings", "server.jar", "--demo", "--bonusChest",
    };
    /** 客户端特征参数（vanilla launcher 惯例集）。 */
    private static final String[] CLIENT_ARG_MARKERS = {
            "--accessToken", "--assetIndex", "--assetsDir", "--username",
            "--versionType", "--userType", "--clientId", "--xuid",
    };

    /**
     * 解析启动命令行（sun.java.command 全串）。仅当特征参数存在时判别；
     * 无特征返回 null（不猜测——交给下一通道）。
     */
    static Env scanCommandLine() {
        String cmd = System.getProperty("sun.java.command", "");
        if (cmd == null || cmd.isEmpty()) {
            return null;
        }
        for (String marker : SERVER_ARG_MARKERS) {
            if (cmd.contains(marker)) {
                return Env.SERVER_DEDICATED;
            }
        }
        for (String marker : CLIENT_ARG_MARKERS) {
            if (cmd.contains(marker)) {
                return Env.CLIENT;
            }
        }
        return null;
    }

    // ==================== 探测主管线 ====================

    /** 启动期探测（NexusKernel.boot 最早调用）。 */
    public static Env detect() {
        // 通道 1：显式声明
        String forced = System.getProperty("nexus.side");
        if ("client".equals(forced)) {
            // SA-3.9：CLIENT 判定一律附三级证据链（L1/L2/L3 全落 evidence）
            reconfirm(Env.CLIENT, "forced by -Dnexus.side=client || " + clientEvidenceChain());
            return current;
        }
        if ("server".equals(forced)) {
            reconfirm(Env.SERVER_DEDICATED, "forced by -Dnexus.side=server");
            return current;
        }
        // 通道 2：presence mixin 被动确认（类加载先于 boot 时已就绪）
        if (mixinConfirmed != null) {
            reconfirm(mixinConfirmed, mixinConfirmed == Env.CLIENT
                    ? mixinEvidence + " || " + clientEvidenceChain() : mixinEvidence);
            return current;
        }
        // 通道 3：启动参数解析
        Env fromArgs = scanCommandLine();
        if (fromArgs != null) {
            String why = "launch-arg evidence in sun.java.command (nogui/--universe family): "
                    + abbreviate(System.getProperty("sun.java.command", ""));
            reconfirm(fromArgs, fromArgs == Env.CLIENT ? why + " || " + clientEvidenceChain() : why);
            return current;
        }
        // 通道 4：类存在性探测（兜底：仅 unobfuscated/mojmap 宿主命中）
        ClassLoader host = hostLoader();
        for (String probe : CLIENT_PROBES) {
            if (probeClass(probe, host)) {
                reconfirm(Env.CLIENT, probe + " resolvable (host=" + host + ")"
                        + " || " + clientEvidenceChain());
                return current;
            }
        }
        for (String probe : SERVER_PROBES) {
            if (probeClass(probe, host)) {
                reconfirm(Env.SERVER_DEDICATED, probe + " resolvable (host=" + host + ")");
                return current;
            }
        }
        current = Env.STANDALONE;
        evidence = "no client/server probe class resolvable (obfuscated host + no launch-arg "
                + "evidence yet; versioned server-mixin runtime capture remains active)"
                + " || " + clientEvidenceChain();
        NexusLogger.warn("SIDE-DETECTION: env=standalone evidence=" + evidence
                + " (passive channels pending)");
        return current;
    }

    /** 宿主 DedicatedServer 捕获后的补判（内核启动序列/捕获链调用，幂等）。 */
    public static Env refreshFromRuntime() {
        if (current == Env.CLIENT) {
            return current; // 客户端 harness 声明优先
        }
        if (mixinConfirmed == Env.SERVER_DEDICATED) {
            reconfirm(Env.SERVER_DEDICATED, mixinEvidence);
            return current;
        }
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine != null && engine.bridge() != null
                    && engine.bridge().dedicatedServer() != null) {
                reconfirm(Env.SERVER_DEDICATED, "DedicatedServer instance captured at runtime");
            }
        } catch (Throwable ignored) {
            // 保持原判定
        }
        return current;
    }

    /** 证据落定 + 确认日志（SIDE-DETECTION-CONFIRMED 一次性 + 状态行）。 */
    private static void reconfirm(Env env, String why) {
        current = env;
        evidence = why;
        if (!confirmedLogged) {
            confirmedLogged = true;
            NexusLogger.result("SIDE-DETECTION-CONFIRMED: env=" + env.label + " evidence=" + why);
        } else if (mixinConfirmed == env) {
            NexusLogger.result("SIDE-DETECTION: env=" + env.label + " evidence=" + why);
        } else {
            NexusLogger.result("SIDE-DETECTION: env=" + env.label + " evidence=" + why);
        }
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 120 ? s : s.substring(0, 117) + "...";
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
        // R4-5（R3-8 REQUEST #3）：NeoForge 1.20.4+ 侧别注解迁移至 net.neoforged.api.distmarker
        if (annotationDescriptor.contains("net/neoforged/api/distmarker/OnlyIn")) {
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
        return current.label + " (" + evidence + "); mixin=" + mixinConfirmed
                + "; probes=" + Arrays.toString(CLIENT_PROBES) + "/" + Arrays.toString(SERVER_PROBES);
    }
}
