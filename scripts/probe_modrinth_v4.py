#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""probe_modrinth_v4.py — 逐一探测 64 槽位池的 (slug, loader, mc) 可用性（真实 API 查询）。"""
import json
import os
import sys
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UA = {"User-Agent": "NexusLoader/4.0 (probe)"}

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fetch_round_v4 import POOL, SCENARIOS  # noqa: E402


def probe(slug, loader, mc):
    q = "?loaders=%s&game_versions=%s" % (
        urllib.parse.quote(json.dumps([loader])), urllib.parse.quote(json.dumps([mc])))
    try:
        req = urllib.request.Request(
            "https://api.modrinth.com/v2/project/%s/version%s" % (slug, q), headers=UA)
        with urllib.request.urlopen(req, timeout=30) as r:
            versions = json.load(r)
        return len(versions)
    except Exception as e:
        return "ERR:%s" % e


def main():
    ok = bad = 0
    for slot in POOL:
        for slug in slot["slugs"]:
            n = probe(slug, slot["loader"], slot["mc"])
            status = "OK(%d)" % n if isinstance(n, int) and n > 0 else str(n)
            print("%-18s %-9s %-7s -> %s" % (slug, slot["loader"], slot["mc"], status))
            if isinstance(n, int) and n > 0:
                ok += 1
            else:
                bad += 1
    print("PROBE DONE: %d available candidates, %d unavailable" % (ok, bad))


if __name__ == "__main__":
    main()
