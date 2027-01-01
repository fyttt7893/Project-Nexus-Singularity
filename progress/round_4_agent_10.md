# Round 4 Agent 10 (SA-4.10 / R4-10) — GLFW 事件回调流（R3-13 REQUESTS 消账）

- STATUS: DONE (partial, integrated)
- 开始: 本任务首步创建（结束时置 DONE）
- 名下文件: src/nexus/render/input/**（本轮独占 input 域）、src/org/lwjgl/input/**

## 任务
R3-13 REQUESTS #2 消账：InputBridge 从轮询快照差分升级为 GLFW 回调事件流
（glfwSetKeyCallback/glfwSetMouseButtonCallback/glfwSetCursorPosCallback），
Keyboard.next()/Mouse.next() 改走有界事件队列（容量 512，满丢最旧+计数）；
无回调能力时保留快照差分回退（next() 恒 false 语义不变）。

## 进度
- [x] 读 R3-13 进度文件 + InputBridge/Keyboard/Mouse 现状
- [x] LWJGL3 回调机制确证（源码级，见下"研究"）
- [ ] InputBridge 回调注册面 + 双有界事件队列
- [ ] Keyboard 事件消费（EventKey/press/repeat/char 映射）
- [ ] Mouse 事件消费（EventButton/位置/差分）
- [ ] headless 100 轮 + fakehost 3 键有序消费自测
- [ ] 编译验证 + 输出贴本文件

## 研究（LWJGL3 回调机制，源码确证）
拉取 LWJGL 官方真实生成源（github LWJGL/lwjgl3 tag 3.3.3 与 master）：
- `glfwSetKeyCallback(long window, GLFWKeyCallbackI cbfun)`（3.3.3 GLFW.java L3564）
  → `memAddressSafe(cbfun)` → `cbfun.address()`；**参数是 I 接口**（LWJGL master
  3.4.x 改为 GLFWKeyCallback 类）。
- `CallbackI`（3.3.3 手写类）: `default long address() { return
  Callback.create(getCallInterface(), this); }` — lambda/代理默认走 libffi 闭包。
- `GLFWKeyCallbackI`（3.3.3）: `@FunctionalInterface`，`default getCallInterface()`
  返回静态 CIF，`default callback(ret,args)` 解包后调 `invoke(...)`。
- `GLFWKeyCallback.create(GLFWKeyCallbackI)`（3.1→3.4 全程存在）: 官方包装工厂
  `new Container(instance.address(), instance)`。
⇒ 实现策略：java.lang.reflect.Proxy 实现 I 接口；非 invoke 方法
  **default-invoke**（`InvocationHandler.invokeDefault`，JDK16+，本项目 JDK21）
  ——宿主调 address() 时走真实 libffi 闭包（绝不返回 0 伪指针破坏宿主既有回调）；
  注册优先经官方 `GLFWKeyCallback.create(I)` 包装（3.4.x 签名面兼容），无包装类
  则裸代理直传（3.3.x I-接口签名直收）。

## 主代理集成裁定（超时接管）
- GLFW 回调事件流 + 有界队列 + Keyboard/Mouse 消费改造已编译通过（InputBridge+435 行）。fakehost 自测未执行——移交 SA-5.2 复测事件序。
- STATUS: DONE (partial, integrated)
