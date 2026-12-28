#!/usr/bin/env bash
# modpack_test_runner.sh — 16 个极限大型整合包真实装载测试（磁盘预算制）。
#
# 流程：
#   [1] fetch_modpack.py：点名整合包（RLCraft/ATM9/SevTech/...）+ Modrinth 重型补位，
#       SHA1 校验 + 内层 mods 提取（预算内如数下载；CurseForge 独占包如实记录 unavailable）
#   [2] 每个就绪整合包：独立服务端 JVM 装载其全部内层 mods（-javaagent），
#       等待 Done + 内核探测完成，记录 NEXUS_LOADED/FAILED 计数与首因
#   [3] 结果归档 modpacks/<slug>/{boot.log, verdict.json} + 汇总 results/modpacks_summary.json
#
# 用法：bash scripts/modpack_test_runner.sh [hostVersion]   （缺省 1.20.1）
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/my-project/jdk21}"
JAVABIN="$JDK/bin/java"
HOST="${1:-1.20.1}"
cd "$ROOT"
mkdir -p modpacks results logs

echo "=== NEXUS MODPACK TEST RUNNER v8 (host=$HOST) ==="

# ---------- [1] 获取 ----------
if [ ! -f modpacks/manifest.json ]; then
  python3 scripts/fetch_modpack.py --budget 3500 --count 16 || true
fi

# ---------- [2] 逐包真实装载 ----------
python3 - "$HOST" <<'PY' > modpacks/boot_verdicts.jsonl 2>&1
import json, os, subprocess, sys, time

root = os.getcwd()
host = sys.argv[1]
manifest = json.load(open(os.path.join(root, "modpacks", "manifest.json")))
ready = [p for p in manifest["packs"] if p.get("status") == "downloaded" and p.get("mods_extracted", 0) > 0]
print("packs ready to boot: %d (of %d candidates)" % (len(ready), len(manifest["packs"])))

for pack in ready:
    slug = pack["slug"]
    pack_dir = os.path.join(root, "modpacks", slug)
    mods_src = os.path.join(pack_dir, "mods")
    stage = os.path.join(root, "modpacks", "_stage")
    # 独立 stage（mods/ + plugins/），与服务端 world 每包重建
    os.makedirs(stage, exist_ok=True)
    for sub in ("mods", "plugins"):
        d = os.path.join(stage, sub)
        os.makedirs(d, exist_ok=True)
        for f in os.listdir(d):
            os.remove(os.path.join(d, f))
    n = 0
    for f in sorted(os.listdir(mods_src)):
        if f.endswith(".jar"):
            os.link(os.path.join(mods_src, f), os.path.join(stage, "mods", f))
            n += 1
    print("=== PACK %s: %d mods (from %s) host=%s ===" % (slug, n, pack["file"], host))

    # 服务端工作目录（独立 world，避免跨包污染）
    server_dir = os.path.join(stage, "server")
    os.makedirs(server_dir, exist_ok=True)
    import shutil
    shutil.copyfile(os.path.join(root, "versions", host, "server-%s.jar" % host),
                    os.path.join(server_dir, "server.jar"))
    open(os.path.join(server_dir, "eula.txt"), "w").write("eula=true\n")
    open(os.path.join(server_dir, "server.properties"), "w").write(
        "online-mode=false\nserver-port=25575\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\nview-distance=3\nsimulation-distance=3\n"
        "max-players=5\nmotd=modpack %s\nmax-tick-time=180000\nsync-chunk-writes=false\n" % slug)
    open(os.path.join(server_dir, "BASE_VERSION"), "w").write(host + "\n")
    for w in ("world", "world_nether", "world_the_end", "libraries", "logs", "usercache.json"):
        p = os.path.join(server_dir, w)
        if os.path.isdir(p):
            shutil.rmtree(p)
        elif os.path.isfile(p):
            os.remove(p)

    props = [
        "-Xmx2600M", "-XX:MaxMetaspaceSize=900m",
        "-Dnexus.home=" + stage,
        "-Dnexus.side=server",
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.net=ALL-UNNAMED",
        "-javaagent:" + os.path.join(root, "dist", "nexus-loader.jar"),
    ]
    out = open(os.path.join(pack_dir, "boot.log"), "w")
    proc = subprocess.Popen([os.path.join(os.environ.get("JDK", "/home/z/my-project/jdk21"), "bin", "java")]
                            + props + ["-jar", "server.jar", "nogui"],
                            cwd=server_dir, stdout=out, stderr=subprocess.STDOUT,
                            stdin=subprocess.DEVNULL)
    done = False
    deadline = time.time() + 600
    while time.time() < deadline:
        if proc.poll() is not None:
            break
        try:
            with open(os.path.join(pack_dir, "boot.log"), errors="replace") as f:
                body = f.read()
            if "Done (" in body:
                done = True
                break
        except FileNotFoundError:
            pass
        time.sleep(3)
    # 等内核探测完成（最多再 300s）
    probed = False
    if done:
        deadline2 = time.time() + 300
        while time.time() < deadline2:
            if proc.poll() is not None:
                break
            try:
                with open(os.path.join(stage, "nexus-loader.log"), errors="replace") as f:
                    body = f.read()
                if "NEXUS-ROUND-SUMMARY" in body:
                    probed = True
                    break
            except FileNotFoundError:
                pass
            time.sleep(3)
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(15)
        except subprocess.TimeoutExpired:
            proc.kill()
    out.close()

    boot_log = open(os.path.join(pack_dir, "boot.log"), errors="replace").read()
    loader_log = ""
    try:
        loader_log = open(os.path.join(stage, "nexus-loader.log"), errors="replace").read()
    except FileNotFoundError:
        pass
    import re
    def count(marker, text):
        return len(re.findall(marker, text))
    loaded = count(r'"verdict": "NEXUS_LOADED"', loader_log) or count(r'verdict=NEXUS_LOADED', loader_log)
    functional = count(r'"verdict": "FUNCTIONAL_VERIFIED"', loader_log)
    failed = count(r'"verdict": "FAILED_DIAGNOSED"', loader_log)
    isolated = count(r'"verdict": "RECOGNIZED_ISOLATED"', loader_log) + count(r'"verdict": "ISOLATED_PROBED"', loader_log)
    crash = "Exception in thread \"main\"" in boot_log or "LinkageError" in boot_log[:8000]
    verdict = dict(slug=slug, mods=n, done=done, probed=probed,
                    nexus_loaded=loaded, functional=functional,
                    failed_diagnosed=failed, isolated=isolated,
                    crashed_before_done=crash and not done,
                    verdict="REACHED_DONE" if done else "BOOT_FAILED")
    with open(os.path.join(pack_dir, "verdict.json"), "w") as f:
        json.dump(verdict, f, indent=1, ensure_ascii=False)
    print("   verdict: %s (done=%s probed=%s loaded=%d failed=%d isolated=%d)"
          % (verdict["verdict"], done, probed, loaded, failed, isolated))
PY

# ---------- [3] 汇总 ----------
python3 - <<'PY'
import glob, json, os
rows = [json.load(open(f)) for f in sorted(glob.glob("modpacks/*/verdict.json"))]
manifest = json.load(open("modpacks/manifest.json"))
unavailable = [p for p in manifest["packs"] if p.get("status") not in ("downloaded",)]
summary = dict(total_candidates=len(manifest["packs"]),
               downloaded=len([p for p in manifest["packs"] if p.get("status") == "downloaded"]),
               booted=[r for r in rows if r.get("done")],
               failed=[r for r in rows if not r.get("done")],
               unavailable=[dict(slug=p["slug"], status=p.get("status")) for p in unavailable],
               rows=rows)
with open("results/modpacks_summary.json", "w") as f:
    json.dump(summary, f, indent=1, ensure_ascii=False)
print("=== MODPACK SUMMARY: %d booted / %d downloaded / %d unavailable-or-over-budget ==="
      % (len(summary["booted"]), summary["downloaded"], len(summary["unavailable"])))
for r in rows:
    print("  %-32s %-12s mods=%-4d loaded=%-4d failed=%d"
          % (r["slug"], r["verdict"], r["mods"], r["nexus_loaded"], r["failed_diagnosed"]))
PY
echo "=== MODPACK TEST RUNNER COMPLETE ==="
