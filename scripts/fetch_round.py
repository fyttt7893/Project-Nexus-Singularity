#!/usr/bin/env python3
"""
fetch_round.py v3 — 16 槽位全生态严格配额抓取（Modrinth API 真实下载 + SHA1 校验）。

配额（绝对红线，禁止偏科）：
  Forge 4 / NeoForge 3 / Fabric 4（含 1 个显式 intermediary 依赖位）/ Quilt 2 / Paper-Spigot-Bukkit 3

产物：
  mods/<forge/neoforge/fabric/quilt jar>      (+ <jar>.nexus-meta sidecar: modVersion)
  plugins/<bukkit 系 jar>
  data/round_v3_NN.json    精确槽位记录（文件名/加载器/版本/SHA1/预期功能点/RCON 命令）
  data/round_v3_NN_manifest.csv  精确表格

所有 SHA1 = sha1sum 实算值，且与 Modrinth API 提供的 hashes.sha1 交叉校验。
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
UA = {"User-Agent": "NexusLoader/3.0 (cross-version chaos test)"}

# 16 槽位池（slug 均经 API 实测存在；候选按序回退）
POOL = [
    # ---- Forge 4（不同版本：1.16.5 / 1.19.2 / 1.20.1 / 1.20.4）----
    dict(eco="forge", loader="forge", mc="1.16.5", slugs=["clumps"],
         expect="@Mod 构造 + @EventBusSubscriber 静态订阅 + FMLCommonSetupEvent 真实执行（SRG->obf(mod)->mojmap->obf(host) 三段链）",
         cmd=None),
    dict(eco="forge", loader="forge", mc="1.19.2", slugs=["spark"],
         expect="/spark 命令经 RegisterCommandsEvent 注册进宿主真实 Brigadier + RCON 可分发",
         cmd="spark"),
    dict(eco="forge", loader="forge", mc="1.20.1", slugs=["clumps"],
         expect="@Mod 构造 + 订阅 + FMLCommonSetupEvent 执行（SRG 三段链，1.20.1 生产 mod 仍为 SRG 命名空间）",
         cmd=None),
    dict(eco="forge", loader="forge", mc="1.20.4", slugs=["spark"],
         expect="/spark 命令注册进宿主 Brigadier（mojmap 运行时命名空间，mojmap->obf 重映射）+ RCON 可分发",
         cmd="spark"),
    # ---- NeoForge 3（1.20.2 / 1.20.4 / 1.21.1）----
    dict(eco="neoforge", loader="neoforge", mc="1.20.2", slugs=["clumps"],
         expect="NeoForge @Mod 构造 + 订阅注册（net.neoforged API 面，mojmap 运行时命名空间）",
         cmd=None),
    dict(eco="neoforge", loader="neoforge", mc="1.20.4", slugs=["spark"],
         expect="/spark 命令经 NeoForge RegisterCommandsEvent 注册进宿主 Brigadier + RCON 可分发",
         cmd="spark"),
    dict(eco="neoforge", loader="neoforge", mc="1.21.1", slugs=["clumps"],
         expect="NeoForge @Mod 构造 + 订阅注册（1.21.1 API 面）",
         cmd=None),
    # ---- Fabric 4（含 1 个显式 intermediary 依赖位：carpet）----
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["memoryleakfix"],
         expect="onInitialize 真实执行（intermediary->official 链式重映射，1.16.5 目标）",
         cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["carpet"],
         expect="onInitialize 真实执行 + Carpet 规则系统初始化（net.minecraft.class_XXXX intermediary 引用，链式重映射核心验证位）",
         cmd=None, tag="intermediary-依赖"),
    dict(eco="fabric", loader="fabric", mc="1.16.5", slugs=["lithium"],
         expect="onInitialize 真实执行（Lithium 1.16.5，mixin 声明记录，真实诊断路径）",
         cmd=None),
    dict(eco="fabric", loader="fabric", mc="1.20.4", slugs=["lithium"],
         expect="onInitialize 真实执行（intermediary->official，1.20.4 目标跨版本链 + mixin 配置真实预载）",
         cmd=None),
    # ---- Quilt 2（Modrinth quilt 类目发布；quilt-published 文件为 fabric.mod.json 兼容形态——如实标注）----
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["noisium"],
         expect="Quilt 类目 jar 加载：onInitialize 真实执行（intermediary->official 链）",
         cmd=None, tag="quilt 类目"),
    dict(eco="quilt", loader="quilt", mc="1.20.1", slugs=["memoryleakfix"],
         expect="Quilt 类目 jar 加载：onInitialize 真实执行（intermediary->official 链，1.17+ 形态）",
         cmd=None, tag="quilt 类目"),
    # ---- Paper / Spigot / Bukkit 3（1.18.2 / 1.20.4 / 1.13.2）----
    dict(eco="paper", loader="paper", mc="1.18.2", slugs=["chunky"],
         expect="onEnable 生命周期真实执行 + /chunky 命令注册进宿主 Brigadier + RCON 可分发",
         cmd="chunky"),
    dict(eco="paper", loader="paper", mc="1.20.4", slugs=["literally-nothing"],
         expect="onEnable 生命周期真实执行（1.20.4 时代 paper 标记插件）",
         cmd=None),
    dict(eco="spigot", loader="spigot", mc="1.16.5", slugs=["server-redirect"],
         expect="onEnable 生命周期 + /serverredirect 等命令注册进宿主 Brigadier + RCON 可分发 + BungeeCord 通道注册",
         cmd="serverredirect"),
]

HOSTS = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]


def get_json(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def download(url, dest):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=300) as r, open(dest, "wb") as f:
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


def main():
    round_no = int(sys.argv[1])
    rnd = "%02d" % round_no
    mods = os.path.join(ROOT, "mods")
    plugins = os.path.join(ROOT, "plugins")
    data = os.path.join(ROOT, "data")
    for d in (mods, plugins, data):
        os.makedirs(d, exist_ok=True)
    # 清空上一轮槽位
    for d in (mods, plugins):
        for f in os.listdir(d):
            if f.endswith(".jar") or f.endswith(".nexus-meta"):
                os.remove(os.path.join(d, f))

    slots = []
    idx = 0
    for slot in POOL:
        idx += 1
        target_dir = plugins if slot["eco"] in ("paper", "bukkit", "spigot", "purpur", "folia") else mods
        picked = None
        errors = []
        for slug in slot["slugs"]:
            try:
                ver = pick_version(slug, slot["loader"], slot["mc"])
                if not ver:
                    errors.append("%s: no version for %s/%s" % (slug, slot["loader"], slot["mc"]))
                    continue
                dest = os.path.join(target_dir, ver["filename"])
                download(ver["url"], dest)
                real_sha1 = sha1_file(dest)
                if ver["api_sha1"] and real_sha1 != ver["api_sha1"]:
                    raise RuntimeError("SHA1 mismatch %s: real=%s api=%s"
                                       % (ver["filename"], real_sha1, ver["api_sha1"]))
                # 生态形态核验（如实记录，不猜测）
                marks = jar_has_entry(dest, [
                    "fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml",
                    "META-INF/neoforge.mods.toml", "plugin.yml", "mcmod.info"])
                picked = dict(
                    idx=idx, slug=slug, file=ver["filename"], eco=slot["eco"],
                    loader=slot["loader"], mc=slot["mc"],
                    version=ver["version_number"], sha1=real_sha1,
                    expect=slot["expect"], cmd=slot.get("cmd"),
                    tag=slot.get("tag", ""), marks=marks,
                    url="https://modrinth.com/project/%s" % slug)
                # sidecar：mod 目标版本（ForgeSrgRemapper 数据源选择依据）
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
        print("[%02d/16] %-9s %-9s %-7s %-46s sha1=%s" % (
            idx, picked["eco"], picked["loader"], picked["mc"], picked["file"], picked["sha1"][:12]))

    out = dict(round=round_no, generatedAt=__import__("datetime").datetime.utcnow().isoformat() + "Z",
               quota=dict(forge=4, neoforge=3, fabric=4, quilt=2, bukkit_like=3),
               slots=slots)
    with open(os.path.join(data, "round_v3_%s.json" % rnd), "w") as f:
        json.dump(out, f, indent=1, ensure_ascii=False)
    # 精确清单 CSV（用户强制格式：序号/真实文件名/目标加载器/目标MC版本/真实SHA1/预期功能点）
    with open(os.path.join(data, "round_v3_%s_manifest.csv" % rnd), "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["序号", "真实文件名", "目标加载器", "目标MC版本", "真实SHA1", "预期功能点", "RCON命令"])
        for s in slots:
            w.writerow([s["idx"], s["file"], s["loader"], s["mc"], s["sha1"], s["expect"], s["cmd"] or ""])
    print("ROUND %s SLOTS: %d files, manifest + json written" % (rnd, len(slots)))


if __name__ == "__main__":
    main()
