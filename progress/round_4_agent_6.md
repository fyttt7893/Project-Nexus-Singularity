# Round 4 Agent SA-4.6 — R4-6 modpack runner 盲区修复 + depscan 落地

- Task ID: R4-6
- Created: 2026-06-30
- STATUS: DONE

## 目标（承接 R3-14 REQUESTS）
1. 落地 --depscan patch 到 scripts/modpack_test_runner.sh（解包后自动跑三清单，报告进 STAMPDIR）。
2. 盲区修复：zip 服 Mod + plugins 入槽（expand_nested_packs 扩 /mods/*.(jar|zip) + plugins/*.jar；server-core 排除）。
3. mod_SolarStove 缺失检索 + depscan 报告标注「预期 FAILED：缺依赖」类别。
4. dry-run 全量回归 + --limit 4 真跑（JVM 级探测）。

## 交付物（均名下）
- `scripts/depscan.py`（自 /tmp/depscan.py 迁入仓库，621 行；新增 F 清单 + 预期 FAILED 标注）
- `scripts/modpack_test_runner.sh` v9.7 → **v9.8**（--depscan + expand_nested_packs 盲区修复）

## 实施内容
1. **--depscan 落地**（REQUESTS#1）：参数 `--depscan`；函数 `depscan_manifest`（查找顺序 仓库 scripts/ → tools/ → /tmp/depscan.py；--manifest + --extra-root `extracted/__nested__` + --top 20 → STAMPDIR/depscan.txt + depscan.json）；插入点=清单落盘后、plan_slots 前；纯静态 0 JVM，执行失败仅告警，恒不改退出码；summary 注入两行计数（DEPSCAN_LINE1/2）。
2. **盲区修复**（REQUESTS#2）：expand_nested_packs 内层清点 `/mods/*.(jar|zip)`（实测 14 件 zip 服 Mod——R3-14 记 15 件，差异为其快照含 Singleplayer 容器 zip 或另一解包；本轮全树 find 实证 mods/ 下 14 zip）+ 递归收 `plugins/*.jar`（6 件 Bukkit 插件）；server-core（org/bukkit/ 且 >5000 条目）显式排除不占槽（本轮实测命中 0 次——174Bukkit.jar 位于 Multiplayer/ 根不在 mods|plugins 内，排除逻辑为防御性护栏）；kind 列按实际扩展名写 zip/jar；幂等（新时间戳目录 + extractall 覆盖语义）。
3. **depscan 新增 F 清单 + 预期 FAILED 标注**：B 清单（元数据级缺依赖）逐条标 `[预期FAILED:缺依赖]`（JSON 字段 expected；单槽位真跑预期 FAILED(loader)，非崩溃语义）；新增 F 清单=beta 服 Mod 类引用闭环（.class 常量池 mod_* 记号〔`/`、`.`、裸前缀三形态〕vs 包内 mod 类池〔含 server-core 内嵌 16 个 mod_*〕）——实测 2 条：`impallocator_v0.1.4~bukkit.zip → mod_SolarStove`（首炸候选，与 R3-14 一致）、`PortalGun Bukkit.zip → mod_PortalGun_world`；`expected_failed_missing_dep_total=5`（3 元数据 + 2 类引用）。
4. **回归对账**：新旧 depscan 全集指标完全一致（files=100 mods=99 groups=3；b174 68 唯一 id；class_conflicts_total=3986 含 slimefun 同字节 3934；missing=3/conflict=2/dup=2）——迁移零回归。

## mod_SolarStove 检索结论
- **包内确无**：b174 全树（MP+SP 双侧）唯一痕迹为配置文件 `Multiplayer/config/net.minecraft.server.mod_SolarStove.cfg`（idStoveIdle=147/idStoveActive=105）+ `ModLoader.cfg` `net.minecraft.server.mod_SolarStove=on`；无任何 jar/zip 含 mod_SolarStove 类（Advanced Solar Panel 仅 mod_AdvancedSolarPanel；174Bukkit.jar 内嵌 16 个 mod_* 亦无）。SP 侧 `.minecraft/mods/` 77 件同样无此 mod，仅 config 残留。
- **独立发布坐标**：WebSearch 4 轮（"mod_SolarStove IC2 forum"/"Solar Stove bukkit 1.7.3"/"SolarStove minecraft mod"/"impallocator impfan IC2"）**无独立发布直链**。最接近线索（仅记录，不下载执行）：
  - technicpack The Industry Pack (Beta 1.7.3)：https://www.technicpack.net/modpack/the-industry-pack-beta-173.1713118（同生态 b1.7.3 科技整合包，或含之）
  - Advanced Solar Panels（curseforge/minecraft/mc-mods/advancedsolarpanels）**非同物**（包内已有 mod_AdvancedSolarPanel）
  - 结论：维持「预期 FAILED：缺依赖」，不外采。
- **JVM 级实证**：`--wave 78 --limit 1` 单槽探测 impallocator → rc=1 `verdict=RECOGNIZED_ISOLATED`（"no entrypoint in metadata"）——沙箱隔离先于类初始化，mod_SolarStove NCDFE 不会在单槽语义触发，证实该槽位预期结果=FAILED(loader) 而非崩溃。

## 运行输出（关键段）

### dry-run 全量回归（78+新增槽位）
```
[INFO] 嵌套整合包展开: Beta 1.7.4 PRE3.1.zip → 66 个内层 mod 文件入清单（mods jar/zip + plugins jar；server-core 排除 0）
[INFO] 嵌套整合包展开: BetaHorizonsPack-alpha-0.0.11.zip → 24 个内层 mod 文件入清单（mods jar/zip + plugins jar；server-core 排除 0）
[INFO] 嵌套展开完成: 2 个整合包, 90 个内层 mod 文件入清单
[INFO] depscan 报告 → /tmp/nexus_modpack/20270101_124722/depscan.txt + depscan.json
=== RUN SUMMARY ===
mode=dry-run host=1.20.1 extractor=py7zr jobs=1
manifest_entries=98 duplicates=1 slots=98 waves=98        ← 78 + 14 zip 服 Mod + 6 plugins
depscan: missing_deps=3 beta_class_refs_missing=2 expected_failed_missing_dep=5
depscan: duplicate_modids=2 version_conflicts=2 class_conflicts=3986
dry_run_jvm_started=0
EXIT=0
```

### --limit 4 真跑（JVM 级 ClientHarness 单模组探测）
```
SLOT-0001 rc=1  Advanced Machines Port MP Bukkit v0.2.1.jar   （RECOGNIZED_ISOLATED: no entrypoint in metadata）
SLOT-0002 rc=1  Advanced Solar Panel B1.7.3 Bukkit MP port v0.2.4.jar（同上）
SLOT-0003 rc=1  Advize Curtains Bukkit.jar                       （同上）
SLOT-0004 rc=0  Aether Expansion Mp_AnvilCompat.jar              （FUNCTIONAL）
=== RUN SUMMARY ===
mode=real ... selected=4/98 (limit=4 wave=0) executed=4 functional=1 failed=3
manifest_entries=98 duplicates=1 slots=98
depscan: missing_deps=3 beta_class_refs_missing=2 expected_failed_missing_dep=5
process_cleanup_leftover_clientharness=0
exit 1（存在失败槽位——设计语义）
```

### 追加定向探测（JVM 级）
- `--wave 78 --limit 1` impallocator（mod_SolarStove 首炸候选）：rc=1，RECOGNIZED_ISOLATED（隔离先于初始化，无 NCDFE）→ 证实「预期 FAILED」标注。
- `--wave 20 --limit 1` ClearLag.jar（新增 plugin 槽位）：rc=0 FUNCTIONAL，`verdict=NEXUS_LOADED: me.MineBuilders.LaggClear.LaggClear -> instantiated`——新入槽插件全链路可探测可执行。

## 新槽位统计
| 项 | 数值 |
|---|---|
| 原槽位 | 78 |
| + zip 服 Mod（b174 Multiplayer/mods/*.zip） | 14 |
| + Bukkit 插件（b174 Multiplayer/plugins/*.jar） | 6 |
| **新槽位总数** | **98**（duplicates=1 沿袭 slimefun sha8） |
| b174 组内 mod 文件 | 46 jar + 14 zip + 6 plugins = 66 |
| depscan 预期 FAILED（缺依赖） | 5（morph/portalgun×3 元数据级 + impallocator/PortalGun Bukkit.zip 类引用级） |

## REQUESTS
1. **主代理真跑排序**：b174 beta-server 系 nometa 服 Mod 在单槽 ClientHarness 探测下普遍 `RECOGNIZED_ISOLATED`（no entrypoint）→ rc=1，与缺依赖无关（SLOT-0001~0003 实证）；真跑结果归纳时建议把「no entrypoint in metadata」列为独立类别，勿与「预期 FAILED：缺依赖」（depscan.txt F/B 清单）混淆。
2. **EcosystemDetector 回流**（承 R3-14 #3，仍开放）：beta-server 分支（mod_*.class 约定）、jar-in-jar provides、"dependancies" 拼写、server-core 识别四判定面已由 scripts/depscan.py 闭环验证，建议回流 ModScanner/EcosystemDetector（candidate→verified）。
3. **残余盲区（有意保留）**：b174 Singleplayer 客户端包 77 件 SP mod（嵌套嵌套 zip，depscan on-disk-only 已读）与 `mods/FixModsFolder` 松散类（mod_FixModsFolder）未入槽——服务器侧槽位语义下不属本轮范围；若后续需「客户端包展开」再扩展（方法同本轮 expand_nested_packs）。174Bukkit.jar 维持 server-core 排除（类基线）。
4. **zip 数对账**：R3-14 E 清单记 15 zip，本轮全树实证 14（差异疑似其快照含 Singleplayer 容器 zip）；主代理对账时以本轮 manifest.csv（98 槽位）为准。
5. **--depscan-strict 扩展**（可选，R3-14 遗留）：若主代理需要 B/F 非空即 exit 3 的严格门禁，可在 depscan_manifest 尾部加 `--strict` 分支；本轮维持恒不改退出码语义。

## 进展日志
- 确认 /tmp/depscan.py + /tmp/depscan_out/ 仍在（沙箱未回收）；20270101_113742 解包树已被 --keep 清掉，但 121415/121421 两个同源 run 在（b174 盲区实证基于 121421）。
- 迁移 + 扩展 depscan（B 清单标注、F 清单类引用闭环、MODREF_RE 三形态：`/mod_`、`.mod_`、裸前缀）。
- runner v9.8：--depscan 参数/函数/summary 注入 + expand_nested_packs mods zip + plugins 递归 + server-core 排除。
- 回归：dry-run 98 槽位 EXIT=0；--limit 4 真跑 3 失败 1 过（0 残留进程）；定向 impallocator（预期 FAILED 实证）+ ClearLag（FUNCTIONAL）。

- STATUS: DONE
