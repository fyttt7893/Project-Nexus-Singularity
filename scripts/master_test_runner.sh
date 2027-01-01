#!/usr/bin/env bash
# master_test_runner.sh v3 — 10 × 16 全生态跨版本混沌测试主控（真实执行，无模拟）
#
# 每轮：
#   1. fetch_round.py 严格配额抓取 16 个 Mod/Plugin（Modrinth API，SHA1 交叉校验）
#   2. 从宿主池 [1.16.5, 1.18.2, 1.20.4, 1.21.1, 24w06a] 随机选基准宿主
#   3. 真实启动 JVM：java -javaagent:nexus-loader.jar -jar server.jar nogui
#   4. 等待 Done + 内核探测完成（NEXUS-ROUND-SUMMARY）
#   5. RCON 真实功能验收（list / nexus-verify / 各 mod 命令分发）
#   6. 归档 results/round_N/{latest.log, nexus-loader.log, nexus-report.json, manifest, rcon.log, run.out}
#   7. verify_round.py 三源交叉判定
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/my-project/work/jdk21}"
ROUNDS="${ROUNDS:-10}"
HOSTS=(1.16.5 1.18.2 1.20.4 1.21.1 24w06a)
RCON_PORT=25575
RCON_PASS="nexusrcon"

cd "$ROOT"
mkdir -p logs server mods plugins data/mappings results
export JDK

echo "===== NEXUS MASTER TEST RUNNER v3 (10x16 full ecosystem chaos) ====="
echo "engine: $(git log --oneline -1 2>/dev/null || echo no-git)"
echo "start:  $(date -u +%FT%TZ)"

echo "-- [0/3] 一次性资产预取（映射/版本清单，SHA1 校验）"
python3 scripts/prepare_assets.py || { echo "FATAL: assets"; exit 2; }

rm -f results/summary.csv
echo "round,idx,file,loader,mc,report_verdict,cmd,cmd_ok,status" > results/summary.csv

for ROUND in $(seq 1 "$ROUNDS"); do
  RND=$(printf "%02d" "$ROUND")
  # 宿主随机选择（种子=日期+轮次，可复现）
  RANDOM=$(( $(date +%s) % 32768 + ROUND * 7919 ))
  HOST=${HOSTS[$((RANDOM % ${#HOSTS[@]}))]}

  echo ""
  echo "===== ROUND $RND (host=$HOST) ====="
  RDIR="results/round_${ROUND}"
  mkdir -p "$RDIR"

  echo "-- [1/7] 严格配额抓取 16 槽位"
  if ! python3 scripts/fetch_round.py "$ROUND"; then
    echo "FATAL: fetch failed for round $RND"
    echo "$RND fetch-failed" >> results/failures.txt
    continue
  fi

  # 引擎验收载体（不计 16 配额）：nexus-verifier 的 11 块 getMaterial() 跨版本翻译链
  cp dist/nexus-verifier.jar mods/nexus-verifier.jar
  echo "-- [2/7] 宿主 server.jar（$HOST，真实下载 + SHA1）"
  python3 - "$HOST" <<'PY'
import hashlib, json, os, sys, urllib.request
ver = sys.argv[1]
root = os.getcwd()
man = json.load(open(os.path.join(root, "data", "version_manifest_v2.json")))
url = next((v["url"] for v in man["versions"] if v["id"] == ver), None)
assert url, "version not in manifest: " + ver
det = os.path.join(root, "data", "version_details", ver + ".json")
d = json.load(open(det)) if os.path.isfile(det) else json.load(urllib.request.urlopen(url))
srv = d["downloads"]["server"]
dest = os.path.join(root, "server", "server-%s.jar" % ver)
if os.path.isfile(dest) and hashlib.sha1(open(dest, "rb").read()).hexdigest() == srv["sha1"]:
    print("server.jar %s cached sha1-OK" % ver)
else:
    req = urllib.request.Request(srv["url"], headers={"User-Agent": "NexusLoader/3.0"})
    data = urllib.request.urlopen(req, timeout=600).read()
    got = hashlib.sha1(data).hexdigest()
    assert got == srv["sha1"], "sha1 mismatch %s" % got
    open(dest, "wb").write(data)
    print("server.jar %s downloaded %d bytes sha1-OK" % (ver, len(data)))
import shutil
shutil.copyfile(dest, os.path.join(root, "server", "server.jar"))
PY
  [ $? -ne 0 ] && { echo "FATAL: server jar"; continue; }

  echo "-- [3/7] eula / server.properties（RCON 开启）"
  echo "eula=true" > eula.txt
  cat > server.properties <<EOF
online-mode=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=5
motd=NexusLoader Chaos Round $RND
enable-rcon=true
rcon.port=$RCON_PORT
rcon.password=$RCON_PASS
max-tick-time=-1
EOF
  echo "$HOST" > server/BASE_VERSION
  rm -rf world world_nether world_the_end usercache.json nexus-quarantine nexus-remapped
  rm -f nexus-report.json nexus-loader.log logs/latest.log logs/round_${RND}_run.out

  echo "-- [4/7] 启动真实服务端 JVM"
  rm -f server/console.in
  mkfifo server/console.in
  ( exec java -Xmx1300M -Dnexus.home="$ROOT" \
      --add-opens java.base/java.lang=ALL-UNNAMED \
      --add-opens java.base/java.net=ALL-UNNAMED \
      -javaagent:"$ROOT/dist/nexus-loader.jar" \
      -jar server/server.jar nogui < server/console.in > logs/round_${RND}_run.out 2>&1 & echo $! > server/.pid )
  sleep 2
  exec 3> server/console.in

  echo "-- [5/7] 等待 Done（最长 420s）+ 探测完成（最长 300s）"
  DONE=0
  for i in $(seq 1 210); do
    if grep -q "Done (" logs/round_${RND}_run.out logs/latest.log 2>/dev/null; then DONE=1; break; fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
  done
  if [ "$DONE" != "1" ]; then
    echo "FATAL: server did not reach Done in 420s"
    tail -30 logs/round_${RND}_run.out
    echo "stop" >&3 2>/dev/null || true; exec 3>&-
    pkill -9 -f "server.jar" 2>/dev/null || true
    echo "$RND no-done host=$HOST" >> results/failures.txt
    cp logs/round_${RND}_run.out "$RDIR/" 2>/dev/null || true
    continue
  fi
  echo "   server Done after ~$((i*2))s"
  SUMMARY=0
  for j in $(seq 1 150); do
    if grep -q "NEXUS-ROUND-SUMMARY" nexus-loader.log 2>/dev/null; then SUMMARY=1; break; fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
  done
  echo "   probes summary: $SUMMARY (waited ~$((j*2))s)"

  echo "-- [6/7] RCON 真实功能验收"
  sleep 5
  CMDS="list nexus-verify"
  for c in $(python3 -c "
import json,sys
d=json.load(open('data/round_v3_${RND}.json'))
print(' '.join(s['cmd'] for s in d['slots'] if s.get('cmd')))"); do
    CMDS="$CMDS $c"
  done
  python3 scripts/rcon_client.py 127.0.0.1 $RCON_PORT "$RCON_PASS" $CMDS > "$RDIR/rcon.log" 2>&1 \
    || echo "   RCON session failed (see rcon.log)"
  head -6 "$RDIR/rcon.log"

  echo "-- [7/7] 优雅停止 + 归档"
  echo "stop" >&3; exec 3>&-
  for i in $(seq 1 45); do
    kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null || break
    sleep 2
  done
  pkill -9 -f "server.jar" 2>/dev/null || true

  cp logs/latest.log "$RDIR/latest.log" 2>/dev/null || cp logs/round_${RND}_run.out "$RDIR/latest.log"
  cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
  cp nexus-loader.log "$RDIR/nexus-loader.log" 2>/dev/null || true
  cp nexus-report.json "$RDIR/nexus-report.json" 2>/dev/null || true
  cp "data/round_v3_${RND}.json" "$RDIR/slots.json" 2>/dev/null || true
  cp "data/round_v3_${RND}_manifest.csv" "$RDIR/manifest.csv" 2>/dev/null || true
  cp server.properties "$RDIR/" 2>/dev/null || true
  echo "host=$HOST" > "$RDIR/host.txt"

  # V9.6 收紧（历史宽松分支）：旧实现 `verify_round | tee` 吞掉退出码且脚本
  # 恒 exit 0——现捕获 PIPESTATUS 并记入 failures（对齐 v8 红线 5）。
  VR_RC=0
  python3 scripts/verify_round.py "$ROUND" | tee "$RDIR/verify.txt" || VR_RC=${PIPESTATUS[0]}
  if [ "$VR_RC" != "0" ]; then
    echo "FATAL: verify_round exit $VR_RC for round $RND"
    echo "$RND verify-round-rc=$VR_RC host=$HOST" >> results/failures.txt
  fi
  echo "===== ROUND $RND FINISHED (host=$HOST) ====="
done

echo ""
echo "===== MASTER SUMMARY (10x16) ====="
python3 - <<'PY'
import csv, os
rows = list(csv.DictReader(open(os.path.join("results", "summary.csv"))))
total = len(rows)
fn = sum(1 for r in rows if r["status"] == "FUNCTIONAL")
ld = sum(1 for r in rows if r["status"] == "LOADED")
fl = sum(1 for r in rows if r["status"] == "FAILED")
print("total slots verified: %d" % total)
print("FUNCTIONAL: %d  LOADED: %d  FAILED: %d" % (fn, ld, fl))
by = {}
for r in rows:
    k = r["loader"]
    a = by.setdefault(k, [0, 0, 0])
    if r["status"] == "FUNCTIONAL": a[0] += 1
    elif r["status"] == "LOADED": a[1] += 1
    else: a[2] += 1
for k in sorted(by):
    f, l, x = by[k]
    print("  %-9s functional=%d loaded=%d failed=%d" % (k, f, l, x))
PY
echo "end:    $(date -u +%FT%TZ)"
echo "===== MASTER TEST RUNNER COMPLETE ====="
# V9.6 红线 5（对齐 v8）：存在任何失败即非零退出（旧实现恒 exit 0）
if [ -s results/failures.txt ]; then
  echo "MASTER v3: FAILURES PRESENT ($(wc -l < results/failures.txt) 条)，退出码 1"
  exit 1
fi
FAILED_ROWS=$(python3 -c "import csv;print(sum(1 for r in csv.DictReader(open('results/summary.csv')) if r.get('status')=='FAILED'))" 2>/dev/null || echo 0)
if [ "${FAILED_ROWS:-0}" -gt 0 ]; then
  echo "MASTER v3: FAILED mod rows=$FAILED_ROWS，退出码 1"
  exit 1
fi
exit 0
