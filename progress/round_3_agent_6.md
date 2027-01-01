# Round 3 Agent 6 (SA-3.6) — NsmeBridgeFabricMember 消费点接线（Task R3-6 / R2-6 REQUEST #1 落地）

STATUS: DONE

## 现状勘察
- R2-6 已完成 tiny v2 真实解析 + 接线（NsmeBridgeFabricMember.tinyMappings 幂等挂载 +
  stagedTinyPath/hasTinyData/resolveDiagnostic 消费辅助），宿主版 tiny 6 份在 data/mappings/。
- R2-6 实际暴露的公共 API 为 `resolveIntermediaryMember(hostMappings, ownerInternal,
  intermediaryName, desc)`（任务原文 resolveFieldName/resolveMethodName 是 SRG 侧
  NsmeBridgeSrgMember 的方法——按"以 R2-6 实际暴露的接口为准"采用前者）。
- "Fabric 会话"判定源：TranslationSession.mode = "FABRIC_CHAIN_TINYREMAPPER"
  （newFabricSession，仅 buildLoader 对 !fabricHost 的 fabric-like mod 创建），
  NexusClassLoader.session() 公开可读。
- SA-2.4 的 annotateNsmeSubfamily 在 switch 计数后运行——本任务改动必须叠加而非替换。

## 变更
1. `src/nexus/translate/TranslationEngine.java`（本轮独占）：
   - 新增 `isIntermediaryName(name)`（package-private static）：class_/field_/method_ +
     纯数字、无尾下划线（与 TSRG1 SRG 形 field_256750_/m_137492_ 区分；com.mojang 生态
     mojmap 名不经此门）。
   - `NamespaceRemapper.mapFieldName`：SRG 回退之后、return 之前加 Fabric 回退——
     isIntermediaryName(name) 时调 NsmeBridgeFabricMember.resolveIntermediaryMember
     (hostMappings, owner, name, desc)（owner 为宿主 obf / class_ / net.minecraft.class_
     形态由桥内自适应），未命中原样返回（保留真实 NSFE 诊断）。链序保持
     ProGuard→SRG→Fabric。
   - `mapMethodName` 前置早退条件追加 `!isIntermediaryName(name)`（intermediary 形
     成员名放行到 resolveMethodName）；`resolveMethodName` 在 SRG 之后、recordUnmapped
     之前加同构 Fabric 回退。链序保持 ProGuard→walkHierarchy→SRG→Fabric→recordUnmapped。
2. `src/nexus/core/NexusKernel.java`（本轮独占）：
   - runProbes else 分支（F1 自动补全重试块之后）新增 Fabric 成员反射重试消费点：
     gate = `verdict==ISOLATED_PROBED && !isVerifier && loader!=null &&
     isFabricSession(loader) && 诊断含 NoSuchFieldError/NoSuchMethodError`。
   - 新增 package-private `isFabricSession(loader)`（loader.session().mode 判 FABRIC_
     CHAIN_TINYREMAPPER）与 `nsmeFabricMemberRetry(diagnostic, loader)` +
     `NsmeRetryOutcome{upgraded, diagnostic}`：resolveDiagnostic（parse+dispatch，tiny
     源自动携带）→ BridgePlan.resolved 时 Class.forName(plan.hostOwner, false, loader)
     + getDeclaredField（NSFE 面）/ getDeclaredMethod 名扫描（NSME 面）+ setAccessible。
     成功 → upgraded=true（调用点改判 RECOGNIZED_ISOLATED + "[NSME-BRIDGE <id> owner.member
     retry-verified via reflection] " 前缀诊断、原诊断保留在后）；失败/未解析/异常 →
     upgraded=false + 原诊断不动。全程 try/catch 不扩散。
   - 改判选择 RECOGNIZED_ISOLATED 而非 FUNCTIONAL_VERIFIED（诚实边界：成员级反射定位
     ≠ 整舱功能验证；FUNCTIONAL_VERIFIED 按 CompatVerdict 契约保留给 NEXUS_LOADED+
     功能点核验）。前缀无引号与 "Class "——annotateNsmeSubfamily 对增强后诊断仍按
     原文 parse/classify/计数（叠加不替换，自测验证）。

## 编译验证
`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src
-d /tmp/r3a6 src/nexus/translate/TranslationEngine.java src/nexus/core/NexusKernel.java`
→ 0 error（含全依赖树隐式编译）。
插曲：中途一次编译报 MixinConflictGuard.java:337 removeDecisionByFingerprint 找不到
——R3-10 同轮并发写文件的瞬时态（MixinConflictHandler.java L534 该方法已存在），
非本任务文件、非本任务改动；45s 后重跑同命令即 0 error（自愈，已留档）。

## /tmp 自测（R3A6SelfTest，45/45 PASS，纯 JVM 无真实游戏）
伪场景：宿主 obf 类 dga/dfy 编入测试类路径（dga 含 q/bb/a()，故意缺 zzz）；
/tmp/r3a6/min.tiny 为官方短形 tiny v2（c dga class_2246 + f/m 行，field_10369→q、
method_10523→a、field_99999→bb、field_77777→zzz）；真实 1.20.4 ProGuard 映射
（5684 类/69637 成员）boot 引擎。关键输出：
```
[PASS] mapFieldName(dga, field_10369, Ldfy;) -> q        （carpet NSFE 实证面命中）
[PASS] mapFieldName(dga, field_10369, desc 形变裸名回退) -> q
[PASS] mapFieldName(intermediary owner class_2246 形态) -> q
[PASS] mapFieldName TSRG1 SRG 形不经 Fabric 门 -> field_256750_
[PASS] mapFieldName(Blocks, AIR) ProGuard 命中优先 -> a   （链序保持：mojmap 命中先于 Fabric）
[PASS] mapMethodName(dga, method_10523, ()V) -> a
[PASS] mapMethodName miss 保留原名 -> method_88888
[PASS] recordUnmapped(method miss) 仍记录              （链尾不吞证据）
[PASS] isFabricSession(fabric 会话) = true / noOp/legacy/null = false
[INFO] NSME-FABRIC-RETRY: member dga.q located via bridge fabric-member (tiny-intermediary)
       -> verdict ISOLATED_PROBED -> RECOGNIZED_ISOLATED
[PASS] NSFE field_10369 retry upgraded + 前缀 + 原诊断保留在后
[PASS] 增强后诊断仍可 parse / 分类仍 FABRIC_INTERMEDIARY_MEMBER（annotateNsmeSubfamily 不被破坏）
[PASS] NSME method_10523 retry upgraded（dga.a）
[PASS] unknown field_88888 / owner dzz / ghost member zzz / 非 NSME / null 防御 -> 均 not upgraded + 诊断原样
RESULT: ALL PASS（24 remapper + 21 kernel）
```
未直接驱动 runProbes 私有方法：callsite 门与重试块逻辑一致（编译 + 上述组件级 45 断言覆盖）。

## REQUESTS
1. **SA-3.4/数据面**：chain B（mojmap-on-obf，balm-neoforge fromNamespaceAndPath 实证面）
   的 runProbes 消费点仍缺：resolveDiagnostic 只携带 tiny 源（链 A）；forge 批次收尾路径
   （runProbes forgePending 循环）如需桥接，调用方需构造 BridgeContext(hostMappings 适配
   器, null, stagedTinyPath()) 传入 dispatch。TranslationEngine 侧 chain B
   （resolveMojmapMemberOnObf）的 NamespaceRemapper 回退面同理可挂（本任务按原文只做链 A）。
2. **回测建议**：carpet 槽（field_10369 NSFE 面）本轮后 TranslationEngine 加载期回退应
   使 <clinit> 的 getstatic 真实改名——round harness 重跑观察该槽 verdict 变化
   （ISOLATED_PROBED → NEXUS_LOADED 或 NSFE 消失）；反射重试面只对反射型 mod 路径有效
   （R2-6 已注诚实边界）。
3. **判级说明**：重试成功面现取 RECOGNIZED_ISOLATED；若未来整舱 redefine + 重探针可行，
   可升 FUNCTIONAL_VERIFIED（需整舱真实执行面证据）。
4. 非 staged 宿主版（1.19.2/1.20.1 等）桥保持冷态（R2-6 REQUEST #2 沿袭：fetch_mappings.py
   补拉可覆盖，本任务未阻塞）。
5. R3-10 并发写曾致 MixinConflictGuard 瞬时编译断点（自愈）——事实留档供 R3 报告引用。
