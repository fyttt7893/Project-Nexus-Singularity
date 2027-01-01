#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
aggregate_v8.py — 16x64 混沌矩阵终态聚合（v8：重型远古模组维度 + 验收门禁维度）。

输入：results/round_N/verify.txt（16 轮）+ results/summary.csv + results/acceptance_v8/
输出：results/master_v8_summary.json + 控制台报告
"""

import csv
import glob
import json
import os
import re
import sys

# R2-11：特征日志字面量统一契约（scripts/gate_literals.sh 单一来源）
import gate_literals as gates

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

# acceptance_v8.sh 的缺省验收宿主版本（仅供聚合展示维度引用，非门禁）
DEFAULT_V8_HOST = "1.21.1"

HEAVY_FILES = {
    "MITE-1.6.4-R196-dropin.jar", "BTWMod4-B0000003-dropin.jar",
    "PortalGun-1.10.2-6.0.1-fix-1.jar", "PortalGun-1.12.2-7.1.0.jar",
    "Morph-1.12.2-7.2.1.jar", "Morph-1.16.5-10.2.1.jar",
    "SRParasites-1.12.2v1.9.21.jar", "slimefun-united-4.10-alpha.jar",
    "create-aeronautics-bundled-1.21.1-1.3.3.jar",
    "TConstruct-1.16.5-3.3.4.335.jar",
}


def main():
    rows = []
    summary_csv = "results/summary.csv"
    if os.path.isfile(summary_csv):
        with open(summary_csv) as f:
            rows = list(csv.DictReader(f))

    per_round = {}
    for n in range(1, 17):
        p = "results/round_%d/verify.txt" % n
        if not os.path.isfile(p):
            continue
        text = open(p, errors="replace").read()
        m = re.search(r"FUNCTIONAL (\d+) / LOADED (\d+) / FAILED (\d+) / TOTAL (\d+)", text)
        if m:
            per_round[n] = dict(functional=int(m.group(1)), loaded=int(m.group(2)),
                                failed=int(m.group(3)), total=int(m.group(4)))
        host = ""
        hp = "results/round_%d/host.txt" % n
        if os.path.isfile(hp):
            host = open(hp).read().strip()
        per_round.setdefault(n, {})["host"] = host

    # 全量唯一组件判定（across rounds）
    by_file = {}
    for r in rows:
        key = (r["round"], r["file"])
        by_file.setdefault(r["file"], []).append(r)

    verdict_count = {}
    for r in rows:
        verdict_count[r["report_verdict"]] = verdict_count.get(r["report_verdict"], 0) + 1

    # 重型远古模组维度（每轮判定）
    heavy_rows = []
    for r in rows:
        if r["file"] in HEAVY_FILES:
            heavy_rows.append(dict(round=int(r["round"]), file=r["file"],
                                   loader=r["loader"], mc=r["mc"],
                                   verdict=r["report_verdict"], status=r["status"]))

    unique_heavy = {}
    for h in heavy_rows:
        unique_heavy.setdefault(h["file"], dict(
            file=h["file"], loader=h["loader"], mc=h["mc"],
            rounds=0, functional=0, failed=0, best="FAILED"))
    for h in heavy_rows:
        u = unique_heavy[h["file"]]
        u["rounds"] += 1
        if h["status"] == "FUNCTIONAL":
            u["functional"] += 1
            if u["best"] != "FUNCTIONAL":
                u["best"] = "FUNCTIONAL"
        else:
            u["failed"] += 1

    # 唯一失败组件排行
    failed_components = {}
    for f, rs in by_file.items():
        fails = sum(1 for r in rs if r["status"] == "FAILED")
        if fails and fails == len(rs):
            failed_components[f] = dict(fails=fails, loader=rs[0]["loader"], mc=rs[0]["mc"])

    # 验收门禁
    acceptance = {}
    for name, path in (("v8_blocking", "results/acceptance_v8"),
                       ("f9_installer", None)):
        if path and os.path.isdir(path):
            acc_log = ""
            for candidate in ("acceptance_run.out",):
                fp = os.path.join(path, candidate)
                if os.path.isfile(fp):
                    acc_log += open(fp, errors="replace").read()
            master = open("results/master_v8.log", errors="replace").read() \
                if os.path.isfile("results/master_v8.log") else ""
            acceptance[name] = {
                "side_detection_confirmed": gates.SIDE_DETECTION in (acc_log + master),
                "base_game_version": (gates.BASE_GAME_VERSION_PREFIX + DEFAULT_V8_HOST)
                                     in (acc_log + master),
                "no_standalone": gates.ENV_STANDALONE not in acc_log,
                "spoof_gateway_e2e": gates.SPOOF_NAME_OK in open("logs/f10_e2e.out", errors="replace").read()
                if os.path.isfile("logs/f10_e2e.out") else False,
            }

    total = len(rows)
    functional = sum(1 for r in rows if r["status"] == "FUNCTIONAL")
    loaded = sum(1 for r in rows if r["status"] == "LOADED")
    failed = sum(1 for r in rows if r["status"] == "FAILED")

    # V9.6 红线 3：负面门禁维度（master_test_runner_v8.sh 摘要行 + failures 记录）
    master_log = ""
    if os.path.isfile("results/master_v8.log"):
        master_log = open("results/master_v8.log", errors="replace").read()
    neg_gate = "UNKNOWN (master_v8.log absent)"
    # R2-11：字面前缀 re.escape（契约字面量），仅状态 token 保留正则交替
    m = re.search(re.escape(gates.NEGATIVE_GATE_LINE_PREFIX)
                  + r"(OK|TRIPPED[^\n]*)", master_log)
    if m:
        neg_gate = m.group(1).strip()
    neg_gate_failures = sum(1 for line in master_log.splitlines()
                            if gates.NEGATIVE_GATE_FATAL in line)

    summary = dict(
        rounds=len(per_round), total_slots=total,
        functional=functional, loaded=loaded, failed=failed,
        verdict_counts=verdict_count,
        negativeGate=neg_gate,
        negativeGateEvents=neg_gate_failures,
        per_round=per_round,
        heavy_ancient=list(unique_heavy.values()),
        unique_all_rounds_failed=failed_components,
        acceptance=acceptance,
    )
    with open("results/master_v8_summary.json", "w") as f:
        json.dump(summary, f, indent=1, ensure_ascii=False)

    print("=== v8 MASTER AGGREGATE ===")
    print("%s%s (events=%d)" % (gates.NEGATIVE_GATE_LINE_PREFIX, neg_gate, neg_gate_failures))
    print("rounds completed: %d / 16" % len(per_round))
    print("slots: total=%d FUNCTIONAL=%d LOADED=%d FAILED=%d" % (total, functional, loaded, failed))
    print("verdict counts: %s" % verdict_count)
    print("--- heavy ancient mods ---")
    for u in sorted(unique_heavy.values(), key=lambda x: x["file"]):
        print("  %-46s %-8s %-8s rounds=%-3d functional=%-3d best=%s"
              % (u["file"][:46], u["loader"], u["mc"], u["rounds"], u["functional"], u["best"]))
    print("--- per round ---")
    for n in sorted(per_round):
        pr = per_round[n]
        print("  round %2d (%s): FUNCTIONAL %s / FAILED %s / TOTAL %s"
              % (n, pr.get("host", "?"), pr.get("functional", "-"),
                 pr.get("failed", "-"), pr.get("total", "-")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
