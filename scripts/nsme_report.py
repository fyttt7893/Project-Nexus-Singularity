#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
nsme_report.py — [NSME-RESOLVE] 结构化日志汇总器（NSME 解析结果报告，SA-2.3）。

背景：SA-1.5（Round 1）落地 NsmeTopPatternResolver 统一解析梯，每个可解析符号恰好
一行结构化日志（src/nexus/translate/nsme/NsmeTopPatternResolver.java#toLog）：

  [NSME-RESOLVE] top=<tag> family=<ns> symbol=<METHOD|FIELD owner.name[ ]desc>
                 owners=[a, b] outcome=RESOLVED|MISS path=<tier>
                 host=<owner>/<name><desc>            # 仅 RESOLVED（info 级）
                 | hint=<...>                          # 仅 MISS（warn 级；行尾，可含空格
                                                       #   及 owners=/descs=/candidates= 伪键）

同前缀的非解析行（本工具默认单列、不计入统计；--self-test exclude 可整体隐藏）：
  [NSME-RESOLVE] selftest: SKIP ...         自检跳过说明
  [NSME-RESOLVE] self-test: PASS|FAIL ...   自检结论
  [NSME-RESOLVE] resolveDiagnostic threw:   解析梯内部异常（混沌测试后需关注）

用法：
  python3 scripts/nsme_report.py results/dual_end/work            # 目录递归 *.log / *.out
  python3 scripts/nsme_report.py a.log b.out --json /tmp/nsme.json
  python3 scripts/nsme_report.py results_v8_0 --top 20 --fail-on-unresolved

输出（stdout，人读）：outcome 分布 → 未解析缺口分类 → 解析层 path 分布 →
family×top 交叉表 → 未解析 Top-N 符号明细（symbol/owners/hint）→ 单列的
self-test/other 行；--json PATH 另写机器可读结果。

无 [NSME-RESOLVE] 行：打印 "NSME-REPORT: no [NSME-RESOLVE] lines found" 并 exit 0。
退出码：0 正常（含无匹配行）；2 参数/路径错误；3 --fail-on-unresolved 触发。

解析策略：按行定位 [NSME-RESOLVE]，其后按规范键序 top→family→symbol→owners→
outcome→path→(host|hint) 单调扫描键位置（键前必须有空白），hint/host 为行尾字段
（其后不再扫键——hint 文本内嵌的 owners=/descs= 不被误切）。缺任一必填键或键序
错乱 → 记为 malformed（单列，不计入统计）。
"""
import argparse
import json
import os
import re
import sys
import time
import unicodedata

TAG = "[NSME-RESOLVE]"
ANSI_RE = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]")
KEY_RE = re.compile(r"(?<=\s)(top|family|symbol|owners|outcome|path|host|hint)=")
ORDERED_KEYS = ("top", "family", "symbol", "owners", "outcome", "path")
TAIL_KEYS = ("host", "hint")
LOG_SUFFIXES = (".log", ".out")

RESOLVED = "RESOLVED"
UNRESOLVED = "MISS"

# 未解析行的缺口分类（按序首个命中；供 chaos 后定位「残余缺口」属于哪一类）。
# 前两项用子串匹配（与 NsmeTopPatternResolver.selfTest 的判定同构），其余前缀匹配。
GAP_RULES = (
    ("API_GAP", "API_GAP", False),
    ("SEMANTIC_SHIFT", "SEMANTIC_SHIFT", False),
    ("DELETED_ON_HOST", "DELETED on host", True),
    ("HOST_ADAPTER_MISS", "host-adapter", True),
    ("SRG_CHAIN_NOT_ARMED", "srg-chain NOT armed", True),
    ("SRG_CHAIN_MISS", "srg-chain miss", True),
)


# ================= 行解析 =================

def _split_list(text):
    """'[a, b]' → ['a', 'b']（Java List.toString 形态；非括号形态按原样单元素）。"""
    t = (text or "").strip()
    if t.startswith("[") and t.endswith("]"):
        t = t[1:-1]
        return [p.strip() for p in t.split(",") if p.strip()] if t.strip() else []
    return [t] if t else []


def classify_other(rest):
    """非解析行（无 top=）的子类。"""
    r = rest.lstrip()
    if r.startswith("selftest:") or r.startswith("self-test:"):
        return "self-test"
    if r.startswith("resolveDiagnostic threw"):
        return "resolver-error"
    return "other"


def parse_nsme_line(text):
    """解析一行日志。返回 (kind, record)：
    kind=None            非 [NSME-RESOLVE] 行
    kind="resolve"       解析记录（含 outcome）
    kind="malformed"     以 top= 开头但键缺失/错序
    kind=other 子类      self-test / resolver-error / other
    """
    idx = text.find(TAG)
    if idx < 0:
        return None, None
    rest = ANSI_RE.sub("", text[idx + len(TAG):]).strip()
    if not rest.startswith("top="):
        if "outcome=" in rest and "symbol=" in rest:
            # 解析记录形态但键序错乱（top= 不是首键）→ 畸形而非 other，避免静默漏计
            return "malformed", {"text": rest, "reason": "key order: expected leading top="}
        kind = classify_other(rest)
        return kind, {"text": rest}
    padded = " " + rest  # 首键前补空格以满足 KEY_RE 的空白前视
    matches = [(m.group(1), m.start(), m.end()) for m in KEY_RE.finditer(padded)]
    found = []
    cursor = 0
    for key in ORDERED_KEYS:
        hit = next((m for m in matches if m[0] == key and m[1] >= cursor), None)
        if hit is None:
            return "malformed", {"text": rest, "reason": "missing/out-of-order key: " + key}
        found.append(hit)
        cursor = hit[2]
    tail = next((m for m in matches if m[0] in TAIL_KEYS and m[1] >= cursor), None)
    rec = {}
    for i, (key, _s, e) in enumerate(found):
        end = found[i + 1][1] if i + 1 < len(found) else (tail[1] if tail else len(padded))
        rec[key] = padded[e:end].strip()
    rec["host"] = rec["hint"] = None
    if tail is not None:
        rec[tail[0]] = padded[tail[2]:].strip()
    if not rec["outcome"]:
        return "malformed", {"text": rest, "reason": "empty outcome"}
    # 非 RESOLVED/MISS 的 outcome（如 javadoc 曾写的 API_GAP）照常入表；gap_category 另行归类。
    rec["owners_list"] = _split_list(rec["owners"])
    rec["kind"] = "resolve"
    return "resolve", rec


def gap_category(rec):
    """未解析记录的缺口分类；RESOLVED 返回 None。"""
    if rec["outcome"] == RESOLVED:
        return None
    hint = rec.get("hint") or ""
    path = rec.get("path") or ""
    if path == "ERROR":
        return "ERROR"
    if path == "exhausted":
        return "EXHAUSTED"
    if rec["outcome"] not in (RESOLVED, UNRESOLVED):
        return rec["outcome"]  # 非标准 outcome（如 API_GAP）自成一类，保留原值
    for cat, needle, prefix in GAP_RULES:
        if (hint.startswith(needle) if prefix else needle in hint):
            return cat
    return "NO_HINT" if not hint else "OTHER_HINT"


# ================= 文件收集 / 读取 =================

def collect_files(inputs):
    """文件直收；目录递归 *.log/*.out。路径不存在 → None（调用方报错）。"""
    files = []
    seen = set()
    for p in inputs:
        if os.path.isdir(p):
            for root, dirs, names in os.walk(p):
                dirs.sort()
                for n in sorted(names):
                    if n.endswith(LOG_SUFFIXES):
                        files.append(os.path.join(root, n))
        elif os.path.isfile(p):
            files.append(p)
        else:
            return None, p
    out = []
    for f in files:
        rp = os.path.realpath(f)
        if rp not in seen:
            seen.add(rp)
            out.append(f)
    return out, None


def scan(files):
    """扫描全部文件 → records(list[dict]) / others(list[dict]) / per_file(dict) / unreadable。"""
    records, others, per_file, unreadable = [], [], {}, []
    for f in files:
        entry = {"resolved": 0, "unresolved": 0, "other": 0, "malformed": 0, "nsme_lines": 0}
        try:
            with open(f, "r", encoding="utf-8", errors="replace") as fh:
                for no, raw in enumerate(fh, 1):
                    if TAG not in raw:
                        continue
                    kind, rec = parse_nsme_line(raw.rstrip("\r\n"))
                    if kind is None:
                        continue
                    entry["nsme_lines"] += 1
                    rec["file"] = f
                    rec["line"] = no
                    if kind == "resolve":
                        entry["resolved" if rec["outcome"] == RESOLVED else "unresolved"] += 1
                        records.append(rec)
                    elif kind == "malformed":
                        entry["malformed"] += 1
                        rec["kind"] = "malformed"
                        others.append(rec)
                    else:
                        entry["other"] += 1
                        rec["kind"] = kind
                        others.append(rec)
        except OSError as e:
            unreadable.append((f, str(e)))
            continue
        if entry["nsme_lines"]:
            per_file[f] = entry
    return records, others, per_file, unreadable


# ================= 聚合 =================

def _inc(d, k):
    d[k] = d.get(k, 0) + 1


def aggregate(records):
    outcomes, gaps, paths, crosstab = {}, {}, {}, {}
    by_symbol = {}
    for i, r in enumerate(records):
        oc = r["outcome"]
        _inc(outcomes, oc)
        resolved = oc == RESOLVED
        _inc(paths, r["path"] or "?")
        cell = crosstab.setdefault(r["family"] or "?", {}).setdefault(r["top"] or "?",
                                                                      {"resolved": 0, "unresolved": 0})
        cell["resolved" if resolved else "unresolved"] += 1
        if not resolved:
            cat = gap_category(r)
            _inc(gaps, cat)
            sym = by_symbol.setdefault(r["symbol"], {
                "symbol": r["symbol"], "count": 0, "top": r["top"], "family": r["family"],
                "owners": r["owners_list"], "path": r["path"], "hint": r.get("hint"),
                "gap_category": cat, "first_seen": i, "files": {}})
            sym["count"] += 1
            sym["files"][r["file"]] = sym["files"].get(r["file"], 0) + 1

    def _top_order(t):
        # TOP1-… < TOP2-… < … < OTHER（非 TOP 前缀排最后）
        if t.startswith("TOP") and t[3:].split("-", 1)[0].isdigit():
            return (0, int(t[3:].split("-", 1)[0]), t)
        return (1, 0, t)

    tops = sorted({t for cells in crosstab.values() for t in cells}, key=_top_order)
    unresolved_top = sorted(by_symbol.values(), key=lambda s: (-s["count"], s["first_seen"]))
    return {
        "outcomes": dict(sorted(outcomes.items())),
        "unresolved_gap_categories": dict(sorted(gaps.items(), key=lambda kv: (-kv[1], kv[0]))),
        "paths": dict(sorted(paths.items(), key=lambda kv: (-kv[1], kv[0]))),
        "family_x_top": {fam: crosstab[fam] for fam in sorted(crosstab)},
        "tops": tops,
        "unresolved_symbols": unresolved_top,
    }


# ================= 渲染 =================

def _wlen(s):
    return sum(2 if unicodedata.east_asian_width(c) in ("W", "F") else 1 for c in s)


def _pad(s, width):
    return s + " " * max(0, width - _wlen(s))


def _trunc(s, width):
    s = s or ""
    if _wlen(s) <= width:
        return s
    out, w = [], 0
    for ch in s:
        cw = 2 if unicodedata.east_asian_width(ch) in ("W", "F") else 1
        if w + cw > width - 3:
            break
        out.append(ch)
        w += cw
    return "".join(out) + "..."


def _row(cols):
    return "  " + "  ".join(cols)


def _pct(n, total):
    return "100.0%" if total and n == total else ("{:.1f}%".format(100.0 * n / total) if total else "-")


def _display_mapper(paths):
    """返回 f(path)->显示名：多文件时剥去公共目录前缀（混沌日志通常同在 results/ 下）。"""
    paths = [p for p in paths if p]
    prefix = None
    if len(paths) > 1:
        try:
            cand = os.path.commonpath([os.path.dirname(os.path.abspath(p)) for p in paths])
            if cand not in ("", os.sep):
                prefix = cand
        except ValueError:  # 混合相对/绝对路径
            prefix = None
    if prefix is None:
        return lambda p: p, None
    return lambda p: os.path.relpath(os.path.abspath(p), prefix), prefix


def render(stats, others, per_file, files, inputs, show_self_test, top_n, json_path):
    out = []
    n_res = stats["outcomes"].get(RESOLVED, 0)
    total = sum(stats["outcomes"].values())
    n_unres = total - n_res
    other_kinds = {}
    for o in others:
        _inc(other_kinds, o.get("kind", "malformed"))
    out.append("NSME-REPORT: inputs={} files_scanned={} files_with_nsme={} nsme_lines={} "
               "(resolve={} self-test={} other={} malformed={})".format(
                   len(inputs), len(files), len(per_file),
                   total + len(others), total,
                   other_kinds.get("self-test", 0),
                   other_kinds.get("resolver-error", 0) + other_kinds.get("other", 0),
                   other_kinds.get("malformed", 0)))
    if total == 0:
        out.append("NSME-REPORT: no [NSME-RESOLVE] resolve records found"
                   + (" (only self-test/other lines)" if others else ""))
        return out
    out.append("NSME-REPORT: resolve_rate={}/{}={} unresolved={} unique_unresolved_symbols={}".format(
        n_res, total, _pct(n_res, total), n_unres, len(stats["unresolved_symbols"])))
    disp, prefix = _display_mapper(list(per_file.keys()) + [o["file"] for o in others])
    if prefix:
        out.append("NSME-REPORT: file paths below are relative to {}/".format(prefix))
    out.append("")
    out.append("== outcome distribution ==")
    out.append(_row([_pad("OUTCOME", 12), _pad("COUNT", 7), "PCT"]))
    for oc, n in stats["outcomes"].items():
        out.append(_row([_pad(oc, 12), _pad(str(n), 7), _pct(n, total)]))
    out.append(_row([_pad("TOTAL", 12), _pad(str(total), 7), "100.0%"]))
    if json_path:
        out.append("  (json -> {})".format(json_path))
    out.append("")
    out.append("== unresolved gap categories (breakdown of non-RESOLVED) ==")
    out.append(_row([_pad("GAP_CATEGORY", 24), _pad("COUNT", 7)]))
    if not stats["unresolved_gap_categories"]:
        out.append(_row(["(none)"]))
    for cat, n in stats["unresolved_gap_categories"].items():
        out.append(_row([_pad(cat, 24), _pad(str(n), 7)]))
    out.append("")
    out.append("== resolution path distribution (all resolve records) ==")
    for p, n in stats["paths"].items():
        out.append(_row([_pad(p, 34), _pad(str(n), 7), _pct(n, total)]))
    out.append("")
    out.append("== family x top crosstab (cell = resolved/total) ==")
    tops = stats["tops"]
    fam_w = max([len("FAMILY")] + [len(f) for f in stats["family_x_top"]]) + 2
    top_w = {t: max(len(t), 7) + 2 for t in tops}
    header = _pad("FAMILY", fam_w) + "".join(_pad(t, top_w[t]) for t in tops) + "TOTAL"
    out.append("  " + header)
    for fam, cells in stats["family_x_top"].items():
        r, fr, ft = _pad(fam, fam_w), 0, 0
        for t in tops:
            c = cells.get(t)
            if c:
                tr = c["resolved"] + c["unresolved"]
                fr += c["resolved"]
                ft += tr
                r += _pad("{}/{}".format(c["resolved"], tr), top_w[t])
            else:
                r += _pad("-", top_w[t])
        out.append("  " + r + "{}/{}".format(fr, ft))
    tot_r = sum(c["resolved"] for cells in stats["family_x_top"].values() for c in cells.values())
    out.append("  " + _pad("TOTAL", fam_w) + "".join(
        _pad("{}/{}".format(sum(cells[t]["resolved"] for cells in stats["family_x_top"].values() if t in cells),
                            sum(cells[t]["resolved"] + cells[t]["unresolved"] for cells in stats["family_x_top"].values() if t in cells)),
             top_w[t]) for t in tops) + "{}/{}".format(tot_r, total))
    out.append("")
    shown = stats["unresolved_symbols"][:top_n] if top_n > 0 else []
    out.append("== unresolved Top-{} symbols by occurrences (unique={}{}) ==".format(
        top_n, len(stats["unresolved_symbols"]),
        "" if top_n >= len(stats["unresolved_symbols"]) else ", --top to change"))
    if not shown and n_unres:
        out.append("  (suppressed by --top 0)")
    for i, s in enumerate(shown, 1):
        out.append(_row(["{}. x{}  {}  {}  path={}  gap={}".format(
            i, s["count"], s["top"], s["family"], s["path"], s["gap_category"])]))
        out.append(_row(["symbol: " + _trunc(s["symbol"], 110)]))
        out.append(_row(["owners: " + _trunc(", ".join(s["owners"]) or "-", 110)]))
        out.append(_row(["hint:   " + _trunc(s["hint"] or "-", 110)]))
        fl = sorted(s["files"].items(), key=lambda kv: -kv[1])
        out.append(_row(["files:  " + _trunc(", ".join("{}({})".format(disp(f), n) for f, n in fl), 110)]))
    if len(per_file) > 1:
        out.append("")
        out.append("== per-file (files containing [NSME-RESOLVE]) ==")
        out.append(_row([_pad("FILE", 48), _pad("RESOLVED", 9), _pad("MISS", 6), _pad("OTHER", 6), "NSME_LINES"]))
        for f, e in per_file.items():
            out.append(_row([_pad(_trunc(disp(f), 48), 48), _pad(str(e["resolved"]), 9),
                             _pad(str(e["unresolved"]), 6), _pad(str(e["other"] + e["malformed"]), 6),
                             str(e["nsme_lines"])]))
    listed = [o for o in others if show_self_test or o.get("kind") not in ("self-test",)]
    if listed:
        out.append("")
        out.append("== non-resolve [NSME-RESOLVE] lines (listed separately, excluded from stats) ==")
        for o in listed:
            tag = {"self-test": "self-test", "resolver-error": "RESOLVER-ERROR",
                   "other": "other", "malformed": "MALFORMED"}.get(o.get("kind"), o.get("kind"))
            out.append(_row(["[{}] {}:{}: {}".format(tag, disp(o["file"]), o["line"], _trunc(o["text"], 120))]))
            if o.get("reason"):
                out.append(_row(["          reason: " + o["reason"]]))
    return out


# ================= 入口 =================

def build_json(stats, others, per_file, files, unreadable, args):
    return {
        "tool": "nsme_report",
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%S"),
        "inputs": args.inputs,
        "files_scanned": files,
        "unreadable": [{"file": f, "error": e} for f, e in unreadable],
        "nsme_lines_total": sum(stats["outcomes"].values()) + len(others),
        "resolve_records": sum(stats["outcomes"].values()),
        "resolved": stats["outcomes"].get(RESOLVED, 0),
        "unresolved": sum(stats["outcomes"].values()) - stats["outcomes"].get(RESOLVED, 0),
        "outcomes": stats["outcomes"],
        "unresolved_gap_categories": stats["unresolved_gap_categories"],
        "paths": stats["paths"],
        "family_x_top": stats["family_x_top"],
        "unresolved_symbols": stats["unresolved_symbols"],
        "per_file": per_file,
        "non_resolve_lines": [
            {"kind": o.get("kind"), "file": o["file"], "line": o["line"], "text": o["text"],
             **({"reason": o["reason"]} if o.get("reason") else {})} for o in others],
    }


def main(argv=None):
    ap = argparse.ArgumentParser(
        prog="nsme_report.py",
        description="Summarize [NSME-RESOLVE] structured log lines (outcome / family x top / unresolved Top-N).",
        epilog="Exit codes: 0 ok (incl. no matching lines); 2 bad input path; 3 --fail-on-unresolved triggered.")
    ap.add_argument("inputs", nargs="+", metavar="PATH",
                    help="log files or directories (recursively scanned for *.log / *.out)")
    ap.add_argument("--json", metavar="PATH", help="also write machine-readable JSON to PATH")
    ap.add_argument("--top", type=int, default=20, metavar="N",
                    help="number of unresolved symbols to list (default 20; 0 = none)")
    ap.add_argument("--self-test", choices=("list", "exclude"), default="list",
                    help="self-test lines: list separately (default) or hide entirely")
    ap.add_argument("--fail-on-unresolved", action="store_true",
                    help="exit 3 when any non-RESOLVED record is found (gate mode)")
    args = ap.parse_args(argv)

    files, bad = collect_files(args.inputs)
    if bad is not None:
        print("nsme_report: input path not found: {}".format(bad), file=sys.stderr)
        return 2
    records, others, per_file, unreadable = scan(files)
    for f, e in unreadable:
        print("nsme_report: WARN unreadable {} : {}".format(f, e), file=sys.stderr)
    stats = aggregate(records)
    total = sum(stats["outcomes"].values())

    if total + len(others) == 0:
        # 契约：无匹配行不是错误（历史日志多为 SA-1.5 之前的格式）。
        print("NSME-REPORT: no [NSME-RESOLVE] lines found (files_scanned={})".format(len(files)))
    else:
        for line in render(stats, others, per_file, files, args.inputs, args.self_test == "list",
                           args.top, args.json):
            print(line)

    if args.json:
        try:
            with open(args.json, "w", encoding="utf-8") as fh:
                json.dump(build_json(stats, others, per_file, files, unreadable, args), fh,
                          ensure_ascii=False, indent=2)
                fh.write("\n")
        except OSError as e:
            print("nsme_report: cannot write json {}: {}".format(args.json, e), file=sys.stderr)
            return 2
    if args.fail_on_unresolved and total - stats["outcomes"].get(RESOLVED, 0) > 0:
        print("NSME-REPORT: FAIL — unresolved={} (>0) with --fail-on-unresolved".format(
            total - stats["outcomes"].get(RESOLVED, 0)))
        return 3
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except BrokenPipeError:  # `| head` 截断：静默退出，不打印栈
        sys.stdout = open(os.devnull, "w")
        sys.exit(0)
