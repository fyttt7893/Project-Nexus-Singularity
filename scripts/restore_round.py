#!/usr/bin/env python3
"""把上一轮移入 nexus-quarantine/ 的 jar 按 data/round_NN.json 的记录还原到 mods/ plugins/，
使同一批 16+1 个 jar 在修复后的重启动中位于原生目录、被完整纳入同一轮测试。"""
import json
import os
import shutil
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
round_no = int(sys.argv[1]) if len(sys.argv) > 1 else 1
qdir = os.path.join(ROOT, "nexus-quarantine")
data = json.load(open(os.path.join(ROOT, "data", f"round_{round_no:02d}.json")))

targets = [s["file"] for s in data.get("slots", [])]
infra = [(i.get("file")) for i in data.get("fabric_infra", []) if i.get("file")]
count = 0
for rel in targets + infra:
    if not rel:
        continue
    dest = os.path.join(ROOT, rel)
    src = os.path.join(qdir, os.path.basename(rel))
    if os.path.exists(src) and os.path.abspath(src) != os.path.abspath(dest):
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        shutil.move(src, dest)
        count += 1
        print(f"restored {os.path.basename(rel)} -> {rel}")
    elif os.path.exists(dest):
        print(f"already in place: {rel}")
    else:
        print(f"MISSING: {rel} (neither quarantine nor native dir)")
print(f"restored {count} jars")
