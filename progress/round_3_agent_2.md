# Round 3 — SA-3.2 dual_end_judge 真实客户端 GUI 判定回归测试

## STATUS
DONE — 新建 `scripts/test_dual_judge.py`（纯标准库 unittest），**46 tests / OK**；
`scripts/dual_end_judge.py` 本轮**未改动**（审阅 + 变异测试未发现该功能面缺陷）。
- `python3 -m unittest scripts/test_dual_judge.py -v` → `Ran 46 tests ... OK`
- `python3 -m py_compile scripts/dual_end_judge.py` → OK；`python3 scripts/gate_literals.py --check` → OK (37 literals)
- 未做 git 操作；未启动游戏；未修改 src/ 与非拥有文件。

## CHANGES
### scripts/test_dual_judge.py（新建）
合成 stage 夹具（`build_stage`：plan 1 mod + nexus-report + BASE-VERSION 行 + server Done +
client/01 槽位 + gui/gui.out 四标记 + gui_real/），特征字面量全部取自 `gate_literals.py`
契约（不手写第二份拷贝）。四个测试类：

| 类 | 数量 | 覆盖 |
|---|---|---|
| `RealClientGuiAssertTests` | 20 | `real_client_gui_assert` 8 场景 + 边界（直接函数调用） |
| `HostVerdictChainTests` | 14 | 判定链位置 + 退出码（子进程真实 CLI 调 judge，锁参数兼容） |
| `SummaryRebuildTests` | 2 | summary.json 全量重建对旧结果 JSON 的容错 |
| `NegativeGateScanGuiRealTests` | 10 | `negative_gate_scan` 对 gui_real 输出的扫描 |

**real_client_gui_assert 8 场景**（任务要求 → 用例）：
1. PASS → `test_pass_all_channels_and_assertions`（assertOk / failures=[] / 字段拷贝 / 缺省路径）
2. FAILED → `test_verdict_failed`（verdict!=PASS + reason 透传 + rc 同时记账）、
   `test_old_failed_json_shape_from_real_script_fail`（real_client_gui_test.sh `fail()` 实际写出形态）
3. JSON 缺失 → `test_json_missing_is_unverified`（present=False、未验证、verdict=None）；
   另加非 dict / 畸形 JSON 两例
4. rc!=0 → `test_runner_rc_nonzero_even_if_json_pass`（JSON PASS 仍失败）+ `..._invalid_string_is_not_zero`
5. 截图<50KB → `test_screenshot_too_small`（2048）+ `..._boundary_is_strictly_greater_than_50000`
   （50000 失败 / 50001 通过）+ screenshot=0 + 非整数 shotBytes（"123456"/float/None/True）
6. crashReports=1 → `test_crash_reports_nonempty` + 字段缺失（None）不得视作 0
7. fatalMarkers>0 → `test_fatal_markers_present`
8. 旧 JSON 无字段容错 → `test_old_json_with_verdict_only_is_tolerated_but_fails`
   （`{"verdict":"PASS"}` 不抛异常，四断言各自判失败且字段为 None）

附加：`test_all_failures_accumulate_independently`（6 个失败独立累积）、
`assert_single_failure` 辅助断言（每条四断言失败只产生 1 条记录并指向对应红线编号）、
显式 `--real-client-gui-json` 路径覆盖、记录可 JSON 序列化。

**HOST_REAL_CLIENT_GUI_FAILED 链位置**（子进程跑 judge，断言 dual_<host>.json + 退出码）：
- BASE-VERSION 失败 + 主轨无证据 → `HOST_BASE_VERSION_MISMATCH`（realClientGui 仍记账但不决定 verdict）
- BASE-VERSION OK + 主轨 PASS → `HOST_OK`（exit 0，控制台 `REAL-CLIENT-GUI: PASS`）
- 主轨失败 + 副轨 gui.out 空 / `--gui-ok 0` → `HOST_REAL_CLIENT_GUI_FAILED`（压过 `HOST_GUI_INJECTION_MISSING`）
- 主轨 PASS + 副轨空 → `HOST_GUI_INJECTION_MISSING`（主轨通过后放行到副轨判定）
- 主轨失败 + 客户端槽位崩溃 → `HOST_REAL_CLIENT_GUI_FAILED`（压过 `HOST_CLIENT_FAILURES`）；主轨 PASS → `HOST_CLIENT_FAILURES`
- gui_real 输出含 VerifyError 且 JSON 伪装 PASS → `HOST_NEGATIVE_GATE` exit 10；`--server-done 0` → `HOST_SERVER_CRASH`
- 主轨失败 exit 1；缺省 JSON 路径 `<stage>/gui_real/real_client_gui.json` 生效；显式 `--real-client-gui-json` 生效

**negative_gate_scan 对 gui_real**：VerifyError / APPLICATION_ERROR 命中 `gui_real: <marker> in real_client_gui.out`
（slot_hits 键 = `gui_real`，双标记 2 条）；`gui_real/game/crash-reports` 非空 → `crash-reports non-empty (1 files)`；
空目录 / 目录缺失 / 输出文件缺失不误报；回归：既有 `gui/gui.out` 槽位仍被扫描；槽位名为 stage 相对路径。

**summary.json 容错**：预置旧 `dual_1.20.4.json`（无 realClientGui/negativeGate/guiProof 字段）后跑新宿主 →
`realClientGuiFailedHosts == ["1.20.4"]`，`perHost["1.21.1"].realClientGuiOk == True`、`perHost["1.20.4"] == False`；
主轨失败宿主进入 `realClientGuiFailedHosts`。

## TEST
```
$ python3 -m unittest scripts/test_dual_judge.py -v
...
Ran 46 tests in 1.515s

OK
```
46 ok / 0 fail / 0 error（RealClientGuiAssertTests 20、HostVerdictChainTests 14、
SummaryRebuildTests 2、NegativeGateScanGuiRealTests 10）。

### 有效性验证（变异测试，/tmp 临时副本，仓库文件未动）
对 judge 副本逐一注入 14 种缺陷并重跑套件，**全部被杀死**：

| 变异 | 结果 |
|---|---|
| 链序：主轨判定移到副轨 GUI 判定之后 | KILLED（2） |
| 链序：主轨判定移到 BASE-VERSION 之前 | KILLED（1） |
| 截图阈值 `<=` → `<`（50000 放行） | KILLED（1） |
| 去掉 runner 退出码通道 | KILLED（5） |
| 去掉 verdict==PASS 通道 | KILLED（4） |
| 去掉 crashReports / fatalMarkers / proof 断言 | KILLED（5 / 3 / 3） |
| 去掉 screenshot==1 标记检查 | KILLED（1） |
| shotBytes 非整数放行 | KILLED（1） |
| 不扫描 gui_real/real_client_gui.out | KILLED（4） |
| 不扫描 gui_real/game/crash-reports | KILLED（1） |
| summary 对旧 JSON 放行（realClientGuiOk=True） | KILLED（2） |
| JSON 缺失视作 PASS | KILLED（9） |

### judge 审阅结论（未改动）
- 双通道 + 四断言、判定链顺序、负面扫描面、summary 容错与 SA-1.4 进度记录一致，无缺陷。
- 观察（非缺陷，未改）：`proof/crashReports/fatalMarkers` 对 JSON `true/false` 按 1/0 等价处理
  （Python `True == 1`），语义一致；`--real-client-gui-rc` 缺省 "0" 意味着旧 runner 不传该参数时仅凭 JSON 判定，
  与文档一致。

## REQUESTS
1. 建议主代理把 `python3 -m unittest scripts/test_dual_judge.py` 接入 master 验收/CI 的 python 自检段
   （与 `gate_literals.py --check` 并列）；该套件 <2s、零外部依赖、不启动任何进程。
2. 信息：`git status` 显示工作区有其他代理的未提交改动（CHANGELOG.md、docs/real_client_gui_proof.md、
   scripts/fetch_modpack.py、real_client/1.20.4/ 等），本轮未触碰。
