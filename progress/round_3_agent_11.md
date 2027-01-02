# SA-3.11 Round 3 — chaos_monitor.py 轮询监控加固

## STATUS
DONE — 新建 `tools/chaos_monitor.py`（659 行，py_compile PASS）。与既有 `scripts/chaos_monitor.py`（快照归纳器，只读出报表）互补的**看门狗型**旁路监控：while+sleep 轮询主循环、每拍心跳、三态退出码（0=completed / 1=crashed / 2=timeout）+ 每拍原子落盘的结构化 JSON 结果。内置 `--self-test` 9/9 PASS；外部合成日志三态冒烟 5/5 PASS；对仓库真实日志（round_6/round_7 共 586KB+）只读回放零误报。未改 `src/`、未启动游戏、无 git 写操作。

## CHANGES
1. `tools/chaos_monitor.py`（新建，本轮唯一改动文件）
   - **轮询主循环**（`ChaosMonitor.run`）：`while True` + 分片 sleep（≤0.25s/片，保证停止请求响应上限），`time.monotonic()` 计时（墙钟回拨不影响超时判定）；deadline 与 sleep 双重封顶，循环不可能无限期挂住。
   - **增量日志读取**（`LogReader`）：offset 游标，绝不整文件重扫；截断/轮转（size 回退或 inode 变化）自动归零重扫；单拍单日志读上限 `--max-bytes-per-poll`（默认 8MB）防突发巨量写入卡死一拍；半行残留缓冲上限 1MB 防内存无界；`poll()` 永不抛异常（IO 错误就地转 `last_error` 记账，心跳照常输出）；UTF-8 增量解码器避免多字节字符在块边界被劈坏。支持 `--log` 多路日志与 `--skip-existing`（挂载到在跑日志，从末尾起读）。
   - **标记检测**：完成标记默认 `NEXUS-ROUND-SUMMARY` / `ALL ROUNDS COMPLETED`；崩溃标记默认 `VerifyError` / `APPLICATION_ERROR` / `Exception in thread "main"`；带 `[NexusLoader]` 标签的 per-mod 诊断行默认**不计**宿主崩溃（与 `master_test_runner_v8.sh` 的 `server_crash_marker` 过滤口径一致，`--ignore-substr`/`--no-ignore-substr` 可调）。判定序：崩溃 > 完成 > 进程退出 > 看门狗 stall > deadline（负面门禁"没崩溃≠通过"的同向保守）。
   - **crash-reports 非空**：`--crash-dir`（可重复）按 v8 `crash_reports_nonempty` 的 `ls -A | wc -l` 口径计条目数，非空即崩溃态，计数入 JSON。
   - **进程存活**：`--pid` / `--pidfile`（取文件首个整数 token）。`os.kill(pid,0)` 探活 + Linux `/proc/<pid>/stat` 僵尸态识别（僵尸对 kill 探活仍"成功"，但业务上已死——不识别会让看门狗陪死进程空等到超时）。进程退出且未见完成标记 → 崩溃态 `process-exited`。
   - **看门狗**：`--stall-timeout SEC`，日志连续零增长达阈值 → 超时态 `log-stall`（0=关闭）。
   - **心跳**：每拍一行 `[chaos-monitor] poll=N elapsed=X/Ts state=… last-marker=… log=<bytes>B(+delta) crash-dirs=N pid=…`，含任务要求的 elapsed / last-marker / log-size 三要素。
   - **三态退出码 + JSON**：`--result PATH`（默认 `<首个log>.monitor.json`），**每拍**原子落盘（临时文件 + `os.replace`），硬杀也能拿到最后一拍状态；字段含 `state`（running/completed/crashed/timeout/interrupted/error）、`reason`、`exit_code`、`final`、`started_at/ended_at`、`elapsed`、`polls`、`bytes_read`、`io_errors`、`last_error`、`markers.completed[]`、`markers.crash[]`、`first_crash_line`、`logs[]`（size/read/resets）、`crash_dirs{}`、`pid{}`、`interrupt_signal`。结果写入失败只告警，绝不掩盖监控退出码。
   - **退出码契约去歧义**：`argparse` 用法错误改为 **64**（默认 2 会与"超时态"撞车）；监控自身内部 bug 走 **70**（`error` 态，绝不冒充三态）；SIGINT/SIGTERM 优雅打断走 130/143（`interrupted` 态，信号处理器只置标志不抛异常，JSON 照落）。
   - **参数校验**：timeout/interval/max-bytes 必须为正、stall 非负、至少一个完成标记、崩溃标记与 crash-dir 至少配一项（否则崩溃不可观测）；interval 封顶 60s 防手滑配置把监控拖成休眠。

## SMOKE
### 1) 内置冒烟 `python3 tools/chaos_monitor.py --self-test`（rc=0）
```
── chaos_monitor --self-test（三态 + 边界冒烟）──
  [PASS] S1 完成标记 → exit 0 / state=completed
  [PASS] S1b ALL ROUNDS COMPLETED → exit 0
  [PASS] S2 崩溃标记 → exit 1 / state=crashed / first_crash_line 非空
  [PASS] S3 超时 → exit 2 / state=timeout / 心跳每拍一行
  [PASS] S4 crash-reports 非空 → exit 1 / crash_dirs 计数入 JSON
  [PASS] S5 [NexusLoader] 诊断行不计崩溃 → exit 2 / crash 标记为空
  [PASS] S6 进程退出且无完成标记 → exit 1 / process-exited
  [PASS] S7 截断重扫 + 半行残留拼接
  [PASS] S8 非法参数 → exit 64
9/9 PASS ✅
```
### 2) 外部合成日志三态冒烟（临时目录，断言退出码与 JSON；rc=0）
```
=== 场景1 完成态 ===  （日志含 NEXUS-ROUND-SUMMARY）
[chaos-monitor] poll=1 elapsed=0.0/3s state=COMPLETED last-marker=NEXUS-ROUND-SUMMARY components=64 ok=64 log=53B(+53) crash-dirs=0 pid=-
[chaos-monitor] DONE state=completed reason=completion-marker polls=1 elapsed=0.0s exit=0 result=.../c1.json
JSON: state=completed reason=completion-marker exit_code=0 final=True polls=1 bytes=53 crash=[] completed=['NEXUS-ROUND-SUMMARY components=64 ok=64']
ASSERT exit=0==0 -> PASS

=== 场景2 崩溃态 ===  （日志含 Exception in thread "main" java.lang.VerifyError）
[chaos-monitor] poll=1 elapsed=0.0/3s state=CRASHED last-marker=Exception in thread "main" java.lang.VerifyError: Bad log=70B(+70) crash-dirs=0 pid=-
[chaos-monitor] DONE state=crashed reason=crash-marker polls=1 elapsed=0.0s exit=1 result=.../c2.json
JSON: state=crashed reason=crash-marker exit_code=1 final=True polls=1 bytes=70 crash=['Exception in thread "main" java.lang.VerifyError: Bad'] completed=[]
ASSERT exit=1==1 -> PASS

=== 场景3 超时态 ===  （日志无任何标记，--timeout 0.6）
[chaos-monitor] poll=6 elapsed=0.5/1s state=RUNNING last-marker=- log=22B(+0) crash-dirs=0 pid=-
[chaos-monitor] poll=7 elapsed=0.6/1s state=TIMEOUT last-marker=- log=22B(+0) crash-dirs=0 pid=-
[chaos-monitor] DONE state=timeout reason=deadline polls=7 elapsed=0.6s exit=2 result=.../c3.json
JSON: state=timeout reason=deadline exit_code=2 final=True polls=7 bytes=22 crash=[] completed=[]
ASSERT exit=2==2 -> PASS

=== 附加A 看门狗 stall ===  （--stall-timeout 0.5，日志零增长）
[chaos-monitor] poll=6 elapsed=0.5/5s state=TIMEOUT last-marker=- log=7B(+0) crash-dirs=0 pid=-
[chaos-monitor] DONE state=timeout reason=log-stall polls=6 elapsed=0.5s exit=2 result=.../c4.json
ASSERT exit=2==2 -> PASS

=== 附加B 轮询中途检出完成标记 ===  （启动 0.6s 后才追加 ALL ROUNDS COMPLETED，证明非启动时一次性快照）
[chaos-monitor] poll=7 elapsed=0.6/5s state=COMPLETED last-marker=ALL ROUNDS COMPLETED log=35B(+21) crash-dirs=0 pid=-
[chaos-monitor] DONE state=completed reason=completion-marker polls=7 elapsed=0.6s exit=0 result=.../c5.json
ASSERT 中途检出 -> PASS (polls=7)

SMOKE SUMMARY: 5/5 PASS ✅
```
### 3) 加固路径与真实数据只读回放
- SIGTERM 打断：`state=interrupted reason=signal-15 exit=143 final=True signal=15`，心跳与 JSON 均正常落盘。
- 真实日志只读回放（`--result` 落 /tmp，零写入仓库）：`results/round_7/nexus-loader.log`（586,913B）→ `completed` exit 0，`crash_n=0`（per-mod 诊断行过滤在真实数据上零误报）；`results/round_7/run.out`、`results/round_6/run.out`、`results/dual_end/run_all.log` 同为 `completed` / `crash_n=0`。
- `--pidfile` + `--skip-existing`：历史 `NEXUS-ROUND-SUMMARY` 被跳过（bytes=0），pid 存活，到点 `timeout/deadline` exit 2。
- 仓库内未找到含宿主级崩溃标记的真实日志，崩溃路径以合成日志覆盖（S2/S4/S6）。

## REQUESTS
- 无阻塞请求。备注两条供主代理参考：
  1. `ALL ROUNDS COMPLETED` 字面量目前仓库脚本中不存在（v8 末行是 `===== MASTER TEST RUNNER v8 COMPLETE =====`），本工具按任务要求内置为默认完成标记之一；若主控要输出该契约行，需在 `master_test_runner_v8.sh` 末尾补一行（非本代理名下文件，未动）。
  2. 建议后续主控/CI 以 `python3 tools/chaos_monitor.py --log … --pidfile … --crash-dir server/crash-reports --result …` 作为统一看门狗入口，消费方只认 `exit_code ∈ {0,1,2}` 与 JSON 的 `state`（`64/70/130/143` 分别为用法错误/监控自身错误/被打断，不应计入三态结论）。
