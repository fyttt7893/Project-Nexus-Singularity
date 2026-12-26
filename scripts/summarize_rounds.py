#!/usr/bin/env python3
"""汇总 10 轮混沌测试的真实结果（从 data/round_*.json 与 logs/ 提取）→ REPORT.md 数据表。"""
import glob
import json
import os
import re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
rows = []
for path in sorted(glob.glob(os.path.join(ROOT, "data", "round_*.json"))):
    d = json.load(open(path))
    n = d["round"]
    rnd = f"{n:02d}"
    loader_log = os.path.join(ROOT, "logs", f"round_{rnd}_loader.log")
    server_log = os.path.join(ROOT, "logs", f"round_{rnd}_server.log")
    summary = {}
    done = "-"
    host_mods = "-"
    for line in open(loader_log, encoding="utf-8", errors="ignore"):
        m = re.search(r"NEXUS-ROUND-SUMMARY: total=(\d+) host=(\d+) loaded=(\d+) probed=(\d+) recognized=(\d+) timeout=(\d+) unreadable=(\d+)", line)
        if m:
            summary = dict(zip(
                ["total", "host", "loaded", "probed", "recognized", "timeout", "unreadable"],
                [int(x) for x in m.groups()]))
    if os.path.exists(server_log):
        txt = open(server_log, encoding="utf-8", errors="ignore").read()
        m = re.search(r"Done \(([\d.]+)s\)", txt)
        done = m.group(1) + "s" if m else "WINDOW"
        m2 = re.search(r"Loading (\d+) mods", txt)
        host_mods = m2.group(1) if m2 else "?"
    eco_count = {}
    for s in d.get("slots", []):
        eco_count[s["ecosystem"]] = eco_count.get(s["ecosystem"], 0) + 1
    rows.append({
        "round": n,
        "base": d["base_version"],
        "done": done,
        "host_mods": host_mods,
        "ecos": " ".join(f"{k}×{v}" for k, v in sorted(eco_count.items())),
        **{k: summary.get(k, "-") for k in ["total", "host", "loaded", "probed", "recognized", "timeout", "unreadable"]},
    })

header = ("| 轮 | 基准版本 | 服务端 | 宿主原生加载 | 隔离舱 loaded | 探测 | 识别隔离 | 超时 | 不可读 | 生态分布 |")
sep =    ("|---|---|---|---|---|---|---|---|---|---|")
lines = [header, sep]
for r in rows:
    lines.append(f"| {r['round']} | {r['base']} | {r['done']} | {r['host_mods']} | {r['loaded']} | {r['probed']} | {r['recognized']} | {r['timeout']} | {r['unreadable']} | {r['ecos']} |")

print("\n".join(lines))
tot = len(rows)
done_ok = sum(1 for r in rows if not r["done"].endswith("WINDOW") and r["done"] != "-")
print(f"\nrounds={tot} server_done={done_ok}")
json.dump(rows, open(os.path.join(ROOT, "data", "all_rounds_summary.json"), "w"), indent=2)
