# Round 1 Agent 10 — R1-10 Mixin 冲突调和与用户接管

STATUS: DONE

## 任务完成情况
1. 通读 MixinConflictGuard.java（714 行，检测矩阵 + safeTransform 防护）；MixinConflictHandler.java 原不存在 → 新建并已接线（Guard.analyze 末尾调用 reconcile，NexusKernel 零改动生效）。
2. 行为级强化全部落地（见改动清单）。
3. 编译验证通过（指定命令 exit=0；下游消费者 NexusKernel/NexusClassLoader/NexusMenu/V4SelfTest/GuiNexusConfig 编译 exit=0）。

## 改动清单

### src/nexus/mixin/MixinConflictHandler.java（新建，~430 行）
- 冲突检测 `detectCollisions()`：同目标类 + 同注入方法签名集合（注册表最强可得键 = 目标方法名，源自 mixin 字节码注解，零 sponge 内部类依赖）；排他织入（overwrite/redirect/modify 家族）跨 mod = 真冲突；仅可链式（@Inject/@Accessor/@Invoker/@WrapOperation）= 共存不仲裁；不透明配置 = 保守类级（method="*"）。与 Guard.scanWeaves 语义对齐（共用 `Guard.isChainableWeave`）。
- 仲裁序：nexus 内建（modId 命名空间 nexus/nexus-*/nexusloader 或配置 nexus.mixins.json/nexus-presence.mixins.json）绝对优先 > sponge priority 高者 > 登记序（稳定排序）；内建前缀可由 `-Dnexus.mixin.builtinPrefixes=` 接管。
- 用户接管 `-Dnexus.mixin.conflict=auto|strict|user`（默认 auto；未知值单次告警回退 auto）：
  - strict → 抛 `MixinConflictException`，消息逐条列出目标类/方法/双方（modId、配置、priority、weaves）+ 接管提示；明细先行落 nexus-loader.log；
  - auto → 保留仲裁序首位，败方 `ConflictResolver.disableMixin` 持久化禁用（幂等：下次 analyze 自动退出当事方）+ 每条一行 RESULT 日志；
  - user → 列出冲突移交 ConflictResolver 交互/菜单/持久化通道，不自动决策。
- 报告面：`describeMap()`（policy/collisions/arbitrations）、`lastCollisions()`、`arbitrations()`。

### src/nexus/mixin/MixinConflictGuard.java（强化，714→~845 行）
- safeTransform 毒化审计（14:10 教训）结论与修复：
  - 审计：旧实现逐次捕获并返回原字节码，本身不直接毒化，但 (a) 毒化会话下每类每次失败都刷整段堆栈 ERROR；(b) TRANSFORM_FAILURES 为无界非线程安全 ArrayList（NexusClassLoader 多线程 define 并发 add 可自爆，反而毒化类装载会话）；(c) 无熔断，反复敲打已毒化 transformer。
  - 修复：逐类单次告警（首因完整堆栈，后续同类静默降级）+ 全局熔断（不同类失败数 ≥ `-Dnexus.mixin.breakerThreshold`（默认 8，<=0 关闭）→ 全部变换原字节码直通 + 单次聚合告警，pipelineDegraded() 暴露）+ 有界线程安全台账（cap 64）。
  - 契约不变：永不抛出、永不返回 null、失败一律返回原字节码。
- analyze() 末尾接线 `MixinConflictHandler.reconcile(conflicts)`。
- 新增：`isChainableWeave`（包内）、`pipelineDegraded()`、`transformFailureCount()`、`transformFailureClassCount()`；describeMap 新增 conflictPolicy/pipelineDegraded/transformFailureClasses/reconciler 键（report 可见）。
- 未触碰任何既有方法签名（NexusMenu/GuiNexusConfig 反射桥/V4SelfTest 兼容性保持）。

## 验证
- 指定 javac 命令 exit=0（仅 gson jar 预存注解警告）。
- 冒烟（fixture-mixina/mixinb + 自建 r110c/r110d/r110n 注解 mixin jar，真实字节码路径）：
  - AUTO：tickServer overwrite(modc,1500) vs redirect(modd,1000) → keep modc、drop modd 持久化（nexus-conflicts.json 落盘核实）✓；幂等复检 ✓
  - STRICT：MixinConflictException 消息含目标+双方+方法+接管提示 ✓
  - USER：仅列出、双方均未被禁用 ✓；未知策略值→单次告警+auto ✓
  - 内建优先：nexus-gui(prio 500) 胜 modc(prio 1500) ✓
  - safeTransform 原字节码直通契约 ✓（V4SelfTest V4-05 同型路径）
- 已知行为（沿既有保守语义，非回归）：方法级仲裁后，剩余不透明共存（如 fixture mixina/mixinb）仍走 Guard→ConflictResolver 目标级保守流，下次启动可能级联仲裁。

## REQUESTS
1. 【SA-1.1｜MixinSupport/NexusMixinService】当前会话执行面缺口：被仲裁禁用的第三方配置只退出冲突矩阵/持久化，其 mixin 在当前会话仍会被 sponge 应用。建议：注册第三方 mixin 配置时（或经 IMixinConfigPlugin.shouldApplyMixin 钩子）咨询 `MixinConflictGuard.isDisabled(modId, configName)` / `MixinConflictHandler.arbitrations()`，败方配置真正跳过织入（内建 PresenceConfigPlugin/TitleScreenConfigPlugin 已有同型先例）。
2. 【ConflictResolver 归属代理】`disableMixin` 硬编码 decidedBy="user-menu"——由调和层调用时希望有 "reconcile-auto" 之类标签以区分来源（一行改动，本代理名下无该文件）。
3. 【NexusKernel 归属代理（可选）】strict 模式异常目前经 agent premain 原样上抛（fail-fast 符合设计）；如需更友好的启动横幅，可在 boot 捕获 MixinConflictHandler.MixinConflictException 单独打印。
4. 【全仓注意】全树编译存在 3 个预存错误（ForgeSrgRemapper.java:365/410 缺方法 translateDescToHost；NsmeBridgeRegistry.java:362 缺类 NsmeBridgeFabricMember）——其他代理领地进行中的中间态，与 mixin 无关，本代理未触碰。
