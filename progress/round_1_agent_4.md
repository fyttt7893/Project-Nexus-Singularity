# SA-1.4（Round 1）：dual_end_test_runner.sh GUI 段接入【真实客户端截图验证】（V9.7 红线 1）

## STATUS: DONE（脚本接线 + 语法验证 + 零进程桩测试完成；未启动任何游戏/真实客户端进程）

- 开工 / 收工：Round 1
- 改动文件（仅拥有的两个）：`scripts/dual_end_test_runner.sh`、`scripts/dual_end_judge.py`
- 未动：`scripts/real_client_gui_test.sh`（主代理文件，只读消费其 CLI 契约）、`tools/xwd2png.py`、
  `gate_literals.*`、任何 Java 源；无 git 操作。

## CHANGES

### scripts/dual_end_test_runner.sh（949 -> 1025 行）

| 行号区间 | 改动 |
|---|---|
| L9-13 | 用法行补 `--timeout-real-gui 420` |
| L20-22 | 头部流程新增 `[0c]` 真实客户端资产版本解析说明 |
| L33-56 | `[2b]` 段描述改为双轨语义：`[2b-A]` 主轨（真实 Mojang 客户端，红线 1 四断言：PROOF 日志 / 截图>50KB / 无 VerifyError·APPLICATION_ERROR / crash-reports 空；退出码 0/1/2 语义；REAL-CLIENT-GUI 行透传；!=0 立即 exit 1）+ `[2b-B]` 副轨（V9.6 R1-2 桩回归保留）；`[3]` 补 realClientGui 合并说明 |
| L64-68 | 退出码注释：真实客户端主轨失败（含 rc=2 资产缺失）均 exit 1 |
| L102-104 | 默认值 `TIMEOUT_REAL_GUI=420` |
| L107-108 | `usage()` 的 `sed -n '2,41p'` 修正为 `'2,58p'`（原区间在 V9.6 头部加长后已截断"启动参数来源"块——顺手修正，加同步注释） |
| L115-119, L132-133, L143 | usage 文本 / `--timeout-real-gui` 参数解析 / 正整数校验 |
| L335-346 | **新增 `[0c]` 解析块**：`REAL_GUI_VERSION=$CLIENT_HOST`；若 `real_client/$CLIENT_HOST/classpath.txt` 缺失且 `real_client/1.21.1/classpath.txt` 存在 -> 回退 1.21.1 并打一行说明；两者皆无保持 `$CLIENT_HOST`（交给主轨脚本以 rc=2 报缺失）。只做 `[ -f ]` 探测，不起进程 |
| L348-355 | dry-run 块新增 `REAL-CLIENT-GUI: DRYRUN (version=... 资产就位/缺失 ...)`（dry-run 不启动 Xvfb/java，语义保持） |
| L765-795 | **新增 `[2b-A]` 主轨**：`GUI_REAL_DIR=$STAGE/gui_real`；`bash scripts/real_client_gui_test.sh --version "$REAL_GUI_VERSION" --work "$GUI_REAL_DIR" --timeout "$TIMEOUT_REAL_GUI" 2>&1 \| tee runner_stdout.out`；`GUI_REAL_RC=${PIPESTATUS[0]}`；无 `^REAL-CLIENT-GUI:` 行时合成 FAIL 行；`GUI_REAL_RC!=0` -> `GUI_OK=0` + rc=2 打 fetch 提示 + `failures.txt` 记 `real-client-gui-failed rc=N` + 立即 `exit 1`（副轨与 judge 不再执行） |
| L797-808 | `[2b-B]` 副轨注释重标（原 ClientHarness --verify-gui 逻辑逐字保留，仅把 `GUI_OK=1` 初始化上移到主轨块） |
| L975-981 | judge 调用新增 `--real-client-gui-json "$GUI_REAL_JSON" --real-client-gui-rc "$GUI_REAL_RC"` |
| L1010-1017 | 汇总打印每宿主新增 `realClientGui=PASS/FAIL` 列 |

### scripts/dual_end_judge.py（454 -> 574 行）

| 行号区间 | 改动 |
|---|---|
| L18-23, L31-49, L59-66 | docstring：新参数、宿主判定链（含 `HOST_REAL_CLIENT_GUI_FAILED`）、V9.7 红线 1 四断言复验说明 |
| L119-123 | 常量 `REAL_GUI_JSON / REAL_GUI_OUT / REAL_GUI_DIR="gui_real" / REAL_GUI_MIN_SHOT_BYTES=50000`（与 real_client_gui_test.sh 同阈值） |
| L204-252 | `negative_gate_scan` 扫描面扩展：`gui_real/real_client_gui.out` 的 NEGATIVE_MARKERS + `gui_real/game/crash-reports` 非空 -> `HOST_NEGATIVE_GATE`（exit 10） |
| L279-331 | **新增 `real_client_gui_assert(stage, json_path, runner_rc)`**：双通道（runner 退出码==0 且 JSON verdict==PASS）+ 四断言独立复验（proof==1 / screenshot==1 且 shotBytes>50000 / fatalMarkers==0 / crashReports==0）；JSON 缺失=未验证；返回记录含 `failures[]`、`assertOk` |
| L368-373, L389-391 | 参数 `--real-client-gui-json`（缺省 `<stage>/gui_real/real_client_gui.json`）、`--real-client-gui-rc`（缺省 0）；调用 |
| L419-422 | 判定链：BASE-VERSION 之后、副轨 GUI 之前 -> `not real_gui["assertOk"]` => `HOST_REAL_CLIENT_GUI_FAILED`（exit 1） |
| L472-473 | 结果 JSON 新增字段 `realClientGui`（完整记录） |
| L499-500, L531-532 | summary.json：`perHost[h].realClientGuiOk` + 顶层 `realClientGuiFailedHosts`（旧结果 JSON 无该字段视为未验证） |
| L552-559 | 控制台 `REAL-CLIENT-GUI: PASS (...)` / `REAL-CLIENT-GUI: FAIL (原因列表)` |

## COMPILE

```
$ bash -n scripts/dual_end_test_runner.sh            -> OK (exit 0)
$ python3 -m py_compile scripts/dual_end_judge.py    -> OK (exit 0)
$ python3 scripts/gate_literals.py --check           -> gate_literals CHECK: OK (37 literals)
$ bash scripts/dual_end_test_runner.sh --help        -> usage 完整输出到"cwd=server/）"行
```

### 零进程桩测试（/tmp 合成数据，已清理）

judge 合成 stage（plan 1 mod + nexus-report + gui/gui.out 四标记 + client/01 槽位）：

| 场景 | exit | verdict |
|---|---|---|
| JSON PASS + rc=0 | 0 | HOST_OK（`REAL-CLIENT-GUI: PASS`） |
| JSON FAILED + rc=1 | 1 | HOST_REAL_CLIENT_GUI_FAILED |
| JSON 缺失 + rc=2 | 1 | HOST_REAL_CLIENT_GUI_FAILED |
| JSON PASS 但 rc=1 | 1 | HOST_REAL_CLIENT_GUI_FAILED |
| JSON PASS 但 shotBytes=2048 | 1 | HOST_REAL_CLIENT_GUI_FAILED（红线1(2)） |
| JSON PASS 但 crashReports=1 | 1 | HOST_REAL_CLIENT_GUI_FAILED（红线1(4)） |
| real_client_gui.out 含 VerifyError（JSON 伪装 PASS） | 10 | HOST_NEGATIVE_GATE |
| 旧 dual_*.json（无 realClientGui）合并 summary | - | realClientGuiFailedHosts=['1.20.4']，新宿主 True |

runner 片段抽取测试（`[0c]` 块 + `[2b-A]` 块，以桩 `real_client_gui_test.sh` 替身）：
- CLIENT_HOST=1.20.4 无资产 -> 回退 1.21.1 + 说明行；DRYRUN 行在资产就位/缺失两种情况均打印；
- 桩 exit 0 -> `REAL-CLIENT-GUI: PASS` 行原样透传，块继续（GUI_OK=1）；
- 桩 exit 1/2 -> `REAL-CLIENT-GUI: FAIL` 行透传，failures.txt 记账，块 exit 1；rc=2 追加 fetch 提示；
- 桩 exit 2 且无判定行（真实脚本资产缺失路径）-> 合成 `REAL-CLIENT-GUI: FAIL (... 未产出判定行)`。

真实仓库 `--dry-run --hosts 1.21.1`：在 `[0]` 资产门禁 exit 2（预存缺失 MITE/BTWMod4/TConstruct-1.16.5 三 jar，
属 T2-K 对账单，非本次改动），未到达 [0c]；[0c]/DRYRUN 行由上述片段测试覆盖。

## 设计说明 / REQUESTS

1. **工作目录**：任务示例写 `--work "$GUI_DIR"`，实际使用独立的 `$STAGE/gui_real`（副轨 `$STAGE/gui`
   会 `rm -f xvfb.out` 等同名文件，且 judge 以 `gui/gui.out` 为副轨扫描面）。产物路径：
   `results/dual_end/work/<host>/gui_real/{real_client_gui.out,real_client_screenshot.png,real_client_gui.json,runner_stdout.out}`。
2. **rc=2 处理**：按"任何失败立即 exit 1"执行；runner 的 exit 2 保留给 `[0]` 资产门禁（dry-run 对账单）。
   真实客户端资产目前只有 `real_client/1.21.1/{client-1.21.1.jar,libraries,natives}`，**尚无 classpath.txt /
   launch.properties**（fetch_real_client.py 未跑完）-> 真实执行时主轨会 rc=2 -> exit 1，需主代理先补齐资产。
3. **每宿主一次真实客户端启动**（5 宿主 ≈ 5 次，每次 ≤420s），与副轨 per-host 设计一致；如需只跑一次可加
   `REAL_GUI_ONCE` 复用开关（未实现，避免超范围）。
4. **real_client_gui_test.sh 风险提示**（主代理文件，未改）：若运行环境存在可用的 `DISPLAY`（xdpyinfo 可达），
   该脚本会走"existing DISPLAY"分支并置 `FB_DIR=""`，随后截图段因 `[ -n "$FB_DIR" ]` 不成立而 SHOT_OK=0 -> 必 FAILED。
   本沙箱 DISPLAY 未设置、xdpyinfo 缺失，不受影响；建议该脚本在该分支也回退 Xvfb -fbdir，或 runner 侧以 `env -u DISPLAY` 调用。
5. 主轨失败时立即 exit 1，不写 dual_<host>.json（与既有 GUI 红线 3 路径一致）；`summary.json` 可能保留上一轮内容，
   证据以 `failures.txt` + `gui_real/runner_stdout.out` 为准。
