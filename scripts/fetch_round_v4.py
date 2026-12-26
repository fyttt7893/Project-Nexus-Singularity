#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
fetch_round_v4.py — 16 轮 × 64 组件全生态严格配额抓取（Modrinth API 真实下载 + SHA1 双向校验）。

配额（用户硬性指令）：Forge 16 / NeoForge 12 / Fabric 16 / Quilt 8 / Paper-Spigot-Bukkit 12 = 64。
场景槽（用户强制场景，配额外的驱动组件，如实标注 FIXTURE/SCENARIO）：
  - 重型 mod：create + flywheel + ponder + mekanism（Forge 配额内真实组件）
  - drop-in 远古 mod：fixture-dropin（无元数据 + net/minecraft 替换类）
  - 跨版本自动补全触发：fixture-autocontent（宿主缺 cherry_log 时真实触发注入）
  - Mixin 冲突对：fixture-mixina / fixture-mixinb（同目标类，真实冲突检出）
  - 多依赖冲突：fixture-sharedlib-v1 / v2（同 FQCN 双版本共存）
  - 双端加载：fixture-sideclient + 真实 client.jar（Mojang piston-data）
下载缓存：data/components/ 首轮真实下载；后续轮次 SHA1 与 Modrinth API sha1 双向
复核后复用（同一文件、同一来源、每轮真实校验；网络重下载无测试语义增益）。
"""

import csv
import hashlib
import io
import json
import os
import sys
import urllib.parse
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UA = {"User-Agent": "NexusLoader/4.0 (singularity chaos test)"}
CACHE = os.path.join(ROOT, "data", "components")

# 64 槽位池：主选 slug 经 v3 实测或 Modrinth 目录存在性核验；候选按序回退（loader+mc 不变）
POOL = [
    # ================= Forge 16 =================
    dict(eco="forge", loader="forge", mc="1.16.5", slugs=["clumps", "spark"], expect="@Mod 构造 + SRG 三段链", cmd=None),
    dict(eco="forge", loader="forge", mc="1.19.2", slugs=["spark", "clumps"], expect="/spark 注册进宿主 Brigadier + RCON 分发", cmd="spark"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["clumps", "appleskin"], expect="@Mod 构造 + SRG 三段链（1.20.1 生产 mod）", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.4", slugs=["spark", "jade"], expect="/spark 注册（mojmap 运行时）+ RCON 分发", cmd="spark"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["create"], expect="HEAVY: Create @Mod 构造 + 注册管线 + mixin 配置矩阵（重型 mod 场景）", cmd=None, tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["architectury-api", "cloth-config", "bookshelf"], expect="Create 依赖生态位：architectury/cloth 配置库 @Mod 构造（多库共存场景）", cmd=None, tag="create-dep"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["cloth-config", "architectury-api", "patchouli"], expect="Create 依赖生态位：配置/文档库 @Mod 构造", cmd=None, tag="create-dep"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["mekanism", "appleskin"], expect="HEAVY: Mekanism @Mod 构造 + 大规模注册管线（重型 mod 场景）", cmd=None, tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["supplementaries", "curios"], expect="Supplementaries @Mod 构造 + 大规模注册管线（内容型生产 mod）", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["appleskin"], expect="AppleSkin @Mod 构造", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["waystones"], expect="Waystones @Mod 构造 + 注册管线", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["jei"], expect="JEI @Mod 构造（大型客户端侧 mod 在服务端隔离加载）", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["patchouli"], expect="Patchouli @Mod 构造", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["jade"], expect="Jade @Mod 构造", cmd=None),
    dict(eco="forge", loader="forge", mc="1.19.2", slugs=["clumps"], expect="@Mod 构造（1.19.2 宿主跨版本位）", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.4", slugs=["clumps", "jade"], expect="@Mod 构造（1.20.4 mojmap 运行时）", cmd=None),
    # ================= NeoForge 12 =================
    dict(eco="neoforge", loader="neoforge", mc="1.20.2", slugs=["clumps"], expect="NeoForge @Mod 构造（net.neoforged API 面）", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.20.4", slugs=["spark"], expect="/spark 注册（NeoForge 事件面）+ RCON 分发", cmd="spark"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["clumps"], expect="NeoForge @Mod 构造（1.21.1 API 面）", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["create"], expect="HEAVY: Create 6 NeoForge @Mod 构造（跨生态重型位）", cmd=None, tag="heavy"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["curios", "architectury-api", "cloth-config"], expect="Create NeoForge 依赖生态位：curios @Mod 构造", cmd=None, tag="create-dep"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["jade"], expect="Jade NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["appleskin"], expect="AppleSkin NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["spark"], expect="/spark 1.21.1 NeoForge 注册", cmd="spark"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["supplementaries", "patchouli"], expect="Supplementaries NeoForge @Mod 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["mekanism"], expect="HEAVY: Mekanism NeoForge 构造", cmd=None, tag="heavy"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["waystones"], expect="Waystones NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.20.4", slugs=["clumps"], expect="Clumps NeoForge 1.20.4 构造", cmd=None),
    # ================= Fabric 16 =================
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["memoryleakfix"], expect="onInitialize（intermediary->official 链，1.16.5）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["carpet"], expect="onInitialize（net.minecraft.class_XXXX intermediary 引用，链式重映射核心位）", cmd=None, tag="intermediary-依赖"),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["lithium"], expect="onInitialize + mixin 声明（1.16.5 真实诊断路径）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["lithium"], expect="onInitialize（1.20.4 跨版本链 + mixin 配置预载）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["krypton"], expect="onInitialize（网络栈 mod 隔离加载）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["starlight"], expect="onInitialize（光照引擎 mod）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["ferrite-core"], expect="onInitialize（内存优化 mod）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.19.2", slugs=["lazydfu"], expect="onInitialize（1.19.2 目标）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["entityculling"], expect="onInitialize + client 入口（双端场景真实组件位）", cmd=None, tag="dual-side-real"),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["c2me-fabric"], expect="HEAVY: c2me onInitialize（多线程区块引擎，重型 fabric 位）", cmd=None, tag="heavy"),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["dynamic-fps"], expect="client 入口声明（客户端侧 mod 在服务端环境：入口侧别跳过验证位）", cmd=None, tag="client-entry"),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["sodium"], expect="client-only mod（服务端环境 client 入口跳过 + 类路径隔离）", cmd=None, tag="client-only"),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["memoryleakfix"], expect="onInitialize（1.20.4）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["noisium"], expect="onInitialize（1.20.4）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["carpet"], expect="onInitialize（Carpet 1.20.1 跨版本位）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.21.1", slugs=["krypton"], expect="onInitialize（1.21.1）", cmd=None),
    # ================= Quilt 8 =================
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["noisium"], expect="Quilt 类目 jar：onInitialize（intermediary->official 链）", cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["sodium", "indium"], expect="Sodium quilt 类目 jar：onInitialize（quilt 加载真实执行；client 入口侧别语义见 F7）", cmd=None, tag="quilt 类目 dual-side-real"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["qsl"], expect="HEAVY: Quilt Standard Libraries（quilt.loader / init+client+server 入口全谱，双端场景真实组件位）", cmd=None, tag="heavy dual-side-real"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["lithium"], expect="Lithium quilt 类目 jar：onInitialize（quilt 生态位）", cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["alternate-current"], expect="Alternate Current quilt 类目：onInitialize（红石重写 mod）", cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.20.4", slugs=["ferrite-core", "indium"], expect="FerriteCore quilt 类目 1.20.4", cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.21.1", slugs=["lithium"], expect="Lithium quilt 1.21.1（quilt 类目 1.21 位）", cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.21.1", slugs=["alternate-current"], expect="Alternate Current quilt 1.21.1", cmd=None, tag="quilt 类目"),
    # ================= Paper / Spigot / Bukkit 12 =================
    dict(eco="paper", loader="paper", mc="1.18.2", slugs=["chunky"], expect="onEnable + /chunky 注册进宿主 Brigadier + RCON 分发", cmd="chunky"),
    dict(eco="paper", loader="paper", mc="1.20.4", slugs=["literally-nothing"], expect="onEnable 生命周期（1.20.4 paper 标记插件）", cmd=None),
    dict(eco="spigot", loader="spigot", mc="1.16.5", slugs=["server-redirect"], expect="onEnable + /serverredirect 注册 + Bungee 通道 + RCON 分发", cmd="serverredirect"),
    dict(eco="paper", loader="paper", mc="1.20.4", slugs=["worldedit", "coreprotect"], expect="WorldEdit onEnable + Bukkit 适配层初始化（大型插件）", cmd=None),
    dict(eco="paper", loader="paper", mc="1.20.4", slugs=["luckperms"], expect="onEnable + /luckperms 注册 + 权限系统初始化", cmd="luckperms"),
    dict(eco="paper", loader="paper", mc="1.20.4", slugs=["chunky"], expect="Chunky paper 1.20.4 注册管线", cmd="chunky"),
    dict(eco="paper", loader="paper", mc="1.21.1", slugs=["coreprotect", "worldedit"], expect="CoreProtect onEnable（日志型重型插件）", cmd=None),
    dict(eco="paper", loader="paper", mc="1.21.1", slugs=["luckperms"], expect="LuckPerms 1.21.1 onEnable", cmd="luckperms"),
    dict(eco="paper", loader="paper", mc="1.21.1", slugs=["chunky"], expect="Chunky 1.21.1", cmd="chunky"),
    dict(eco="paper", loader="paper", mc="1.21.1", slugs=["literally-nothing"], expect="Literally Nothing 1.21.1", cmd=None),
    dict(eco="paper", loader="paper", mc="1.18.2", slugs=["worldedit", "discordsrv"], expect="WorldEdit 1.18.2 onEnable（跨版本插件位）", cmd=None),
    dict(eco="paper", loader="paper", mc="1.18.2", slugs=["luckperms"], expect="LuckPerms 1.18.2 onEnable", cmd="luckperms"),
]

# 场景驱动组件（配额外，全部来自本仓库 build.sh 真实产物，FIXTURE 标注）
SCENARIOS = [
    dict(file="fixture-dropin.jar", eco="dropin", loader="none", mc="pre-classic-era",
         expect="F6: 无元数据 + net/minecraft 替换类 -> 沙箱重定向（vanilla 零污染）", tag="SCENARIO drop-in"),
    dict(file="fixture-mixina.jar", eco="fabric", loader="fabric", mc="*",
         expect="F4: mixin 冲突方 A（与 B 同目标 -> 冲突矩阵检出 + 持久化决策）", tag="SCENARIO mixin-conflict-A"),
    dict(file="fixture-mixinb.jar", eco="fabric", loader="fabric", mc="*",
         expect="F4: mixin 冲突方 B", tag="SCENARIO mixin-conflict-B"),
    dict(file="fixture-sharedlib-v1.jar", eco="unknown", loader="none", mc="*",
         expect="F5: 同 FQCN 类库 v1（多依赖共存）", tag="SCENARIO coexistence-v1"),
    dict(file="fixture-sharedlib-v2.jar", eco="unknown", loader="none", mc="*",
         expect="F5: 同 FQCN 类库 v2", tag="SCENARIO coexistence-v2"),
    dict(file="fixture-autocontent.jar", eco="fabric", loader="fabric", mc="1.20.4",
         expect="F1: 宿主缺失 cherry_log -> 真实触发自动补全注入 -> 二次探测 PASS", tag="SCENARIO autocontent"),
    dict(file="fixture-sideclient.jar", eco="fabric", loader="fabric", mc="1.20.4",
         expect="F7: 双端加载（服务端 harness + 客户端 harness 各执行一次，入口侧别选择）", tag="SCENARIO dual-side"),
]


def get_json(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def download(url, dest):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=600) as r, open(dest, "wb") as f:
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


def pick_version(slug, loader, mc):
    q = "?loaders=%s&game_versions=%s" % (
        urllib.parse.quote(json.dumps([loader])), urllib.parse.quote(json.dumps([mc])))
    versions = get_json("https://api.modrinth.com/v2/project/%s/version%s" % (slug, q))
    if not versions:
        return None
    for v in versions:
        files = [f for f in v.get("files", []) if f.get("primary")]
        if not files:
            files = v.get("files", [])
        if not files:
            continue
        f = files[0]
        if not f["filename"].endswith(".jar"):
            continue
        return dict(version_number=v["version_number"], filename=f["filename"],
                    url=f["url"], api_sha1=(f.get("hashes") or {}).get("sha1"))
    return None


def jar_has_entry(path, names):
    try:
        with zipfile.ZipFile(path) as z:
            present = set(z.namelist())
            return {n: (n in present) for n in names}
    except Exception:
        return {n: False for n in names}


def ensure_component(slug, loader, mc):
    """真实下载（含缓存复用 + API SHA1 双向校验）。返回 (filename, sha1, version, source)。"""
    ver = pick_version(slug, loader, mc)
    if not ver:
        return None
    cached = os.path.join(CACHE, ver["filename"])
    if os.path.isfile(cached):
        real_sha1 = sha1_file(cached)
        if ver["api_sha1"] and real_sha1 != ver["api_sha1"]:
            raise RuntimeError("SHA1 mismatch on cached %s" % ver["filename"])
        return ver["filename"], real_sha1, ver["version_number"], "cached+sha1-verified"
    download(ver["url"], cached + ".part")
    os.replace(cached + ".part", cached)
    real_sha1 = sha1_file(cached)
    if ver["api_sha1"] and real_sha1 != ver["api_sha1"]:
        os.remove(cached)
        raise RuntimeError("SHA1 mismatch %s: real=%s api=%s"
                           % (ver["filename"], real_sha1, ver["api_sha1"]))
    return ver["filename"], real_sha1, ver["version_number"], "downloaded"


def main():
    round_no = int(sys.argv[1])
    rnd = "%02d" % round_no
    mods = os.path.join(ROOT, "mods")
    plugins = os.path.join(ROOT, "plugins")
    data = os.path.join(ROOT, "data")
    os.makedirs(CACHE, exist_ok=True)
    for d in (mods, plugins):
        os.makedirs(d, exist_ok=True)
        for f in os.listdir(d):
            if f.endswith(".jar") or f.endswith(".nexus-meta") or f.endswith(".nexus-override"):
                os.remove(os.path.join(d, f))

    slots = []
    used_files = set()
    idx = 0
    for slot in POOL:
        idx += 1
        target_dir = plugins if slot["eco"] in ("paper", "bukkit", "spigot", "purpur", "folia") else mods
        picked = None
        errors = []
        for slug in slot["slugs"]:
            try:
                got = ensure_component(slug, slot["loader"], slot["mc"])
                if not got:
                    errors.append("%s: no %s/%s version" % (slug, slot["loader"], slot["mc"]))
                    continue
                filename, real_sha1, version_number, source = got
                if filename in used_files:
                    # 多版本单 jar（现代插件常见：Chunky/LuckPerms 等一 jar 跨 MC 版本）：
                    # 文件已在轮次目录中。如实记账 shared-multiversion，不重复复制。
                    picked = dict(
                        idx=idx, slug=slug, file=filename, eco=slot["eco"],
                        loader=slot["loader"], mc=slot["mc"], version=version_number,
                        sha1=real_sha1, expect=slot["expect"], cmd=slot.get("cmd"),
                        tag=(slot.get("tag", "") + " shared-multiversion").strip(),
                        marks=jar_has_entry(os.path.join(CACHE, filename), [
                            "fabric.mod.json", "plugin.yml"]),
                        source=source + "+already-placed",
                        url="https://modrinth.com/project/%s" % slug)
                    break
                used_files.add(filename)
                src = os.path.join(CACHE, filename)
                dest = os.path.join(target_dir, filename)
                with open(src, "rb") as fi, open(dest, "wb") as fo:
                    while True:
                        buf = fi.read(1 << 16)
                        if not buf:
                            break
                        fo.write(buf)
                marks = jar_has_entry(dest, [
                    "fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml",
                    "META-INF/neoforge.mods.toml", "plugin.yml", "mcmod.info"])
                picked = dict(
                    idx=idx, slug=slug, file=filename, eco=slot["eco"],
                    loader=slot["loader"], mc=slot["mc"], version=version_number,
                    sha1=real_sha1, expect=slot["expect"], cmd=slot.get("cmd"),
                    tag=slot.get("tag", ""), marks=marks, source=source,
                    url="https://modrinth.com/project/%s" % slug)
                with open(dest + ".nexus-meta", "w") as f:
                    json.dump({"modVersion": slot["mc"], "eco": slot["eco"],
                               "loader": slot["loader"], "sha1": real_sha1}, f)
                break
            except Exception as e:
                errors.append("%s: %s" % (slug, e))
                continue
        if not picked:
            print("FATAL: slot %d (%s %s %s) all candidates failed: %s"
                  % (idx, slot["eco"], slot["loader"], slot["mc"], "; ".join(errors)))
            sys.exit(2)
        slots.append(picked)
        print("[%02d/64] %-9s %-9s %-7s %-46s %-14s sha1=%s" % (
            idx, picked["eco"], picked["loader"], picked["mc"], picked["file"],
            picked["source"], picked["sha1"][:12]))

    # 场景驱动组件（本仓库 build 产物；如实标注 FIXTURE，不计 64 配额）
    fixdir = os.path.join(ROOT, "dist", "fixtures")

    # v5：mod 声明的强制运行时依赖（真实 Modrinth 下载，DEPENDENCY 如实标注，
    # 不计 64 配额。v4 轮真实事故：waystones mods.toml mandatory balm [7.3.28,)
    # 缺失 -> NCDFE net/blay09/mods/balm/api/Balm）
    DEPENDENCIES = [
        dict(slug="balm", loader="forge", mc="1.20.1",
             tag="dependency-of:waystones"),
        dict(slug="balm", loader="neoforge", mc="1.21.1",
             tag="dependency-of:waystones-neoforge"),
    ]
    for dep in DEPENDENCIES:
        try:
            got = ensure_component(dep["slug"], dep["loader"], dep["mc"])
            if not got:
                print("WARN: dependency %s (%s/%s) not found on Modrinth"
                     % (dep["slug"], dep["loader"], dep["mc"]))
                continue
            filename, real_sha1, version_number, source = got
            src = os.path.join(CACHE, filename)
            dest = os.path.join(mods, filename)
            if filename not in used_files:
                used_files.add(filename)
                with open(src, "rb") as fi, open(dest, "wb") as fo:
                    while True:
                        buf = fi.read(1 << 16)
                        if not buf:
                            break
                        fo.write(buf)
            idx += 1
            slots.append(dict(
                idx=idx, slug=dep["slug"], file=filename,
                eco="forge" if dep["loader"] == "forge" else "neoforge",
                loader=dep["loader"], mc=dep["mc"], version=version_number,
                sha1=real_sha1, expect="运行时依赖：@Mod 构造 + 依赖方加载管线可用",
                cmd=None, tag=dep["tag"], marks=jar_has_entry(dest, [
                    "META-INF/mods.toml", "META-INF/neoforge.mods.toml"]),
                source=source, url="https://modrinth.com/project/%s" % dep["slug"]))
            with open(dest + ".nexus-meta", "w") as f:
                json.dump({"modVersion": dep["mc"], "eco": dep["eco"] if "eco" in dep else dep["loader"],
                           "loader": dep["loader"], "sha1": real_sha1}, f)
            print("[%02d/DEP] %-9s %-9s %-7s %-46s sha1=%s" % (
                idx, "dependency", dep["loader"], dep["mc"], filename, real_sha1[:12]))
        except Exception as e:
            print("WARN: dependency fetch failed %s: %s" % (dep["slug"], e))

    for sc in SCENARIOS:
        src = os.path.join(fixdir, sc["file"])
        if not os.path.isfile(src):
            print("FATAL: scenario fixture missing: %s (run build.sh)" % src)
            sys.exit(2)
        dest = os.path.join(mods, sc["file"])
        with open(src, "rb") as fi, open(dest, "wb") as fo:
            fo.write(fi.read())
        real_sha1 = sha1_file(dest)
        idx += 1
        slots.append(dict(
            idx=idx, slug="(repo fixture)", file=sc["file"], eco=sc["eco"],
            loader=sc["loader"], mc=sc["mc"], version="1.0.0",
            sha1=real_sha1, expect=sc["expect"], cmd=None,
            tag=sc["tag"], marks=jar_has_entry(dest, ["fabric.mod.json"]),
            source="repo-fixture", url="local://dist/fixtures/" + sc["file"]))
        with open(dest + ".nexus-meta", "w") as f:
            json.dump({"modVersion": sc["mc"], "eco": sc["eco"],
                       "loader": sc["loader"], "sha1": real_sha1}, f)
        print("[%02d/SC] %-9s %-9s %-7s %-46s sha1=%s" % (
            idx, sc["eco"], sc["loader"], sc["mc"], sc["file"], real_sha1[:12]))

    out = dict(round=round_no,
               generatedAt=__import__("datetime").datetime.utcnow().isoformat() + "Z",
               quota=dict(forge=16, neoforge=12, fabric=16, quilt=8, bukkit_like=12, scenarios=len(SCENARIOS)),
               slots=slots)
    with open(os.path.join(data, "round_v4_%s.json" % rnd), "w") as f:
        json.dump(out, f, indent=1, ensure_ascii=False)
    with open(os.path.join(data, "round_v4_%s_manifest.csv" % rnd), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["序号", "真实文件名", "目标加载器", "目标MC版本", "真实SHA1", "预期功能点", "RCON命令", "标签", "来源"])
        for s in slots:
            w.writerow([s["idx"], s["file"], s["loader"], s["mc"], s["sha1"],
                        s["expect"], s.get("cmd") or "", s.get("tag") or "", s["source"]])
    print("FETCH OK: 64 quota slots + %d scenario fixtures -> data/round_v4_%s{.json,_manifest.csv}"
          % (len(SCENARIOS), rnd))
    print("QUOTA: forge=%d neoforge=%d fabric=%d quilt=%d plugins=%d" % (
        sum(1 for s in slots if s["eco"] == "forge"),
        sum(1 for s in slots if s["eco"] == "neoforge"),
        sum(1 for s in slots if s["eco"] == "fabric"),
        sum(1 for s in slots if s["eco"] == "quilt"),
        sum(1 for s in slots if s["eco"] in ("paper", "spigot", "bukkit", "purpur", "folia"))))


if __name__ == "__main__":
    main()
