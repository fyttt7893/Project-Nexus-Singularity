# SA-1.13 Round 1 — F12 OpenGLRendererBridge 无头/软件渲染加固

## STATUS
DONE — 加固完成，编译通过，无头自检 main 实跑 PASS（EXIT=0）。

## CHANGES
文件（仅此一个）：`src/nexus/render/opengl/OpenGLRendererBridge.java`
（注：任务给出的路径 `src/nexus/render/OpenGLRendererBridge.java` 实际位于 `src/nexus/render/opengl/` 包内，按真实路径修改。）

1. **无显示/无 GL 上下文 → 直接返回"降级可用"探测结果（不抛异常、不阻塞）**
   - 新增 `probeCapabilities()`：先探 AWT headless（`java.awt.GraphicsEnvironment.isHeadless`，FQN 免新增 AWT 依赖）、GL11 宿主类（GLDispatch）、GLFW 存在性 + 当前上下文句柄（DisplayBridge.currentWindow，记忆化）；任一缺失即直接构造降级 `Capabilities`，**绝不触达 glGetString**（无上下文的 GL 调用是原生级崩溃面，Java try-catch 兜不住），不创建任何窗口/上下文，天然非阻塞。
2. **llvmpipe/软件渲染识别 → [F12] 日志 + 降级路径（跳过 VBO 扩展强校验）**
   - `isSoftwareRenderer()`：GL_RENDERER 小写含 `llvmpipe` / `software`（另兜 softpipe/swiftshader）→ 打 `[F12] GL-SOFT-RENDERER ... taking degrade path (VBO extension strict validation skipped)` WARN；`Capabilities.vboStrictlyValidated()` 恒 false（VBO 扩展 `GL_ARB_vertex_buffer_object` 仅作参考记录，不作强校验失败）。
3. **探测结果缓存（静态 volatile，一次探测）**
   - `private static volatile Capabilities cachedCapabilities` + 双检锁（`synchronized(OpenGLRendererBridge.class)`），进程内仅 `runCapabilityProbe()` 一次；不可变 `Capabilities` 结果类（headless/context/softwareRenderer/vbo/version/renderer/vendor/extensions + `degradedAvailable()` 恒 true + `describe()`）。
4. **全部 JNI/GL 触点 try-catch Throwable**
   - `install()`：`Class.forName("org.lwjgl.glfw.GLFW")` 由仅 catch ClassNotFoundException 改为 catch Throwable（UnsatisfiedLinkError/NoClassDefFoundError 破损宿主一律按无宿主）；`GLDispatch.probeAndDescribe` / `GLConstants.verifyAgainstHost` / `DisplayBridge.backendName` 各自独立 safe 包装（失败仅丢证据行/返回 -1 哨兵）。
   - `safeGlGetString()`：GL_VERSION/GL_RENDERER/GL_VENDOR/GL_EXTENSIONS 逐触点 catch Throwable → 空串兜底。
   - `describe()`：报告合成整体 catch Throwable。
   - 新增 `[F12] GL-PROBE ...` 证据行（install 与 probe 各一条）；`describe()` 追加 `probe=[...]` 段。
5. **验收 main 增强**：新增 `[F12-GL-PROBE] degradedAvailable=.. cached=..` 证据行；pass 判据追加 `glProbe && probeCached`（探测必须返回降级可用结果且命中缓存）。既有 `F12-OPENGL-BRIDGE` / `[F12-GL-MATRIX]` 门禁字面量与格式保持不变。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_13_classes \
  src/nexus/render/opengl/OpenGLRendererBridge.java
```
结果：**COMPILE-OK**（零错误零警告；产物含 `OpenGLRendererBridge$Capabilities.class`）。

附加验证（无头自检 main，非真实游戏测试）：
```
java -cp "/tmp/sa1_13_classes:lib/*" nexus.render.opengl.OpenGLRendererBridge
[F12-GL-PROBE] degradedAvailable=true cached=true degradedAvailable=true headless=true context=false softwareRenderer=false vbo=skipped version=unknown renderer=unknown vendor=unknown
[F12-ACCEPTANCE] ... glMatrix=true glConst=true glEvidence=true glProbe=true probeCached=true => PASS   (EXIT=0)
```
install 证据：`[F12] GL-PROBE no display/GL context (awtHeadless=true gl11=false glfw=false window=-1) -> degraded-available result (no GL calls issued, nothing blocks)` —— 无头环境零 GL 触达、探测仅执行一次（缓存命中）。

## REQUESTS
- 无阻塞项。备注：任务描述中的源文件路径少了 `opengl/` 包段，已按仓库真实路径 `src/nexus/render/opengl/OpenGLRendererBridge.java` 交付；编译命令同理使用真实路径。
- 建议（可选，后续轮次）：若宿主为带 GL 上下文的软件渲染客户端（如 CI 的 Xvfb+Mesa llvmpipe），可在联调环境验证 `[F12] GL-SOFT-RENDERER` 分支的真实触发（本轮无 GPU/无上下文环境无法覆盖该分支的运行时证据，仅静态保证）。
