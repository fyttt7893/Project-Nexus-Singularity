#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
fetch_modpack.py — 极限整合包获取器（Modrinth API 驱动，磁盘预算制，SHA1 校验）。

策略（如实约束）：
  - 用户点名整合包优先（RLCraft/ATM9/ATM10/SevTech/Enigmatica/Valhelsia/
    DawnCraft/MedievalMC/BetterMC/Crucial-2/Fabulously-Optimized/Create-Arcane/...）
  - 点名包在 Modrinth 无发布物（CurseForge 独占）时如实记录 unavailable，
    不伪造；以 Modrinth 高下载量重型整合包补位到 16 个
  - 磁盘预算：单包 <= 600MB，总预算 --budget MB（缺省 3500）；另有物理余量守卫
    （下载/装配前检查 modpacks/ 所在文件系统可用空间，不足则拒下并如实记录）
  - 产物：modpacks/<slug>/{pack.jar, index.json, mods/（服务端可装载面）}
  - 校验：包文件 SHA1 对 Modrinth hashes.sha1；mrpack 必须是合法 zip 且含
    modrinth.index.json（或 manifest.json），否则判 invalid-mrpack 并删除产物

用法：python3 scripts/fetch_modpack.py [--budget 3500] [--count 16]
      python3 scripts/fetch_modpack.py --only slug1,slug2 [--budget 1200]
          定向重建（v8.1，SA-3.12）：只重取点名 slug，其余 manifest 条目原样保留；
          优先复现既有条目记录的 file/version_number（同一发布物），Modrinth
          下架/改版时回落最新可发布版本并标注 version_drift=true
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
PACK_CAP_BYTES = 600 * 1024 * 1024   # 单包上限
DISK_HEADROOM_MB = 512              # 物理余量守卫：下载/装配时可用空间不得低于此值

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


def latest_version(slug, prefer=None):
    """取可发布版本。prefer = 既有 manifest 条目（可空）：命中其 file / version_number
    则复现同一发布物（pinned=True）；未命中回落最新版本（pinned=False）。"""
    try:
        versions = get_json("https://api.modrinth.com/v2/project/%s/version" % slug)
    except Exception:
        return None

    def pick(v):
        files = [f for f in v.get("files", []) if f.get("primary")] or v.get("files", [])
        if not files:
            return None
        f = files[0]
        if not f["filename"].endswith((".jar", ".zip", ".mrpack")):
            return None
        return dict(version_number=v["version_number"], filename=f["filename"],
                    url=f["url"], sha1=(f.get("hashes") or {}).get("sha1"),
                    size=f.get("size") or 0,
                    loaders=v.get("loaders", []),
                    game_versions=v.get("game_versions", []), pinned=False)

    versions = versions or []
    if prefer:
        pf, pv = prefer.get("file"), prefer.get("version_number")
        for v in versions:
            names = {f.get("filename") for f in v.get("files", [])}
            hit = (pf and pf in names) or (not pf and pv and v.get("version_number") == pv)
            if hit:
                got = pick(v)
                if got:
                    got["pinned"] = True
                    return got
    for v in versions:
        got = pick(v)
        if got:
            return got
    return None


def free_mb():
    """modpacks/ 所在文件系统可用空间（MB）；取不到视为不受限。"""
    try:
        return shutil.disk_usage(MODPACKS).free / 1048576.0
    except Exception:
        return float("inf")


def validate_archive(path):
    """包文件合法性：zip 结构 + CRC 全量校验；mrpack 另须含 modrinth.index.json
    （或 CurseForge manifest.json）。返回 (ok, detail)。"""
    if not zipfile.is_zipfile(path):
        return False, "not a zip"
    try:
        with zipfile.ZipFile(path) as z:
            bad = z.testzip()
            names = set(z.namelist())
    except Exception as e:
        return False, "zip open failed: %s" % e
    if bad:
        return False, "corrupt member %s" % bad
    if path.endswith(".mrpack"):
        for idx in ("modrinth.index.json", "manifest.json"):
            if idx in names:
                return True, "mrpack zip ok (%s, %d entries)" % (idx, len(names))
        return False, "mrpack missing modrinth.index.json/manifest.json"
    return True, "zip ok (%d entries)" % len(names)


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
            sha = (entry.get("hashes") or {}).get("sha1")
            if os.path.isfile(dest):
                # 幂等：既有 mod 仅在 SHA1 一致时复用；半截/损坏文件重下
                if not sha or sha1_file(dest) == sha:
                    count += 1
                    total += os.path.getsize(dest)
                    continue
                os.remove(dest)
            url = (entry.get("downloads") or [None])[0]
            if not url or not sha:
                continue
            if free_mb() < DISK_HEADROOM_MB:
                raise RuntimeError("disk headroom < %dMB while assembling %s"
                                   % (DISK_HEADROOM_MB, rel))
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


def cached_entry(slug, out_dir):
    """已有产物且完好（index.json + 包文件或 mods/*.jar）→ 返回 index.json 条目，否则 None。
    只剩 index.json（包文件被环境清除）视为缓存失效，须重下。"""
    idx = os.path.join(out_dir, "index.json")
    if not os.path.isfile(idx):
        return None
    try:
        with open(idx) as f:
            e = json.load(f)
    except Exception:
        return None
    if e.get("status") != "downloaded":
        return None
    if e.get("file") and os.path.isfile(os.path.join(out_dir, e["file"])):
        return e
    mods_dir = os.path.join(out_dir, "mods")
    if os.path.isdir(mods_dir) and any(n.endswith(".jar") for n in os.listdir(mods_dir)):
        return e
    return None


def fetch_one(slug, title, prefer, remaining_bytes):
    """取单个整合包 → (manifest 条目, 占用字节数)。条目 status 如实反映结果。"""
    out_dir = os.path.join(MODPACKS, slug)
    p = project(slug)
    if p is None:
        print("UNAVAILABLE-ON-MODRINTH: %-28s %s" % (slug, title))
        return dict(slug=slug, title=title, status="unavailable-on-modrinth"), 0
    v = latest_version(slug, prefer)
    if v is None:
        print("UNAVAILABLE-NO-VERSION: %-28s %s" % (slug, title))
        return dict(slug=slug, title=title, status="no-releasable-version"), 0
    size_mb = v["size"] / (1024.0 * 1024.0)
    if prefer and not v["pinned"]:
        print("VERSION-DRIFT: %-25s %s 记录的 %s 已不在 Modrinth，回落 %s"
              % (slug, title, prefer.get("file") or prefer.get("version_number"), v["filename"]))
    if v["size"] > remaining_bytes:
        print("OVER-BUDGET: %-28s %s %.1fMB (remaining %.1fMB)"
              % (slug, title, size_mb, remaining_bytes / 1048576.0))
        return dict(slug=slug, title=title, status="over-budget", size_mb=round(size_mb, 1)), 0
    if v["size"] > PACK_CAP_BYTES:
        print("OVER-PACK-CAP: %-28s %s %.1fMB" % (slug, title, size_mb))
        return dict(slug=slug, title=title, status="over-pack-cap", size_mb=round(size_mb, 1)), 0
    if v["size"] / 1048576.0 + DISK_HEADROOM_MB > free_mb():
        print("OVER-DISK: %-31s %s %.1fMB (free %.0fMB, headroom %dMB)"
              % (slug, title, size_mb, free_mb(), DISK_HEADROOM_MB))
        return dict(slug=slug, title=title, status="over-disk",
                    size_mb=round(size_mb, 1), free_mb=round(free_mb())), 0
    try:
        os.makedirs(out_dir, exist_ok=True)
        dest = os.path.join(out_dir, v["filename"])
        print("DOWNLOAD: %-28s %-40s %7.1fMB%s"
              % (slug, title, size_mb, " (pinned)" if v["pinned"] else ""))
        download(v["url"], dest + ".part")
        os.replace(dest + ".part", dest)
        real = sha1_file(dest)
        if v["sha1"] and real != v["sha1"]:
            os.remove(dest)
            print("SHA1 MISMATCH: %s (%s != %s)" % (slug, real, v["sha1"]))
            return dict(slug=slug, title=title, status="sha1-mismatch", sha1=real), 0
        if prefer and prefer.get("sha1") and v["pinned"] and real != prefer["sha1"]:
            os.remove(dest)
            print("SHA1 DRIFT: %s 与既有 manifest 记录不符（%s != %s）" % (slug, real, prefer["sha1"]))
            return dict(slug=slug, title=title, status="sha1-drift-vs-manifest", sha1=real), 0
        ok, detail = validate_archive(dest)
        if not ok:
            os.remove(dest)
            print("INVALID-ARCHIVE: %-24s %s %s" % (slug, title, detail))
            return dict(slug=slug, title=title, status="invalid-archive", detail=detail), 0
        if v["filename"].endswith(".mrpack"):
            mods_count, mods_bytes = assemble_mrpack(dest, out_dir)
        else:
            mods_count, mods_bytes = extract_mods(dest, out_dir)
        entry = dict(slug=slug, title=title, status="downloaded",
                     file=v["filename"], sha1=real, size_bytes=v["size"],
                     size_mb=round(size_mb, 1),
                     version_number=v["version_number"],
                     loaders=v["loaders"], game_versions=v["game_versions"][:3],
                     archive_check=detail,
                     mods_extracted=mods_count,
                     mods_mb=round(mods_bytes / (1024.0 * 1024.0), 1))
        if prefer and not v["pinned"]:
            entry["version_drift"] = True
        with open(os.path.join(out_dir, "index.json"), "w") as f:
            json.dump(entry, f, indent=1, ensure_ascii=False)
        print("   -> %s; %d inner mods extracted (%.1fMB)"
              % (detail, mods_count, mods_bytes / 1048576.0))
        return entry, v["size"]
    except Exception as e:
        print("FAILED: %-28s %s" % (slug, e))
        return dict(slug=slug, title=title, status="failed: %s" % e), 0


def entry_bytes(e):
    """manifest 条目对应包文件字节数（优先精确 size_bytes，旧条目回落 size_mb 换算）。"""
    if e.get("size_bytes"):
        return int(e["size_bytes"])
    return int(round(float(e.get("size_mb", 0)) * 1048576.0))


def save_manifest(manifest, budget_mb, used_bytes):
    with open(os.path.join(MODPACKS, "manifest.json"), "w") as f:
        json.dump(dict(generatedAt=__import__("datetime").datetime.now().isoformat(),
                       budget_mb=budget_mb, used_mb=round(used_bytes / 1048576.0, 1),
                       packs=manifest), f, indent=1, ensure_ascii=False)


def rebuild_only(slugs, budget_mb):
    """定向重建（--only）：只重取点名 slug；既有 manifest 中其它条目原样保留，
    目标条目以既有 file/version_number 为锚复现同一发布物。返回 (ok 数, 失败数)。"""
    mf_path = os.path.join(MODPACKS, "manifest.json")
    old = {}
    order = []
    if os.path.isfile(mf_path):
        try:
            with open(mf_path) as f:
                for e in json.load(f).get("packs", []):
                    old[e.get("slug")] = e
                    order.append(e.get("slug"))
        except Exception as e:
            print("WARN: manifest.json 不可解析（%s），按空清单重建" % e)
    budget_bytes = budget_mb * 1024 * 1024
    # 既有 downloaded 条目（非目标）占用计入预算，口径与全量模式一致（仅包文件）
    used_bytes = sum(entry_bytes(e) for s, e in old.items()
                     if s not in slugs and e.get("status") == "downloaded")
    titles = dict(NAMED)
    print("=== NEXUS MODPACK REBUILD (--only %s, budget %dMB, free %.0fMB) ==="
          % (",".join(slugs), budget_mb, free_mb()))
    ok = failed = 0
    for slug in slugs:
        prefer = old.get(slug)
        if prefer and prefer.get("status") != "downloaded":
            prefer = None
        title = (prefer or {}).get("title") or titles.get(slug) or slug
        if prefer is None:
            p = project(slug)
            title = (p or {}).get("title") or title
        cached = cached_entry(slug, os.path.join(MODPACKS, slug))
        if prefer and cached is not None and prefer.get("file") == cached.get("file"):
            print("SKIP (cached): %s — %s" % (slug, cached.get("file")))
            used_bytes += entry_bytes(cached)
            ok += 1
            continue
        entry, nbytes = fetch_one(slug, title, prefer, budget_bytes - used_bytes)
        if slug not in old:
            order.append(slug)
        old[slug] = entry
        used_bytes += nbytes
        if entry.get("status") == "downloaded":
            ok += 1
        else:
            failed += 1
    manifest = [old[s] for s in order if s in old]
    save_manifest(manifest, budget_mb, used_bytes)
    print("=== MODPACK REBUILD: %d ok / %d failed of %d requested (%.1fMB used, %.0fMB free) ==="
          % (ok, failed, len(slugs), used_bytes / 1048576.0, free_mb()))
    return 0 if failed == 0 else 1


def main():
    budget_mb = 3500
    count_target = 16
    args = sys.argv[1:]
    if "--budget" in args:
        budget_mb = int(args[args.index("--budget") + 1])
    if "--count" in args:
        count_target = int(args[args.index("--count") + 1])
    if "--only" in args:
        slugs = [s.strip() for s in args[args.index("--only") + 1].split(",") if s.strip()]
        if not slugs:
            print("ERROR: --only 需要至少一个 slug")
            return 2
        os.makedirs(MODPACKS, exist_ok=True)
        return rebuild_only(slugs, budget_mb)

    os.makedirs(MODPACKS, exist_ok=True)
    manifest = []
    used_bytes = 0
    budget_bytes = budget_mb * 1024 * 1024  # v8 修复：统一字节口径（此前 bytes 与 MB 直接比较）

    print("=== NEXUS MODPACK ACQUISITION (Modrinth, budget %dMB, target %d packs, free %.0fMB) ==="
          % (budget_mb, count_target, free_mb()))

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
        cached = cached_entry(slug, out_dir)
        if cached is not None:
            print("SKIP (cached): %s" % slug)
            manifest.append(cached)
            used_bytes += entry_bytes(cached)
            continue
        entry, nbytes = fetch_one(slug, title, None, budget_bytes - used_bytes)
        manifest.append(entry)
        used_bytes += nbytes

    save_manifest(manifest, budget_mb, used_bytes)
    ok = [m for m in manifest if m.get("status") == "downloaded"]
    print("=== MODPACK ACQUISITION: %d downloaded / %d total candidates (%.1fMB used) ==="
          % (len(ok), len(manifest), used_bytes / 1048576.0))
    return 0


if __name__ == "__main__":
    sys.exit(main())
