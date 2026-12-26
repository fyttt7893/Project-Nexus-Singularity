#!/usr/bin/env python3
"""下载宿主/目标版本官方 ProGuard 映射 + Fabric intermediary (tiny v2) 并提取引擎设计所需真实事实。
产出:
  data/mappings/<ver>_server_mappings.txt   ProGuard 官方服务端映射
  data/mappings/<ver>_client_mappings.txt   ProGuard 官方客户端映射 (Material 枚举常量在客户端映射中同样存在)
  data/mappings/fabric_intermediary_<ver>.tiny
输出真实事实: 1.16.5 Material 枚举常量清单 / getMaterial 真实 owner+desc / 宿主版本对应类是否存在
"""
import json, os, sys, urllib.request, hashlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MM = os.path.join(ROOT, "data", "mappings")
os.makedirs(MM, exist_ok=True)
UA = {"User-Agent": "NexusLoader/1.0 (cross-version loader; contact: local)"}


def get(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def manifest():
    with open(os.path.join(ROOT, "data", "version_manifest_v2.json"), "rb") as f:
        return json.load(f)


def details(ver, man):
    p = os.path.join(ROOT, "data", "version_details")
    os.makedirs(p, exist_ok=True)
    fp = os.path.join(p, ver + ".json")
    if os.path.isfile(fp):
        return json.load(open(fp))
    for v in man["versions"]:
        if v["id"] == ver:
            d = json.loads(get(v["url"]))
            json.dump(d, open(fp, "w"))
            return d
    raise KeyError(ver)


def fetch_mappings(ver, d):
    dl = d["downloads"]
    for kind in ("server_mappings", "client_mappings"):
        if kind not in dl:
            continue
        dest = os.path.join(MM, "%s_%s.txt" % (ver, kind))
        if not os.path.isfile(dest):
            data = get(dl[kind]["url"])
            h = hashlib.sha1(data).hexdigest()
            if h != dl[kind]["sha1"]:
                raise RuntimeError("sha1 mismatch for %s %s" % (ver, kind))
            open(dest, "wb").write(data)
            print("fetched %s %s (%d bytes sha1-OK)" % (ver, kind, len(data)))


def fetch_intermediary(ver):
    dest = os.path.join(MM, "fabric_intermediary_%s.tiny" % ver)
    if os.path.isfile(dest):
        return dest
    base = "https://maven.fabricmc.net/net/fabricmc/intermediary/%s/intermediary-%s-v2.jar" % (ver, ver)
    try:
        jar = get(base)
    except Exception as e:
        print("intermediary unavailable for %s: %s" % (ver, e))
        return None
    import zipfile, io
    with zipfile.ZipFile(io.BytesIO(jar)) as z:
        name = [n for n in z.namelist() if n.endswith("mappings/mappings.tiny")]
        if not name:
            return None
        open(dest, "wb").write(z.read(name[0]))
        print("fetched fabric intermediary %s (%d bytes)" % (ver, os.path.getsize(dest)))
        return dest


def proguard_facts(path, mojmap_class, needle=None, enum_class=None):
    """从 ProGuard 映射提取真实事实: 类 obf->mojmap 行、指定 mojmap 类的成员行。"""
    facts = {"class": None, "methods": [], "fields": []}
    with open(path, encoding="utf-8") as f:
        cur = None
        for line in f:
            if not line.startswith(" ") and "->" in line:
                left, right = line.split("->")
                if right.strip().rstrip(":") == mojmap_class:
                    cur = mojmap_class
                    facts["class"] = (left.strip(), right.strip().rstrip(":"))
                else:
                    cur = None
            elif cur and line.startswith("    "):
                body = line.strip()
                if "->" in body and ":" in body:
                    # 字段: mojmapName obfName -> descriptor  (格式: type name -> obf : desc)
                    try:
                        left, right = body.split("->")
                        decl, obf = left.strip(), right.split(":")[0].strip()
                        dtype = decl.split()[0]
                        mname = decl.split()[1]
                        facts["fields"].append((mname, dtype, obf))
                    except Exception:
                        pass
                elif "->" in body and "(" in body:
                    try:
                        left, right = body.split("->")
                        decl, obf = left.strip(), right.split(":")[0].strip()
                        ret = decl.split()[0]
                        sig = decl[decl.index(" ") + 1:]
                        facts["methods"].append((sig, ret, obf))
                    except Exception:
                        pass
    return facts


def main():
    man = manifest()
    # 引擎设计目标版本
    targets = sys.argv[1:] or ["1.16.5", "1.20.4", "1.21.6"]
    for ver in targets:
        d = details(ver, man)
        if "server" not in d.get("downloads", {}):
            print("%s: no server jar (client-only)" % ver)
            fetch_mappings(ver, d)
        else:
            fetch_mappings(ver, d)
        fetch_intermediary(ver)
    # ---- 真实事实提取 ----
    print("\n===== 1.16.5 Material 枚举真实常量 (client_mappings) =====")
    p = os.path.join(MM, "1.16.5_client_mappings.txt")
    if os.path.isfile(p):
        facts = proguard_facts(p, "net.minecraft.world.level.material.Material")
        consts = [f[0] for f in facts["fields"] if f[2] in ("a", "b", "c") or True]
        # 枚举常量即类型为 Material 自身的字段
        enum_consts = [f[0] for f in facts["fields"] if f[1].endswith("Material")]
        print("enum-like fields:", len(enum_consts))
        print(enum_consts)
    print("\n===== 1.16.5 getMaterial 真实归属 =====")
    for cls in ("net.minecraft.world.level.block.state.BlockBehaviour",
                "net.minecraft.world.level.block.state.BlockState",
                "net.minecraft.world.level.block.Blocks"):
        facts = proguard_facts(p, cls)
        gm = [m for m in facts["methods"] if "getMaterial" in m[0]]
        print(cls, "obf=", facts["class"], "getMaterial:", gm)
    print("\n===== 1.20.4 宿主 BlockState/Block 关键方法 =====")
    p2 = os.path.join(MM, "1.20.4_client_mappings.txt")
    if os.path.isfile(p2):
        for cls in ("net.minecraft.world.level.block.state.BlockState",
                    "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase",
                    "net.minecraft.world.level.block.Blocks"):
            facts = proguard_facts(p2, cls)
            keys = [m for m in facts["methods"] if any(k in m[0] for k in
                    ("getMapColor", "getBlock", "defaultBlockState", "getMaterial", "is"))][:8]
            print(cls, "obf=", facts["class"], "sample:", keys)


if __name__ == "__main__":
    main()
