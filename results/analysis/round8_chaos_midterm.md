# Round 8 · SA-8.13 · 混沌复跑（Round 7 dist）实时监控与中期分析

- 代理：SA-8.13（Round 8）　仓库：`/home/z/my-project/nexus-main`　JDK：`/home/z/my-project/tools/jdk21`（本任务纯只读：python3/bash 文本分析，未起 JVM）
- 拥有文件：本文件 + `progress/round_8_agent_13.md`。**零 src 改动、零 git 操作、未启动游戏、未删除任何文件。**
- 数据源：`/tmp/chaos_v97r7.log`（22 行）、`/tmp/chaos_v97.log`（上一完整跑，08:24）、`results/master_v8.log`（新，6.6KB）、`results_pre_r7/`（快照）、`results/round_*`、`results_v8_0/`、`/tmp/delta.json`、`/tmp/delta_v80_pre_r7.json`、`scripts/functional_delta.py`、`scripts/test_installer.sh`（只读核对）

## 0. 结论先行

| 项 | 结果 |
|---|---|
| 复跑状态 | **ABORTED** — `/tmp/chaos_v97r7.log` 在 `[0.5/8] F9 安装器真实验收` 处 `FATAL` → `CHAOS_EXIT=4`（10:53:53Z 落盘，此后 2696 字节恒定） |
| 已完成轮次 | **0 / 16**（未进入 `[1/8]`，无任何 `RE_TALLY`/`FUNCTIONAL n / LOADED …` 行，无 `REAL-CLIENT-GUI` 行） |
| 根因 | **rootfs 磁盘耗尽**（9.9G 用 96–97%，监控窗内可用 310–507M）→ `mktemp -d /tmp/nexus-f9-srv-XXXXXX` ENOSPC → `test_installer.sh` 未守卫空变量 → 2 条假 FAIL + 最小夹具编译 FATAL |
| 安装器本身 | F9 共 22 条断言，**前 19 条 PASS**（含 HMCL 约定 `--installClient`、零下载自包含、幂等重装、thin/含桩拒绝零写盘），**失败全部为环境诱发，不是安装器回归** |
| functional_delta（pre_r7 → results） | common=15 轮，**全部 delta=0，状态迁移 0/1095** —— 这是「无新数据」而非「无回归」：`results/round_*` 与 `results_pre_r7/round_*` 字节级相同（08:24 旧跑残留） |
| 中期 FUNCTIONAL 对比 | **无法进行**（新 dist 零轮次）。基线（pre_r7，15 轮 ×73 槽）：`FUNCTIONAL 63 / LOADED 820 / FAILED 169 / TOTAL 1095`，raw 5.8%，折叠 80.6%；**稳态轮（r5–r16）逐槽 FUNCTIONAL = 0**，tally 的 F=3 全部是 3 个 SANDBOXED fixture |
| 残余 FAILED Top | 12 个持久 FAILED 槽（14–15/15 轮），5 个家族；**Top1 = `ahg.fromNamespaceAndPath` ResourceLocation NSME 族（NeoForge 1.21.1，3–4 槽/轮）** |

## 1. 实时监控记录（轮询 `sleep 60`，10:56:58Z → 11:07Z，7 个周期）

| 周期 | 时刻(UTC) | log 大小 | mtime | runner 进程 | rootfs 可用 |
|---|---|---|---|---|---|
| 1 | 10:57:58 | 2696 | 10:53:53 | 无 | 436M |
| 2 | 10:59:16 | 2696 | 10:53:53 | 无 | 507M |
| 3 | 11:01:09 | 2696 | 10:53:53 | 无 | 341M |
| 4 | 11:02:17 | 2696 | 10:53:53 | 无 | 349M |
| 5 | 11:03:44 | 2696 | 10:53:53 | 无 | 345M |
| 6 | 11:05:45 | 2696 | 10:53:53 | 无 | 310M |
| 7 | 11:08:55 | 2696 | 10:53:53 | 无 | **240M（98%，持续恶化）** |

- 日志末 3 行：`FATAL: F9 installer verification FAILED（详见 results/master_v8.log）` / `CHAOS_EXIT=4` / `ALL ROUNDS COMPLETED`。
  **`ALL ROUNDS COMPLETED` 是 `/tmp/run_chaos2.sh` 的无条件尾 echo（不检查退出码），不能当作完成信号**；chaos_monitor 若只 grep 该行会误判。
- 已完成轮次的 `RE_TALLY` / `REAL-CLIENT-GUI`：**无**（未进入任何轮次）。上一完整跑 `/tmp/chaos_v97.log` 的参考值：r1/r2/r3/r5/r6… 每轮 `REAL-CLIENT-GUI: PASS`，r3 `FATAL: NEXUS-ROUND-SUMMARY missing`，r4 1.18.2 `no-done`（与 `results_pre_r7/failures.txt` 一致）。

### 1.1 失败链（`results/master_v8.log` L24–L91）

1. `[0.6/8]` 阻塞式验收 **PASS 13/13**（F7 侧别、F10 伪装网关、F11 转译、F12 GL 桥、否定门禁）——R7 dist 内核面正常。
2. `[0.5/8]` F9：`[F9-TEST] PASS` ×19（L30–L55）。
3. L56 `mktemp: failed to create directory via template '/tmp/nexus-f9-srv-XXXXXX': No space left on device` ← **根因**。
4. L57–L74：`$SRV` 为空 → `mkdir '/versions'`、`cp /nexus-installer.jar`、`/out-stub.txt` → `Permission denied`（幸而根目录不可写，否则会污染 `/`）。
5. L75/L79：`FAIL: 服务端模式含桩 loader 未被拒绝（RC=1）` / `FAIL: 服务端模式 thin loader 未被拒绝（RC=1）` ← **环境诱发的假阴性**（RC=1 是 `java -jar /nexus-installer.jar` 不存在，不是安装器放行）。
6. L80–L90：`nexus-f9-fix/min` mktemp 再次 ENOSPC → `/src/net/minecraft/placeholder.java` 不存在 → `FATAL: 最小夹具 class 编译失败`。
7. 主控 L91 `FATAL: F9 installer verification FAILED` → exit 4。

脚本面佐证（只读）：`scripts/test_installer.sh` L21 `set -uo pipefail`（无 `-e`），**12 处 `mktemp -d` 全部未 `|| exit`**（L75/108/124/158/408/423/440/455/472/500/503/513）。

### 1.2 本次失败运行的副作用（需主线知悉）

| 文件 | 复跑前（= results_pre_r7） | 现在（results/） |
|---|---|---|
| `summary.csv` | 86,958 B（15 轮） | **58 B（仅表头）** |
| `master_v8.log` | 315,350 B | **6,642 B（仅本次 F9 失败）** |
| `failures.txt` | 3 行 | **已删除** |
| `acceptance_v8/*` | 旧 | 已被新 dist 重生成（PASS 13/13） |
| `round_1…round_16/` | — | **未动**，与快照 `diff -rq` 零差异（陈旧） |

## 2. functional_delta.py 结果（只读）

### 2.1 任务命令：`--old results_pre_r7 --new results --rounds 1..16 --json /tmp/delta.json`

```
rounds: old=15 new=15 common=15      (round_4 两边均无 verify.txt)
TOTAL   63/820/169/1095  ->  63/820/169/1095    dFUNC 0  dLOADED 0  dFAILED 0
FUNCTIONAL(fold)  883 -> 883   delta 0 (0.0%)
status changes: 0  (1095 slot-pairs 全部 unchanged)
```

**解读**：不是「R7 dist 零回归」，而是「R7 dist 零数据」。`results/round_*` 是 08:24 旧跑（v9.7 pre-R7 dist）的残留，`diff -rq results results_pre_r7` 仅 acceptance_v8 / master.* / summary.csv / failures.txt 不同。**在清理陈旧 round 目录之前，任何对 `results/` 的 delta 都会给出假「0 回归」。**

### 2.2 参考：上一次真实提升（`results_v8_0 → results_pre_r7 --fold-loaded`）

| 指标 | v8_0（旧判据） | pre_r7（新判据） | Δ |
|---|---|---|---|
| FUNCTIONAL(fold) | 489 | 883 | **+394（+80.6%）** |
| FUNCTIONAL(raw) | 489 | 63 | −426（判据收紧：无行为证据降级） |
| FAILED | 606 | 169 | **−437（−72.1%）** |
| 迁移 | FAILED→FUNCTIONAL 365 · FAILED→SANDBOXED 45 · FAILED→ABSENT 27(r3) · FUNCTIONAL→ABSENT 16(r3) | | |

> 口径提醒：引擎行所写「折叠口径 +80.6% 真实提升，365 FAILED→FUNCTIONAL」正是这组 v8_0→pre_r7 的数字，**已包含在基线里，不可再计入 R7 dist 的贡献**。R7 dist 的提升必须用 `results_pre_r7 → results`（清理后重跑）重新度量。

## 3. 基线 FUNCTIONAL 结构（pre_r7，15 轮）——R7 提升应来自哪里

### 3.1 逐轮 RE_TALLY

| 轮 | 宿主 | F / L / X / T | ABSENT | 说明 |
|---|---|---|---|---|
| r1 | 1.21.1 | 12 / 49 / 12 / 73 | 0 | 旧判据残留：逐槽 FUNCTIONAL 9（命令探针 OK）+ SANDBOXED 3；9 个 NO-BEHAVIOR 尚未降级 |
| r2 | 24w06a | 12 / 49 / 12 / 73 | 0 | 同上 |
| r3 | 1.16.5 | 3 / 26 / 1 / 73 | **43** | probes never completed（rcon-session-failed / no-round-summary）；逐槽 FUNCTIONAL 0 |
| r5–r16（12 轮） | 1.18.2 / 1.20.4 / 1.21.1 … | **3 / 58 / 12 / 73** | 0 | 稳态；每轮 `DOWNGRADED 9`；**逐槽 FUNCTIONAL 0，F=3 全为 SANDBOXED** |
| 合计 | | 63 / 820 / 169 / 1095 | 43 | raw 5.8% · 折叠 80.6% |

注：tally 的 FUNCTIONAL 63 = 逐槽 `FUNCTIONAL` 行 18（**全部在 r1/r2，各 9**）+ `SANDBOXED` 45（15 轮 × 3：MITE-1.6.4 / BTWMod4 / fixture-dropin；verify_round L462 把 SANDBOXED 计入 FUNCTIONAL 桶）。**r3 与 r5–r16 的逐槽 FUNCTIONAL 均为 0。**

### 3.2 FUNCTIONAL 证据分布（逐槽行，18 个槽-轮，**仅 r1/r2 各 9**；r5–r16 同一批槽全部被 `NO-BEHAVIOR` 降级为 LOADED）

| 模组 | 槽-轮 | 证据 | 宿主 |
|---|---|---|---|
| LuckPerms-Bukkit-5.5.95 | 6 | `luckperms:OK`（RCON 命令探针） | 1.20.4 / 1.21.1 / 1.18.2 |
| Chunky-1.3.146 + Chunky-Bukkit-1.4.40 | 6 | `chunky:OK` | 1.18.2 / 1.20.4 / 1.21.1 |
| ServerRedirect-Plugin-1.4.3 | 2 | `serverredirect:OK` | 1.16.5 |
| slimefun-united-4.10-alpha | 2 | 命令 `slimefun:NONE`，FUNCTIONAL_VERIFIED（事件/数据证据） | 1.20.4 |
| CoreProtect-CE-25.0 | 2 | 命令 `co:NONE`，FUNCTIONAL_VERIFIED（事件/数据证据） | 1.21.1 |

- 基线 `BEHAVIOR-EVIDENCE` 行为 **3 字段旧格式**（`rcon=0 / event=0 / data=0`，r3、r5–r16 全零；r1/r2 无此行）；R7 `verify_round` 产出 **4 字段**（`rcon / dispatch / event / data`）。全仓 `results/` 内 grep 不到任何 4 字段行 → **确认不存在任何 R7 dist 的 verify 产物**。
- 复跑后归因方法：`grep '^BEHAVIOR-EVIDENCE' results/round_*/verify.txt` 看 rcon/dispatch/data 三路各贡献多少；配合 functional_delta 的「变化模组清单」逐槽对账。

### 3.3 R7 的提升候选池（每轮 `DOWNGRADED 9`，15 轮共 135 槽-轮）

| 模组 | 槽-轮 | 降级原因（命令探针） | R7 预期证据路径 |
|---|---|---|---|
| LuckPerms-Bukkit-5.5.95（×3 宿主） | 36 | `luckperms:EMPTY`（命令执行返回空） | RCON `luckperms` 非空响应 / dispatch |
| Chunky-1.3.146（×2）+ Chunky-Bukkit-1.4.40 | 36 | `chunky:DENIED`(24) / `chunky:EMPTY`(12) | RCON 权限放行 + dispatch |
| slimefun-united-4.10-alpha | 12 | `slimefun:NONE` | 数据文件 / 事件 |
| ServerRedirect-Plugin-1.4.3 | 12 | `serverredirect:DENIED`(8) / `EMPTY`(4) | RCON 权限放行 |
| CoreProtect-CE-25.0 | 12 | `co:NONE` | 数据文件（数据库/配置落盘） |

若 R7 的 `[1-RCON]` 段 + `rcon_evidence_scan`（SA-7.8）与 dispatch/data 判据（SA-7.14）全部命中，稳态轮 **逐槽 F 0 → 9，tally F 3 → 12**（raw 4.1% → 16.4%）；再叠加 12 个 FAILED 修复则上限 **F 24 / 73（32.9%）**。

## 4. 残余 FAILED Top（pre_r7，15 轮，169 槽-轮）

**12 个持久 FAILED 槽**（14–15/15 轮；r3 的 ABSENT 43 为宿主级，不计入）：

| # | 家族（nexus-report.json diagnostic） | 模组 | 槽/轮 | 代表诊断 |
|---|---|---|---|---|
| 1 | **`ahg.fromNamespaceAndPath` NSME（ResourceLocation 桥缺失，SIGNATURE_POLLUTION）** | balm-neoforge-1.21.1-21.0.68 · create-1.21.1-6.0.10 · supplementaries-1.21.1-4.1.10-neoforge · create-aeronautics-bundled-1.21.1-1.3.3（`jw.<init>(boolean)`） | **4** | `NoSuchMethodError: 'ahg ahg.fromNamespaceAndPath(String,String)'` @ `NeoForgeBalm.<clinit>` |
| 2 | **Forge API 成员缺失（MODLIB_API / LINKAGE_MEMBER_MISSING）** | Mekanism-1.20.1-10.4.16.80 · Morph-1.16.5-10.2.1 · waystones-forge-1.20.1-14.1.21 | **3** | `ForgeConfigSpec$Builder.def…` · `ichunutil PacketChannel.<init>(ahg,String,Class[])` · `fml.ModList.get()` |
| 3 | **VerifyError（LINKAGE_VERIFY）** | TConstruct-1.16.5-3.3.4.335 · waystones-neoforge-1.21.1-21.1.48 | 2 | `Bad return type … makeTranslation → Lvt` · `Bad type on operand stack` |
| 4 | **构造/静态初始化 NPE（CONSTRUCTOR_THREW / STATIC_INIT_FAILED）** | balm-forge-1.20.1-7.3.44 · create-1.20.1-6.0.8 | 2 | `ConcurrentHashMap.putVal` NPE @ nexus-probe-balm · `ForgeKernel.constructMod:299` NPE（**诊断不稳定**：10× NPE / 2× `NoSuchFieldError ctb` / 2× `ClassNotFound com.simibubi.create.Create`） |
| 5 | Fabric intermediary 成员桥（INTERMEDIARY_MEMBER / NSME-BRIDGE） | fabric-carpet-1.20-1.4.112+v230608 | 1 | `CarpetServer::onGameStarted` 反射重试 `InvocationTargetException`（1.16.5 版 carpet 正常 LOADED） |

观察：
- 家族 1+2 占 7/12，且都是**单成员桥接**（一个方法/构造器签名）即可解锁整条模组构造链，是 R8+ 最高性价比目标；SA-7.5 Registry 39 方法 / SA-7.7 Spigot 类名表是否覆盖 `ahg.fromNamespaceAndPath` 需在复跑后用 diagnostic 复核。
- 家族 4 的 create-1.20.1 **跨轮诊断漂移**说明是初始化顺序/类加载竞态，而非固定缺成员；修复前应先稳定复现（看 `ForgeKernel.constructMod:299` 之前最后一个成功构造的模组）。
- 轮级残余：r3（1.16.5）probes 未完成（`03 rcon-session-failed` + `03 no-round-summary`，ABSENT 43）、r4（1.18.2）`04 no-done` —— 与模组无关，属宿主启动/RCON 会话稳定性（SA-8.8 的 `RCON-SUMMARY` 消费已覆盖 rcon 口径）。

## 5. 建议（按优先级）

1. **清盘后重跑**：rootfs 97%（可用 310–507M 且持续下降），一次完整 16 轮仅 `results/` 就写 227MB，加 `/tmp` 每轮工作目录与 F9 的 12 个 mktemp 目录，**建议重跑前保证 ≥ 2GB 可用**。可回收候选（属其他子代理，需各自确认）：`/tmp/sa7_5` 182M、`/tmp/my-project` 98M、`/tmp/tectonic` 55M、`/tmp/r7chk3` 40M、`/tmp/cls_all` 34M、`/tmp/sa7_*` 系列 ≈ 60M。
2. **重跑前清理陈旧 round 目录**：`results/round_*` 与 `results_pre_r7/round_*` 字节级相同，直接删除（快照已完整保存）或由 runner 启动时自清，否则 functional_delta 会持续输出假「0 回归」；同时恢复 `results/failures.txt` 口径（runner 会重建，可不管）。
3. **`test_installer.sh` 加固**（文件所有者执行，本代理未改）：12 处 `mktemp -d` 统一 `|| { bad "mktemp $tpl failed (ENOSPC?)"; exit 1; }`；`master_test_runner_v8.sh` 在 `[0.5/8]` 前加 preflight：`df -P "$TMPDIR" | awk 'NR==2{exit !($4>1500000)}' || { echo "FATAL: preflight ENOSPC (<1.5G)"; exit 5; }`，用**独立退出码（如 5）**区分环境失败与 F9 真失败，避免污染 F9 的通过率统计。
4. **wrapper/monitor 语义修正**：`/tmp/run_chaos*.sh` 的 `ALL ROUNDS COMPLETED` 改为仅 `rc==0` 时输出；`chaos_monitor.py` 把「exit≠0 且 0 轮」归为 `ABORTED`（而非 completed），并把 `mktemp: failed … No space left` 列为 `RE_FAILURES_LINE` 家族 `enospc`。
5. **复跑后分析脚本（下次直接用）**：
   ```
   python3 scripts/functional_delta.py --old results_pre_r7 --new results --fail-on-regress
   rg -N '^BEHAVIOR-EVIDENCE' results/round_*/verify.txt          # rcon/dispatch/event/data 四路归因
   rg -N '^FUNCTIONAL ' results/round_*/verify.txt                 # RE_TALLY 逐轮
   rg -N 'REAL-CLIENT-GUI' /tmp/chaos_v97r7.log results/master_v8.log
   ```
   预期核对点：稳态轮逐槽 F 0→9 / tally F 3→12（§3.3 池）；若 `luckperms:OK`/`chunky:OK` 命中数未增，则优先查 `[1-RCON]` 段是否真的进入 rcon.log（`RCON-SUMMARY sent/received`）。
6. **残余 FAILED 投入顺序**：家族 1（`ahg.fromNamespaceAndPath`，4 槽）→ 家族 2（ForgeConfigSpec.Builder.define / ModList.get / PacketChannel ctor，3 槽）→ 家族 5（carpet 1.20 桥，1 槽）→ 家族 4（create-1.20.1 竞态，先稳定复现）→ 家族 3（VerifyError，需字节码级，最后）。

## 6. 约束遵守

只读监控 + 只读分析；仅新建 `results/analysis/round8_chaos_midterm.md` 与 `progress/round_8_agent_13.md`；临时 JSON 落 `/tmp/delta.json`、`/tmp/delta_v80_pre_r7.json`（任务指定）。未改 src/scripts、未 git、未起游戏、未删文件、未重启 runner（磁盘属他人资产，仅建议）。
