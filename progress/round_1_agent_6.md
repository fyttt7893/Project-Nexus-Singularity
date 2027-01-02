# Round 1 — SA-1.6 ForgeSrgRemapper 运行时映射加固

## STATUS
DONE — 仅改动 `src/nexus/translate/ForgeSrgRemapper.java`（1224 → 1600 行），编译通过，
沙箱自检通过（缺口降级 / 空链安全 / 缓存一致性 / 链式 remap 端到端）。

## CHANGES（全部含中文注释 + [SRG] 结构化日志）

### 1. 链式 remap 补全（核心要求：SRG->mojmap 之后必须再走 mojmap->obf）
- 新增 SA-1.6 链尾段：`activeIRemapper()` / `chainClassViaIRemapper` /
  `chainMethodViaIRemapper` / `chainFieldViaIRemapper`——`NexusIRemapper.active()`
  非 null 时作为 mojmap->obf 第二段的回退数据源（宿主 ProGuard 优先、miss 后接链尾；
  tiny 成员行 desc 为全描述符，方法侧按全 mojmap desc 精确匹配，desc 为 null 时按
  owner+名匹配；未挂载/miss/passthrough 一律返回 null，绝不抛异常）。
- 挂载点（宿主 ProGuard 缺失或未命中处）：
  - `resolveViaMojmapMethod` / `resolveViaMojmapField`（④ mojmap 阶段）——原
    `hostMappingsRef == null` 早退放宽为「ProGuard 与链尾均不可用才退」；
  - `twoStageMethod` / `twoStageField`（R6-6 两段链）——同型放宽 + 双候选 desc
    （宿主 obf 优先 / mod 版 obf 优先）各走一次链尾，ProGuard 优先序保持不变；
  - `resolveRecordAccessor`（⑤ L4 record-accessor 桥）新增 ③ 级链尾；
  - 类链：`buildUncached` 类行在宿主 ProGuard miss 时经链尾补全
    （计数 `chainedViaIRemapper=` 并入 chain built 日志）；
  - `asmRemapper().map`（classMap miss → `mapClassChained`）与
    `mapDescRuntime`（逐 L 名 classMap miss → 链尾）——反射 desc 桥与字节码
    重映射共用同一链式语义。
- 链尾首次命中打 `[SRG] chained remap engaged via NexusIRemapper
  (mojmap->obf fallback): kind=<class|method|field> <detail>`（每 kind 一行去重）。

### 2. 映射表缺口诊断（[SRG] WARN 一行，不抛异常）
- `build()` 前置守卫：tsrg 缺失 → 打一行 `[SRG] WARN mapping table missing: tsrg=...`
  并返回 `EMPTY_CHAIN`（全解析 miss、原名保留、remapClass 恒等，加载不中断）；
  mod/host ProGuard 为 null → 打一行缺口 WARN（键区分 mod/host 侧，同形态去重）
  并以 `EMPTY_PROGUARD` 单例空表降级构建（srg->mojmap 名表照常建立，第二段此后
  由链尾补全；单例保证 ChainKey 身份稳定、降级构建仍命中链缓存）。
- 既有日志加 [SRG] 前缀：`cross-version bridge UNAVAILABLE/armed/build failed`、
  `mapping miss kind=... owner/name/desc`（原文 "ForgeSrgRemapper: SRG ... miss"）。

### 3. 查找路径全缓存（ConcurrentHashMap，含负缓存哨兵）
- `methodResolveCache` / `fieldResolveCache`：resolveMethod/resolveField 拆为
  公开包装 + `*Uncached`，同 (owner,name,desc) 重复调用零重解析；
- `classChainCache` / `descRuntimeCache`（类名链式解析、运行时 desc 桥）；
- `modDescCache` / `descMojmapHostFirstCache` / `descMojmapModFirstCache`
  （desc 翻译原为每次逐字符重建）；
- `ownerCandidatesCache`（owner 候选形态原为每次分配 List；返回列表只读约定）；
- `DESC_TO_HOST_CACHE`（translateDescToHost 静态缓存，构建期 ~10^5 成员行变体键
  预译热路径；key = 宿主表身份戳 + desc）。
- 缓存键含链尾身份戳 `chainStamp()`：NexusIRemapper 后挂载/换实例时键自动分离，
  旧链尾（null）下的负缓存不污染新链尾（自检第 7 项实证：注入 active 后同三元组
  重新解析命中 aT_）。

### 4. 其他加固
- `isSrgMemberName(null)` 防 NPE（红线：任何输入不抛异常；签名与匹配语义不变）。
- 类 javadoc 增补 SA-1.6 段落（背景 = Mekanism NSME 复跑根因之一：SRG 链只到
  mojmap 便停）。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_6_classes \
  src/nexus/translate/ForgeSrgRemapper.java
```
结果：**COMPILE_OK**（仅既存 deprecation note）。
附加验证：
- 直接调用方编译通过：TinyRemapperIntegration / nsme.SrgGapReport /
  nsme.NsmeBridgeSrgMember / ObfuscationReflectionHelper（签名零破坏）。
- 沙箱自检（/tmp，已清理；不触碰 MixinEnvironment、不跑真实游戏）PASS：
  1) tsrg 缺失 → 单行 [SRG] WARN + 空链，resolve* 返回 null 不抛；
  2) hostProguard=MISSING 降级构建成功（srgMethodToMojmap=34298 /
     srgFieldToMojmap=31003 名表完整）；
  3) 无链尾时解析链安全返回 null（[SRG] mapping miss 诊断行）；
  4) resolve/desc 桥重复调用结果一致（缓存）；
  5) 反射注入 active IRemapper 后端到端链式命中：
     TitleScreen → fof（class）、TitleScreen.init()V → aT_（method）。

## REQUESTS
- 无阻塞。建议后续（非本任务文件）：NexusKernel 侧可在 NexusIRemapper.activate()
  之后打一行关联日志，便于 grep 确认「SRG 链尾可用窗口」与 mod 加载时序的关系；
  NsmeBridgeSrgMember.isSrgMemberName 镜像实现可同步加 null 守卫（彼处包私有）。
