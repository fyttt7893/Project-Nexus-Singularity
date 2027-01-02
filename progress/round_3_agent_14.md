# Round 3 — SA-3.14 门禁字面量扩展（gate_literals 单一来源 + 双向锚点自检）

## STATUS
DONE — `scripts/gate_literals.sh` / `scripts/gate_literals.py` 纳入 Round 2 真实客户端断言链字面量，
契约 37 → **43 literals**；`--check` 由「契约内部自洽」扩展为「契约内部 + 脚本断言 ↔ 代码输出双向锚点」
三面核验，全绿：
- `python3 scripts/gate_literals.py --check` → `gate_literals CHECK: OK (43 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=6)`
- `bash scripts/gate_literals.sh --check` → 同上（R3-14 新增委托；此前该命令静默 exit 0 假绿）
- 回归：`python3 scripts/test_dual_judge.py` → 46 tests OK；gate 消费方（aggregate_v8 / verify_round /
  extract_verify_constraints / dual_end_judge / chaos_monitor）import 冒烟全部 rc=0；
  `bash -n scripts/gate_literals.sh`、`py_compile` OK；`set -u` 下 source 语义不变。
- 未做 git 操作；未启动游戏；未修改 src/ 与非拥有文件（仅 scripts/gate_literals.sh、scripts/gate_literals.py）。

## CHANGES
### 纳入清单（6 项；任务点名 5 项 + 1 项 runner 实际 grep 的行首前缀）
| LIT_ 名 | 值 | 产出方（代码输出） | 断言方（脚本断言） |
|---|---|---|---|
| `REAL_CLIENT_GUI_LINE_PREFIX` | `REAL-CLIENT-GUI:` | real_client_gui_test.sh:49/178（终态行行首） | dual_end_test_runner.sh:785 `grep -q '^REAL-CLIENT-GUI:'` |
| `REAL_CLIENT_GUI_PASS` | `REAL-CLIENT-GUI: PASS` | real_client_gui_test.sh:178、dual_end_judge.py:554 | test_dual_judge.py:289 `assertIn` |
| `REAL_CLIENT_GUI_FAIL` | `REAL-CLIENT-GUI: FAIL` | real_client_gui_test.sh:49、dual_end_judge.py:559、dual_end_test_runner.sh:787（合成行） | test_dual_judge.py:296 `assertIn` |
| `NEXUS_TITLE_MIXIN` | `[NEXUS-TITLE-MIXIN]` | MixinTitleScreen_V1_16_5/V1_18_2/V1_20_4/V1_21_1/V24W06A.java:29 | 无脚本硬断言（旁证行，见 REQUESTS 1） |
| `MIXIN_APPLIED_FOF` | `Mixin applied to fof` | MixinSupport.java:600 `"[NEXUS] Mixin applied to " + 类名`（运行时拼接） | real_client_gui_test.sh:155/175 `grep -c` ≥1、code_review.sh [8/8] G2 |
| `VERSIONED_REFMAP` | `versioned refmap` | TitleScreenConfigPlugin.java:54 | 无脚本硬断言（人工证据面 docs/real_client_gui_proof.md §8.6） |

任务描述中「REAL-CLIENT-GUI: PASS/FAIL ↔ dual_end_test_runner.sh grep」经核对：runner 实际 grep 的是行首
前缀 `'^REAL-CLIENT-GUI:'`（L785），PASS 整串并不出现在 runner 中（runner 以子脚本退出码 + JSON 判定，
judge 再复验打印同前缀行）。为使 runner 侧可被锚定且如实反映契约，补登记 `LIT_REAL_CLIENT_GUI_LINE_PREFIX`
（43 = 37 + 6），并在 `--check` 中强制 PASS/FAIL 均以该前缀开头（runner grep 的命中前提）。

### scripts/gate_literals.sh
- 新增 `#!/usr/bin/env bash` + 文件头：自检用法、`--check` 语义、锚点纪律（第 5 条）、契约清单引用修正
  （原指向 progress/round_2_agent_11.md，该文件现为 F11 巢桥任务；初版清单实为 archive_v96/round_2_agent_11.md）。
- 新增「V9.7 真实客户端断言链」段：6 条 `LIT_<NAME>='<value>'` 纯赋值（每条旁注 src/脚本行号锚点）。
- 新增组合数组 `REAL_CLIENT_GUI_VERDICTS=("$LIT_REAL_CLIENT_GUI_PASS" "$LIT_REAL_CLIENT_GUI_FAIL")`。
- 新增直接执行自检委托：`[[ "${BASH_SOURCE[0]}" == "$0" && "${1:-}" == "--check" ]]` → 调 python 侧 `--check`
  并 `exit $?`；source 进消费方时 `BASH_SOURCE[0] != $0` 永不触发（master_v8 / acceptance_v8 / modpack runner /
  dual_end_test_runner 的 source 路径语义不变，`set -u` 下已验证）。

### scripts/gate_literals.py
- 解析器扩展：除 `LIT_` 行外解析 `NAME=("$LIT_A" ...)` 组合数组行（元素必须全为 `$LIT_` 引用，否则视为契约损坏）。
- 新增 6 个同名常量 + 组合元组 `REAL_CLIENT_GUI_VERDICTS`；`REAL_CLIENT_CONTRACT` 最小集（与 `CORE_CONTRACT`
  同样做齐全/非空校验）。
- 新增 `ANCHORS` 双向锚点表（契约名 → 产出方文件 / 断言方文件 / 可选 `base`）：`--check` 逐文件逐字核验；
  Java 侧运行时拼接整串（`Mixin applied to fof`）以 `base=MIXIN_APPLIED` 锚定（产出方核基础前缀 + 要求
  `startswith`），断言方仍核完整整串。
- `_selfcheck` 新增：bash 数组 ↔ python 元组同构（泛化原两段硬编码比对，覆盖 3 个组合列表）、终态行前缀派生关系、
  双向锚点；OK 行追加 `REAL_CLIENT_GUI_VERDICTS=` / `anchors=` 计数。默认 dump 末尾附组合列表。

## RUN
```
$ python3 scripts/gate_literals.py --check
gate_literals CHECK: OK (43 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=6)
$ bash scripts/gate_literals.sh --check          # 委托 python 侧，rc=0
gate_literals CHECK: OK (43 literals, ...)
$ python3 -m py_compile scripts/gate_literals.py && bash -n scripts/gate_literals.sh   -> OK
$ bash -c 'set -uo pipefail; source scripts/gate_literals.sh; echo "${#REAL_CLIENT_GUI_VERDICTS[@]}"'  -> 2
$ bash -c 'set -u; source scripts/gate_literals.sh; echo alive' --check                -> alive-after-source（不触发委托）
$ bash -c 'set -u; source scripts/gate_literals.sh --check; echo alive'               -> alive-after-source（不触发委托）
$ python3 scripts/test_dual_judge.py             -> Ran 46 tests ... OK
$ for m in aggregate_v8 verify_round extract_verify_constraints dual_end_judge chaos_monitor; do import $m; done  -> 全部 rc=0
```
R2 PASS 真实客户端日志逐字核对（`results/real_gui/real_client_gui.out`）：`Mixin applied to fof` ×1、
`versioned refmap` ×1（与契约值逐字一致）；`[NEXUS-TITLE-MIXIN]` ×0（见 REQUESTS 1）；`REAL-CLIENT-GUI: PASS`
是脚本控制台行（落 runner_stdout.out，不在客户端日志内），与 judge/测试断言侧一致。

### 有效性验证（漂移注入，仓库文件未动）
进程内 monkeypatch（每例后还原）：
| 注入 | 结果 |
|---|---|
| `LIT_REAL_CLIENT_GUI_PASS` 值打错（PASED） | FAIL(4)：数组↔元组不同构 + 产出方×2 + 断言方×1 逐字未命中 |
| `LIT_MIXIN_APPLIED_FOF` 改值但保留基础前缀 | FAIL(2)：断言方 real_client_gui_test.sh / code_review.sh 未命中 |
| `LIT_MIXIN_APPLIED_FOF` 脱离基础前缀 | FAIL(3)：派生关系断裂 + 断言方×2 |
| sh 数组 `REAL_CLIENT_GUI_VERDICTS` 顺序颠倒 | FAIL(1)：数组↔元组不同构 |
| 删除 `LIT_VERSIONED_REFMAP` | FAIL(2)：缺最小集 + ANCHORS 悬空引用 |
| `LIT_REAL_CLIENT_GUI_FAIL` 丢行首前缀 | FAIL(5)：产出方×3 + 断言方×1 未命中 |
| 断言方路径失效（runner 改名） | FAIL(1)：断言方锚点文件缺失 |
| 还原后 | OK |

端到端（/tmp 副本，复制契约两文件 + 锚点脚本 + 锚点 Java 源）：未漂移副本 `bash gate_literals.sh --check` → OK rc=0；
sh 中 PASS 值打错 → `bash ... --check` 打印 3 条逐字未命中并 **rc=1**（委托正确传播失败码）；
test_dual_judge.py 副本删除 FAIL 断言 → `--check` 精确报 `未在断言方逐字出现: scripts/test_dual_judge.py`，rc=1。

## REQUESTS
1. **`[NEXUS-TITLE-MIXIN]` 在 R2 PASS 日志中 0 命中**（`results/real_gui/real_client_gui.out`）：V9.7 主路径为 mojmap
   `client.MixinTitleScreen` + IRemapper 重映射（日志唯一 gate 行为该 mixin → APPLY），5 个版本化
   `titlescreen.MixinTitleScreen_V*` 处理器（打印该旁证行的位置）未应用。已按任务登记契约（产出方锚定 5 个
   版本化 mixin 源文件，断言方为空），但请主代理知悉：该行目前不是真实客户端注入的证据；如需其成为硬断言，
   需先决定版本化处理器与 mojmap 主路径的归属（非本代理名下文件）。
2. `LIT_VERSIONED_REFMAP` 同为「只有产出方、无脚本断言方」的人工证据行；若后续 acceptance / real_client_gui_test.sh
   要对 `versioned refmap` 做硬断言，请改用 `source gate_literals.sh` + `grep -qF "$LIT_VERSIONED_REFMAP"`，
   并把该脚本加入 `ANCHORS["VERSIONED_REFMAP"]["asserters"]`（本文件随即可交由其 owner 维护）。
3. 建议主代理把 `bash scripts/gate_literals.sh --check`（或 python 直跑）接入 code_review.sh 的静态门禁段
   （当前 [8/8] G2 仅核 `Mixin applied to fof` 一项，与本锚点表重叠可合并）；文档面 `DOCUMENTATION.md:295`
   「全部字面量走共享契约，35 项」已过时，现为 43 项（非本代理名下，未改）。
4. 遗留 37 项未纳入 `ANCHORS`（本轮按任务范围只锚定真实客户端断言链）；`master_test_runner_v8.sh:185/511`
   仍内联 `Exception in thread "main"` / `GATEWAY_RUNNING` 两字面量（R2-4 已提请求），可在下一轮一并晋升 + 锚定。
