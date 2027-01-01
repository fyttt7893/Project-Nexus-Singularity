#!/usr/bin/env bash
# scripts/code_review.sh — NexusLoader v9.1 审查门禁（5 道 + 1 道条件门禁，按序）。
#
# 用法：bash scripts/code_review.sh   （build.sh [0/8] 前置调用；主代理管线第 5 步）
#
# 门禁（任一 FAIL → 退出非 0；全部 PASS → "CODE REVIEW: PASS 5/5" 或 "6/6"）：
#   [1/5] python3 tools/ast_analyzer.py src        六类空壳发现全 0
#   [2/5] 注释感知空壳标记扫描 src/（python 内联）TODO|FIXME|XXX|STUB|placeholder
#                                                   代码级命中数必须 0
#   [3/5] python3 tools/coverage_checker.py src    退出码 0（100% 覆盖、empty=0）
#   [4/5] python3 tools/verify_docs.py             文档查证 missing=0
#   [5/5] python3 tools/stub_eraser.py --check     无未终清发现
#   [6/6] python3 tools/inheritance_checker.py --no-stats   继承图自洽（条件门禁：
#         build/inheritance-map.properties 存在才启用——T3-A 继承链重生成未落地时
#         SKIP 不阻断，落地后自动生效。无环（extends 链 ≤1000 步终止）/ extends
#         目标可解析 / implements 目标非 enum 形态；gaps 只统计不判失败）
#
# 说明：tools/ast_analyzer.py / coverage_checker.py / stub_eraser.py 由 T2-G 并行
# 创建；本脚本直接调用，工具尚不存在时对应门禁即 FAIL（留待重试），不跳过。
# [6/6] 由 T3-I 增设（tools/inheritance_checker.py）：终态行在门禁未启用时
# 保持 "PASS 5/5" 兼容历史 grep，启用且通过时为 "PASS 6/6"。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

FAILED=0

note_fail() {
  FAILED=1
}

GATE6_SKIPPED=0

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
# [2/5] 空壳标记扫描：src/ 代码级命中数必须为 0
# ---------------------------------------------------------------------------
# v9.1 修正（主代理根因修复）：初版裸正则 TODO|FIXME|XXX\b|placeholder|
# UnsupportedOperationException 连注释/字符串一起扫，误伤三类合法内容——
#   ① javadoc 里"历史抛过 UOE 已修复"的真实记述（src/nexus/load/EntrypointInvoker
#      等 3 处）；② DateTimeFormatter 的 ISO-8601 时区指令 SSSXXX；③ SRG/intermediary
#   映射名 func_XXXX/class_XXXX/method_XXXX（真实 MC 技术名词，见
#   nexus/translate/ForgeSrgRemapper）。
# 改为：注释感知（剥离 // 与 /* */ 后只扫代码与字符串字面量）+ 严格词边界
#   （\bXXX\b 不匹配 SSSXXX/XXXX——连续 X 无边界）。真实 UOE 抛出由 [1/5]
#   AST 扫描把守（UOE=0），本门禁只补代码级文本残留。
gate2_markers() {
  echo "== [2/5] 空壳标记扫描（src/，注释感知，TODO|FIXME|XXX|STUB|placeholder 代码级命中数 = 0） =="
  local hits=""
  hits="$(python3 - "$ROOT" <<'PYGATE2'
import re, sys
from pathlib import Path

root = Path(sys.argv[1])
MARK = re.compile(r"\b(TODO|FIXME|XXX|STUB|placeholder|UnsupportedOperationException)\b")
# 注释剥离（保持行号：把注释内容替换为空格）。字符串字面量保留——代码级残留要扫。
def strip_comments(text):
    out = []
    i, n = 0, len(text)
    in_line = in_block = in_str = in_chr = False
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line:
            if c == "\n":
                out.append(c); in_line = False
            else:
                out.append(" ")
            i += 1; continue
        if in_block:
            if c == "*" and nxt == "/":
                out.append("  "); i += 2; in_block = False; continue
            out.append("\n" if c == "\n" else " "); i += 1; continue
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == '"':
                in_str = False
            i += 1; continue
        if in_chr:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == "'":
                in_chr = False
            i += 1; continue
        if c == "/" and nxt == "/":
            in_line = True; out.append("  "); i += 2; continue
        if c == "/" and nxt == "*":
            in_block = True; out.append("  "); i += 2; continue
        if c == '"':
            in_str = True; out.append(c); i += 1; continue
        if c == "'":
            in_chr = True; out.append(c); i += 1; continue
        out.append(c); i += 1
    return "".join(out)

for p in sorted(root.joinpath("src").rglob("*.java")):
    try:
        stripped = strip_comments(p.read_text(encoding="utf-8", errors="replace"))
    except OSError:
        continue
    for ln, line in enumerate(stripped.splitlines(), 1):
        if MARK.search(line):
            print(f"{p.relative_to(root)}:{ln}:{line.strip()[:120]}")
PYGATE2
)" || true
  if [ -n "$hits" ]; then
    local count
    count="$(printf '%s\n' "$hits" | wc -l | tr -d ' ')"
    echo "[2/5] FAIL — src/ 空壳标记命中 ${count} 行（要求 0）："
    printf '%s\n' "$hits" | head -n 20
    note_fail
    return 0
  fi
  echo "[2/5] PASS — src/ 空壳标记命中 0（注释感知）"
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

# ---------------------------------------------------------------------------
# [6/6] 继承图自洽（T3-I 条件门禁）：map 存在才启用
# ---------------------------------------------------------------------------
# build/inheritance-map.properties 由 T3-A 继承链生成面在全量重生成时产出
# （主代理执行）；未落地时本门禁 SKIP 不阻断（终态行保持 PASS 5/5 兼容），
# 落地后自动变为硬门禁。检查：extends 链无环（≤1000 步终止）、extends 目标
# 可解析（map/src/JDK）、implements 目标非 enum 形态；gap 文件只统计不判失败。
gate6_inheritance() {
  echo "== [6/6] 继承图自洽（tools/inheritance_checker.py --no-stats，条件门禁） =="
  if [ ! -f tools/inheritance_checker.py ]; then
    echo "[6/6] FAIL — tools/inheritance_checker.py 不存在（T3-I 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  # T3-A 产物双写：build/（沙箱异步清理风险）+ docs/inheritance/（入库持久）——
  # 门禁优先读 docs/ 副本，回退 build/
  local MAP=build/inheritance-map.properties
  if [ ! -f "$MAP" ] && [ -f docs/inheritance/inheritance-map.properties ]; then
    MAP=docs/inheritance/inheritance-map.properties
    # 同步 gaps/stats 路径（checker 默认 build/——传参）
    if [ ! -f build/inheritance-gaps.txt ] && [ -f docs/inheritance/inheritance-gaps.txt ]; then
      mkdir -p build
      cp docs/inheritance/inheritance-gaps.txt docs/inheritance/inheritance-stats.txt build/ 2>/dev/null
    fi
    cp "$MAP" build/inheritance-map.properties
  fi
  if [ ! -f "$MAP" ]; then
    GATE6_SKIPPED=1
    echo "[6/6] SKIP — 继承 map 不存在（build/ 与 docs/inheritance/ 均无；T3-A 继承链未重生成）"
    return 0
  fi
  local out rc=0
  out="$(python3 tools/inheritance_checker.py --no-stats 2>&1)" || rc=$?
  printf '%s\n' "$out" | tail -n 20
  if [ "$rc" -ne 0 ]; then
    echo "[6/6] FAIL — inheritance_checker 退出码 $rc（继承图不自洽：CYCLE/STEP_LIMIT/MISSING_EXTENDS/ENUM_IMPLEMENTS，见上）"
    note_fail
    return 0
  fi
  echo "[6/6] PASS — 继承图自洽（无环；extends 目标可解析；implements 目标非 enum 形态）"
}

gate1_ast
gate2_markers
gate3_coverage
gate4_docs
gate5_stub_eraser
gate6_inheritance

gate7_no_handwritten_asm() {
  echo "== [7/7] 手写 ASM 织入检测（MC 类只允许 Mixin；红线 1） =="
  local offenders
  offenders="$(python3 - "$ROOT" <<'PYGATE7'
import os, re, sys
root = sys.argv[1]
danger = re.compile(r'COMPUTE_FRAMES')
rewrite = re.compile(r'ClassReader')
writer = re.compile(r'ClassWriter')
bad = []
for base in ('src/nexus/gui', 'src/nexus/mixin'):
    for dirpath, _, files in os.walk(os.path.join(root, base)):
        for fn in files:
            if not fn.endswith('.java'):
                continue
            path = os.path.join(dirpath, fn)
            has_reader = has_writer = False
            for line in open(path, encoding='utf-8', errors='replace'):
                t = line.lstrip()
                if t.startswith('*') or t.startswith('/*') or t.startswith('//'):
                    continue  # 注释行不算代码证据
                if danger.search(line):
                    bad.append((path, 'COMPUTE_FRAMES'))
                if rewrite.search(line):
                    has_reader = True
                if writer.search(line):
                    has_writer = True
            if has_reader and has_writer:
                bad.append((path, 'ClassReader+ClassWriter(字节码改写器)'))
for path, why in bad:
    print('%s | %s' % (os.path.relpath(path, root), why))
PYGATE7
)"
  if [ -n "$offenders" ]; then
    echo "[7/7] FAIL — 手写 ASM 织入 MC 类（COMPUTE_FRAMES / ClassReader+ClassWriter 改写器）："
    printf '%s\n' "$offenders"
    note_fail
    return 0
  fi
  echo "[7/7] PASS — F3 GUI 注入全部经 SpongePowered Mixin，无手写字节码改写 MC 类"
}

gate7_no_handwritten_asm

if [ "$FAILED" -ne 0 ]; then
  echo "CODE REVIEW: FAIL（存在未通过门禁，见上）"
  exit 1
fi
if [ "$GATE6_SKIPPED" -ne 0 ]; then
  echo "CODE REVIEW: PASS 6/7（继承链门禁未启用：build/inheritance-map.properties 尚未生成）"
else
  echo "CODE REVIEW: PASS 7/7"
fi
