#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
fetch_modpack.py — 极限整合包获取器（Modrinth API 驱动，磁盘预算制，SHA1 校验）。

策略（如实约束）：
  - 用户点名整合包优先（RLCraft/ATM9/ATM10/SevTech/Enigmatica/Valhelsia/
    DawnCraft/MedievalMC/BetterMC/Crucial-2/Fabulously-Optimized/Create-Arcane/...）
  - 点名包在 Modrinth 无发布物（CurseForge 独占）时如实记录 unavailable，
    不伪造；以 Modrinth 高下载量重型整合包补位到 16 个
  - 磁盘预算：单包 <= 600MB，总预算 --budget MB（缺省 3500）
  - 产物：modpacks/<slug>/{pack.jar, index.json, mods/（服务端可装载面）}

用法：python3 scripts/fetch_modpack.py [--budget 3500] [--count 16]
"""

import hashlib
import io
import json
import os
import shutil
import sys
import urllib.parse
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UA = {"User-Agent": "NexusLoader/8.0 (modpack chaos)"}
MODPACKS = os.path.join(ROOT, "modpacks")

# 用户点名整合包（slug 为 Modrinth 标识；CurseForge 独占者如实标记）
NAMED = [
    ("rlcraft", "RLCraft"),
    ("all-the-mods-9", "All the Mods 9"),
    ("all-the-mods-10", "All the Mods 10"),
    ("sevtech-ages", "SevTech: Ages"),
    ("enigmatica6", "Enigmatica 6"),
    ("e6", "Enigmatica 6 (alt slug)"),
    ("valhelsia-volcanic", "Valhelsia: Volcanic"),
    ("dawncraft", "DawnCraft"),
    ("medieval-minecraft", "Medieval MC"),
    ("better-mc-fabric-bmc1", "Better Minecraft BMC1"),
    ("better-mc-fabric-bmc4", "Better Minecraft BMC4"),
    ("crucial-2", "Crucial 2"),
    ("fabulously-optimized", "Fabulously Optimized"),
    ("create-arcane-engineering", "Create: Arcane Engineering"),
    ("create-aeronautics", "Create: Aeronautics (sky)"),
    ("the-pixelmon-modpack", "The Pixelmon Modpack"),
    ("cobblemon-neoforge", "Cobblemon Official"),
    ("the-lost-era", "The Lost Era"),
]


def get_json(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def project(slug):
    try:
        return get_json("https://api.modrinth.com/v2/project/%s" % slug)
    except Exception:
        return None


def latest_version(slug):
    try:
        versions = get_json("https://api.modrinth.com/v2/project/%s/version" % slug)
    except Exception:
        return None
    for v in versions or []:
        files = [f for f in v.get("files", []) if f.get("primary")] or v.get("files", [])
        if not files:
            continue
        f = files[0]
        if not f["filename"].endswith((".jar", ".zip", ".mrpack")):
            continue
        return dict(version_number=v["version_number"], filename=f["filename"],
                    url=f["url"], sha1=(f.get("hashes") or {}).get("sha1"),
                    size=f.get("size") or 0,
                    loaders=v.get("loaders", []),
                    game_versions=v.get("game_versions", []))
    return None


def download(url, dest):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=900) as r, open(dest, "wb") as f:
        while True:
            buf = r.read(1 << 16)
            if not buf:
                break
            f.write(buf)


def sha1_file(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        while True:
            buf = f.read(1 << 16)
            if not buf:
                break
            h.update(buf)
    return h.hexdigest()


def assemble_mrpack(pack_jar, out_dir):
    """mrpack 真实装配：modrinth.index.json 的 files[].path=mods/* ->
    逐条下载（downloads[0]）+ SHA1 校验。"""
    mods_dir = os.path.join(out_dir, "mods")
    os.makedirs(mods_dir, exist_ok=True)
    count = total = 0
    with zipfile.ZipFile(pack_jar) as z:
        idx = json.loads(z.read("modrinth.index.json").decode("utf-8"))
        for entry in idx.get("files", []):
            rel = entry.get("path", "")
            if not rel.startswith("mods/") or not rel.endswith(".jar"):
                continue
            dest = os.path.join(out_dir, rel)
            if os.path.isfile(dest):
                count += 1
                total += os.path.getsize(dest)
                continue
            url = (entry.get("downloads") or [None])[0]
            sha = (entry.get("hashes") or {}).get("sha1")
            if not url or not sha:
                continue
            download(url, dest + ".part")
            os.replace(dest + ".part", dest)
            real = sha1_file(dest)
            if real != sha:
                os.remove(dest)
                raise RuntimeError("mod sha1 mismatch in %s: %s" % (os.path.basename(pack_jar), rel))
            count += 1
            total += os.path.getsize(dest)
    return count, total


def extract_mods(pack_jar, out_dir):
    """提取整合包内可装载面：mrpack 的 overrides/mods + 顶层 mods；
    服务端可执行部分 = 内层 mod jar 清单。"""
    os.makedirs(out_dir, exist_ok=True)
    mods_dir = os.path.join(out_dir, "mods")
    os.makedirs(mods_dir, exist_ok=True)
    count = 0
    total = 0
    with zipfile.ZipFile(pack_jar) as z:
        for n in z.namelist():
            if "/mods/" in n and n.endswith(".jar"):
                rel = n.split("/mods/", 1)[1]
                if not rel or "/" in rel:
                    continue
                data = z.read(n)
                with open(os.path.join(mods_dir, rel), "wb") as f:
                    f.write(data)
                count += 1
                total += len(data)
    return count, total


def main():
    budget_mb = 3500
    count_target = 16
    args = sys.argv[1:]
    if "--budget" in args:
        budget_mb = int(args[args.index("--budget") + 1])
    if "--count" in args:
        count_target = int(args[args.index("--count") + 1])

    os.makedirs(MODPACKS, exist_ok=True)
    manifest = []
    used_bytes = 0
    budget_bytes = budget_mb * 1024 * 1024  # v8 修复：统一字节口径（此前 bytes 与 MB 直接比较）

    print("=== NEXUS MODPACK ACQUISITION (Modrinth, budget %dMB, target %d packs) ==="
          % (budget_mb, count_target))

    # 1) 点名整合包
    candidates = list(NAMED)
    # 2) 补位：重型高下载 Modrinth 整合包
    try:
        heavy = get_json("https://api.modrinth.com/v2/search?facets=%s&limit=20"
                         % urllib.parse.quote('[["project_type:modpack"]]'))
        for h in heavy.get("hits", []):
            candidates.append((h["slug"], h["title"]))
    except Exception as e:
        print("WARN: search fallback failed: %s" % e)

    for slug, title in candidates:
        if len(manifest) >= count_target:
            break
        out_dir = os.path.join(MODPACKS, slug)
        if os.path.isdir(out_dir) and os.path.isfile(os.path.join(out_dir, "index.json")):
            print("SKIP (cached): %s" % slug)
            with open(os.path.join(out_dir, "index.json")) as f:
                manifest.append(json.load(f))
            continue
        p = project(slug)
        if p is None:
            print("UNAVAILABLE-ON-MODRINTH: %-28s %s" % (slug, title))
            manifest.append(dict(slug=slug, title=title, status="unavailable-on-modrinth"))
            continue
        v = latest_version(slug)
        if v is None:
            print("UNAVAILABLE-NO-VERSION: %-28s %s" % (slug, title))
            manifest.append(dict(slug=slug, title=title, status="no-releasable-version"))
            continue
        size_mb = v["size"] / (1024.0 * 1024.0)
        if v["size"] > budget_bytes - used_bytes:
            print("OVER-BUDGET: %-28s %s %.1fMB (remaining %.1fMB)"
                  % (slug, title, size_mb, (budget_bytes - used_bytes) / 1048576.0))
            manifest.append(dict(slug=slug, title=title, status="over-budget",
                                 size_mb=round(size_mb, 1)))
            continue
        if v["size"] > 600 * 1024 * 1024:
            print("OVER-PACK-CAP: %-28s %s %.1fMB" % (slug, title, size_mb))
            manifest.append(dict(slug=slug, title=title, status="over-pack-cap",
                                 size_mb=round(size_mb, 1)))
            continue
        try:
            os.makedirs(out_dir, exist_ok=True)
            dest = os.path.join(out_dir, v["filename"])
            print("DOWNLOAD: %-28s %-40s %7.1fMB" % (slug, title, size_mb))
            download(v["url"], dest + ".part")
            os.replace(dest + ".part", dest)
            real = sha1_file(dest)
            if v["sha1"] and real != v["sha1"]:
                os.remove(dest)
                print("SHA1 MISMATCH: %s" % slug)
                manifest.append(dict(slug=slug, title=title, status="sha1-mismatch"))
                continue
            if v["filename"].endswith(".mrpack"):
                mods_count, mods_bytes = assemble_mrpack(dest, out_dir)
            else:
                mods_count, mods_bytes = extract_mods(dest, out_dir)
            entry = dict(slug=slug, title=title, status="downloaded",
                         file=v["filename"], sha1=real, size_mb=round(size_mb, 1),
                         version_number=v["version_number"],
                         loaders=v["loaders"], game_versions=v["game_versions"][:3],
                         mods_extracted=mods_count,
                         mods_mb=round(mods_bytes / (1024.0 * 1024.0), 1))
            with open(os.path.join(out_dir, "index.json"), "w") as f:
                json.dump(entry, f, indent=1, ensure_ascii=False)
            manifest.append(entry)
            used_bytes += v["size"]
            print("   -> %d inner mods extracted (%.1fMB)" % (mods_count, mods_bytes / 1048576.0))
        except Exception as e:
            print("FAILED: %-28s %s" % (slug, e))
            manifest.append(dict(slug=slug, title=title, status="failed: %s" % e))

    with open(os.path.join(MODPACKS, "manifest.json"), "w") as f:
        json.dump(dict(generatedAt=__import__("datetime").datetime.now().isoformat(),
                       budget_mb=budget_mb, used_mb=round(used_bytes / 1048576.0, 1),
                       packs=manifest), f, indent=1, ensure_ascii=False)
    ok = [m for m in manifest if m.get("status") == "downloaded"]
    print("=== MODPACK ACQUISITION: %d downloaded / %d total candidates (%.1fMB used) ==="
          % (len(ok), len(manifest), used_bytes / 1048576.0))
    return 0


if __name__ == "__main__":
    sys.exit(main())
