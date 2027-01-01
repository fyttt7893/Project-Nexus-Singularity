package nexus.render.opengl;

import nexus.core.NexusLogger;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * F12: LWJGL2 Display 窗口语义 → GLFW/GLFWWindow 适配器。
 *
 * LWJGL3 删除了 org.lwjgl.opengl.Display；宿主客户端的真实窗口/事件
 * 面在 org.lwjgl.glfw.GLFW。适配语义（与 Display 影子垫片同构，供内核
 * 侧统一消费）：
 *   - 仅当宿主类路径存在 org.lwjgl.glfw.GLFW 时才反射转发（glfwGetCurrent
 *     Context 句柄、glfwPollEvents、glfwSwapBuffers、glfwWindowShouldClose、
 *     glfwGetWindowSize、glfwSetWindowTitle、glfwSwapInterval、glfwSetWindowPos）；
 *   - GLFW 缺席（dedicated / headless harness）：窗口语义按桩化给出——
 *     句柄未知(-1)、关闭请求恒 false（游戏循环保活）、尺寸恒 854x480、
 *     事件轮询/交换缓冲为空转；每个操作首次调用记一次 F12-GLFW-DEGRADE
 *     WARN（后续静默计数），绝不崩溃。
 *
 * 全部方法 no-throw：反射层任何失败按无宿主处理，调用方（旧渲染 mod 的
 * 窗口生命周期管理）永不反噬。
 */
public final class DisplayBridge {

    /** 无头后端的确定性窗口尺寸（与 LWJGL2 Display 垫片一致）。 */
    public static final int HEADLESS_WIDTH = 854;
    public static final int HEADLESS_HEIGHT = 480;

    /** GLFW present/release/press 常量（glfwGetKey/glfwGetMouseButton 语义）。 */
    public static final int GLFW_RELEASE = 0;
    public static final int GLFW_PRESS = 1;

    private static final String GLFW_CLASS = "org.lwjgl.glfw.GLFW";

    /** 每操作一次的降级日志键集。 */
    private static final Set<String> DEGRADED_OPS = ConcurrentHashMap.newKeySet();

    private static final AtomicLong FORWARDED = new AtomicLong();
    private static final AtomicLong DEGRADED = new AtomicLong();

    private static boolean glfwProbed;
    private static boolean glfwPresent;
    private static long windowHandle = -1L;
    private static int cachedWidth = HEADLESS_WIDTH;
    private static int cachedHeight = HEADLESS_HEIGHT;

    private DisplayBridge() {
    }

    // ==================== 宿主探测 ====================

    /** 宿主是否携带 GLFW（探测一次并记忆；探测失败按无宿主处理）。 */
    public static boolean hostGlfwPresent() {
        if (!glfwProbed) {
            try {
                Class.forName(GLFW_CLASS, false, DisplayBridge.class.getClassLoader());
                glfwPresent = true;
            } catch (ClassNotFoundException noGlfw) {
                glfwPresent = false;
            } catch (LinkageError brokenHost) {
                glfwPresent = false;
            }
            glfwProbed = true;
        }
        return glfwPresent;
    }

    /** 后端名（证据面："glfw" / "headless"）。 */
    public static String backendName() {
        return hostGlfwPresent() ? "glfw" : "headless";
    }

    // ==================== GLFW 反射桥（仅类存在转发） ====================

    /** 当前 GL 上下文对应的窗口句柄（无宿主/无上下文 → -1，记忆化）。 */
    public static long currentWindow() {
        if (!hostGlfwPresent()) {
            degrade("currentWindow", "host carries no GLFW");
            return -1L;
        }
        if (windowHandle >= 0L) {
            return windowHandle;
        }
        try {
            Method m = glfwMethod("glfwGetCurrentContext");
            Object handle = m.invoke(null);
            if (handle instanceof Long) {
                windowHandle = (Long) handle;
            }
        } catch (Throwable bridgeFailed) {
            degrade("currentWindow", "glfwGetCurrentContext bridge failed: " + bridgeFailed);
            return -1L;
        }
        return windowHandle;
    }

    /** 事件轮询（Display.update 的 GLFW 语义半边；无宿主为空转）。 */
    public static void pollEvents() {
        if (!hostGlfwPresent()) {
            degrade("pollEvents", "host carries no GLFW");
            return;
        }
        try {
            glfwMethod("glfwPollEvents").invoke(null);
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("pollEvents", "glfwPollEvents bridge failed: " + bridgeFailed);
        }
    }

    /** 交换前后缓冲（无宿主为空转）。 */
    public static void swapBuffers() {
        long window = currentWindow();
        if (window < 0L) {
            degrade("swapBuffers", "no GLFW window handle");
            return;
        }
        try {
            Method m = glfwMethod("glfwSwapBuffers", long.class);
            m.invoke(null, window);
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("swapBuffers", "glfwSwapBuffers bridge failed: " + bridgeFailed);
        }
    }

    /** 关闭请求（无宿主恒 false = 游戏循环保活，与 LWJGL2 Display 垫片语义一致）。 */
    public static boolean closeRequested() {
        long window = currentWindow();
        if (window < 0L) {
            degrade("closeRequested", "no GLFW window handle; close never requested");
            return false;
        }
        try {
            Method m = glfwMethod("glfwWindowShouldClose", long.class);
            Object shouldClose = m.invoke(null, window);
            FORWARDED.incrementAndGet();
            return Boolean.TRUE.equals(shouldClose);
        } catch (Throwable bridgeFailed) {
            degrade("closeRequested", "glfwWindowShouldClose bridge failed: " + bridgeFailed);
            return false;
        }
    }

    /** 窗口宽（GLFW 真实尺寸；无宿主 854）。 */
    public static int windowWidth() {
        refreshSize();
        return cachedWidth;
    }

    /** 窗口高（GLFW 真实尺寸；无宿主 480）。 */
    public static int windowHeight() {
        refreshSize();
        return cachedHeight;
    }

    /** 经 glfwGetWindowSize 同步真实尺寸（出参 int[1]×2；失败保持缓存值）。 */
    private static void refreshSize() {
        long window = currentWindow();
        if (window < 0L) {
            degrade("windowSize", "no GLFW window handle; deterministic 854x480");
            return;
        }
        try {
            Method m = glfwMethod("glfwGetWindowSize", long.class, int[].class, int[].class);
            int[] w = new int[1];
            int[] h = new int[1];
            m.invoke(null, window, w, h);
            if (w[0] > 0 && h[0] > 0) {
                cachedWidth = w[0];
                cachedHeight = h[0];
            }
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("windowSize", "glfwGetWindowSize bridge failed: " + bridgeFailed);
        }
    }

    /** 标题应用（无宿主仅记账；标题缓存由调用方管理）。 */
    public static void applyTitle(CharSequence title) {
        long window = currentWindow();
        String text = title == null ? "" : title.toString();
        if (window < 0L) {
            degrade("applyTitle", "no GLFW window handle; title recorded only");
            return;
        }
        try {
            Method m = glfwMethod("glfwSetWindowTitle", long.class, CharSequence.class);
            m.invoke(null, window, text);
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("applyTitle", "glfwSetWindowTitle bridge failed: " + bridgeFailed);
        }
    }

    /** 垂直同步间隔（Display.setVSyncEnabled 的 GLFW 语义）。 */
    public static void applySwapInterval(int interval) {
        if (!hostGlfwPresent()) {
            degrade("applySwapInterval", "host carries no GLFW");
            return;
        }
        try {
            Method m = glfwMethod("glfwSwapInterval", int.class);
            m.invoke(null, Integer.valueOf(Math.max(0, interval)));
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("applySwapInterval", "glfwSwapInterval bridge failed: " + bridgeFailed);
        }
    }

    /** 窗口定位（无宿主空转）。 */
    public static void applyWindowPos(int x, int y) {
        long window = currentWindow();
        if (window < 0L) {
            degrade("applyWindowPos", "no GLFW window handle");
            return;
        }
        try {
            Method m = glfwMethod("glfwSetWindowPos", long.class, int.class, int.class);
            m.invoke(null, window, Integer.valueOf(x), Integer.valueOf(y));
            FORWARDED.incrementAndGet();
        } catch (Throwable bridgeFailed) {
            degrade("applyWindowPos", "glfwSetWindowPos bridge failed: " + bridgeFailed);
        }
    }

    // ==================== 内部 ====================

    /** GLFW 类方法解析（调用方统一 catch Throwable 降级，此处不吞细节）。 */
    private static Method glfwMethod(String name, Class<?>... params) throws Exception {
        return Class.forName(GLFW_CLASS).getMethod(name, params);
    }

    private static void degrade(String op, String why) {
        DEGRADED.incrementAndGet();
        if (DEGRADED_OPS.add(op)) {
            NexusLogger.warn("F12-GLFW-DEGRADE " + op + ": " + why
                    + "; window op runs with headless semantics (loop stays alive)");
        }
    }

    public static long forwardedCount() {
        return FORWARDED.get();
    }

    public static long degradedCount() {
        return DEGRADED.get();
    }

    /** 证据摘要。 */
    public static String describe() {
        return "display window adapter backend=" + backendName()
                + " handle=" + (windowHandle >= 0L ? Long.valueOf(windowHandle) : "unknown")
                + " size=" + cachedWidth + "x" + cachedHeight
                + " forwarded=" + FORWARDED.get() + " degraded=" + DEGRADED.get()
                + " (loggedOps=" + DEGRADED_OPS.size() + ")";
    }
}
