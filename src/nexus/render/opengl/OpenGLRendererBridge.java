package nexus.render.opengl;

import java.nio.ByteBuffer;
import java.nio.file.Path;

import nexus.core.NexusLogger;

/**
 * F12: OpenGL 渲染器转移编排器（LWJGL2 -> 宿主渲染管线桥接）。
 *
 * 跨版本渲染系 mod 的断点有两层：
 *  1) LWJGL3 保留 org.lwjgl.opengl.GL11..GL46 的同名/同签名静态方法——
 *     宿主有 LWJGL 时 mod 的 GL 调用直连宿主类路径；但 dedicated /
 *     headless harness 宿主零 LWJGL，远古 mod 的 GL 调用面直接崩溃。
 *     → GL11/GL13/GL20Bridge + GLDispatch（本包）：固定管线方法矩阵，
 *     MethodHandle 转发到宿主 GL11C/GL13C/GL20C（GLxx 兜底），无宿主时
 *     每方法一次 F12-GL-DEGRADE 明确降级日志后安全吞掉（行为级，绝不崩溃）。
 *  2) LWJGL3 删除的窗口/输入面：org.lwjgl.opengl.Display / DisplayMode /
 *     PixelFormat / ContextAttribs、org.lwjgl.input.Keyboard / Mouse。
 *     → 影子垫片类集（src/org/lwjgl/**，与 org.bukkit 内核面同构装载，
 *     舱内父链解析）；内核侧统一窗口适配面 DisplayBridge（本包）：
 *     仅当宿主存在 org.lwjgl.glfw.GLFW 才反射转发（句柄/事件/尺寸/
 *     标题/垂直同步），否则窗口语义桩化 + 每操作一次 F12-GLFW-DEGRADE。
 *
 * 常量面：GL_ 系常量 LWJGL2/3 规范值一致——GLConstants 直接常量转发，
 * 装配时与宿主同名字段逐一核对（verifyAgainstHost，恒 0 为正常证据）。
 *
 * 渲染管线深度适配（EntityRenderDispatcher/LevelRenderer 结构变化）：
 *  经内核既有 Mixin 管线 + F1 ASM 装备承载，本编排器负责装备装配与证据面。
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
        // GL profile 探测（GL11C/GL13C/GL20C -> GLxx 兜底）+ 常量核对
        String glProfiles = GLDispatch.probeAndDescribe();
        int constMismatch = GLConstants.verifyAgainstHost();
        String windowBackend = DisplayBridge.backendName();
        NexusLogger.info("F12-GL-PROFILES " + glProfiles + "; window=" + windowBackend
                + "; constMismatch=" + constMismatch);
        NexusLogger.result("F12-OPENGL-BRIDGE installed: shims Display/DisplayMode/PixelFormat/"
                + "ContextAttribs/GL11/GL13/GL20/Keyboard/Mouse online; GL matrix GL11/GL13/GL20 "
                + "dispatch online"
                + " [" + glProfiles + "]; backend="
                + (hostGlfwDetected ? "GLFW (host window/input via reflection bridge)"
                        : "headless (dedicated-server-safe deterministic backend)"));
        if (!hostGlfwDetected) {
            NexusLogger.info("F12 note: dedicated host carries no LWJGL; render mods get "
                    + "the headless backend (game loop preserved, GL/window calls degrade "
                    + "with once-per-method log instead of crashing)");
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
        return "shims=Display,DisplayMode,PixelFormat,ContextAttribs,GL11,GL13,GL20,Keyboard,Mouse"
                + " backend=" + (hostGlfwDetected ? "glfw-bridge" : "headless")
                + " legacyResolutions=" + legacyResolutions
                + " gl=[" + GLDispatch.describe() + "]"
                + " window=[" + DisplayBridge.describe() + "]"
                + " constants=[" + GLConstants.describe() + "]";
    }

    /**
     * F12 验收断言行（acceptance_v8.sh 可直接 grep 的稳定格式，R2-14）：
     * 计数取 GLDispatch 公共转发/降级计数器（列表族等全部桥接方法统一
     * 记账于此）。无宿主环境 degraded>=矩阵覆盖面、forwarded=0；有宿主
     * 环境 forwarded 随帧增长——两种宿主形态下该行都是矩阵存活的直接证据。
     */
    public static String acceptanceLine() {
        return "[F12-GL-MATRIX] forwarded=" + GLDispatch.forwardedCount()
                + " degraded=" + GLDispatch.degradedCount();
    }

    /**
     * 固定管线矩阵自检（装配验收与 main 共用）：
     * 旧渲染系 mod 的典型一帧调用序列跑一遍——转发宿主或降级（无宿主）
     * 均要求零异常 + 语义缺省正确；返回 true = 矩阵存活。
     * R2-14 扩面：并入 Display List 族（GLListBridge——大几何批次路径）。
     */
    static boolean exerciseFixedPipelineMatrix() {
        try {
            // 矩阵与几何流
            GL11Bridge.glMatrixMode(GLConstants.GL_PROJECTION);
            GL11Bridge.glLoadIdentity();
            GL11Bridge.glOrtho(0.0d, 854.0d, 480.0d, 0.0d, -1.0d, 1.0d);
            GL11Bridge.glMatrixMode(GLConstants.GL_MODELVIEW);
            GL11Bridge.glPushMatrix();
            GL11Bridge.glTranslatef(10.0f, 10.0f, 0.0f);
            GL11Bridge.glRotatef(90.0f, 0.0f, 0.0f, 1.0f);
            GL11Bridge.glScalef(2.0f, 2.0f, 2.0f);
            GL11Bridge.glBegin(GLConstants.GL_QUADS);
            GL11Bridge.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
            GL11Bridge.glTexCoord2f(0.0f, 0.0f);
            GL11Bridge.glNormal3f(0.0f, 0.0f, 1.0f);
            GL11Bridge.glVertex3f(0.0f, 0.0f, 0.0f);
            GL11Bridge.glTexCoord2f(1.0f, 1.0f);
            GL11Bridge.glVertex2i(1, 1);
            GL11Bridge.glEnd();
            GL11Bridge.glPopMatrix();
            // 状态与纹理
            GL11Bridge.glEnable(GLConstants.GL_BLEND);
            GL11Bridge.glBlendFunc(GLConstants.GL_SRC_ALPHA,
                    GLConstants.GL_ONE_MINUS_SRC_ALPHA);
            GL11Bridge.glDisable(GLConstants.GL_BLEND);
            GL11Bridge.glBindTexture(GLConstants.GL_TEXTURE_2D, 42);
            GL11Bridge.glTexParameteri(GLConstants.GL_TEXTURE_2D,
                    GLConstants.GL_TEXTURE_MIN_FILTER, GLConstants.GL_LINEAR);
            ByteBuffer oneTexel = ByteBuffer.allocateDirect(4);
            oneTexel.put(new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
            oneTexel.flip();
            GL11Bridge.glTexImage2D(GLConstants.GL_TEXTURE_2D, 0, GLConstants.GL_RGBA,
                    1, 1, 0, GLConstants.GL_RGBA, GLConstants.GL_UNSIGNED_BYTE, oneTexel);
            GL11Bridge.glViewport(0, 0, 854, 480);
            GL11Bridge.glClear(GLConstants.GL_COLOR_BUFFER_BIT
                    | GLConstants.GL_DEPTH_BUFFER_BIT);
            GL11Bridge.glPushAttrib(GLConstants.GL_ENABLE_BIT);
            GL11Bridge.glPopAttrib();
            // Display List 族（R2-14 扩面：录制 → 重放 → 查询 → 释放）
            int displayList = GLListBridge.glGenLists(1);
            GLListBridge.glNewList(displayList, GLListBridge.GL_COMPILE);
            GL11Bridge.glBegin(GLConstants.GL_QUADS);
            GL11Bridge.glVertex2i(0, 0);
            GL11Bridge.glVertex2i(8, 0);
            GL11Bridge.glVertex2i(8, 8);
            GL11Bridge.glVertex2i(0, 8);
            GL11Bridge.glEnd();
            GLListBridge.glEndList();
            GLListBridge.glCallList(displayList);
            GLListBridge.glIsList(displayList);
            GLListBridge.glDeleteLists(displayList, 1);
            int glError = GL11Bridge.glGetError();
            if (glError != GLConstants.GL_NO_ERROR && !GLDispatch.available(GLDispatch.PROFILE_GL11)) {
                return false; // 降级路径必须读作无错误
            }
            // 多重纹理
            GL13Bridge.glActiveTexture(GLConstants.GL_TEXTURE1);
            GL13Bridge.glClientActiveTexture(GLConstants.GL_TEXTURE0);
            GL13Bridge.glMultiTexCoord2f(GLConstants.GL_TEXTURE1, 0.5f, 0.5f);
            // 着色器生命周期
            int shader = GL20Bridge.glCreateShader(GLConstants.GL_FRAGMENT_SHADER);
            GL20Bridge.glShaderSource(shader, "void main() { gl_FragColor = vec4(1.0); }");
            GL20Bridge.glCompileShader(shader);
            boolean compileOk = GL20Bridge.glGetShaderi(shader, GLConstants.GL_COMPILE_STATUS)
                    == GLConstants.GL_TRUE;
            GL20Bridge.glGetShaderInfoLog(shader, 512);
            int program = GL20Bridge.glCreateProgram();
            GL20Bridge.glAttachShader(program, shader);
            GL20Bridge.glLinkProgram(program);
            GL20Bridge.glValidateProgram(program);
            boolean linkOk = GL20Bridge.glGetProgrami(program, GLConstants.GL_LINK_STATUS)
                    == GLConstants.GL_TRUE;
            GL20Bridge.glUseProgram(program);
            int uniform = GL20Bridge.glGetUniformLocation(program, "time");
            GL20Bridge.glUniform1f(uniform, 0.5f);
            int attrib = GL20Bridge.glGetAttribLocation(program, "position");
            if (attrib >= 0) {
                GL20Bridge.glEnableVertexAttribArray(attrib);
                GL20Bridge.glDisableVertexAttribArray(attrib);
            }
            GL20Bridge.glUseProgram(0);
            GL20Bridge.glDeleteProgram(program);
            GL20Bridge.glDeleteShader(shader);
            if (!GLDispatch.available(GLDispatch.PROFILE_GL20) && (!compileOk || !linkOk)) {
                return false; // 降级路径的编译/链接状态缺省必须读作成功（mod 存活）
            }
            return true;
        } catch (Throwable matrixFailure) {
            NexusLogger.error("F12-GL-MATRIX sequence failed", matrixFailure);
            return false;
        }
    }

    /**
     * 验收 main：`java -cp dist/nexus-loader.jar nexus.render.opengl.OpenGLRendererBridge`
     *
     * 无头端到端：模拟 LWJGL2 旧渲染系 mod 的完整窗口生命周期调用序列，
     * 断言零异常 + 语义正确（isCloseRequested=false / 尺寸默认 / 按键空）；
     * 再跑固定管线 GL 矩阵（无头环境 = 降级路径：F12-GL-DEGRADE 一次性
     * 日志 + 存活缺省）；最后经隔离舱类加载器装载垫片类，验证舱内旧引用
     * 的影子解析路径。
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

        // 2) 固定管线 GL 矩阵（无头环境 = 每方法一次降级日志 + 存活缺省）
        boolean glMatrixOk = exerciseFixedPipelineMatrix();
        boolean glConstOk = GLConstants.GL_QUADS == 7
                && GLConstants.GL_TEXTURE_2D == 0x0DE1
                && GLConstants.GL_TEXTURE0 == 0x84C0
                && GLConstants.GL_COMPILE_STATUS == 0x8B81
                && GLConstants.GL_SRC_ALPHA == 0x0302
                && GLConstants.verifyAgainstHost() == 0;
        boolean glEvidenceOk = GLDispatch.degradedMethodCount() >= 20
                || GLDispatch.forwardedCount() > 0L;
        System.out.println("[F12-GL-MATRIX] survived=" + glMatrixOk
                + " constOk=" + glConstOk + " " + GLDispatch.describe());
        System.out.println(acceptanceLine());

        // 3) 舱内影子解析路径：隔离舱类加载器解析 org.lwjgl.opengl.Display
        //    （旧 mod 在舱内的真实解析路径 = 父链 -> 内核垫片）
        Class<?> shimViaBay = Class.forName("org.lwjgl.opengl.Display", false,
                OpenGLRendererBridge.class.getClassLoader());
        boolean shadowResolutionOk = shimViaBay.getClassLoader()
                == OpenGLRendererBridge.class.getClassLoader();

        boolean pass = loopAlive && frames == 3 && sizeOk && keysIdle && mouseSane
                && keyNameOk && shadowResolutionOk && glMatrixOk && glConstOk && glEvidenceOk;
        System.out.println("[F12-ACCEPTANCE] loopAlive=" + loopAlive + " frames=" + frames
                + " size=" + sizeOk + " inputIdle=" + keysIdle
                + " mouseCentered=" + mouseSane + " keyNames=" + keyNameOk
                + " shadowResolution=" + shadowResolutionOk
                + " glMatrix=" + glMatrixOk + " glConst=" + glConstOk
                + " glEvidence=" + glEvidenceOk
                + " => " + (pass ? "PASS" : "FAIL"));
        System.exit(pass ? 0 : 1);
    }
}
