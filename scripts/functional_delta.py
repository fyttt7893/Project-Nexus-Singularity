#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SA-7.12 FUNCTIONAL 增量对比器（混沌复跑前后差分）。

对比两个 results 根（如 results_v8_0 与 results）中每轮 verify.txt 的
RE_TALLY 行（`FUNCTIONAL n / LOADED n / FAILED n / TOTAL n`，与
scripts/chaos_monitor.py RE_TALLY 同构），输出：

  1) 逐轮 tally 差分表（旧 F/L/X/T -> 新 F/L/X/T + 三个 delta）
  2) 汇总（跨轮合计 / 折叠 LOADED 口径 / FUNCTIONAL 占比）
  3) 逐槽状态迁移矩阵（LOADED->FUNCTIONAL / FAILED->LOADED / ... 计数）
  4) 变化模组清单（按迁移桶分组，含轮次/槽位/加载器/版本/verdict 前后值）
  5) 按加载器分组的增量汇总
  6) --json 机器可读结果；--fail-on-regress 可作门禁（出现 FUNCTIONAL 流失即 exit 3）

典型用法（Round 7 新 dist 混沌复跑）：
  # 复跑前先留快照（只读复制，勿 git 操作）：
  cp -r results results_before_r7
  # 复跑后对比：
  python3 scripts/functional_delta.py --old results_before_r7 --new results
  # 旧判据归档（NEXUS_LOADED 直接记 FUNCTIONAL）vs 新判据归档，需折叠同口径：
  python3 scripts/functional_delta.py --old results_v8_0 --new results --fold-loaded
  # 只看某几轮 + 落 JSON + 门禁：
  python3 scripts/functional_delta.py --old A --new B --rounds 1,5,16 \
          --json results/analysis/functional_delta.json --fail-on-regress

判据口径注意（影响解读，脚本会自动标注）：
  * verify_round.py L462-463：SANDBOXED 槽位计入 tally 的 FUNCTIONAL 桶，
    因此「逐槽 FUNCTIONAL 行数」可能小于 tally 的 FUNCTIONAL 值（差值=SANDBOX 数）。
  * ABSENT 槽位不计入 F/L/FAILED 任何一个桶，但仍占 TOTAL。
  * LIBRARY（isolated-by-design）槽位计入 LOADED（R9-1）。
  * 若某槽 report-verdict 未变而 status 变了，属「判据口径变化」而非运行时变化。

只读：仅读取两个 results 根下的 round_*/verify.txt；不写任何 results 文件。
退出码：0=正常；1=参数/IO 错误；2=无公共轮次；3=--fail-on-regress 命中回归。
"""
import argparse
import collections
import json
import os
import re
import sys

# ---- 契约面正则（与 scripts/chaos_monitor.py 保持同构） ----
RE_TALLY = re.compile(r"^FUNCTIONAL (\d+) / LOADED (\d+) / FAILED (\d+) / TOTAL (\d+)\s*$")
RE_ROUND_DIR = re.compile(r"^round_(\d+)$")
RE_STATUS_TOKEN = re.compile(r"^[A-Z][A-Z0-9_]*(\[[^\]]*\])?$")

# 信息行（非 RE_TALLY 契约面，仅作旁证）
RE_ABSENT = re.compile(r"^ABSENT (\d+) / (\d+) total")
RE_LIBRARY = re.compile(r"^LIBRARY (\d+) / (\d+) total")
RE_HOSTHANG = re.compile(r"^HOST_HANG (\d+) / (\d+) total")
RE_BEHAVIOR = re.compile(r"^BEHAVIOR-EVIDENCE rcon=(\d+) / dispatch=(\d+) / event=(\d+) / data=(\d+)")
RE_WARN = re.compile(r"^\s+WARN #(\d+)")

# 状态优先级：用于判定迁移方向（UP=提升 / DOWN=回落）
STATUS_RANK = {"ABSENT": 0, "FAILED": 1, "SANDBOXED": 2, "LOADED": 3, "FUNCTIONAL": 4}
DIRECTION_OF = {1: "UP", -1: "DOWN", 0: "SAME"}


# ============================ 解析 ============================

def parse_verify(path):
    """解析单个 verify.txt -> dict（rows / tally / 旁证信息行 / 一致性标记）。"""
    rows = []
    tally = None
    info = {"absent": None, "library": None, "host_hang": None,
            "behavior": None, "warns": 0}
    unparsed = 0
    with open(path, encoding="utf-8", errors="replace") as f:
        for raw in f:
            line = raw.rstrip("\n")
            if not line.strip():
                continue
            m = RE_TALLY.match(line)
            if m:
                tally = dict(zip(("functional", "loaded", "failed", "total"),
                                 (int(x) for x in m.groups())))
                continue
            m = RE_ABSENT.match(line)
            if m:
                info["absent"] = int(m.group(1))
                continue
            m = RE_LIBRARY.match(line)
            if m:
                info["library"] = int(m.group(1))
                continue
            m = RE_HOSTHANG.match(line)
            if m:
                info["host_hang"] = int(m.group(1))
                continue
            m = RE_BEHAVIOR.match(line)
            if m:
                info["behavior"] = dict(zip(("rcon", "dispatch", "event", "data"),
                                            (int(x) for x in m.groups())))
                continue
            if RE_WARN.match(line):
                info["warns"] += 1
                continue
            row = _parse_row(line)
            if row is not None:
                rows.append(row)
            elif line[:1].isdigit():
                unparsed += 1

    derived = tally_from_rows(rows)
    return {
        "path": path,
        "rows": rows,
        "tally": tally,
        "tally_derived": derived,
        "tally_source": "RE_TALLY" if tally else "rows",
        "tally_consistent": (None if tally is None else
                             (tally == derived)),
        "unparsed_rows": unparsed,
        **info,
    }


def _parse_row(line):
    """解析槽位表行。

    verify_round._table 用 %-44s 定宽，但超长文件名会撑破列宽，因此不用定宽切分，
    改为「右侧锚定」：末 token=status，逆序取 cmd/verdict/mc/loader，其余归 file。
    """
    toks = line.split()
    if len(toks) < 7 or not toks[0].isdigit():
        return None
    status = toks[-1]
    if not RE_STATUS_TOKEN.match(status):
        return None
    try:
        loader, mc, verdict, cmd = toks[-5], toks[-4], toks[-3], toks[-2]
    except IndexError:
        return None
    return {
        "idx": int(toks[0]),
        "file": " ".join(toks[1:-5]),
        "loader": loader,
        "mc": mc,
        "verdict": verdict,
        "cmd": cmd,
        "status": status,
    }


def tally_from_rows(rows):
    """按 verify_round.py 口径从槽位行反推 tally（SANDBOXED 计入 FUNCTIONAL 桶）。"""
    c = collections.Counter(r["status"] for r in rows)
    return {
        "functional": c["FUNCTIONAL"] + c["SANDBOXED"],
        "loaded": c["LOADED"],
        "failed": c["FAILED"],
        "total": len(rows),
    }


def discover(root):
    """扫描 results 根 -> {round_no: verify.txt 路径}。"""
    if not os.path.isdir(root):
        raise SystemExit("ERROR: results 根不存在或不是目录: %s" % root)
    found = {}
    for name in sorted(os.listdir(root)):
        m = RE_ROUND_DIR.match(name)
        if not m:
            continue
        vp = os.path.join(root, name, "verify.txt")
        if os.path.isfile(vp):
            found[int(m.group(1))] = vp
    return found


def fold(status):
    """折叠口径：LOADED 视同 FUNCTIONAL（用于跨判据同口径对比）。"""
    return "FUNCTIONAL" if status == "LOADED" else status


def direction_of(old_status, new_status):
    """迁移方向：UP=状态提升 / DOWN=回落 / SAME=不变（按 STATUS_RANK）。"""
    d = STATUS_RANK.get(new_status, 0) - STATUS_RANK.get(old_status, 0)
    return DIRECTION_OF[(d > 0) - (d < 0)]


def load_rounds(root, only=None):
    """批量解析 -> {round_no: parsed}；缺 verify.txt 的轮次记入 skipped。"""
    paths = discover(root)
    out, skipped = {}, []
    for no, vp in sorted(paths.items()):
        if only is not None and no not in only:
            continue
        try:
            out[no] = parse_verify(vp)
        except OSError as e:
            skipped.append({"round": no, "path": vp, "error": str(e)})
    return out, skipped


# ============================ 对比 ============================

def diff_tally(old, new):
    """单轮 tally 差分。tally 缺失时用槽位行反推值。"""
    o = old["tally"] if old["tally"] else old["tally_derived"]
    n = new["tally"] if new["tally"] else new["tally_derived"]
    d = {k: n[k] - o[k] for k in ("functional", "loaded", "failed", "total")}
    return o, n, d


def slot_diff(old_rows, new_rows, do_fold):
    """逐槽对比。

    主键=槽位序号 idx（manifest 稳定）。若 idx 对上了但 file/loader/mc 变了，
    先尝试按 (file, loader, mc) 重映射（防 manifest 插槽/删槽导致 idx 漂移）；
    重映射不到才保留 idx 配对并标记 file_changed。
    返回 (changes, matrix, same_count, unmatched_old, unmatched_new, remapped)
    """
    o_by_idx = {r["idx"]: r for r in old_rows}
    n_by_idx = {r["idx"]: r for r in new_rows}
    n_by_key = {(r["file"], r["loader"], r["mc"]): r for r in new_rows}

    def key(r):
        return (r["file"], r["loader"], r["mc"])

    pairs, unmatched_o = [], []
    used = set()
    remapped = 0
    for idx, o in sorted(o_by_idx.items()):
        n = n_by_idx.get(idx)
        if n is not None and id(n) not in used and key(n) != key(o):
            alt = n_by_key.get(key(o))
            if alt is not None and id(alt) not in used:
                n = alt          # idx 漂移 -> 按 file 键重映射
                remapped += 1
        if n is None or id(n) in used:
            n = n_by_key.get(key(o))
        if n is None or id(n) in used:
            unmatched_o.append(o)
            continue
        used.add(id(n))
        pairs.append((o, n))
    unmatched_n = [n for _, n in sorted(n_by_idx.items()) if id(n) not in used]

    changes, matrix = [], collections.Counter()
    same = 0
    for o, n in pairs:
        os_, ns = (fold(o["status"]), fold(n["status"])) if do_fold else (o["status"], n["status"])
        if os_ == ns:
            same += 1
            continue
        matrix[(os_, ns)] += 1
        verdict_changed = o["verdict"] != n["verdict"]
        changes.append({
            "round": None,  # 由调用方回填
            "idx": o["idx"],
            "file": n["file"] if n["file"] != o["file"] else o["file"],
            "file_changed": n["file"] != o["file"],
            "old_file": o["file"],
            "loader": n["loader"] if n["loader"] else o["loader"],
            "mc": n["mc"] if n["mc"] else o["mc"],
            "old_status": os_,
            "new_status": ns,
            "old_status_raw": o["status"],
            "new_status_raw": n["status"],
            "old_verdict": o["verdict"],
            "new_verdict": n["verdict"],
            "old_cmd": o["cmd"],
            "new_cmd": n["cmd"],
            "verdict_changed": verdict_changed,
            "cmd_changed": o["cmd"] != n["cmd"],
            "direction": direction_of(os_, ns),
        })
    return changes, matrix, same, unmatched_o, unmatched_n, remapped


# ============================ 渲染 ============================

def sgn(v):
    return "%+d" % v if v else " 0"


def pct(a, b):
    return "n/a" if not b else "%.1f%%" % (100.0 * a / b)


def triple(t):
    return "%3d/%3d/%3d/%3d" % (t["functional"], t["loaded"], t["failed"], t["total"])


def render(res, args):
    L = []
    ap = L.append
    bar = "=" * 78
    sub = "-" * 78
    old, new = res["old_root"], res["new_root"]
    ap(bar)
    ap("FUNCTIONAL DELTA   %s  ->  %s" % (old, new))
    ap("rounds: old=%d new=%d common=%d%s%s" % (
        len(res["old_rounds"]), len(res["new_rounds"]), len(res["common"]),
        ("  only-old=%s" % res["only_old"]) if res["only_old"] else "",
        ("  only-new=%s" % res["only_new"]) if res["only_new"] else ""))
    if args.fold_loaded:
        ap("mode: --fold-loaded  (LOADED 视同 FUNCTIONAL，跨判据同口径)")
    ap(bar)

    # ---- 1. 逐轮 tally ----
    a = res["aggregate"]
    if args.fold_loaded:
        ap("Per-round RE_TALLY, folded  (FUNCTIONAL+LOADED / FAILED / TOTAL)")
        ap("%-6s %-16s %-16s %-9s %-9s" % (
            "round", "old F/X/T", "new F/X/T", "dFUNC", "dFAILED"))
        ap(sub)
        for r in res["rounds"]:
            of, nf = r["old"]["functional"] + r["old"]["loaded"], r["new"]["functional"] + r["new"]["loaded"]
            ap("r%-5d %-16s %-16s %-9s %-9s" % (
                r["round"], "%3d/%3d/%3d" % (of, r["old"]["failed"], r["old"]["total"]),
                "%3d/%3d/%3d" % (nf, r["new"]["failed"], r["new"]["total"]),
                sgn(nf - of), sgn(r["delta"]["failed"])))
        ap(sub)
        ap("%-6s %-16s %-16s %-9s %-9s" % (
            "TOTAL", "%3d/%3d/%3d" % (a["old_folded"]["functional"], a["old"]["failed"], a["old"]["total"]),
            "%3d/%3d/%3d" % (a["new_folded"]["functional"], a["new"]["failed"], a["new"]["total"]),
            sgn(a["delta_folded"]["functional"]), sgn(a["delta"]["failed"])))
    else:
        ap("Per-round RE_TALLY  (FUNCTIONAL / LOADED / FAILED / TOTAL)")
        ap("%-6s %-18s %-18s %-10s %-10s %-10s" % (
            "round", "old F/L/X/T", "new F/L/X/T", "dFUNC", "dLOADED", "dFAILED"))
        ap(sub)
        for r in res["rounds"]:
            ap("r%-5d %-18s %-18s %-10s %-10s %-10s" % (
                r["round"], triple(r["old"]), triple(r["new"]),
                sgn(r["delta"]["functional"]), sgn(r["delta"]["loaded"]),
                sgn(r["delta"]["failed"])))
        ap(sub)
        ap("%-6s %-18s %-18s %-10s %-10s %-10s" % (
            "TOTAL", triple(a["old"]), triple(a["new"]),
            sgn(a["delta"]["functional"]), sgn(a["delta"]["loaded"]), sgn(a["delta"]["failed"])))
        ap("%-6s %-18s %-18s %-10s %-10s %-10s" % (
            "AVG", triple(a["old_avg"]), triple(a["new_avg"]),
            sgn(a["delta_avg"]["functional"]), sgn(a["delta_avg"]["loaded"]),
            sgn(a["delta_avg"]["failed"])))

    # ---- 2. 汇总 ----
    ap("")
    ap("Aggregate over %d common rounds / %d slot-pairs" % (len(res["common"]), a["slot_pairs"]))
    ap(sub)
    if a["folded_differs"]:
        ap("  %-18s %6d -> %6d   delta %-8s  (%s)   [fold LOADED as FUNCTIONAL]" % (
            "FUNCTIONAL(fold)", a["old_folded"]["functional"], a["new_folded"]["functional"],
            sgn(a["delta_folded"]["functional"]),
            pct(a["delta_folded"]["functional"], a["old_folded"]["functional"])))
    rows = ([("FUNCTIONAL(raw)", "functional")] if a["folded_differs"]
            else [("FUNCTIONAL", "functional")])
    rows += [("LOADED", "loaded"), ("FAILED", "failed")]
    for label, key in rows:
        ap("  %-18s %6d -> %6d   delta %-8s  (%s)" % (
            label, a["old"][key], a["new"][key], sgn(a["delta"][key]),
            pct(a["delta"][key], a["old"][key])))
    ap("  FUNCTIONAL rate (tally): %s -> %s" % (
        pct(a["old"]["functional"], a["old"]["total"]),
        pct(a["new"]["functional"], a["new"]["total"])))
    if a["folded_differs"]:
        ap("  FUNCTIONAL rate (folded): %s -> %s" % (
            pct(a["old_folded"]["functional"], a["old_folded"]["total"]),
            pct(a["new_folded"]["functional"], a["new_folded"]["total"])))
    n_vc = sum(1 for c in res["changes"] if not c["verdict_changed"])
    ap("  status changes: %d  (report-verdict changed %d / unchanged %d)" % (
        res["changed_count"], res["changed_count"] - n_vc, n_vc))

    # ---- 3. 迁移矩阵 ----
    ap("")
    changed = res["changed_count"]
    ap("Status transitions (changed slots: %d / %d, unchanged: %d)" % (
        changed, a["slot_pairs"], res["same_count"]))
    ap(sub)
    if res["matrix"]:
        ap("%-6s %-26s %6s   %s" % ("dir", "old -> new", "slots", "verdict changed / unchanged"))
        for tr in res["matrix"]:
            ap("%-6s %-26s %6d   %d / %d" % (
                tr["direction"], "%s -> %s" % (tr["from"], tr["to"]),
                tr["count"], tr["verdict_changed"], tr["count"] - tr["verdict_changed"]))
    else:
        ap("  (no status change)")

    # ---- 4. 变化清单 ----
    ap("")
    ap("Changed mods by transition (%d changes)" % changed)
    ap(sub)
    groups = collections.defaultdict(list)
    for c in res["changes"]:
        groups["%s -> %s" % (c["old_status"], c["new_status"])].append(c)
    order = sorted(groups.items(),
                   key=lambda kv: (-STATUS_RANK.get(kv[0].split(" -> ")[1], 0),
                                   STATUS_RANK.get(kv[0].split(" -> ")[0], 0),
                                   -len(kv[1])))
    if not order:
        ap("  (no changed slot)")
    for gkey, items in order:
        o_, n_ = gkey.split(" -> ")
        direction = direction_of(o_, n_)
        vc = sum(1 for c in items if c["verdict_changed"])
        ap("[%s] %-24s %4d slots   (verdict changed %d / unchanged %d)" % (
            direction, gkey, len(items), vc, len(items) - vc))
        if direction == "DOWN":
            if vc == 0:
                ap("    ^ report-verdict 全部未变 -> 判据口径变化，非运行时回归")
            elif vc < len(items):
                ap("    ^ 其中 %d/%d 处 verdict 未变（判据口径），%d 处为真实回落"
                   % (len(items) - vc, len(items), vc))
        if direction == "UP":
            if vc == 0:
                ap("    ^ report-verdict 全部未变 -> 判据口径变化，非运行时提升")
            elif vc < len(items):
                ap("    ^ 其中 %d/%d 处 verdict 未变（判据口径），%d 处为真实提升"
                   % (len(items) - vc, len(items), vc))
        items.sort(key=lambda c: (c["round"], c["idx"]))
        show = items if args.list_limit == 0 else items[:args.list_limit]
        for c in show:
            extra = ""
            if c.get("file_changed"):
                extra += "  [file: %s -> %s]" % (c["old_file"], c["file"])
            if c.get("cmd_changed") and (c["old_cmd"] != "-" or c["new_cmd"] != "-"):
                extra += "  [cmd: %s -> %s]" % (c["old_cmd"], c["new_cmd"])
            ap("    r%-2d #%-3d %-42s %-9s %-8s %-28s -> %-28s%s" % (
                c["round"], c["idx"], c["file"][:42], c["loader"], c["mc"],
                c["old_verdict"][:28], c["new_verdict"][:28], extra))
        if len(show) < len(items):
            ap("    ... and %d more (use --list-limit 0 to show all)" % (len(items) - len(show)))

    # ---- 5. 按加载器 ----
    ap("")
    ap("Per-loader delta (folded FUNCTIONAL delta = FUNCTIONAL+LOADED 变化)")
    ap(sub)
    ap("%-10s %6s %8s %8s %8s %10s" % ("loader", "slots", "dFUNC", "dLOADED", "dFAILED", "dFUNC(fold)"))
    for loader, d in sorted(res["by_loader"].items(), key=lambda kv: -kv[1]["slots"]):
        ap("%-10s %6d %8s %8s %8s %10s" % (
            loader, d["slots"], sgn(d["functional"]), sgn(d["loaded"]),
            sgn(d["failed"]), sgn(d["functional_folded"])))

    # ---- 6. 备注 ----
    ap("")
    if res["notes"]:
        ap("Notes")
        for n in res["notes"]:
            ap("  - %s" % n)
    ap(bar)
    return "\n".join(L)


# ============================ 主流程 ============================

def build(args):
    only = None
    if args.rounds:
        try:
            only = {int(x) for x in args.rounds.split(",") if x.strip()}
        except ValueError:
            raise SystemExit("ERROR: --rounds 需为逗号分隔整数: %r" % args.rounds)

    for root, tag in ((args.old, "old"), (args.new, "new")):
        if not discover(root):
            raise SystemExit("ERROR: %s 根下无 round_*/verify.txt: %s" % (tag, root))
    old_rounds, old_skip = load_rounds(args.old, only)
    new_rounds, new_skip = load_rounds(args.new, only)

    common = sorted(set(old_rounds) & set(new_rounds))
    if not common:
        # 无公共轮次（--rounds 过滤后一侧为空，或两边轮次编号不重叠）
        print("ERROR: 无公共轮次可对比（old=%s new=%s）"
              % (sorted(old_rounds), sorted(new_rounds)), file=sys.stderr)
        raise SystemExit(2)
    only_old = sorted(set(old_rounds) - set(new_rounds))
    only_new = sorted(set(new_rounds) - set(old_rounds))

    rounds, changes = [], []
    matrix = collections.Counter()
    matrix_verdict = collections.Counter()
    same = 0
    unmatched_o, unmatched_n = [], []
    remapped = 0
    by_loader = collections.defaultdict(
        lambda: {"slots": 0, "functional": 0, "loaded": 0, "failed": 0,
                 "functional_folded": 0})
    tally_mismatch = []
    for no in common:
        o, n = old_rounds[no], new_rounds[no]
        ot, nt, d = diff_tally(o, n)
        rounds.append({"round": no, "old": ot, "new": nt, "delta": d})
        ch, mx, sm, uo, un, rm = slot_diff(o["rows"], n["rows"], args.fold_loaded)
        remapped += rm
        for c in ch:
            c["round"] = no
        changes.extend(ch)
        matrix.update(mx)
        for k in mx:
            matrix_verdict[k] += sum(1 for c in ch if (c["old_status"], c["new_status"]) == k
                                     and c["verdict_changed"])
        same += sm
        unmatched_o.extend(uo)
        unmatched_n.extend(un)
        for c in ch:
            g = by_loader[c["loader"]]
            g["slots"] += 1
            g["functional"] += (c["new_status"] == "FUNCTIONAL") - (c["old_status"] == "FUNCTIONAL")
            g["loaded"] += (c["new_status"] == "LOADED") - (c["old_status"] == "LOADED")
            g["failed"] += (c["new_status"] == "FAILED") - (c["old_status"] == "FAILED")
            g["functional_folded"] += ((fold(c["new_status"]) == "FUNCTIONAL")
                                        - (fold(c["old_status"]) == "FUNCTIONAL"))
        if o["tally_consistent"] is False or n["tally_consistent"] is False:
            tally_mismatch.append(no)

    # ---- 汇总 ----
    keys = ("functional", "loaded", "failed", "total")

    def agg(side):
        return {k: sum(r[side][k] for r in rounds) for k in keys}

    a_old, a_new = agg("old"), agg("new")
    n = len(rounds)

    def avg(t):
        return {k: int(round(t[k] / float(n))) for k in keys}

    # 折叠口径（LOADED -> FUNCTIONAL；用于跨判据同口径对比）
    f_old = dict(a_old, functional=a_old["functional"] + a_old["loaded"])
    f_new = dict(a_new, functional=a_new["functional"] + a_new["loaded"])
    slot_pairs = same + len(changes)

    agg_json = {
        "old": a_old, "new": a_new,
        "delta": {k: a_new[k] - a_old[k] for k in keys},
        "old_avg": avg(a_old), "new_avg": avg(a_new),
        "delta_avg": {k: avg(a_new)[k] - avg(a_old)[k] for k in keys},
        "old_folded": f_old, "new_folded": f_new,
        "delta_folded": {"functional": f_new["functional"] - f_old["functional"]},
        "folded_differs": bool(a_old["loaded"] or a_new["loaded"]),
        "slot_pairs": slot_pairs,
    }

    matrix_list = [{
        "from": f, "to": t, "count": cnt,
        "direction": direction_of(f, t),
        "verdict_changed": matrix_verdict[(f, t)],
        "verdict_unchanged": cnt - matrix_verdict[(f, t)],
    } for (f, t), cnt in sorted(
        matrix.items(),
        key=lambda kv: (-STATUS_RANK.get(kv[0][1], 0), STATUS_RANK.get(kv[0][0], 0), -kv[1]))]

    notes = []
    sandbox_old = sum(1 for no in common for r in old_rounds[no]["rows"] if r["status"] == "SANDBOXED")
    sandbox_new = sum(1 for no in common for r in new_rounds[no]["rows"] if r["status"] == "SANDBOXED")
    absent_old = sum(1 for no in common for r in old_rounds[no]["rows"] if r["status"] == "ABSENT")
    absent_new = sum(1 for no in common for r in new_rounds[no]["rows"] if r["status"] == "ABSENT")
    if sandbox_old or sandbox_new:
        notes.append("SANDBOXED 槽位: old=%d new=%d（verify_round.py L462 将其计入 tally "
                     "FUNCTIONAL 桶，故逐槽 FUNCTIONAL 行数可小于 tally 值）"
                     % (sandbox_old, sandbox_new))
    if absent_old or absent_new:
        notes.append("ABSENT 槽位: old=%d new=%d（不计入 F/L/FAILED 任一桶，但占 TOTAL）"
                     % (absent_old, absent_new))
    if tally_mismatch:
        notes.append("tally 与槽位行反推值不一致的轮次: %s（以 RE_TALLY 行为准）"
                     % tally_mismatch)
    if only_old:
        notes.append("仅 old 存在的轮次（未参与对比）: %s" % only_old)
    if only_new:
        notes.append("仅 new 存在的轮次（未参与对比）: %s" % only_new)
    if old_skip or new_skip:
        notes.append("解析失败轮次: old=%s new=%s" % (old_skip, new_skip))
    if unmatched_o or unmatched_n:
        notes.append("槽位无法配对: old-only=%d new-only=%d（manifest 变动，按 idx/file 双键匹配）"
                     % (len(unmatched_o), len(unmatched_n)))
    if remapped:
        notes.append("idx 漂移重映射: %d 个槽位按 (file,loader,mc) 重新配对（manifest 插槽/删槽）"
                     % remapped)
    n_fc = sum(1 for c in changes if c.get("file_changed"))
    if n_fc:
        notes.append("%d 个变化槽位的文件名变了（manifest 版本升迁，如 4.1.9 -> 4.1.10）" % n_fc)
    n_vc = sum(1 for c in changes if not c["verdict_changed"])
    if changes and n_vc == len(changes):
        notes.append("全部 %d 处状态变化的 report-verdict 均未变 -> 属判据口径变化，"
                     "非运行时变化（跨判据对比请加 --fold-loaded）" % len(changes))
    elif n_vc:
        notes.append("%d/%d 处状态变化的 report-verdict 未变（判据口径差异），其余 %d 处为运行时变化"
                     % (n_vc, len(changes), len(changes) - n_vc))

    return {
        "old_root": os.path.abspath(args.old),
        "new_root": os.path.abspath(args.new),
        "fold_loaded": bool(args.fold_loaded),
        "rounds": rounds,
        "common": common,
        "only_old": only_old,
        "only_new": only_new,
        "old_rounds": sorted(old_rounds),
        "new_rounds": sorted(new_rounds),
        "aggregate": agg_json,
        "changes": changes,
        "changed_count": len(changes),
        "same_count": same,
        "matrix": matrix_list,
        "by_loader": {k: dict(v) for k, v in by_loader.items()},
        "notes": notes,
    }


def to_json(res):
    """可 JSON 化视图（去掉非序列化对象，保留全部对比数据）。"""
    return res


def main():
    ap = argparse.ArgumentParser(
        description="SA-7.12 FUNCTIONAL 增量对比：两个 results 根逐轮 RE_TALLY 差分 + 逐槽迁移清单")
    ap.add_argument("--old", required=True, help="旧 results 根（如 results_v8_0 或复跑前快照）")
    ap.add_argument("--new", required=True, help="新 results 根（如 results）")
    ap.add_argument("--rounds", default=None, help="只对比这些轮次，逗号分隔，如 1,5,16")
    ap.add_argument("--fold-loaded", action="store_true",
                    help="LOADED 视同 FUNCTIONAL（跨判据同口径；旧判据把 NEXUS_LOADED 直接记 FUNCTIONAL）")
    ap.add_argument("--json", default=None, metavar="PATH", help="结果另存 JSON")
    ap.add_argument("--list-limit", type=int, default=30,
                    help="每个迁移桶最多列多少条模组（0=全部，默认 30）")
    ap.add_argument("--fail-on-regress", action="store_true",
                    help="出现 FUNCTIONAL 流失（逐槽 DOWN 或 tally FUNCTIONAL 下降）时 exit 3")
    args = ap.parse_args()

    res = build(args)
    print(render(res, args))

    if args.json:
        d = os.path.dirname(os.path.abspath(args.json))
        if d and not os.path.isdir(d):
            raise SystemExit("ERROR: --json 目录不存在: %s" % d)
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(to_json(res), f, ensure_ascii=False, indent=2)
        print("\nJSON written: %s" % args.json)

    if args.fail_on_regress:
        lost = [c for c in res["changes"] if c["direction"] == "DOWN"
                and c["old_status"] == "FUNCTIONAL"]
        # 门禁口径与对比口径一致：--fold-loaded 时用折叠后的 FUNCTIONAL 增量
        basis = (res["aggregate"]["delta_folded"]["functional"] if args.fold_loaded
                 else res["aggregate"]["delta"]["functional"])
        if lost or basis < 0:
            print("\nREGRESS: FUNCTIONAL lost in %d slots / tally delta %+d%s"
                  % (len(lost), basis, " (folded)" if args.fold_loaded else ""),
                  file=sys.stderr)
            return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
