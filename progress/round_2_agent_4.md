# Round 2 — Agent 4（SA-2.4）混沌主控轮询加固

- 日期：2026-01-02（Round 2）
- 名下文件：`scripts/master_test_runner_v8.sh`（唯一改动文件；未做任何 git 操作）
- JDK：`/home/z/my-project/tools/jdk21`（脚本内 JDK 探测链已覆盖，本次未改）

## STATUS

DONE（代码 + 自测完成；未启动游戏/未跑真实轮次——按任务禁止项，仅静态与桩测试）。

## CHANGES（`scripts/master_test_runner_v8.sh`，行号为改后）

| 行号区间 | 内容 |
|---|---|
| 8-9 | 头部步骤说明：步骤 4 补注「while+sleep 轮询 + crash 标记零容忍」 |
| 17-19 | 头部步骤说明：新增步骤 7.5「V9.7 真实客户端 GUI（每轮一次，非每宿主）」 |
| 176-210 | **新增服务端崩溃标记轮询辅助**：`LIT_CRASH_MAIN_THREAD='Exception in thread "main"'`（内联，锚点 real_client_gui_test.sh:120）、`SERVER_CRASH_MARKERS=(NEGATIVE_MARKERS… + 主线程异常)`、`server_crash_marker()`（单次 `grep -hF -e… -e…` 扫 `logs/round_N_run.out` + `nexus-loader.log`，**过滤含 `[NexusLoader]` / `NEXUS-MOD ` 的 per-mod 诊断行**——该面属 verify_round 计数面，与既有「服务端诊断串不在门禁 grep 面」边界一致，避免健康轮假阳性）、`server_crash_fail()`（打印 `FATAL: server crash marker during <阶段>: <行>` + 轮级 `$RDIR/failures.txt` + 全局 `results/failures.txt`（→ 末尾非零退出）+ 归档 run.out/nexus-loader.log/latest.log） |
| 211-241 | **新增 `real_client_gui_slot()`**：`REAL_GUI_VERSION=1.21.1` / `REAL_GUI_TIMEOUT=600`（可用环境变量覆盖，默认值与任务规定逐字一致）；`real_client/1.21.1/classpath.txt` 缺失 → 打印 `REAL-CLIENT-GUI: SKIP(assets)` 且不记失败；存在 → `bash scripts/real_client_gui_test.sh --version 1.21.1 --work results/master_v8/real_gui_r<N> --timeout 600`（先 `rm -rf` 工作目录，防陈旧 crash-reports 污染断言），rc!=0 → `FAIL REAL-CLIENT-GUI: rc=<n>` + `results/failures.txt` 记 `real-client-gui-failed`，**恒 return 0 不中断整轮**；rc=0 → `REAL-CLIENT-GUI: PASS` |
| 327-355 | **Done 等待循环改 while+sleep 轮询**（原 `for i in $(seq 1 300)`）：每拍依次判 `Done (`（`LIT_SERVER_DONE`，-F）/ crash 标记 / 进程存活，2s 一拍上限 300 拍（600s 不变）；crash 命中 → `server_crash_fail "Done wait"` + `pkill -9` + `continue`（该轮 FAILED，继续下一轮）；no-done / BASE-VERSION 分支行为逐字保留 |
| 427-456 | **SUMMARY 等待循环改 while+sleep 轮询**（原 `for j in $(seq 1 450)`）：每拍判 `NEXUS-ROUND-SUMMARY`（`LIT_ROUND_SUMMARY`）/ crash 标记 / 自毁采样（T1 premain 栈、T2 >300s 静默，触发点与旧实现等价：j=165 拍）/ 进程存活，2s 一拍上限 450 拍（900s 不变）；crash 命中优先于 WIPEOUT 判定 → `server_crash_fail "probes wait"` + `continue` |
| 506-521 | **网关就绪改轮询**（原裸 `sleep 3`）：while+sleep 轮询 `GATEWAY_RUNNING` 完成标记（HeadlessClient.java:253，内联字面量），上限 30×1s + 保留 3s 稳态窗口；网关绑定慢于 3s 时不再产生 status-via-gateway 证据缺失的假 FAILED |
| 566-582 | **优雅停止循环改 while+sleep 轮询**（原 `for i in $(seq 1 30)`）：2s 一拍上限 30 拍（60s 不变）+ 每拍 crash 标记监测；停止期崩溃 → `server_crash_fail "graceful stop"` 后 break 并照常归档（证据保留，不中断本轮收尾） |
| 621-623 | **真实 GUI 调用点**：F7 双端 harness 段之后、轮末归档之前调用 `real_client_gui_slot`（每轮一次） |

兼容性：参数（`ROUNDS` / `JDK` / `NEXUS_DIST_LOCK*`）、轮转、RCON、网络验证、WIPEOUT 双层记账、neg_trip 负面门禁、末尾退出码判定全部未改；新增两个可选环境变量（`REAL_GUI_VERSION` / `REAL_GUI_TIMEOUT`）仅提供默认值覆盖能力，不传即任务规定值。

## COMPILE

- `bash -n scripts/master_test_runner_v8.sh` → **SYNTAX OK**（改后 699 行；shellcheck 未安装）。
- 隔离沙箱桩测试（`/tmp/sa24_test`，仅提取新增函数块 + 真实 `gate_literals.sh`，**未启动游戏**）：
  - `server_crash_marker`：无日志 → 无命中；`NEXUS-MOD … :: java.lang.VerifyError` / `CastShim … VerifyError` 诊断行 → 被过滤（无假阳性）；裸 `Exception in thread "main" java.lang.VerifyError` → 命中；裸 `APPLICATION_ERROR` → 命中。
  - `real_client_gui_slot`：classpath 缺失 → `REAL-CLIENT-GUI: SKIP(assets)`、rc=0、failures.txt 无新增；桩脚本 rc=1 → 记 `real-client-gui-failed`、函数 rc=0（不中断）；桩脚本 rc=0 → `REAL-CLIENT-GUI: PASS`、failures.txt 无新增。

## REQUESTS

1. **真实 GUI 覆盖范围确认**：当前仅在「正常走完 8/8 的轮次」调用真实 GUI 验证；早停轮（fetch 失败 / no-done / BASE-VERSION 不符 / HARNESS-WIPEOUT）该轮已 FAILED，按既有「WIPEOUT 跳过 F8/RCON/双端」纪律一并跳过（省 ~10min/轮）。若要求早停轮也跑真实 GUI，请在下一轮明确，我再加 4 处调用点。
2. **gate_literals.sh 契约上移**：本次内联了 `Exception in thread "main"`（real_client_gui_test.sh:120 同款）与 `GATEWAY_RUNNING`（HeadlessClient.java:253）两个字面量；该文件非本代理名下，建议其 owner 在下一轮并入契约清单（`LIT_CRASH_MAIN_THREAD` / `LIT_GATEWAY_RUNNING`）后由我改为引用。
3. **Xvfb 依赖**：`real_client_gui_test.sh` 依赖 Xvfb（沙箱已具备 `/usr/bin/Xvfb` 与 `tools/xwd2png.py`；`xdpyinfo` 缺失 → 走 Xvfb 分支，符合预期）。若在其他环境跑主控，缺 Xvfb 会使每轮真实 GUI 记 FAILED（非 SKIP）——如需「环境缺失=SKIP」语义请确认。
4. **崩溃面边界复核**：crash 标记 grep 面已排除 `[NexusLoader]` 标签行（per-mod FAILED_DIAGNOSED 诊断串）。若后续希望把「per-mod VerifyError 数量超阈值」也升级为轮级失败，应由 verify_round.py 计数面判定，不宜在轮询面直接 grep。
