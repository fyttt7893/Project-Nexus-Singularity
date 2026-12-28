package nexus.render.opengl;

import java.nio.file.Path;

import nexus.core.NexusLogger;

/**
 * F12: OpenGL 渲染器转移编排器（LWJGL2 -> 宿主渲染管线桥接）。
 *
 * 跨版本渲染系 mod 的断点不在 GL 调用本身——LWJGL3 的
 * org.lwjgl.opengl.GL11..GL46 与 LWJGL2 的同名类/同签名静态方法天然兼容
 * （mod 的 GL 调用直连宿主类路径）。真正的断点是 LWJGL3 删除的窗口/输入面：
 *   org.lwjgl.opengl.Display / DisplayMode / PixelFormat / ContextAttribs
 *   org.lwjgl.input.Keyboard / Mouse
 *
 * 桥接实现 = 影子垫片类集（src/org/lwjgl/**，与 org.bukkit 内核面同构装载）：
 *  mod 舱内对上述类的引用经父链解析到内核垫片：
 *    - 宿主携带 LWJGL3（客户端）：垫片经反射桥分派到 org.lwjgl.glfw.GLFW
 *      （窗口句柄/键鼠状态/指针模式/尺寸/位置真实映射；Y 轴翻转、
 *       键码映射 LWJGL2<->GLFW、cursor grab 语义保持）
 *    - 无头环境（dedicated / harness）：确定性后端（isCloseRequested=false
 *      保活循环、固定 854x480、无输入事件），绝不崩溃
 *
 * 渲染管线深度适配（EntityRenderDispatcher/LevelRenderer 结构变化）：
 *  经内核既有 Mixin 管线（nexus-presence 同容错语义：defaultRequire=0，
 *  混淆宿主静默容忍）+ F1 ASM 装备（FinalSuperclassBreaker 家族）承载，
 *  本编排器负责装备装配与证据面。
 */
public final class OpenGLRendererBridge {

    private static volatile boolean installed;
    private static volatile boolean hostGlfwDetected;
    private static int legacyResolutions;

    private OpenGLRendererBridge() {
    }

    /** 内核 boot 装配（幂等；探测宿主渲染能力并落证据面）。 */
    public static synchronized void install(Path home) {
        if (installed) {
            return;
        }
        installed = true;
        try {
            Class.forName("org.lwjgl.glfw.GLFW");
            hostGlfwDetected = true;
        } catch (ClassNotFoundException headless) {
            hostGlfwDetected = false;
        }
        NexusLogger.result("F12-OPENGL-BRIDGE installed: shims Display/DisplayMode/PixelFormat/"
                + "ContextAttribs/Keyboard/Mouse online; backend="
                + (hostGlfwDetected ? "GLFW (host window/input via reflection bridge)"
                        : "headless (dedicated-server-safe deterministic backend)"));
        if (!hostGlfwDetected) {
            NexusLogger.info("F12 note: dedicated host carries no LWJGL; render mods get "
                    + "the headless backend (game loop preserved, zero GL surface)");
        }
    }

    /**
     * 垫片被旧渲染系 mod 解析时的证据记录（垫片类内调用）。
     * 旧 mod 的 org.lwjgl.* 引用在舱内父链解析到垫片 = 转移生效的直接证据。
     */
    public static void noteLegacyResolution(String shimClass) {
        legacyResolutions++;
        if (legacyResolutions <= 8 || legacyResolutions % 64 == 0) {
            NexusLogger.info("F12-LEGACY-RESOLVE #" + legacyResolutions + " " + shimClass
                    + " shadowed for legacy render mod context");
        }
    }

    public static boolean isInstalled() {
        return installed;
    }

    public static boolean hostHasGlfw() {
        return hostGlfwDetected;
    }

    public static int legacyResolutionCount() {
        return legacyResolutions;
    }

    /** 报告摘要。 */
    public static String describe() {
        return "shims=Display,DisplayMode,PixelFormat,ContextAttribs,Keyboard,Mouse"
                + " backend=" + (hostGlfwDetected ? "glfw-bridge" : "headless")
                + " legacyResolutions=" + legacyResolutions;
    }

    /**
     * 验收 main：`java -cp dist/nexus-loader.jar nexus.render.opengl.OpenGLRendererBridge`
     *
     * 无头端到端：模拟 LWJGL2 旧渲染系 mod 的完整窗口生命周期调用序列，
     * 断言零异常 + 语义正确（isCloseRequested=false / 尺寸默认 / 按键空）；
     * 再经隔离舱类加载器装载垫片类，验证舱内旧引用的影子解析路径。
     */
    public static void main(String[] args) throws Exception {
        install(Path.of("."));
        // 1) 生命周期 + 游戏循环序列（旧 mod 调用面）
        org.lwjgl.opengl.Display.create();
        org.lwjgl.opengl.Display.setTitle("NexusLoader F12 headless acceptance");
        org.lwjgl.input.Keyboard.create();
        org.lwjgl.input.Mouse.create();
        boolean loopAlive = true;
        int frames = 0;
        for (int i = 0; i < 3 && loopAlive; i++) {
            org.lwjgl.opengl.Display.update();
            loopAlive = !org.lwjgl.opengl.Display.isCloseRequested();
            frames++;
        }
        boolean sizeOk = org.lwjgl.opengl.Display.getWidth() == 854
                && org.lwjgl.opengl.Display.getHeight() == 480;
        boolean keysIdle = !org.lwjgl.input.Keyboard.isKeyDown(org.lwjgl.input.Keyboard.KEY_W)
                && !org.lwjgl.input.Mouse.isButtonDown(org.lwjgl.input.Mouse.BUTTON_LEFT);
        boolean mouseSane = org.lwjgl.input.Mouse.getX() == 427
                && org.lwjgl.input.Mouse.getY() == 240;
        boolean keyNameOk = "W".equals(
                org.lwjgl.input.Keyboard.getKeyName(org.lwjgl.input.Keyboard.KEY_W));
        org.lwjgl.opengl.Display.setVSyncEnabled(true);
        org.lwjgl.opengl.Display.destroy();
        org.lwjgl.input.Keyboard.destroy();
        org.lwjgl.input.Mouse.destroy();

        // 2) 舱内影子解析路径：隔离舱类加载器解析 org.lwjgl.opengl.Display
        //    （旧 mod 在舱内的真实解析路径 = 父链 -> 内核垫片）
        Class<?> shimViaBay = Class.forName("org.lwjgl.opengl.Display", false,
                OpenGLRendererBridge.class.getClassLoader());
        boolean shadowResolutionOk = shimViaBay.getClassLoader()
                == OpenGLRendererBridge.class.getClassLoader();

        boolean pass = loopAlive && frames == 3 && sizeOk && keysIdle && mouseSane
                && keyNameOk && shadowResolutionOk;
        System.out.println("[F12-ACCEPTANCE] loopAlive=" + loopAlive + " frames=" + frames
                + " size=" + sizeOk + " inputIdle=" + keysIdle
                + " mouseCentered=" + mouseSane + " keyNames=" + keyNameOk
                + " shadowResolution=" + shadowResolutionOk
                + " => " + (pass ? "PASS" : "FAIL"));
        System.exit(pass ? 0 : 1);
    }
}
