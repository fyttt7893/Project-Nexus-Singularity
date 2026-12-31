#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
T3-N 失败家族增量对比器：对比两轮 family_counts.json（旧 vs 新），
量化每家族减少量 + 新增失败清单（mod×host 粒度）。

典型用法（主代理修复继承链后重跑双端）：
  # 重跑前给当前轮打快照：
  python3 scripts/extract_verify_constraints.py --tag r1
  bash scripts/dual_end_test_runner.sh --hosts 1.16.5,1.18.2,1.20.4,1.21.1,24w06a
  # 重跑后对比：
  python3 scripts/family_delta.py --old results/dual_end/family_counts_r1.json \
                                  --new results/dual_end/family_counts.json

输出：
  - 各家族 old→new（Δ 减少量、百分比）
  - 已修复槽位（mod|host 消失的失败）
  - 新增失败槽位（mod|host 新出现的失败，含家族）
  - 家族迁移槽位（同 mod|host 失败家族变化，如 VERIFY_ERROR→NCNFE）
  - VerifyError 约束对行数 / 唯一对数变化
  - --md：markdown 表格（贴 progress 用）；--json PATH：机器可读结果
  - --fail-on-new：出现新增失败时 exit 3（可作门禁）；默认 exit 0

只读两个 family_counts.json；--json/--md 输出路径由参数指定（默认仅打印）。
"""
import argparse
import json
import os
import sys

FAMILY_ORDER = ["VERIFY_ERROR", "NCNFE", "CNFE", "NSME", "NSFE", "ICCE", "ITE", "OTHER"]


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def fmt_delta(old, new):
    d = old - new
    if old == 0:
        pct = "n/a" if d == 0 else "+INF"
    else:
        pct = f"{d * 100.0 / old:+.1f}%"
    return f"{old} -> {new}  Δ={d:+d} ({pct})"


def slot_map(fc):
    return dict(fc.get("slots", {}))


def main():
    ap = argparse.ArgumentParser(description="T3-N 失败家族两轮对比")
    ap.add_argument("--old", required=True, help="旧轮 family_counts.json（修复前）")
    ap.add_argument("--new", required=True, help="新轮 family_counts.json（修复后）")
    ap.add_argument("--json", default=None, help="把结果另存为 JSON")
    ap.add_argument("--md", action="store_true", help="按 markdown 输出")
    ap.add_argument("--fail-on-new", action="store_true",
                    help="存在新增失败时以退出码 3 结束（门禁模式）")
    args = ap.parse_args()

    for p in (args.old, args.new):
        if not os.path.isfile(p):
            print(f"ERROR: 文件不存在: {p}", file=sys.stderr)
            return 1
    old_fc, new_fc = load(args.old), load(args.new)

    out = {"old": {"file": args.old, "generatedAt": old_fc.get("generatedAt")},
           "new": {"file": args.new, "generatedAt": new_fc.get("generatedAt")},
           "families": {}, "totals": {}, "resolved": [], "new_failures": [],
           "migrated": []}

    # ---- 家族级对比 ----
    old_fam = old_fc.get("families", {})
    new_fam = new_fc.get("families", {})
    keys = [k for k in FAMILY_ORDER] + sorted((set(old_fam) | set(new_fam))
                                              - set(FAMILY_ORDER))
    for k in keys:
        o, n = old_fam.get(k, 0), new_fam.get(k, 0)
        if o == 0 and n == 0:
            continue
        out["families"][k] = {"old": o, "new": n, "delta": o - n}
    out["totals"] = {
        "failed_total": {"old": old_fc.get("failed_total", 0),
                         "new": new_fc.get("failed_total", 0)},
        "verify_error_artifacts": {"old": old_fc.get("verify_error_artifacts", 0),
                                  "new": new_fc.get("verify_error_artifacts", 0)},
        "verify_rows": {"old": old_fc.get("verify_rows", 0),
                        "new": new_fc.get("verify_rows", 0)},
        "verify_pairs_unique": {"old": old_fc.get("verify_pairs_unique", 0),
                                "new": new_fc.get("verify_pairs_unique", 0)},
    }

    # ---- 槽位级对比（mod|host）----
    old_slots, new_slots = slot_map(old_fc), slot_map(new_fc)
    for key in sorted(set(old_slots) - set(new_slots)):
        out["resolved"].append({"mod|host": key, "old_family": old_slots[key]})
    for key in sorted(set(new_slots) - set(old_slots)):
        out["new_failures"].append({"mod|host": key, "new_family": new_slots[key]})
    for key in sorted(set(old_slots) & set(new_slots)):
        if old_slots[key] != new_slots[key]:
            out["migrated"].append({"mod|host": key, "old_family": old_slots[key],
                                    "new_family": new_slots[key]})

    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(out, f, ensure_ascii=False, indent=1)

    # ---- 报告 ----
    t = out["totals"]
    if args.md:
        print(f"## 家族增量（旧 {old_fc.get('generatedAt')} → 新 {new_fc.get('generatedAt')}）")
        print()
        print("| 家族 | 旧 | 新 | Δ减少 |")
        print("|---|---|---|---|")
        for k in FAMILY_ORDER:
            if k not in out["families"]:
                continue
            v = out["families"][k]
            print(f"| {k} | {v['old']} | {v['new']} | {v['delta']:+d} |")
        print()
        print(f"- BOTH_FAIL 槽位：{t['failed_total']['old']} → {t['failed_total']['new']}"
              f"（Δ{t['failed_total']['old'] - t['failed_total']['new']:+d}）")
        print(f"- VerifyError（含链内）：{t['verify_error_artifacts']['old']} → "
              f"{t['verify_error_artifacts']['new']}；约束对行：{t['verify_rows']['old']} → "
              f"{t['verify_rows']['new']}；唯一对：{t['verify_pairs_unique']['old']} → "
              f"{t['verify_pairs_unique']['new']}")
        print(f"- 已修复槽位 {len(out['resolved'])} 个；新增失败 {len(out['new_failures'])} 个；"
              f"家族迁移 {len(out['migrated'])} 个")
    else:
        print(f"[T3-N family_delta] 旧={args.old} @ {old_fc.get('generatedAt')}")
        print(f"                     新={args.new} @ {new_fc.get('generatedAt')}")
        print()
        print("[家族对比]")
        for k in FAMILY_ORDER:
            if k not in out["families"]:
                continue
            print(f"  {k:14s} {fmt_delta(out['families'][k]['old'], out['families'][k]['new'])}")
        print()
        print("[总量] " + " | ".join(
            f"{k}: {t[k]['old']}→{t[k]['new']}" for k in
            ("failed_total", "verify_error_artifacts", "verify_rows", "verify_pairs_unique")))

    def list_block(title, items, md):
        if not items:
            return
        print()
        if md:
            print(f"### {title}（{len(items)}）")
            print()
            print("| mod\\|host | 家族 |")
            print("|---|---|")
            for it in items:
                fam = it.get("old_family") or it.get("new_family")
                extra = ""
                if "old_family" in it and "new_family" in it:
                    fam = f"{it['old_family']} → {it['new_family']}"
                print(f"| `{it['mod|host']}` | {fam}{extra} |")
        else:
            print(f"[{title}] {len(items)} 个：")
            for it in items:
                if "new_family" in it and "old_family" in it:
                    print(f"  {it['mod|host']}: {it['old_family']} -> {it['new_family']}")
                else:
                    fam = it.get("old_family", it.get("new_family"))
                    print(f"  {it['mod|host']}: {fam}")

    list_block("新增失败（mod|host）", out["new_failures"], args.md)
    list_block("已修复（mod|host）", out["resolved"], args.md)
    list_block("家族迁移（mod|host）", out["migrated"], args.md)

    if args.json:
        print()
        print(f"[输出] {args.json}")
    print()
    print(f"[结论] 失败 {t['failed_total']['old']} → {t['failed_total']['new']}"
          f"（净 {t['failed_total']['old'] - t['failed_total']['new']:+d}）；"
          f"新增失败 NEW_FAILURES={len(out['new_failures'])}")
    if args.fail_on_new and out["new_failures"]:
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
