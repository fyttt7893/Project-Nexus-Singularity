# Round 8 — Agent 14（SA-8.14）文档同步 Round 8（Round 7 成果入档）

- 代理：SA-8.14（v9.7 Round 8）　日期：2027-01-02　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（本任务纯 Python/文本，未起 JVM）
- 拥有文件（仅改这些）：`CHANGELOG.md` / `DOCUMENTATION.md` / `ANALYSIS_REPORT.md` / `docs/**` + 本进度文件
- 约束遵守：**未改 `src/` / `scripts/` / `results/`**（`tools/ast_report.json` 为 `verify_docs.py` 复算副产物重写，非手改）；零 git 写操作（仅 `git log` / `git show --stat` / `git status` 只读）；未启动任何游戏进程（只运行 `tools/verify_docs.py` 与只读 `unzip -l` / `ls` / `rg`）。

## STATUS

**DONE**——① CHANGELOG v9.7 补「Round 7 完成」段（15 子代理一行摘要 + 组件池 66→124 + 3 CraftBukkit 桩级联修复 + SA-7.1 超时落码入树如实注记 + R7-13 REQUESTS 五项对账 + Round 8 复测观察点）+ 标题翻「Round 1..7 完成（累计 110 子代理）… Round 8 进行中」；② `python3 tools/verify_docs.py --fix` 终跑 `updated 6 metrics, missing=0`，rc=0（入档前只读基线 `checked=399 references, missing=0`；终跑 `checked=485 references`）；③ DOCUMENTATION / ANALYSIS_REPORT / docs 同步 Round 7 终态与 Round 8 快照口径；新建 `docs/round7_rootfix_map.md`。

| 任务要求 | 结果 |
|---|---|
| CHANGELOG v9.7 补 Round 7 完成段（15 子代理一行摘要） | ✅ 新增于 Round 6 集成侧段之后、v9.6 之前；头段（15/16 + commit `9b45f65` 10:52Z，151 文件 +15906/−371 + 累计 110 口径注记 + 交付级别 + dist 10:49Z 实查 + 双端/混沌未复测边界）+ SA-7.2..SA-7.16 逐条一行 + 集成侧段 |
| 组件池 66→124 | ✅ SA-7.15 条：新增 58（56 主下载 + 2 依赖回填）、34 个含 plugin.yml、`dual_end_plan.py --dry-run` 59/59；DOCUMENTATION 终态指标增量来源注明含 58 个二进制 jar |
| 3 CraftBukkit 桩级联修复 | ✅ SA-7.16 条 + 集成侧段：`ServerLevel` +implements `WorldGenLevel` + `TransformerGeneratorAccess` / `TransformerLevelAccessor` / `BlockStateListPopulator` 由 `extends` 改 `implements`，由主代理集成落地（`git show --stat` + `rg` 实查），SA-7.16 overlay 4 token 验证 30/0 + 13/0 + 7/0 |
| `verify_docs.py --fix` 回填 missing=0 | ✅ 见 VERIFY |
| 禁止项 | ✅ 未改 src、未 git commit、未启动游戏 |

## CHANGES

1. **`CHANGELOG.md`（v9.7 节）**
   - 标题行：`Round 1/2/3/4/5/6 完成（累计 96 子代理）… Round 6 修复尚未复测 · Round 7 进行中` → `Round 1/2/3/4/5/6/7 完成（累计 110 子代理，主代理集成 commit 9b45f65 口径）… 混沌主线 16 轮完成（旧 dist 基线；新 dist 复跑 10:53Z 于 F9 门禁因 /tmp 满失败、未入轮）… Round 6/7 修复尚未复测 · Round 8 进行中`。
   - Round 6 段三处 **Round 8 补注**：SA-6.4 `ChatColor.MAGIC`（→ SA-7.4 已集成，下一缺口 `Material.isTransparent()`）、SA-6.6 `Registry.key()`（→ SA-7.5 已集成，两链 NSME 消失）、集成侧段尾（Round 7 已完成 15/16；七条观察点全部仍未核对，混沌 10:53Z 预检失败）。
   - 新增 **「Round 7 完成」段**（头段 + 15 条 SA 行 + 集成侧段，约 18 行）：如实标注 **SA-7.1 超时未交进度档**、其 Jade 十项落码已随 `9b45f65` 入树但不计入 15/16、Round 8 重派核验；**累计 110 为主代理 commit 口径**（96 + 15 逐档相加为 111，差额 1 未存证）；**混沌 10:53Z 复跑失败事实**（v8 阻断验收 13/13 PASS → F9 安装器门禁 `/tmp` No space left on device，未入轮；`results/master_v8.log` 已被覆盖；`results_pre_r7/` 快照 10:21Z 在位）；集成侧段含 R7-13 REQUESTS 五项对账与 Round 8 复测观察点（各槽预期证据行）。
2. **`DOCUMENTATION.md`**
   - §2 架构表：`nexus.forge` 行补逐处理器总线路由（SA-7.3）；`nexus.load` 行 `EntrypointInvoker` 补客户端生命周期预注入（SA-7.6）；`nexus.translate` 行补 [B] Spigot 类名表（SA-7.7）/ [D] Holder 包装桥（SA-7.9）/ `NsmeBridgeConsumption.predefineIntoClientLifecycle`。
   - §5.4：新增「v9.7 Round 7 集成后状态」段（dist 10:49Z 实查 / 双端仍 09:32Z / 混沌 10:53Z F9 失败 / `results_pre_r7` / 验收链三项变更 / 复测前释放 /tmp）。
   - §5.5：新增「Round 7 完成（SA-8.14 入档）」段（主线五类 + 验证边界 + GUI 证据不受影响）。
   - 终态指标：锚点口径翻 **v9.7 Round 8 快照**（Round 7 集成值 31757/1583/25776/4398/7824 作历史；入档 `--fix` 时 Round 8 并行落码漂移如实），Round 7 快照降为历史；红项状态补「Round 7 在途红项亦已归零（10:48Z）」；历史行把 v9.6 Round 7 集成值加 `v9.6` 限定（避免与 v9.7 Round 7 混淆）并补 Round 7 集成值；增量来源补 Round 7 集成（+15906/−371，含 58 个组件池 jar）。
3. **`ANALYSIS_REPORT.md`**
   - §6 第 5 条：Round 8 快照 + Round 7 在途红项归零；第 6 条追加 Round 8 补注（Round 6/7 均未重跑 dual_end；`[1-RCON]` / `[EVIDENCE:rcon]` 待真实跑；bare literal 桥边界）；第 7 条追加 Round 8 补注（混沌 10:53Z F9 失败细节 / `master_v8.log` 被覆盖 / `summary.csv` 仅表头 / `failures.txt` 删除 / `results_pre_r7` / functional_delta 折叠口径 / SANDBOXED 计桶 / round_4 缺 verify.txt）；第 8 条追加 **Round 7 处置回填**（七项缺口 → 对应 SA）；第 9 条追加 SA-7.14 口径层；**新增第 10 条「Round 7 修复的验证边界」**（(a)–(g) 七项如实边界：`clientSetupHandlers>=1` 未达成 / VanillaGuiLayers 9 常量知识面 / Spigot 表不在 dist 且同名异指未收 / CraftServer 本在 api jar / `UnbakedGeometryLoader` 有意未建 / 级联由主代理落地且 inheritance-gaps 仍旧 / SA-7.1 无存证）。
   - §7 语料：`scripts/` 行补 build_fatjar / dual_end runner / verify_round / functional_delta / fetch_more_components；`docs/` 行补 round7_rootfix_map.md；`data/` 行补组件池 124 + manifest_supp + Spigot 类名表（运行期装载）；新增 `results_pre_r7/` 行。
   - 终态指标注：Round 8 快照 + Round 7 集成值历史 + 红项归零 + Round 7 集成增量。
4. **`docs/round7_rootfix_map.md`（新建）**：§1 验证边界表；§2 15 项交付 → 修法 → 证据 → 残余/下一缺口（归属文件）；§3 09:32Z 失败队列 7 槽 + Mekanism 客户端的 Round 7 推进表；§4 R6-16-3 八项 / R7-13 五项对账；§5 Round 8 复测观察点 9 条（预期证据行）；§6 开放缺口清单（按归属文件，供 Round 8 派单）。
5. **`docs/round6_rootfix_map.md`**：新增 §6「Round 7 处置指针」（七条观察点全部仍未核对）。
6. **`docs/round5_mainline_analysis.md`**：§6 尾追加 Round 8 补注（Round 7 已完成 15/16，7/14 仍为最新双端数字）。

## VERIFY

- 证据来源（全部只读）：`progress/round_7_agent_{2..16}.md` 全文逐份阅读（15 份；SA-7.1 无进度档）；`git log --oneline -8` / `git show --stat 9b45f65`（151 files, +15906/−371；含 SA-7.1 的 `HitResult` / `FormattedText` / `Component` / `LockCode` 等文件与 58 个组件池 jar）；`git log -1 -- src/net/minecraftforge/fml/ModContainer.java`（getModInfo 由 v9.6 Round 9 `a0cbc7e` 落地）；`ls -la --time-style=full-iso` 实查 `dist/*.jar`（10:49Z）/ `results/dual_end/summary.json`（09:32:45Z）/ `results/master_v8.log`（10:53:53Z，内容为 F9 失败预检）/ `results/round_16/verify.txt`（08:24Z）/ `results_pre_r7/`（10:21Z，16 轮目录）；`df -h`（rootfs 96%，/tmp 约 402MB 可用）；`unzip -l` 实查 fat / universal（Round 7 新类在位、log4j 计数 0、Spigot 表不在 dist）；`rg` 实查级联（`ServerLevel implements WorldGenLevel` + 3 个 CraftBukkit 桩 `implements`）与残余状态（`Material.isTransparent` 缺 / `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS` 缺 / `HitResult` 已去 extends / `FormattedText` interface）；`ls data/component_pool/*.jar | wc -l` = 124。
- 文件引用预检：拟引用的 36 条 `src/` / `scripts/` / `dist/` / `data/` / `docs/` 路径逐条 `[ -e ]` 核对；已移除的 6 份 `ModelEvent` 平铺件不写作 `src/` 路径（避免引用不存在）。
- `python3 tools/verify_docs.py`（入档前只读基线）：`checked=399 references, missing=0`（17.7s）。
- `python3 tools/verify_docs.py --fix` 三次：
  - ① `updated 8 metrics, missing=2`——两处均为本代理文本问题：`dist/lib/log4j-api-2.22.1.jar`（真实文件名为 `dist/lib` 内 `log4j-api.jar`，改为非路径写法）；ANALYSIS §7 语料块内 `scripts/functional_delta.py --old results_pre_r7` 被语料查证当作目录（改为无前缀写法）。同次 Round 8 并行落码漂移回填：methods 31757→31834 / recorded 25776→25821 / handwritten 4398→4430 / files 7824→7826。
  - ② `updated 6 metrics, missing=0`，rc=0（methods →31836 / recorded →25822 / handwritten →4431）。
  - ③ **终跑 `updated 6 metrics, missing=0`，rc=0**（11:09Z：methods →31849 / recorded →25828 / handwritten →4438）。
- **漂移如实**：② 之后只读复核 `checked=485 references, missing=6`（全部为 methods.total / recorded / handwritten 三指标 ×2 文档的 Round 8 并行落码漂移，`git status` 可见 `RandomSource` / `HumanoidModel` / `PlayerModel` / `Registries` / `ResourceKey` / `BuiltInRegistries` / `MappedRegistry` / `gate_literals` / `master_test_runner_v8` 等在途改动——正是本代理 §6 开放缺口清单所列文件）；每次 `--fix` 均能归零，终值随落码持续漂移；终态指标节已注明"以最后一次 `--fix` 回填为准"，集成时由主代理再跑一次 `--fix` 即可。
- 新增文件引用全部在树：终跑 `checked=485 references`，无"文件引用不存在"、无 WARN、无非契约键、语料块 `tools/` / `scripts/` 覆盖断言通过。
- 未运行 `code_review.sh`（门禁 [1/8]/[3/8]/[7/8] 对 Round 8 在途落码可能 FAIL，属落码中间态，非文档面；`tools/ast_report.json` 11:05Z 六类全 0）。

## REQUESTS

1. **R8-14-1（主代理，集成时）**：Round 8 收尾请再跑一次 `python3 tools/verify_docs.py --fix` 回填终值（本代理三次 `--fix` 之间 methods.total 已 31757→31849），并确认 Round 8 在途红项为零（`tools/ast_report.json` 入档时点六类全 0）。
2. **R8-14-2（主代理，复测前置）**：混沌复跑前先释放 `/tmp`（rootfs 96%，10:53Z `mktemp: No space left on device` 使 `scripts/test_installer.sh` 临时目录变量为空、路径塌缩为 `/versions` `/src` 等），并考虑给 `test_installer.sh` 加 `mktemp` 失败即 `exit` 的守卫（当前失败后继续执行产生大量 Permission denied 噪音）；`results/master_v8.log` 已被失败预检覆盖，若需保留旧 16 轮主控日志请从 `results_pre_r7/` 或历史归档恢复口径说明；`results/failures.txt` 已被删除、`results/summary.csv` 仅剩表头（工作树 `git status` 可见），请决定是否还原。
3. **R8-14-3（复测口径）**：以 10:49Z dist 重跑 dual_end 1.21.1 14 槽时按 `docs/round7_rootfix_map.md` §5 九条观察点逐条核对并回填；混沌复跑后用 `python3 scripts/functional_delta.py --old results_pre_r7 --new results --fail-on-regress` 读同判据差分（与 v8_0 对比须 `--fold-loaded`）。
4. **R8-14-4（SA-7.1 重派核验）**：SA-7.1 的 Jade 十项落码已随 `9b45f65` 入树但无进度档 / 冒烟存证；Round 8 重派时请以 Jade-1.21.1-NeoForge 308 类加载冒烟（SA-6.15 口径）复核并补交 `progress/round_8_agent_*.md`，结果回填 `CHANGELOG.md` Round 7 段 SA-7.1 注记。
5. **R8-14-5（`progress/INDEX.md` 属主）**：v9.7 Round 6 / Round 7 / Round 8 进度档均未入 INDEX（INDEX mtime 04:55Z；R7-13-5 重申）；本代理无 INDEX 改动权。
6. **R8-14-6（`docs/inheritance/` 生成器产物）**：`inheritance-gaps.txt` 仍记录 `WorldGenLevel` 的 `[IFACE_CLASH]` 与 `ServerLevel` `[SUPER_CONFLICT] extends WorldGenLevel`（SA-7.16 REQUESTS #5），属 StubGenerator 产物，须随全量重生成同步而非手改；本代理未动。
7. **R8-14-7（部署注记，非缺陷）**：Spigot 类名表 `data/mappings/spigot_class_names.properties` 不在 dist 内，运行期按 `-Dnexus.spigotClassNames` > mappings 同目录 > `nexus.home|user.dir` 下 `data/mappings/` 装载（SA-7.7）；dual_end / 混沌以仓库根为 cwd 可命中，若在其他 cwd 部署需显式指定，否则该链静默关闭（Dynmap owner 泄漏回归）。
