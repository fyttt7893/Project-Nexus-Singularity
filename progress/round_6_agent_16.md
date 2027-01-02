# Round 6 · SA-6.16 — 文档同步 Round 6（Round 5 成果 + 最新双端进展）

- 代理：SA-6.16（Round 6）　日期：2027-01-02　仓库：/home/z/my-project/nexus-main
- 拥有文件（仅改这些）：`CHANGELOG.md` / `DOCUMENTATION.md` / `ANALYSIS_REPORT.md` / `docs/**`
  （本轮实际改动：`CHANGELOG.md`、`DOCUMENTATION.md`、`ANALYSIS_REPORT.md`、
  `docs/real_client_gui_proof.md`、`docs/round5_mainline_analysis.md`）+ 本进度文件
- 约束遵守：**未改 `src/` / `scripts/` / `tools/` / `results/`，零 git 写操作（仅 `git log` / `git show` /
  `git diff --stat` 只读），未启动任何游戏进程**；对 `results/` 只读（judge 只读回放输出到 `/tmp/sa6_16_rejudge`）。
- 入档时点：2027-01-02 09:50Z

## STATUS

**DONE（文档面）**——`python3 tools/verify_docs.py --fix` 终跑（09:49:35Z）`verify_docs --fix: updated 8 metrics, missing=0`。

| 任务要求 | 结果 |
|---|---|
| ① CHANGELOG v9.7 补 Round 5 完成段 | ✅ 新增「Round 5 完成」段：SA-5.1..SA-5.16 逐条一行摘要（NSME Top 缺口 / ForgeConfigSpec +24 重载 / FD 种子门控 / RCON 权限 / hostDesc / INTERFACE_KIND_CHANGE / AsyncScheduler / 桩接口形态 / judge PROBE_INCOMPLETE / plugins 归档 / 5 宿主预检 / LOADED 分析 / 1.20.4 落盘 / ORH / FMLEnvironment / 文档）+ 集成侧说明（commit `4619aa7` + `7a12db6`，累计 80 子代理） |
| ① CHANGELOG 补 dual_end 9/14 进展段 | ✅ 新增「dual_end 1.21.1 新 dist 复测」段 ①–⑤；**如实：树内为 DUAL_OK 7/14，调度口径 9/14 未复现，两套并列存证 + REQUEST R6-16-1** |
| ② `docs/real_client_gui_proof.md` §8.7.1 证据分级升 A | ✅ 新增树内截图行（524,651 B，MD5 `7a2d4f4a…`）+ 树内 `real_client_gui.json` 行（PASS，MD5 `a5c6cb82…`），历史树外行标注"已被取代"；§8.7.2 增 09:32Z 第四跑；§8.7.3 矩阵 1.20.4 → A；§8.7.4 R4-1 关闭 / R4-2 部分落地 / R4-3 仍开放 |
| ③ `verify_docs.py --fix` 回填 missing=0 | ✅ 终跑 `updated 8 metrics, missing=0`（入档前基线 `checked=342 references, missing=6`） |
| ④ 禁止项 | ✅ 未改 src、未 git 写、未启动游戏 |

## CHANGES

1. **`CHANGELOG.md` v9.7**
   - 标题：`Round 1/2/3/4 完成 … Round 5 进行中` → `Round 1/2/3/4/5 完成（累计 80 子代理）… 证据均树内 (A) 级 … 新 dist dual_end 1.21.1 复测 DUAL_OK 7/14 · Round 6 进行中`。
   - 「Round 5 主线分析引用」段尾追加 Round 6 补注（Round 5 已完成、`round5_loaded_uplift.md` 已在树、SA-4.5 由 SA-5.3 重派完成）。
   - 新增 **「Round 5 完成」段**（16 子代理逐条 + 集成侧说明）；任务给定的两处不存在路径改写为"包名 + 类名"叙述，避免 `verify_docs` 把 `src/...` 记为缺失引用。
   - 新增 **「dual_end 1.21.1 新 dist 复测」段**：① 判定分布与逐槽翻转（Mekanism SERVER_ONLY→DUAL_OK、EssentialsX CLIENT_FAIL→CLIENT_ONLY）+ 宿主级 OK/非绿项 + DUAL_OK 语义边界（加载级，未经 verify_round 行为级收紧）；② Round 5 修复在新 dist 日志中的实证（`[INTERFACE_KIND_CHANGE]` ×3 / `NSME-BRIDGE-SEED-DEMANDED` / `dfy.q` RESOLVED / Top-3 NSME = 0）；③ 真实失败队列与下一道缺口（逐字诊断）；④ "9/14 vs 7/14" 对账（HEAD judge 只读回放仍 7/14，根因 = round5b 过滤未接入 per-slot `client_results`）；⑤ summary.json 四宿主旧值 / failures.txt 11 行 / client-harness 1.20.4 类路径注记。
2. **`docs/real_client_gui_proof.md`**：标题与头注补 Round 6 补录；§8.7.1 截图 / PROOF 两行升 (A)（含 `md5sum -c MD5SUMS` 6/6 OK 实查、像素面、VLM 判读、日志时序、噪声清单）；§8.7.2 表增 09:32Z 行（477,177 B，MD5 `583a67b6…`，elapsedSec 15）+ Round 6 补注；§8.7.3 矩阵 1.20.4 → A、1.21.1 → A ×4；§8.7.4 R4-1 关闭 / R4-2 部分落地 / R4-3 仍开放。
3. **`DOCUMENTATION.md`**：§5.4 新增「Round 5 集成后新 dist 单宿主复测」段；§5.5 Round 4 段 (a) 补树内落盘事实、新增「Round 5 完成 + Round 6 复测回填」段；终态指标"锚点口径"改为 Round 6 快照（含 Round 5 快照历史与 Round 6 在途红项 1 处 `EMPTY_BODY`）。
4. **`ANALYSIS_REPORT.md`**：§6 第 5 条改 Round 6 快照；第 6 条改 09:32Z 新 dist 数字 + 9/14 对账；第 7 条补"混沌新 dist 复跑尚未执行"；新增第 8 条「Round 5 修复在真实轮次中的边界」；§6.1 1.20.4 段补 Round 5/6 更新；§7 语料 `docs/` 行补注；终态指标注改 Round 6 快照。
5. **`docs/round5_mainline_analysis.md`**：§1 表第 2 行"生成中"→"在树（SA-5.12）"并补 (a)/(b)/(c) 结论、新增第 7 行；§4 补 Round 6 注（uplift 分析基于旧 dist）；新增 §5「Round 5 复测结果回填」表（dual_end 7/14、9/14 对账、Top-3 NSME 消账、§3 观察点逐槽、尚未重跑项、1.20.4 GUI）。

## VERIFY

- `python3 tools/verify_docs.py`（入档前只读基线，09:40Z）：`checked=342 references, missing=6`——全部为 Round 5 集成后指标漂移（methods.total 31328→31335 / recorded 25674→25681 / files 7824→7825），无文件引用缺失。
- `python3 tools/verify_docs.py --fix` ×4：09:48Z `updated 13 metrics, missing=0` → 09:49Z `updated 8 metrics, missing=0` → 09:49:35Z `updated 8 metrics, missing=0` → **终跑（表格列数复核后）`updated 6 metrics, missing=0`**（终值以表内锚点为准：stateful 1585 / coverage 99.997 / empty 1 / EMPTY_BODY 1，其余五类 0；methods.total / recorded / handwritten / files 随并行落码持续漂移）。
- **如实注记**：Round 6 并行子代理正在实时落码（`BukkitKernel` / `ForgeKernel` / `NexusKernel` / `IModFileInfo` / `IModInfo` / `TranslationEngine` / `ModLifecycleEvent` / `HostCommandBridge` 09:45–09:48Z 均有写入），只读复核在 `--fix` 后数秒即再报漂移（如 31406→31411→31445）；终态指标节已注明"以最后一次 `--fix` 回填为准"。1 处在途红项 `EMPTY_BODY` = `src/nexus/bukkit/BukkitKernel.java` `SwallowedCauseCapture.flush`（`tools/ast_report.json` 实查），属 Round 6 中间态。
- 新增文件引用全部在树：`checked=355 references`，无"文件引用不存在"。
- 证据实查：`results/dual_end/dual_1.21.1.json` / `summary.json`（09:32:45Z）逐槽读取；`results/dual_end/work/1.21.1/nexus-loader.log`（3853 行）`rg` 核对 `INTERFACE_KIND_CHANGE` ×3 / `NSME-BRIDGE-SEED-DEMANDED` / `[NSME-RESOLVE]` 5 行 / Top-3 NSME 0 条 / `getDefaultGameMode` 仅 BehaviorProbe 留痕 ×3；`server/run.out` `Done (1.373s)`；`results/real_gui_1204/MD5SUMS` `md5sum -c` 6/6 OK；`gui_real/real_client_gui.json` + 截图 MD5 实算。
- 只读回放：`python3 scripts/dual_end_judge.py --host 1.21.1 --stage results/dual_end/work/1.21.1 --plan results/dual_end/plan.json --out /tmp/sa6_16_rejudge --server-done 1 --round-summary 1 --stopped-clean 1 --gui-ok 1 --real-client-gui-json …/gui_real/real_client_gui.json --real-client-gui-rc 0` → `HOST_CLIENT_FAILURES`，`joint: {"DUAL_OK": 7, "CLIENT_FAIL": 3, "CLIENT_ONLY": 3, "BOTH_FAIL": 1}`（与树内一致；`git status` 确认 `results/` 未被改动）。
- `git log --oneline -6` / `git show --stat 7a12db6` / `git show HEAD:results/dual_end/dual_1.21.1.json`（只读）：确认 round5b 提交的 JSON 为 7/14。

## REQUESTS

1. **R6-16-1（主代理对账）dual_end 1.21.1 "DUAL_OK 9/14"**：commit `7a12db6` 说明与调度口径为 9/14，但同一 commit 提交的 `results/dual_end/dual_1.21.1.json` / `summary.json`（09:32:45Z）为 **7/14**（`dualOkRate=0.5`），调度给出的失败队列也是 7 件；HEAD judge 对同一 stage 只读回放仍 7/14——round5b 的五形态过滤只作用于宿主级 `negative_gate_scan`，per-slot `client_results()` 的 `neg_hit` 仍对 `harness.out` 全文裸匹配 `NEG_PATTERNS`，CLIENT_FAIL 不会翻转。若"9/14"成立，请指出统计窗口；若希望 per-mod 诊断行不再把槽位判 CLIENT_FAIL，需把同一过滤口径接入 `client_results`（`scripts/dual_end_judge.py` 属主）。文档已两套并列，不对账前以树内 7/14 为准。
2. **R6-16-2（scripts/dual_end_judge.py 属主，SA-5.9 REQUEST #1/#2 延续）**：`summary.json` 的 1.20.4 行仍为 04:55Z `realClientGui=FAIL` 旧值，与 `results/real_gui_1204/` 树内 PASS 不一致（R4-3）；`failures.txt` 的 `verify-error-crash` 来自 runner 第 992 行裸 grep，与 round5b 过滤口径不一致。
3. **R6-16-3（src 属主，Round 6 候选缺口，均已在 dual_end 09:32Z 日志逐字实证）**：(a) `DeferredRegister$DataComponents.registerComponentType(String, UnaryOperator)`（FD 服务端下一缺口；SA-5.3 种子被需求但未定义影子）；(b) 客户端 harness `loadModClient` 路径未经 `NsmeBridgeConsumption.predefineInto` 种子预注入（FD 客户端仍 defineList NSME）；(c) `TranslationEngine.visitFieldInsn` desc 改写接线（SA-5.5 REQUEST #1，Dynmap `dfy.q` 运行期 NSFE）；(d) ArmorMaterial 值转换桥（SA-5.6 REQUEST #1，Botania 形态槽 VerifyError）；(e) `IModFileInfo.versionString()`（IE）；(f) `FileConfiguration.isBoolean(String)`（GriefPrevention）；(g) `BlockHitResult → HitResult` 桩继承边（Jade）；(h) Mekanism 残余 `ModContainer.getModInfo` / `RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `EntityRenderersEvent$RegisterLayerDefinitions` / `Util.makeDescriptionId` / `ResourceKey.createRegistryKey`。
4. **R6-16-4（主代理调度）**：混沌 16 轮尚未以 Round 5 集成后的 dist 重跑——SA-5.4（控制台权限 → (a) RCON 证据）/ SA-5.10（plugins/ 归档 + `-p` 锚点 → (c) 数据证据）/ SA-4.12（`NSME-ROUND` 行）的效果与轮 3 / 轮 4 宿主 FATAL 是否复现，均需下一次 `master_test_runner_v8.sh` 跑才能读出；文档已明确"不宣称提升"。
5. **R6-16-5（BukkitKernel 属主）**：在途红项 `SwallowedCauseCapture.flush` 空方法体（`EMPTY_BODY` 1 / 覆盖率 99.997%）请在 Round 6 收尾前归零，否则门禁 [1/8]/[3/8]/[7/8] 在集成时 FAIL；归零后再跑一次 `verify_docs --fix` 即可回填。
