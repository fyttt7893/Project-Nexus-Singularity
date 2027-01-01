# Round 4 Agent 9 (SA-4.9) — R4-9 第三方 mixin 配置统一走 addConfig 门禁（R3-10 REQUESTS 消账）

STATUS: DONE

## 任务（R3-10 REQUESTS 消账面）
1. 全仓 `Mixins.addConfiguration` 调用点收敛：第三方 mod mixin 配置注册统一走 `MixinSupport.addConfig`（MIXIN-SKIP 门禁对第三方生效）。
2. Handler 反射桥换 ConflictResolver 公开 API 直调（R3-2 已公开 removeDecision）。
3. `decidedBy="reconcile-auto"` 标签一致性（disableMixin 3 参重载 vs Handler 仲裁记录）复核 + 自检断言。
4. selfTest 扩展（38→48）+ 纯 JVM 跑 selfTest。
5. 编译验证 mixin 三文件 + 注册收敛点文件。

## 现状分析（执行前）
- **全仓 grep `Mixins.addConfiguration`**：代码调用点**仅 1 处**——`MixinSupport.addConfig`（L280 门禁本体，含 mixin json 于其内）；其余命中全部为注释/design-reference/progress 文档。NexusKernel/ModScanner/EcosystemDetector 无直调注册——第三方路径的真实缺口是**第三方配置此前从不注册**（R3-10 REQUESTS 1 挂起项：仅 Guard.collect 分析面可见，EntrypointInvoker.preloadMixinPlugins 只预载 plugin 类）。
- 第三方配置唯一流入点 = `EntrypointInvoker.preloadMixinPlugins`（遍历 `artifact.mixinConfigs`；调用点处于 mod 探测上下文 TCCL=mod 加载器，NexusMixinService.getResourceAsStream 宿主回退链可见 mod jar 内配置 JSON——这是唯一可真实 PREPARE 的注册时机；NexusKernel boot 期注册会因资源不可见全部失败）。
- Handler.removeDecisionByFingerprint 仍走反射桥（R3-10 REQUESTS 2c）；ConflictResolver.removeDecision(String)（R3-2）已公开可用。
- Handler auto 仲裁败方仍调 2 参 disableMixin → 落盘 decidedBy="user-menu"（R3-10 REQUESTS 2a）；Guard.pruneStaleDisables 双标签识别面已预兼容。
- R3-2 的 resolve() 纯 JVM NPE 已修（本次 selfTest 实证：`[unpersisted: init(Path) not called, in-memory only]`，g0 正常落库无异常路径）。

## 改动清单

### src/nexus/mixin/MixinSupport.java（627 → 681 行）
- 新增 **`registerThirdPartyConfig(String name)`**（public，R4-9 第三方统一注册面）：booted 自守（fabric 宿主委托形态 = boot 未执行 → 打 `MIXIN-TP-SKIP(<config>)` info 后返回，绝不重复注册宿主 fabric-loader 自管配置）；booted → 委托 `addConfig`（唯一注册点：注册前 isRegistrationBlocked 门禁 + MIXIN-SKIP + 两账本）。javadoc 四条契约：统一收敛 / 时序优势（mod 探测晚于 Guard.collect/analyze+reconcile → 门禁同时可见持久化决策与本会话首轮仲裁败方，无内核分片首轮陈旧态缺口）/ 资源可见性（TCCL=mod 加载器）/ fabric 委托自守。
- 新增 `markBootedForSelfTest(boolean)`（包内，自检专用，生产禁调；清场复位）。
- 类注释补 R4-9 段。

### src/nexus/load/EntrypointInvoker.java（1 行接线 + javadoc）
- `preloadMixinPlugins` 循环首行：`nexus.mixin.MixinSupport.registerThirdPartyConfig(configName);`——第三方配置唯一流入点收敛进统一注册面（插件类预载之前先过门禁）。既有 plugin 预载逻辑零变更。

### src/nexus/mixin/MixinConflictHandler.java（954 → 1064 行）
- 新增常量 **`DECIDED_BY_RECONCILE_AUTO = "reconcile-auto"`**（public；javadoc 说明两层标签域：仲裁维度 builtin|priority|order|user vs 持久化来源层 reconcile-auto/user-menu）。
- AUTO 分支败方禁用换 **3 参 `disableMixin(modId, configName, DECIDED_BY_RECONCILE_AUTO)`**（R3-10 REQUESTS 2a 落地；日志格式/2 参菜单通道行为不变）。
- `removeDecisionByFingerprint`：**反射桥退役 → `ConflictResolver.removeDecision(fp)` 直调**（R3-10 REQUESTS 2c 消账；锁面/落盘/RESULT 日志由 ConflictResolver 自持；签名/返回语义不变，Guard 调用面零改动；Throwable 兜底保留）。
- selfTest **38 → 48 断言**：新增 tp0-tp5（not-booted 委托自守不入门禁 / 矩阵已知第三方 auto 败方 MIXIN-SKIP 真跳过 / 败方落盘 / 胜方放行 / 幂等二连 / 矩阵未知持久化键直查阻断——全部经 registerThirdPartyConfig 公开包装）+ rb1-rb4（auto 败方落盘 reconcile-auto / 2 参菜单通道仍 user-menu / Arbitration 记录 drop ↔ 落盘标签交叉一致 / ConflictResolver.removeDecision 直删 reconcile-auto 条目标签保真）；清场扩展（sttpmody/sttpmodz/rb-user enableMixin + boot 标记复位）；报告头改 R4-9。

### src/nexus/mixin/MixinConflictGuard.java（仅类注释 +7 行）
- 类注释第 7 条：R4-9 第三方统一注册面 + reconcile-auto 标签与配置级键识别面兼容说明。代码零变更。

## 收敛点清单（全仓 Mixins.addConfiguration 终态）
| 调用点 | 处置 |
|---|---|
| `MixinSupport.addConfig` L280 | **唯一注册点**（门禁本体，保留） |
| 内核分片（nexus.mixins.json / title / server-obf / presence） | boot() 内经 addConfig（既有，已门禁） |
| 第三方 mod（artifact.mixinConfigs） | **R4-9 新接线**：EntrypointInvoker.preloadMixinPlugins → registerThirdPartyConfig → addConfig（fabric 宿主 booted 自守跳过） |
| NexusKernel / ModScanner / EcosystemDetector / 其他 | grep 实证无直调（元数据/分析面，非注册面） |

## 验证
- **编译**（`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/r4a9 <files>`，与 R3-10 同口径）：mixin 三文件 + EntrypointInvoker **exit=0**；下游消费者 NexusKernel / NexusMenu / GuiNexusConfig / V4SelfTest / NexusClassLoader / ModScanner / EcosystemDetector **exit=0**（新增面纯叠加，既有签名零变更）。
- **selfTest 纯 JVM**（/tmp/R4A9SelfTestMain.java 临时 main，同 JVM 连跑两遍）：**`SELFTEST PASS 48/48` × 2 + `DOUBLE-RUN PASS`**（38 旧 + 10 新 = 48）。
- 新表面实证：MIXIN-TP-SKIP（not-booted 委托自守）/ MIXIN-SKIP(sttpmody|sttpmodz)（第三方败方真跳过）/ MIXIN-RECONCILE(auto) SelfTestHostTP 行 decidedBy=priority / rb 场景标签 reconcile-auto↔user-menu 双通道各自保真 / 非阻断第三方配置真达 Mixins.addConfiguration（纯 JVM 无 boot 时由 addConfig 容错降级 warn——生产路径 booted=true 时属性面已预置，注册面完整）。
- gate_literals / 验收脚本 grep 实证：reconcile|user-menu|MIXIN-SKIP|MIXIN-TP|decidedBy 零命中（日志格式无破坏面）。

## selfTest 输出（`java -cp /tmp/r4a9:lib/* R4A9SelfTestMain`，两轮一致，节选 RESULT + 新增断言）

```
[RESULT] MIXIN-RECONCILE(auto): target=net.st.SelfTestHostTP method=tickServer keep=sttpmodx::sttpmodx.mixins.json [highest priority (1500, registration order)] drop=[sttpmody::sttpmody.mixins.json] decidedBy=priority
[RESULT] MIXIN-SKIP(sttpmody.mixins.json): conflict decision active (MixinConflictGuard.isRegistrationBlocked) — config NOT registered into transformer session; re-enable via menu/GUI then reboot
[INFO]    MIXIN-TP-SKIP(sttp-early.mixins.json): mixin subsystem not booted (fabric-host delegation) — third-party config left to host loader;
[RESULT] MIXIN-SKIP(sttpmodz.mixins.json): conflict decision active (...) — config NOT registered into transformer session; ...
[RESULT] CONFLICT-DECISION-REMOVED: MIXIN_TARGET|mixin:sttpmody.mixins.json|sttpmody (in-memory only)
[RESULT] CONFLICT-RESOLVED(non-interactive-default): MIXIN_TARGET|mixin:net.st.SelfTestHostE|stwinmod,stlivemod -> DISABLE_MIXIN winner=stwinmod [unpersisted: init(Path) not called, in-memory only]
```

```
R4-9 MixinConflictHandler pure-JVM self-test: 48/48 checks passed (policy now=AUTO, sessionLosers=6, cleanup=done)
[PASS] a1..f3, g0-g3, db1-db5, w1-w5（38 项既有，全 PASS，输出同 R3-10 不赘）
[PASS] tp0 not-booted (fabric delegation) NOT routed to gate
[PASS] tp1 matrix-known third-party auto loser MIXIN-SKIP'd
[PASS] tp2 third-party loser persisted via unified surface
[PASS] tp3 third-party winner NOT blocked by gate  (notBlocked=true)
[PASS] tp4 blocked third-party re-registration idempotent  (skippedCount=1)
[PASS] tp5 matrix-unknown persisted-disable blocked via wrapper
[PASS] rb1 auto loser persisted with decidedBy=reconcile-auto  (decidedBy=reconcile-auto)
[PASS] rb2 2-arg disableMixin keeps user-menu label  (decidedBy=user-menu)
[PASS] rb3 arbitration record drop <-> persisted label consistent
[PASS] rb4 direct removeDecision deletes reconcile-auto entry  (decidedBy=reconcile-auto)
[PASS] fp1 removeDecisionByFingerprint removes exact match  (removed=1)
[PASS] fp2 unknown fingerprint no-op (0, no side effect)
[PASS] h1-h3（陈旧目标级决策物理删除，全 PASS）
SELFTEST PASS 48/48
DOUBLE-RUN PASS
```

## REQUESTS
1. 【主代理｜消账确认】R3-10 REQUESTS 1（第三方注册统一走 addConfig）本轮落地（EntrypointInvoker 接线 + registerThirdPartyConfig 公开包装）；R3-10 REQUESTS 2a（reconcile-auto 标签）/2c（removeDecisionByFingerprint 换直调）同步消账，可从遗留清单划销。
2. 【SA-4.1 / SA-4.3（NexusKernel 归属）】NexusKernel 本轮**零改动**（第三方注册接线落在 EntrypointInvoker——资源可见性要求注册点处于 mod 加载器上下文；boot 期注册会因配置 JSON 不在内核类路径而全部降级 warn）。若你方改 NexusKernel mixin/探测序，请保住「探测线程晚于 Guard.collect/analyze + reconcile」次序（门禁可见性依赖）。
3. 【EntrypointInvoker 归属确认】preloadMixinPlugins 我只加了 1 行统一注册调用（第三方配置流入点唯一，无绕行面）；若你方本轮也动该文件请只改注册行以外的区域。
4. 【沿开放（非本轮）】strict 模式 MixinConflictException 启动横幅（R1-10 REQ3 沿 R3-10 REQ3）仍可选；第三方注册面在真实 fabric 宿主（booted=false）仅打 MIXIN-TP-SKIP——宿主侧 mixin 生效性由宿主日志自证（既有 DELEGATED 语义，未变）。
5. 【名下文件声明】src/nexus/mixin/{MixinSupport, MixinConflictHandler, MixinConflictGuard}.java + src/nexus/load/EntrypointInvoker.java（仅注册行 + javadoc）+ 本 progress；未触碰其他文件。
