# Round 2 Agent SA-2.2 (R2-2) — LWJGL2 GL 垫片接线（R1-13 桥接成果 → mod 舱可见面）

STATUS: DONE

任务:
- A: 新建 src/org/lwjgl/opengl/GL11/GL13/GL20 垫片（LWJGL2 同签名静态方法面 → nexus.render.opengl 桥；常量从 GLConstants 转发）✅
- B: Display 垫片窗口操作改委托 DisplayBridge（统一句柄缓存 + F12-GLFW-DEGRADE 日志面）✅
- C: javac 全量编译 + /tmp 临时 main 无宿主自检 + F12-ACCEPTANCE 回归 ✅

## 名下改动

| 文件 | 角色 |
|------|------|
| src/org/lwjgl/opengl/GL11.java（新增） | LWJGL2 GL11 垫片：131 方法（R1-13 矩阵 62 + R2-2 扩面 61 + 显示列表族 8→GLListBridge）+ 210 常量；每方法一行委托 GL11Bridge/GLListBridge |
| src/org/lwjgl/opengl/GL13.java（新增） | GL13 垫片：7 方法（多重纹理 6 + 压缩子区 1）+ 41 常量；extends GL11（镜像 LWJGL2 继承链，静态面全量可达） |
| src/org/lwjgl/opengl/GL20.java（新增） | GL20 垫片：49 方法（矩阵 30，含 LWJGL2 名 glUniformMatrix4/uniform1..4(buffer)；扩面 19：矩阵 2/3/4×3、数组 uniform 8、ByteBuffer 名称 3、VertexAttrib 4、VBO 偏移 1）+ 18 常量；extends GL13 |
| src/org/lwjgl/opengl/Display.java（重写） | 窗口操作全委托 DisplayBridge：create(句柄探测)/update(pollEvents+swapBuffers=LWJGL2 语义)/isCloseRequested/getWidth/getHeight/setTitle/setVSyncEnabled/setLocation；DisplayMode/PixelFormat 形参面原状；BehaviorProbe 探针保留 |
| src/nexus/render/opengl/LWJGL2Shim.java（新增） | 垫片标记接口：GLDispatch 宿主解析跳过自家垫片——否则 org.lwjgl.opengl.GL11 兜底候选解析到垫片自身 → 垫片→桥→GLDispatch→垫片 自转发 StackOverflow（本任务关键安全点） |
| src/nexus/render/opengl/GLDispatch.java（改） | host() 增 LWJGL2Shim 跳过守卫 + javadoc；对外 API 零变化 |
| src/nexus/render/opengl/GLConstants.java（改） | +101 常量（166→267）：光照/材质/面/雾/显示列表/裁剪平面/纹理目标/纹理环境/提示/像素存储/点线栅格/多边形偏移与模式/缓冲面/GL_MATRIX_MODE/客户端属性位/GL13 压缩格式/GL20 程序状态 |
| src/nexus/render/opengl/GL11Bridge.java（改） | +61 方法（62→123）：glClearColor/clearDepth/clearStencil/depthRange/cullFace/polygonMode、查询 glIsEnabled/glGetInteger[双名 glGetIntegerv]/glGetFloat[glGetFloatv]、纹理对象 gen/delete/isTexture、texSub/copyTexImage2D/texImage1D/texEnv、glDrawElements(Byte/long)、frustum/glLoadMatrix[glLoadMatrixf]/glMultMatrix[glMultMatrixf]、clipPlane、glLight*/glMaterial*/glFog*、杂项状态 11、readPixels/getTexImage/rasterPos2f/2i/drawPixels、客户端数组补面 10（boolean-unsigned 折叠 + VBO long 偏移） |
| src/nexus/render/opengl/GL13Bridge.java（改） | +glCompressedTexSubImage2D（6→7） |
| src/nexus/render/opengl/GL20Bridge.java（改） | +19 方法（31→50）：glUniformMatrix2/3/4（宿主名 …fv 双名转发）、glUniform1..4(Int/FloatBuffer)（…iv/…fv 双名）、ByteBuffer 名称形态 3、glVertexAttrib1f-4f、VBO 偏移 glVertexAttribPointer |
| src/nexus/render/opengl/GLListBridge.java（改） | +glCallLists/glListBase（按 R2-14 REQUEST：GL11 垫片列表族 6 方法接本桥，另补 2） |
| src/nexus/render/opengl/OpenGLRendererBridge.java（改） | 仅证据面文字：F12-OPENGL-BRIDGE/describe 的 shim 列表加 GL11/GL13/GL20（grep 目标与断言格式不变） |

## 新增方法数统计
- 垫片方法总数: GL11 131 + GL13 7 + GL20 49 = **187**（其中矩阵面 98、扩面 89）
- Bridge 侧新增: GL11Bridge +61 / GL13Bridge +1 / GL20Bridge +19 / GLListBridge +2 = **83**
- Bridge 总数: GL11Bridge 123 / GL13Bridge 7 / GL20Bridge 50 / GLListBridge 8
- 常量: GLConstants 166→267（+101）；垫片重导出 GL11 210 / GL13 41 / GL20 18
- 双名转发（LWJGL3 宿主名优先→LWJGL2 原生名兜底）: glGetIntegerv/glGetFloatv/glLoadMatrixf/glMultMatrixf/glUniformMatrix2..4fv/glUniform1..4iv|fv 共 13 处
- 降级缺省语义（无宿主）: glGetError→GL_NO_ERROR、glGetString→""、glIsEnabled/glIsTexture/glIsList→false、glGenLists/glCreateShader/glCreateProgram→0、glGetShaderi(编译/校验)→GL_TRUE、glGetUniformLocation/glGetAttribLocation→-1、Display 854x480/closeRequested=false

## 编译与自检证据（任务 C）
- 编译: `javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a2 <全量 9 个 org/lwjgl + 9 个 nexus/render/opengl 文件>` → exit 0（仅既有 mixin 处理器 note/warning）
- 无宿主自检（/tmp/r2a2_main/TempGLShimCheck.java，纯 JVM）: 调 5 组典型序列（glClearColor+立即模式 quad、纹理对象+查询、显示列表族、光照/雾/矩阵扩面、GL13 多重纹理、GL20 着色器生命周期、Display 窗口生命周期）→ exit 0，零异常，58 方法一次性 F12-GL-DEGRADE + 8 操作 F12-GLFW-DEGRADE，输出:
```
[R2-2-SHIM-CHECK] query=true list=true shader=true program=true display=true const=true probeNoSelfShadow=true dispatch profiles[GL11=absent GL13=absent GL20=absent] forwarded=0 degraded=62 (loggedMethods=58 silentAfterLog=4) display window adapter backend=headless handle=unknown size=854x480 forwarded=0 degraded=23 (loggedOps=8) => PASS
```
- 合成宿主转发路径（/tmp/f12host LWJGL3 GL11C/GL13C/GL20C）: forwarded=29 degraded=30（合成宿主仅含 R1-13 测试子集，缺签名面明确降级不崩溃；查询/创建类返回宿主真值——垫片默认断言按无宿主语义故 false，属预期差异）→ 零异常、零自转发递归（LWJGL2Shim 守卫生效: probe=GL11C/GL13C/GL20C 而非自家垫片）
- F12 验收回归: `java -cp /tmp/r2a2:lib nexus.render.opengl.OpenGLRendererBridge` → `[F12-GL-MATRIX] forwarded=0 degraded=61` + `[F12-ACCEPTANCE] ... glMatrix=true glConst=true glEvidence=true => PASS`（exit 0）；F12-OPENGL-BRIDGE 行含 GL11/GL13/GL20

## 决策记录
1. glTexImage3D/GL_TEXTURE_3D 未入 GL11 垫片：LWJGL2 中属 GL12 面（真 mod 引用 org.lwjgl.opengl.GL12 会 NCDFE），GL11C 宿主亦无同名——留 GL12 垫片后续项。
2. 垫片继承链 GL20 extends GL13 extends GL11：镜像 LWJGL2 真实继承，旧 mod 经 GL20.glBegin/GL13.GL_QUADS 之类继承引用可用；常量经编译期内联通常不触发，但反射/字节码直接引用面也覆盖。
3. Display.create 不真建第二窗口（R1-13 决策 #3 维持）：句柄探测 + 桩语义 + 统一降级日志。
4. update() 补 swapBuffers 委托：对齐 LWJGL2 "swap + poll" 语义（无头空转 + 一次日志）。

## REQUESTS
1. → 主代理（内核装配）: NexusClassLoader/mod 舱装载需把 src/org/lwjgl/opengl/GL11/GL13/GL20.class 纳入垫片集（与 Display/Keyboard/Mouse 同构），远古渲染 mod 的 GL 静态引用即从 NCDFE 变为"转发或降级"。
2. → SA-2.11（acceptance_v8.sh）: F12 断言可加 grep "R2-2-SHIM-CHECK"或复用既有 "F12-GL-MATRIX"（无宿主 degraded>0 / 合成宿主 forwarded>0 双态均以零异常通过）；亦可 grep "F12-LEGACY-RESOLVE.*org.lwjgl.opengl.GL"。
3. → 后续: GL12/GL14/GL15 垫片（glTexImage3D/glBlendColor/glBlendEquation 等）按同构模式追加即可；GLU（gluPerspective/gluOrtho2D）仍为纯 Java 重建项（R1-13 未桥接项 #4 维持）。
4. → R2-14: GLListBridge 已按其 REQUEST 接线 GL11 垫片列表族并补 glCallLists/glListBase；GLListBridge 本地 GL_COMPILE/GL_COMPILE_AND_EXECUTE 常量保留（GLConstants 已加同名权威源）。
