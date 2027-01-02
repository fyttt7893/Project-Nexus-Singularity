#!/usr/bin/env bash
# scripts/static_selfcheck.sh — 静态自检链一键全量回归（Round 4 SA-4.14）
#
# 固化 Round 2/3 落地的三条静态自检链的运行方式（全部纯静态：不构建、不启动
# 游戏、不触碰 src/ 与 git；各链只在 /tmp 构造隔离样本并自行 trap 清理）：
#   [1/3] python3 scripts/gate_literals.py --check
#         —— 43 字面量契约内部自洽 + 脚本断言 <-> 代码输出双向锚点（R3-14）
#   [2/3] python3 -m unittest scripts/test_dual_judge.py
#         —— dual_end_judge 真实客户端 GUI 判定回归 46 tests（R3-2）
#   [3/3] bash scripts/code_review.sh --selftest
#         —— [4/8] ASM 豁免负样本自检 22 项（R2-14）
#
# 用法：bash scripts/static_selfcheck.sh
# 终态行：STATIC-SELFCHECK: PASS (3/3) | FAIL (N/3)
# 退出码：三条链全部退出码 0 → 0；任一链失败 → 1（失败链逐条点名，链自身输出
# 原样透传便于定位，不吞日志）。
# 注：unittest 必须在仓库根以 `python3 -m unittest scripts/test_dual_judge.py`
# 方式调用（模块路径 + sys.path 注入依赖仓库根 cwd），本脚本已 cd 到仓库根。

set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT" || { echo "STATIC-SELFCHECK: FAIL (0/3) —— 无法 cd 仓库根 $ROOT"; exit 1; }

TOTAL=3
PASS=0
FAILED_CHAINS=()

# run_chain <序号> <链名> <命令...>：透传输出，仅按退出码计分
run_chain() {
  local idx="$1" name="$2"
  shift 2
  echo "== [$idx/$TOTAL] $name =="
  echo "-- 命令：$*"
  local t0=$SECONDS rc=0
  "$@" || rc=$?
  if [ "$rc" -eq 0 ]; then
    PASS=$((PASS + 1))
    echo "-- [$idx/$TOTAL] PASS（$((SECONDS - t0))s）"
  else
    FAILED_CHAINS+=("$name")
    echo "-- [$idx/$TOTAL] FAIL（rc=$rc，$((SECONDS - t0))s）"
  fi
}

run_chain 1 "gate_literals --check（字面量契约 + 双向锚点）" \
  python3 scripts/gate_literals.py --check
run_chain 2 "test_dual_judge unittest（dual_end_judge 判定回归）" \
  python3 -m unittest scripts/test_dual_judge.py
run_chain 3 "code_review.sh --selftest（[4/8] 豁免负样本自检）" \
  bash scripts/code_review.sh --selftest

echo
if [ "$PASS" -eq "$TOTAL" ]; then
  echo "STATIC-SELFCHECK: PASS ($PASS/$TOTAL)"
  exit 0
fi
echo "STATIC-SELFCHECK: FAIL ($PASS/$TOTAL) —— 失败链：${FAILED_CHAINS[*]}"
exit 1
