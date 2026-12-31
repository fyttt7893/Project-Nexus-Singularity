package org.lwjgl.opengl;

import nexus.runtime.BehaviorProbe;

import java.lang.reflect.Method;

/**
 * F12: LWJGL2 Display 影子垫片（宿主零修改）。
 *
 * 旧渲染系 mod（OptiFine 1.12 前形态、旧光影 core、RenderDragon 前时代 mod）
 * 直接调用 org.lwjgl.opengl.Display 管理窗口；LWJGL3 宿主（1.13+）已删除该类
 * ——mod 在类解析期即 NoClassDefFoundError。
 *
 * 桥接策略（nexus.render.opengl.OpenGLRendererBridge 装载本垫片）：
 *  - GLFW 后端（宿主客户端携带 LWJGL3）：窗口/事件经反射分派到
 *    org.lwjgl.glfw.GLFW（编译期零依赖，运行期解析宿主类路径）
 *  - 无头后端（专用服务端 / headless harness）：保持调用方游戏循环存活的
 *    确定性桩——isCloseRequested 恒 false，update 空转，尺寸 854x480
 */
public final class Display {

    public static final int MODE_FULLSCREEN = 0;
    public static final int MODE_WINDOWED = 1;

    private static boolean created;
    private static String title = "";
    private static int width = 854;
    private static int height = 480;
    private static long glfwWindow = -1L;
    private static boolean vsync;
    private static boolean resizable = true;
    private static int frameCount;
    private static DisplayMode mode = new DisplayMode(854, 480);

    private Display() {
    }

    // ==================== GLFW 反射桥 ====================

    private static boolean hostHasGlfw() {
        try {
            Class.forName("org.lwjgl.glfw.GLFW");
            return true;
        } catch (ClassNotFoundException noLwjgl3) {
            return false;
        }
    }

    private static Object glfwCall(String method, Class<?>[] types, Object... args) {
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method m = glfw.getMethod(method, types);
            return m.invoke(null, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void syncWindowHandle() {
        if (glfwWindow >= 0) {
            return;
        }
        Object handle = glfwCall("glfwGetCurrentContext", new Class<?>[0]);
        if (handle instanceof Long) {
            glfwWindow = (Long) handle;
        }
    }

    /** 经 glfwGetWindowSize 同步真实窗口尺寸（两个 int[1] 出参）。 */
    private static void refreshSize() {
        syncWindowHandle();
        if (glfwWindow < 0) {
            return;
        }
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Method m = glfw.getMethod("glfwGetWindowSize", long.class, int[].class, int[].class);
            int[] w = new int[1];
            int[] h = new int[1];
            m.invoke(null, glfwWindow, w, h);
            if (w[0] > 0 && h[0] > 0) {
                width = w[0];
                height = h[0];
                mode = new DisplayMode(width, height);
            }
        } catch (Throwable ignored) {
            // 保持缓存尺寸
        }
    }

    // ==================== 生命周期 ====================

    public static void create() throws Exception {
        syncWindowHandle();
        created = true;
        refreshSize();
        if (hostHasGlfw()) {
            System.out.println("[F12-Display] created on host GLFW window " + glfwWindow
                    + " (" + width + "x" + height + ")");
        } else {
            System.out.println("[F12-Display] created (headless backend 854x480)");
        }
    }

    public static void create(PixelFormat format) throws Exception {
        create();
    }

    public static void create(PixelFormat format, ContextAttribs attribs) throws Exception {
        create();
    }

    public static boolean isCreated() {
        return created;
    }

    public static boolean isCurrent() {
        return created;
    }

    public static void makeCurrent() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.makeCurrent", "makeCurrent()");
    }

    public static void releaseContext() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.releaseContext", "releaseContext()");
    }

    public static void destroy() {
        created = false;
        System.out.println("[F12-Display] destroyed");
    }

    // ==================== 游戏循环 ====================

    public static void update() {
        update(true);
    }

    public static void update(boolean processMessages) {
        frameCount++;
        if (processMessages && hostHasGlfw()) {
            glfwCall("glfwPollEvents", new Class<?>[0]);
        }
    }

    public static void sync(int fps) {
        // LWJGL2 sync 语义：按帧预算睡眠。宿主端 vsync/帧率限制器最终接管。
        if (fps <= 0) {
            return;
        }
        long budget = 1_000_000_000L / fps;
        long start = System.nanoTime();
        long elapsed;
        while ((elapsed = System.nanoTime() - start) < budget) {
            try {
                Thread.sleep(Math.max(1, (budget - elapsed) / 2_000_000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public static boolean isCloseRequested() {
        syncWindowHandle();
        if (glfwWindow >= 0) {
            Object shouldClose = glfwCall("glfwWindowShouldClose",
                    new Class<?>[]{long.class}, glfwWindow);
            return Boolean.TRUE.equals(shouldClose);
        }
        return false; // 无头后端：循环永不主动退出
    }

    public static boolean isActive() {
        return created;
    }

    public static boolean isVisible() {
        return created;
    }

    public static boolean wasResized() {
        int before = width;
        refreshSize();
        return before != width;
    }

    // ==================== 窗口属性 ====================

    public static void setTitle(String newTitle) {
        title = newTitle == null ? "" : newTitle;
        syncWindowHandle();
        if (glfwWindow >= 0) {
            try {
                Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                Method m = glfw.getMethod("glfwSetWindowTitle", long.class, CharSequence.class);
                m.invoke(null, glfwWindow, title);
            } catch (Throwable ignored) {
                // 标题设置失败不影响渲染
            }
        }
    }

    public static String getTitle() {
        return title;
    }

    public static void setDisplayMode(DisplayMode newMode) {
        if (newMode != null) {
            mode = newMode;
            width = newMode.getWidth();
            height = newMode.getHeight();
        }
    }

    public static void setDisplayModeAndFullscreen(DisplayMode newMode) {
        setDisplayMode(newMode);
    }

    public static DisplayMode getDisplayMode() {
        return mode;
    }

    public static DisplayMode[] getAvailableDisplayModes() {
        return new DisplayMode[]{mode};
    }

    public static DisplayMode getDesktopDisplayMode() {
        return new DisplayMode(1920, 1080, 32, 60);
    }

    public static void setFullscreen(boolean fullscreen) {
        BehaviorProbe.record("org.lwjgl.opengl.Display.setFullscreen", "setFullscreen(boolean)");
    }

    public static boolean isFullscreen() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.isFullscreen", "isFullscreen()");
        return false;
    }

    public static void setVSyncEnabled(boolean enable) {
        vsync = enable;
        syncWindowHandle();
        if (glfwWindow >= 0) {
            glfwCall("glfwSwapInterval", new Class<?>[]{int.class}, enable ? 1 : 0);
        }
    }

    public static boolean isVSyncEnabled() {
        return vsync;
    }

    public static void setResizable(boolean resizableFlag) {
        resizable = resizableFlag;
    }

    public static boolean isResizable() {
        return resizable;
    }

    public static void setIcon(java.nio.IntBuffer... icons) {
        BehaviorProbe.record("org.lwjgl.opengl.Display.setIcon", "setIcon(java.nio.IntBuffer[])");
    }

    public static void setLocation(int x, int y) {
        syncWindowHandle();
        if (glfwWindow >= 0) {
            glfwCall("glfwSetWindowPos", new Class<?>[]{long.class, int.class, int.class},
                    glfwWindow, x, y);
        }
    }

    public static int getX() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.getX", "getX()");
        return 0;
    }

    public static int getY() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.getY", "getY()");
        return 0;
    }

    public static int getWidth() {
        refreshSize();
        return width;
    }

    public static int getHeight() {
        refreshSize();
        return height;
    }

    public static java.awt.Canvas getParent() {
        BehaviorProbe.record("org.lwjgl.opengl.Display.getParent", "getParent()");
        return BehaviorProbe.typedDefault(java.awt.Canvas.class);
    }

    public static void setSwapInterval(int interval) {
        setVSyncEnabled(interval > 0);
    }

    public static int getFrameCount() {
        return frameCount;
    }

    public static void setInitialBackground(float r, float g, float b) {
        BehaviorProbe.record("org.lwjgl.opengl.Display.setInitialBackground", "setInitialBackground(float,float,float)");
    }
}
