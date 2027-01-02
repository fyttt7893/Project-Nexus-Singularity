# Round 4 · SA-4.13 · 文档同步（Round 3 完成 + 多版本真实客户端 GUI 实证 + 主线进展）

- 代理：SA-4.13（Round 4）
- 拥有文件（仅改这些；**零 git 操作、零 src/scripts 修改、未启动任何游戏/客户端进程**）：
  `CHANGELOG.md`、`DOCUMENTATION.md`、`ANALYSIS_REPORT.md`、`docs/real_client_gui_proof.md`
  （`tools/verify_docs.py` 零改动，仅运行）
- JDK `/home/z/my-project/tools/jdk21` 本任务未用到（纯文档 + Python 工具 + 只读 VLM/Pillow 判读）
- 入档时点：2027-01-02 07:58Z（verify_docs 终跑 07:58:14Z）

## STATUS

DONE（文档面）——`python3 tools/verify_docs.py --fix` 终跑 → `updated 4 metrics, missing=0`，
随即只读复核 `checked=335 references, missing=0`（并行落码仍在进行，后续漂移由 verify_docs 如实报 missing）。

1. **CHANGELOG v9.7**：标题更新为"Round 1/2/3 完成 · 真实客户端菜单实证 PASS（1.21.1 fof + 1.20.4 fdg 双版本）· Round 4 进行中"；新增 **Round 3 完成段（16 子代理各一行）**、**多版本真实客户端 GUI 实证段**（1.20.4 fdg 截图 + 1.21.1 复跑 ×3）、**dual_end 1.21.1 最新判定分布**（14 槽 DUAL_OK 6 / CLIENT_FAIL 3 / BOTH_FAIL 2 / SERVER_ONLY 1 / CLIENT_ONLY 2，BASE-VERSION PASS，realClientGui PASS，`hostVerdict=HOST_CLIENT_FAILURES` 如实）；Round 2 段"仅 1.21.1"边界加指向。
2. **docs/real_client_gui_proof.md**：新增 **§8.7 多版本验证**（8.7.1 1.20.4 fdg / aN_ 重映射路径 + 脚本 R3 `EXPECTED_OBF` 修正 + 截图 VLM/像素实证 + 证据分级 A/B/C；8.7.2 1.21.1 三次复跑表 + 日志时序 + dual_end 宿主级判定；8.7.3 多版本矩阵；8.7.4 REQUEST R4-1..R4-4）；§5 红线行号刷新（175–181，脚本现 185 行）+ 红线 ⑥ 按版本解析；§8.6 诚实边界补"Round 4 更新"；标题/口径块补 §8.7。
3. **DOCUMENTATION.md**：§2 增"v9.7 Round 3/4 补注（多版本实证）"；§5.4 增"v9.7 Round 4 单宿主复测"如实段；§5.5 红线 ⑥ 版本化 + gate_literals 43 契约注 + "Round 4 多版本更新"段；终态指标块注更新为 Round 4 快照。
4. **ANALYSIS_REPORT.md**：§6.1 增"Round 4 多版本更新"；§6 新增第 6 条"dual_end 1.21.1 宿主级非绿"；§7 语料 `real_client/` 行补 1.20.4；终态指标块注更新为 Round 4 快照。

## CHANGES（逐文件）

| 文件 | 改动 |
|---|---|
| `CHANGELOG.md` | L13 标题；L226–227 Round 2 段尾加"→ Round 4 扩展至 1.20.4"指向；L228–244 新增 **Round 3 完成**段：SA-3.1 BOTH_FAIL 分类学（36 BOTH_FAIL = 9 mod × 4 宿主；C1 16 / C2 12 / C4 6 / C3 2 / C5 4 / C6 0；30 槽"源码已修、双端未复测"，C4 6 槽真开放，sidecar 仅 2 个）/ SA-3.2 judge 判定回归（`scripts/test_dual_judge.py` 46 tests）/ SA-3.3 报告原子写（`src/nexus/report/JsonReport.java` ATOMIC_MOVE + 新建 `ReportState.java` + `NexusKernel` 探测环有界化，33 项冒烟）/ SA-3.4 入口选择（`src/nexus/load/EntrypointInvoker.java` 789→1036，`[ENTRYPOINT]` 证据行，20/20）/ SA-3.5 Forge Register 分发（`src/nexus/forge/ForgeKernel.java` `LOAD_REGISTRIES` 分发 `RegistryEvent.Register`，`ForgeEventBus` 251→434，新建 `ForgeDiagnostics.java`，33/33）/ SA-3.6 Bukkit 七阶段（`src/nexus/bukkit/BukkitKernel.java` 836→1445，`DESCRIPTION→…→HOST_BRIDGE`，39/39）/ SA-3.7 版本门禁（`src/nexus/scan/ModScanner.java` 1047→1539，49/49）/ SA-3.8 依赖解析（`scripts/dual_end_plan.py` +≈420 行）/ SA-3.9 崩溃采集（`src/nexus/load/ClientHarness.java` UEH + 三级 exit 观测）/ SA-3.10 V8SelfTest（`src/nexus/selftest/V8SelfTest.java` 151→551，`PASS (5/5)`）/ SA-3.11 chaos_monitor（新建 `tools/chaos_monitor.py` 659 行，自测 9/9）/ SA-3.12 整合包重建（`scripts/fetch_modpack.py` `--only`，三包 pinned，MISSING 3→0）/ SA-3.13 文档同步 / SA-3.14 门禁字面量（`scripts/gate_literals.py` 37→43）/ SA-3.15 门禁 [4/8] WARN 复核归档（`scripts/code_review.sh` 6 条 E2 豁免，22/22）/ SA-3.16 1.20.4 资产（`scripts/fetch_real_client.py --version 1.20.4` 一次跑通）；L245–248 新增 **多版本真实客户端 GUI 实证**段 ①②③ |
| `docs/real_client_gui_proof.md` | L1 标题补 §8.7；L12–14 口径块补 §8.7 摘要；L157 §5 标题行号 175–181 / 185 行；L166 红线 ⑥ `Mixin applied to <期望 obf 名>` + `EXPECTED_OBF` 按版本解析；L385–387 §8.6 边界补 Round 4 更新；L401–444 新增 §8.7（8.7.1–8.7.4） |
| `DOCUMENTATION.md` | L109–115 §2 Round 3/4 补注；L320–328 §5.4 Round 4 单宿主复测段；L364–368 §5.5 红线 ⑥ + gate_literals 43 注；L390–402 §5.5 Round 4 多版本更新段；L469–480 终态指标块注（Round 4 快照）；指标值由 `--fix` 回填 |
| `ANALYSIS_REPORT.md` | L166–172 §6.1 Round 4 更新；L183–190 §6.5/6.6（快照口径 + dual_end 宿主级非绿）；L201 语料 `real_client/` 行；L226–233 终态指标块注；指标值由 `--fix` 回填 |

### 证据核验要点（全部只读）

- **dual_end 1.21.1**：`results/dual_end/dual_1.21.1.json`（generatedAt 07:33:16Z）`jointCounts = {DUAL_OK 6, CLIENT_FAIL 3, BOTH_FAIL 2, CLIENT_ONLY 2, SERVER_ONLY 1}`，`baseVersionAssertOk=true`（1.21.1 from L4），`realClientGui.assertOk=true`（shotBytes 469358，elapsedSec 20），`guiProof.assertOk=true`，`negativeGate.tripped=false`，`verdict=HOST_CLIENT_FAILURES`；3 个 CLIENT_FAIL 槽（Botania / Jade / EssentialsX）`clientCrashed=true` + `negativeGateHit=['VerifyError']`。`summary.json` `realClientGuiFailedHosts=[1.16.5,1.18.2,1.20.4,24w06a]`（04:55Z 旧值未回填）。
- **1.21.1 复跑产物**：`results/dual_end/work/1.21.1/gui_real/`（469,358 B，MD5 `93124ea4…`，nonblank 0.848）、`results/master_v8/real_gui_r1/`（479,410 B，elapsedSec 30）、`results/master_v8/real_gui_r2/`（476,973 B，elapsedSec 70）三份 `real_client_gui.json` 均 PASS；日志链 `versioned refmap for 1.21.1 -> … (init()V -> aT_ ()V)` → `Mixin applied to fof`（12492B→13070B）→ `Children count: 8`→`9`。
- **1.20.4（fdg）**：`/tmp/fdg_check.png` 528,701 B，1024×768，MD5 `56febe1fc415c01d367c7d52d5cb52a2`，nonblank 0.972；VLM（`z-ai vision`，glm-5.3-flash）实判：主标题界面，"Nexus Loader" 按钮左上角，版本串 "Minecraft 1.20.4"，非引导界面；Pillow 按钮亮灰包围盒 (15,15)–(368,68)（scale 3 下 `bounds(4,4,120,20)`），与 1.21.1 三张截图逐像素同构。**树内与 /tmp 均无 1.20.4 跑的 `real_client_gui.json` / `.out` / `shot.log` / `game/options.txt`**——`children 8→9`、PASS 按主代理调度口径记为 (C) 级。
- **1.20.4 重映射路径**：`resources/nexus-title-mojmap-1.20.4.refmap.json` = `init()V → aN_()V`；`resources/nexus/obf/titlescreen.properties` `1.20.4.target=fdg`（10 键）；`runtime_mappings.tiny` L97 `# version 1.20.4` 块 `fdg`→TitleScreen；`scripts/real_client_gui_test.sh` L62–66 `EXPECTED_OBF` 按版本解析、L161 `grep -c "Mixin applied to $EXPECTED_OBF"`（脚本注释记录修正前"fdg 注入成功却 FAIL"假阴性）；资产 `real_client/1.20.4/`（jar 24,445,539 B，classpath 53 项，`launch.properties` assetIndex=12 / javaVersion=17）。
- **Round 3 摘要**：取自 `progress/round_3_agent_{1..16}.md` STATUS/CHANGES 段；所引 `src/`、`scripts/`、`tools/` 路径逐一 `test -e` 存在（verify_docs 文件引用面 0 缺失）。

## VERIFY

| 时刻 (UTC) | 命令 | 结果 |
|---|---|---|
| 07:50Z | `python3 tools/verify_docs.py`（只读基线，改动前） | `checked=312 references, missing=15`——全部为指标漂移（并行 Round 4 落码：31050/3918/99.874/empty 39/7822/EMPTY_BODY 12/LITERAL_BODY 18/EMPTY_CTOR 9），文件引用 0 缺失 |
| 07:53:19Z | `python3 tools/verify_docs.py --fix` | `verify_docs --fix: updated 15 metrics, missing=0`（31137 / 1585 / 25561 / 3951 / 99.872 / 40 / 7823 / 12 / 19 / 0 / 0 / 0 / 9） |
| 07:54:46Z | 只读复核 | `checked=335 references, missing=4`（methods.total 31137→31140、handwritten 3951→3954，90 秒内并行落码漂移） |
| **07:56:06Z** | `--fix` | **`verify_docs --fix: updated 4 metrics, missing=0`**（31140 / 3954） |
| 07:56Z | 只读复核 | `checked=335 references, missing=0` |
| 07:57:43Z | 只读复核 | `missing=4`（31140→31141、3954→3955，并行落码再漂移） |
| **07:58:14Z** | **`--fix`（终跑，落盘终态）** | **`verify_docs --fix: updated 4 metrics, missing=0`**（31141 / 1585 / 25561 / 3955 / 99.872 / 40 / 7823 / 12 / 19 / 0 / 0 / 0 / 9） |
| 07:58Z | 只读复核 | **`checked=335 references, missing=0`** |

附加只读核对：
- 三张 1.21.1 截图 + `/tmp/fdg_check.png` 的 MD5 / 字节数 / nonblank（`tools/xwd2png.py` 同一 `nonblank_ratio`）与 Pillow 按钮包围盒均本会话实算；§8.6 所写"scale 2 ≈ 8,8–248,48"为估算，§8.7.1 以实测 (15,15)–(368,68) 纠正（结论不变）。
- `titlescreen.properties` 键数 40 = 5（1.16.5）+ 5（1.18.2）+ 10（1.20.4）+ 10（1.21.1）+ 10（24w06a）。
- 在途红项（empty 40 / 覆盖率 99.872 / EMPTY_BODY 12 / LITERAL_BODY 19 / EMPTY_CTOR 9）属并行 Round 4 子代理落码中间态，本代理未触碰 src；门禁 [1/8]/[3/8]/[7/8] 对应项当前会 FAIL，需属主归零后集成时再跑 `--fix`。

## REQUESTS

1. **R4-1（证据落盘，优先）**：1.20.4 真实客户端跑的 `--work` 目录未在树内（仅 `/tmp/fdg_check.png`，沙箱回收即失传）。请主代理把该目录（`real_client_gui.json` / `.out` / `shot.log` / 截图 / `game/`）落至 `results/real_gui_1204/` 或至少复制 PNG 入树；若复跑：`bash scripts/real_client_gui_test.sh --version 1.20.4 --work results/real_gui_1204`（本代理禁止启动游戏，未执行）。入档后 §8.7.1 的 (C) 级可升 (A)。
2. **R4-2（脚本文案）**：`scripts/real_client_gui_test.sh` L181/L184 的 "Mixin applied to fof evidence missing" / "mixin-applied-to-fof" 与 JSON 键 `mixinAppliedFoF` 在 fdg 宿主上名实不符；建议 `mixinAppliedObf` + `mixin-applied-to-<obf>`，`scripts/gate_literals.py` 的 `MIXIN_APPLIED_FOF` 锚点与 `scripts/code_review.sh` G2 需同步。
3. **R4-3（summary 回填）**：`results/dual_end/summary.json` 的 1.20.4 行仍为 04:55Z `realClientGui=FAIL`；以 `--hosts 1.20.4` 复跑 dual_end 后可随 `EXPECTED_OBF=fdg` 修正回填（需先满足 1.20.4 服务端前置）。
4. **R4-4（矩阵补齐）**：1.18.2 / 24w06a / 1.16.5 资产拉取 + 复跑（1.16.5 vanilla 清单标 Java 8，沙箱仅 JDK 21，需核对）；按钮点击回调仍待 xdotool 注入。
5. **集成时请重跑 `python3 tools/verify_docs.py --fix`**：并行落码仍在进行，07:58Z 终跑后指标必然再漂移（verify_docs 如实报 missing 属预期，非文档错误）；并在各属主归零在途红项后确认门禁 [1/8]/[3/8]/[7/8] 恢复全绿。
6. **口径分离（非本代理文件）**：dual_end 1.21.1 的 3 个 CLIENT_FAIL 槽以 per-mod `VerifyError` 使整宿主 `HOST_CLIENT_FAILURES`（judge `negativeGate.tripped=false` 却仍非 HOST_OK）——per-mod 诊断行与宿主级崩溃的判定口径是否分离，请 `scripts/dual_end_judge.py` / `scripts/dual_end_test_runner.sh` 属主裁定。
