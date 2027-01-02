#!/usr/bin/env python3
"""fetch_real_client.py — 真实 Minecraft 客户端资产拉取（V9.7 红线 1/2）。

沙箱回收后重取真实客户端运行所需的全量资产（幂等，SHA1 校验）：
  real_client/<version>/client-<version>.jar      客户端主 jar（piston-meta downloads.client）
  real_client/<version>/libraries/...              version json libraries（含 natives 规则）
  real_client/assets/indexes/<idx>.json            资源索引
  real_client/assets/objects/<2>/<hash>            资源对象（全量，标题界面贴图必需）
  real_client/<version>/classpath.txt              启动 classpath（jar 列表，冒号分隔）

用法: python3 scripts/fetch_real_client.py --version 1.21.1 [--assets-limit N]
"""
import argparse
import hashlib
import json
import os
import re
import sys
import urllib.request

UA = {"User-Agent": "NexusLoader/9.7 (real client proof)"}
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "real_client")


def log(msg):
    print("[FETCH-REAL] %s" % msg, flush=True)


def fetch(url, dest, sha1=None):
    if os.path.isfile(dest) and os.path.getsize(dest) > 0:
        if sha1:
            h = hashlib.sha1(open(dest, "rb").read()).hexdigest()
            if h == sha1:
                return False
        else:
            return False
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=180) as r, open(dest + ".part", "wb") as f:
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            f.write(chunk)
    if sha1:
        h = hashlib.sha1(open(dest + ".part", "rb").read()).hexdigest()
        if h != sha1:
            os.remove(dest + ".part")
            raise RuntimeError("SHA1 mismatch for %s: %s != %s" % (url, h, sha1))
    os.replace(dest + ".part", dest)
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default="1.21.1")
    ap.add_argument("--assets-limit", type=int, default=0,
                    help="仅下载前 N 个资源对象（0=全量）")
    ap.add_argument("--jobs", type=int, default=1,
                    help="资源对象并发下载线程数（默认 1=串行；幂等可重复运行续传）")
    args = ap.parse_args()
    ver = args.version

    vj_path = os.path.join(ROOT, "data", "version_details", "%s.json" % ver)
    if not os.path.isfile(vj_path):
        log("FATAL: version json missing: %s" % vj_path)
        return 2
    vj = json.load(open(vj_path))

    base = os.path.join(OUT, ver)
    os.makedirs(base, exist_ok=True)

    # 1) client jar
    cli = vj["downloads"]["client"]
    jar = os.path.join(base, "client-%s.jar" % ver)
    if fetch(cli["url"], jar, cli["sha1"]):
        log("client jar downloaded (%d bytes)" % os.path.getsize(jar))
    else:
        log("client jar present (sha1 ok)")

    # 2) libraries（按 rules 过滤 linux + natives）
    cp_entries = []
    natives_dir = os.path.join(base, "natives")
    os.makedirs(natives_dir, exist_ok=True)
    lib_count = 0

    def extract_natives(dest, marker):
        """LWJGL natives 解压（MC 启动器行为：解压到 natives 目录）"""
        if "lwjgl" in marker and "natives-linux" in marker:
            import zipfile
            with zipfile.ZipFile(dest) as z:
                z.extractall(natives_dir)
                return True
        return False

    for lib in vj.get("libraries", []):
        rules = lib.get("rules")
        if rules and not rule_allow(rules):
            continue
        dl = lib.get("downloads", {})
        art = dl.get("artifact")
        nat = dl.get("classifiers", {}).get("natives-linux")
        if art:
            dest = os.path.join(base, "libraries", art["path"])
            fetch(art["url"], dest, art["sha1"])
            cp_entries.append(dest)
            lib_count += 1
            # 1.19.4+ 宿主：natives 以独立 artifact `*:natives-linux` 发布（无 classifiers）
            extract_natives(dest, art.get("path", "") + " " + lib.get("name", ""))
        if nat:
            dest = os.path.join(base, "libraries", nat["path"])
            fetch(nat["url"], dest, nat["sha1"])
            cp_entries.append(dest)
            lib_count += 1
            # 1.16/1.18 宿主：natives 走 classifiers.natives-linux
            extract_natives(dest, nat.get("path", ""))
    log("libraries ready: %d entries" % lib_count)

    # 3) assets
    idx = vj["assetIndex"]
    idx_path = os.path.join(OUT, "assets", "indexes", "%s.json" % idx["id"])
    fetch(idx["url"], idx_path, idx["sha1"])
    index = json.load(open(idx_path))
    objects = index.get("objects", {})
    total = len(objects)
    names = sorted(objects)
    if args.assets_limit:
        names = names[:args.assets_limit]
    n = len(names)

    def get_obj(name):
        h = objects[name]["hash"]
        dest = os.path.join(OUT, "assets", "objects", h[:2], h)
        fetch("https://resources.download.minecraft.net/%s/%s" % (h[:2], h), dest, h)

    if args.jobs > 1 and n > 1:
        from concurrent.futures import ThreadPoolExecutor
        with ThreadPoolExecutor(max_workers=args.jobs) as ex:
            list(ex.map(get_obj, names))
    else:
        for name in names:
            get_obj(name)
    log("assets objects: %d/%d present (index=%s)" % (n, total, idx["id"]))

    # 4) classpath 清单（client jar + libraries）
    cp_entries.insert(0, jar)
    cp_file = os.path.join(base, "classpath.txt")
    with open(cp_file, "w") as f:
        f.write("\n".join(cp_entries))
    with open(os.path.join(base, "launch.properties"), "w") as f:
        f.write("version=%s\n" % ver)
        f.write("assetIndex=%s\n" % idx["id"])
        f.write("mainClass=%s\n" % vj.get("mainClass", "net.minecraft.client.main.Main"))
        f.write("natives=%s\n" % natives_dir)
        f.write("assetsDir=%s\n" % os.path.join(OUT, "assets"))
        f.write("javaVersion=%s\n" % vj.get("javaVersion", {}).get("majorVersion", "21"))
    log("DONE: %s (classpath entries=%d)" % (cp_file, len(cp_entries)))
    return 0


def rule_allow(rules):
    allow = False
    for r in rules:
        act = r.get("action")
        if act == "allow":
            os_name = r.get("os", {}).get("name")
            if os_name is None or os_name == "linux":
                allow = True
            elif not r.get("os"):
                allow = True
        elif act == "disallow":
            os_name = r.get("os", {}).get("name")
            if os_name is None or os_name == "linux":
                allow = False
    return allow


if __name__ == "__main__":
    sys.exit(main())
