# Round 3 Agent SA-3.14 — R3-14 整合包依赖冲突静态检测器

- Task ID: R3-14
- Created: 2026-06-30
- STATUS: IN_PROGRESS（即将收尾）

## 目标
1. /tmp/depscan.py：判定面对齐 EcosystemDetector 的 jar 元数据解析（fabric.mod.json/mcmod.info/neoforge.mods.toml/quilt.mod.json/plugin.yml/mods.toml/litemod/riftmod/beta-server mod_\*.class/legacy-classdump），产出重复 modid / 依赖缺失 / 版本冲突三清单。
2. 对 78 槽位整合包全集跑一遍，top20 进度文件。
3. --depscan 前置步骤建议（patch 写 REQUESTS，SA-3.4 领地禁改）。
4. 典型崩溃源静态运行时风险分析（主代理真跑预判依据）。

## 交付物位置
- 扫描器：`/tmp/depscan.py`（分析工具，不进仓库；判定链与 src/nexus/load/EcosystemDetector.java 对齐并扩展）
- 报告：`/tmp/depscan_out/depscan.json`（结构化全量）、`/tmp/depscan_out/depscan.txt`（人类可读 top20）
- 数据源：`/tmp/nexus_modpack/20270101_113742/`（LATEST 指向的真实解包 run：manifest 79 行/78 槽位 + extracted/__nested__ 盘上全集）

## 扫描范围与分组
- 输入 1：manifest.csv 79 行（70 modpack.7z + 9 standalone，含 1 行 sha8 重复）= 78 槽位。
- 输入 2：--extra-root 解包树盘上全集（捕获 runner 清单盲区）。
- 分组：`pack:Beta 1.7.4 PRE3.1`（b1.7.3 Bukkit 服整合包）、`pack:BetaHorizonsPack-alpha-0.0.11`（b1.7.3 babric 客户端整合包）、`standalone`（upload 顶层单模组槽位）。
- 合计扫 100 文件 → 99 个 mod 身份 + 1 个 server-core 容器（174Bukkit.jar，org/bukkit/ 且 15422 条目，内嵌 16 个 mod_\* 类，仅作类基线不作模组）。
- 判定链命中统计：bukkit(plugin.yml) / fabric(fabric.mod.json) / forge(mods.toml，含 "[ods]]" 损坏表头容错 + ${file.jarVersion}→MANIFEST 回填) / forge-legacy(mcmod.info，含 "dependancies" 拼写容错) / beta-server(mod_\*.class 约定) / legacy-classdump(BTW、MITE、Bukkit_1060_OverrideAPI、TmimModBukkitBase) / server-core。jar-in-jar（META-INF/jars，StationAPI 43 内嵌 jar）按 fabric 语义计入运行期提供。

## 三清单（GLOBAL-UNION=78 槽位全合并视角 + 组内视角；top20=全集，无截断）

### A. 重复 modid（同 modid 多文件，含版本+来源 jar）—— 共 2 项（组内另 2 项同列）
| # | scope | modid | 文件与版本 |
|---|-------|-------|-----------|
| A1 | GLOBAL/standalone | `morph` ×2 | Morph-1.12.2-7.2.1.jar v1.12.2-7.2.1(slot) ；Morph-1.16.5-10.2.1.jar v10.2.1(slot) |
| A2 | GLOBAL/standalone | `portalgun` ×2 | PortalGun-1.10.2-6.0.1-fix-1.jar v1.10.2-6.0.1(slot) ；PortalGun-1.12.2-7.1.0.jar v1.12.2-7.1.0(slot) |
| 附 | 文件级 sha8 重复（runner 已去重，不会双载） | `slimefun` | slimefun-united-4.10-alpha 050decd.jar ≡ slimefun-united-4.10-alpha+050decd.jar（同 sha8 62821aa5，仅文件名 `空格`↔`+` 差异） |
| 附 | b174 组内 0 重复（68 modid 全唯一；盘上 61 mods + 6 plugins 全无 modid 碰撞）；BetaHorizons 组内 0 重复 | | |

### B. 依赖缺失（depends/requires 声明 − 包内 modid 集合；平台 id 与 jar-in-jar 已扣除）—— 硬缺失共 3 项
| # | scope | 声明方 | 缺失依赖 | 声明面 |
|---|-------|--------|----------|--------|
| B1 | GLOBAL/standalone | morph ←Morph-1.12.2-7.2.1.jar | `ichunutil` (\*) | mcmod.info "dependancies" |
| B2 | GLOBAL/standalone | portalgun ←PortalGun-1.10.2-6.0.1-fix-1.jar | `ichunutil` (\*) | mcmod.info "dependencies" |
| B3 | GLOBAL/standalone | portalgun ←PortalGun-1.12.2-7.1.0.jar | `ichunutil` (\*) | mcmod.info "dependencies" |
| 附 | BetaHorizons 组内 0 缺失（StationAPI 的 28 个 station-\* 依赖全部由其 META-INF/jar-in-jar 提供，43 个内嵌 id 实测闭环）；b174 组内 0 硬缺失 | | | |
| 附 | 软依赖缺失（不炸，行为降级）节选：OverWorldTP 软缺 bspace/multiversion/marsplugin/twilightforest（b174）；bnb 软缺 materialexcavator（BetaHorizons）；slimefun 软缺 placeholderapi/worldedit/clearlag/mcmmo/vault 等 7 项（standalone——注意其中 clearlag 在 b174 包内存在，跨组不互通） | | | |

### C. 版本冲突（同 modid 多版本共存 —— HMCL/Forge 语义典型崩溃源）—— 共 2 项
| # | scope | modid | 共存版本 |
|---|-------|-------|----------|
| C1 | GLOBAL/standalone | `morph` | 1.12.2-7.2.1 (MC 1.12.2) vs 10.2.1 (MC 1.16.5，mods.toml) |
| C2 | GLOBAL/standalone | `portalgun` | 1.10.2-6.0.1 (MC 1.10.2) vs 1.12.2-7.1.0 (MC 1.12.2) |

### 附加清单 D：class 级重叠（组内，CRC 对比）—— 真正的"重复"崩溃源
| 对 | 组 | 重叠类数 | CRC 差异 | 结论 |
|----|----|----------|----------|------|
| AetherMP_AnvilCompat.jar ⚔ Paxels_For_AetherMp_1.1_CraftBukkit_B1.7.3.jar | b174 | 7（net/mine_diver/aethermp/blocks/\*） | 7/7 全异 | 真实类遮蔽冲突 |
| PortalGun-1.10.2 vs PortalGun-1.12.2 | standalone | 38 | 30 异 | 仅合并共载时冲突 |
| Morph-1.12.2 vs Morph-1.16.5 | standalone | 7（morph api） | 7/7 全异 | 仅合并共载时冲突 |
| slimefun 两文件名 | standalone | 3934 | 0（同字节） | sha8 去重后无害 |
| 服核心类遮蔽：BetterTwilightForest(5 类 Structure\*)、Seasons(4 类 BiomeBase/BlockCrops/BlockIce/BlockSnow)、BiomeCaves(WorldGenDungeons)、HugeMushrooms(BlockLog)、MoCreatures(EntityTrackerEntry2) | b174 | 12 | — | mod 试图补丁 174Bukkit.jar 核心同名类，加载顺序决定是否生效 |

### 附加清单 E：runner 清单盲区（盘上存在、未入 78 槽位）
- b174 `mods/` 内 **15 个 zip 格式服 Mod**（MoreWoolBukkitv3.12.zip、nerds_v0.1~bukkit.zip、BuildCraft_bukkitbuild_6.zip、PortalGun Bukkit.zip 等）——expand_nested_packs 只收 `/mods/*.jar`；
- b174 `plugins/` 内 **6 个 Bukkit 插件**（ClearLag/NaturalHumans/NaturalGiants/OverWorldTP/DontEatYet/AutoSaveWorld）——只扫 mods/ 不扫 plugins/；
- `Multiplayer/174Bukkit.jar`（修改版 CraftBukkit b1.7.3 核心，内嵌 16 个 mod_\*：RedPower 全家、BetterNetherBeta、Anvil、Reforged 等）+ `Bukkit_1060_OverrideAPI_v1.0.1_01.jar`（mods/ 加载 shim，nometa）——服务器侧运行链组件，单槽位测试语义下可不入槽，但 depscan 需读之（本工具已读）。
- BTWMod4-B0000003.zip / MITE 1.6.4 R196.zip：松散类分布（legacy-classdump），无 modid 可声明，不参与三清单（它们是"整包客户端覆盖"型槽位）。

## 运行时风险分析（主代理真跑预判）
1. **合并共载场景（若主代理把多槽位塞进同一实例）**：C1/C2 任一共载 → Forge FML `DuplicateModsFoundException`（morph/portalgun 同 modid 双版本），启动即炸、无解，先于一切 B 类缺失。单槽位 ClientHarness 模式不受影响。
2. **单槽位 iChun 系（B1–B3）**：morph/portalgun 任一单跑 → `ClassNotFoundException: me.ichun.mods.ichunutil.*`（硬依赖 ichunutil 不在包内），ichunutil 系初始化期即炸——这 3 个槽位真跑的预期结果是 FAILED(loader)，非崩溃语义。
3. **Beta 1.7.4 46 槽位（b174）**：modid 层面全净（任务书"重复 modid"假设被实测否定——68 身份全唯一）；真实风险在 class 层：
   - 首炸候选：`impallocator_v0.1.4~bukkit.zip` 字节码引用 `mod_SolarStove`（包内不存在，2011 年 IC2 生态外置件）→ 若 mod_Allocator 初始化期触碰即 `NoClassDefFoundError`；`PortalGun Bukkit.zip` 引用 `mod_PortalGun_world`（自身仅 mod_PortalGun）同型风险。
   - AetherMP ⚔ Paxels 7 类 CRC 全异：CraftBukkit 类路径先载者胜，Paxels 的 aether 方块补丁被静默遮蔽（行为异常，非硬崩）。
   - Seasons/BetterTwilightForest 等 5 件补丁 12 个原版类，与 174Bukkit.jar 核心（已内嵌 Anvil/RedPower 等 16 mod）顺序竞争——若 OverrideAPI 后置加载则补丁失效，反之核心行为被改，属隐性不可预测面。
   - 预期排序：**impallocator（引用缺失）> PortalGun Bukkit.zip > AetherMP/Paxels 遮蔽 > Seasons 系遮蔽**；其余 IC2/BuildCraft 生态链（Advanced Machines、Charging Bench、ExtraBuildCraftPipes 等对 mod_IC2Mp/BuildCraft 的类引用）实测全部闭环。
4. **BetaHorizons 24 槽位**：依赖链完全闭合（jar-in-jar 覆盖 station-\* 43 id），静态层面是全集最干净的包；仅 bnb 软缺 materialexcavator（行为降级不炸）。

## REQUESTS（致 SA-3.4 / 主代理 —— modpack_test_runner.sh 本轮禁改，以下为建议 patch）
1. **--depscan 前置步骤**（插入点：`finalize_manifest`+manifest.csv 落盘之后、`plan_slots` 之前，即 `log "清单: ... → $MANIFEST_CSV"` 行后）：
   ```bash
   # 参数解析区新增：
   --depscan)    DEPSCAN=1 ;;
   # 常量区新增： DEPSCAN=0
   # 清单落盘后新增（plan_slots 前）：
   if [ "$DEPSCAN" -eq 1 ]; then
     depscan_manifest
   fi
   # 新函数：
   depscan_manifest() {
     local py sc
     py="$(command -v python3)" || { warn "--depscan 跳过（无 python3）"; return 0; }
     sc="$NEXUS_HOME/tools/depscan.py"; [ -f "$sc" ] || sc="/tmp/depscan.py"
     [ -f "$sc" ] || { warn "--depscan 跳过（depscan.py 不存在）"; return 0; }
     "$py" "$sc" --manifest "$MANIFEST_CSV" --top 20 \
        --extra-root "$STAMPDIR/extracted/__nested__" \
        --json "$STAMPDIR/depscan.json" > "$STAMPDIR/depscan.txt" 2>&1 \
        || { err "depscan 执行失败（仅告警，不中断测试）"; return 0; }
     log "depscan 报告 → $STAMPDIR/depscan.txt + depscan.json"
     # summary 注入两行计数（真实模式退出码不变；--depscan-strict 可选扩展：B/C 非空 exit 3）
   }
   ```
   语义：纯前置分析，恒不改变既有退出码；depscan.py 建议固化到 tools/（代码本轮在 /tmp/depscan.py，774→现版约 470 行，纯 stdlib+pyyaml）。
2. **expand_nested_packs 盲区修复**：内层清点从 `/mods/*.jar` 扩到 `/mods/*.(jar|zip)`（b174 有 15 件 zip 格式服 Mod）+ 递归收 `plugins/*.jar`（6 件 Bukkit 插件）；同时对 `org/bukkit/` 且 >5000 条目的 jar（174Bukkit.jar）按 server-core 显式排除、不占槽位（Multiplayer 根下的 Bukkit_1060_OverrideAPI 保持占位——它是 mods/ 加载 shim）。
3. **EcosystemDetector 回流机会**：本轮 68 件 beta-server（mod_\*.class）+ jar-in-jar provides + "dependancies" 拼写 + server-core 识别四个判定面均以真实语料闭环（/tmp/depscan.py 独立实现验证），建议 R3 后续将 beta-server 分支与 jar-in-jar 语义回流 ModScanner/EcosystemDetector（candidate→verified）。

## 进展日志
- 定位解包产物：/tmp/nexus_modpack LATEST→20270101_113742（real 模式、7 卷全解包、manifest 79 行/78 槽位）。
- 编写 /tmp/depscan.py（判定链对齐 EcosystemDetector + beta-server/jar-in-jar/server-core 扩展），两轮修正：in_manifest 解析、174Bukkit.jar 服务器核心排除、jar-in-jar 提供集。
- 全集跑通：100 文件 / 99 mod 身份 / 3 组 + GLOBAL-UNION 三清单落盘 /tmp/depscan_out/。
- 风险深化：mod_\* 引用闭环（impallocator→mod_SolarStove、PortalGun Bukkit.zip→mod_PortalGun_world 两处未解析）、7 组重叠类 CRC 比对。

- STATUS: DONE
