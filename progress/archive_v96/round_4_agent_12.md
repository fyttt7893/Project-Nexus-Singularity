# Round 4 Agent 12 (SA-4.12 / Task R4-12) — 遗留 REQUESTS 集中消账（杂项周）

STATUS: DONE

名下文件（改动仅两处源码 + 本进度文件）：`src/nexus/load/EcosystemDetector.java`、
`src/nexus/load/JavaVersionTranspiler.java`。禁 git / 禁真实游戏 / 禁 build.sh 全程未违反
（全部验证为纯 JVM：探针真跑 + /tmp 驱动 + 预构建 dist fat jar 类路径）。

## 消账表（派发 6 项）

| # | 派发项 | 处置 | 结果 |
|---|---|---|---|
| 1 | R3-6 REQUEST #2 carpet 槽回测 | 实施（纯 JVM 伪场景，双驱动） | **PASS** 32/32（见 §1） |
| 2 | R3-3 REQUEST「GL11Bridge 扩面模板」 | 按派发跳过（SA-4.11 名下） | 移交 |
| 3 | R3-11 REQUESTS 6 项待决策 | 检索确证 2 项 + EcosystemDetector 落地 | **PASS** 29/29 + 全池 147 jar 0 异常（见 §2） |
| 4 | R3-12 边缘观察 module-info(MR V53) | R3-12 结论=直通更优 → 实施 + 自测 | **PASS** 14/14（见 §3） |
| 5 | R3-16 REQUESTS 4 条 | #3 已被 R3 集成消账（复核在案）；#1/#2 集成期事项；#4 纪律遵守 | 复核归档（见 §4） |
| 6 | 编译验证全部改动 | 两名下文件 + 依赖树 javac exit 0（/tmp/r4a12/final-classes） | **PASS** |

## §1 carpet 槽 NSFE 反射重试链回测（R3-6 REQUEST #2）

**语料**：data/component_pool/fabric-carpet-1.16.5-1.4.44+v210714.jar（真实 jar）；
宿主 1.16.5（data/mappings/1.16.5_server_mappings.txt + fabric_intermediary_1.16.5.tiny）。
tiny 真值表由驱动**独立解析**（不经被测 API，防自证）：class_2246→bup、field_10369→iN、
class_1657→bfw、field_7503→bC、field_7479→b（on bft）、method_7337→b_。

- **Driver A**（nexus.translate，17/17 PASS，/tmp/r4a12/dsrc）：carpet 全 672 类 ASM 扫描
  得 **6601 条真实 intermediary 成员引用**（308 类承载；CarpetSettings.<clinit> 的
  getstatic class_2246.field_10369 实证面在案）。
  - 链 1（TranslationEngine 加载期回退）：**直接声明引用 5276 条 × 2 owner 形态
    （宿主 obf / intermediary 完整形）= 10552/10552 全命中**；desc 形变/无 desc 退化
    命中；miss 保留原名（真实 NSFE 诊断面）。诚实边界：**1325 条成员 id 声明在父类**
    （调用点 owner ≠ 声明类）——加载期 Fabric 回退按 owner 自身表解析（无层级遍历，
    R3-6 既定设计），归预重映射/反射重试领地。
  - 链 2（NsmeBridgeFabricMember.resolveDiagnostic）：NSFE 形态 B（"Class bup … field
    'buo field_10369'"）→ BridgePlan(fabric-member, bup, iN, tiny-intermediary)；
    NSME 形态 A（'boolean bfw.method_7337()'）→ (bfw, b_)；分类 FABRIC_INTERMEDIARY_
    MEMBER；field_99999 / 幽灵 owner dzz 均不臆造。
- **Driver B**（nexus.core，15/15 PASS）：NexusKernel.isFabricSession 门（fabric=true /
  noOp=false）+ **nsmeFabricMemberRetry 端到端**：NSFE bup.field_10369 / bfw.field_7503 /
  bft.field_7479 三字段 + NSME bfw.method_7337 方法扫描均 upgraded=true + "[NSME-BRIDGE
  fabric-member <owner>.<member> retry-verified via reflection]" 前缀 + 原诊断保留在后；
  负面（field_99999 / dzz / 有类无成员）not upgraded + 诊断原样。伪宿主（bup/bfw/bft/buo，
  成员名取自被测链解析结果）经宿主 app 加载器提供，与真实宿主类解析路径同构
  （NexusClassLoader hostFallback → 宿主加载器）。
- **结论**：R3-6 接线在 carpet 1.16.5 真实语料全链成立；REQUEST #2 中「round harness
  重跑观察 verdict 变化（ISOLATED_PROBED → NEXUS_LOADED / NSFE 消失）」留集成期
  （本轮 runner 正被其他代理占用跑 wave，非本任务面）。

## §2 R3-11 REQUESTS 6 项处置（检索确证 2 项 → EcosystemDetector 落地）

**确证检索**（WebSearch + GitHub 源码面 + 真实 jar 复核，语料重建于 /tmp/r4a12_corpus
——原 /tmp/r3a11_corpus 已被清，重拉 mite-renewed/BetaHorizonsPack/Modrinth）：
1. **#1 Babric 常量（检测层落地）**：fabricloader 版本值 "-babric." 段=Babric fork 发布
   签名。GitHub 确证：paulevsGitch/BetterWeather@master gradle.properties
   `loader_version=0.15.6-babric.1`（其真实 jar fabric.mod.json depends ">=0.15.6-babric.1"
   同值）；vladislemon/babric-example-mod 与 moechakucha/BTAExampleMod-babric
   `loader_version=0.14.6-babric.1`；WebSearch 佐证 Babric=Fabric fork for Beta 1.7.3
   （paulevsGitch/BHAPI）。**落地**：EcosystemDetector.refineFabricFamily 值签名探针
   （hasDependsValueMarker）先行位 → CURSED_FABRIC **VERIFIED** + 溯源标注 fork（无独立
   Ecosystem 常量——nexus/core/Ecosystem.java 归主代理）；新增覆盖「无 minecraft 键的
   Babric mod」（beta 尾探针不可达面）。
2. **#3 FishModLoader 加载器本体 jar（落地）**：真实 FishModLoader-v3.4.3.jar 复核
   **294 件 net/xiaoyu233/fml/ 类条目** + 根 fabric.mod.json（id "mm"，无 fml.mod.json、
   无 minecraft 键）；mod 侧 jeffy-lib/OhMyCommands 0 条目；GitHub README 佐证
   net.xiaoyu233.fml.util。**落地**：readFabric 细分未命中（仍 FABRIC）时包前缀臂 →
   FISH_MOD_LOADER **CANDIDATE**（弱证据不回填主链，双层语义不变）。
3. **#2 OSL 键**：不实现（Ornithe 误伤风险，R3-11 决策维持）。**#4 Cursed "api" 键**：
   不实现（过泛化，beta 尾已覆盖其语料）。**#5 Ecosystem.java T2-D 注释更新**：nexus/core
   名下外文件未动 → 移交。**#6 沙箱伪影**：本轮遵守（Edit 前以 python repr 复核）。

**验证**：R4A12EcoProbe **29/29 PASS**——四样本（SRParasites/Morph/PortalGun/slimefun）
不变；jeffy-lib FISH VERIFIED、lfa-1.25.0（Modrinth 真实重拉）LEGACY VERIFIED 不变；
better_weather→CURSED VERIFIED 溯源 babric、StationAPI→CURSED VERIFIED 经 beta 尾
（fabricloader "*" 不误触发 babric 臂）、真实加载器 jar→FISH CANDIDATE、carpet→FABRIC
（无误报）；合成 babric-无-mc-键（新增覆盖）/fml-shading（设计语义）/负样本全过。
**全池冒烟 147 jar（component+heavy+components）0 异常、0 新增臂误报**（分布
forge47/fabric45/neoforge27/bukkit25/quilt1/unknown2 不变）。

## §3 module-info 直通（R3-12 REQUEST #2 / 边缘观察-1）

R3-12 结论复核：实载 module-info 降级头=产出任何真实模块系统都不接受的描述符（JEP 261
最低合法档 V53，MR-jar 元数据失真）；接线路径不定义 module-info 属无害边缘——**直通更优
成立**。实施：JavaVersionTranspiler.transpile 对 module-info（裸名 / 路径形态 /
带 .class 尾）原样直通（同引用零拷贝、零计数副作用，与批处理矩阵「直通=同引用」口径
一致）；类/方法 javadoc 同步。**R4A12MiTest 14/14 PASS**：真实语料 LuckPerps
META-INF/versions/9/module-info.class（V53）三名称形态直通 + 版本头保持 53 + 计数零
副作用 + 幂等；负面回归（普通 V55 类照常降级 V52）；transpileAll 混合集合（module-info
直通 / 普通类降级 / 计数仅 +1）；transpileIfNeeded 行为保持。

## §4 R3-16 REQUESTS 4 条复核

| # | 条目 | 处置 |
|---|---|---|
| 1 | 文档成员计数集成重算 | 集成期主代理事项（verify_docs 现报 7 条 metric 漂移——in-protocol，未预改） |
| 2 | 集成复扫 INDEX | 集成期事项（移交） |
| 3 | §2(3) InputBridge 入树路径引用 | **已被 Round 3 集成消账**（DOCUMENTATION.md:83 已引 src/org/lwjgl/input/ + src/nexus/render/input/InputBridge.java，"已集成 commit 647dd9e8"；三文件在树复核；verify_docs 路径引用面 173/173 OK）——无需改动 |
| 4 | 显示层 `[`/`<br>` 伪影纪律 | 本轮遵守（python repr 复核字面量；本文件如实） |

## 编译验证
`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r4a12/final-classes
src/nexus/load/EcosystemDetector.java src/nexus/load/JavaVersionTranspiler.java` →
**exit 0**（仅 MIXIN AP note + implicit-compile 既有噪音，与既往轮一致）。

## 环境事件留档
- /tmp 磁盘打满（100%，并发 modpack runner wave + 旧档案）：清理 **v6 时代陈旧**
  /tmp/my-project（tools/mods-pool/upload/download/jdk tarballs，~2.5G，无 12:00 后
  访问记录）——未触碰任何 round 3/4 代理活动目录（nexus_modpack/r41/r4a4 等原样）。
- /tmp/r3a11_corpus 会话中途被清（R4 并发清理）：语料全量重拉
  （codeload mite-renewed / BetaHorizonsPack workspace / Modrinth lfa），关键计数复核实证。

## REQUESTS
1. **主代理（Round 4 集成）**：carpet 槽 round harness 真跑观察（verdict ISOLATED_PROBED
   → NEXUS_LOADED / NSFE 消失）——本任务纯 JVM 链路已全绿，真跑面留集成期（runner 被
   并发代理占用中）。
2. **主代理决策**：carpet 6601 条引用中 1325 条「成员 id 声明在父类」（调用点 owner ≠
   声明类）——加载期 Fabric 回退无层级遍历（R3-6 设计），现由预重映射/反射重试兜底；
   若未来 NSME 聚类显示 inherited-member 残留，可在 resolveIntermediaryMember 加 tiny
   父类链遍历（成本/收益权衡后定）。
3. **主代理决策（沿 R3-11 #1）**：Ecosystem BABRIC 独立常量未建——本轮值签名探针按
   CURSED_FABRIC 家族溯源（生态/置信度不变、source 更精确）；若建常量需同步 ModScanner
   .refineFabricFamily（本轮两新臂均为 EcosystemDetector 专属臂，类头 javadoc 已注明
   双层差异；ModScanner 同口径补齐属小跟进修）。
4. **移交**：Ecosystem.java T2-D FishModLoader 行注释更新（R3-11 #5，nexus/core 名下外）。
5. **事实归档**：OSL 键 / Cursed "api" 键维持不实现（R3-11 决策不变，本轮复核无误伤面）。

完成时间戳：2027-01-01T13:10:00Z（沙箱时钟）。测试产物：/tmp/r4a12/（drivers +
pseudohost + logs，不进仓库）。
