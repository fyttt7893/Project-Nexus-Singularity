package org.lwjgl.opengl;

import nexus.render.opengl.DisplayBridge;
import nexus.runtime.BehaviorProbe;

/**
 * F12: LWJGL2 Display 影子垫片（宿主零修改）。
 *
 * 旧渲染系 mod（OptiFine 1.12 前形态、旧光影 core、RenderDragon 前时代 mod）
 * 直接调用 org.lwjgl.opengl.Display 管理窗口；LWJGL3 宿主（1.13+）已删除该类
 * ——mod 在类解析期即 NoClassDefFoundError。
 *
 * R2-2 起窗口操作统一委托 nexus.render.opengl.DisplayBridge（内核侧窗口
 * 适配面）：
 *  - GLFW 后端（宿主客户端携带 LWJGL3）：句柄缓存/事件/尺寸/标题/垂直同步/
 *    位置经 DisplayBridge 反射转发到 org.lwjgl.glfw.GLFW；
 *  - 无头后端（专用服务端 / headless harness）：DisplayBridge 桩语义——
 *    句柄 -1、isCloseRequested 恒 false（游戏循环保活）、尺寸 854x480，
 *    每操作首次记一次 F12-GLFW-DEGRADE WARN。
 *
 * DisplayMode/PixelFormat/ContextAttribs 形参面保持原状（LWJGL2 兼容）。
 */
public final class Display {

    public static final int MODE_FULLSCREEN = 0;
    public static final int MODE_WINDOWED = 1;

    private static boolean created;
    private static String title = "";
    private static boolean vsync;
    private static boolean resizable = true;
    private static int frameCount;
    private static DisplayMode mode = new DisplayMode(854, 480);

    private Display() {
    }

    // ==================== 内部：DisplayBridge 尺寸缓存同步 ====================

    /** 从 DisplayBridge（真实窗口或 854x480 桩）同步尺寸到本地 DisplayMode 缓存。 */
    private static void refreshCachedMode() {
        int w = DisplayBridge.windowWidth();
        int h = DisplayBridge.windowHeight();
        if (w > 0 && h > 0) {
            mode = new DisplayMode(w, h);
        }
    }

    // ==================== 生命周期 ====================

    public static void create() throws Exception {
        // 统一句柄缓存（首次调用即落 F12-GLFW-DEGRADE 证据行）；
        // 语义决策不真建第二窗口——宿主窗口由 MC 客户端拥有
        long handle = DisplayBridge.currentWindow();
        created = true;
        refreshCachedMode();
        if (handle >= 0L) {
            System.out.println("[F12-Display] created on host GLFW window " + handle
                    + " (" + mode.getWidth() + "x" + mode.getHeight() + ")");
        } else {
            System.out.println("[F12-Display] created (headless backend "
                    + DisplayBridge.HEADLESS_WIDTH + "x" + DisplayBridge.HEADLESS_HEIGHT + ")");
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

    // ==================== 游戏循环（→ DisplayBridge 事件/缓冲面）====================

    public static void update() {
        update(true);
    }

    /** LWJGL2 语义：交换前后缓冲 + 按需轮询事件（均经 DisplayBridge 统一降级面）。 */
    public static void update(boolean processMessages) {
        frameCount++;
        if (processMessages) {
            DisplayBridge.pollEvents();
        }
        DisplayBridge.swapBuffers();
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

    /** 关闭请求（无头后端恒 false = 游戏循环永不主动退出）。 */
    public static boolean isCloseRequested() {
        return DisplayBridge.closeRequested();
    }

    public static boolean isActive() {
        return created;
    }

    public static boolean isVisible() {
        return created;
    }

    public static boolean wasResized() {
        int beforeW = mode.getWidth();
        int beforeH = mode.getHeight();
        refreshCachedMode();
        return beforeW != mode.getWidth() || beforeH != mode.getHeight();
    }

    // ==================== 窗口属性（→ DisplayBridge）====================

    public static void setTitle(String newTitle) {
        title = newTitle == null ? "" : newTitle;
        DisplayBridge.applyTitle(title);
    }

    public static String getTitle() {
        return title;
    }

    public static void setDisplayMode(DisplayMode newMode) {
        if (newMode != null) {
            mode = newMode;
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
        DisplayBridge.applySwapInterval(enable ? 1 : 0);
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
        DisplayBridge.applyWindowPos(x, y);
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
        refreshCachedMode();
        return mode.getWidth();
    }

    public static int getHeight() {
        refreshCachedMode();
        return mode.getHeight();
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
        BehaviorProbe.record("org.lwjgl.opengl.Display.setInitialBackground",
                "setInitialBackground(float,float,float)");
    }
}
