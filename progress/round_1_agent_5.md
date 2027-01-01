# Round 1 - Agent 5 (SA-1.5) | Task R1-5: T3-Q NSME Top5 跨命名空间桥接

- STATUS: DONE
- Agent: SA-1.5 (general-purpose)
- Scope: NSME (NoSuchMethodError/NoSuchFieldError) 跨命名空间失败分析与桥接源码产出
- 名下文件: src/nexus/translate/nsme/** (新建)、progress/round_1_agent_5.md
- 纪律: 禁 git / 禁真实游戏 / 禁 build.sh / 不修改 src/nexus/translate/ 既有文件

## 工作日志（时间线）

- 读取数据源：MAIN.md / T3-C.md / T3-N.md / T3-E.md / round_1_agent_1/6.md（R1 邻域边界）、
  CHANGELOG.md v9.5（Round 1/2 修复记录）、results_v8_0 16 轮报告（NSME/NSFE 全量提取）、
  results/dual_end/family_counts.json（T3 时代 80 槽双端）、evidence/rounds_logs（round_01~10，
  v1/v2 时代无 NSME 字面量——该批槽位为早期 ISOLATED/RECOGNIZED 语义，NSME 证据主源是
  results_v8_0 与 dual_end）；test-results/ 不存在。
- 模组样本勘验（javap/unzip 双实证）：Morph-1.12.2、PortalGun-1.12.2/1.10.2 均以
  `invokestatic Logger.createLogger:(Ljava/lang/String;)Lme/ichun/mods/ichunutil/common/core/Logger;`
  于 `<clinit>` 调用（Morph.class/PortalGun.class javap）；SRParasites SRPMain `<clinit>`
  `invokestatic FluidRegistry.enableUniversalBucket:()V`；carpet-1.16.5 语料 jar 实证
  intermediary 成员引用形态 `net/minecraft/class_2246.field_10369`。
- 通读 translate/ 现有类：ForgeSrgRemapper（TSRG1/2 双时代键位、methodGlobalKeys/fieldGlobalKeys
  全局键）、TranslationEngine（NamespaceRemapper V9.5-R2 SRG 回退 + TranslationSession）、
  TinyRemapperIntegration（srgChainFor/remapForgeSrgForHost）、HostBridge、ProguardMappings、
  LegacyApiBridge（桥接风格参照）。

## Top5 NSME/NSFE 跨命名空间失败模式清单

> 槽数口径：v8 语料 = results_v8_0 16 轮（1168 槽）；dual_end = T3 时代 80 槽 5 宿主。
> 修复状态以 CHANGELOG v9.5 Round 1/2 + 当前 src 树双重核实。

### #1 Forge TSRG2 SRG member-id（m_/f_）运行时未翻译 —— 仍开放（最大面）
- 模组/缺失符号（全为真实诊断原文）：
  - Mekanism-1.20.1-10.4.16.80：`NoSuchMethodError: 'java.lang.String x.m_137492_(java.lang.String, vk)'`
    （mod 原始引用 `net.minecraft.Util.m_137492_(String, ResourceLocation)`；触发点
    `MekanismLang.<init>` @ MekanismLang.java:845）NSME 6 槽 + ITE 根因 16 槽
  - balm-forge-1.20.1-7.3.44：`'java.lang.String akr.m_135827_()'`（BalmRuntime.initializeModule:105）13 槽
  - waystones-forge-1.20.1-14.1.21：`'vw vw.m_130070_(java.lang.String)'`（ByteBufCodecs.<clinit>:17）13 槽
  - create-1.20.1-6.0.8：`NoSuchFieldError: Class ctb/clf/cou/CreativeModeTabs does not have member field 'akq/ahf/ajg/vj/ys f_256750_'`（AbstractRegistrate.<init>:181，经 META-INF/jarjar Registrate 内嵌 jar）NSFE 16 槽
- 命名空间对：Forge 1.17~1.20.1 TSRG2 运行时（类=mojmap、成员=m_/f_、desc=mojmap 限定）↔ 宿主 obf 成员。
- 原因链：类名/描述符经 ForgeSrgRemapper 类链已译（Util→x、ResourceLocation→vk），**成员名（SRG id）翻译在
  tiny-remapper 路径被静默丢弃**（owner 类不在其类模型，AsmRemapper.mapMethodName 对未知 owner 返回原名——
  T3-O 回测 0 改写实证）；V9.5-R2 已入加载期全局键回退 + jarjar 内嵌提取，但 T3-Q 仍列
  “NSME 15+NSFE 5+ITE 22 家族（SRG 运行时链路）”未决（NexusKernel:706 srgEra 调用链是否全覆盖待查，
  readSidecarVersion 失败的 jar 不建链）。R1-6 正在 ForgeSrgRemapper 强化（静态侧）。
- 桥接产出：`NsmeBridgeSrgMember.java`（运行期成员名三级解析 + 反射调用/取值兜底，与 R1-6 静态面互补）。

### #2 jei newEventChannel(ahg,...) 跨命名空间签名污染 —— 仍开放（T3-Q 剩余 #1）
- 模组/缺失符号：jei-1.20.1-forge-15.75.0.244 —— `NoSuchMethodError: NetworkRegistry.newEventChannel(ahg,...)`
  （mezzdev CNFE→NPE 根修后暴露的第三层；jei 16 槽 ITE）。
- 命名空间对：mod 侧调用点 desc 内 ResourceLocation 已被重映射为宿主 obf（ahg）↔ 内核桩
  `net.minecraftforge.network.NetworkRegistry.newEventChannel(net.minecraft.resources.ResourceLocation,...)`
  （mojmap 签名，内核链五宿主可见）。
- 原因链：NamespaceRemapper 对 mod 字节码内 `Lnet/minecraft/...;` 引用统一改名（含 descTypeRefs/
  ctorRefs 路径），但调用目标 owner 是桩域（非 net.minecraft 前缀 → 原名保留），desc 与 owner 两套命名空间
  ——混淆视图漏进 forge 桩 winner 签名（MAIN.md：obfuscatedView 过滤在 visitMethodInsn 有，
  ctorRefs/descTypeRefs 路径待查——SA-1.1 领地）。
- 桥接产出：`NsmeBridgeForgeNetwork.java`（Object 容忍签名桥 + obf ResourceLocation 反射读取
  （getNamespace/getPath mojmap 驱动）+ 桩签名修正规格数据）。

### #3 Fabric intermediary 成员名残留于 obf 类 —— 仍开放
- 模组/缺失符号：fabric-carpet-1.20-1.4.112 —— `NoSuchFieldError: Class dga/cws/dac does not have
  member field 'dfy/cwq/daa field_10369'`（CarpetSettings.<clinit>:58；每宿主 obf 名不同）NSFE 10 槽；
  同族：balm-neoforge-1.21.1-21.0.68 —— `'ahg/ajh/vk/yt.fromNamespaceAndPath(java.lang.String, java.lang.String)'`
  （mojmap 成员名未随类翻译，4 obf owner ×3 轮）NSME 12 槽。
- 命名空间对：Fabric intermediary（class_/field_/method_）↔ 宿主 obf 成员（carpet）；
  mojmap 成员 ↔ 宿主 obf 成员（balm-neoforge：NeoForge 生态不进 srgEra 分支，无成员级跨版映射）。
- 原因链：intermediary→official 预重映射对成员名同样被 tiny-remapper 类模型依赖丢弃（与 #1 同根因，
  carpet-1.16.5 语料 jar `class_2246.field_10369` 实证引用形态）；TranslationEngine 引擎自述
  “intermediary→obf 组合未激活”；carpet 走 ISOLATED_PROBED（EntrypointInvoker 反射 invoke）。
- 桥接产出：`NsmeBridgeFabricMember.java`（tiny v2 双向解析 intermediary→official→宿主 obf 成员链，
  + obf desc 反译回 mojmap 的 Proguard 辅链；carpet/balm-neoforge 双覆盖）。

### #4 mod 第三方库 API 面缺失（ichunutil 静态工厂）—— 已修复（v9.5 R1，本任务复核）
- 模组/缺失符号：Morph-1.12.2-7.2.1 / PortalGun-1.12.2-7.1.0 / PortalGun-1.10.2-6.0.1-fix-1 ——
  `me.ichun.mods.ichunutil.common.core.Logger.createLogger:(Ljava/lang/String;)Lme/ichun/mods/ichunutil/common/core/Logger;`
  invokestatic（Morph.class/PortalGun.class javap 本轮再实证）→ NSME ×15（dual_end 五宿主）。
- 命名空间对：ichunutil 1.7/1.8 mod-lib（Forge 1.10~1.12 SRG 时代）↔ nexus 桩域。
- 原因链：StubGenerator RefVisitor.visitMethodInsn 不记 INVOKESTATIC → 桩只生成实例方法（error/info/warn）
  + existsInSrc skip 阻止桩刷新（T3-C F3 双根因）。
- 现状：src/me/ichun/.../Logger.java:10 已有 `public static Logger createLogger(String)`（本轮 Read 复核）；
  次级面 ConfigHandler.registerConfig/UpdateChecker.registerMod 桩已齐（复核 OK）。
  Morph-1.16.5 ICCE（IOUtil.extractFiles 静态性）属 ICCE 家族非 NSME，不在本清单展开。

### #5 Bukkit 插件 API 面 NSME（调度器/ItemMeta 家族）—— 首例已修复（v9.5 R1），家族仍开放
- 模组/缺失符号：LuckPerms-Bukkit-5.5.95 —— `NoSuchMethodError: 'int org.bukkit.scheduler.
  BukkitScheduler.scheduleSyncDelayedTask(org.bukkit.plugin.Plugin, java.lang.Runnable)'`
  （BukkitSchedulerAdapter.lambda:40）NSME ×16（v8 全 16 轮复现）。
- 命名空间对：Bukkit 插件 API（Paper/Spigot 全限定语义）↔ nexus Bukkit API 桩域（内核链）。
- 原因链：语料引用面未覆盖该方法（v8 时代桩缺失）。
- 现状：src/org/bukkit/scheduler/BukkitScheduler.java:13 已有双重载（本轮 Read 复核）；
  T3-E 审查发现的 ItemMeta.setLore/getLore、ItemStack.clone 家族 NSME 面由 T3-E 行为化承接
  （同名 NoSuchMethodError 面，桩语义层），本清单记录为家族级风险。

## 桥接源码（新建，全部在名下包）

1. `src/nexus/translate/nsme/NsmeBridgeRegistry.java` —— 通用：NSME/NSFE 诊断原文解析（两种真实
   JVM 消息格式）→ MissingSymbol(owner/name/desc/isField) → 命名空间分类（SRG/intermediary/
   mojmap-on-obf/桩域）→ 内建桥分发（Top #1/#2/#3 对应桥）。
2. `src/nexus/translate/nsme/NsmeBridgeSrgMember.java` —— #1：SRG m_/f_ 三级键解析（全局键直查 →
   runtime obf desc 反译 mojmap 再查 → owner 局部键 → args-only 容差线性扫描）+ 宿主反射定位与调用。
3. `src/nexus/translate/nsme/NsmeBridgeFabricMember.java` —— #3：tiny v2 解析（zip/plain 自适应、
   头行命名空间序自适应）intermediary→official → 宿主 Proguard 成员链 + obf owner 反译辅助。
4. `src/nexus/translate/nsme/NsmeBridgeForgeNetwork.java` —— #2：newEventChannel Object 容忍桥 +
   obf ResourceLocation namespace/path mojmap 驱动反射读取 + 桩签名修正规格。

## 改动清单（全部名下文件，未动他人领地）

新建 4 文件（src/nexus/translate/nsme/，共 13 编译产物类）：
| 文件 | 覆盖 Top5 项 | 内容 |
|---|---|---|
| NsmeBridgeRegistry.java | 通用 | NSME/NSFE 诊断原文解析（两种真实 JVM 消息格式 + desc 重建）→ MissingSymbol → 五亚族命名空间分类 → 桥注册/分发；selfTest |
| NsmeBridgeSrgMember.java | #1 | SRG m_/f_ 成员三级解析（全局键 → desc obf→mojmap 反译再查 → owner 局部键双试 → args-only 容差扫描）+ 宿主反射定位门面（findHostMethod/Field/resolveAndFindMethod） |
| NsmeBridgeFabricMember.java | #3 | tiny v2 解析（zip/plain/gz 自适应、头行命名空间序容错、双向表）intermediary→official 成员链 + mojmap-on-obf Proguard 链（balm-neoforge 面） |
| NsmeBridgeForgeNetwork.java | #2 | 签名污染检测器（isSignaturePollution）+ newEventChannel Object 容忍桥 + obf ResourceLocation 映射驱动读取（三级降级）+ 桩签名修正规格数据 |

未修改任何 src/nexus/translate/ 既有文件与其他域文件（SA-1.1/R1-6 领地零接触）。

## 编译与验证

- 编译命令（任务指定原样）：
  `/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a5 src/nexus/translate/nsme/*.java`
  → **EXIT=0**（仅隐式编译注释告警；13 class 产物）。
- 门禁 7/7 自检：nsme 包无 COMPUTE_FRAMES/ClassWriter 手写织入（rg 零命中）。
- 自测（/tmp/r1a5 运行，全部真实通过）：
  - 4× selfTest 全 PASS（bridges=2 注册成功——`.class` 字面量不触发 <clinit> 的坑以
    install() 静态调用修复，首轮 bridges=0 实证教训已记录在源码注释）。
  - dispatch 正例 3 条链全通（模拟映射数据形状）：
    1. Mekanism 形态 `x.m_137492_(String,vk)` → **srg-member → 'a'（global-key，L2 desc 反译路径）**
    2. carpet 形态 `Class dga ... 'dfy field_10369'` → **fabric-member → 'q'（tiny-intermediary）**
    3. balm-neoforge 形态 `ahg.fromNamespaceAndPath(String,String)` → **fabric-member → 'b'（proguard-mojmap-on-obf）**
  - 负例 2 条：ichunutil createLogger → MODLIB_API 正确判 none（桩再生成域，非运行期可桥）；
    LuckPerms → BUKKIT_API 分类正确（desc 重建 `(Lorg/bukkit/plugin/Plugin;Ljava/lang/Runnable;)I` 精确）。

## REQUESTS（主构建/运行时接线点建议——本人不接线）

1. **失败诊断分类钩子**：NexusKernel.runProbes / JsonReport 生成 FAILED_DIAGNOSED 诊断处，调用
   `NsmeBridgeRegistry.parse(diag)`+`classify()`，把 NSME/NSFE 细分为 SRG_MEMBER/INTERMEDIARY_MEMBER/
   SIGNATURE_POLLUTION/MODLIB_API/BUKKIT_API 五亚族（当前 family_counts 只到 NSME/NSFE 粒度）——
   数据零成本增强 aggregate/extract_verify_constraints 的家族表。
2. **#1 运行期解析接线**：TranslationEngine.NamespaceRemapper.resolveMethodName 尾部（现有 V9.5-R2
   全局键回退未命中处）与 NexusClassLoader 定义期回退路径，改调
   `NsmeBridgeSrgMember.resolveMethodName(chain, hostMappings, owner, name, desc)`（三级解析含 desc 反译，
   比 R2 单一全局键覆盖面大）；srgChain 为 null 时（readSidecarVersion 失败的 jar）记录
   [NSME-BRIDGE] no-chain 诊断行，供下一轮映射数据补拉。
3. **#2 桩签名修正**：SA-1.1 ContentInjector 桩 winner 选择处，消费
   `NsmeBridgeForgeNetwork.stubSignatureSpec()`——内核桩对外方法凡收 mod 侧 MC 类型参数者以 Object
   声明（或双命名空间重载），根除 desc 污染 NSME；接线方决定生成形态。
4. **#3 tiny 数据源接线**：TinyRemapperIntegration.remapForHost 已 staged 的 intermediary tiny
   文件 Path 透传给 `NsmeBridgeFabricMember.tinyMappings(path)`（静态缓存，幂等）；carpet 类
   ISOLATED_PROBED 反射 invoke 的 NoSuchFieldError 兜底处调 `resolveFieldName(...)` 反射取值重试。
5. **构建装配**：scripts/build.sh 的 javac 文件清单与 scripts/split-kernel-api.py 的 MOVABLE_PREFIXES/
   GENERATE_PREFIXES 是否纳入 nexus/translate/nsme/ 由主代理定夺（桥需进内核链——mod 舱与内核双可见）。
6. **验证靶**：双端重跑后以 family_delta.py 对照——预期 NSME/NSFE 家族中亚族 SRG_MEMBER 与
   INTERMEDIARY_MEMBER 槽数下降；jei 槽 newEventChannel NSME 消失（SIGNATURE_POLLUTION 根修前
   至少降级为可诊断）。
