# Round 5 Agent SA-5.12 — R5-12 modpack REQUESTS 消账与闭环

- Task ID: R5-12
- Created: 2026-06-30
- STATUS: DONE

## 消账表（R4-6 REQUESTS 全 5 条 + 主任务 4 项）
| # | R4-6 REQUESTS | 处置 | 状态 |
|---|---|---|---|
| 1 | 真跑排序：no-entrypoint 与「预期FAILED:缺依赖」分口径 | runner v9.9：per-slot 回显/失败明细加 `[预期FAILED:缺依赖]`（depscan B/F 清单集合命中）与 `[NO-ENTRYPOINT]`（.out 含 "no entrypoint in metadata"）标注；summary failed 行拆分 expected/no_entrypoint/needs_fix；退出码语义不变（真跑失败仍 exit 1）。未跑 --depscan 时标注自然降级关闭 | ✅ |
| 2 | EcosystemDetector 回流（candidate→verified） | 名下无 src → 分析闭环：四判定面 grep 实证均不在 src（beta-server mod_\*.class 分支、jar-in-jar「provides」语义〔JarJarExtractor 仅运行期提取〕、"dependancies" 拼写〔LegacyRedirectTable 仅 "dependencies"〕、server-core 识别）——已由 depscan 以 b174 真实语料闭环验证，回流建议见 REQUESTS#1（含文件级落点） | ✅（建议转交） |
| 3 | 残余盲区（SP 77 件 + FixModsFolder） | 复核：SP 77 件（67 zip + 10 jar）确在嵌套嵌套 `Singleplayer/Beta 1.7.4 PRE3.1 Modpack.zip` 内；FixModsFolder=松散类 `net/minecraft/server/mod_FixModsFolder.class`（+$outHook）非 jar/zip，depscan 只走 jar/zip 不入扫描。维持有意保留（服务器侧槽位语义），扩展方法=expand_nested_packs 同款再展一层 | ✅（记账） |
| 4 | zip 数对账（R3-14 记 15 vs R4-6 实证 14） | 定案：14 = `Multiplayer/mods/*.zip`；第 15 件 = `Singleplayer/Beta 1.7.4 PRE3.1 Modpack.zip`（SP 容器，R3-14 快照全树 find 含之）。以本轮 manifest.csv（98 槽 = 46 jar + 14 zip + 6 plugins + 32 standalone/顶层）为准 | ✅ |
| 5 | --depscan-strict 可选门禁 | opt-in 落地：`--depscan-strict`（隐含 --depscan）B(missing_deps)+F(beta_class_refs) 非空 → exit 3；fail-closed（strict 而 depscan 数据缺失亦 exit 3）；优先级高于真跑失败 exit 1；默认关闭恒不改退出码 | ✅ |
| 主-2 | 预期 FAILED 类别语义完善 | 同 #1（depscan 报告「预期 FAILED:缺依赖」槽位在真跑结果标注，不计入 needs_fix 口径） | ✅ |
| 主-3 | F 清单深化：14 zip 类引用静态可达 + 跨 zip 依赖图 + 组包建议 | depscan.py 新增 F2 段（详见下）+ JSON `beta_cross_zip_graph` | ✅ |
| 主-4 | dry-run 全量回归 98 槽 exit 0 | ✅（输出见下） | ✅ |

## F2 跨文件可达性 + 组包建议（depscan.txt F2 段，14 zip 槽逐槽）
- **自含 11 件**（单槽可加载）：BuildCraft_bukkitbuild_6(self×5)、ExtraBuildCraftPipes、HellishRecipes、MFR_Rubber_Addon、MoreWoolBukkitv3.12、RedstonePipes、Wireless_Redstone_ali4z、Xyzzys_tweaks_recipe_patch、UltimateRecipeBook、impfan、nerds。
- **跨文件依赖 2 件**：
  - `impallocator_v0.1.4~bukkit.zip`：跨文件→mod_AetherExpansion(Aether Expansion jar)/mod_AetherMp(AetherMP jar)/mod_ChargingBench(Charging Bench jar)/mod_IC2Mp(IC² jar)/mod_IC2_AdvMachine(Advanced Machines jar)；**缺失 mod_SolarStove**（预期 FAILED:缺依赖，包内确无——R4-6 检索结论维持）。
  - `randomiteimp_v0.1.1~bukkit.zip`：跨文件→mod_Exploration(Project Red World jar)/mod_IC2Mp(IC² jar)。
  - `PortalGun Bukkit.zip`：self mod_PortalGun，**缺失 mod_PortalGun_world**（预期 FAILED:缺依赖）。
- **组包建议（连通分量，2 个多文件舱组）**：
  - **舱组 A（17 文件，IC²/Aether 生态簇）**：Advanced Machines | Aether Expansion | AetherMP | Charging Bench | Colored_Glass | Cosmetic Blocks | IndustrialCraft²-bukkit1060 | IronChests | MoarIC2Armor | MoonModMP | MoreICTools | **MoreWoolBukkitv3.12.zip** | Nether Ores Remake | Paxels_For_AetherMp | Project Red World | **impallocator zip** | **randomiteimp zip** —— 必须同舱加载。
  - **舱组 B（2 文件）**：Seasons_Bukkit.jar | XieFarmingCooking_Bukkit.jar（mod_seasons 引用）。
- F 清单口径不变（total 2：SolarStove/PortalGun_world）；F2 修复了 server-core 类基线一处潜在缺陷（scan_archive server-core 分支 classes=空集致「池含内嵌 mod_*」从未生效——现从 evidence 解析入池；本轮输出无差异，因无 beta 引用命中 16 个内嵌 mod_*）。

## 实施明细（名下两文件）
- `scripts/modpack_test_runner.sh` v9.8 → **v9.9**：--depscan-strict / is_expected_failed / slot_failure_tag（优先级 预期FAILED > NO-ENTRYPOINT > 需修复）/ merged_slot_report+failed_summary+summary 三处口径标注拆分 / strict 门禁（exit 3, fail-closed）。
- `scripts/depscan.py`：scan_archive 统一 own_mods/mod_refs 计算（含带元数据 jar——Aether Expansion 引 mod_MoreWoolColor、Seasons_Bukkit 供 mod_seasons 等此前被 beta-eco 口径漏掉的跨文件边）；F2 四分类（self/cross/core/missing）+ union-find 连通分量；file_refs 键升格 (group,basename)。
- 验证：bash -n + py_compile + 5 组定向行为测试（T1 impallocator→`[预期FAILED:缺依赖]` needs_fix=0；T2 no-entrypoint 文本→`[NO-ENTRYPOINT]` needs_fix=0；T3 rc=7 无标记→needs_fix=1；T4 dry-run+strict→exit 3；T5 未跑 depscan→标注降级关闭，exit 1 不变）+ 全量回归（下）。

## dry-run 全量回归（v9.9，98 槽，--depscan；私有 workbase /tmp/nexus_modpack_r5_12 避让 SA-5.7 运行与共享锁）
```
=== FAILED 归纳 (top 10) | 槽位失败 0/98（预期FAILED:缺依赖 0 / NO-ENTRYPOINT 0 / 需修复 0） | literals: VerifyError APPLICATION_ERROR ===
--- 退出码统计 ---
  rc=0 ×98
=== RUN SUMMARY ===
mode=dry-run host=1.20.1 extractor=py7zr jobs=1
volumes=7(extracted) mods-dir=none
manifest_entries=98 duplicates=1 slots=98 waves=98
depscan: missing_deps=3 beta_class_refs_missing=2 expected_failed_missing_dep=5
depscan: duplicate_modids=2 version_conflicts=2 class_conflicts=3986
dry_run_jvm_started=0（本轮基础设施建设；真实测试由主代理统一调度）
EXIT=0（[MODPACK-SLOT] queued ×98 对账一致；与 R4-6 基线全指标零回归）
```

## REQUESTS
1. **EcosystemDetector 回流落点（承 R4-6 #2，仍未落地）**：四判定面建议回流 src/nexus/load/EcosystemDetector.java 指纹表（candidate→verified，语料=b174 68 件 beta-server）——① beta-server 分支（net/minecraft/server/mod_\*.class → modid=类简名，当前 grep 0 命中）；② jar-in-jar provides 语义（JarJarExtractor.java 已有运行期提取，缺「id 计入 provided」闭包面）；③ mcmod.info "dependancies" 拼写容忍（LegacyRedirectTable.java:215 仅 "dependencies"）；④ server-core 识别（org/bukkit/ 且 >5000 条目 → 类基线非模组）。名下无 src，转交持有者。
2. **组包建议消费**：舱组 A（17 文件）若做同舱/多模组联测（超出单槽 ClientHarness 语义），可按 F2 连通分量分舱；mod_SolarStove/mod_PortalGun_world 需外部补齐后 impallocator/PortalGun Bukkit.zip 才能闭环入舱。
3. **SP 客户端包展开（可选）**：如需 SP 侧 77 件入槽，方法同 expand_nested_packs 再展一层（嵌套嵌套 zip）；本轮维持有意保留。
4. **174Bukkit.jar 内嵌 16 mod_\***：当前无 beta 文件引用命中（全未解析引用只有 SolarStove/PortalGun_world）；若后续发现核心常驻类引用，F2 已按 core 分类单列（不需同舱）。

## 进展日志
- 先做分析型消账（#2/#3/#4 证据复核：SP 77=67zip+10jar、FixModsFolder 松散类、15th zip=SP 容器、src 四判定面 0 命中）+ F2 原型分析（三分类+连通分量）。
- 等待 SA-5.7 runner 运行窗口（ps 轮询至 0 进程）后落 v9.9 编辑；depscan F2 与 strict/标注全链路验证。
- 全量 dry-run 98 槽 EXIT=0 零回归；T1–T5 定向行为测试全过。

- STATUS: DONE
