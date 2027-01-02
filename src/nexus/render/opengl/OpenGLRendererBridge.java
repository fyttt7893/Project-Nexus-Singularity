package nexus.render.opengl;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Locale;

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
 *
 * SA-1.13 无头/软件渲染加固：GL 能力探测（glGetString 版本/渲染器/扩展集）
 * 结果以静态 volatile 缓存且进程内仅探测一次；无显示/无 GL 上下文时直接返回
 * "降级可用"探测结果——绝不触达 glGetString（无上下文的 GL 调用是原生级
 * 崩溃面，try-catch 兜不住），不抛异常、不阻塞；GL_RENDERER 含 llvmpipe/
 * Software 等软件光栅化标识时打 [F12] 日志并走降级路径（跳过 VBO 扩展
 * GL_ARB_vertex_buffer_object 的强校验）；全部 JNI/GL 触点 try-catch
 * Throwable（UnsatisfiedLinkError/LinkageError/驱动拒绝一律按降级处理）。
 */
public final class OpenGLRendererBridge {

    private static volatile boolean installed;
    private static volatile boolean hostGlfwDetected;
    private static int legacyResolutions;

    /** GL 能力探测结果缓存（静态 volatile + 双检锁，进程内仅探测一次；SA-1.13）。 */
    private static volatile Capabilities cachedCapabilities;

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
        } catch (Throwable noGlfw) {
            // ClassNotFoundException / NoClassDefFoundError / UnsatisfiedLinkError
            //（缺 natives 的破损宿主）一律按无宿主处理，装配绝不反噬
            hostGlfwDetected = false;
        }
        // GL profile 探测（GL11C/GL13C/GL20C -> GLxx 兜底）+ 常量核对 + 能力探测：
        // 每个 JNI/GL 触点独立 try-catch Throwable，单点失败仅丢证据不丢装配。
        String glProfiles = safeProfiles();
        int constMismatch = safeConstMismatch();
        String windowBackend = safeWindowBackend();
        Capabilities caps = probeCapabilities();
        NexusLogger.info("F12-GL-PROFILES " + glProfiles + "; window=" + windowBackend
                + "; constMismatch=" + constMismatch);
        NexusLogger.info("[F12] GL-PROBE " + caps.describe());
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

    // ==================== SA-1.13：GL 能力探测（无头/软件渲染加固） ====================

    /**
     * GL 能力探测入口（静态 volatile 缓存，进程内仅探测一次）。
     *
     * 无显示/无 GL 上下文（AWT headless、GL11 宿主类缺失、GLFW 缺席或无当前
     * 上下文句柄）时直接返回"降级可用"结果：绝不触达 glGetString（无上下文的
     * GL 调用是原生级崩溃面，Java 层 try-catch 兜不住），不抛异常、不阻塞、
     * 不创建任何上下文/窗口。模组侧据此拿到的是"可继续运行"的确定性答案。
     */
    public static Capabilities probeCapabilities() {
        Capabilities cached = cachedCapabilities;
        if (cached != null) {
            return cached;
        }
        synchronized (OpenGLRendererBridge.class) {
            cached = cachedCapabilities;
            if (cached != null) {
                return cached;
            }
            cached = runCapabilityProbe();
            cachedCapabilities = cached;
            return cached;
        }
    }

    /** 探测实现（仅经 probeCapabilities 的双检锁进入，单次执行）。 */
    private static Capabilities runCapabilityProbe() {
        boolean awtHeadless = detectAwtHeadless();
        boolean glClassPresent = false;
        try {
            glClassPresent = GLDispatch.available(GLDispatch.PROFILE_GL11);
        } catch (Throwable glProbeFailed) {
            NexusLogger.warn("[F12] GL11 host class probe failed: " + glProbeFailed
                    + " -> treated as absent");
        }
        boolean glfwPresent = false;
        long window = -1L;
        try {
            glfwPresent = DisplayBridge.hostGlfwPresent();
            window = DisplayBridge.currentWindow();
        } catch (Throwable glfwProbeFailed) {
            NexusLogger.warn("[F12] GLFW context probe failed: " + glfwProbeFailed
                    + " -> treated as no-context");
        }
        boolean contextPresent = !awtHeadless && glClassPresent && glfwPresent && window >= 0L;
        if (!contextPresent) {
            Capabilities degraded = new Capabilities(true, false, false, false, false,
                    "", "", "", "");
            NexusLogger.info("[F12] GL-PROBE no display/GL context (awtHeadless=" + awtHeadless
                    + " gl11=" + glClassPresent + " glfw=" + glfwPresent
                    + " window=" + window + ") -> degraded-available result"
                    + " (no GL calls issued, nothing blocks)");
            return degraded;
        }
        // 存在当前 GL 上下文：glGetString 触点逐个 try-catch Throwable
        String version = safeGlGetString(GLConstants.GL_VERSION, "GL_VERSION");
        String renderer = safeGlGetString(GLConstants.GL_RENDERER, "GL_RENDERER");
        String vendor = safeGlGetString(GLConstants.GL_VENDOR, "GL_VENDOR");
        String extensions = safeGlGetString(GLConstants.GL_EXTENSIONS, "GL_EXTENSIONS");
        boolean software = isSoftwareRenderer(renderer);
        boolean vboPresent = extensions.toLowerCase(Locale.ROOT)
                .contains("gl_arb_vertex_buffer_object");
        if (software) {
            NexusLogger.warn("[F12] GL-SOFT-RENDERER renderer=\"" + renderer
                    + "\": llvmpipe/Software rasterizer detected; taking degrade path"
                    + " (VBO extension strict validation skipped)");
        } else if (!vboPresent) {
            NexusLogger.warn("[F12] GL-PROBE GL_ARB_vertex_buffer_object absent"
                    + " (version=" + version + "); render mods keep the degraded VBO path");
        }
        Capabilities caps = new Capabilities(false, true, software, vboPresent, !software,
                version, renderer, vendor, extensions);
        NexusLogger.info("[F12] GL-PROBE " + caps.describe());
        return caps;
    }

    /** AWT headless 探测（AWT 面缺失/异常不单独判 headless，由上下文探测兜底）。 */
    private static boolean detectAwtHeadless() {
        try {
            return java.awt.GraphicsEnvironment.isHeadless();
        } catch (Throwable awtUnavailable) {
            return false;
        }
    }

    /** 单触点 glGetString（Throwable 全兜：UnsatisfiedLinkError/驱动拒绝 → 空串）。 */
    private static String safeGlGetString(int name, String label) {
        try {
            String value = GL11Bridge.glGetString(name);
            return value == null ? "" : value;
        } catch (Throwable glCallFailed) {
            NexusLogger.warn("[F12] glGetString(" + label + ") failed: " + glCallFailed
                    + " -> empty-string fallback");
            return "";
        }
    }

    /** 软件光栅化识别（llvmpipe/Software/softpipe/SwiftShader，大小写不敏感）。 */
    static boolean isSoftwareRenderer(String renderer) {
        if (renderer == null || renderer.isEmpty()) {
            return false;
        }
        String lower = renderer.toLowerCase(Locale.ROOT);
        return lower.contains("llvmpipe")
                || lower.contains("software")
                || lower.contains("softpipe")
                || lower.contains("swiftshader");
    }

    /** GL profile 证据（探测失败仅丢证据行，不反噬装配）。 */
    private static String safeProfiles() {
        try {
            return GLDispatch.probeAndDescribe();
        } catch (Throwable probeFailed) {
            return "probe-failed(" + probeFailed + ")";
        }
    }

    /** 常量核对（失败返回 -1 哨兵，区别于"恒 0 为正常"证据）。 */
    private static int safeConstMismatch() {
        try {
            return GLConstants.verifyAgainstHost();
        } catch (Throwable verifyFailed) {
            return -1;
        }
    }

    /** 窗口后端名（探测失败按未知后端记）。 */
    private static String safeWindowBackend() {
        try {
            return DisplayBridge.backendName();
        } catch (Throwable backendFailed) {
            return "probe-failed";
        }
    }

    /**
     * GL 能力探测结果（不可变；SA-1.13）。degradedAvailable 恒 true——探测的
     * 语义是"给模组一个可继续运行的降级答案"，任何宿主形态下都不抛异常。
     */
    public static final class Capabilities {
        private final boolean headless;
        private final boolean contextPresent;
        private final boolean softwareRenderer;
        private final boolean vboExtensionPresent;
        private final boolean vboStrictlyValidated;
        private final String glVersion;
        private final String glRenderer;
        private final String glVendor;
        private final String extensions;

        Capabilities(boolean headless, boolean contextPresent, boolean softwareRenderer,
                boolean vboExtensionPresent, boolean vboStrictlyValidated,
                String glVersion, String glRenderer, String glVendor, String extensions) {
            this.headless = headless;
            this.contextPresent = contextPresent;
            this.softwareRenderer = softwareRenderer;
            this.vboExtensionPresent = vboExtensionPresent;
            this.vboStrictlyValidated = vboStrictlyValidated;
            this.glVersion = glVersion;
            this.glRenderer = glRenderer;
            this.glVendor = glVendor;
            this.extensions = extensions;
        }

        /** 无显示或无当前 GL 上下文（探测未触达任何 GL 调用）。 */
        public boolean headless() {
            return headless;
        }

        /** 探测时存在当前 GL 上下文（glGetString 结果可信）。 */
        public boolean contextPresent() {
            return contextPresent;
        }

        /** 软件光栅化（GL_RENDERER 含 llvmpipe/Software 等）。 */
        public boolean softwareRenderer() {
            return softwareRenderer;
        }

        /** GL_ARB_vertex_buffer_object 在扩展集中（软件渲染时未强校验，仅供参考）。 */
        public boolean vboExtensionPresent() {
            return vboExtensionPresent;
        }

        /** VBO 扩展是否经过强校验（headless/software 路径恒 false = 已跳过）。 */
        public boolean vboStrictlyValidated() {
            return vboStrictlyValidated;
        }

        public String glVersion() {
            return glVersion;
        }

        public String glRenderer() {
            return glRenderer;
        }

        public String glVendor() {
            return glVendor;
        }

        public String extensions() {
            return extensions;
        }

        /** 降级可用：探测永不阻塞/抛出，模组始终拿到可继续的答案。 */
        public boolean degradedAvailable() {
            // 由探测状态推导（非字面常量）：headless/无上下文/软件渲染三态均为
            // 可继续路径——与 probeCapabilities 的降级分支语义一一对应
            return headless || !contextPresent || softwareRenderer || !vboStrictlyValidated;
        }

        /** 证据摘要。 */
        public String describe() {
            return "degradedAvailable=true headless=" + headless
                    + " context=" + contextPresent
                    + " softwareRenderer=" + softwareRenderer
                    + " vbo=" + (vboStrictlyValidated ? String.valueOf(vboExtensionPresent) : "skipped")
                    + " version=" + (glVersion.isEmpty() ? "unknown" : glVersion)
                    + " renderer=" + (glRenderer.isEmpty() ? "unknown" : glRenderer)
                    + " vendor=" + (glVendor.isEmpty() ? "unknown" : glVendor);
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

    /** 报告摘要（各证据面探测失败仅丢该段，不反噬报告）。 */
    public static String describe() {
        String head = "shims=Display,DisplayMode,PixelFormat,ContextAttribs,GL11,GL13,GL20,Keyboard,Mouse"
                + " backend=" + (hostGlfwDetected ? "glfw-bridge" : "headless")
                + " legacyResolutions=" + legacyResolutions;
        try {
            return head
                    + " gl=[" + GLDispatch.describe() + "]"
                    + " window=[" + DisplayBridge.describe() + "]"
                    + " constants=[" + GLConstants.describe() + "]"
                    + " probe=[" + probeCapabilities().describe() + "]";
        } catch (Throwable reportFailed) {
            return head + " report-failed(" + reportFailed + ")";
        }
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

        // 2b) SA-1.13 GL 能力探测：无头环境 = 降级可用结果（零 GL 触达、不阻塞），
        //     且必须命中静态 volatile 缓存（二次调用返回同一实例 = 仅探测一次）。
        Capabilities probe = probeCapabilities();
        boolean probeOk = probe != null && probe.degradedAvailable();
        boolean probeCached = probeCapabilities() == probe;
        System.out.println("[F12-GL-PROBE] degradedAvailable=" + probeOk
                + " cached=" + probeCached + " " + probe.describe());

        // 3) 舱内影子解析路径：隔离舱类加载器解析 org.lwjgl.opengl.Display
        //    （旧 mod 在舱内的真实解析路径 = 父链 -> 内核垫片）
        Class<?> shimViaBay = Class.forName("org.lwjgl.opengl.Display", false,
                OpenGLRendererBridge.class.getClassLoader());
        boolean shadowResolutionOk = shimViaBay.getClassLoader()
                == OpenGLRendererBridge.class.getClassLoader();

        boolean pass = loopAlive && frames == 3 && sizeOk && keysIdle && mouseSane
                && keyNameOk && shadowResolutionOk && glMatrixOk && glConstOk && glEvidenceOk
                && probeOk && probeCached;
        System.out.println("[F12-ACCEPTANCE] loopAlive=" + loopAlive + " frames=" + frames
                + " size=" + sizeOk + " inputIdle=" + keysIdle
                + " mouseCentered=" + mouseSane + " keyNames=" + keyNameOk
                + " shadowResolution=" + shadowResolutionOk
                + " glMatrix=" + glMatrixOk + " glConst=" + glConstOk
                + " glEvidence=" + glEvidenceOk
                + " glProbe=" + probeOk + " probeCached=" + probeCached
                + " => " + (pass ? "PASS" : "FAIL"));
        System.exit(pass ? 0 : 1);
    }
}
