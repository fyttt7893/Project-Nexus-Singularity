# Round 7 — Agent 6 (SA-7.6) verify_round ABSENT×N 分级记账（round7_plan R7-8）

- Task ID: R7-6（执行 round7_dispatch_plan.md 派发项 R7-8）
- Started: 2027-01-01 UTC
- STATUS: DONE

## 任务（R7-8 分级记账）与实现

1. `scripts/verify_round.py`：absent 槽 = ABSENT_FROM_REPORT 且无日志回退
   （Loaded successfully）证据。单轮 `absent*2 >= total`（≥50%，整数式无浮点
   边界）→ HARNESS-WIPEOUT：absent 槽 status=ABSENT 独立计数（不逐槽计
   FAILED），逐槽行保留 + absent=true 槽清单标注；<50% 保持逐槽 FAILED 语义。
   计数行 `FUNCTIONAL x / LOADED y / FAILED z / TOTAL n` 格式不变
   （chaos_monitor RE_TALLY 兼容）；新增 absent 单列行
   `ABSENT X / N total (P%)`；WIPEOUT 时输出独立计数段 + SUGGEST 行
   （查 nexus-boot-failed.txt，附 EVIDENCE：文件在场首行 / run.out:N
   'premain failed'）。exit：failed>0 或 wipeout → 1（非 ≥2，保证 runner 仍
   tee verify.txt 进主控日志）。
2. `scripts/aggregate_v8.py`（absent 适配段）：failed/唯一失败组件排行/
   重型表均排除 absent 槽（wipeout 轮自灭≠组件失败，OTHER 家族污染清除）；
   对历史污染 CSV（自灭轮 status=FAILED）按同规则回溯分级 + 旧格式
   verify.txt 的 absent/wipeout 从 CSV 回填（failed 同步降为降级口径）；
   顶层新增 absent_slots / harness_wipeout_rounds，per-round 增 ABSENT 列 +
   [HARNESS-WIPEOUT] 标记，heavy 表增 absent=N。
3. chaos_monitor.py 零改动兼容（R7-13 名下）：status=ABSENT 被
   RE_SLOT 白名单过滤 → 家族分布自动去污染（重放实测）。

## Work Log

- [15:0x] 建档；勘验 verify_round.py L52/76（ABSENT 默认 verdict + 日志回退）、
  aggregate_v8.py 聚合段、chaos_monitor.py RE_TALLY/RE_SLOT/SLOT_STATUSES 消费面。
- 发现：自灭期 R01 归档已被修复后重跑覆盖；历史缺报告真实样本 =
  master_v95r2.log R01（3×ABSENT fixture 槽，4.1%）与 master_v95_full.log
  R13（F0/L0/X73 但仅 3×ABSENT——真全 FAILED 非自灭）。≥50% 自灭形态按
  dispatch_plan §1 真实 premain 栈合成重放（/tmp/r76_replay 沙箱，只读拷贝，
  不触碰运行中混沌的 results/summary.csv 与 round_N/）。
- [15:2x] 实现两脚本 absent 适配段 + py_compile 通过 + 沙箱重放 6 轮矩阵 +
  chaos_monitor feed() 兼容实测 + 真实仓数据聚合复跑（rounds 1,2,3,5,6,7
  健康，absent=0 / wipeout=[]，与旧口径数值一致）。

## 验证输出（py_compile + 数据重放，沙箱 /tmp/r76_replay）

- `python3 -m py_compile scripts/verify_round.py scripts/aggregate_v8.py` → PY_COMPILE_OK
- 重放矩阵（R1/R2=真实新数据；R9=自灭合成；R10/R11=部分缺报告；R12=历史污染）：

| 轮 | absent/total | 占比 | 分级 | FAILED 计 | exit |
|---|---|---|---|---|---|
| R1 真实（健康） | 0/73 | 0% | 无升级 | 30 | 1 |
| R2 真实（健康） | 0/73 | 0% | 无升级 | 36 | 1 |
| R9 合成自灭（无报告+premain 栈） | 73/73 | 100.0% | HARNESS-WIPEOUT | 0 | 1 |
| R10 部分（报告剔 40 artifact） | 43/73 | 58.9% | HARNESS-WIPEOUT | 10（真失败） | 1 |
| R11 部分（剔至 36 absent） | 36/73 | 49.3% | **不升级**（逐槽 FAILED 保留） | 52（含 36 absent-failed） | 1 |
| R12 历史污染（旧格式全 FAILED） | 73/73（CSV 回溯） | 100% | HARNESS-WIPEOUT（回溯） | 0（降级后） | — |

- R9 输出（尾行）：`FUNCTIONAL 0 / LOADED 0 / FAILED 0 / TOTAL 73` /
  `ABSENT 73 / 73 total (100.0%)` / `HARNESS-WIPEOUT: …` / `absent=true 槽:
  全部 73 槽 (1-73)` / `SUGGEST: 查 nexus-boot-failed.txt…` /
  `EVIDENCE: nexus-boot-failed.txt 在场: 2027-01-01T13:59:13Z premain failed…；
  run.out:3 有 'premain failed' 行`
- R1 健康回归：计数行与重跑前 verify.txt 逐字节一致（F8/L35/X30/T73）+ 新增
  `ABSENT 0 / 73 total (0.0%)`。
- aggregate 重放：`slots: total=438 FUNCTIONAL=10 LOADED=100 FAILED=128
  ABSENT=189`；`HARNESS-WIPEOUT rounds: 9,10,12`（R11 正确未升级）；
  TConstruct fails=3（仅活跃轮）；heavy 表 absent=2~3 不计 failed。
- chaos_monitor feed() 实测（R7-13 文件零改动）：R9 tally 解析 failed=0、
  槽位捕获 0、家族分布 {}（旧口径 OTHER×73 污染消失）；R1 捕获 73 槽
  F5/L35/X30/S3 无回归；R10 捕获 30 槽（43 ABSENT 被白名单过滤）。
- 历史数据交叉核对：v95r2 R01 与 v95_full R13 均 3×ABSENT/73=4.1%<50% →
  新分级保持逐槽 FAILED（真全 FAILED 轮不误报自灭）✓。

## REQUESTS

1. R7-13（chaos_monitor 自灭模式识别）：可直接消费 verify.txt 的
   `HARNESS-WIPEOUT` 行与 `ABSENT X / N total` 行；RE_SLOT 白名单已天然过滤
   ABSENT 槽（本轮实测），建议快照判定挂接 tally+ABSENT 双源。
2. R7-6/R7-4（premain 可见化/PROBE-BEAT）：nexus-boot-failed.txt 落服务端 cwd
   时请归档进 results/round_N/（verify_round 的 EVIDENCE 行会自动指向并引首行）。
3. 主代理：R01 自灭期（14:14 归档，已被覆盖）如需正式 HARNESS-WIPEOUT 记账，
   可用本分级对旧 summary.csv 回溯（aggregate 已内置同规则回溯）。
