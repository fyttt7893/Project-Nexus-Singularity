# Round 6 · SA-6.12 — rcon_client.py 逐条 flush + 会话截断排查（SA-5.12 REQUEST #5）

- 代理：SA-6.12（Round 6）
- 拥有文件：`scripts/rcon_client.py`（唯一改动）+ 本进度文件
- 纪律：未改 src；无 git 操作；未启动游戏；冒烟资产全部在 `/tmp/sa6_12_rcon_smoke/`（mock 服务端 + 驱动），未落仓库

## STATUS

DONE — 截断根因定性（版本错位，非会话截断）+ 客户端会话加固（4 处真缺陷修复）+ mock RCON 冒烟 6 用例 22 断言 PASS（9/9 送达 ×2 模式实证）+ verify_round 解析兼容 9/9 OK。

## ROOT-CAUSE

### 结论：round_16 "rcon.log 只落 6/9" 是**新旧命令表版本错位**，不是 RCON 会话截断

SA-5.12 以当前 `master_test_runner_v8.sh` 的 9 元素 `CMDS` 数组为分母，去比对 08:24 归档的 `results/round_16/rcon.log`；该归档实际由当时的 **6 元素数组**跑出。证据链（全部只读复核）：

| # | 证据 | 位置 | 推论 |
|---|---|---|---|
| 1 | rcon.log 共 6 段：`list`→玩家列表、`nexus-verify`→11 pass、`nexus diag`→Brigadier "Incorrect argument…nexus diag<--[HERE]"、`chunky`→DENIED、`luckperms`→`(empty response)`、`serverredirect`→DENIED；末尾是分隔线，**无 traceback** | `results/round_16/rcon.log` 18 行 | 响应逐条对齐、无错位；Python 正常退出（若有异常会有 traceback；块缓冲下被 SIGKILL 则 1.5KB 不会完整落盘）→ **argv 就是 6 条** |
| 2 | `Thread RCON Client /127.0.0.1 started` 08:24:12 → `… shutting down` 08:24:12（**同秒**） | `results/round_16/latest.log:6101,6112` | 客户端正常关闭连接后服务端线程退出。若是第 7 条命令读超时中止，线程会多活 30s（旧客户端超时 30s）；若是中途崩溃，rcon.log 会有 traceback |
| 3 | 4 条 `HostCommandBridge: console dispatched`：nexus-verify / chunky / luckperms / serverredirect | `latest.log:6102-6110` | 恰为 6 条命令中**全部** Bukkit 桥接命令（`list` 与 `nexus diag` 走 vanilla 路径，本就无 bridge 分发行）→ "宿主只见 4 次 dispatch" 是 6 条的完整集合，不是丢失 |
| 4 | 6 条命令 = `master_test_runner_v4.sh:224` 的 `CMDS="list nexus-verify nexus diag chunky luckperms serverredirect"`；`>>> nexus diag` 单行回显 + Brigadier 错误点名整串 → 数组形态（非词拆分） | `scripts/master_test_runner_v4.sh:224` | 当时 v8 系 runner 用的是 6 元素数组 |
| 5 | 9 元素数组（新增 `chunky version` / `lp info` / `serverredirect version`）标注为 **V9.7 R4** | `master_test_runner_v8.sh:616-619` | 该编辑晚于 08:24 的 round_16 运行；"6/9" 的分母是后加的 |
| 6 | 更早的 `results_v8_0/round_16/rcon.log`（04:55）显示 `>>> nexus` / `>>> diag` 两段 | `results_v8_0/round_16/rcon.log` | 那才是真实的历史 bug（未引号 `$CMDS` 词拆分），R5-8 已以数组形态修复；08:24 的 results/round_16 是修复后的重跑 |

因此 `chunky version` / `lp info` / `serverredirect version` "从未到达服务端" 是因为**当时根本没下发**（不在命令表里），不是客户端丢弃。

### 但旧客户端确有 4 处可致"真截断"的缺陷（本轮修复）

旧循环 `for cmd: sendall(); read_packet()` 形式上是串行（发一条等一条），但：

1. **每条命令只读一个响应包**。Source RCON 约定多包响应以空 `RESPONSE_VALUE` 收尾；服务端若对一条命令回 N 包，后续每条命令的响应都会错位一格（下一条读到上一条的空终止包 → 误记 `(empty response)`），末条命令读到 30s 超时。`nexus-verify` 已是 1.2KB 多行输出，输出再大即触发。
2. **单条异常中断整个会话**。任一 `socket.timeout` / `ConnectionError` 直接抛出 `main()`，剩余命令永不发送；traceback 仅靠 stderr，若被 harness `timeout`/kill 包装则完全无痕。
3. **stdout 无 flush**。重定向到文件时为块缓冲，进程被杀时段落丢失。
4. **无汇总行**。runner 只看退出码（且旧实现只要循环跑完就返回 0），"发了 9 条只回 6 条"对 harness 不可见。
5. 附带：`read_packet` 不校验 `length`，流错位时 `struct.error` 或超长读。

## CHANGES（`scripts/rcon_client.py`，接口/输出契约不变）

- 契约保持：用法 `rcon_client.py <host> <port> <password> <cmd>...`；回显 `>>> <cmd>\n` + 响应体 + 60 个 `-` 分隔线（`verify_round._rcon_cmd_code` / `gate_literals.LIT_RCON_ECHO_PREFIX` 消费面不变）；空响应占位 `(empty response)` 不变；认证失败退出码 2 不变。
- `read_response(sock, req_id)`：首包等待 **CMD_TIMEOUT=5s**；之后每包等待 DRAIN_TIMEOUT=0.5s，读到「已有非空载荷后的空包」视为终止包立即返回，续读超时亦返回；多包载荷按协议原样拼接；首包为空时不立即判定（兼容单空包响应与上一条迟到终止包）；首包 id 不匹配打 `WARN:` 到 stderr；包数上限 64 防泛洪。**首包超时抛出**（= 本条无响应），续读超时才视为收完。
- 主循环逐条 `try/except`：发送失败 → `traceback` + `!!! SEND FAILED: <cmd>`；无响应/断连 → `traceback` + `!!! NO RESPONSE: <cmd>` + `drain_stale()`（0.2s×4 尽力排空残留包，避免污染下一条命令的响应面）；两种情况均**继续剩余命令**。异常行不用 `>>> ` 前缀、不输出分隔线，故不会被 verify_round 误认为响应体（避免假证据）。
- 所有 `print` 加 `flush=True`（逐条落盘）。
- 末行 **`RCON-SUMMARY sent=N received=M`**（`finally` 打印，连接失败/认证失败也有 `sent=0 received=0`）；退出码：0 = 全部命令收到响应（含空响应）；1 = 会话不完整（`received < 命令数`）或连接失败；2 = 认证失败/无命令。`master_test_runner_v8.sh` [7/8] 段按非零记 `FAIL RCON`，截断不再静默通过。
- `read_packet` 增加 `length` 合法域校验（10 B ～ 4 MiB）。
- 超时常量：连接 30s / 认证 10s / 每命令首包 5s / 续读 0.5s。
- 开发中冒烟抓到并修正一处自引入缺陷：首版把首包超时也 `break` 成空响应（T3 显示 `received=9`），已改为首包超时抛出。

## SMOKE

资产（/tmp，未入仓库）：`/tmp/sa6_12_rcon_smoke/rcon_mock_server.py`（python socket 实现 Source RCON 最小面：AUTH 双包/拒绝、EXECCOMMAND 回显、single/multi 模式、`silent` 不回包、`die` 断连、`empty` 空包；每条收到的命令 fsync 落盘）+ `run_smoke.py`（6 用例 22 断言）。命令表取 v8 runner 的 9 条真实命令。

```
$ python3 /tmp/sa6_12_rcon_smoke/run_smoke.py
  PASS T0 无命令退出码 2
[T1-single] rc=0 elapsed=4.5s server-received=9
  PASS T1 服务端收到 9/9 且顺序一致
  PASS T1 退出码 0
  PASS T1 9 条回显
  PASS T1 每段响应体逐条对齐（错位=[]）
  PASS T1 RCON-SUMMARY sent=9 received=9
  PASS T1 汇总行为末行
  PASS T1 无 traceback
[T2-multi] rc=0 elapsed=0.0s server-received=9
  PASS T2 服务端收到 9/9
  PASS T2 退出码 0
  PASS T2 多包载荷重组且无错位（错位=[]）      ← 旧实现在此模式会整体错位一格
  PASS T2 RCON-SUMMARY received=9
[T3-timeout] rc=1 elapsed=9.2s server-received=9   ← 第 5 条 'silent' 无响应
  PASS T3 超时后剩余命令仍送达（9/9）            ← 旧实现在此会中止，后 4 条永不发送
  PASS T3 会话不完整退出码 1
  PASS T3 超时命令落 traceback
  PASS T3 RCON-SUMMARY sent=9 received=8
  PASS T3 其余 8 段响应体完好
[T4-auth] rc=2 elapsed=0.0s server-received=0
  PASS T4 认证失败退出码 2
  PASS T4 RCON-SUMMARY sent=0 received=0
  PASS T4 认证失败不派发命令
[T5-disconnect] rc=1 elapsed=1.0s server-received=3   ← 第 3 条 'die' 服务端断连
  PASS T5 断连前 3 条送达
  PASS T5 退出码 1
  PASS T5 断连落 traceback
  PASS T5 RCON-SUMMARY received=2
============================================================
SMOKE PASS: 6 cases (T0-T5), 9/9 delivery asserted in T1/T2
```

T3 实际输出片段（异常落盘 + 继续）：
```
>>> chunky
OK:chunky
------------------------------------------------------------
Traceback (most recent call last):
  File ".../scripts/rcon_client.py", line 160, in main
    text = read_response(sock, req_id)
  ...
TimeoutError: timed out
!!! NO RESPONSE: 'silent'
>>> luckperms
OK:luckperms
...
RCON-SUMMARY sent=9 received=8
```

下游兼容：用新客户端 T1 输出喂 `verify_round._rcon_cmd_code`，9 条命令全部 → `OK`（回显前缀/响应体/分隔线/汇总行位置均不污染判定）。

## REQUESTS

1. **scripts/master_test_runner_v8.sh [7/8]（非本代理领地）**：客户端现在末行输出 `RCON-SUMMARY sent=N received=M`，建议 runner 把该行 `tee -a results/master_v8.log`（现只 `head -8`，看不到汇总），并在 `received<sent` 时把 rcon-session-failed 的原因写入 failures.txt；可顺带把 `head -8` 改为 `head -8; tail -1`。
2. **scripts/verify_round.py**：可消费 `RCON-SUMMARY` 区分「会话不完整导致某命令无回显」与「命令未被探针」——目前二者在 (a) 证据面都表现为 None；建议会话不完整时在 summary 标注 `[RCON-PARTIAL sent=9 received=6]`，避免再次把版本错位/会话截断误读为插件行为。
3. **文档修正（results/analysis/round5_loaded_uplift.md:164，非本代理领地）**：SA-5.12 的"rcon 探针会话截断 9→6"结论应改为"旧 6 命令数组归档 vs 新 9 命令数组的版本错位；服务端 4 次 dispatch = 6 条中全部桥接命令"，以免后续轮次重复排查。
4. **可选**：把 `/tmp/sa6_12_rcon_smoke/{rcon_mock_server.py,run_smoke.py}` 升格为 `scripts/rcon_smoke.py`（需文件所有权），作为 rcon_client.py 的回归冒烟（无需真实服务端，<15s）。
5. 客户端侧已排除为 RCON 证据缺口的成因；剩余缺口全在服务端/桥接面（控制台 `hasPermission` 恒 false → DENIED、adventure 输出不入 RCON 响应），仍以 SA-5.12 REQUEST #1/#2 为准。
