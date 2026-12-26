#!/usr/bin/env python3
"""轮次清单抓取 v2.1：精确到文件名 + 真实 SHA1 的槽位表。
- 池内插件：字节码主版本过滤（class file <= 65，Java 21 可加载）+ plugin.yml 真实校验
- fabric mod：按目标 game_version 选文件 + 字节码过滤 + 入口点存在性校验
- 输出：mods/ plugins/ 真实文件 + data/round_v2_NN.json + 控制台精确表格
"""
import hashlib
import io
import json
import os
import random
import shutil
import sys
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data")
PLUGINS_DIR = os.path.join(ROOT, "plugins")
MODS_DIR = os.path.join(ROOT, "mods")
RECON = os.path.join(DATA, "plugin_recon")
UA = {"User-Agent": "NexusLoader/1.0 (chaos-round)"}

# 池定义：slug（Modrinth 工程）+ 生态 + 功能点 + 验收日志
PLUGIN_POOL = [
    {"slug": "literally-nothing", "eco": "spigot", "mc": "1.20",
     "fp": "onEnable 生命周期真实执行", "expect": "Loaded successfully: "},
    {"slug": "server-redirect", "eco": "spigot", "mc": "1.13",
     "fp": "/serverredirect 命令 + BungeeCord 通道注册", "expect": "BukkitKernel dispatch: 'serverredirect'"},
    {"slug": "coffwallclimb", "eco": "spigot", "mc": "1.16",
     "fp": "onEnable + 配置读写", "expect": "Loaded successfully: "},
]


def sha1(path):
    return hashlib.sha1(open(path, "rb").read()).hexdigest()


def http_json(url):
    req = urllib.request.Request(url, headers=UA)
    return json.load(urllib.request.urlopen(req, timeout=30))


def bytecode_major(jarpath):
    """jar 内首个 class 的主版本号（Java 21 可加载 = 65 及以下）。"""
    try:
        with zipfile.ZipFile(jarpath) as z:
            for n in z.namelist():
                if n.endswith(".class"):
                    b = z.read(n)[:8]
                    return (b[6] << 8) | b[7]
    except Exception:
        return 999
    return 999


def has_plugin_yml(jarpath):
    try:
        with zipfile.ZipFile(jarpath) as z:
            return "plugin.yml" in z.namelist() or "paper-plugin.yml" in z.namelist()
    except Exception:
        return False


def ensure_plugin_file(slug):
    """拉取该工程 Java-21 兼容（class<=65）且带 plugin.yml 的真实版本文件。"""
    dest = os.path.join(RECON, slug + ".jar")
    if os.path.isfile(dest) and bytecode_major(dest) <= 65 and has_plugin_yml(dest):
        return dest
    try:
        vs = http_json("https://api.modrinth.com/v2/project/%s/version?limit=30&loaders=%s"
                       % (slug, urllib.request.quote(json.dumps(["bukkit", "spigot", "paper"]))))
    except Exception as e:
        print("  ! %s version list failed: %s" % (slug, e))
        return None
    # 优先老 game_version（API 面更小：1.13-1.16 时代插件无 adventure/paper-lifecycle 依赖）
    vs.sort(key=lambda v: (0 if str(v.get("game_version", "")).startswith(("1.13", "1.14", "1.15", "1.16")) else 1))
    for v in vs:
        f = (v.get("files") or [None])[0]
        if not f or not f["filename"].endswith(".jar") or f["filename"].startswith("sources"):
            continue
        tmp = os.path.join(RECON, f["filename"])
        if not os.path.isfile(tmp):
            try:
                urllib.request.urlretrieve(f["url"], tmp)
            except Exception:
                continue
        if os.path.getsize(tmp) > 500_000 or bytecode_major(tmp) > 65 or not has_plugin_yml(tmp):
            os.remove(tmp)
            continue
        # 命中：另存为 slug 稳定名
        shutil.copyfile(tmp, dest)
        os.remove(tmp)
        print("  +plugin %s <- %s (mc=%s, class=%d)" % (slug, f["filename"], v.get("game_version"), bytecode_major(dest)))
        return dest
    return None


def fetch_fabric_mods(rng, count):
    """真实小体积 fabric mod（目标版本精确匹配 + class<=65 + 有 main entrypoint）。"""
    out = []
    seen = set()
    for _ in range(150):
        if len(out) >= count:
            break
        target_version = rng.choice(["1.16.5", "1.17.1", "1.18.2", "1.19.2", "1.19.4", "1.20.1"])
        try:
            q = urllib.request.quote(json.dumps([["project_type:mod"], ["categories:fabric"],
                                                 ["versions:%s" % target_version]]))
            hits = http_json("https://api.modrinth.com/v2/search?limit=40&facets=" + q).get("hits", [])
        except Exception:
            continue
        rng.shuffle(hits)
        for hit in hits:
            pid = hit["project_id"]
            if pid in seen or hit.get("client_side") == "required":
                continue
            seen.add(pid)
            try:
                vs = http_json("https://api.modrinth.com/v2/project/%s/version?limit=8&loaders=%s"
                               % (pid, urllib.request.quote(json.dumps(["fabric"]))))
            except Exception:
                continue
            # 只取 game_version 精确匹配目标版本、类版本<=65、声明 main entrypoint 的版本
            for v in vs:
                gvs = v.get("game_versions") or []
                if target_version not in gvs:
                    continue
                gv = target_version
                f = (v.get("files") or [None])[0]
                if not f or not f["filename"].endswith(".jar"):
                    continue
                dest = os.path.join(MODS_DIR, f["filename"])
                if not os.path.isfile(dest):
                    try:
                        urllib.request.urlretrieve(f["url"], dest)
                    except Exception:
                        continue
                if os.path.getsize(dest) > 400_000 or os.path.getsize(dest) < 2000 or bytecode_major(dest) > 65:
                    os.remove(dest)
                    continue
                if not entrypoint_ok(dest):
                    os.remove(dest)
                    continue
                out.append({"file": f["filename"], "ecosystem": "fabric", "target_mc": str(gv),
                            "sha1": sha1(dest), "bytes": os.path.getsize(dest),
                            "source": "modrinth:" + hit["slug"],
                            "function_point": "onInitialize 入口真实执行（隔离舱）",
                            "expect_log": "Loaded successfully: " + f["filename"]})
                print("  +fabric %s (mc=%s, class=%d, %dB)" % (f["filename"], gv, bytecode_major(dest),
                                                               os.path.getsize(dest)))
                break
    return out


def entrypoint_ok(jarpath):
    """fabric.mod.json 声明 main entrypoint。"""
    try:
        with zipfile.ZipFile(jarpath) as z:
            if "fabric.mod.json" not in z.namelist():
                return False
            o = json.load(io.TextIOWrapper(z.open("fabric.mod.json"), encoding="utf-8"))
            eps = o.get("entrypoints") or {}
            return bool(eps.get("main"))
    except Exception:
        return False


def main():
    round_no = sys.argv[1]
    rng = random.SystemRandom()
    rnd = "%02d" % int(round_no)
    os.makedirs(PLUGINS_DIR, exist_ok=True)
    os.makedirs(MODS_DIR, exist_ok=True)
    for d in (PLUGINS_DIR, MODS_DIR):
        for f in os.listdir(d):
            if f.endswith(".jar"):
                os.remove(os.path.join(d, f))

    slots = []

    # 槽 1：nexus-verifier（跨版本翻译功能验收）
    verifier_src = os.path.join(ROOT, "dist", "nexus-verifier.jar")
    verifier_dst = os.path.join(MODS_DIR, "nexus-verifier.jar")
    shutil.copyfile(verifier_src, verifier_dst)
    slots.append({"file": "nexus-verifier.jar", "ecosystem": "fabric", "target_mc": "1.16.5",
                  "sha1": sha1(verifier_dst), "bytes": os.path.getsize(verifier_dst),
                  "source": "nexus-build",
                  "function_point": "旧版 getMaterial() 跨版本翻译 11 块全对（控制台 nexus-verify）",
                  "expect_log": "[NexusVerify] RESULT: 11 pass / 0 fail"})

    # 槽 2..：池内真实插件（字节码兼容性真实校验）
    for entry in PLUGIN_POOL:
        got = ensure_plugin_file(entry["slug"])
        if not got:
            print("  ! pool miss: %s" % entry["slug"])
            continue
        fname = os.path.basename(got)
        dst = os.path.join(PLUGINS_DIR, fname)
        shutil.copyfile(got, dst)
        slots.append({"file": fname, "ecosystem": entry["eco"], "target_mc": entry["mc"],
                      "sha1": sha1(dst), "bytes": os.path.getsize(dst), "source": "modrinth-pool:" + entry["slug"],
                      "function_point": entry["fp"],
                      "expect_log": entry["expect"] + (fname if entry["expect"].endswith(": ") else "")})

    # 剩余槽位：fabric 真实 mod
    fabric = fetch_fabric_mods(rng, 16 - len(slots))
    slots.extend(fabric)

    print()
    print("| 序号 | 真实文件名 | 目标加载器 | 目标 MC 版本 | 真实 SHA1 | 预期功能点 |")
    print("|---|---|---|---|---|---|")
    for i, s in enumerate(slots, 1):
        print("| %d | %s | %s | %s | %s | %s |" % (i, s["file"], s["ecosystem"], s["target_mc"],
                                                    s["sha1"], s["function_point"]))
    json.dump({"round": int(round_no), "slots": slots},
              open(os.path.join(DATA, "round_v2_%s.json" % rnd), "w"), indent=1, ensure_ascii=False)
    print("\nslots=%d -> data/round_v2_%s.json" % (len(slots), rnd))


if __name__ == "__main__":
    main()
