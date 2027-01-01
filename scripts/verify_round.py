#!/usr/bin/env python3
"""verify_round.py — 单轮真实证据校验：报告 + 日志 + RCON 三源交叉判定。"""
import csv
import json
import os
import sys

# R2-11：特征日志字面量统一契约（scripts/gate_literals.sh 单一来源）
from gate_literals import (LOADED_SUCCESSFULLY_PREFIX, RCON_ECHO_PREFIX,
                           RCON_UNKNOWN_COMMAND, RCON_UNKNOWN_INCOMPLETE)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except Exception:
        return ""


def main(round_no):
    rnd = "%02d" % round_no
    rdir = os.path.join(ROOT, "results", "round_%d" % round_no)
    slots_path = os.path.join(ROOT, "data", "round_v4_%s.json" % rnd)
    if not os.path.isfile(slots_path):
        slots_path = os.path.join(ROOT, "data", "round_v3_%s.json" % rnd)
    if not os.path.isfile(slots_path):
        print("FATAL: manifest missing for round %s" % rnd)
        return 2
    slots = json.load(open(slots_path))["slots"]
    report = {}
    rp = os.path.join(rdir, "nexus-report.json")
    if os.path.isfile(rp):
        try:
            report = json.load(open(rp))
        except Exception:
            report = {}
    report_by_file = {a.get("file"): a for a in report.get("artifacts", [])}

    log_all = ""
    for name in ("latest.log", "nexus-loader.log", "run.out"):
        log_all += read(os.path.join(rdir, name))
    log_all += read(os.path.join(rdir, "rcon.log"))

    rows = []
    functional = loaded = failed = 0
    for s in slots:
        fname = s["file"]
        art = report_by_file.get(fname, {})
        verdict = art.get("verdict", "ABSENT_FROM_REPORT")
        cmd_ok = False
        if s.get("cmd"):
            # RCON 分发证据（Round 2 修正：vanilla 未知命令在 RCON 响应中的
            # 真实文案是 "Unknown or incomplete command"，且响应为多行）：
            # ">>> cmd" 出现 + 响应无未知命令文案 + 响应非空。
            marker = RCON_ECHO_PREFIX + s["cmd"]
            pos = log_all.find(marker)
            if pos >= 0:
                seg = log_all[pos:pos + 1600]
                body = seg.split("\n", 1)[1].split("-" * 60)[0] if "\n" in seg else ""
                cmd_ok = (RCON_UNKNOWN_INCOMPLETE not in seg
                          and RCON_UNKNOWN_COMMAND not in seg
                          and len(body.strip()) > 0)
        loaded_ok = (LOADED_SUCCESSFULLY_PREFIX + fname) in log_all
        # V9.5：收紧三处假通过——(1) NEXUS_LOADED 必须有 RCON 证据才是 FUNCTIONAL；
        # (2) “Loaded successfully” 日志不再掩盖 FAILED_DIAGNOSED 等崩溃判定（仅当
        # 报告缺失该槽位时才允许日志回退）；(3) drop-in 沙箱通过态保持。
        if verdict == "FUNCTIONAL_VERIFIED" or (verdict == "NEXUS_LOADED" and cmd_ok):
            status = "FUNCTIONAL"
            functional += 1
        elif verdict in ("NEXUS_LOADED", "HOST_DELEGATED"):
            status = "LOADED"
            loaded += 1
        elif verdict == "ABSENT_FROM_REPORT" and loaded_ok:
            status = "LOADED"
            loaded += 1
        elif verdict == "RECOGNIZED_ISOLATED" and fname in (report.get("dropInSandboxed") or []):
            # V9.4：drop-in 舱成功重定向 vanilla 类是真实通过态（旧实现恒判 FAILED）
            status = "SANDBOXED"
            functional += 1
        else:
            status = "FAILED"
            failed += 1
        rows.append((s["idx"], fname, s["loader"], s["mc"], verdict, s.get("cmd") or "",
                     "OK" if cmd_ok else "", status, (s["expect"] or "")[:60]))

    lines = []
    lines.append("%-3s %-44s %-9s %-8s %-22s %-10s %s" %
                 ("#", "file", "loader", "mc", "report-verdict", "cmd", "status"))
    for r in rows:
        lines.append("%-3d %-44s %-9s %-8s %-22s %-10s %s" % (r[0], r[1], r[2], r[3], r[4], (r[5] + (":" + r[6] if r[5] else "")) or "-", r[7]))
    lines.append("")
    lines.append("FUNCTIONAL %d / LOADED %d / FAILED %d / TOTAL %d" % (functional, loaded, failed, len(rows)))
    summary = "\n".join(lines)
    print(summary)
    with open(os.path.join(rdir, "summary.txt"), "w") as f:
        f.write(summary + "\n")
    with open(os.path.join(ROOT, "results", "summary.csv"), "a", newline="") as f:
        w = csv.writer(f)
        for r in rows:
            w.writerow([round_no, r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7]])
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main(int(sys.argv[1])))
