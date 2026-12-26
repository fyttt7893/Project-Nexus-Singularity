#!/usr/bin/env python3
"""侦察 Modrinth 上的 Bukkit 系插件：下载候选 jar，解出 plugin.yml + 字节码引用的
org.bukkit API 成员清单（真实数据驱动 BukkitKernel 的 API 面设计）。"""
import json, os, re, sys, zipfile, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "data", "plugin_recon")
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "NexusLoader/1.0 (recon)"}
BUKKIT_API_RE = re.compile(r"org/bukkit/[\w/$]+\.[\w$<>]+: ?\(?[^ ]*")


def search(facets, limit=40):
    url = ("https://api.modrinth.com/v2/search?limit=%d&index=downloads&facets=%s"
           % (limit, urllib.request.quote(json.dumps(facets))))
    req = urllib.request.Request(url, headers=UA)
    return json.load(urllib.request.urlopen(req, timeout=30))


def project_versions(pid, loaders, limit=8):
    url = ("https://api.modrinth.com/v2/project/%s/version?limit=%d&loaders=%s"
           % (pid, limit, urllib.request.quote(json.dumps(loaders))))
    req = urllib.request.Request(url, headers=UA)
    return json.load(urllib.request.urlopen(req, timeout=30))


def bukkit_members(jarpath):
    """用 javap 扫描 jar 内所有 class 引用的 org/bukkit 成员（真实字节码级侦察）。"""
    members = {}
    with zipfile.ZipFile(jarpath) as z:
        classes = [n for n in z.namelist() if n.endswith(".class")]
        import subprocess, tempfile
        with tempfile.TemporaryDirectory() as td:
            z.extractall(td, members=[c for c in classes if "/" not in c or True])
            for c in classes[:400]:
                p = os.path.join(td, c)
                try:
                    out = subprocess.run(["/home/z/jdks/jdk21/bin/javap", "-c", "-p", p],
                                          capture_output=True, text=True, timeout=30).stdout
                except Exception:
                    continue
                for m in set(BUKKIT_API_RE.findall(out)):
                    members.setdefault(m, 0)
                    members[m] += 1
    return members


def main():
    facets = [["categories:bukkit"], ["categories:spigot"], ["categories:paper"]]
    # 合并检索: 任一 loader 类目
    res = search([["categories:bukkit", "categories:spigot", "categories:paper"]], 60)
    print("total hits:", res.get("total_hits"))
    cands = []
    for hit in res.get("hits", []):
        pid = hit["project_id"]
        try:
            vs = project_versions(pid, ["bukkit", "spigot", "paper"], 6)
        except Exception as e:
            print("skip", hit["slug"], e)
            continue
        if not vs:
            continue
        v = vs[0]
        f = (v.get("files") or [None])[0]
        if not f:
            continue
        dest = os.path.join(OUT, f["filename"])
        if not os.path.isfile(dest):
            urllib.request.urlretrieve(f["url"], dest)
        # 解 plugin.yml
        yml = ""
        try:
            with zipfile.ZipFile(dest) as z:
                for name in ("plugin.yml", "paper-plugin.yml"):
                    if name in z.namelist():
                        yml = z.read(name).decode("utf-8", "replace")
                        break
        except zipfile.BadZipFile:
            continue
        main_cls = ""
        for line in yml.splitlines():
            if line.startswith("main:"):
                main_cls = line.split(":", 1)[1].strip()
        size = os.path.getsize(dest)
        cands.append((hit["slug"], f["filename"], size, main_cls, v.get("game_version"), f.get("hashes", {}).get("sha1", "")))
    print("%-24s %-44s %10s  %-12s %s" % ("slug", "file", "bytes", "mcver", "main"))
    for c in sorted(cands, key=lambda x: x[2]):
        print("%-24s %-44s %10d  %-12s %s" % (c[0], c[1][:44], c[2], str(c[4]), c[3][:60]))
    json.dump(cands, open(os.path.join(OUT, "candidates.json"), "w"), indent=1)
    print("\nsaved:", os.path.join(OUT, "candidates.json"))


if __name__ == "__main__":
    main()
