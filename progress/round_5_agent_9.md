# Round 5 · SA-5.9 — judge 探测未完成判定（HOST_PROBE_INCOMPLETE，SA-3.4 REQUEST #2）

## STATUS
DONE（新判定落地 + 14 例新用例 + 全套 60 例全绿 + 真实 SA-3.4 stage 只读回放验证）。
改动文件：`scripts/dual_end_judge.py`、`scripts/test_dual_judge.py`（仅此两份）。
未触碰 src / 未 git 操作 / 未启动游戏；对 `results/` 仅只读（回放输出写 `/tmp/sa59_replay`）。
JDK 未涉及（纯 Python 改动）。

## CHANGES（scripts/dual_end_judge.py）
1. **新判定 `HOST_PROBE_INCOMPLETE`（退出码 1）**，链序：
   `HOST_NEGATIVE_GATE` > `HOST_SERVER_CRASH` > `HOST_BASE_VERSION_MISMATCH` >
   **`HOST_PROBE_INCOMPLETE`** > `HOST_REAL_CLIENT_GUI_FAILED` > `HOST_GUI_INJECTION_MISSING`
   > `HOST_CLIENT_FAILURES` > `HOST_OK`。
   即位于 BASE-VERSION 之后、CLIENT_FAILURES 之前（按任务要求）；进一步选择"紧随 BASE-VERSION"，
   理由：探测未完成 = 本轮没有产出可判定的服务端证据，与"服务端是否有效运行"同层，下游 GUI /
   客户端证据不能证明宿主 OK。证据面（`realClientGui` / `guiProof` / `jointCounts` /
   `negativeGate`）仍照常记账，只是不决定 verdict（见 REQUESTS #4 可一行调整）。
2. **新函数 `probe_completeness(modset, arts, round_summary)`**，两条独立触发通道（任一命中即
   `incomplete=True`）：
   - (1) `--round-summary != 1`：未抓到 `NEXUS-ROUND-SUMMARY`（`runProbes` 未在窗口内收尾，
     `nexus-report.json` 可能整份缺失或只含部分槽位）；
   - (2) **ABSENT_FROM_REPORT 占比 > 50%（严格大于）**：计划模组集中过半数槽位服务端无判定
     （报告无该 file 的 artifact，或 artifact 缺/空 verdict 均计 ABSENT）。恰 50% 不触发，
     交给 per-mod 判定面（ABSENT 仍折叠为 CLIENT_ONLY，宿主可 HOST_OK）。
   阈值常量 `ABSENT_INCOMPLETE_RATIO = 0.5`；`reasons` 含可读中文原因与 `n/total` 计数。
3. 结果 JSON 新增证据面 `probeCompleteness`（roundSummary / totalMods / absentCount /
   absentFiles / absentRatio / threshold / incomplete / reasons）；`summary.json` 的
   `perHost[h]` 新增 `probeIncomplete`，顶层新增 `probeIncompleteHosts`（旧 dual_*.json 无该
   字段 -> False，仅展示面，不影响既有字段）。
4. 控制台新增摘要行 `PROBE-COMPLETENESS: INCOMPLETE (<reasons>)` / `... OK (roundSummary=.. absent=k/n)`
   （judge 本地信息行，未入 gate_literals 契约，见 REQUESTS #3）。既有 `REAL-CLIENT-GUI:` /
   `NEGATIVE-GATE:` 契约行逐字不变；`python3 scripts/gate_literals.py --check` -> OK（43 literals）。
5. 文档串同步：模块 docstring 的宿主判定链、新增"SA-5.9 探测完成度"小节、退出码说明。
6. **行为变化（fail-closed）**：`--round-summary` 的 argparse 缺省值仍为 `0`，因此该旗标现在
   参与宿主判定——直接 CLI 调用若不显式传 `--round-summary 1` 将判 `HOST_PROBE_INCOMPLETE`。
   `dual_end_test_runner.sh:984` 一直显式传 `--round-summary "$SUMMARY"`，不受影响。

## CHANGES（scripts/test_dual_judge.py）
- `run_judge()` 缺省补 `--round-summary 1`（场景可用 `extra=["--round-summary","0"]` 覆盖，
  argparse 后值优先）；既有 46 例语义不变。
- 新增合成器 `build_multi_stage(root, name, files, reported, *, client_crash=(), base_detected=None)`
  （n 模组 stage，可构造任意 ABSENT 占比与 BASE-VERSION 失败）。
- 新增 `ProbeIncompleteTests` **14 个场景**（要求 ≥8）：
  1. roundSummary=false + 报告齐全 + 真实 GUI PASS -> `HOST_PROBE_INCOMPLETE` / rc 1 / 原因含
     `NEXUS-ROUND-SUMMARY` / `realClientGui.assertOk` 与 `jointCounts` 仍记账；
  2. roundSummary=true + 报告齐全 -> `HOST_OK` / rc 0 / `PROBE-COMPLETENESS: OK`；
  3. CLI 缺省（不传 `--round-summary`）-> fail-closed 判未完成；
  4. **ABSENT 占比恰 50%（1/2）不触发** -> `HOST_OK`，`absentRatio == 0.5`，
     `jointCounts == {CLIENT_ONLY:1, DUAL_OK:1}`；
  5. **ABSENT 占比 51%（51/100）触发** -> `HOST_PROBE_INCOMPLETE`，原因含 `51.0%` 与 `51/100`，
     且 roundSummary=true 时独立触发；
  6. SA-3.4 实证形态：4 槽全 ABSENT + roundSummary=false -> 两条原因同时记账，
     `jointCounts == {CLIENT_ONLY:4}`（不再被判 HOST_OK）；
  7. artifact 在场但 verdict 为空 = 无判定，计入 ABSENT；
  8. 链序：探测未完成 **先于** `HOST_CLIENT_FAILURES`（客户端崩溃仍记 CLIENT_FAIL）；
  9. 链序：探测未完成 **先于** `HOST_REAL_CLIENT_GUI_FAILED` / `HOST_GUI_INJECTION_MISSING`
     （两者证据面仍记账为 False）；
  10. 链序：`HOST_BASE_VERSION_MISMATCH` 先于探测未完成（probe 仍记账）；
  11. 链序：`HOST_SERVER_CRASH` 先于探测未完成；
  12. 链序：`HOST_NEGATIVE_GATE` 先于探测未完成（rc 10）；
  13. `summary.json` 的 `probeIncompleteHosts` / `perHost.probeIncomplete` / `hostVerdict`；
  14. `probe_completeness` 纯函数边界（roundSummary 单独触发 / 50% 不触发 / verdict=None 计 ABSENT /
      空 modset 占比 0 / 阈值常量 0.5）。

## TEST
```
python3 -m py_compile scripts/dual_end_judge.py scripts/test_dual_judge.py   -> PY_COMPILE_OK
python3 -m unittest scripts/test_dual_judge.py
  Ran 60 tests in 1.254s  -> OK          （既有 46 + 新增 14）
python3 -W error -m unittest scripts/test_dual_judge.py
  Ran 60 tests -> OK                     （无 DeprecationWarning 等）
python3 scripts/gate_literals.py --check -> gate_literals CHECK: OK (43 literals, ...)
```
真实数据只读回放（SA-3.4 现场 stage，输出仅写 /tmp）：
```
python3 scripts/dual_end_judge.py --host 1.21.1 --stage results/dual_end/work/1.21.1 \
  --plan results/dual_end/plan.json --out /tmp/sa59_replay --server-done 1 --round-summary 0 ...
-> host 1.21.1: HOST_PROBE_INCOMPLETE | BASE-VERSION 1.21.1 assert=PASS   (judge rc=1)
   PROBE-COMPLETENESS: INCOMPLETE (NEXUS-ROUND-SUMMARY 未出现（--round-summary=0）…;
   ABSENT_FROM_REPORT 占比 93.8% > 50%（15/16 槽服务端无判定）…)
```
改前同一 stage 判 `HOST_OK`（SA-3.4 记录的缺口）。注：该 stage 当前配套 plan 为 16 槽混合集，
故此回放是"未完成形态被捕获"的实证，不是当初 4 槽轮的逐字复现。

## REQUESTS
1. **dual_end_test_runner.sh owner（非本代理名下）**：runner 以 `if python3 …judge; then … else FATAL` 
   包裹 judge，而 judge 自 V9.6 红线 5 起对任何非 HOST_OK 判定返回 1/10，于是
   `HOST_PROBE_INCOMPLETE`（以及既有 `HOST_REAL_CLIENT_GUI_FAILED` 等）会走 FATAL 分支，
   per-host 的 `host verdict: …` 行不再打印（宿主仍计 HOSTS_FAILED、退出码仍非 0，无放行风险；
   `summary.json` 汇总段仍显示 hostVerdict）。建议仅 exit 64 视为 FATAL，exit 1/10 时读取
   `dual_<host>.json` 的 verdict 并照常打印。
2. **DOCUMENTATION.md / chaos_monitor.py owner**：verdict 真实集合新增 `HOST_PROBE_INCOMPLETE`，
   summary 新增 `probeIncompleteHosts` / `perHost.probeIncomplete`，建议在 §5.4 验收标准与
   chaos_monitor 只读报表中补展示（新增键，向后兼容）。
3. **gate_literals.sh owner（R3-1）**：`PROBE-COMPLETENESS:` 目前是 judge 本地信息行；若 runner /
   chaos_monitor 需要 grep 它，请升格为契约字面量（ producers=dual_end_judge.py）。
4. **链序确认**：本实现把 `HOST_PROBE_INCOMPLETE` 放在 BASE-VERSION 之后、**真实客户端 GUI 判定之前**。
   若希望 GUI 红线（REAL_CLIENT_GUI_FAILED / GUI_INJECTION_MISSING）压过"探测未完成"，只需交换
   两个 elif 分支并同步用例 #9（一行移动，语义其余不变）。
5. **阈值语义确认**：按任务要求取"严格 > 50%"。恰 50% ABSENT 仍可判 HOST_OK（ABSENT 折叠为
   CLIENT_ONLY）。若希望"任一 ABSENT 即不得 HOST_OK"，需另立规则（会显著收紧，请确认）。
6. **NexusKernel owner（SA-3.4 REQUEST #1 仍未闭环）**：本判定只让症状可见（不再误判 HOST_OK），
   根因仍是 forge 路径 180s×N + 240s 超出 900s 窗口导致报告不落盘；建议增量写
   `nexus-report.json` 或批次共享捕获预算，再重跑 `dual_end_test_runner.sh --hosts 1.21.1`。
