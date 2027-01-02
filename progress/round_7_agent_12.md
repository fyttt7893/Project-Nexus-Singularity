# Round 7 · SA-7.12 — 新 dist 混沌复跑 FUNCTIONAL 提升分析（对比脚本就位）

- 代理：SA-7.12（Round 7）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（本次无需编译）
- 拥有文件（仅新建）：`scripts/functional_delta.py` + 本进度文件
- 约束遵守：**零 git 操作、未改 src、未启动游戏进程、未写入 results\***（演示仅只读；`--json` 落在 `/tmp`）

## STATUS

**DONE（跑前就位）**——`scripts/functional_delta.py` 已交付：两个 results 根逐轮 `RE_TALLY` 差分 + 逐槽状态迁移分类 + 变化模组清单 + 按加载器汇总 + `--json` / `--fail-on-regress` 门禁。用 `results_v8_0`（旧判据归档）与当前 `results` 的任意两轮做过只读演示，并全量 15 轮验证。

关键前置发现（直接影响 Round 7 复跑解读，脚本已自动标注）：

1. **跨判据不可直接比 raw FUNCTIONAL**：`results_v8_0` 的旧判据把 `NEXUS_LOADED` 直接记 `FUNCTIONAL`；当前判据要求行为级证据，`NEXUS_LOADED` 记 `LOADED`。因此 raw 口径 v8_0→results 呈 **-87.1%**（假回归），折叠口径（`--fold-loaded`）才是 **+80.6%**（真提升）。脚本对「report-verdict 未变但 status 变了」的槽位单独计数，避免把判据口径变化误读成运行时变化。
2. **`SANDBOXED` 被计入 tally 的 `FUNCTIONAL` 桶**（`scripts/verify_round.py:462-463`）：逐槽 `FUNCTIONAL` 行数会小于 tally 值，差值 = SANDBOX 数（当前 15 轮 45 个）。`ABSENT` 不进任何桶但占 TOTAL（round_3 是 wipeout 轮：43 个 ABSENT）。脚本以 `RE_TALLY` 行为准，同时用槽位行反推值做一致性校验。
3. **round_4 仅存在于 `results_v8_0`**（当前 `results/round_4/` 无 verify.txt）→ 公共轮次 15/16，脚本单列 "only-old=[4]"。

## CHANGES

新增 `scripts/functional_delta.py`（1 个文件，约 640 行，纯标准库，无第三方依赖）：

| 能力 | 说明 |
|---|---|
| 输入 | `--old ROOT --new ROOT`，自动发现 `round_*/verify.txt`，按轮号配对；`--rounds 1,5,16` 取子集 |
| tally 差分 | 逐轮 `RE_TALLY`（与 `scripts/chaos_monitor.py` 同构正则）→ 旧/新 F/L/X/T + ΔFUNC/ΔLOADED/ΔFAILED；汇总行 + 均值行 + 占比 |
| 折叠口径 | `--fold-loaded`：LOADED 视同 FUNCTIONAL（跨判据同口径），逐轮表改为 `F+L / FAILED / TOTAL` |
| 逐槽迁移 | 主键 idx；idx 漂移时按 `(file,loader,mc)` 重映射（防 manifest 插槽/删槽）；同名多槽位（Chunky/LuckPerms 三版本）不串号 |
| 迁移分类 | 按 `STATUS_RANK`（ABSENT<FAILED<SANDBOXED<LOADED<FUNCTIONAL）判 UP/DOWN；矩阵 + 每桶「verdict 变/未变」计数 |
| 变化清单 | 按迁移桶分组列模组（轮次/槽位/文件/加载器/版本/verdict 前后值），`--list-limit N`（0=全部）；verdict 未变即标注「判据口径变化，非运行时回归/提升」 |
| 行为证据 | `cmd` 列变化会显示（如 `[cmd: luckperms: -> luckperms:OK]`），文件名版本升迁单独标注 |
| 加载器视图 | 每 loader 的 ΔFUNC/ΔLOADED/ΔFAILED/ΔFUNC(fold) |
| 输出 | 人读表格（默认 stdout）+ `--json PATH`（全量 rounds/changes/matrix/by_loader/notes） |
| 门禁 | `--fail-on-regress`：逐槽 FUNCTIONAL 流失或 tally FUNCTIONAL 下降 → **exit 3**（门禁口径随 `--fold-loaded` 切换） |
| 退出码 | 0 正常 / 1 参数或 IO 错误 / 2 无公共轮次 / 3 命中回归 |

解析健壮性：不用定宽切分（`%-44s` 会被超长文件名撑破），改为右侧锚定（末 token=status，逆序取 cmd/verdict/mc/loader，其余归 file）。全仓 **47 个 verify.txt 全部解析通过**：`unparsed_rows=0`、`tally == 槽位行反推值`（47/47）。

## RUN（只读演示：`results_v8_0` vs `results`）

### 1) 任意两轮 raw 口径（默认）

```
$ python3 scripts/functional_delta.py --old results_v8_0 --new results --rounds 1,5 --list-limit 6
==============================================================================
FUNCTIONAL DELTA   .../results_v8_0  ->  .../results
rounds: old=2 new=2 common=2
==============================================================================
Per-round RE_TALLY  (FUNCTIONAL / LOADED / FAILED / TOTAL)
round  old F/L/X/T        new F/L/X/T        dFUNC      dLOADED    dFAILED
------------------------------------------------------------------------------
r1      32/  0/ 41/ 73     12/ 49/ 12/ 73    -20        +49        -29
r5      33/  0/ 40/ 73      3/ 58/ 12/ 73    -30        +58        -28
------------------------------------------------------------------------------
TOTAL   65/  0/ 81/146     15/107/ 24/146    -50        +107       -57
AVG     32/  0/ 40/ 73      8/ 54/ 12/ 73    -24        +54        -28

Aggregate over 2 common rounds / 146 slot-pairs
------------------------------------------------------------------------------
  FUNCTIONAL(fold)       65 ->    122   delta +57       (87.7%)   [fold LOADED as FUNCTIONAL]
  FUNCTIONAL(raw)        65 ->     15   delta -50       (-76.9%)
  LOADED                  0 ->    107   delta +107      (n/a)
  FAILED                 81 ->     24   delta -57       (-70.4%)
  FUNCTIONAL rate (tally): 44.5% -> 10.3%
  FUNCTIONAL rate (folded): 44.5% -> 83.6%
  status changes: 118  (report-verdict changed 55 / unchanged 63)

Status transitions (changed slots: 118 / 146, unchanged: 28)
------------------------------------------------------------------------------
dir    old -> new                  slots   verdict changed / unchanged
UP     FAILED -> FUNCTIONAL            5   5 / 0
UP     FAILED -> LOADED               46   46 / 0
DOWN   FUNCTIONAL -> LOADED           61   4 / 57
UP     FAILED -> SANDBOXED             6   0 / 6

Changed mods by transition (118 changes)
------------------------------------------------------------------------------
[UP] FAILED -> FUNCTIONAL        5 slots   (verdict changed 5 / unchanged 0)
    r1  #54  slimefun-united-4.10-alpha.jar      paper   1.20.4  FAILED_DIAGNOSED -> FUNCTIONAL_VERIFIED
    r1  #57  LuckPerms-Bukkit-5.5.95.jar         paper   1.20.4  FAILED_DIAGNOSED -> FUNCTIONAL_VERIFIED  [cmd: luckperms: -> luckperms:OK]
    r1  #59  CoreProtect-CE-25.0.jar             paper   1.21.1  FAILED_DIAGNOSED -> FUNCTIONAL_VERIFIED
    r1  #60  LuckPerms-Bukkit-5.5.95.jar         paper   1.21.1  FAILED_DIAGNOSED -> FUNCTIONAL_VERIFIED  [cmd: luckperms: -> luckperms:OK]
    r1  #64  LuckPerms-Bukkit-5.5.95.jar         paper   1.18.2  FAILED_DIAGNOSED -> FUNCTIONAL_VERIFIED  [cmd: luckperms: -> luckperms:OK]
[UP] FAILED -> LOADED           46 slots   (verdict changed 46 / unchanged 0)
    r1  #1   Clumps-6.0.0.28.jar                 forge   1.16.5  FAILED_DIAGNOSED -> NEXUS_LOADED
    r1  #8   PortalGun-1.10.2-6.0.1-fix-1.jar    forge   1.10.2  FAILED_DIAGNOSED -> NEXUS_LOADED
    r1  #9   PortalGun-1.12.2-7.1.0.jar          forge   1.12.2  FAILED_DIAGNOSED -> NEXUS_LOADED
    r1  #10  Morph-1.12.2-7.2.1.jar              forge   1.12.2  FAILED_DIAGNOSED -> NEXUS_LOADED
    r1  #12  SRParasites-1.12.2v1.9.21.jar       forge   1.12.2  FAILED_DIAGNOSED -> NEXUS_LOADED
    r1  #16  jei-1.20.1-forge-15.75.0.244.jar    forge   1.20.1  FAILED_DIAGNOSED -> NEXUS_LOADED
    ... and 40 more (use --list-limit 0 to show all)
[DOWN] FUNCTIONAL -> LOADED       61 slots   (verdict changed 4 / unchanged 57)
    ^ 其中 57/61 处 verdict 未变（判据口径），4 处为真实回落
    r1  #2   spark-1.10.37-forge.jar            forge   1.19.2  NEXUS_LOADED -> NEXUS_LOADED
    ...
[UP] FAILED -> SANDBOXED         6 slots   (verdict changed 0 / unchanged 6)
    ^ report-verdict 全部未变 -> 判据口径变化，非运行时提升
    r1  #6   MITE-1.6.4-R196-dropin.jar         forge   1.6.4   RECOGNIZED_ISOLATED -> RECOGNIZED_ISOLATED
    ...

Per-loader delta (folded FUNCTIONAL delta = FUNCTIONAL+LOADED 变化)
------------------------------------------------------------------------------
loader      slots    dFUNC  dLOADED  dFAILED dFUNC(fold)
fabric         38      -24      +38      -14        +14
forge          22       -7      +18      -15        +11
paper          19        0      +14      -14        +14
neoforge       16      -14      +16       -2         +2
quilt          16      -10      +16       -6         +6
none            6        0       +4       -6         +4
spigot          1       -1       +1        0          0

Notes
  - SANDBOXED 槽位: old=0 new=6（verify_round.py L462 将其计入 tally FUNCTIONAL 桶）
  - 63/118 处状态变化的 report-verdict 未变（判据口径差异），其余 55 处为运行时变化
==============================================================================
```

### 2) 同两轮折叠口径（`--fold-loaded`，跨判据正确读法）

```
$ python3 scripts/functional_delta.py --old results_v8_0 --new results --rounds 1,5 --fold-loaded --list-limit 4 --json /tmp/fd.json
Per-round RE_TALLY, folded  (FUNCTIONAL+LOADED / FAILED / TOTAL)
round  old F/X/T        new F/X/T        dFUNC     dFAILED
------------------------------------------------------------------------------
r1      32/ 41/ 73       61/ 12/ 73      +29       -29
r5      33/ 40/ 73       61/ 12/ 73      +28       -28
------------------------------------------------------------------------------
TOTAL   65/ 81/146      122/ 24/146      +57       -57

  FUNCTIONAL(fold)      65 ->    122   delta +57       (87.7%)   [fold LOADED as FUNCTIONAL]
  FUNCTIONAL rate (folded): 44.5% -> 83.6%
  status changes: 57  (report-verdict changed 51 / unchanged 6)

Status transitions (changed slots: 57 / 146, unchanged: 89)
UP     FAILED -> FUNCTIONAL          51   51 / 0      <-- 全部 verdict 变化 = 真实运行时提升
UP     FAILED -> SANDBOXED             6   0 / 6      <-- 纯判据口径

JSON written: /tmp/fd.json   （exit=0）
```

### 3) 全量 15 轮折叠汇总（v8_0 vs 当前 results）

```
rounds: old=16 new=15 common=15  only-old=[4]        # results/round_4 无 verify.txt
TOTAL   489/606/1095    883/169/1095    +394     -437

  FUNCTIONAL(fold)      489 ->    883   delta +394      (80.6%)
  FUNCTIONAL(raw)       489 ->     63   delta -426      (-87.1%)   # 判据口径，非回归
  FAILED                606 ->    169   delta -437      (-72.1%)
  FUNCTIONAL rate (folded): 44.7% -> 80.6%
  status changes: 453  (report-verdict changed 408 / unchanged 45)

dir    old -> new                  slots   verdict changed / unchanged
UP     FAILED -> FUNCTIONAL          365   365 / 0
UP     FAILED -> SANDBOXED            45    0 / 45
DOWN   FAILED -> ABSENT               27    27 / 0     # round_3 wipeout（43 ABSENT）
DOWN   FUNCTIONAL -> ABSENT           16    16 / 0     # 同上

loader      slots    dFUNC  dLOADED  dFAILED dFUNC(fold)
forge         118      +69        0     -114        +69
paper         109      +94        0     -105        +94
fabric        108     +106        0     -108       +106
quilt          45      +44        0      -45        +44
none           45      +30        0      -45        +30
neoforge       27       +7        0      -20         +7
spigot          1       -1        0        0         -1

Notes
  - SANDBOXED 槽位: old=0 new=45（verify_round.py L462 将其计入 tally FUNCTIONAL 桶）
  - ABSENT 槽位: old=0 new=43（不计入 F/L/FAILED 任一桶，但占 TOTAL）
  - 仅 old 存在的轮次（未参与对比）: [4]
  - 1 个变化槽位的文件名变了（manifest 版本升迁，如 4.1.9 -> 4.1.10）
  - 45/453 处状态变化的 report-verdict 未变（判据口径差异），其余 408 处为运行时变化
```

门禁行为验证：`--rounds 1,5 --fold-loaded --fail-on-regress` → exit 0（+57，无 FUNCTIONAL 流失）；全量 `--fold-loaded --fail-on-regress` → exit 3（round_3 有 16 个 `FUNCTIONAL->ABSENT` 真实流失）；`--rounds 4`（new 侧无该轮）→ exit 2；`--old /nope` / `--rounds 1,x` / `--json` 目录不存在 → exit 1；自比（`--old results --new results --rounds 1`）→ 0 变化、exit 0。

### 复跑后建议命令

```bash
# 复跑前：先给当前 results 打快照（混沌会覆盖 round_*/verify.txt）
cp -a results results_pre_r7            # 只读快照，勿 git 操作

# 复跑后：同判据（新 vs 新）→ raw 口径即可，FUNCTIONAL 提升应直接可见
python3 scripts/functional_delta.py --old results_pre_r7 --new results \
        --json results/analysis/functional_delta_r7.json --fail-on-regress

# 若要与 v8_0 旧归档对比：必须折叠，否则会读到 -87% 的假回归
python3 scripts/functional_delta.py --old results_v8_0 --new results --fold-loaded
```

## REQUESTS

1. **复跑前务必先快照**：`results/round_*/verify.txt` 会被混沌覆盖，请主代理在重跑前执行 `cp -a results results_pre_r7`（或告知既有的复跑前归档目录名），否则没有同判据基线可对比。
2. **确认基线口径**：若主代理打算以 `results_v8_0` 为基线汇报 Round 7 提升，请务必附 `--fold-loaded` 结果；raw 口径的 `-87.1%` 是判据从「NEXUS_LOADED 即 FUNCTIONAL」改为「行为级证据」造成的，不是回归。
3. **（可选）round_4 归档缺失**：当前 `results/round_4/` 无 `verify.txt`（v8_0 有）。若 Round 7 复跑仍缺该轮，建议补跑或从报告中排除，避免 15/16 轮的覆盖率被误读。
4. **（可选）门禁接入**：`--fail-on-regress` 可直接挂在混沌脚本尾部（exit 3 = FUNCTIONAL 流失），但建议同时固定 `--json` 产物路径以便跨轮追溯。
