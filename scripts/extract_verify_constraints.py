#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
T3-N 运行时证据提取器：从五宿主双端测试报告提取 VerifyError 约束对 + 失败家族计数。

输入（相对 --root，默认仓库根）：
  results/dual_end/work/<host>/nexus-report.json            服务端全量报告（verdict==FAILED_DIAGNOSED 的 artifacts[].diagnostic）
  results/dual_end/work/<host>/client/<slot>/client-harness-report.json   客户端探针报告（--no-client 可关）

输出（写入 --out-dir，默认 results/dual_end/）：
  verify_constraints_all.tsv    value_type<TAB>expected_type<TAB>mod<TAB>host<TAB>site（去重，含表头）
                                site = VerifyError Location 行的 "方法描述符 @bci"
  verify_constraints_all.json   同数据富细节（side/slot/frame/bci/verify 形态/出现次数/原始来源文件）
  family_counts.json            失败家族分类计数（NCNFE/NSME/NSFE/ICCE/ITE/CNFE/VERIFY_ERROR/OTHER）
                                + 按 host / 按 mod 细分 + slots(mod|host→家族) 供 family_delta.py 对比
  verify_constraints_union.tsv  （当 T3-C/T3-D 手工 TSV 存在时）自动 ∪ 手工 的并集去重表，附 source 列

VerifyError 提取形态（HotSpot 验证器 message，diagnostic 中换行被压缩为 ';'）：
  a) "Type 'W' (current frame, stack[N]) is not assignable to 'X'"
     （Bad type on operand stack / Incompatible argument to function / Bad return type 变体共用）
  b) "Type 'W' (current frame, locals[N]) is not assignable to 'X'"（Bad local variable type 变体）
  兜底：无 "(current frame,...)" 修饰的 "Type 'W' is not assignable to 'X'"

用法：
  python3 scripts/extract_verify_constraints.py                     # 全量（含客户端探针）
  python3 scripts/extract_verify_constraints.py --no-client         # 仅 nexus-report.json
  python3 scripts/extract_verify_constraints.py --tag r1             # 额外快照 family_counts_r1.json
  python3 scripts/extract_verify_constraints.py --md                 # 热点表输出 markdown（贴 progress 用）
  python3 scripts/extract_verify_constraints.py --top 20             # 热点约束对条数（默认 20）

只读 work/ 报告；只写 --out-dir；不触碰 src/ tools/。
"""
import argparse
import collections
import datetime
import glob
import json
import os
import re
import sys

# R2-11：特征日志字面量统一契约（scripts/gate_literals.sh 单一来源；
# VerifyError 既是负面门禁字面量，也是本提取器的家族分类键）
import gate_literals as gates

# ---------------------------------------------------------------------------
# 常量与正则
# ---------------------------------------------------------------------------

# 约束对主形态：Type 'W' (current frame, stack[N]|locals[N]) is not assignable to 'X'
RE_PAIR = re.compile(
    r"Type '([^']+)' \(current frame, (stack|locals)\[(\d+)\]\) is not assignable to '([^']+)'")
# 兜底形态（无 frame 修饰，历史 JVM / 摘抄文本）
RE_PAIR_FALLBACK = re.compile(r"Type '([^']+)' is not assignable to '([^']+)'")
# Location 行：<method descriptor> @<bci>: <insn>（诊断串中换行被压成 ';'）
RE_LOCATION = re.compile(r"Location:[;\s]*(\S+?)\s*@\s*(\d+)")
# VerifyError 具体形态（Bad type on operand stack / Bad return type /
# Incompatible argument to function / Bad local variable type ...）
# R2-11：字面量部分走契约 + re.escape（固定字符串语义）
RE_VE_FORM = re.compile(re.escape(gates.VERIFY_ERROR) + r":\s*([^;]+)")
# 诊断因果链分隔符（ForgeKernel 压缩格式用 " <- " 连接 cause）
RE_CHAIN_SEP = re.compile(r"\s*<-\s*")
# NCNFE/CNFE 消息中的缺失类名（斜杠或点分两种形态）
RE_MISSING_SLASH = re.compile(r"(?:NoClassDefFoundError|ClassNotFoundException):\s*([a-zA-Z][\w/$]*(?:/[\w$]+)+)")
RE_MISSING_DOT = re.compile(r"(?:NoClassDefFoundError|ClassNotFoundException):\s*([a-zA-Z][\w.]*(?:\.[A-Z][\w$]*)+)")
# 链段首异常类名
RE_EXN = re.compile(r"([a-zA-Z][a-zA-Z0-9_$.]*\.(?:[A-Z][A-Za-z0-9_$]*(?:Error|Exception)))")

FAMILY_MAP = {
    gates.VERIFY_ERROR: "VERIFY_ERROR",
    "NoClassDefFoundError": "NCNFE",
    "ClassNotFoundException": "CNFE",
    "NoSuchMethodError": "NSME",
    "NoSuchFieldError": "NSFE",
    "IncompatibleClassChangeError": "ICCE",
    "InvocationTargetException": "ITE",
}
FAMILY_ORDER = ["VERIFY_ERROR", "NCNFE", "CNFE", "NSME", "NSFE", "ICCE", "ITE", "OTHER"]

HOSTS_DEFAULT = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]

# 手工 TSV（T3-C=Forge / T3-D=非Forge），存在则并入 union
MANUAL_TSV_FILES = [
    ("manual_forge", "verify_constraints_runtime.tsv"),
    ("manual_nonforge", "verify_constraints_nonforge.tsv"),
]

TSV_HEADER = ["value_type", "expected_type", "mod", "host", "site"]


# ---------------------------------------------------------------------------
# VerifyError 约束对提取
# ---------------------------------------------------------------------------

def extract_pairs(diag):
    """从单条 diagnostic 提取全部约束对。

    返回 list[dict]：value_type/expected_type/frame_kind/frame_index/site/method/bci/form
    site 关联规则：每个约束对向前找最近的 Location 行（多个 Exception Details 块各自配对）。
    """
    if not diag or gates.VERIFY_ERROR not in diag:
        return []
    rows = []
    locations = [(m.start(), m.end(), m.group(1), m.group(2))
                 for m in RE_LOCATION.finditer(diag)]
    forms = [(m.start(), m.group(1).strip()) for m in RE_VE_FORM.finditer(diag)]

    def nearest_location(pos):
        best = None
        for s, e, method, bci in locations:
            if e <= pos:
                best = (method, bci)
            else:
                break
        return best

    def nearest_form(pos):
        best = None
        for s, form in forms:
            if s <= pos:
                best = form
            else:
                break
        return best or gates.VERIFY_ERROR

    for m in RE_PAIR.finditer(diag):
        loc = nearest_location(m.start())
        rows.append({
            "value_type": m.group(1),
            "expected_type": m.group(4),
            "frame_kind": m.group(2),
            "frame_index": int(m.group(3)),
            "method": loc[0] if loc else "",
            "bci": int(loc[1]) if loc else None,
            "site": (loc[0] + " @" + loc[1]) if loc else "",
            "form": nearest_form(m.start()),
            "fallback": False,
        })
    if rows:
        return rows
    # 兜底形态（罕见）：无 "(current frame, ...)"
    covered = {m.span() for m in RE_PAIR.finditer(diag)}
    for m in RE_PAIR_FALLBACK.finditer(diag):
        if any(s <= m.start() < e for s, e in covered):
            continue  # 已被主形态覆盖（兜底正则是主形态的子串）
        loc = nearest_location(m.start())
        rows.append({
            "value_type": m.group(1),
            "expected_type": m.group(2),
            "frame_kind": "",
            "frame_index": None,
            "method": loc[0] if loc else "",
            "bci": int(loc[1]) if loc else None,
            "site": (loc[0] + " @" + loc[1]) if loc else "",
            "form": nearest_form(m.start()),
            "fallback": True,
        })
    return rows


# ---------------------------------------------------------------------------
# 家族分类
# ---------------------------------------------------------------------------

def chain_segments(diag):
    return [s.strip() for s in RE_CHAIN_SEP.split(diag or "") if s.strip()]


def missing_classes(diag):
    """提取 NCNFE/CNFE 消息中的缺失类名（含 ITE 链内根因），统一为点分 FQCN。"""
    if not diag or ("NoClassDefFoundError" not in diag and "ClassNotFoundException" not in diag):
        return []
    out, seen = [], set()
    for m in RE_MISSING_SLASH.finditer(diag):
        name = m.group(1).replace("/", ".")
        if name not in seen:
            seen.add(name)
            out.append(name)
    if out:
        return out
    for m in RE_MISSING_DOT.finditer(diag):
        name = m.group(1)
        if name not in seen:
            seen.add(name)
            out.append(name)
    return out


def classify_family(diag):
    """按诊断因果链分类：family=顶层异常；root_cause=链尾异常（ITE 尤其需要）。

    返回 (family, root_cause_family, top_exn, root_exn)
    """
    segs = chain_segments(diag)

    def exn_of(seg):
        m = RE_EXN.search(seg)
        return m.group(1).split(".")[-1] if m else None

    top = exn_of(segs[0]) if segs else None
    root = exn_of(segs[-1]) if segs else None
    family = FAMILY_MAP.get(top, "OTHER")
    root_family = FAMILY_MAP.get(root, "OTHER" if root else family)
    return family, root_family, top or "?", root or top or "?"


# ---------------------------------------------------------------------------
# 报告扫描
# ---------------------------------------------------------------------------

def scan_server_reports(work_dir):
    """扫描 work/*/nexus-report.json → (hosts, artifacts 统计, 失败明细, 约束对)"""
    reports = sorted(glob.glob(os.path.join(work_dir, "*", "nexus-report.json")))
    if not reports:
        return [], {}, [], []
    hosts, verdict_tally = [], collections.Counter()
    failures, pairs = [], []
    for path in reports:
        host = os.path.basename(os.path.dirname(path))
        hosts.append(host)
        try:
            with open(path, encoding="utf-8") as f:
                report = json.load(f)
        except (OSError, json.JSONDecodeError) as e:
            print(f"WARN: 跳过无法解析的报告 {path}: {e}", file=sys.stderr)
            continue
        for art in report.get("artifacts", []):
            verdict = art.get("verdict", "?")
            verdict_tally[verdict] += 1
            if verdict != "FAILED_DIAGNOSED":
                continue
            diag = art.get("diagnostic") or ""
            family, root_family, top_exn, root_exn = classify_family(diag)
            mod = art.get("file") or art.get("modId") or "?"
            rec = {
                "host": host, "mod": mod, "mod_id": art.get("modId", ""),
                "ecosystem": art.get("ecosystem", ""),
                "family": family, "root_family": root_family,
                "top_exn": top_exn, "root_exn": root_exn,
                "verify_in_chain": gates.VERIFY_ERROR in diag,
                "missing_classes": missing_classes(diag),
                "diagnostic": diag,
            }
            failures.append(rec)
            for p in extract_pairs(diag):
                q = dict(p)
                q.update({"host": host, "mod": mod, "mod_id": art.get("modId", ""),
                          "side": "server", "slot": None, "source": path})
                pairs.append(q)
    return hosts, dict(verdict_tally), failures, pairs


def scan_client_reports(work_dir):
    """扫描 work/*/client/*/client-harness-report.json → 约束对 + 客户端家族计数"""
    paths = sorted(glob.glob(os.path.join(work_dir, "*", "client", "*",
                                          "client-harness-report.json")))
    pairs, fam_counter, detail = [], collections.Counter(), []
    for path in paths:
        parts = path.split(os.sep)
        host, slot = parts[-4], parts[-2]
        try:
            with open(path, encoding="utf-8") as f:
                rep = json.load(f)
        except (OSError, json.JSONDecodeError) as e:
            print(f"WARN: 跳过 {path}: {e}", file=sys.stderr)
            continue
        diag = rep.get("diagnostic") or ""
        for p in extract_pairs(diag):
            q = dict(p)
            q.update({"host": host, "mod": rep.get("mod") or "?",
                      "mod_id": rep.get("modId", ""), "side": "client",
                      "slot": slot, "source": path})
            pairs.append(q)
        if "failed" in diag or "Error" in diag:
            fam, root_fam, top, root = classify_family(diag)
            if top != "?":
                fam_counter[fam] += 1
                detail.append({"host": host, "slot": slot,
                               "mod": rep.get("mod") or "?", "family": fam,
                               "root_family": root_fam, "top_exn": top})
    return pairs, dict(fam_counter), detail


# ---------------------------------------------------------------------------
# TSV / JSON 输出
# ---------------------------------------------------------------------------

def dedup_tsv_rows(pair_rows):
    """按 (value, expected, mod, host, site) 去重；JSON 里保留出现次数与全部来源。"""
    agg = collections.OrderedDict()
    for p in pair_rows:
        key = (p["value_type"], p["expected_type"], p["mod"], p["host"], p["site"])
        if key in agg:
            agg[key]["occurrences"] += 1
            agg[key]["sides"].add(p["side"])
            agg[key]["slots"].append(p["slot"])
            agg[key]["sources"].append(p["source"])
        else:
            agg[key] = {
                "value_type": p["value_type"], "expected_type": p["expected_type"],
                "mod": p["mod"], "host": p["host"], "site": p["site"],
                "occurrences": 1,
                "sides": {p["side"]},
                "slots": [p["slot"]],
                "sources": [p["source"]],
                "mod_id": p.get("mod_id", ""),
                "frame_kind": p["frame_kind"], "frame_index": p["frame_index"],
                "method": p["method"], "bci": p["bci"], "form": p["form"],
                "fallback": p["fallback"],
            }
    rows = list(agg.values())
    for r in rows:
        r["sides"] = sorted(x for x in r["sides"] if x)
        r["slots"] = sorted(x for x in r["slots"] if x)
        r["sources"] = sorted(set(r["sources"]))
    rows.sort(key=lambda r: (r["value_type"], r["expected_type"],
                             r["mod"], r["host"], r["site"]))
    return rows


def write_tsv(path, rows):
    with open(path, "w", encoding="utf-8") as f:
        f.write("\t".join(TSV_HEADER) + "\n")
        for r in rows:
            f.write("\t".join([r["value_type"], r["expected_type"],
                               r["mod"], r["host"], r["site"]]) + "\n")


def write_json(path, obj):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1, sort_keys=False)


# ---------------------------------------------------------------------------
# 手工 TSV（T3-C / T3-D）解析与并集
# ---------------------------------------------------------------------------

def parse_manual_tsv(path):
    """容错解析手工 TSV。已知变体：
      - 表头 value_type/expected_type/mod/host/site[/ecosystem...]（T3-D）
      - 无表头 5 列
      - host 列可为逗号连接的多宿主 → 展开为多行
    返回 list[dict(value_type, expected_type, mod, host, site, ecosystem)]
    """
    rows = []
    try:
        with open(path, encoding="utf-8") as f:
            lines = [ln.rstrip("\n").rstrip("\r") for ln in f if ln.strip()]
    except OSError:
        return rows
    if not lines:
        return rows
    header = None
    if "value_type" in lines[0]:
        header = [c.strip().lower() for c in lines[0].split("\t")]
        lines = lines[1:]
    for ln in lines:
        cols = [c.strip() for c in ln.split("\t")]
        if len(cols) < 3:
            continue
        if header:
            d = dict(zip(header, cols))
            v = d.get("value_type", "")
            e = d.get("expected_type", "")
            mod = d.get("mod", "")
            hosts = d.get("host", "")
            site = d.get("site", "")
            eco = d.get("ecosystem", "")
        else:
            v, e, mod = cols[0], cols[1], cols[2]
            hosts = cols[3] if len(cols) > 3 else "?"
            site = cols[4] if len(cols) > 4 else ""
            eco = ""
        for h in [x.strip() for x in hosts.split(",") if x.strip()]:
            rows.append({"value_type": v, "expected_type": e, "mod": mod,
                         "host": h, "site": site, "ecosystem": eco})
    return rows


def build_union(auto_rows, manual_sets):
    """auto ∪ manual 并集去重。

    - 同 (value,expected,mod,host,site) → 合并 source
    - 手工行 site 为空且能对上自动行的 (value,expected,mod,host) → 归并进该自动行
    - 其余手工行原样保留（site 可为空）
    返回 (union_rows, diff_dict)
    """
    union = []
    by_key = {}
    for r in auto_rows:
        u = dict(value_type=r["value_type"], expected_type=r["expected_type"],
                 mod=r["mod"], host=r["host"], site=r["site"],
                 sources={"auto"})
        union.append(u)
        by_key[(r["value_type"], r["expected_type"], r["mod"], r["host"], r["site"])] = u
    diff = {"auto_rows": len(auto_rows)}
    for src_name, mrows in manual_sets:
        manual_key = (src_name,)
        only_manual = 0
        seen_manual = set()
        for m in mrows:
            key5 = (m["value_type"], m["expected_type"], m["mod"], m["host"], m["site"])
            if key5 in by_key:
                by_key[key5]["sources"].add(src_name)
                continue
            # site 为空 → 归并到同 (v,e,mod,host) 的自动行
            if not m["site"]:
                for u in union:
                    if (u["value_type"], u["expected_type"], u["mod"], u["host"]) == \
                       (m["value_type"], m["expected_type"], m["mod"], m["host"]):
                        u["sources"].add(src_name)
                        break
                else:
                    u = dict(value_type=m["value_type"], expected_type=m["expected_type"],
                             mod=m["mod"], host=m["host"], site=m["site"],
                             sources={src_name})
                    union.append(u)
                    by_key[key5] = u
                    only_manual += 1
                    seen_manual.add(key5)
                continue
            u = dict(value_type=m["value_type"], expected_type=m["expected_type"],
                     mod=m["mod"], host=m["host"], site=m["site"],
                     sources={src_name})
            union.append(u)
            by_key[key5] = u
            only_manual += 1
            seen_manual.add(key5)
        diff[manual_key[0] + "_rows"] = len(mrows)
        diff[manual_key[0] + "_only"] = only_manual
    diff["union_rows"] = len(union)
    auto_keys = {(r["value_type"], r["expected_type"], r["mod"], r["host"], r["site"])
                 for r in auto_rows}
    diff["auto_only"] = 0  # auto 行永远在 union 里
    diff["unique_pairs_auto"] = len({(r["value_type"], r["expected_type"]) for r in auto_rows})
    diff["unique_pairs_union"] = len({(r["value_type"], r["expected_type"]) for r in union})
    union.sort(key=lambda u: (u["value_type"], u["expected_type"], u["mod"], u["host"], u["site"]))
    for u in union:
        u["sources"] = ";".join(sorted(u["sources"]))
    return union, diff


# ---------------------------------------------------------------------------
# 热点聚类
# ---------------------------------------------------------------------------

def hot_pairs(rows, top_n):
    """同 (value_type, expected_type) 跨 mod 聚合。"""
    agg = {}
    for r in rows:
        key = (r["value_type"], r["expected_type"])
        a = agg.setdefault(key, {"rows": 0, "mods": set(), "hosts": set(),
                                "forms": set(), "sites": set()})
        a["rows"] += 1
        a["mods"].add(r["mod"])
        a["hosts"].add(r["host"])
        if r.get("form"):
            a["forms"].add(r["form"])
        if r.get("site"):
            a["sites"].add(r["site"])
    out = []
    for (v, e), a in agg.items():
        out.append({"value_type": v, "expected_type": e, "rows": a["rows"],
                    "mods": sorted(a["mods"]), "n_mods": len(a["mods"]),
                    "hosts": sorted(a["hosts"]), "n_hosts": len(a["hosts"]),
                    "forms": sorted(a["forms"]),
                    "n_sites": len(a["sites"])})
    out.sort(key=lambda x: (-x["rows"], -x["n_mods"], x["value_type"]))
    return out[:top_n], len(out)


# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------

def main():
    ap = argparse.ArgumentParser(
        description="T3-N VerifyError 运行时证据提取器（双端报告 → 约束对 TSV + 家族计数）")
    ap.add_argument("--root", default=".", help="仓库根（默认当前目录）")
    ap.add_argument("--work", default="results/dual_end/work",
                    help="双端 work 目录（默认 results/dual_end/work）")
    ap.add_argument("--out-dir", default="results/dual_end", help="输出目录")
    ap.add_argument("--no-client", action="store_true",
                    help="不扫描 client/*/client-harness-report.json（默认扫描）")
    ap.add_argument("--tag", default=None,
                    help="额外快照后缀：family_counts.json 之外再写 family_counts_<tag>.json")
    ap.add_argument("--top", type=int, default=20, help="热点约束对条数（默认 20）")
    ap.add_argument("--md", action="store_true", help="热点表按 markdown 输出")
    args = ap.parse_args()

    root = os.path.abspath(args.root)
    work_dir = os.path.join(root, args.work) if not os.path.isabs(args.work) else args.work
    out_dir = os.path.join(root, args.out_dir) if not os.path.isabs(args.out_dir) else args.out_dir
    if not os.path.isdir(work_dir):
        print(f"ERROR: work 目录不存在: {work_dir}", file=sys.stderr)
        return 1
    os.makedirs(out_dir, exist_ok=True)
    now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")

    # ---- 服务端报告 ----
    hosts, verdict_tally, failures, server_pairs = scan_server_reports(work_dir)
    if not hosts:
        print(f"ERROR: {work_dir} 下未找到任何 nexus-report.json", file=sys.stderr)
        return 1

    # ---- 客户端探针报告 ----
    client_pairs, client_families, client_detail = ([], {}, [])
    if not args.no_client:
        client_pairs, client_families, client_detail = scan_client_reports(work_dir)

    # ---- 约束对去重 + 输出 ----
    all_pairs = server_pairs + client_pairs
    tsv_rows = dedup_tsv_rows(all_pairs)
    tsv_path = os.path.join(out_dir, "verify_constraints_all.tsv")
    write_tsv(tsv_path, tsv_rows)
    json_doc = {
        "generatedAt": now,
        "generator": "scripts/extract_verify_constraints.py",
        "input": {
            "server_glob": args.work.rstrip("/") + "/*/nexus-report.json",
            "client_glob": (None if args.no_client
                           else args.work.rstrip("/") + "/*/client/*/client-harness-report.json"),
            "hosts": hosts,
        },
        "row_count": len(tsv_rows),
        "pair_count": len({(r["value_type"], r["expected_type"]) for r in tsv_rows}),
        "rows": tsv_rows,
    }
    json_path = os.path.join(out_dir, "verify_constraints_all.json")
    write_json(json_path, json_doc)

    # ---- 家族计数 ----
    fam_counter = collections.Counter()
    fam_by_host = collections.defaultdict(collections.Counter)
    fam_by_mod = collections.defaultdict(collections.Counter)
    ite_root = collections.Counter()
    missing_cls = collections.Counter()
    slots = {}
    verify_anywhere = 0
    for f in failures:
        fam_counter[f["family"]] += 1
        fam_by_host[f["host"]][f["family"]] += 1
        fam_by_mod[f["mod"]][f["family"]] += 1
        slots[f["mod"] + "|" + f["host"]] = f["family"]
        if f["family"] == "ITE":
            ite_root[f["root_family"]] += 1
        if f["verify_in_chain"]:
            verify_anywhere += 1
        for c in f.get("missing_classes") or []:
            missing_cls[c] += 1
    family_counts = {
        "generatedAt": now,
        "generator": "scripts/extract_verify_constraints.py",
        "source_glob": args.work.rstrip("/") + "/*/nexus-report.json",
        "hosts": hosts,
        "artifacts_total": sum(verdict_tally.values()),
        "verdict_tally": dict(sorted(verdict_tally.items())),
        "failed_total": len(failures),
        "families": {k: fam_counter.get(k, 0) for k in FAMILY_ORDER},
        "families_by_host": {h: {k: fam_by_host[h].get(k, 0) for k in FAMILY_ORDER}
                             for h in hosts},
        "families_by_mod": {m: dict(sorted(c.items()))
                            for m, c in sorted(fam_by_mod.items())},
        "slots": slots,
        "ite_root_causes": dict(sorted(ite_root.items())),
        "missing_classes": dict(missing_cls.most_common()),
        "verify_error_artifacts": verify_anywhere,
        "verify_rows": len(tsv_rows),
        "verify_pairs_unique": len({(r["value_type"], r["expected_type"]) for r in tsv_rows}),
        "client": {
            "scanned": not args.no_client,
            "families": {k: client_families.get(k, 0) for k in FAMILY_ORDER},
            "failed_total": sum(client_families.values()),
        },
        "notes": "family=顶层异常；ITE 根因见 ite_root_causes；"
                 "verify_rows/verify_pairs_unique 已含客户端探针（--no-client 可剔除）",
    }
    fc_path = os.path.join(out_dir, "family_counts.json")
    write_json(fc_path, family_counts)
    if args.tag:
        write_json(os.path.join(out_dir, f"family_counts_{args.tag}.json"), family_counts)

    # ---- 手工 TSV 并集 ----
    manual_sets = []
    for src_name, fname in MANUAL_TSV_FILES:
        mpath = os.path.join(out_dir, fname)
        if os.path.isfile(mpath):
            mrows = parse_manual_tsv(mpath)
            if mrows:
                manual_sets.append((src_name, mrows))
    union_diff = None
    if manual_sets:
        union_rows, union_diff = build_union(tsv_rows, manual_sets)
        upath = os.path.join(out_dir, "verify_constraints_union.tsv")
        with open(upath, "w", encoding="utf-8") as f:
            f.write("\t".join(TSV_HEADER + ["source"]) + "\n")
            for u in union_rows:
                f.write("\t".join([u["value_type"], u["expected_type"], u["mod"],
                                   u["host"], u["site"], u["sources"]]) + "\n")

    # ---- 热点表 ----
    hot, total_pairs = hot_pairs(tsv_rows, args.top)

    # ---- 汇总输出 ----
    print(f"[T3-N] 报告扫描：hosts={hosts}")
    print(f"       artifacts={family_counts['artifacts_total']} "
          f"failed={family_counts['failed_total']} "
          f"verdicts={family_counts['verdict_tally']}")
    fam_line = " ".join(f"{k}={family_counts['families'][k]}" for k in FAMILY_ORDER)
    print(f"[家族] {fam_line}")
    if family_counts["ite_root_causes"]:
        print(f"       ITE 根因: {family_counts['ite_root_causes']}")
    print(f"[VerifyError] 链中含 VE 的失败 artifact={verify_anywhere}；"
          f"约束对行={len(tsv_rows)}（服务端 {len(server_pairs)} + 客户端 {len(client_pairs)} 条原始记录），"
          f"去重后唯一 (value→expected) 对={family_counts['verify_pairs_unique']}")
    if not args.no_client:
        cf = family_counts["client"]
        print(f"[客户端] 探针失败 {cf['failed_total']} 条："
              f"{' '.join(f'{k}={v}' for k, v in cf['families'].items() if v)}")
    print(f"[输出] {tsv_path}（{len(tsv_rows)} 行）")
    print(f"[输出] {json_path}")
    print(f"[输出] {fc_path}" + (f" + family_counts_{args.tag}.json" if args.tag else ""))
    if union_diff:
        print(f"[并集] verify_constraints_union.tsv: auto={union_diff['auto_rows']}"
              + "".join(f" {k}={v}" for k, v in union_diff.items()
                        if k.endswith(("_rows", "_only")))
              + f" union={union_diff['union_rows']} "
                f"unique_pairs auto={union_diff['unique_pairs_auto']}"
                f"→union={union_diff['unique_pairs_union']}")
    print(f"[热点] 唯一约束对总数={total_pairs}，Top {len(hot)}：")
    if args.md:
        print()
        print("| # | value_type | expected_type | 行数 | 跨mod | 跨host | 形态 | 涉及mod |")
        print("|---|---|---|---|---|---|---|---|")
        for i, h in enumerate(hot, 1):
            print(f"| {i} | `{h['value_type']}` | `{h['expected_type']}` | {h['rows']} | "
                  f"{h['n_mods']} | {h['n_hosts']} | {';'.join(h['forms'])} | "
                  f"{', '.join(m.replace('|', '/') for m in h['mods'])} |")
    else:
        for i, h in enumerate(hot, 1):
            print(f"  {i:2d}. {h['value_type']} -> {h['expected_type']}"
                  f"  rows={h['rows']} mods={h['n_mods']} hosts={h['n_hosts']}"
                  f" form={';'.join(h['forms'])}")
            print(f"      mods: {', '.join(h['mods'])}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
