#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
fetch_more_components.py — SA-7.15 组件池扩充（Round 7）。

目标：把 data/component_pool 从 66 jar 扩到 100+，优先 Bukkit/Paper 插件
（RCON 行为证据最易达成），再补 Forge/Fabric/NeoForge 1.21.1 模组。

契约：
  1. 全部真实下载自 Modrinth API（网络下载，预算 BUDGET_MB 上限）；
  2. 每个 jar 以 Modrinth API 提供的 sha1 双向校验（下载后重算比对）；
  3. 记录到 data/component_pool/manifest_supp.json（补充段 round7_supp）
     与 manifest_supp.csv；
  4. 不做 git 操作、不启动任何游戏进程。

用法：
  python3 scripts/fetch_more_components.py            # 真实下载
  python3 scripts/fetch_more_components.py --dry-run  # 只探测可用版本
"""

import argparse
import csv
import hashlib
import json
import os
import sys
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
POOL = os.path.join(ROOT, "data", "component_pool")
UA = {"User-Agent": "NexusLoader/8.0 (SA-7.15 component pool expansion)"}
BUDGET_MB = 500

# 插件优先 MC 版本（与双端宿主对齐；命中即选，否则取最新）
PREF_MC_PLUGIN = ["1.21.1", "1.20.4", "1.20.1", "1.18.2", "1.16.5"]
PREF_MC_MOD = ["1.21.1"]

# ---------------------------------------------------------------------------
# 下载计划：(slug, loaders, eco, preferred_mc, note)
# Bukkit/Paper 插件优先（RCON 行为证据友好），后补 1.21.1 模组
# ---------------------------------------------------------------------------
PLAN = [
    # ============ Bukkit / Paper / Spigot 插件 ============
    dict(slug="worldguard", loaders=["paper", "spigot", "bukkit"], eco="paper",
         note="区域保护（已有 7.0.9-dist，本条为 7.0.22 增补）"),
    dict(slug="placeholderapi", loaders=["paper", "spigot", "bukkit"], eco="paper",
         note="占位符 API（池内 placeholder-api 是 Fabric 同名不同项目）"),
    dict(slug="multiverse-signportals", loaders=["paper"], eco="paper",
         note="Multiverse 生态：传送门 signportals"),
    dict(slug="viaversion", loaders=["paper"], eco="paper",
         note="跨版本协议（Bukkit 侧）"),
    dict(slug="viabackwards", loaders=["paper"], eco="paper",
         note="跨版本协议（降级侧）"),
    dict(slug="viarewind", loaders=["paper"], eco="paper",
         note="跨版本协议（1.7 降级侧）"),
    dict(slug="geyser", loaders=["paper", "spigot"], eco="paper",
         note="GeyserMC 基岩版桥（Spigot 端）"),
    dict(slug="floodgate", loaders=["neoforge", "fabric"], eco="neoforge",
         note="floodgate（Modrinth 仅 fabric/neoforge 载体）"),
    dict(slug="skript", loaders=["paper"], eco="paper", note="脚本引擎（命令/RCON 证据强）"),
    dict(slug="skbee", loaders=["paper", "spigot"], eco="paper", note="Skript 扩展"),
    dict(slug="towny", loaders=["paper"], eco="paper", note="城镇经济"),
    dict(slug="discordsrv", loaders=["paper"], eco="paper", note="Discord 桥"),
    dict(slug="skinsrestorer", loaders=["paper"], eco="paper", note="皮肤恢复"),
    dict(slug="fastasyncworldedit", loaders=["paper"], eco="paper", note="FAWE 世界编辑"),
    dict(slug="commandpanels", loaders=["paper"], eco="paper", note="GUI 命令面板"),
    dict(slug="playerpoints", loaders=["paper", "spigot"], eco="paper", note="点数经济"),
    dict(slug="chestshop", loaders=["paper"], eco="paper", note="箱子商店"),
    dict(slug="essentialsx-spawn", loaders=["paper"], eco="paper", note="EssentialsX spawn 模块"),
    dict(slug="essentialsx-protect", loaders=["paper"], eco="paper", note="EssentialsX protect 模块"),
    dict(slug="itemedit", loaders=["paper"], eco="paper", note="物品编辑命令"),
    dict(slug="infernal-mobs", loaders=["paper"], eco="paper", note="精英怪"),
    dict(slug="packetevents", loaders=["paper"], eco="paper", note="协议库（ProtocolLib 替代，"
         "ProtocolLib 不在 Modrinth）"),
    dict(slug="plugmanx", loaders=["paper"], eco="paper", note="插件管理器（RCON 热载证据）"),
    dict(slug="serverutils", loaders=["paper"], eco="paper", note="服务端工具（插件管理）"),
    dict(slug="squaremap", loaders=["paper"], eco="paper", note="网页地图"),
    dict(slug="pl3xmap", loaders=["paper"], eco="paper", note="网页地图"),
    dict(slug="bluemap", loaders=["paper"], eco="paper", note="网页地图"),
    dict(slug="deathmessages", loaders=["paper"], eco="paper", note="死亡消息"),
    dict(slug="dead-chest", loaders=["paper"], eco="paper", note="死亡箱子"),
    dict(slug="mute", loaders=["paper"], eco="paper", note="禁言命令"),
    dict(slug="chatsentinel", loaders=["paper"], eco="paper", note="聊天审查"),
    dict(slug="randomteleport", loaders=["paper", "spigot"], eco="paper", note="随机传送命令"),
    dict(slug="parties", loaders=["paper"], eco="paper", note="组队系统"),
    dict(slug="simpleclans", loaders=["spigot"], eco="spigot", note="公会系统"),
    dict(slug="chunkloader", loaders=["paper"], eco="paper", note="区块加载器（RCON 证据友好）"),

    # ============ Forge / Fabric / NeoForge 1.21.1 模组 ============
    dict(slug="ae2", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="Applied Energistics 2（NeoForge 1.21.1）"),
    dict(slug="quark", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="Quark（NeoForge 1.21.1）"),
    dict(slug="zeta", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="Quark 前置 Zeta"),
    dict(slug="ae2things", loaders=["fabric"], eco="fabric", mc="1.21.1",
         note="AE2 扩展 Things"),
    dict(slug="applied-botanics", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="AE2 扩展 Botanics"),
    dict(slug="applied-energistics-2-wireless-terminals", loaders=["neoforge"], eco="neoforge",
         mc="1.21.1", note="AE2 无线终端"),
    dict(slug="sodium", loaders=["fabric"], eco="fabric", mc="1.21.1", note="渲染优化"),
    dict(slug="modmenu", loaders=["fabric"], eco="fabric", mc="1.21.1", note="模组菜单"),
    dict(slug="emi", loaders=["fabric"], eco="fabric", mc="1.21.1", note="物品管理器"),
    dict(slug="fabric-api", loaders=["fabric"], eco="fabric", mc="1.21.1", note="Fabric 核心 API"),
    dict(slug="architectury-api", loaders=["fabric"], eco="fabric", mc="1.21.1",
         note="架构层 API"),
    dict(slug="cloth-config", loaders=["fabric"], eco="fabric", mc="1.21.1", note="配置库"),
    dict(slug="wthit", loaders=["fabric"], eco="fabric", mc="1.21.1", note="方块提示"),
    dict(slug="terralith", loaders=["neoforge"], eco="neoforge", mc="1.21.1", note="地形生成"),
    dict(slug="modernfix", loaders=["neoforge"], eco="neoforge", mc="1.21.1", note="性能修复"),
    dict(slug="refined-storage", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="数字存储"),
    dict(slug="pipez", loaders=["neoforge"], eco="neoforge", mc="1.21.1", note="管道传输"),
    dict(slug="chipped", loaders=["neoforge"], eco="neoforge", mc="1.21.1", note="方块变体"),
    dict(slug="supplementaries", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="装饰与功能方块"),
    dict(slug="thermal-foundation", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="Thermal 基础"),
    dict(slug="biomes-o-plenty", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="生物群系扩展"),
    dict(slug="yungs-better-mineshafts", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="矿井结构"),

    # ============ 强制依赖补齐（dual_end_plan --dry-run DEP-MISSING 回填）============
    dict(slug="moonlight", loaders=["neoforge"], eco="neoforge", mc="1.21.1",
         note="supplementaries 强制依赖（1.21.1 匹配宿主）"),
    dict(slug="cofh-core", loaders=["forge"], eco="forge", mc="1.20.1",
         note="thermal_foundation 强制依赖（1.20.1）"),
]


def get_json(url, tries=3):
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=40) as r:
                return json.load(r)
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(1.5 * (i + 1))
    raise last


def pick_version(slug, loaders, preferred_mc, max_mb=80):
    """取一个版本：优先 game_versions 命中 preferred_mc 且主文件 <= max_mb。"""
    q = urllib.parse.quote(json.dumps(loaders))
    vs = get_json("https://api.modrinth.com/v2/project/%s/version?loaders=%s" % (slug, q))
    vs = [v for v in vs if v.get("files")]
    if not vs:
        return None
    for mc in preferred_mc:
        for v in vs:
            if mc not in (v.get("game_versions") or []):
                continue
            f = primary_file(v)
            if f and f["size"] <= max_mb * 1e6:
                return v, f, "mc-preferred(%s)" % mc
    v = vs[0]
    f = primary_file(v)
    return (v, f, "newest") if f else None


def primary_file(version):
    files = version.get("files") or []
    return next((f for f in files if f.get("primary")), files[0] if files else None)


def sha1_file(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def download(url, dest, expected_sha1):
    tmp = dest + ".part"
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as f:
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            f.write(chunk)
    real = sha1_file(tmp)
    if expected_sha1 and real != expected_sha1:
        os.remove(tmp)
        raise RuntimeError("SHA1 mismatch: api=%s real=%s" % (expected_sha1, real))
    os.replace(tmp, dest)
    return real


def jar_marks(path):
    try:
        import zipfile
        with zipfile.ZipFile(path) as z:
            names = set(z.namelist())
        return {n: (n in names) for n in (
            "plugin.yml", "paper-plugin.yml", "fabric.mod.json", "quilt.mod.json",
            "META-INF/mods.toml", "META-INF/neoforge.mods.toml", "mcmod.info")}
    except Exception:  # noqa: BLE001
        return {}


def main():
    ap = argparse.ArgumentParser(description="SA-7.15 组件池扩充抓取")
    ap.add_argument("--dry-run", action="store_true", help="只探测版本/大小，不下载")
    ap.add_argument("--budget-mb", type=int, default=BUDGET_MB)
    args = ap.parse_args()
    os.makedirs(POOL, exist_ok=True)

    records, skipped, failed = [], [], []
    spent = 0
    downloaded = 0
    budget = args.budget_mb * 1000000
    for i, item in enumerate(PLAN, 1):
        slug, loaders = item["slug"], item["loaders"]
        pref = [item["mc"]] if item.get("mc") else PREF_MC_PLUGIN
        try:
            picked = pick_version(slug, loaders, pref)
        except Exception as e:  # noqa: BLE001
            failed.append(dict(slug=slug, error=str(e)[:160]))
            print("[%02d/%d] FAIL %-32s %s" % (i, len(PLAN), slug, str(e)[:80]))
            continue
        if not picked:
            failed.append(dict(slug=slug, error="no version for %s" % loaders))
            print("[%02d/%d] NOVER %-31s loaders=%s" % (i, len(PLAN), slug, loaders))
            continue
        v, f, how = picked
        fname = f["filename"]
        api_sha1 = (f.get("hashes") or {}).get("sha1")
        size = f["size"]
        dest = os.path.join(POOL, fname)
        existing = os.path.isfile(dest)
        tag = "%s|%s|%s|%s" % (item["eco"], ",".join(loaders), how, v["version_number"])
        if existing:
            real = sha1_file(dest)
            if api_sha1 and real == api_sha1:
                # 幂等重跑：已入池文件仍写入 entries（manifest 完整性），
                # skipped 仅作计数，避免覆盖丢失上一轮下载记账。
                skipped.append(dict(slug=slug, file=fname, reason="already-present+sha1-ok",
                                    sha1=real))
                records.append(dict(
                    slug=slug, project="https://modrinth.com/project/%s" % slug,
                    file=fname, bytes=size, sha1=real, apiSha1=api_sha1,
                    version=v["version_number"], versionType=v.get("version_type"),
                    loaders=loaders, eco=item["eco"],
                    gameVersions=(v.get("game_versions") or [])[:6],
                    gameVersionTarget=item.get("mc") or "multi",
                    url=f["url"], marks=jar_marks(dest),
                    note=(item.get("note", "") + " [already-present]").strip(),
                    fetchedAt=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())))
                print("[%02d/%d] SKIP %-31s %s (already in pool, sha1 OK)"
                      % (i, len(PLAN), slug, fname))
                continue
            failed.append(dict(slug=slug, file=fname,
                               error="name collision, sha1 differs api=%s real=%s"
                                     % (api_sha1, real)))
            print("[%02d/%d] CONFL %-30s %s (kept existing)" % (i, len(PLAN), slug, fname))
            continue
        if spent + size > budget:
            failed.append(dict(slug=slug, file=fname, error="budget exceeded"))
            print("[%02d/%d] BUDGET %-29s %s (%.1fMB)" % (i, len(PLAN), slug, fname,
                                                           size / 1e6))
            continue
        if args.dry_run:
            print("[%02d/%d] PLAN %-31s %-46s %8.2fMB sha1=%s gv=%s"
                  % (i, len(PLAN), slug, fname, size / 1e6, (api_sha1 or "?")[:12],
                     ",".join((v.get("game_versions") or [])[:3])))
            continue
        try:
            real = download(f["url"], dest, api_sha1)
        except Exception as e:  # noqa: BLE001
            failed.append(dict(slug=slug, file=fname, error=str(e)[:160]))
            print("[%02d/%d] DLFAIL %-28s %s" % (i, len(PLAN), slug, str(e)[:80]))
            continue
        spent += size
        downloaded += 1
        marks = jar_marks(dest)
        records.append(dict(
            slug=slug, project="https://modrinth.com/project/%s" % slug,
            file=fname, bytes=size, sha1=real, apiSha1=api_sha1,
            version=v["version_number"], versionType=v.get("version_type"),
            loaders=loaders, eco=item["eco"],
            gameVersions=(v.get("game_versions") or [])[:6],
            gameVersionTarget=item.get("mc") or "multi",
            url=f["url"], marks=marks, note=item.get("note", ""),
            fetchedAt=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())))
        print("[%02d/%d] OK %-33s %-46s %8.2fMB sha1=%s"
              % (i, len(PLAN), slug, fname, size / 1e6, real[:12]))

    if args.dry_run:
        print("DRY-RUN: %d planned, %d skipped(existing), %d failed"
              % (len(records) + sum(1 for _ in PLAN) - len(skipped) - len(failed),
                 len(skipped), len(failed)))
        return 0

    manifest = dict(
        segment="round7_supp", agent="SA-7.15",
        generatedAt=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        budgetBytes=budget, spentBytes=spent,
        entryCount=len(records), downloadedThisRun=downloaded,
        alreadyPresent=len(skipped), skipped=skipped, failed=failed,
        entries=records)
    with open(os.path.join(POOL, "manifest_supp.json"), "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=1, ensure_ascii=False)
    with open(os.path.join(POOL, "manifest_supp.csv"), "w", newline="",
              encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["slug", "file", "bytes", "sha1", "version", "eco", "loaders",
                    "gameVersions", "url", "note"])
        for r in records:
            w.writerow([r["slug"], r["file"], r["bytes"], r["sha1"], r["version"],
                        r["eco"], "|".join(r["loaders"]),
                        ",".join(r["gameVersions"]), r["url"], r["note"]])
    print("FETCH OK: %d downloaded this run, %d manifest entries, %.1fMB spent "
          "(budget %dMB), %d already-present, %d failed"
          % (downloaded, len(records), spent / 1e6, args.budget_mb,
             len(skipped), len(failed)))
    print("manifest -> data/component_pool/manifest_supp.{json,csv} (segment=round7_supp)")
    return 0 if records else 2


if __name__ == "__main__":
    sys.exit(main())
