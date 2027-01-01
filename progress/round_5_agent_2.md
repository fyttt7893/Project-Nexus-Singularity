# Round 5 Agent 2 (SA-5.2 / R5-2) — GLFW 输入事件流验证与收尾

- STATUS: DONE
- 名下文件: src/nexus/render/input/**（InputBridge.java）、src/org/lwjgl/input/**（Keyboard.java / Mouse.java）——本任务零改动，纯验证收尾
- 前置: R4-10 (SA-4.10) 超时移交 — InputBridge+435 行已编译，fakehost 事件序自测未执行

## 任务
1. 通读 InputBridge/Keyboard/Mouse，找出未完成部分并补完
2. fakehost 合成 GLFW 桩自测（3 键 + 2 点击 + 2 移动，断言消费序/字段/差分/丢最旧）
3. headless 100 次 next() 恒 false 零崩溃（R3-13 语义不回退）
4. 编译验证 input 域

## 结论（任务 1：通读 + 找未完成部分）
R4-10 移交代码**三处疑似缺口逐一确证为已完成**，无需补码：
- 回调注册 MethodHandle 形态：Proxy 实现 I 接口（invoke 入队 / default-invoke 走
  InvocationHandler.invokeDefault），优先经官方 GLFWKeyCallback.create(I) 包装、
  无包装类裸代理直传——两路径均实测工作（见 fakehost-A / fakehost-B）。
- 事件结构：Event(type,key,scancode,action,mods,button,x,y,hasPos,nanoTime)
  完整；dispatchInvoke 按 (JIIII)/(JIII)/(JDD) 形态路由正确。
- next() 消费序：Keyboard FIFO + LWJGL2 repeat 默认丢弃；Mouse FIFO 单出队 +
  事件差分基准（lastEventX/Y）刷新正确。

## 断言矩阵（任务 2/3，全部 PASS，exit 0）

### fakehost-A（官方包装类 + Buffer 出参签名面，/tmp/r5a2_fake_a，类路径先于宿主）— 40/40
| 断言 | 结果 |
|---|---|
| P1 backend=glfw；key/mouse 回调注册；每槽恰一次 install | PASS |
| P1 经 GLFWKeyCallback.create(I) 包装注册；address()=0xC0FFEE（Proxy default-invoke 实证） | PASS |
| P2 3 键事件按序：ESC press（CHAR_NONE）/ A+SHIFT press（char='A'）/ A repeat（isRepeatEvent=true, char='a'）；nanos≠0；队列 3→0 | PASS |
| P2 排空后 next()=false、getEventKey=KEY_NONE 安全缺省 | PASS |
| P3 LWJGL2 缺省：repeat 丢弃（press/release 2 事件面） | PASS |
| P4 4 鼠标事件按序：move(100,100)→Y=380 翻转；click-L press@(150,200) Button=0 state Y=280 DX=50 DY=-100；click-R release@(200,50) Button=1 Y=430 DX=50 DY=150；move(300,0) Y=480 DX=100 DY=50 | PASS |
| P5 getDX=30 / getDY=-40（480-40-480，翻转一致）；getDX 读后清零 | PASS |
| P6 灌 600：queued=600、drop 恰 88（=600-512）、队列持 512、F12-INPUT-QUEUE WARN 恰一次、最旧保留事件=#88(KEY_K)、尾事件=#599(KEY_B) | PASS |
| P7 destroy 还原宿主回调（set*Callback(window,null)）、队列清空、惰性重注册后事件流恢复 | PASS |
- evidence: `backend=glfw forwarded=53 degraded=0 (loggedOps=0) events=queued:611 droppedOldest:88 cbKey=on cbMouse=on`（零降级）

### fakehost-B（无包装类 → 裸 Proxy 直传 + 数组出参回退路径）— 9/9
注册面收到裸 Proxy（3.3.x I 接口签名面）；3 键事件 + 点击/移动 Y 翻转（480-30=450）+ 差分（DX=80/DY=-50）全 PASS。evidence: `forwarded=23 degraded=0 queued:5 droppedOldest:0`

### headless 回归（无宿主类路径）— 7/7（R3-13 语义不回退）
100 轮 Keyboard/Mouse next() 恒 false、安全缺省全保持（KEY_NONE/-1/427×240/DX=DY=0）、
队列恒空、queued/dropped/forwarded 全 0、每 op 降级 WARN 恰一次（5 ops）、零崩溃 exit 0。
- evidence: `backend=headless forwarded=0 degraded=1800 (loggedOps=5 silentAfterLog=1795) events=queued:0 droppedOldest:0 cbKey=off cbMouse=off`

## 编译验证（任务 4）
JDK21（/home/z/my-project/tools/jdk21/bin/javac）编译 input 域
（src/nexus/render/input/InputBridge.java + src/org/lwjgl/input/{Keyboard,Mouse}.java，
sourcepath src）：exit 0 零告警。

## 自测产物（/tmp，不入仓库）
- 假宿主: r5a2_fake_a（GLFW + 3 回调 I 接口 + 3 官方包装类，fire* 可注入触发）、r5a2_fake_b（无包装裸代理面）
- 测试: r5a2_main/{R5A2FakeHostTest,R5A2FakeHostBTest,R5A2HeadlessTest}.java
- 输出: r5a2_fakehost_a.out（1142 行）、r5a2_fakehost_b.out、r5a2_headless.out

## REQUESTS
1. → 后续轮次：glfwSetScrollCallback 事件源仍未接（getEventDWheel/getDWheel 恒 0，
   R4-10 已记）——滚轮面需增 EVENT_SCROLL 事件类型与 Mouse 消费。
2. → 宿主侧真机验证持有者：回调流经真实 libffi 闭包（Proxy default address() →
   Callback.create）在带 natives 的 LWJGL3 宿主上复核——fakehost 只覆盖签名级，
   native 闭包分配行为未触达。
3. → 键盘字符面：getEventCharacter 为 US 布局近似；若宿主有 glfwSetCharCallback
   可接字符级事件流以支持非 US 布局（当前 key+mods 推导）。
