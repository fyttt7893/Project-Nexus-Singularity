# Round 1 Agent 13 (SA-1.13 / R1-13) — OpenGLRendererBridge LWJGL 桥接完善

STATUS: DONE

任务:
1. 通读 src/nexus/render/（OpenGLRendererBridge 及相关）✅
2. 行为级完善 GL11/GL13/GL20 固定管线矩阵 + Display→GLFW 适配 + GL_ 常量重导出 ✅
3. 编译验证 ✅（javac exit 0 + 双路径运行验证 PASS）
4. 桥接矩阵/未桥接项（见下）✅

## 名下改动（全部 src/nexus/render/opengl/，未动名下范围外任何文件）

| 文件 | 角色 |
|------|------|
| GLDispatch.java（新增） | 转发引擎：宿主探测（GL11C/GL13C/GL20C→GL11/GL13/GL20 兜底）、MethodHandle 解析+缓存（泛化 (Object[])Object 展开句柄、变长收集/显式数组两形态）、每方法一次性 F12-GL-DEGRADE WARN 降级（无宿主/签名缺失/运行期失败统一吞掉不崩溃）、计数证据 |
| GLConstants.java（新增） | 166 个 GL_ 常量直接转发（Khronos 规范值，LWJGL2/3 一致）+ verifyAgainstHost() 与宿主同名字段逐一核对（mismatch 检出记 WARN） |
| GL11Bridge.java（新增） | 62 个 GL11 固定管线方法桥接 |
| GL13Bridge.java（新增） | 6 个 GL13 多重纹理方法桥接 |
| GL20Bridge.java（新增） | 31 个 GL20 着色器/程序方法桥接 |
| DisplayBridge.java（新增） | Display→GLFW 窗口适配器：仅 org.lwjgl.glfw.GLFW 存在才反射转发（句柄/事件/尺寸/标题/垂直同步/位置），缺席时窗口语义桩化（854x480、closeRequested=false 循环保活）+ 每操作一次 F12-GLFW-DEGRADE |
| OpenGLRendererBridge.java（改） | install() 装配 GL profile 探测 + 常量核对 + DisplayBridge 后端证据（保留 F12-OPENGL-BRIDGE 结果行，grep 目标不破坏）；describe() 三段证据；新增 exerciseFixedPipelineMatrix() 自检；main() 增 GL 矩阵验收段与 [F12-GL-MATRIX] 证据行 |

## 桥接矩阵（方法名 → 转发目标）

统一转发目标：宿主 `org.lwjgl.opengl.GL11C/GL13C/GL20C`（LWJGL3 core 面）→ 缺失回落 `org.lwjgl.opengl.GL11/GL13/GL20`（LWJGL3 兼容面/LWJGL2 原生面，同名同签名）。两链全缺（dedicated/headless）→ 每方法一次 F12-GL-DEGRADE WARN 后 no-op（查询类给存活缺省：glGetError→GL_NO_ERROR、glGetString→""、glCreateShader/glCreateProgram→0、glGetShaderi(状态)→GL_TRUE、glGetUniformLocation/glGetAttribLocation→-1）。

### GL11Bridge（62）→ GL11C/GL11
- 图元定界: glBegin(int), glEnd()
- 顶点流: glVertex2f/2d/2i, glVertex3f/3d/3i, glVertex4f/4d/4i（9 个同名转发）
- 颜色流: glColor3f/3d/3i/3ub, glColor4f/4d/4i/4ub（8）
- 纹理坐标/法线: glTexCoord2f/2d/3f/4f, glNormal3f/3d（6）
- 纹理对象: glBindTexture, glTexImage2D(ByteBuffer), glTexImage2D(IntBuffer), glTexParameteri
- 矩阵栈: glMatrixMode, glLoadIdentity, glPushMatrix, glPopMatrix, glTranslatef, glRotatef, glScalef, glOrtho
- 视口/清屏/开关: glViewport, glClear, glEnable, glDisable
- 伴随状态: glBlendFunc, glShadeModel, glLineWidth, glDepthMask, glDepthFunc, glAlphaFunc, glScissor, glColorMask, glPushAttrib, glPopAttrib, glDrawArrays
- 客户端数组: glEnableClientState, glDisableClientState, glVertexPointer(FloatBuffer/ByteBuffer), glColorPointer(FloatBuffer/ByteBuffer), glNormalPointer, glTexCoordPointer
- 查询: glGetError, glGetString

### GL13Bridge（6）→ GL13C/GL13
glActiveTexture, glClientActiveTexture, glMultiTexCoord2f/3f/4f, glCompressedTexImage2D

### GL20Bridge（31）→ GL20C/GL20
- 着色器: glCreateShader, glShaderSource(CharSequence)/glShaderSource(ByteBuffer)（变长签名自动适配）， glCompileShader, glGetShaderi, glDeleteShader, glGetShaderInfoLog(int,int)/glGetShaderInfoLog(int)
- 程序: glCreateProgram, glAttachShader, glDetachShader, glLinkProgram, glValidateProgram, glGetProgrami, glDeleteProgram, glUseProgram, glGetProgramInfoLog(int,int)/glGetProgramInfoLog(int)
- uniform/attrib: glGetUniformLocation, glGetAttribLocation, glBindAttribLocation, glUniform1i/1f/2f/3f/4f, glUniformMatrix4fv, glEnableVertexAttribArray, glDisableVertexAttribArray, glVertexAttribPointer(FloatBuffer/ByteBuffer)

### 常量（166）→ 直接常量转发
GL_QUADS/GL_TRIANGLES 等 10 图元、GL_MODELVIEW/GL_PROJECTION/GL_TEXTURE、4 清缓冲位、17 属性栈位、6 客户端数组名、20+ 能力位（GL_BLEND/GL_DEPTH_TEST/.../GL_LIGHT0..7）、16 纹理参数值、14 像素格式/类型、11 混合因子、8 比较函数、2 着色模型、GL_ACTIVE_TEXTURE+GL_TEXTURE0..31、GL20 着色器状态 10、错误码/查询目标 13 等。装配时 verifyAgainstHost() 与宿主同名字段核对（mismatch=0 正常）。

### Display → GLFW 适配（DisplayBridge，9 操作）
currentWindow(glfwGetCurrentContext)/pollEvents(glfwPollEvents)/swapBuffers(glfwSwapBuffers)/closeRequested(glfwWindowShouldClose)/windowWidth+windowHeight(glfwGetWindowSize)/applyTitle(glfwSetWindowTitle)/applySwapInterval(glfwSwapInterval)/applyWindowPos(glfwSetWindowPos)——仅 GLFW 类存在转发；缺席=桩语义+每操作一次 F12-GLFW-DEGRADE。

## 未桥接项及原因
1. 显示列表族（glNewList/glEndList/glCallList/glGenLists/glDeleteLists）：任务矩阵外；宿主携带 LWJGL 时 mod 直连宿主同名类解析，仅无头环境受影响。可后续按需扩。
2. glDrawElements/glLoadMatrix/glMultMatrix/glFrustum/glClipPlane/光照族 glLight*/glMaterial/雾族 glFog*、glTexImage1D/3D、glTexSubImage2D：同上（矩阵外的次常用面；固定管线矩阵以任务清单为准全量实现）。
3. Display 窗口创建/全屏切换/glfwCreateWindow 真实转发：**语义决策不转发**——宿主窗口由 MC 客户端拥有，mod 建第二窗口必破坏宿主 → 桩语义（854x480/保活）+日志。
4. GLU（gluPerspective/gluOrtho2D）：LWJGL3 删除 GLU 且无宿主等价类，无转发目标；属后续可做的纯 Java 重建项。
5. 真实 LWJGL3 jar 端到端：沙箱无 LWJGL jar——转发路径以合成宿主类（/tmp/f12host，精确复刻 LWJGL3 GL11C/GL13C/GL20C 签名含 glShaderSource 变长形态）验证；真机验证随双端跑。

## 验证证据
- 编译: `/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a13 <7 个名下文件>` → exit 0（无 error/warning 级问题）
- 无头验收（降级路径）: `java -cp /tmp/r1a13:+lib nexus.render.opengl.OpenGLRendererBridge` → `[F12-ACCEPTANCE] ... glMatrix=true glConst=true glEvidence=true => PASS`（45 方法一次性 F12-GL-DEGRADE 日志、零异常、循环存活）
- 合成宿主转发路径: `java -cp /tmp/f12host:/tmp/r1a13 nexus.render.opengl.F12ForwardDriver` → `[F12-FORWARD] matrix=true forwarding=true constMismatchDetected=true stats=true => PASS`（57 次转发 0 降级；含变长 glShaderSource 收集/显式数组/ByteBuffer 形态与常量 mismatch 检出）
- 门禁: ast_analyzer 对 nexus/render/** 发现 0（全仓 4 个发现均在其他代理在建文件）；gate2 标记扫描名下文件命中 0

## REQUESTS
1. 内核接线（主代理集成项）: mod 舱内 `org.lwjgl.opengl.GL11/GL13/GL20` 解析需垫片或重映射到 `nexus.render.opengl.GL11Bridge/GL13Bridge/GL20Bridge`——src/org/lwjgl/opengl/ 不在本代理名下，无法自建 GL 垫片。建议：内核侧 GL 垫片（或 NexusClassLoader 旧 API 重定向表）把无宿主环境的 GL 调用指到本桥，dedicated 槽位渲染模组即得降级日志而非 NCDFE（F12 混沌槽 FAILED 的根因面）。
2. `src/org/lwjgl/opengl/Display.java` 垫片（他轮名下）可改委托 DisplayBridge 统一句柄缓存/降级日志面（本代理未动非名下文件）。
3. acceptance_v8.sh F12 断言可加 `grep "F12-GL-MATRIX"`（main 现已打印该行，含 forwarded/degraded 计数）。
4. 后续如需扩面（显示列表/glFog/glLight），按 GLDispatch 同构追加桥接方法即可（引擎层无需改动）。
