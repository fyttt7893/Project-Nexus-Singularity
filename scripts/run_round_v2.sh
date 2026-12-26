#!/usr/bin/env bash
# 真实轮次运行器 v2：vanilla 宿主 + 引擎 + BukkitKernel + 控制台功能验收
# 用法: bash scripts/run_round_v2.sh <round_no> [base_version]
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/jdks/jdk21}"
N="${1:?round number required}"
BASE="${2:-1.20.4}"
RND=$(printf "%02d" "$N")
cd "$ROOT"
mkdir -p logs server mods plugins data/mappings

echo "===== NEXUS ROUND $RND (base=$BASE) ====="

echo "-- [0/7] 僵尸进程防护"
pkill -f "minecraft_server" 2>/dev/null && sleep 3
pgrep -fa "java.*server.jar" | head -2 || true

echo "-- [1/7] 抓取 16 槽位清单（精确文件名+SHA1）"
if [ ! -f "data/round_v2_${RND}.json" ]; then
  python3 scripts/fetch_round_v2.py "$N"
elif ! python3 - "$RND" <<'PY'
import json, os, sys
rnd = sys.argv[1]
d = json.load(open("data/round_v2_%s.json" % rnd))
missing = [s["file"] for s in d["slots"]
           if not os.path.isfile(os.path.join("mods", s["file"]))
           and not os.path.isfile(os.path.join("plugins", s["file"]))
           and not os.path.isfile(os.path.join("data", "plugin_recon", s["file"]))]
sys.exit(1 if missing else 0)
PY
then
  echo "   槽位文件缺失，重新抓取"
  rm -f "data/round_v2_${RND}.json"
  python3 scripts/fetch_round_v2.py "$N"
else
  python3 - "$RND" <<'PY'
import json, os, shutil, hashlib, sys
rnd = sys.argv[1]
root = os.getcwd()
d = json.load(open("data/round_v2_%s.json" % rnd))
for dd in ("mods", "plugins"):
    for f in os.listdir(dd):
        if f.endswith(".jar"):
            os.remove(os.path.join(dd, f))
def sha1(p):
    return hashlib.sha1(open(p, "rb").read()).hexdigest()
missing = []
for s in d["slots"]:
    if s["source"] == "nexus-build":
        shutil.copyfile(os.path.join(root, "dist", "nexus-verifier.jar"), os.path.join("mods", s["file"]))
        continue
    src_pool = os.path.join(root, "data", "plugin_recon", s["file"])
    if os.path.isfile(src_pool):
        shutil.copyfile(src_pool, os.path.join("plugins", s["file"]))
    elif os.path.isfile(os.path.join(root, "mods", s["file"])):
        pass  # fabric：上一轮已在 mods（fetch 脚本已重新放置）
    else:
        missing.append(s["file"])
print("restored round %s slots=%d missing=%s" % (rnd, len(d["slots"]), missing))
PY
fi

echo "-- [2/7] 宿主服务端 jar（真实下载 + SHA1 校验）"
python3 - "$BASE" <<'PY'
import hashlib, json, os, sys, urllib.request
ver = sys.argv[1]
root = os.getcwd()
details = os.path.join(root, "data", "version_details", ver + ".json")
if not os.path.isfile(details):
    man = json.load(urllib.request.urlopen(
        "https://launchermeta.mojang.com/mc/game/version_manifest.json", timeout=60))
    for v in man["versions"]:
        if v["id"] == ver:
            d = json.load(urllib.request.urlopen(v["url"], timeout=60))
            os.makedirs(os.path.dirname(details), exist_ok=True)
            json.dump(d, open(details, "w"))
            break
d = json.load(open(details))
srv = d["downloads"]["server"]
dest = os.path.join(root, "server", "server-%s.jar" % ver)
os.makedirs(os.path.dirname(dest), exist_ok=True)
if os.path.isfile(dest) and hashlib.sha1(open(dest, "rb").read()).hexdigest() == srv["sha1"]:
    print("server.jar %s cached sha1-OK" % ver)
else:
    data = urllib.request.urlopen(urllib.request.Request(srv["url"], headers={"User-Agent": "NexusLoader/1.0"}), timeout=300).read()
    got = hashlib.sha1(data).hexdigest()
    assert got == srv["sha1"], "sha1 mismatch: %s != %s" % (got, srv["sha1"])
    open(dest, "wb").write(data)
    print("server.jar %s downloaded %d bytes sha1-OK" % (ver, len(data)))
link = os.path.join(root, "server", "server.jar")
import shutil
shutil.copyfile(dest, link)
print("server.jar <- server-%s.jar" % ver)
PY

echo "-- [3/7] 宿主官方映射（引擎数据源）"
if [ ! -f "data/mappings/${BASE}_server_mappings.txt" ]; then
  python3 scripts/fetch_mappings.py "$BASE" > /dev/null 2>&1 || true
fi
ls -la "data/mappings/${BASE}_server_mappings.txt" 2>/dev/null || echo "FATAL: mappings missing"

echo "-- [4/7] eula / server.properties（服务端 cwd = ROOT）"
echo "eula=true" > eula.txt
if [ ! -f server.properties ]; then
  printf 'online-mode=false\nlevel-type=minecraft\\:flat\ngenerate-structures=false\nspawn-protection=0\nview-distance=4\nsimulation-distance=4\nmax-players=5\nmotd=NexusLoader Chaos Round\n' > server.properties
fi
echo "$BASE" > server/BASE_VERSION
rm -rf world world_nether world_the_end usercache.json libraries versions 2>/dev/null

echo "-- [5/7] 启动真实服务端 JVM（-javaagent + 控制台 FIFO）"
rm -f server/console.in logs/latest.log logs/round_${RND}_run.out
mkfifo server/console.in
# 服务端以 FIFO 为 stdin（唯一读者）：控制台线程真实读取命令
( exec java -Xmx1400M -Dnexus.home="$ROOT" \
    --add-opens java.base/java.lang=ALL-UNNAMED \
    --add-opens java.base/java.net=ALL-UNNAMED \
    -javaagent:"$ROOT/dist/nexus-loader.jar" \
    -jar server/server.jar nogui < server/console.in > logs/round_${RND}_run.out 2>&1 & echo $! > server/.pid )
sleep 2
exec 3> server/console.in   # 保持 FIFO 打开（写端）

echo "-- [6/7] 等待 Done（最长 420s）"
DONE=0
for i in $(seq 1 210); do
  if grep -q "Done (" logs/round_${RND}_run.out logs/latest.log 2>/dev/null; then DONE=1; break; fi
  if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
  sleep 2
done
if [ "$DONE" != "1" ]; then
  echo "FATAL: server did not reach Done in 420s"
  echo "stop" >&3 2>/dev/null || true
  exec 3>&-
  tail -40 logs/round_${RND}_run.out
  exit 1
fi
echo "   server reached Done after ~$((i*2))s"

sleep 8   # 等内核探测线程（mods 扫描/翻译/Bukkit 生命周期）跑完

echo "-- [7/7] 控制台功能验收（真实 Brigadier 分发链）"
for cmd in "nexus-verify" "rmotd" "serverredirect" "literallynothing"; do
  echo "   >> console: $cmd"
  echo "$cmd" >&3
  sleep 3
done
sleep 6

echo "-- 优雅停止"
echo "stop" >&3
exec 3>&-
for i in $(seq 1 30); do
  if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
  sleep 2
done
pkill -9 -f "server.jar" 2>/dev/null || true

echo "-- 证据保存"
cp logs/latest.log logs/round_${RND}_latest.log 2>/dev/null || true 2>/dev/null || cp logs/round_${RND}_run.out logs/round_${RND}_latest.log
cp nexus-loader.log logs/round_${RND}_loader.log 2>/dev/null || true
cp nexus-report.json logs/round_${RND}_report.json 2>/dev/null || true

echo "-- 功能验收统计"
python3 - "$RND" <<'PY'
import json, os, re, sys
rnd = sys.argv[1]
slots = json.load(open("data/round_v2_%s.json" % rnd))["slots"]
latest = ""
for f in ("logs/round_%s_latest.log" % rnd, "logs/round_%s_run.out" % rnd):
    if os.path.isfile(f):
        latest += open(f, encoding="utf-8", errors="replace").read()
loader = ""
if os.path.isfile("logs/round_%s_loader.log" % rnd):
    loader = open("logs/round_%s_loader.log" % rnd, encoding="utf-8", errors="replace").read()
alltext = latest + loader
print("%-46s %-22s %s" % ("file", "verdict", "functional-check"))
ok = 0
for s in slots:
    hit = s["expect_log"] in alltext
    loaded = ("Loaded successfully: " + s["file"]) in alltext
    verdict = "FUNCTIONAL" if hit else ("LOADED" if loaded else "FAILED")
    if hit:
        ok += 1
    print("%-46s %-22s %s" % (s["file"], verdict, s["expect_log"][:40]))
print("FUNCTIONAL %d/%d" % (ok, len(slots)))
PY
echo "===== ROUND $RND FINISHED ====="
