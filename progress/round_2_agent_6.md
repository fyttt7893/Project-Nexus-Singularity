# Round 2 Agent 6 (SA-2.6) — Fabric tiny 数据源接线（Task R2-6 / R1-5 REQUEST #4）

STATUS: DONE

## 现状勘察
- data/mappings/ 已就位 6 个宿主版 tiny：fabric_intermediary_{1.16.5,1.18.2,1.20.4,1.21.1,1.21.6,24w06a}.tiny（后台重拉已完成；未用 evidence 缓存兜底）。
- TinyRemapperIntegration.remapForHost（NexusKernel:690 调用，仅 fabric-like+非 fabric 宿主）：staging 在 ensureBooted —— 定位 `data/mappings/fabric_intermediary_<hostVersion>.tiny`。
- NsmeBridgeFabricMember.tinyMappings(path)：幂等静态缓存 API 已存在（plain/.gz/.jar 自适应）。
- **发现缺陷（关键）**：R1-5 的成员行解析按假想序 `\tFIELD\t<official>\t<desc>\t<intermediary>` 编写；实测全部官方 staged 文件为 tiny v2 短形 `\tf\t<desc>\t<official>\t<intermediary>`（desc 紧随标记符）——旧解析对真实文件成员**零命中**（接线也无法生效）。

## 变更
1. `TinyRemapperIntegration.java`（R2-6 接线）：
   - remapForHost 进入即调 `wireFabricMemberTinyBridge(home)`（先于 hasIntermediary 早退——混合批次非 intermediary mod 的成员残留诊断同样需要桥数据；无 server.jar 依赖）。
   - 幂等：NsmeBridgeFabricMember.tinyMappings 自带 loadedTinySource 判重；宿主无文件跳过 + 每版一行 warn（nsmeTinySkipLoggedHost 防逐 mod 刷屏）。
   - 新增 `stagedFabricTiny(home)` 公开静态（srgChainFor 同构物）：返回已 staged 的官方 tiny Path，供 BridgeContext 构造方使用。
2. `NsmeBridgeFabricMember.java`：
   - **成员行解析修正**为官方 tiny v2 真实格式（短形 f/m + 长形 FIELD/METHOD 兼容；命名空间顺序从 header `tiny\t2\t0\t<ns1>\t<ns2>` 自适应，支持 intermediary-first 文件）；p/v/cmt 行按规范跳过。
   - storeMember：裸名键（intermediary id 类内唯一）+ desc 键 + 反向表（resolveWithin 首探命中）。
   - resolveIntermediaryMember：前置 owner/name 守卫 + 裸 `class_XXXX`（无 net/minecraft/ 前缀）防御形态回退。
   - resolve()：context.tinyMappings 为空时同样消费已接线类级表（R2-6 挂载即生效）。
   - 新增消费辅助：`stagedTinyPath()` / `hasTinyData()` / `resolveDiagnostic(diagnostic)`（NSFE/NSME 原文 → parse + dispatch，tiny 源自动携带；供内核 runProbes 探针重试消费点）。
   - selfTest 兼容冷/热两态（数据已接线时 field_10369 可解析属正确行为）。

## 编译验证
`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a6 <两文件>` → 0 error。
附带 NexusKernel.java 全依赖树编译 → 0 error（接线未破坏调用方）。

## /tmp 自测（R2A6SelfTest，25/25 PASS）
- 手工最小 tiny v2（5 行，与 staged 文件同构短形）：
```
tiny	2	0	official	intermediary
c	dga	net/minecraft/class_2246
	f	Ldfy;	q	field_10369
	m	()V	a	method_10523
	f	Ljava/lang/String;	bb	field_99999
```
- 关键输出：
```
NsmeBridgeFabricMember: tiny loaded test_min.tiny classes=1 members=3
[PASS] obf owner + desc key -> q            （field_10369/Ldfy; → q）
[PASS] desc mismatch -> bare fallback -> q  （desc 形变回退）
[PASS] bare class_ id fallback -> a         （class_2246/method_10523 → a）
[PASS] unknown field id -> null             （未命中回退：保留真实诊断）
[PASS] diagnostic hit hostMember -> q       （NSFE 原文 "Class dga ... 'dfy field_10369'" → q，bridgeId=fabric-member）
[PASS] diagnostic miss bridgeId -> none
NsmeBridgeFabricMember: tiny loaded fabric_intermediary_1.20.4.tiny classes=7774 members=73034
[PASS] real obf owner a/field_40713 -> a / real class_7833/method_46349 -> a
[PASS] selfTest warm (wired data) -> true
RESULT: 25 pass, 0 fail -> ALL PASS
```
（旧解析器对 1.20.4 真实文件 members=0；修正后 73034——缺陷坐实并修复。）

## REQUESTS
1. **SA-2.4（NexusKernel 独占）——runProbes NSFE/NSME 反射重试消费点**（任务原文 "NsmeBridgeFabricMember.resolveFieldName"：该方法实为 NsmeBridgeSrgMember 的 SRG 侧方法且已有 TranslationEngine 加载期回退；Fabric 对应方法是 `resolveIntermediaryMember`，消费点缺失）：
   - 探针失败分支（NexusKernel.runProbes ~L336-367 fabric 分支 / ~L438 forge 批次收尾，与 AUTO-CONTENT-INJECTED 重试块同构）：
     `BridgePlan plan = NsmeBridgeFabricMember.resolveDiagnostic(diagnostic);`
     resolved 时：(a) 诊断增强 `"[NSME-BRIDGE "+plan.bridgeId+" "+plan.hostOwner+"."+plan.hostMemberName+"] " + diagnostic`；(b) 反射重试 `Class.forName(plan.hostOwner.replace('/','.'), true, loader).getDeclaredField(plan.hostMemberName)` + setAccessible——仅对反射型 mod 路径有效；诚实边界：carpet <clinit> 的 getstatic 字节码访问无法以反射重试修复，持久修复是下条。
   - **TranslationEngine（SA-2.4/主代名下）**：NamespaceRemapper.mapFieldName/resolveMethodName 增加与 srgChain 同构的 intermediary 回退：owner 非 net/minecraft/ 且 name 为 field_/method_ 形 → `NsmeBridgeFabricMember.resolveIntermediaryMember(null, owner, name, desc)`（数据 R2-6 已挂载；链 B mojmap 面同理可挂 resolveMojmapMemberOnObf）。
2. **主代（数据面）**：非 staged 宿主版（1.19.2/1.20.1 等）经 wireFabricMemberTinyBridge 每版一行 warn 跳过、桥保持冷态（诊断真实）；如需覆盖，fetch_mappings.py 补拉对应版本（本任务未阻塞）。
3. **事实归档（R2 报告引用）**：R1-5 tinyMappings 成员行假想序与官方 tiny v2 短形不符、真实文件零命中——R2-6 修正并真实文件回归（7774 类/73034 成员/1.20.4）。
