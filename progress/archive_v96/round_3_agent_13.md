# Round 3 Agent 13 (SA-3.13 / R3-13) — LWJGL 输入桥（Keyboard/Mouse → GLFW/桩）

- STATUS: DONE
- 开始: agent session（本文件首行为 IN_PROGRESS 占位，见 git 外留痕 /tmp 自测输出）

## 现状与模式复用
- R2-2 GLDispatch（src/nexus/render/opengl/GLDispatch.java）：宿主探测（Class.forName
  探测一次记忆化 + LinkageError 按缺失）→ MethodHandle unreflect + asType 泛化
  (Object[])Object 展开句柄按签名缓存 → 无宿主/签名缺失/运行期失败每方法**首次**
  一条 WARN 后静默降级（计数继续）。本任务将该模式移植到输入域。

## 变更（名下文件）
1. **新建 src/nexus/render/input/InputBridge.java**（输入域转发引擎，零 LWJGL 硬依赖）：
   - 宿主探测 org.lwjgl.glfw.GLFW（本仓库全域无 org.lwjgl.glfw 桩类，无 GLDispatch
     那种自家垫片自转发风险；LinkageError 按缺失）；GLFW 常量（PRESS=1、CURSOR=
     0x00033001、DISABLED=0x00033003）内置。
   - MethodHandle 转发：打分制解析 GLFW 静态方法（GLDispatch 同构，去 varargs 分支），
     展开句柄按 op/argc/argTypes 缓存；op→方法名映射（isKeyDown→glfwGetKey、
     cursorPos→glfwGetCursorPos、grabMode→glfwSetInputMode、cursorSet→glfwSetCursorPos 等）。
   - 降级：每 op 一次 F12-INPUT-DEGRADE WARN（marker 同款证据行）；计数器
     forwarded/degraded/degradedOpCount/describe()。
   - Y 翻转：LWJGL2 左下原点 ↔ GLFW 左上原点（cursorYFlipped / applyCursorPosition
     均按窗口高度换算）；glfwGetCurrentContext 返回 0（无上下文）按无窗口处理。
2. **src/org/lwjgl/input/Keyboard.java**（行为级强化）：
   - isKeyDown(int)：键码译 GLFW（保留既有 74 键映射表，逐值核对 GLFW 键码无改动）后
     经 InputBridge 转发；无宿主/无窗口恒 false + 一次性降级；未映射键（Mac/日式）
     恒 false 不臆造。
   - 事件面：next() 恒 false（快照模型，循环首轮退出，无死循环/NPE）；getEventKey
     =KEY_NONE / getEventKeyState=false / getEventCharacter=CHAR_NONE /
     getEventNanoseconds=0 / isRepeatEvent=false；全 getter 补 BehaviorProbe 留痕。
   - 补齐真实 LWJGL2 API 面：KEY_F19=0x71（原表唯一缺失键）、CHAR_NONE=0、
     EVENT_SIZE=18、poll()（泵事件）、areRepeatEventsEnabled()、getNumKeyboardEvents()=0、
     getKeyCount()；其余 130 键码值与真实表 100% 一致（零改动）。
   - 修复两处既有行为 bug：getKeyIndex 单字符快捷算法在 QWERTY 非连续键（W/X/M/1/0）
     上算错键码 → 改键名表精确反查；buildKeyNames 的 F1..F12 连号循环错写
     NUMLOCK/SCROLL 位且漏掉真 F11/F12（0x57/0x58 跳档）→ 修正 + 补 F13..F19 键名。
3. **src/org/lwjgl/input/Mouse.java**（行为级强化）：
   - getX/getY：经 InputBridge 转发 glfwGetCursorPos（Y 按窗口高翻转）；无宿主居中
     427x240 安全缺省（854x480/2，与 DisplayBridge 一致）。
   - isButtonDown：转发 glfwGetMouseButton；降级恒 false。
   - getDX/getDY：快照差分实现（本次查询位置 - 上次查询位置，读后清零，对齐 LWJGL2
     "delta since last call" 语义）；无宿主恒 0。getDWheel 恒 0（无滚轮事件源）。
   - 事件面：next() 恒 false；getEventButton=-1（LWJGL2 语义：事件非按钮引起）、
     getEventButtonState=false、getEventX/Y=位置快照、getEventDX/DY/DWheel=0、
     getEventNanoseconds=0；保留 getEventDWHeel 旧拼写兼容。
   - 补齐真实 LWJGL2 API 面：EVENT_SIZE=22、poll()、getEventDX/getEventDY、
     getButtonName/getButtonIndex（BUTTON0..BUTTON15，真源 initialize() 命名）、
     getButtonCount()=16、hasWheel()、isInsideWindow()（真实方法名）+ 保留
     insideWindow() 旧名兼容。
   - setGrabbed/setCursorPosition 经 InputBridge 下发（Y 翻转）；无宿主空转。
   - BUTTON_LEFT/RIGHT/MIDDLE 注释标明为桩侧兼容别名（真实 LWJGL2 无此常量）。

## 键码来源（任务要求 WebSearch 确证）
- **主源（逐键程序化比对）**: LWJGL 官方仓库 master
  `https://github.com/LWJGL/lwjgl/blob/master/src/java/org/lwjgl/input/Keyboard.java`
  （raw 拉取 /tmp/r3a13_lwjgl2_keyboard.java，131 键常量脚本比对：旧桩 130 键值
  100% 一致，唯一缺失 KEY_F19=0x71 → 本次补齐；无值差异，未臆造改动任何键）。
  Mouse 同源 `.../input/Mouse.java`：EVENT_SIZE=22、按钮名 BUTTON0..BUTTON15
  （initialize()）、isInsideWindow() 方法名、setCursorPosition OpenGL 左下原点坐标语义。
- **辅证**: WebSearch（z-ai web_search）命中 legacy.lwjgl.org/javadoc/org/lwjgl/input/Keyboard.html、
  gist.github.com/Mumfrey/5cfc3b7e14fef91b6fa56470dc05218a（LWJGL Key Table.csv，
  KEY_NONE=0/KEY_ESCAPE=1 起表头一致）、github.com/LWJGL/lwjgl Keyboard.java 索引。

## 编译
`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r3a13 src/org/lwjgl/input/Keyboard.java src/org/lwjgl/input/Mouse.java src/nexus/render/input/InputBridge.java` → exit 0（仅既有 mixin 处理器 note/warning）

## 纯 JVM 自测（/tmp/r3a13_main/TempInputBridgeCheck.java，输出 /tmp/r3a13_selftest_headless.out / .fakehost.out）
- headless（无宿主）：20 轮 Keyboard/Mouse.poll + 事件面 while(next()) + isKeyDown×7键 +
  isButtonDown×5钮 + getX/getY/getDX/getDY + 事件 getter —— 27 断言 ALL PASS，exit 0，
  零崩溃零 NPE；每 op 降级 WARN 恰好 1 次（7 ops: currentWindow/isKeyDown/isButtonDown/
  cursorPos/pollEvents/grabMode/cursorSet），追加 5 轮后仍 7 行（静默降级，degraded=457
  ops=7 silentAfterLog=450）：
```
[R3A13] PASS - 20 rounds: next() false every poll (no event-loop spin, no infinite loop)
[R3A13] PASS - 20 rounds: event/query surface safe defaults hold (no crash, no NPE)
[R3A13] PASS - headless: cursor centered 427x240 (854x480/2)
[R3A13] PASS - headless: exactly one F12-INPUT-DEGRADE WARN per op (7 ops)
[R3A13] PASS - headless: +5 extra rounds keep silent after first log (still 7 lines)
[R3A13] PASS - headless: zero forwards (no GLFW class on classpath)
[R3A13] evidence: input bridge backend=headless forwarded=0 degraded=457 (loggedOps=7 silentAfterLog=450)
[R3A13] ALL PASS (27 checks, mode=headless)
```
- fakehost（/tmp 假宿主 org.lwjgl.glfw.GLFW，签名面=真实 LWJGL3 输入子集）：29 断言
  ALL PASS，exit 0 —— MethodHandle 转发真实生效（KEY_W 按下、button0 按下、光标 X=100
  原值 / Y=480-50=430 翻转、DX 差分=30、setGrabbed→setInputMode(CURSOR,DISABLED)、
  setCursorPosition(10,20)→glfwSetCursorPos(10,460 翻转)、forwarded>0 且零降级）。
- F12 回归（OpenGLRendererBridge main，/tmp/r3a13_f12_regression.out）：exit 0
  `inputIdle=true mouseCentered=true keyNames=true ... => PASS`（Keyboard/Mouse 改动
  未破坏既有验收面）。

## REQUESTS
1. → 宿主侧真机验证持有者（T3-Q/主代理）：客户端宿主带真实 LWJGL3 GLFW 时复核
   InputBridge 转发面（glfwGetKey/glfwGetMouseButton/glfwGetCursorPos/glfwSetInputMode/
   glfwSetCursorPos/glfwPollEvents）——本任务纯 JVM 只能以 /tmp 假宿主覆盖签名级转发，
   native 行为（真实窗口上下文）未触达。
2. → 事件面后续增强方向（非本任务范围）：宿主侧若需真实事件流（非快照），可在
   InputBridge 加 GLFW 回调注册面（glfwSetKeyCallback 等），Keyboard.next()/Mouse.next()
   从回调缓冲队列出队；当前快照模型下事件面恒空是设计语义而非缺陷。
3. → SA-1.x（StubGenerator 名下）：若 org.lwjgl.input.* 桩由离线生成器重生成，模板须
   保留 KEY_F19=0x71、getKeyIndex 全表反查、F11/F12 跳档修正及 InputBridge 委托
   （否则重生成回退本修复，同 R2-5 NetworkRegistry 先例）。
