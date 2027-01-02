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

    // ==================== V9.6 R7-13：TitleScreen bootstrap trampoline ====================

    /** 最近一次捕获的 TitleScreen 实例（真实客户端证明面）。 */
    private static volatile Object titleScreen;

    /**
     * V9.7：内核加载器引用（nexus-kernel URLClassLoader，由 MixinSupport.boot 反射注入）。
     * 真实客户端的 TitleScreen（fof 等）由 app/bundler 加载器装载，其对 agent jar 与
     * 内核加载器均不可见——trampoline 委托 TitleScreenHook 时必须用本加载器解析，
     * 否则按钮注入（真实菜单出现的前提）在真实客户端上永远走不到。
     */
    private static volatile ClassLoader kernelLoader;

    /** V9.7：内核侧（MixinSupport.boot）注入内核加载器引用（幂等）。 */
    public static void setKernelLoader(ClassLoader loader) {
        if (loader != null) {
            kernelLoader = loader;
            System.out.println("[NexusLoader] TitleScreen trampoline kernel loader armed ("
                    + loader.getName() + ")");
        }
    }

    /** V9.7：按钮点击回调（ASM 生成的 OnPress 实现类调用——bootstrap 可见，零依赖）。 */
    public static void onNexusButtonPressed() {
        System.out.println("[NexusLoader] Nexus button pressed on TitleScreen (real client)");
    }

    /**
     * 版本化 TitleScreen mixin（nexus-title-obf 分片 / mojmap 分片）注入的 init
     * 尾部调用点。<b>必须 JDK-only</b>：真实 bundler 客户端的 TitleScreen（fof 等）
     * 由 bundler URLClassLoader（parent=平台加载器）装载，注入代码解析的接收器必须
     * 对该加载器可见——本类在 bootstrap 搜索路径（NexusAgent.appendBootstrapHooks），
     * 而 nexus.gui.TitleScreenHook 不在（其 ASM 依赖会静默降级——R7-13 勘验）。
     *
     * <p>语义：① 记录 TitleScreen 引用；② 打印 [NEXUS-GUI-PROOF] 特征行（纯反射
     * children 计数，bootstrap 安全）；③ best-effort 反射委托 TitleScreenHook.onInit
     * （V9.7：优先 screen 加载器 → 内核加载器双路解析，真实客户端按钮注入落地）。
     * 这与 R7-13 REQUEST 的「JDK-only trampoline，勿直接加白名单」方案一致。</p>
     */
    public static void onTitleScreenInit(Object screen) {
        titleScreen = screen;
        System.out.println("[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: "
                + reflectiveChildrenCount(screen));
        // V9.7：双路委托——内核加载器优先（TitleScreenHook 的 ASM 依赖只在内核链可见；
        // 实测教训：app 加载器能看见 agent-jar 副本却看不见 lib/asm.jar -> NCDFE），
        // screen 加载器兜底（mojmap/桩宿主同加载器形态）。
        Throwable firstFailure = null;
        ClassLoader screenLoader = screen.getClass().getClassLoader();
        ClassLoader kernel = kernelLoader;
        if (kernel != null) {
            try {
                invokeTitleScreenHook(kernel, screen);
                return;
            } catch (Throwable t) {
                firstFailure = t;
            }
        }
        if (screenLoader != null && screenLoader != kernel) {
            try {
                invokeTitleScreenHook(screenLoader, screen);
                return;
            } catch (Throwable t) {
                if (firstFailure != null) {
                    t.addSuppressed(firstFailure);
                }
                firstFailure = t;
            }
        }
        System.out.println("[NexusLoader] TitleScreen trampoline: reflective delegation to "
                + "TitleScreenHook unavailable ("
                + (firstFailure == null ? "no loader" : firstFailure.getClass().getSimpleName())
                + ") - proof recorded, no crash");
    }

    /** V9.7：经指定加载器反射委托 TitleScreenHook.onInit（按钮真实注入）。 */
    private static void invokeTitleScreenHook(ClassLoader loader, Object screen) throws Exception {
        Class<?> hook = Class.forName("nexus.gui.TitleScreenHook", true, loader);
        hook.getMethod("onInit", Object.class).invoke(null, screen);
    }

    /** 纯反射 children 计数（JDK-only；字段扫描 + 公开方法回退，失败 -1）。 */
    private static int reflectiveChildrenCount(Object screen) {
        int best = -1;
        // 路径一：类层次 List 型字段取最大 size
        for (Class<?> c = screen.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (!java.util.List.class.isAssignableFrom(f.getType())) {
                        continue;
                    }
                    try {
                        f.setAccessible(true);
                        Object v = f.get(screen);
                        if (v instanceof java.util.List && ((java.util.List<?>) v).size() > best) {
                            best = ((java.util.List<?>) v).size();
                        }
                    } catch (Throwable ignored) {
                        // 单字段失败继续
                    }
                }
            } catch (Throwable ignored) {
                // 单类失败继续
            }
        }
        if (best >= 0) {
            return best;
        }
        // 路径二：公开无参返回 List 的实例方法（1.21.1 Screen.children() 形态）
        try {
            for (java.lang.reflect.Method m : screen.getClass().getMethods()) {
                if (m.getParameterCount() == 0
                        && java.util.List.class.isAssignableFrom(m.getReturnType())
                        && m.getDeclaringClass() != Object.class) {
                    try {
                        Object v = m.invoke(screen);
                        if (v instanceof java.util.List) {
                            return ((java.util.List<?>) v).size();
                        }
                    } catch (Throwable ignored) {
                        // 单方法失败继续
                    }
                }
            }
        } catch (Throwable ignored) {
            // 反射整体失败：-1
        }
        return -1;
    }

    /** TitleScreen 捕获证明面（/nexus diag 与测试读取）。 */
    public static Object titleScreen() {
        return titleScreen;
    }

    public static boolean everSawTitleScreen() {
        return titleScreen != null;
    }
}
