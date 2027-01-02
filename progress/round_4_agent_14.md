# Round 4 — SA-4.14 静态自检链全量回归（gate_literals + judge unittest + review selftest）

## STATUS
DONE — 三条静态自检链全量回归全绿，运行方式固化为新建一键脚本 `scripts/static_selfcheck.sh`：
- `python3 scripts/gate_literals.py --check` → `gate_literals CHECK: OK (43 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=6)`
- `python3 -m unittest scripts/test_dual_judge.py` → `Ran 46 tests ... OK`
- `bash scripts/code_review.sh --selftest` → `SELFCHECK PASS — 22/22 项期望符合`
- 一键汇总：`bash scripts/static_selfcheck.sh` → **`STATIC-SELFCHECK: PASS (3/3)`**，rc=0。
- 负路径已验证：人为注入一条失败链（/tmp 副本，未动仓库文件）→ `STATIC-SELFCHECK: FAIL (2/3) —— 失败链：<链名>`，rc=1。
- `bash -n scripts/static_selfcheck.sh` OK；运行后 /tmp 无遗留（selftest 链自带 trap EXIT 清理，本脚本不产临时文件）。
- 未做 git 操作；未启动游戏；未修改 src/ 与非拥有文件（仅新建 scripts/static_selfcheck.sh）。

## CHANGES
### scripts/static_selfcheck.sh（新建，唯一名下文件）
- `set -uo pipefail`；`ROOT="$(cd "$(dirname "$0")/.." && pwd)"; cd "$ROOT"` —— 固化 unittest 必须在仓库根
  以 `python3 -m unittest scripts/test_dual_judge.py`（模块路径 + sys.path 注入依赖仓库根 cwd）调用。
- `run_chain <序号> <链名> <命令...>`：逐链透传原始输出（不吞日志，失败可直接定位），仅按退出码计分，
  每链打印命令行 + PASS/FAIL（rc + 秒数）。
- 三链固定顺序：[1/3] gate_literals --check（43 字面量契约 + 双向锚点，R3-14）→ [2/3] test_dual_judge
  unittest（46 tests，R3-2）→ [3/3] code_review.sh --selftest（[4/8] 豁免负样本 22 项，R2-14）。
- 终态行 `STATIC-SELFCHECK: PASS (3/3)` / `STATIC-SELFCHECK: FAIL (N/3) —— 失败链：...`；任一链失败汇总退出码 1。
- 文件头注释登记三链语义与 Round 归属；已 chmod +x（仍按项目惯例 `bash scripts/...` 调用）。

## RUN
```
$ bash -n scripts/static_selfcheck.sh                          -> OK
$ bash scripts/static_selfcheck.sh
== [1/3] gate_literals --check（字面量契约 + 双向锚点） ==
gate_literals CHECK: OK (43 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=6)
-- [1/3] PASS（0s）
== [2/3] test_dual_judge unittest（dual_end_judge 判定回归） ==
..............................................
Ran 46 tests in 0.785s
OK
-- [2/3] PASS（1s）
== [3/3] code_review.sh --selftest（[4/8] 豁免负样本自检） ==
...（22 项 [OK] 明细）...
SELFCHECK PASS — 22/22 项期望符合（...）
-- [3/3] PASS（2s）
STATIC-SELFCHECK: PASS (3/3)                                   -> rc=0
$ bash /tmp/sa414_negtest.sh   # 负路径：/tmp 副本将链1替换为 false（仓库文件未动）
STATIC-SELFCHECK: FAIL (2/3) —— 失败链：gate_literals --check（字面量契约 + 双向锚点）   -> rc=1
$ 清理：rm /tmp/sa414_*.log|sh；ls /tmp | rg 'sa414|review_selftest'   -> 无遗留
```

## REQUESTS
1. 建议主代理将 `bash scripts/static_selfcheck.sh` 纳入每轮提交前管线的静态段（位于 build.sh /
   code_review.sh 默认门禁之前；全静态约 4~6s，不依赖 JDK/dist/游戏）。
2. 非阻断观察：/tmp 存在他人遗留 `/tmp/tmp17kohcfa`（06:54 生成，mrpack 样本，早于本代理运行），
   非本任务产物未清理；如属测试残留建议产出方补 trap 清理。
