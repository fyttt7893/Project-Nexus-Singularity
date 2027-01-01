#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
aggregate_v8.py — 16x64 混沌矩阵终态聚合（v8：重型远古模组维度 + 验收门禁维度）。

输入：results/round_N/verify.txt（16 轮）+ results/summary.csv + results/acceptance_v8/
输出：results/master_v8_summary.json + 控制台报告

R7-8（SA-7.6）ABSENT×N 分级同步适配：absent 槽 = report_verdict=
ABSENT_FROM_REPORT 且未获日志回退（status=FAILED）或新分级已标 status=ABSENT。
单轮占比 ≥50%（整数式 absent*2>=total，与 verify_round.py 同规则）→ HARNESS-
WIPEOUT 轮：该轮 absent 槽移出失败家族表（failed/唯一失败组件/重型表均
不计，OTHER 家族污染清除）；对历史污染数据（自灭轮逐槽记 FAILED 的旧
summary.csv）按同规则回溯分级。<50% absent 槽保持逐槽 FAILED 语义。

R9-14（SA-9.11）HOST_HANG_ABORT 分级同步适配：no-done 轮（宿主未达 Done，
master 落 host-hang.txt）未探槽 status=HOST_HANG——同构移出失败家族表/active
组件面/重型表（宿主级整轮事件 ≠ 组件失败），不计 failed；探相已入账 F/L/X
槽照旧。host_hang_rounds 从 verify.txt 的 HOST_HANG_ABORT 标记行识别（与
HARNESS-WIPEOUT 轮判定同构）。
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
        # R7-8：absent 单列（X absent / N total）+ HARNESS-WIPEOUT 轮标记
        ma = re.search(r"ABSENT (\d+) / (\d+) total", text)
        if ma:
            per_round.setdefault(n, {})["absent"] = int(ma.group(1))
            per_round[n]["absent_from_text"] = True
        if "HARNESS-WIPEOUT" in text:
            per_round.setdefault(n, {})["wipeout"] = True
        # R9-14：host-hang 单列（X host_hang / N total）+ HOST_HANG_ABORT 轮标记
        mh = re.search(r"HOST_HANG (\d+) / (\d+) total", text)
        if mh:
            per_round.setdefault(n, {})["host_hang"] = int(mh.group(1))
        if "HOST_HANG_ABORT" in text:
            per_round.setdefault(n, {})["host_hang_round"] = True
        host = ""
        hp = "results/round_%d/host.txt" % n
        if os.path.isfile(hp):
            host = open(hp).read().strip()
        per_round.setdefault(n, {})["host"] = host

    # R7-8（SA-7.6）：absent 分级记账（与 verify_round.py 同规则；CSV 为准）。
    # 历史污染数据（自灭轮 status=FAILED）按轮占比回溯升级 HARNESS-WIPEOUT。
    total_by_round = {}
    absent_raw = {}
    for r in rows:
        total_by_round[r["round"]] = total_by_round.get(r["round"], 0) + 1
        if (r["report_verdict"] == "ABSENT_FROM_REPORT"
                and r["status"] in ("FAILED", "ABSENT")):
            absent_raw[r["round"]] = absent_raw.get(r["round"], 0) + 1
    wipeout_rounds = {n for n, a in absent_raw.items()
                      if total_by_round.get(n)
                      and a * 2 >= total_by_round[n]}

    def _absent(r):
        """R7-8：该 CSV 行是否为 absent 槽（不入失败家族表）。"""
        if r["report_verdict"] != "ABSENT_FROM_REPORT":
            return False
        if r["status"] == "ABSENT":        # 新分级数据（verify_round R7-8 已升级）
            return True
        return r["status"] == "FAILED" and r["round"] in wipeout_rounds  # 历史回溯

    # R9-14（SA-9.11）：no-done 轮未探槽 status=HOST_HANG（verify_round R9-14 已
    # 升级）——宿主级整轮事件，同构移出失败家族表/active 组件面/重型表 failed
    # 计数。host_hang_rounds 以 verify.txt 的 HOST_HANG_ABORT 标记为准（CSV 无
    # 标记时间戳，历史 host-hang 轮若只有 CSV 可按 status 直接判，勿入 wipeout）。
    host_hang_rounds = {n for n, pr in per_round.items()
                       if pr.get("host_hang_round")}

    def _host_hang(r):
        """R9-14：该 CSV 行是否为 no-done 轮未探槽（不入失败家族表）。"""
        return r["status"] == "HOST_HANG"

    # 旧格式 verify.txt（无 ABSENT 行）的轮次：absent/ wipeout 从 CSV 回填；
    # 历史污染轮（旧 verify_round 逐槽计 FAILED）的 failed 同步降为降级后口径
    for n in range(1, 17):
        if n in per_round:
            from_text = per_round[n].pop("absent_from_text", None)
            per_round[n].setdefault("absent", absent_raw.get(str(n), 0))
            per_round[n]["wipeout"] = bool(per_round[n].get("wipeout")
                                            or str(n) in wipeout_rounds)
            if str(n) in wipeout_rounds and not from_text:
                per_round[n]["failed"] = max(
                    0, per_round[n].get("failed", 0) - absent_raw.get(str(n), 0))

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
            rounds=0, functional=0, failed=0, absent=0, best="FAILED"))
    for h in heavy_rows:
        u = unique_heavy[h["file"]]
        u["rounds"] += 1
        if h["status"] == "FUNCTIONAL":
            u["functional"] += 1
        # R7-8：absent 轮（缺报告，含历史回溯）不计 failed（OTHER 污染清除）
        elif (h["status"] == "ABSENT"
              or (h["verdict"] == "ABSENT_FROM_REPORT"
                  and h["status"] == "FAILED"
                  and str(h["round"]) in wipeout_rounds)):
            u["absent"] += 1
        # R9-14：no-done 轮未探槽不计 failed（宿主级整轮中止 ≠ 组件失败）
        elif h["status"] == "HOST_HANG":
            u.setdefault("host_hang", 0)
            u["host_hang"] += 1
        else:
            u["failed"] += 1
    for u in unique_heavy.values():
        if u["functional"]:
            u["best"] = "FUNCTIONAL"
        elif u["failed"]:
            u["best"] = "FAILED"
        elif u["absent"]:
            u["best"] = "ABSENT"

    # 唯一失败组件排行（R7-8：absent 槽不入家族表——wipeout 轮的自灭不等于组件失败）
    failed_components = {}
    for f, rs in by_file.items():
        # R9-14：HOST_HANG 槽同 absent 排除（否则 no-done 轮行膨胀 len(active)，
        # 掩盖真全失败组件）
        active = [r for r in rs if not _absent(r) and not _host_hang(r)]
        fails = sum(1 for r in active if r["status"] == "FAILED")
        if fails and fails == len(active):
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
    failed = sum(1 for r in rows if r["status"] == "FAILED" and not _absent(r))
    # R7-8：absent 独立计数（不含被日志回退救回的 LOADED 槽）
    absent = sum(1 for r in rows if _absent(r))
    # R9-14：host-hang 独立计数（no-done 轮未探槽）
    host_hang = sum(1 for r in rows if _host_hang(r))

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
        absent_slots=absent,
        host_hang_slots=host_hang,
        harness_wipeout_rounds=sorted(int(n) for n in wipeout_rounds),
        host_hang_rounds=sorted(host_hang_rounds),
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
    print("slots: total=%d FUNCTIONAL=%d LOADED=%d FAILED=%d ABSENT=%d HOST_HANG=%d"
          % (total, functional, loaded, failed, absent, host_hang))
    if host_hang_rounds:
        print("HOST_HANG_ABORT rounds (no-done 整轮中止，独立计数不入失败家族表): %s"
              % ",".join(str(n) for n in sorted(host_hang_rounds)))
    if wipeout_rounds:
        print("HARNESS-WIPEOUT rounds (absent ≥50%%，独立计数不入失败家族表): %s"
              % ",".join(str(n) for n in sorted(int(x) for x in wipeout_rounds)))
    print("verdict counts: %s" % verdict_count)
    print("--- heavy ancient mods ---")
    for u in sorted(unique_heavy.values(), key=lambda x: x["file"]):
        print("  %-46s %-8s %-8s rounds=%-3d functional=%-3d%s best=%s"
              % (u["file"][:46], u["loader"], u["mc"], u["rounds"], u["functional"],
                 (" absent=%-3d" % u["absent"]) if u["absent"] else "          ",
                 u["best"]))
    print("--- per round ---")
    for n in sorted(per_round):
        pr = per_round[n]
        print("  round %2d (%s): FUNCTIONAL %s / FAILED %s / ABSENT %s%s%s / TOTAL %s"
              % (n, pr.get("host", "?"), pr.get("functional", "-"),
                 pr.get("failed", "-"), pr.get("absent", "-"),
                 " [HARNESS-WIPEOUT]" if pr.get("wipeout") else "",
                 " [HOST_HANG_ABORT]" if pr.get("host_hang_round") else "",
                 pr.get("total", "-")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
