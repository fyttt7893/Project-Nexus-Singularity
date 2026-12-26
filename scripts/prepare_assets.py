#!/usr/bin/env python3
"""prepare_assets.py — 一次性预取全部真实数据资产（SHA1 校验）：
  data/version_manifest_v2.json                       Mojang 官方版本清单
  data/version_details/<ver>.json                      版本详情（含各下载的 sha1）
  data/mappings/<ver>_server_mappings.txt              宿主/目标版官方 ProGuard 映射
  data/mappings/fabric_intermediary_<ver>.tiny         FabricMC intermediary（TinyV2）
  data/mappings/mcp_config_<ver>.zip                   Forge MCPConfig joined.tsrg（SRG 链）
"""
import hashlib
import io
import json
import os
import sys
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data")
UA = {"User-Agent": "NexusLoader/3.0 (cross-version chaos test)"}

HOSTS = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]
MOD_VERSIONS = ["1.16.5", "1.19.2", "1.20.1", "1.20.4"]  # forge/neoforge 槽位目标版本
MCP_CONFIG = {
    "1.16.5": "1.16.5-20210115.111550",
    "1.19.2": "1.19.2-20220805.130853",
    "1.20.1": "1.20.1-20230612.114412",
    # 1.20.4 为 mojmap 运行时时代（无 SRG 需要）
}


def get(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()


def sha1(data):
    return hashlib.sha1(data).hexdigest()


def fetch_cached(url, dest, expected_sha1=None):
    if os.path.isfile(dest):
        with open(dest, "rb") as f:
            existing = f.read()
        if expected_sha1 is None or sha1(existing) == expected_sha1:
            return False
        print("  cached sha1 mismatch, refetching: %s" % dest)
    data = get(url)
    if expected_sha1 and sha1(data) != expected_sha1:
        raise RuntimeError("sha1 mismatch on %s" % url)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    with open(dest, "wb") as f:
        f.write(data)
    print("  fetched %s (%d bytes, sha1-OK)" % (os.path.basename(dest), len(data)))
    return True


def main():
    os.makedirs(os.path.join(DATA, "mappings"), exist_ok=True)
    os.makedirs(os.path.join(DATA, "version_details"), exist_ok=True)

    print("== [1/4] Mojang 版本清单")
    fetch_cached("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
                 os.path.join(DATA, "version_manifest_v2.json"))
    with open(os.path.join(DATA, "version_manifest_v2.json")) as f:
        manifest = json.load(f)
    by_id = {v["id"]: v["url"] for v in manifest["versions"]}

    all_versions = sorted(set(HOSTS) | set(MOD_VERSIONS))
    print("== [2/4] 版本详情 + ProGuard 官方映射（%s）" % ", ".join(all_versions))
    for ver in all_versions:
        if ver not in by_id:
            print("  FATAL: %s not in Mojang manifest" % ver)
            sys.exit(2)
        details = os.path.join(DATA, "version_details", ver + ".json")
        if not os.path.isfile(details):
            data = get(by_id[ver])
            with open(details, "wb") as f:
                f.write(data)
            print("  fetched details %s" % ver)
        with open(details) as f:
            d = json.load(f)
        sm = d["downloads"].get("server_mappings")
        if not sm:
            print("  FATAL: no server_mappings for %s" % ver)
            sys.exit(2)
        fetch_cached(sm["url"], os.path.join(DATA, "mappings", "%s_server_mappings.txt" % ver),
                     sm["sha1"])
        if ver in MOD_VERSIONS:
            cm = d["downloads"].get("client_mappings")
            if not cm:
                print("  FATAL: no client_mappings for %s (Forge SRG chain data source)" % ver)
                sys.exit(2)
            fetch_cached(cm["url"], os.path.join(DATA, "mappings", "%s_client_mappings.txt" % ver),
                         cm["sha1"])

    print("== [3/4] FabricMC intermediary（宿主池）")
    for ver in HOSTS:
        url = "https://maven.fabricmc.net/net/fabricmc/intermediary/%s/intermediary-%s-v2.jar" % (ver, ver)
        dest = os.path.join(DATA, "mappings", "fabric_intermediary_%s.tiny" % ver)
        if os.path.isfile(dest):
            continue
        try:
            jar = get(url)
            with zipfile.ZipFile(io.BytesIO(jar)) as z:
                name = [n for n in z.namelist() if n.endswith("mappings/mappings.tiny")]
                if not name:
                    raise RuntimeError("no mappings.tiny inside")
                with open(dest, "wb") as f:
                    f.write(z.read(name[0]))
                print("  fetched intermediary %s (%d bytes)" % (ver, os.path.getsize(dest)))
        except Exception as e:
            # 快照版本可能无 intermediary：如实标注，引擎侧降级为真实诊断路径
            print("  WARN: intermediary unavailable for %s: %s" % (ver, e))

    print("== [4/4] Forge MCPConfig joined.tsrg（SRG 三段链数据源）")
    for ver, full in MCP_CONFIG.items():
        url = "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/%s/mcp_config-%s.zip" % (full, full)
        dest = os.path.join(DATA, "mappings", "mcp_config_%s.zip" % ver)
        try:
            fetch_cached(url, dest)
        except Exception as e:
            print("  WARN: mcp_config unavailable for %s: %s" % (ver, e))

    print("ASSETS READY")


if __name__ == "__main__":
    main()
