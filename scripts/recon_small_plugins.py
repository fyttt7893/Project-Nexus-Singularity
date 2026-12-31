#!/usr/bin/env python3
"""定向搜索小体积命令型 Bukkit 插件（老版本、小 API 面），下载并报告 bukkit 引用统计。"""
import json, os, re, subprocess, sys, tempfile, urllib.request, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "data", "plugin_recon")
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "NexusLoader/1.0 (recon)"}
JAVAP = "/home/z/jdks/jdk21/bin/javap"

QUERIES = [
    ("motd", [["categories:spigot"], ["project_type:mod"]]),
    ("broadcast", [["categories:spigot"], ["project_type:mod"]]),
    ("join message", [["categories:bukkit"], ["project_type:mod"]]),
    ("simple spawn", [["categories:spigot"], ["project_type:mod"]]),
    ("rules command", [["categories:spigot"], ["project_type:mod"]]),
    ("heal feed", [["categories:spigot"], ["project_type:mod"]]),
    ("clear chat", [["categories:spigot"], ["project_type:mod"]]),
]


def search(q, facets, limit=12):
    url = ("https://api.modrinth.com/v2/search?query=%s&limit=%d&facets=%s"
           % (urllib.request.quote(q), limit, urllib.request.quote(json.dumps(facets))))
    req = urllib.request.Request(url, headers=UA)
    return json.load(urllib.request.urlopen(req, timeout=30)).get("hits", [])


def newest_file(pid):
    url = "https://api.modrinth.com/v2/project/%s/version?limit=3&loaders=%s" % (
        pid, urllib.request.quote(json.dumps(["bukkit", "spigot", "paper"])))
    req = urllib.request.Request(url, headers=UA)
    vs = json.load(urllib.request.urlopen(req, timeout=30))
    for v in vs:
        if v.get("files"):
            return v
    return None


def scan_refs(jar):
    members = set()
    try:
        names = zipfile.ZipFile(jar).namelist()
    except zipfile.BadZipFile:
        return members, 0
    classes = [n for n in names if n.endswith(".class") and "$" not in n]
    with tempfile.TemporaryDirectory() as td:
        with zipfile.ZipFile(jar) as z:
            z.extractall(td)
        for c in classes[:200]:
            p = os.path.join(td, c)
            try:
                out = subprocess.run([JAVAP, "-c", "-p", p], capture_output=True, text=True,
                                     timeout=20).stdout
            except Exception:
                continue
            for m in re.findall(r"// (?:Method|InterfaceMethod|Field|class) (org/bukkit/[^ ]+)", out):
                members.add(m)
    return members, len(classes)


def main():
    seen, picked = set(), []
    for q, facets in QUERIES:
        for hit in search(q, facets):
            pid = hit["project_id"]
            if pid in seen:
                continue
            seen.add(pid)
            if hit.get("client_side") == "required":
                continue
            try:
                v = newest_file(pid)
            except Exception:
                continue
            if not v:
                continue
            f = v["files"][0]
            if not f["filename"].endswith(".jar"):
                continue
            dest = os.path.join(OUT, f["filename"])
            if not os.path.isfile(dest):
                urllib.request.urlretrieve(f["url"], dest)
            if os.path.getsize(dest) > 300_000:
                os.remove(dest)
                continue
            members, ncls = scan_refs(dest)
            if not members:
                os.remove(dest)
                continue
            # API 面宽度 = 引用的不同 bukkit 类数
            classes = sorted(set(m.split("(")[0].split(":")[0] for m in members
                                 if m.startswith("org/bukkit/")))
            picked.append({"slug": hit["slug"], "file": f["filename"],
                           "bytes": os.path.getsize(dest), "classes": ncls,
                           "mcver": v.get("game_version"), "sha1": f["hashes"]["sha1"],
                           "bukkit_class_count": len(classes), "bukkit_classes": classes})
            print("%-26s %-46s %8dB  bukkit类=%d" % (hit["slug"], f["filename"][:46],
                                                     os.path.getsize(dest), len(classes)))
    picked.sort(key=lambda x: x["bukkit_class_count"])
    json.dump(picked, open(os.path.join(OUT, "small_candidates.json"), "w"), indent=1, ensure_ascii=False)
    print("\nsaved small_candidates.json; 最小面候选:")
    for p in picked[:12]:
        print(" ", p["slug"], p["bukkit_class_count"], p["bukkit_classes"])


if __name__ == "__main__":
    main()
