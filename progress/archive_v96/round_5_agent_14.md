# Round 5 Agent 14 (SA-5.14) — R5-14: HostBridge 状态自检面 + nexus-verify 环境项复核（R4-13 REQUEST ③ 延伸）

STATUS: DONE

任务:
1. HostBridge 加 `captureDiagnostics()` 六层自检（hooks loader / 静态字段 / server-obf 分片 / DedicatedServerMappings.target / SideDetector / apn.class 资源可见性），/nexus diag 接线。✅
2. R4-13 REQUEST ③ 复核：/nexus-verify 目标类加载链（RCON 命令桥 loader）。✅（结论被**修正**，见下）
3. 纯 JVM 自测（无服务器，六层标注不崩溃）。✅
4. 编译验证。✅（7770 文件全量 javac 通过，与 build.sh 同参）

名下文件（改动）:
- src/nexus/translate/HostBridge.java：新增 `public String captureDiagnostics()` + 六个分层私有方法（每层独立 try-catch，断链只标 BROKEN/unknown 绝不抛出；nexus.mixin/nexus.load 全部走反射——HostBridge 与它们零编译期耦合，隔离舱内跑不通时优雅降级）。
- src/nexus/ui/NexusMenu.java：diagnostics()（/nexus diag 实现）接线 hostBridgeCaptureDiagnostics()——TranslationEngine 未 boot 时降级一行，不抛出。

## 实现要点（六层语义）

- L1 `hooks class/loader`：bridge.self/system/tccl/hostLoader 四加载器并排 + hooks(sys) 副本身份；tccl 与 system 副本不同时打 `SPLIT-RISK`（跨加载器静态态分裂检测——13:09「读到 hooks 类但值为 null」的第一断点）。
- L2 `hooks dedicatedServer`：系统副本 getter 值 + everSawServer + bridge.cached 对账。
- L3 `server-obf shard`：反射读 MixinSupport REGISTERED_CONFIGS/SKIPPED_CONFIGS/TRANSFORM_TARGETS/active/booted（公共状态面 isActive 语义等价；shard 被冲突决策跳过时打 `MIXIN-SKIPPED`）。
- L4 `DS target(version)`：版本源优先级 -Dnexus.baseGameVersion > TranslationEngine.hostVersion() > VersionDetector.detect()，输出 DedicatedServerMappings.target(version)。
- L5 `side detection`：SideDetector.describe() + mixinConfirmed()。
- L6 `apn.class visibility`：`new NexusMixinService().getResourceAsStream("apn.class")`（Mixin PREPARE 目标解析面）+ 版本衍生目标资源另测 + SA-5-1 内层 jar 能力探测（方法名含 "inner" 即 present；未合入标 `unknown (SA-5-1 inner-jar lookup NOT merged)`；NoSuchMethodError 统一 unknown 降级）。

## REQUEST ③ 复核结论（修正 R4-13）

R4-13 REQUEST ③ 原结论「ClassNotFound 为测试环境 verifier 未上加载链所致」**不成立**。round_16 真实日志证据：
- 17:27:56.156 `NEXUS-MOD nexus-verifier.jar -> FUNCTIONAL_VERIFIED`（nexus.verifier.NexusVerifierMod 在自己的隔离 bay 被定义并 verify() 成功——类**确实在加载链上**）；
- 17:28:04.938 RCON `nexus-verify` → `verification invocation failed: java.lang.ClassNotFoundException: nexus.verifier.NexusVerifierMod`。

真实根因（现行代码仍在，非仅测试环境）：NexusKernel.runProbes 的 needsHostCapture 块（src/nexus/core/NexusKernel.java L296-315）对**每一个** isVerifier/fabric-like/forge-like/bukkit-like 工件都执行 `bk.hostBridge().setVerifierLoader(loader)`——verifier 之后继续扫描的 chunky（17:27:56.747）、serverredirect（17:27:57.013）等把 verifierLoader 覆写成**各自 bay**，最后一者胜出；该 bay 从未包含 nexus/verifier/NexusVerifierMod → Class.forName 按名字查错舱 → CNFE。原始语义（scripts/fix_round1_b2.py，Round 1）是 `if (isVerifier)` 才 setVerifierLoader——v4/v5 needsHostCapture 重构时把调用搬出条件外，语义静默漂移。命令注册→分发→宿主输出链路本身正常（该判断保留）。

## 纯 JVM 自测（无服务器；build/r5_14/R5_14_CaptureDiagSelfTest.java，可重跑）

场景 A 裸 HostBridge / B 引擎 boot(1.21.1 真实 server mappings) / C /nexus diag 端到端（NexusMenu.handleCommand("diag")，RCON 同路径）。结果：**全部不崩溃、六层标注齐备**。样例输出（场景 B/C）：

```
== HostBridge capture diagnostics (R5-14) ==
[L1] hooks class/loader:     bridge.self=app@1671425608; system=app@1671425608; tccl=app@1671425608; bridge.hostLoader=app@1671425608; hooks(sys)=644117698 by app@1671425608
[L2] hooks dedicatedServer: static=null; everSawServer=false; bridge.cached=null (hooks copy @644117698)
[L3] server-obf shard:      serverObfShard=NOT-registered; isActive=false; booted=false; registeredConfigs=[]; skippedConfigs=[]; transformTargets=[net.minecraft.client.Minecraft, net.minecraft.server.dedicated.DedicatedServer, nexus.core.Sentinel, net.minecraft.client.gui.screens.TitleScreen]
[L4] DS target(version):    version=1.21.1 (TranslationEngine.hostVersion()); DedicatedServerMappings.target=apn
[L5] side detection:         SideDetector.describe()=[unknown (not probed yet); mixin=null; probes=[...]/[...]]; mixinConfirmed=null
[L6] apn.class visibility:   getResourceAsStream("apn.class")=null (not resolvable via APP/host-fallback/IRemapper chain); inner-jar-lookup=unknown (SA-5-1 inner-jar lookup NOT merged)
```

场景 A/C（无引擎 boot 时 L4 走 VersionDetector：`version=1.13-family ... target=null`——既有检测行为，未改）；/nexus diag 端到端 hostbridge: 段六层标签全部在场（`[C] no-crash: OK; six-layer labels present: true`；R5-14 SELFTEST: ALL OK）。

运行方式：
```
java -cp "build/r5_14/test_classes:build/r5_14/classes:lib/*:resources" R5_14_CaptureDiagSelfTest
```

## 编译验证

/home/z/my-project/tools/jdk21/bin/javac，build.sh 同参（-encoding UTF-8 -nowarn -proc:none，全 lib CP），src 全量 7770 文件编译通过（EXIT=0）。测试载体保留于 build/r5_14/。

## REQUESTS

1. **【真 bug，owner=NexusKernel 属主】verifierLoader 覆写**：src/nexus/core/NexusKernel.java L296-315 的 `setVerifierLoader(loader)` 恢复 Round 1 原始门控 `if (isVerifier)`（或对后续 needsHostCapture 工件不再覆写）。修复后 round_16 型 CNFE 消失，/nexus-verify 将在 verifier 自己的 bay 上解析（已定义类经 URLClassLoader.close() 后仍可访问，见 finally 块 L395-408 语义）。
2. **@SA-5-1**：内层 jar 查找合入 NexusMixinService.getResourceAsStream 后，captureDiagnostics() L6 自动受益（同一方法签名）；若实现为纯方法体内联（不新增含 "inner" 的方法名），L6 的 inner-jar-lookup 探测会持续显示 NOT merged——建议新增的辅助方法名含 "inner"（如 openInnerJarResource），或告知本代理调整探测面。
3. 备忘：standalone 下 VersionDetector.detect() 报 "1.13-family"（无 -Dnexus.baseGameVersion、无真实宿主时既有回退行为）——L4 现按 引擎 hostVersion > VersionDetector 优先级取值，真实宿主不受影响。
