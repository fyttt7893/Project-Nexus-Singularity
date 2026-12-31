#!/usr/bin/env bash
# scripts/code_review.sh — NexusLoader v9.1 审查门禁（5 道，按序）。
#
# 用法：bash scripts/code_review.sh   （build.sh [0/8] 前置调用；主代理管线第 5 步）
#
# 门禁（任一 FAIL → 退出非 0；全部 PASS → "CODE REVIEW: PASS 5/5"）：
#   [1/5] python3 tools/ast_analyzer.py src        六类空壳发现全 0
#   [2/5] rg 空壳标记扫描 src/                     TODO|FIXME|XXX\b|placeholder|
#                                                   UnsupportedOperationException 命中数必须 0
#   [3/5] python3 tools/coverage_checker.py src    退出码 0（100% 覆盖、empty=0）
#   [4/5] python3 tools/verify_docs.py             文档查证 missing=0
#   [5/5] python3 tools/stub_eraser.py --check     无未终清发现
#
# 说明：tools/ast_analyzer.py / coverage_checker.py / stub_eraser.py 由 T2-G 并行
# 创建；本脚本直接调用，工具尚不存在时对应门禁即 FAIL（留待重试），不跳过。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

FAILED=0

note_fail() {
  FAILED=1
}

# ---------------------------------------------------------------------------
# [1/5] AST 空壳扫描：六类发现全 0
# ---------------------------------------------------------------------------
# 解析 ast_analyzer 输出中六类发现的计数（兼容 'EMPTY_BODY': 0 / "EMPTY_BODY": 0 /
# EMPTY_BODY: 0 / EMPTY_BODY=0 四种形态）。六类计数任何一个 > 0 → FAIL；
# 六类名在输出中一个都找不到 → 无法证明"全 0" → FAIL。
gate1_ast() {
  local header="== [1/5] AST 空壳扫描（tools/ast_analyzer.py src，六类发现全 0） =="
  echo "$header"
  if [ ! -f tools/ast_analyzer.py ]; then
    echo "[1/5] FAIL — tools/ast_analyzer.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/ast_analyzer.py src 2>&1)" || rc=$?
  if [ "$rc" -ne 0 ]; then
    echo "[1/5] FAIL — ast_analyzer 退出码 $rc"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  local cat n found_all=1 nonzero="" absent=""
  for cat in EMPTY_BODY LITERAL_BODY UOE NOT_IMPL MARKER EMPTY_CTOR; do
    n="$(printf '%s\n' "$out" \
      | rg -o -N -r '$1' "${cat}['\"[:space:]]*[:=][[:space:]]*([0-9]+)" 2>/dev/null \
      | head -n 1 || true)"
    if [ -z "${n:-}" ]; then
      absent="$absent $cat"
      found_all=0
    elif [ "$n" -gt 0 ]; then
      nonzero="$nonzero $cat=$n"
    fi
  done
  if [ "$found_all" -eq 0 ]; then
    echo "[1/5] FAIL — 输出缺少六类汇总计数，无法证明全 0（缺:$absent）"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  if [ -n "$nonzero" ]; then
    echo "[1/5] FAIL — 六类发现非全 0（$nonzero）"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  echo "[1/5] PASS — 六类发现全 0（EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR 均 0）"
}

# ---------------------------------------------------------------------------
# [2/5] 空壳标记扫描：src/ 命中数必须为 0
# ---------------------------------------------------------------------------
# 行为化终清后源码树不应残留任何空壳标记（含注释——白名单机制不做，
# 设计意图：行为化后注释里也不应再出现这些词）。
gate2_markers() {
  echo "== [2/5] 空壳标记扫描（src/，TODO|FIXME|XXX\\b|placeholder|UnsupportedOperationException 命中数 = 0） =="
  if ! command -v rg >/dev/null 2>&1; then
    echo "[2/5] FAIL — rg 不可用（本门禁依赖 ripgrep）"
    note_fail
    return 0
  fi
  local hits=""
  hits="$(rg -n --no-heading -e 'TODO|FIXME|XXX\b|placeholder|UnsupportedOperationException' src/ 2>&1 || true)"
  if [ -n "$hits" ]; then
    local count
    count="$(printf '%s\n' "$hits" | wc -l | tr -d ' ')"
    echo "[2/5] FAIL — src/ 空壳标记命中 ${count} 行（要求 0）："
    printf '%s\n' "$hits" | head -n 20
    note_fail
    return 0
  fi
  echo "[2/5] PASS — src/ 空壳标记命中 0"
}

# ---------------------------------------------------------------------------
# [3/5] API 面覆盖率：coverage_checker 退出码 0（100%、empty=0）
# ---------------------------------------------------------------------------
gate3_coverage() {
  echo "== [3/5] API 面覆盖率（tools/coverage_checker.py src，100%、empty=0） =="
  if [ ! -f tools/coverage_checker.py ]; then
    echo "[3/5] FAIL — tools/coverage_checker.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/coverage_checker.py src 2>&1)" || rc=$?
  printf '%s\n' "$out" | tail -n 6
  if [ "$rc" -ne 0 ]; then
    echo "[3/5] FAIL — coverage_checker 退出码 $rc（要求 0：100% 覆盖、empty=0）"
    note_fail
    return 0
  fi
  echo "[3/5] PASS — coverage_checker 退出码 0"
}

# ---------------------------------------------------------------------------
# [4/5] 文档查证：verify_docs missing=0
# ---------------------------------------------------------------------------
gate4_docs() {
  echo "== [4/5] 文档查证（tools/verify_docs.py，missing=0） =="
  local out rc=0
  out="$(python3 tools/verify_docs.py 2>&1)" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    echo "[4/5] FAIL — verify_docs 退出码 $rc（missing>0）"
    note_fail
    return 0
  fi
  echo "[4/5] PASS — verify_docs missing=0"
}

# ---------------------------------------------------------------------------
# [5/5] 终清检查：stub_eraser --check 无未终清发现
# ---------------------------------------------------------------------------
gate5_stub_eraser() {
  echo "== [5/5] 终清检查（tools/stub_eraser.py --check，无未终清发现） =="
  if [ ! -f tools/stub_eraser.py ]; then
    echo "[5/5] FAIL — tools/stub_eraser.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/stub_eraser.py --check 2>&1)" || rc=$?
  printf '%s\n' "$out" | head -n 20
  if [ "$rc" -ne 0 ]; then
    echo "[5/5] FAIL — stub_eraser --check 退出码 $rc（存在未终清发现）"
    note_fail
    return 0
  fi
  echo "[5/5] PASS — 无未终清发现"
}

gate1_ast
gate2_markers
gate3_coverage
gate4_docs
gate5_stub_eraser

if [ "$FAILED" -ne 0 ]; then
  echo "CODE REVIEW: FAIL（存在未通过门禁，见上）"
  exit 1
fi
echo "CODE REVIEW: PASS 5/5"
