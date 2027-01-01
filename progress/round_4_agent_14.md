# Round 4 Agent 14 (SA-4.14 / R4-14): modpack --limit 8 全链真跑与归纳

STATUS: DONE

## 命令与产物
- 实跑（SA-4.6 无时序冲突，脚本 v9.7 语法检查通过、无并发实例）：
  `bash scripts/modpack_test_runner.sh --verify-cmd "{JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' nexus.load.ClientHarness '{JAR}'" --limit 8`
  （= 缺省 template，逐字与 DEFAULT_VERIFY_TEMPLATE 一致）
- 结果目录: /tmp/nexus_modpack/20270101_123950（LATEST 已指向；runner exit 1 = 存在失败槽位，符合 v9.2 红线 5）
- --depscan 脚本内尚不存在（R3-14 REQUESTS 未落地），改看 R3 报告 /tmp/depscan_out/depscan.txt：78 槽位 = b174 68 + BetaHorizons 24(BH) + standalone 7；standalone 组 dup=2(morph/portalgun)/missing=3(ichunutil)。
- RUN SUMMARY: selected=8/78 executed=8 functional=2 failed=6（rc=0×2 / rc=1×6）；process_cleanup_leftover=0；单槽最慢 1s，无超时（ISOLATED_TIMEOUT=0）。

## 8 槽结果（FUNCTIONAL/FAILED + FAILED 诊断 3 行原文）

| 槽 | 名称 | 组 | 结果 | verdict |
|----|------|----|------|---------|
| SLOT-0001 | Advanced Machines Port MP Bukkit v0.2.1.jar | b174 | FAILED rc=1 | RECOGNIZED_ISOLATED |
| SLOT-0002 | Advanced Solar Panel B1.7.3 Bukkit MP port v0.2.4.jar | b174 | FAILED rc=1 | RECOGNIZED_ISOLATED |
| SLOT-0003 | Advize Curtains Bukkit.jar | b174 | FAILED rc=1 | RECOGNIZED_ISOLATED |
| SLOT-0004 | Aether Expansion Mp_AnvilCompat.jar | b174 | **FUNCTIONAL rc=0** | NEXUS_LOADED |
| SLOT-0005 | AetherMP_AnvilCompat.jar | b174 | **FUNCTIONAL rc=0** | NEXUS_LOADED |
| SLOT-0006 | AnnoyanceFix-2.11.0.jar | BH | FAILED rc=1 | RECOGNIZED_ISOLATED |
| SLOT-0007 | ArmorStand_Bukkit.jar | b174 | FAILED rc=1 | RECOGNIZED_ISOLATED |
| SLOT-0008 | BHCreative-0.4.9.jar | BH | FAILED rc=1 | RECOGNIZED_ISOLATED |

FAILED 每槽 3 行原文（.out 逐字）：

SLOT-0001:
```
[RESULT] [NexusLoader] DROPIN-DETECTED: Advanced Machines Port MP Bukkit v0.2.1.jar (no metadata, 1 net/minecraft replacement classes) -> SANDBOX (vanilla classes redirected to host, additive classes isolated
[INFO] [NexusLoader] DROPIN-PATCH-INTENT (not applied, host integrity preserved): [net/minecraft/server/mod_IC2_AdvMachine]
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED / diagnostic=no entrypoint in metadata (recognized, isolated)
```
SLOT-0002:
```
[RESULT] [NexusLoader] DROPIN-DETECTED: Advanced Solar Panel B1.7.3 Bukkit MP port v0.2.4.jar (no metadata, 1 net/minecraft replacement classes) -> SANDBOX (vanilla classes redirected to host, additive classes isolated
[INFO] [NexusLoader] DROPIN-PATCH-INTENT (not applied, host integrity preserved): [net/minecraft/server/mod_AdvancedSolarPanel]
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED / diagnostic=no entrypoint in metadata (recognized, isolated)
```
SLOT-0003:
```
[RESULT] [NexusLoader] DROPIN-DETECTED: Advize Curtains Bukkit.jar (no metadata, 2 net/minecraft replacement classes) -> SANDBOX (vanilla classes redirected to host, additive classes isolated
[INFO] [NexusLoader] DROPIN-PATCH-INTENT (not applied, host integrity preserved): [net/minecraft/server/mod_Curtains, net/minecraft/server/BlockCurtains]
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED / diagnostic=no entrypoint in metadata (recognized, isolated)
```
SLOT-0006:
```
CLIENT-HARNESS env=client evidence=forced by -Dnexus.side=client
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED
CLIENT-HARNESS diagnostic=no entrypoint in metadata (recognized, isolated)
```
SLOT-0007:
```
[RESULT] [NexusLoader] DROPIN-DETECTED: ArmorStand_Bukkit.jar (no metadata, 5 net/minecraft replacement classes) -> SANDBOX (vanilla classes redirected to host, additive classes isolated
[INFO] [NexusLoader] DROPIN-PATCH-INTENT (not applied, host integrity preserved): [net/minecraft/server/SlotBlock, net/minecraft/server/BlockArmor, net/minecraft/server/TileEntityArmor, net/minecraft/server/mod_Armor, net/minecraft/server/CraftingInventoryArmorCB]
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED / diagnostic=no entrypoint in metadata (recognized, isolated)
```
SLOT-0008:
```
CLIENT-HARNESS env=client evidence=forced by -Dnexus.side=client
CLIENT-HARNESS verdict=RECOGNIZED_ISOLATED
CLIENT-HARNESS diagnostic=no entrypoint in metadata (recognized, isolated)
```
FUNCTIONAL 佐证：SLOT-0004 `BehaviorProbe: org.bukkit.plugin.java.JavaPlugin.<init> :: <init>()` + `verdict=NEXUS_LOADED ... meefy.aetherexpansion.bukkit.craftbukkit.AetherExpansionPlugin -> instantiated`；SLOT-0005 `net.mine_diver.aethermp.bukkit.craftbukkit.Core -> instantiated`（两者 plugin.yml main → 实例化成功）。

## FAILED 根因（静态分析，全部非缺类/缺方法/超时——是"零执行"）
1. **共性**：6/6 FAILED 全是 `RECOGNIZED_ISOLATED`（entriesFor 返回空 → probe 短路，EntrypointInvoker.java:54-57），ClientHarness 契约 `isLoadedOk()==false → exit 1`（CompatVerdict.java:29-31）。无 VerifyError/APPLICATION_ERROR/Exception 字面量命中（gate_literals NEGATIVE_MARKERS 对此失败类 0 命中，failed_summary first-hit 全 `<无字面量命中>`）。
2. **b174 4 槽（1/2/3/7）**：beta-server 槽位约定 `net/minecraft/server/mod_*.class` 入口不被识别——LegacyRedirectTable.scanBayJar L376-379 仅收**默认包** mod_ 约定（`info.name.indexOf('/') < 0`），net/minecraft/** 一律归 vanillaReplacements（原版槽位证据，"不入候选表"）；且 dropin 沙箱内原版槽位永不 define。⇒ 无入口可执行。
3. **BH 2 槽（6/8）**：入口方言缺口——fabric.mod.json `entrypoints` 只声明 `stationapi:event_bus(_client/_server)`、`gcapi3(:factory_provider)`、`bhcreative:event_bus` 等非标键；ModScanner.java:191-203 仅解析 `main/server/client`（Rift 路径仅 `init`）⇒ entrypointsMain/Client/Server 全空。ecosystem=cursed-fabric 元数据识别成功、依赖闭包（R3 depscan BH 组 0 硬缺失），缺的不是数据源而是入口方言映射。
4. 若强行接线入口，b174 槽位将转为真实 NCDFE：实测 mod_IC2_AdvMachine 字节码引用 mod_IC2Mp（IC2 主件在 SLOT-0030，单槽模式不共载）——失败语义会从"零执行"变为"缺类"，更真实但仍是 FAILED。

## 对照 round_3_agent_14.md 预判（mod_SolarStove 首炸候选）
- **静态成立**：impallocator_v0.1.4~bukkit.zip 内 `net/minecraft/server/mod_Allocator.class` 常量池实测引用 `net.minecraft.server.mod_SolarStove`；遍历 b174 全部 mods jar/zip 确认 mod_SolarStove **不存在**于包内（未解析引用，预判数据成立）。
- **但首炸候选无法在槽位真跑中引爆**：impallocator 是 zip 格式服 Mod，属 runner 清单盲区（expand_nested_packs 只收 mods/*.jar，R3-14 REQUESTS#2 未落地）→ 不在 78 槽位、不在本次 8 槽。预判的 NoClassDefFoundError 场景（mod_Allocator 初始化期触碰）在当前单槽 ClientHarness 链路不可达；且即便入槽，也会先于该场景命中根因 2（无入口→RECOGNIZED_ISOLATED，根本不执行 init）。
- R3 预判"iChun 系（morph/portalgun）单跑 → CNFE ichunutil → FAILED(loader)"未在本 8 槽范围（standalone 位于 SLOT-0073..0078），留待下批验证。

## 下一批 16 槽攻坚清单建议
A. **预期可转 FUNCTIONAL（优先跑）**：
- SLOT-0061 glass-networking（std main）、SLOT-0063 modmenu（std client）、SLOT-0064 mojangfixstationapi（std main+client，gcapi3 类引用可能 ISOLATED_PROBED）、SLOT-0065 retroauth（std main）、SLOT-0066 retrocommands（std main+glassnetworking 方言）——BH 24 槽中仅此 5 件有标准入口键（静态扫描 24/24 确认，其余 19 件纯 stationapi/gcapi3 方言）。
- SLOT-0078 slimefun（bukkit plugin.yml main，同 SLOT-0004/0005 形态，大概率 NEXUS_LOADED）。
B. **预期 FAILED 属缺数据源（真实诊断价值，跑之取证）**：
- SLOT-0073/0074 Morph、SLOT-0075/0076 PortalGun：ichunutil 硬缺失（R3 depscan B1-B3）→ classload failed CNFE → ISOLATED_PROBED；SLOT-0077 SRParasites（1.12.2 forge 26MB，依赖面大）同型。
C. **结构缺口槽（预期 RECOGNIZED_ISOLATED 海量重复，不建议顺序烧 9-24）**：
- SLOT-0009..0025 中 b174 15 件 + BH 2 件（BetterScreenshots/ColoredPlanks/ExtremeView 纯方言或无入口）全为"零执行"FAILED；SLOT-0051 StationAPI（31MB 纯库，station-* 依赖全 jar-in-jar 自闭环）预期 RECOGNIZED_ISOLATED（库语义，非失败语义）。
- 修复杠杆（内核侧，非本批）：① beta-server 入口候选支持（net/minecraft/server/mod_* 判为入口，LegacyRedirectTable 候选扩展）→ b174 44 槽从"零执行"转真实 NCDFE 诊断；② ModScanner stationapi:*/gcapi3: 入口方言映射 → BH 19 件转可执行（随后将暴露缺 stationapi 运行时的缺类诊断）。

## REQUESTS（致 SA-4.6 / SA-4.11 / 主代理）
1. **（SA-4.6，runner）** failed_summary per-slot first-hit 增加 `CLIENT-HARNESS verdict=` 行提取（gate_literals.sh 已有 LIT_CLIENT_VERDICT_PREFIX 契约但未入 NEGATIVE_MARKERS/归纳面）——RECOGNIZED_ISOLATED 类失败当前对字面量归纳不可见，6/6 first-hit 为空。
2. **（SA-4.6，runner）** 落地 R3-14 REQUESTS#2 盲区修复（mods/*.(jar|zip) + plugins/*.jar）：否则 impallocator/PortalGun Bukkit.zip 等 21 件永不可达，mod_SolarStove 类未解析引用永远无法在真跑链验证。
3. **（内核候选→verified，建议 owner SA-4.11/主代理）** beta-server 槽位入口（net/minecraft/server/mod_*.class）与 stationapi:*/gcapi3: 入口方言两处识别缺口，见根因 2/3——修复后 b174 44 槽 + BH 19 槽的失败语义从"零执行"转为真实诊断，是 78 槽位最大的两块信号面。

## 进展日志
- 12:39 跑 8 槽全链（解包 7 卷 337MB → 78 槽清单 → sha8 去重 → 8 槽串行 JVM 探测）总耗时 ~15s。
- 归纳/根因/预判对照/下批建议如上；名下文件仅本进度文件（未改任何脚本/源码/数据）。
