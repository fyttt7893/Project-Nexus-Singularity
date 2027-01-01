#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
fetch_round_v8.py — 16 轮 × 64 组件全生态严格配额抓取（v8：重型远古模组入列）。

v8 相对 v4 的变化（其余契约不变，输出仍写 data/round_v4_NN.json 以复用
verify_round.py 的判定链）：
  1. Forge 16 中 7 槽替换为 v8 重型远古模组（本地 heavy_pool 真实文件）：
     MITE-1.6.4-R196（installer zip -> class/ 提取为 drop-in jar）、
     BTWMod4-B0000003（同上）、PortalGun 1.10.2/1.12.2、Morph 1.12.2/1.16.5、
     SRParasites 1.12.2
  2. Paper 槽 1 个替换为 slimefun-united（重型 Bukkit 插件）
  3. 匠魂 TConstruct（Modrinth slug 尝试 + 回退）与 NeoForge Create:
     Aeronautics（同上）纳入配额槽
  4. 本地重型模组与 Modrinth 下载同一 SHA1 记账面（data/components 缓存池）
"""

import csv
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
UA = {"User-Agent": "NexusLoader/8.0 (singularity chaos test)"}
CACHE = os.path.join(ROOT, "data", "components")
HEAVY = os.path.join(ROOT, "data", "heavy_pool")


def local(name):
    return os.path.join(HEAVY, name)


# ---------------------------------------------------------------------------
# 64 槽位池（v8 重型远古模组入列；HEAVY 键 = heavy_pool 本地真实文件）
# ---------------------------------------------------------------------------
POOL = [
    # ================= Forge 16 =================
    dict(eco="forge", loader="forge", mc="1.16.5", slugs=["clumps", "spark"], expect="锚点：@Mod 构造 + SRG 三段链", cmd=None),
    dict(eco="forge", loader="forge", mc="1.19.2", slugs=["spark"], expect="/spark 注册进宿主 Brigadier + RCON 分发", cmd="spark"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["clumps", "appleskin"], expect="@Mod 构造 + SRG 三段链（1.20.1 生产 mod）", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.4", slugs=["spark", "jade"], expect="/spark 注册（mojmap 运行时）+ RCON 分发", cmd="spark"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["create"], expect="HEAVY: Create @Mod 构造 + 注册管线 + mixin 配置矩阵", cmd=None, tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.6.4",
         heavy=dict(src="MITE-1.6.4-R196.zip", dest="MITE-1.6.4-R196-dropin.jar",
                    extract_subdir="class/"),
         expect="HEAVY-远古: MITE R196 1.6.4 installer class/ 提取 -> drop-in 替换类沙箱（obf 短名零污染）", tag="heavy drop-in-ancient"),
    dict(eco="forge", loader="forge", mc="1.5.2",
         heavy=dict(src="BTWMod4-B0000003.zip", dest="BTWMod4-B0000003-dropin.jar",
                    extract_subdir="MINECRAFT_SERVER-JAR/"),
         expect="HEAVY-远古: BTW B0000003 1.5.2 server-jar 补丁类 -> drop-in 替换类沙箱", tag="heavy drop-in-ancient"),
    dict(eco="forge", loader="forge", mc="1.10.2",
         heavy=dict(src="PortalGun-1.10.2-6.0.1-fix-1.jar", dest="PortalGun-1.10.2-6.0.1-fix-1.jar"),
         expect="HEAVY-远古: PortalGun 1.10.2 mcmod.info 时代 forge mod 跨版本加载", tag="heavy ancient-forge"),
    dict(eco="forge", loader="forge", mc="1.12.2",
         heavy=dict(src="PortalGun-1.12.2-7.1.0.jar", dest="PortalGun-1.12.2-7.1.0.jar"),
         expect="HEAVY-远古: PortalGun 1.12.2（ic2 家族依赖面）跨版本加载", tag="heavy ancient-forge"),
    dict(eco="forge", loader="forge", mc="1.12.2",
         heavy=dict(src="Morph-1.12.2-7.2.1.jar", dest="Morph-1.12.2-7.2.1.jar"),
         expect="HEAVY-远古: Morph 1.12.2（iChun 形态系）跨版本加载", tag="heavy ancient-forge"),
    dict(eco="forge", loader="forge", mc="1.16.5",
         heavy=dict(src="Morph-1.16.5-10.2.1.jar", dest="Morph-1.16.5-10.2.1.jar"),
         expect="HEAVY: Morph 1.16.5 生产 mod SRG 三段链", tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.12.2",
         heavy=dict(src="SRParasites-1.12.2v1.9.21.jar", dest="SRParasites-1.12.2v1.9.21.jar"),
         expect="HEAVY-远古: SRParasites 1.12.2（逃逸寄生体，大体积内容 mod）跨版本加载", tag="heavy ancient-forge"),
    dict(eco="forge", loader="forge", mc="1.16.5", slugs=["tinkers-construct", "spark"],
         expect="HEAVY: 匠魂 TConstruct 1.16.5（材料/部件注册管线深度）", tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["mekanism", "appleskin"], expect="HEAVY: Mekanism @Mod 构造 + 大规模注册管线", cmd=None, tag="heavy"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["waystones", "supplementaries"], expect="Waystones @Mod 构造 + 注册管线", cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["jei", "patchouli"], expect="JEI @Mod 构造（大型客户端侧 mod 服务端隔离加载）", cmd=None),
    # ================= NeoForge 12 =================
    dict(eco="neoforge", loader="neoforge", mc="1.20.2", slugs=["clumps"], expect="NeoForge @Mod 构造（net.neoforged API 面）", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.20.4", slugs=["spark"], expect="/spark 注册（NeoForge 事件面）+ RCON 分发", cmd="spark"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["clumps"], expect="NeoForge @Mod 构造（1.21.1 API 面）", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["create"], expect="HEAVY: Create 6 NeoForge @Mod 构造（跨生态重型位）", cmd=None, tag="heavy"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["create-aeronautics", "curios"],
         expect="HEAVY: Create: Aeronautics NeoForge 1.21.1（载具物理超重型附属）", tag="heavy"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["jade", "architectury-api"], expect="Jade NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["appleskin", "cloth-config"], expect="AppleSkin NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["spark"], expect="/spark 1.21.1 NeoForge 注册", cmd="spark"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["supplementaries", "patchouli"], expect="Supplementaries NeoForge @Mod 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["mekanism"], expect="HEAVY: Mekanism NeoForge 构造", cmd=None, tag="heavy"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["waystones"], expect="Waystones NeoForge 构造", cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.20.4", slugs=["clumps"], expect="Clumps NeoForge 1.20.4 构造", cmd=None),
    # ================= Fabric 16 =================
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["memoryleakfix"], expect="onInitialize（intermediary->official 链，1.16.5）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["carpet"], expect="onInitialize（net.minecraft.class_XXXX intermediary 引用，链式重映射核心位）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["lithium"], expect="onInitialize + mixin 声明（1.16.5 真实诊断路径）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["lithium"], expect="onInitialize（1.20.4 跨版本链 + mixin 配置预载）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["krypton"], expect="onInitialize（网络栈 mod 隔离加载）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["starlight"], expect="onInitialize（光照引擎 mod）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["ferrite-core"], expect="onInitialize（内存优化 mod）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.19.2", slugs=["lazydfu"], expect="onInitialize（1.19.2 目标）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["entityculling"], expect="onInitialize + client 入口（双端场景真实组件位）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["c2me-fabric"], expect="HEAVY: c2me onInitialize（多线程区块引擎）", cmd=None, tag="heavy"),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["dynamic-fps"], expect="client 入口声明（客户端侧 mod 服务端环境：入口侧别跳过验证位）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["sodium"], expect="client-only mod（服务端环境 client 入口跳过 + 类路径隔离）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["memoryleakfix"], expect="onInitialize（1.20.4）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["noisium"], expect="onInitialize（1.20.4）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.1", slugs=["carpet"], expect="onInitialize（Carpet 1.20.1 跨版本位）", cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.21.1", slugs=["krypton"], expect="onInitialize（1.21.1）", cmd=None),
    # ================= Quilt 8 =================
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["noisium"], expect="Quilt 类目 jar：onInitialize（intermediary->official 链）", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["sodium", "indium"], expect="Sodium quilt 类目 jar：onInitialize（client 入口侧别语义见 F7）", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["qsl"], expect="HEAVY: Quilt Standard Libraries（全入口谱）", cmd=None, tag="heavy"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["lithium"], expect="Lithium quilt 类目 jar：onInitialize", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["alternate-current"], expect="Alternate Current quilt 类目：onInitialize", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.20.4", slugs=["ferrite-core", "indium"], expect="FerriteCore quilt 类目 1.20.4", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.21.1", slugs=["lithium"], expect="Lithium quilt 1.21.1", cmd=None),
    dict(eco="quilt", loader="quilt", mc="1.21.1", slugs=["alternate-current"], expect="Alternate Current quilt 1.21.1", cmd=None),
    # ================= Paper / Spigot / Bukkit 12 =================
    dict(eco="paper", loader="paper", mc="1.18.2", slugs=["chunky"], expect="onEnable + /chunky 注册进宿主 Brigadier + RCON 分发", cmd="chunky"),
    dict(eco="bukkit", loader="paper", mc="1.20.4",
         heavy=dict(src="slimefun-united-4.10-alpha.jar", dest="slimefun-united-4.10-alpha.jar"),
         expect="HEAVY: 粘液科技 Slimefun United 4.10（重内容 Bukkit 插件）onEnable + 物品注册", tag="heavy"),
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
        files = [f for f in v.get("files", []) if f.get("primary")] or v.get("files", [])
        if not files:
            continue
        f = files[0]
        if not f["filename"].endswith(".jar") or f["filename"].startswith("sources"):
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


def _manifest_fallback(slug, loader, mc):
    """R9-9：Modrinth API 不可达时的离线兜底——从最近一次成功轮次的槽位清单
    （data/round_v4_NN.json）按 (slug, loader, mc) 定位同名槽，取其 filename+sha1
    在 data/components 缓存池内 SHA1 复核后复用（网络瞬断杀整轮的根因修复，
    chaos2 R02 slot38 c2me Network is unreachable 实证）。找不到/校验不过返回
    None（调用方保持原语义：下一个候选 slug 或真实失败）。"""
    data_dir = os.path.join(ROOT, "data")
    best_no = -1
    best_name = None
    try:
        names = os.listdir(data_dir)
    except Exception:
        return None
    for name in names:
        if not (name.startswith("round_v4_") and name.endswith(".json")):
            continue
        digits = name[len("round_v4_"):-len(".json")]
        if not digits.isdigit():
            continue
        if int(digits) > best_no:
            best_no = int(digits)
            best_name = name
    if best_name is None:
        return None
    try:
        with open(os.path.join(data_dir, best_name)) as f:
            manifest = json.load(f)
    except Exception:
        return None
    for slot in manifest.get("slots", []):
        if slot.get("slug") != slug or slot.get("loader") != loader or slot.get("mc") != mc:
            continue
        cached = os.path.join(CACHE, slot["file"])
        if not os.path.isfile(cached):
            continue
        real_sha1 = sha1_file(cached)
        if slot.get("sha1") and real_sha1 == slot["sha1"]:
            return slot["file"], real_sha1, slot.get("version") or "", "cached+offline-manifest"
    return None


def ensure_component(slug, loader, mc):
    """真实下载（含缓存复用 + API SHA1 双向校验）。"""
    try:
        ver = pick_version(slug, loader, mc)
    except Exception as api_unreachable:
        fb = _manifest_fallback(slug, loader, mc)
        if fb:
            print("WARN: Modrinth API unreachable (%s); %s/%s/%s restored from "
                  "offline manifest cache" % (api_unreachable, slug, loader, mc))
            return fb
        raise
    if not ver:
        fb = _manifest_fallback(slug, loader, mc)
        if fb:
            print("WARN: Modrinth API returned no version; %s/%s/%s restored from "
                  "offline manifest cache" % (slug, loader, mc))
            return fb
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
        raise RuntimeError("SHA1 mismatch %s" % ver["filename"])
    return ver["filename"], real_sha1, ver["version_number"], "downloaded"


def ensure_heavy(spec):
    """
    本地重型模组入缓存池（data/components）：
      - 直 jar：SHA1 记账后复制
      - installer zip（extract_subdir）：以标记目录自适应匹配（MITE 的 class/
        埋于 "MITE 1.6.4 Installation Files/1.6.4-MITE/class/" 两层之下，
        BTW 的 MINECRAFT_SERVER-JAR/ 位于顶层——按路径组件定位标记目录，
        其下的 .class 全部提升为 jar 根布局）
    """
    dest_name = spec["dest"]
    cached = os.path.join(CACHE, dest_name)
    src = local(spec["src"])
    if not os.path.isfile(src):
        raise RuntimeError("heavy source missing: %s" % src)
    if os.path.isfile(cached):
        return dest_name, sha1_file(cached), "local-heavy", "heavy-pool+cached"
    subdir = spec.get("extract_subdir")
    if subdir:
        marker = subdir.rstrip("/")
        with zipfile.ZipFile(src) as z:
            extracted = []
            for n in z.namelist():
                parts = n.split("/")
                if marker not in parts:
                    continue
                if not n.endswith(".class"):
                    continue
                stripped = n.split(marker + "/", 1)[1]
                extracted.append((stripped, z.read(n)))
            if not extracted:
                raise RuntimeError("no classes under %s in %s" % (marker, spec["src"]))
            with zipfile.ZipFile(cached + ".part", "w") as out:
                for name, data in extracted:
                    out.writestr(name, data)
        os.replace(cached + ".part", cached)
        return dest_name, sha1_file(cached), "local-heavy-extracted(%s)" % marker, "heavy-pool+extracted"
    shutil.copyfile(src, cached)
    return dest_name, sha1_file(cached), "local-heavy", "heavy-pool"


def copy_to(src_dir, dest_dir, filename):
    src = os.path.join(src_dir, filename)
    dest = os.path.join(dest_dir, filename)
    with open(src, "rb") as fi, open(dest, "wb") as fo:
        while True:
            buf = fi.read(1 << 16)
            if not buf:
                break
            fo.write(buf)
    return dest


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
    heavy_local = 0
    for slot in POOL:
        idx += 1
        target_dir = plugins if slot["eco"] in ("paper", "bukkit", "spigot", "purpur", "folia") else mods
        picked = None
        errors = []
        if "heavy" in slot:
            try:
                filename, real_sha1, version_number, source = ensure_heavy(slot["heavy"])
                used_files.add(filename)
                dest = copy_to(CACHE, target_dir, filename)
                heavy_local += 1
                picked = dict(
                    idx=idx, slug="heavy-pool:" + slot["heavy"]["src"], file=filename,
                    eco=slot["eco"], loader=slot["loader"], mc=slot["mc"],
                    version=version_number, sha1=real_sha1, expect=slot["expect"],
                    cmd=slot.get("cmd"), tag=slot.get("tag", ""),
                    marks=jar_has_entry(dest, [
                        "fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml",
                        "META-INF/neoforge.mods.toml", "plugin.yml", "mcmod.info"]),
                    source=source, url="local://data/heavy_pool/" + slot["heavy"]["src"])
                with open(dest + ".nexus-meta", "w") as f:
                    json.dump({"modVersion": slot["mc"], "eco": slot["eco"],
                               "loader": slot["loader"], "sha1": real_sha1}, f)
            except Exception as e:
                print("FATAL: heavy slot %d failed: %s" % (idx, e))
                sys.exit(2)
        else:
            for slug in slot["slugs"]:
                try:
                    got = ensure_component(slug, slot["loader"], slot["mc"])
                    if not got:
                        errors.append("%s: no %s/%s version" % (slug, slot["loader"], slot["mc"]))
                        continue
                    filename, real_sha1, version_number, source = got
                    if filename in used_files:
                        # 多版本单 jar（一 jar 跨 MC 版本）：如实记账不重复复制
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
                    dest = copy_to(CACHE, target_dir, filename)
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
        print("[%02d/64] %-9s %-9s %-7s %-46s %-22s sha1=%s" % (
            idx, picked["eco"], picked["loader"], picked["mc"], picked["file"],
            picked["source"], picked["sha1"][:12]))

    # 场景 fixture + 运行时依赖（同 v4 契约）
    fixdir = os.path.join(ROOT, "dist", "fixtures")
    DEPENDENCIES = [
        dict(slug="balm", loader="forge", mc="1.20.1", tag="dependency-of:waystones"),
        dict(slug="balm", loader="neoforge", mc="1.21.1", tag="dependency-of:waystones-neoforge"),
    ]
    for dep in DEPENDENCIES:
        try:
            got = ensure_component(dep["slug"], dep["loader"], dep["mc"])
            if not got:
                continue
            filename, real_sha1, version_number, source = got
            eco = "forge" if dep["loader"] == "forge" else "neoforge"
            if filename not in used_files:
                used_files.add(filename)
                dest = copy_to(CACHE, mods, filename)
                # R9-2（R8-7 REQUEST#1 落地）：依赖槽与普通槽（L352）/重型槽（L315）/
                # 场景槽（L411）对齐补写 .nexus-meta sidecar。缺 sidecar ->
                # NexusKernel.readSidecarVersion 返回 null -> modVersion 缺失 ->
                # remapForgeSrgForHost/attachSrgChain 不挂链（balm 仅走
                # LEGACY_MOJMAP 会话，D 簇 balm/waystones SRG 桩缺口根因）。
                with open(dest + ".nexus-meta", "w") as f:
                    json.dump({"modVersion": dep["mc"], "eco": eco,
                               "loader": dep["loader"], "sha1": real_sha1}, f)
            idx += 1
            slots.append(dict(
                idx=idx, slug=dep["slug"], file=filename,
                eco=eco,
                loader=dep["loader"], mc=dep["mc"], version=version_number,
                sha1=real_sha1, expect="运行时依赖：@Mod 构造 + 依赖方加载管线可用",
                cmd=None, tag=dep["tag"], marks=jar_has_entry(os.path.join(mods, filename), [
                    "META-INF/mods.toml", "META-INF/neoforge.mods.toml"]),
                source=source, url="https://modrinth.com/project/%s" % dep["slug"]))
            print("[%02d/DEP] %-9s %-9s %-7s %-46s sha1=%s" % (
                idx, "dependency", dep["loader"], dep["mc"], filename, real_sha1[:12]))
        except Exception as e:
            print("WARN: dependency fetch failed %s: %s" % (dep["slug"], e))

    for sc in SCENARIOS:
        src = os.path.join(fixdir, sc["file"])
        if not os.path.isfile(src):
            print("FATAL: scenario fixture missing: %s (run build.sh)" % src)
            sys.exit(2)
        dest = copy_to(fixdir, mods, sc["file"])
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
               quota=dict(forge=16, neoforge=12, fabric=16, quilt=8, bukkit_like=12,
                          scenarios=len(SCENARIOS), heavy_local=heavy_local),
               slots=slots)
    with open(os.path.join(data, "round_v4_%s.json" % rnd), "w") as f:
        json.dump(out, f, indent=1, ensure_ascii=False)
    with open(os.path.join(data, "round_v4_%s_manifest.csv" % rnd), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["序号", "真实文件名", "目标加载器", "目标MC版本", "真实SHA1", "预期功能点", "RCON命令", "标签", "来源"])
        for s in slots:
            w.writerow([s["idx"], s["file"], s["loader"], s["mc"], s["sha1"],
                        s["expect"], s.get("cmd") or "", s.get("tag") or "", s["source"]])
    print("FETCH OK: 64 quota slots (%d local-heavy) + %d scenario fixtures -> data/round_v4_%s{.json,_manifest.csv}"
          % (heavy_local, len(SCENARIOS), rnd))
    print("QUOTA: forge=%d neoforge=%d fabric=%d quilt=%d plugins=%d" % (
        sum(1 for s in slots if s["eco"] == "forge"),
        sum(1 for s in slots if s["eco"] == "neoforge"),
        sum(1 for s in slots if s["eco"] == "fabric"),
        sum(1 for s in slots if s["eco"] == "quilt"),
        sum(1 for s in slots if s["eco"] in ("paper", "spigot", "bukkit", "purpur", "folia"))))


if __name__ == "__main__":
    main()
