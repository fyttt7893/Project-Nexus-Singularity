package org.lwjgl.input;

import nexus.runtime.BehaviorProbe;

import java.lang.reflect.Method;

/**
 * F12: LWJGL2 Mouse 影子垫片（宿主零修改）。
 *
 * GLFW 后端：glfwGetMouseButton 直询实现 isButtonDown；指针位置经
 * glfwGetCursorPos 映射（LWJGL2 左下原点 -> GLFW 左上原点翻转）。
 * 无头后端：安全缺省（无按键、位置居中），循环不中断。
 */
public final class Mouse {

    public static final int BUTTON_LEFT = 0;
    public static final int BUTTON_RIGHT = 1;
    public static final int BUTTON_MIDDLE = 2;

    private static boolean created;
    private static boolean grabbed;

    private Mouse() {
    }

    // ==================== 生命周期 ====================

    public static void create() throws Exception {
        created = true;
        System.out.println("[F12-Mouse] created (GLFW reflection bridge / headless)");
    }

    public static void destroy() {
        created = false;
    }

    public static boolean isCreated() {
        return created;
    }

    // ==================== 查询（GLFW 反射桥） ====================

    private static long currentWindow() {
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method m = glfw.getMethod("glfwGetCurrentContext");
            Object handle = m.invoke(null);
            return handle instanceof Long ? (Long) handle : -1L;
        } catch (Throwable t) {
            return -1L;
        }
    }

    /** GLFW 鼠标键状态（GLFW_PRESS=1）直询。 */
    public static boolean isButtonDown(int button) {
        try {
            long window = currentWindow();
            if (window < 0) {
                return false;
            }
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method m = glfw.getMethod("glfwGetMouseButton", long.class, int.class);
            Object state = m.invoke(null, window, button);
            return state instanceof Integer && (Integer) state == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /** X（像素；无头后端居中）。 */
    public static int getX() {
        long window = currentWindow();
        if (window < 0) {
            return 427; // 854/2：无头居中
        }
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method m = glfw.getMethod("glfwGetCursorPos", long.class, double[].class, double[].class);
            double[] x = new double[1];
            double[] y = new double[1];
            m.invoke(null, window, x, y);
            return (int) x[0];
        } catch (Throwable t) {
            return 427;
        }
    }

    /** Y（LWJGL2 左下原点语义：GLFW 顶部 Y 翻转到窗口高度基准）。 */
    public static int getY() {
        long window = currentWindow();
        if (window < 0) {
            return 240; // 480/2：无头居中
        }
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method getPos = glfw.getMethod("glfwGetCursorPos", long.class,
                    double[].class, double[].class);
            double[] x = new double[1];
            double[] y = new double[1];
            getPos.invoke(null, window, x, y);
            Method getSize = glfw.getMethod("glfwGetWindowSize", long.class,
                    int[].class, int[].class);
            int[] w = new int[1];
            int[] h = new int[1];
            getSize.invoke(null, window, w, h);
            return (int) (h[0] - y[0]); // 上下翻转
        } catch (Throwable t) {
            return 240;
        }
    }

    public static int getDX() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDX", "getDX()");
        return 0;
    }

    public static int getDY() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDY", "getDY()");
        return 0;
    }

    public static int getDWheel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDWheel", "getDWheel()");
        return 0;
    }

    public static int getEventX() {
        return getX();
    }

    public static int getEventY() {
        return getY();
    }

    public static int getEventButton() {
        return -1;
    }

    public static boolean getEventButtonState() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventButtonState", "getEventButtonState()");
        return false;
    }

    public static int getEventDWHeel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventDWHeel", "getEventDWHeel()");
        return 0;
    }

    public static long getEventNanoseconds() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventNanoseconds", "getEventNanoseconds()");
        return 0L;
    }

    /** 事件轮询：快照模型下无排队事件。 */
    public static boolean next() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.next", "next()");
        return false;
    }

    public static void setGrabbed(boolean grab) {
        grabbed = grab;
        long window = currentWindow();
        if (window >= 0) {
            try {
                Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                Method m = glfw.getMethod("glfwSetInputMode", long.class, int.class, int.class);
                // GLFW_CURSOR = 0x00033001；DISABLED=0x00033003 / NORMAL=0x00033001
                m.invoke(null, window, 0x00033001, grab ? 0x00033003 : 0x00033001);
            } catch (Throwable ignored) {
                // 指针模式切换失败不影响主循环
            }
        }
    }

    public static boolean isGrabbed() {
        return grabbed;
    }

    public static void setCursorPosition(int x, int y) {
        long window = currentWindow();
        if (window >= 0) {
            try {
                Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                Method m = glfw.getMethod("glfwSetCursorPos", long.class, double.class, double.class);
                m.invoke(null, window, (double) x, (double) y);
            } catch (Throwable ignored) {
                // 位置设置失败不致命
            }
        }
    }

    public static boolean insideWindow() {
        return currentWindow() >= 0;
    }
}
