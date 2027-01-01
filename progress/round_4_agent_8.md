# Round 4 Agent 8 (SA-4.8) — R4-8 混沌监控归纳器（实时监控 + 下一轮派发清单）

- STATUS: DONE
- 交付物：`scripts/chaos_monitor.py`（py_compile 通过；增量 offset 状态、截断自动重扫、--watch 轮询、--dispatch 家族聚类派发、FAILED 诊断 top3 行富集 nexus-report.json→run.out→nexus-loader.log 只读链）
- 用法：
  - `python3 scripts/chaos_monitor.py`（单次快照，默认 /tmp/chaos_master.log）
  - `python3 scripts/chaos_monitor.py --watch 5`（秒级轮询）/ `--dispatch`（派发清单）/ `--reset` `--failed-limit 0` `--state P`
- 自测：v95 历史日志回归（R01 计数 F39/L0/X34/T73 ✓、负面门禁 10 条 VerifyError 事件 ✓、家族聚类 NSME×36/NSFE×6/NCDFE×15/OTHER×153 ✓）；增量(+110 行)、截断重扫、watch 三拍均通过。

## 第一份快照（2027-01-01 12:46:51Z，/tmp/chaos_master.log 17 行）

```
──── NEXUS CHAOS MONITOR · SNAPSHOT 2027-01-01 12:46:51 ────
log: /tmp/chaos_master.log · offset 1885/1885 B · lines 17 · mtime 12:35:34
run: 647dd9e8 v9.6-round3: 15+1/16子代理(SA-3.7超时由主代理接管收尾)——服务端NEXUS…
  start=2027-01-01T12:35:33Z end=- · gates: blocking-acceptance=FAILED F9=-
  PHASE: ABORTED — FATAL 中止：FATAL: v8 blocking acceptance FAILED（详见 results/master_v8.log 与 results/acceptance_v8/）
  PROGRESS: 0/16 轮完成
  COUNTS(已见槽位): FUNCTIONAL 0 / LOADED 0 / FAILED 0 / SANDBOXED 0 · 槽位 0
  NEGATIVE-GATE: 未出结论 · 触发事件 0 条
  FATAL[L17]: FATAL: v8 blocking acceptance FAILED（详见 results/master_v8.log 与 results/acceptance_v8/）
FAILED 槽位清单: 0 个
```

## REQUESTS

1. **【紧急·主控已中止】混沌主控 12:35 即 FATAL 退出**（pid 27436/27437 已死，11+ 分钟无新日志），未进任何轮次。根因（只读排查 results/master_v8.log 尾部）：
   `acceptance_v8.sh: line 71: /home/z/my-project/jdk21/bin/java: No such file or directory` → `FATAL: server did not reach Done` → 阻塞门禁 FAILED → exit 5。
   修复建议：主代理以 `JDK=/home/z/my-project/tools/jdk21` 环境变量重启主控（master_test_runner_v8.sh:21 `JDK="${JDK:-/home/z/my-project/jdk21}"` 默认路径陈旧；tools/jdk21/bin/java 实存）。重启后本监控器自动续读（截断→自动全量重扫；追加→新 run 头）。
2. acceptance_v8.sh 的 JDK 默认路径与 build.sh 的 tools/jdk21 约定不一致，建议下轮统一为 tools/jdk21（本代理按纪律未改他人脚本）。
3. 建议主代理每轮收割时跑 `--dispatch`，FAILED 家族（NSME/NSFE/NCDFE/超时/其他）聚类表可直接作下一轮子代理任务分配输入。
