#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
verify_docs.py — NexusLoader 三文档查证器（v9.1 重建，T2-H）。

对 CHANGELOG.md / ANALYSIS_REPORT.md / DOCUMENTATION.md 执行四类查证：

1. 文件引用查证
   文中提到的 `src/...`、`tools/...`、`scripts/...`、`dist/...`、`build/...` 路径必须
   存在（URL 内出现的路径子串不计；dist/ 制品按 RUNTIME_ARTIFACTS、build/ 重生成
   产物按 BUILD_ARTIFACTS 白名单放行——文档可引用、构建/重生成后即存在）。

2. 数字声明查证（`<!--VERIFY:metric=KEY-->` 锚点）
   锚点后的同一行（数字段落或表格单元格）中的关键指标值逐项与工具输出
   复算比对：
     - 方法总数/状态化数/留痕数/手写数/覆盖率/空壳数
       -> python3 tools/coverage_checker.py src 的输出
     - 文件数/六类空壳分类计数
       -> python3 tools/ast_analyzer.py src 的输出
     - 继承链数（classes/extends 边数/implements 边数/gap 数）
       -> python3 tools/inheritance_checker.py --no-stats 的输出
       （数据源 build/inheritance-map.properties + build/inheritance-gaps.txt，
       由 StubGenerator 继承链重生成产出；锚点键：inheritance.classes /
       inheritance.extends / inheritance.implements / inheritance.gaps）
   值仍为 `PENDING-BACKFILL` -> missing+1（强制主代理回填真实数字）；
   值无法复算 -> missing+1；复算不一致 -> missing+1。
   锚点与 `PENDING-BACKFILL` 只允许出现在"终态指标"章节（越界 -> missing+1）。

3. 语料目录查证
   ANALYSIS_REPORT.md 中 `<!--VERIFY:corpus-begin-->` ... `<!--VERIFY:corpus-end-->`
   标记块内的目录清单：每个目录必须存在；清单必须覆盖 `tools/` 与 `scripts/`
   （历史修复：语料曾漏这两个目录）。标记块缺失 -> missing+1。

输出：`checked=N references, missing=M` + 明细；M>0 退出码 1。

--fix 自动回填模式（Round 2 / SA-2.16）：
  对 `<!--VERIFY:metric=KEY--> value` 形态的指标行，按工具复算值原地回填
  （只替换数字本身，保留 % / 千分位 / 小数位书写风格，行内其它文本不动；
  PENDING-BACKFILL 占位同样回填）。回填后立即重跑校验并输出
  `verify_docs --fix: updated N metrics, missing=M`。仅回填数字型指标：
  取值非数字、锚点越界/非契约键、或复算源不可用的指标一律跳过并 WARN
  （不猜值）。无 --fix 时行为与 v9.1 完全一致。

Python3 标准库，无第三方依赖。工具输出解析为多策略宽松实现
（JSON / Python dict 字面量 / 中英文摘要正则）；若 T2-G 工具的实际输出
格式与全部策略不匹配，请在 _parse_coverage_output / _parse_ast_output
中补一条模式（交接备注见 progress/T2-H.md）。
"""

import argparse
import ast as pyast
import json
import os
import re
import subprocess
import sys

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

DOCS = ("CHANGELOG.md", "ANALYSIS_REPORT.md", "DOCUMENTATION.md")

# dist/ 制品白名单：文档可引用，构建后即存在（查证时放行）。
RUNTIME_ARTIFACTS = {
    "nexus-loader.jar",
    "nexus-loader-fat.jar",
    "nexus-verifier.jar",
    "nexus-installer.jar",
}

# build/ 重生成产物白名单（T3-A 继承链面，v9.1）：文档可引用，全量重生成后即
# 存在（StubGenerator 产出 map/gaps；inheritance_checker 产出 stats）。未知
# build/ 路径仍按存在性实查。
BUILD_ARTIFACTS = {
    "inheritance-map.properties",
    "inheritance-gaps.txt",
    "inheritance-stats.txt",
}

# 终态指标章节标题必须包含的关键词（PENDING-BACKFILL / metric 锚点仅允许出现在该节）。
METRIC_SECTION_KEYWORD = "终态指标"

# metric 锚点：<!--VERIFY:metric=KEY-->
ANCHOR_RE = re.compile(r"<!--\s*VERIFY:\s*metric\s*=\s*([A-Za-z0-9_.\-]+)\s*-->")

# 锚点后的取值：PENDING-BACKFILL 或数字（可带 % 或千分位逗号；% 可选）。
VALUE_PENDING = "PENDING-BACKFILL"
VALUE_RE = re.compile(r"(PENDING-BACKFILL|-?\d[\d,]*(?:\.\d+)?(?:\s*%)?)")

# 语料标记块（仅在 ANALYSIS_REPORT.md 中识别）。
CORPUS_BEGIN = "<!--VERIFY:corpus-begin-->"
CORPUS_END = "<!--VERIFY:corpus-end-->"

# 文件引用：src/ tools/ scripts/ dist/ build/ 开头的仓库相对路径。
# 字符集允许 $（内部类）、+ -（maven 版本号）等；前置否定环视排除
# URL/绝对路径的子串（前一个字符为 / 时是路径中段，不是仓库根引用）。
PATH_TOKEN_RE = re.compile(
    r"(?<![/\w])((?:src|tools|scripts|dist|build)/[A-Za-z0-9_.$@+\-]+(?:/[A-Za-z0-9_.$@+\-]+)*)"
)
URL_RE = re.compile(r"https?://\S+")
# 引用末尾黏连的标点（中英文）剥掉。
TRAILING_PUNCT = ".,;:!?)]}>\u3001\u3002\uff0c\uff1b\uff1a\uff01\uff1f\uff09\u3011\u300b\u201d\u2019\"'"

# ---------------------------------------------------------------------------
# 指标契约：锚点 KEY -> (复算来源, 输出解析键别名)
# coverage.* 与 methods.* / bodies.empty 来自 coverage_checker；
# files.* 与 findings.* 来自 ast_analyzer。
# ---------------------------------------------------------------------------
COVERAGE_METRIC_ALIASES = {
    "methods.total": ("total", "methods", "total_methods", "method_total"),
    "methods.stateful": ("stateful", "state", "stateful_methods", "stateful_count"),
    "methods.recorded": ("recorded", "traced", "recorded_methods", "record_count",
                          "recorded_count", "traced_count"),
    "methods.handwritten": ("handwritten", "handwritten_methods", "manual", "manual_methods"),
    "coverage.percent": ("coverage", "coverage_percent", "coverage_pct"),
    "bodies.empty": ("empty", "empty_methods", "empty_bodies", "empty_count"),
}
AST_METRIC_ALIASES = {
    "files.scanned": ("files", "scanned", "file_count", "files_scanned", "total_files"),
    "findings.EMPTY_BODY": ("EMPTY_BODY",),
    "findings.LITERAL_BODY": ("LITERAL_BODY",),
    "findings.UOE": ("UOE",),
    "findings.NOT_IMPL": ("NOT_IMPL",),
    "findings.MARKER": ("MARKER",),
    "findings.EMPTY_CTOR": ("EMPTY_CTOR",),
}
# v9.1 继承链指标（T3-I）：复算源 tools/inheritance_checker.py（读
# build/inheritance-map.properties + build/inheritance-gaps.txt）。
# extends/implements 口径 = map 中声明的边数（非类数）。
INHERITANCE_METRIC_ALIASES = {
    "inheritance.classes": ("classes", "class_count", "inheritance_classes"),
    "inheritance.extends": ("extends", "extends_edges", "inheritance_extends"),
    "inheritance.implements": ("implements", "implements_edges",
                               "inheritance_implements"),
    "inheritance.gaps": ("gaps", "gap_count", "inheritance_gaps"),
}
KNOWN_METRICS = (set(COVERAGE_METRIC_ALIASES) | set(AST_METRIC_ALIASES)
                | set(INHERITANCE_METRIC_ALIASES))

# 工具输出复算（懒执行 + 缓存；全部锚点未回填时不运行工具）。
_tool_cache = {}


def _run_tool(cmd):
    key = " ".join(cmd)
    if key in _tool_cache:
        return _tool_cache[key]
    script = os.path.join(REPO_ROOT, cmd[1])
    if not os.path.isfile(script):
        _tool_cache[key] = (None, "工具不存在: %s（T2-G 并行创建中）" % cmd[1])
        return _tool_cache[key]
    try:
        proc = subprocess.run(
            [sys.executable] + cmd[1:],
            cwd=REPO_ROOT, capture_output=True, text=True, timeout=900)
        _tool_cache[key] = (proc.stdout + ("\n" + proc.stderr if proc.stderr else ""), None)
    except subprocess.TimeoutExpired:
        _tool_cache[key] = (None, "工具执行超时（>900s）")
    except OSError as e:
        _tool_cache[key] = (None, "工具执行失败: %s" % e)
    return _tool_cache[key]


def _first_int(patterns, text):
    """按序尝试 (alias -> 中文/英文摘要正则) 提取整数。"""
    for pat in patterns:
        m = re.search(pat, text)
        if m:
            try:
                return int(m.group(1).replace(",", ""))
            except ValueError:
                continue
    return None


def _lookup_aliases(data, aliases):
    """字典策略：按别名取整数/浮点值。"""
    if not isinstance(data, dict):
        return None
    for a in aliases:
        if a in data:
            try:
                return data[a]
            except (TypeError, ValueError):
                continue
    return None


def _parse_coverage_output(text):
    """coverage_checker 输出 -> {metric: value}（多策略宽松解析）。"""
    out = {}
    if not text:
        return out
    # 策略 1：整段 JSON
    data = None
    try:
        data = json.loads(text.strip())
    except (ValueError, TypeError):
        # 策略 2：文内第一个 {...} Python dict 字面量
        m = re.search(r"\{.*\}", text, re.S)
        if m:
            try:
                data = pyast.literal_eval(m.group(0))
            except (ValueError, SyntaxError):
                data = None
    if isinstance(data, dict):
        for metric, aliases in COVERAGE_METRIC_ALIASES.items():
            v = _lookup_aliases(data, aliases)
            if isinstance(v, (int, float)):
                out[metric] = v
    # 策略 3：中英文摘要正则。
    # 约束：关键词后取数的分隔符只允许 [空白:=]（不含 +/-，避免 "A + B" 算式串号）；
    # 另配 "数值 + 关键词" 形态（如 "32362 方法"、"4853 stateful"）。
    regexes = {
        "methods.total": [
            r"方法总数[\s:=]{1,4}([\d,]+)",
            r"total[\s:=]{1,4}([\d,]+)",
            r"(?:total[_ ]?methods?|method[_ ]?total)[\s:=]{1,4}([\d,]+)",
            r"([\d,]+)\s*方法",
            r"([\d,]+)\s*methods?\b",
        ],
        "methods.stateful": [
            r"状态化[\s:=]{1,4}([\d,]+)",
            r"stateful[\s:=]{1,4}([\d,]+)",
            r"\bstate[\s:=]{1,4}([\d,]+)",
            r"stateful[_ ]?methods?[\s:=]{1,4}([\d,]+)",
            r"([\d,]+)\s*状态化",
            r"([\d,]+)\s*stateful\b",
        ],
        "methods.recorded": [
            r"(?:行为)?留痕[\s:=]{1,4}([\d,]+)",
            r"recorded[\s:=]{1,4}([\d,]+)",
            r"\btraced[\s:=]{1,4}([\d,]+)",
            r"recorded[_ ]?methods?[\s:=]{1,4}([\d,]+)",
            r"([\d,]+)\s*(?:行为)?留痕",
            r"([\d,]+)\s*recorded\b",
        ],
        "methods.handwritten": [
            r"手写[\s:=]{1,4}([\d,]+)",
            r"handwritten[\s:=]{1,4}([\d,]+)",
            r"handwritten[_ ]?methods?[\s:=]{1,4}([\d,]+)",
            r"([\d,]+)\s*手写",
            r"([\d,]+)\s*handwritten\b",
        ],
        "coverage.percent": [
            r"覆盖率[\s:=]{1,4}([\d.]+)\s*%",
            r"coverage[\s:=]{1,4}([\d.]+)\s*%",
        ],
        "bodies.empty": [
            r"empty[\s:=]{1,4}([\d,]+)",
            r"空壳[\s:=]{1,4}([\d,]+)",
        ],
    }
    for metric, patterns in regexes.items():
        if metric in out:
            continue
        if metric == "coverage.percent":
            for pat in patterns:
                m = re.search(pat, text, re.I)
                if m:
                    try:
                        out[metric] = float(m.group(1))
                        break
                    except ValueError:
                        continue
            continue
        v = _first_int(patterns, text)
        if v is not None:
            out[metric] = v
    return out


def _parse_ast_output(text):
    """ast_analyzer 输出 -> {metric: value}（多策略宽松解析）。"""
    out = {}
    if not text:
        return out
    data = None
    try:
        data = json.loads(text.strip())
    except (ValueError, TypeError):
        m = re.search(r"\{.*\}", text, re.S)
        if m:
            try:
                data = pyast.literal_eval(m.group(0))
            except (ValueError, SyntaxError):
                data = None
    if isinstance(data, dict):
        for metric, aliases in AST_METRIC_ALIASES.items():
            v = _lookup_aliases(data, aliases)
            if isinstance(v, (int, float)):
                out[metric] = v
        # 嵌套子字典（如 {"files": N, "findings": {...}} / summary/counts）合并
        for sub in ("findings", "counts", "summary", "totals"):
            if isinstance(data.get(sub), dict):
                for cat in ("EMPTY_BODY", "LITERAL_BODY", "UOE",
                            "NOT_IMPL", "MARKER", "EMPTY_CTOR"):
                    metric = "findings." + cat
                    if metric not in out and isinstance(data[sub].get(cat), (int, float)):
                        out[metric] = data[sub][cat]
    # 正则兜底：六类计数取最后一次出现（汇总行通常在末尾）
    for cat in ("EMPTY_BODY", "LITERAL_BODY", "UOE", "NOT_IMPL", "MARKER", "EMPTY_CTOR"):
        metric = "findings." + cat
        if metric in out:
            continue
        matches = re.findall(r"['\"]?%s['\"]?\s*[:=]\s*([\d,]+)" % cat, text)
        if matches:
            try:
                out[metric] = int(matches[-1].replace(",", ""))
            except ValueError:
                pass
    if "files.scanned" not in out:
        v = _first_int([
            r"scanned[\s:=]{1,4}([\d,]+)",
            r"files[\s:=]{1,4}([\d,]+)",
            r"([\d,]+)\s*(?:files?\b|个文件)",
        ], text)
        if v is not None:
            out["files.scanned"] = v
    return out


def _parse_inheritance_output(text):
    """inheritance_checker 输出 -> {metric: value}（多策略宽松解析）。

    机器可解析契约行（tools/inheritance_checker.py 固定输出）：
      inheritance: classes=N, extends=N, implements=N, gaps=N
      stats: {"classes": N, "extends": N, ...}   <- JSON 字面量
    """
    out = {}
    if not text:
        return out
    data = None
    try:
        data = json.loads(text.strip())
    except (ValueError, TypeError):
        m = re.search(r"\{.*\}", text, re.S)
        if m:
            try:
                data = pyast.literal_eval(m.group(0))
            except (ValueError, SyntaxError):
                data = None
    if isinstance(data, dict):
        for metric, aliases in INHERITANCE_METRIC_ALIASES.items():
            v = _lookup_aliases(data, aliases)
            if isinstance(v, (int, float)):
                out[metric] = v
    # 正则兑底：取契约行（末次出现优先，与汇总行语义一致）。
    regexes = {
        "inheritance.classes": [r"\bclasses=([\d,]+)"],
        "inheritance.extends": [r"\bextends=([\d,]+)"],
        "inheritance.implements": [r"\bimplements=([\d,]+)"],
        "inheritance.gaps": [r"\bgaps=([\d,]+)"],
    }
    for metric, patterns in regexes.items():
        if metric in out:
            continue
        vals = []
        for pat in patterns:
            vals = re.findall(pat, text)
            if vals:
                break
        if vals:
            try:
                out[metric] = int(vals[-1].replace(",", ""))
            except ValueError:
                pass
    return out


AST_REPORT = os.path.join("tools", "ast_report.json")


def _parse_ast_report_file(path):
    """tools/ast_report.json -> {metric: value}（T2-G 的 JSON 报告，优先于 stdout）。"""
    try:
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
    except (OSError, ValueError):
        return {}
    out = {}
    if isinstance(data.get("files_scanned"), (int, float)):
        out["files.scanned"] = data["files_scanned"]
    summary = data.get("summary")
    if isinstance(summary, dict):
        for cat in ("EMPTY_BODY", "LITERAL_BODY", "UOE", "NOT_IMPL", "MARKER", "EMPTY_CTOR"):
            if isinstance(summary.get(cat), (int, float)):
                out["findings." + cat] = summary[cat]
    return out


def recompute_metric(metric):
    """按指标契约调用对应工具复算。返回 (value, source_desc) 或 (None, 原因)。"""
    if metric in COVERAGE_METRIC_ALIASES:
        text, err = _run_tool(["python3", "tools/coverage_checker.py", "src"])
        if err:
            return None, err
        parsed = _parse_coverage_output(text)
        if metric not in parsed:
            return None, "coverage_checker 输出无法解析出 %s" % metric
        return parsed[metric], "tools/coverage_checker.py"
    if metric in INHERITANCE_METRIC_ALIASES:
        # build/inheritance-map.properties 缺失（T3-A 未落地/未重生成）时
        # 工具 exit 2 且无统计行 -> 无法复算 -> missing+1（正确阻断旧数字）
        text, err = _run_tool(["python3", "tools/inheritance_checker.py",
                               "--no-stats"])
        if err:
            return None, err
        parsed = _parse_inheritance_output(text)
        if metric not in parsed:
            return None, "inheritance_checker 输出无法解析出 %s（map 未生成？）" % metric
        return parsed[metric], "tools/inheritance_checker.py"
    if metric in AST_METRIC_ALIASES:
        text, err = _run_tool(["python3", "tools/ast_analyzer.py", "src"])
        if err:
            return None, err
        # 优先读工具重写的 JSON 报告（契约），stdout 解析兜底
        from_file = _parse_ast_report_file(os.path.join(REPO_ROOT, AST_REPORT))
        parsed = dict(from_file)
        for k, v in _parse_ast_output(text).items():
            parsed.setdefault(k, v)
        if metric not in parsed:
            return None, "ast_analyzer 输出无法解析出 %s" % metric
        source = "tools/ast_analyzer.py" + ("（JSON 报告）" if metric in from_file else "")
        return parsed[metric], source
    return None, "未知指标 %s" % metric


# ---------------------------------------------------------------------------
# 文档结构辅助
# ---------------------------------------------------------------------------

def _sections(lines):
    """逐行归属章节（返回 [(line_no, in_metric_section)]；标题行更新当前节）。"""
    flags = []
    in_metric = False
    for i, line in enumerate(lines):
        if re.match(r"^#{1,6}\s", line):
            in_metric = METRIC_SECTION_KEYWORD in line
        flags.append(in_metric)
    return flags


def _strip_url(text):
    return URL_RE.sub(lambda m: " " * len(m.group(0)), text)


def extract_path_refs(text):
    """提取仓库根相对路径引用（已掩码 URL），返回 [(lineno, path)]。"""
    refs = []
    for lineno, line in enumerate(text.splitlines(), 1):
        masked = _strip_url(line)
        for m in PATH_TOKEN_RE.finditer(masked):
            p = m.group(1).rstrip(TRAILING_PUNCT)
            while p and p[-1] == ".":
                p = p[:-1].rstrip(TRAILING_PUNCT)
            if p and p not in ("src", "tools", "scripts", "dist"):
                refs.append((lineno, p))
            elif p:
                refs.append((lineno, p + "/"))
    return refs


def check_file_reference(path):
    """dist/ build/ 白名单放行；其余要求 os.path 存在。返回 (ok, detail)。"""
    if path.startswith("dist/"):
        rest = path[len("dist/"):]
        if rest in RUNTIME_ARTIFACTS:
            return True, "RUNTIME_ARTIFACTS 白名单（构建后即存在）"
        target = os.path.join(REPO_ROOT, path)
        if os.path.lexists(target):
            return True, ""
        return False, "dist 制品不在白名单且不存在"
    if path.startswith("build/"):
        rest = path[len("build/"):]
        if rest in BUILD_ARTIFACTS:
            return True, "BUILD_ARTIFACTS 白名单（重生成后即存在）"
        target = os.path.join(REPO_ROOT, path)
        if os.path.lexists(target):
            return True, ""
        return False, "build/ 重生成产物不在白名单且不存在"
    target = os.path.join(REPO_ROOT, path)
    if os.path.lexists(target):
        return True, ""
    return False, "路径不存在"


# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------

def verify(docs):
    missing = []       # [(doc, lineno, reason)]
    checked = 0
    details = []

    doc_texts = {}
    for d in docs:
        p = os.path.join(REPO_ROOT, d)
        if not os.path.isfile(p):
            print("FATAL: 文档不存在: %s" % d, file=sys.stderr)
            sys.exit(2)
        with open(p, encoding="utf-8") as f:
            doc_texts[d] = f.read()

    for doc, text in doc_texts.items():
        lines = text.splitlines()
        in_metric = _sections(lines)

        # ---- 1) 文件引用查证 ----
        for lineno, ref in extract_path_refs(text):
            checked += 1
            ok, why = check_file_reference(ref)
            if not ok:
                missing.append((doc, lineno, "文件引用不存在: %s（%s）" % (ref, why)))

        # ---- 2) PENDING-BACKFILL 只允许出现在终态指标节 ----
        for lineno, line in enumerate(lines, 1):
            for m in re.finditer(VALUE_PENDING, line):
                checked += 1
                if not in_metric[lineno - 1]:
                    missing.append((doc, lineno,
                                    "PENDING-BACKFILL 出现在终态指标章节之外"))

        # ---- 3) metric 锚点：位置约束 + 取值复算 ----
        for lineno, line in enumerate(lines, 1):
            for m in ANCHOR_RE.finditer(line):
                checked += 1
                metric = m.group(1)
                if not in_metric[lineno - 1]:
                    missing.append((doc, lineno,
                                    "metric 锚点 %s 出现在终态指标章节之外" % metric))
                    continue
                if metric not in KNOWN_METRICS:
                    missing.append((doc, lineno, "metric 锚点 %s 不是契约键" % metric))
                    continue
                tail = line[m.end():]
                vm = VALUE_RE.search(tail)
                if not vm:
                    missing.append((doc, lineno,
                                    "metric 锚点 %s 后无取值（PENDING-BACKFILL 或数字）" % metric))
                    continue
                raw = vm.group(1).strip()
                if raw == VALUE_PENDING:
                    missing.append((doc, lineno,
                                    "终态指标未回填: %s = PENDING-BACKFILL" % metric))
                    continue
                claimed_raw = raw.replace(",", "").replace("%", "").strip()
                try:
                    claimed = float(claimed_raw)
                except ValueError:
                    missing.append((doc, lineno,
                                    "metric 锚点 %s 后取值不可解析: %r" % (metric, raw)))
                    continue
                actual, source = recompute_metric(metric)
                if actual is None:
                    missing.append((doc, lineno,
                                    "metric %s 无法复算（%s）" % (metric, source)))
                    continue
                try:
                    actual_num = float(actual)
                except (TypeError, ValueError):
                    missing.append((doc, lineno,
                                    "metric %s 复算结果不可解析: %r" % (metric, actual)))
                    continue
                tol = 0.0005 if metric == "coverage.percent" else 0.0
                if abs(claimed - actual_num) > tol:
                    missing.append((doc, lineno,
                                    "metric %s 不一致: 文档=%s 复算=%s（%s）"
                                    % (metric, claimed_raw, actual, source)))
                else:
                    details.append("  [ok] %s:%d %s = %s（%s 复算一致）"
                                   % (doc, lineno, metric, claimed_raw, source))

    # ---- 4) 语料目录查证（ANALYSIS_REPORT.md） ----
    ar = None
    for d in docs:
        if os.path.basename(d) == "ANALYSIS_REPORT.md":
            ar = doc_texts[d]
            break
    if ar is not None:
        corpus_paths = []
        if CORPUS_BEGIN in ar and CORPUS_END in ar:
            block = ar[ar.index(CORPUS_BEGIN) + len(CORPUS_BEGIN):ar.index(CORPUS_END)]
            ar_lines = ar.splitlines()
            # 语料块行号定位（用于明细）
            begin_line = next(i for i, l in enumerate(ar_lines, 1) if CORPUS_BEGIN in l) 
            end_line = next(i for i, l in enumerate(ar_lines, 1) if CORPUS_END in l)
            for i, line in enumerate(block.splitlines(), 1):
                for m in re.finditer(r"`([^`\n]+)`", line):
                    p = m.group(1).strip().rstrip(TRAILING_PUNCT)
                    if p and ("/" in p or p in ("tools", "scripts")):
                        corpus_paths.append((begin_line + i, p))
        else:
            checked += 1
            missing.append(("ANALYSIS_REPORT.md", 0, "语料清单标记块缺失"
                            "（%s ... %s）" % (CORPUS_BEGIN, CORPUS_END)))

        norm = set()
        for lineno, p in corpus_paths:
            checked += 1
            norm_p = p if p.endswith("/") else p + "/"
            norm.add(norm_p.rstrip("/"))
            target = os.path.join(REPO_ROOT, p)
            if not os.path.isdir(target):
                missing.append(("ANALYSIS_REPORT.md", lineno, "语料目录不存在: %s" % p))
        for required in ("tools", "scripts"):
            checked += 1
            if required not in norm:
                missing.append(("ANALYSIS_REPORT.md", 0,
                                "语料清单未覆盖 %s/（历史修复：语料曾漏该目录）" % required))

    return checked, missing, details


def _format_metric_value(old_raw, value, metric):
    """按旧值书写风格（% / 千分位 / 小数位）格式化复算值。

    old_raw 可为 PENDING-BACKFILL（无风格信息时按契约默认：整数 -> %d，
    coverage.percent -> 一位小数）。
    """
    is_pct = "%" in old_raw
    has_comma = "," in old_raw
    is_float = isinstance(value, float) and not value.is_integer()
    if metric == "coverage.percent" or "." in old_raw or is_float:
        m = re.search(r"\d+\.(\d+)", old_raw)
        decimals = len(m.group(1)) if m else 1
        num = "%.*f" % (decimals, value)
    else:
        num = "%d" % int(round(value))
    if has_comma:
        int_part, _, frac = num.partition(".")
        sign = "-" if int_part.startswith("-") else ""
        digits = int_part[len(sign):]
        num = sign + format(int(digits), ",") + (("." + frac) if frac else "")
    # 保留数字与 % 之间原有的空白（只改数字，不改其它文本）
    ws_m = re.search(r"\s+%", old_raw)
    ws = ws_m.group(0)[:-1] if ws_m else ""
    return num + ws + ("%" if is_pct else "")


def fix_docs(docs):
    """--fix 模式：按复算值原地回填数字型指标。

    返回 (updated, warnings)。只改 `<!--VERIFY:metric=KEY-->` 锚点后同行的
    数字（或 PENDING-BACKFILL 占位）；取值非数字、锚点越界/非契约键、
    复算源不可用 -> WARN 跳过，不猜值。已与复算一致的值不重写。
    """
    updated = 0
    warnings = []
    for d in docs:
        path = os.path.join(REPO_ROOT, d)
        if not os.path.isfile(path):
            print("FATAL: 文档不存在: %s" % d, file=sys.stderr)
            sys.exit(2)
        with open(path, encoding="utf-8") as f:
            text = f.read()
        lines = text.splitlines(keepends=True)
        in_metric = _sections(lines)
        changed = False
        for lineno, line in enumerate(lines, 1):
            new_line = line
            shift = 0  # 同行多处回填的位移补偿
            for m in ANCHOR_RE.finditer(line):
                metric = m.group(1)
                if not in_metric[lineno - 1]:
                    warnings.append("%s:%d metric 锚点 %s 在终态指标章节之外，跳过回填"
                                    % (d, lineno, metric))
                    continue
                if metric not in KNOWN_METRICS:
                    warnings.append("%s:%d metric 锚点 %s 不是契约键，跳过回填"
                                    % (d, lineno, metric))
                    continue
                tail = line[m.end():]
                vm = VALUE_RE.search(tail)
                if not vm:
                    warnings.append("%s:%d metric %s 后无非数字取值，跳过回填（不猜值）"
                                    % (d, lineno, metric))
                    continue
                raw = vm.group(1)
                actual, source = recompute_metric(metric)
                if actual is None:
                    warnings.append("%s:%d metric %s 无法复算（%s），跳过回填（不猜值）"
                                    % (d, lineno, metric, source))
                    continue
                try:
                    actual_num = float(actual)
                except (TypeError, ValueError):
                    warnings.append("%s:%d metric %s 复算结果不可解析: %r，跳过回填"
                                    % (d, lineno, metric, actual))
                    continue
                tol = 0.0005 if metric == "coverage.percent" else 0.0
                if raw != VALUE_PENDING:
                    try:
                        claimed = float(raw.replace(",", "").replace("%", "").strip())
                    except ValueError:
                        warnings.append("%s:%d metric %s 取值不可解析: %r，跳过回填"
                                        % (d, lineno, metric, raw))
                        continue
                    if abs(claimed - actual_num) <= tol:
                        continue  # 已一致，不重写
                new_raw = _format_metric_value(raw, actual_num, metric)
                start = m.end() + vm.start(1) + shift
                end = m.end() + vm.end(1) + shift
                new_line = new_line[:start] + new_raw + new_line[end:]
                shift += len(new_raw) - (vm.end(1) - vm.start(1))
                updated += 1
                changed = True
                print("  [fix] %s:%d %s: %s -> %s（%s 复算）"
                      % (d, lineno, metric, raw, new_raw, source))
            if new_line != line:
                lines[lineno - 1] = new_line
        if changed:
            with open(path, "w", encoding="utf-8") as f:
                f.write("".join(lines))
    return updated, warnings


def main():
    parser = argparse.ArgumentParser(description="NexusLoader 三文档查证器")
    parser.add_argument("--docs", nargs="*", default=None,
                        help="覆盖默认文档清单（默认 %s）" % ", ".join(DOCS))
    parser.add_argument("--fix", action="store_true",
                        help="按复算值自动回填数字型指标（只改数字；"
                             "非数字/无法复算的指标 WARN 跳过），回填后重跑校验")
    args = parser.parse_args()
    docs = args.docs if args.docs else list(DOCS)

    if args.fix:
        updated, warnings = fix_docs(docs)
        for w in warnings:
            print("WARN %s" % w)
        checked, missing, details = verify(docs)
        for d, lineno, reason in missing:
            print("MISSING %s:%d %s" % (d, lineno, reason))
        print("verify_docs --fix: updated %d metrics, missing=%d"
              % (updated, len(missing)))
        return 1 if missing else 0

    checked, missing, details = verify(docs)

    for d, lineno, reason in missing:
        print("MISSING %s:%d %s" % (d, lineno, reason))
    for line in details[:40]:
        print(line)
    if len(details) > 40:
        print("  ...（另 %d 条复算一致明细省略）" % (len(details) - 40))
    print("checked=%d references, missing=%d" % (checked, len(missing)))
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
