package nexus.hooks;

/**
 * 宿主织入的静态钩子接收器（零依赖：仅 JDK；由版本化 server Mixin
 * （nexus-server-obf.mixins.json → MixinDedicatedServer_V*）注入的字节码调用
 * ——旧通道 HostWeaver 已删（R1-1 红线 1：MC/混淆类只允许 Mixin），措辞同步 R1-1 #2/R1-15 #5）。
 *
 * 必须保持在 agent jar 中且不引用任何第三方类：宿主 DedicatedServer 类
 * （app classloader）注入代码解析本类时只能看到 agent jar 的系统类路径副本。
 * 内核侧（nexus-kernel 加载器副本）经反射读取 static 字段，避免跨加载器静态态分裂。
 */
public final class NexusHooks {

    private static volatile Object dedicatedServer;
    private static volatile boolean serverBootedOnce;

    private NexusHooks() {
    }

    /** 版本化 Mixin（MixinDedicatedServer_V*，nexus-server-obf.mixins.json）注入到宿主 DedicatedServer.<init> RETURN 的调用点。 */
    public static void onDedicatedServerCtor(Object server) {
        if (dedicatedServer == null) {
            dedicatedServer = server;
            // R5-1 任务 B：捕获成功日志（服务端 harness/acceptance grep 目标）
            System.out.println("[NEXUS] DedicatedServer captured via " + captureSource(server)
                    + " (class=" + server.getClass().getName() + ")");
            System.out.println("[NexusLoader] ServerMixin: DedicatedServer instance captured (class="
                    + server.getClass().getName() + ")");
        } else {
            // 重建的服务端实例（重启级别的场景）：保留最新
            dedicatedServer = server;
        }
        serverBootedOnce = true;
    }

    /**
     * R5-1 任务 B：捕获来源 mixin 名反查（注入处理器方法被复制进 obf 目标类，
     * 栈帧类名是 apn/zg/acx 等 obf 名，无 Mixin 字样——按 dedicatedserver.properties
     * 的 target 反查版本，拼回 MixinDedicatedServer_V&lt;version&gt;）。仅 JDK，零第三方依赖。
     */
    private static String captureSource(Object server) {
        String host = server.getClass().getName();
        try (java.io.InputStream in = NexusHooks.class
                .getResourceAsStream("/nexus/obf/dedicatedserver.properties")) {
            if (in != null) {
                java.util.Properties p = new java.util.Properties();
                p.load(in);
                String suffix = ".target";
                for (String key : p.stringPropertyNames()) {
                    if (key.endsWith(suffix) && host.equals(p.getProperty(key))) {
                        return "MixinDedicatedServer_V"
                                + key.substring(0, key.length() - suffix.length())
                                        .replace('.', '_').toUpperCase(java.util.Locale.ROOT);
                    }
                }
            }
        } catch (Throwable ignored) {
            // 反查失败不影响捕获语义
        }
        return "mixin";
    }

    public static Object dedicatedServer() {
        return dedicatedServer;
    }

    public static boolean everSawServer() {
        return serverBootedOnce;
    }
}
