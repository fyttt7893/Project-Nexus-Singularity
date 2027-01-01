#!/usr/bin/env bash
# acceptance_v8.sh — v8 阻塞式真实验收（F7 服务端侧别 + 版本 + F10 状态伪装网关端到端）
# 用法: bash scripts/acceptance_v8.sh <hostVersion>   （缺省 1.21.1）
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/my-project/jdk17/jdk-17.0.21.1+2}"
JAVABIN="$JDK/bin/java"
HOST="${1:-1.21.1}"
cd "$ROOT"
mkdir -p server versions results logs

echo "=== v8 BLOCKING ACCEPTANCE (host=$HOST) ==="

# ---------- [1] 宿主 server.jar（SHA1 校验，缓存复用） ----------
python3 - "$HOST" <<'PY'
import hashlib, json, os, sys, urllib.request
ver = sys.argv[1]
root = os.getcwd()
det = json.load(open(os.path.join(root, "data", "version_details", ver + ".json")))
srv = det["downloads"]["server"]
dest = os.path.join(root, "versions", ver, "server-%s.jar" % ver)
os.makedirs(os.path.dirname(dest), exist_ok=True)
if os.path.isfile(dest) and hashlib.sha1(open(dest, "rb").read()).hexdigest() == srv["sha1"]:
    print("server %s cached sha1-OK" % ver)
else:
    req = urllib.request.Request(srv["url"], headers={"User-Agent": "NexusLoader/8.0"})
    data = urllib.request.urlopen(req, timeout=600).read()
    got = hashlib.sha1(data).hexdigest()
    assert got == srv["sha1"], "sha1 mismatch %s" % got
    open(dest, "wb").write(data)
    print("server %s downloaded %d bytes sha1-OK" % (ver, len(data)))
import shutil
shutil.copyfile(dest, os.path.join(root, "server", "server.jar"))
PY
[ $? -ne 0 ] && { echo "FATAL: server jar"; exit 1; }

# ---------- [2] eula / server.properties / sidecar ----------
echo "eula=true" > server/eula.txt
cat > server/server.properties <<EOF
online-mode=false
server-port=25565
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=5
motd=NexusLoader v8 Acceptance
max-tick-time=-1
sync-chunk-writes=false
EOF
echo "$HOST" > server/BASE_VERSION
rm -rf server/world server/world_nether server/world_the_end server/libraries \
    server/logs server/usercache.json
rm -rf nexus-quarantine
rm -f nexus-report.json nexus-loader.log logs/acceptance_run.out

# ---------- [3] 启动真实服务端（不设 -Dnexus.side：检验启动参数通道） ----------
echo "-- launching real server (no -Dnexus.side: launch-arg channel under test)"
( cd server && exec "$JAVABIN" -Xmx2200M -XX:MaxMetaspaceSize=768m \
    -Dnexus.home="$ROOT" \
    --add-opens java.base/java.lang=ALL-UNNAMED \
    --add-opens java.base/java.net=ALL-UNNAMED \
    -javaagent:"$ROOT/dist/nexus-loader.jar" \
    -jar server.jar nogui < /dev/null > "$ROOT/logs/acceptance_run.out" 2>&1 & echo $! > "$ROOT/server/.pid" )

DONE=0
for i in $(seq 1 240); do
  if grep -q "Done (" logs/acceptance_run.out 2>/dev/null; then DONE=1; break; fi
  if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
  sleep 2
done
if [ "$DONE" != "1" ]; then
  echo "FATAL: server did not reach Done"; tail -30 logs/acceptance_run.out
  pkill -9 -f "server.jar" 2>/dev/null || true; exit 1
fi
echo "   server Done after ~$((i*2))s"

# ---------- [4] F7/F11/F12 日志断言（直接 grep 文件，零变量捕获竞态） ----------
A=0; B=0
check() { if grep -q "$1" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then echo "PASS $2"; A=$((A+1)); else echo "FAIL $2"; B=$((B+1)); fi; }
check "SIDE-DETECTION-CONFIRMED: env=server-dedicated" "F7: SIDE-DETECTION-CONFIRMED env=server-dedicated"
check "launch-arg evidence in sun.java.command" "F7: launch-arg channel (nogui/server.jar family)"
check "baseGameVersion=$HOST" "F7: baseGameVersion=$HOST (dual-channel)"
# V9.2 红线 1：BASE-VERSION 精确断言（禁止 4.5.13 之类 classpath 库版本误报蒙混）
BV=$(grep -h -m1 -o 'BASE-VERSION: [^ ]*' logs/acceptance_run.out 2>/dev/null | head -1 | cut -d' ' -f2)
if [ "$BV" = "$HOST" ]; then
  echo "PASS F7: BASE-VERSION=$BV exact"; A=$((A+1))
else
  echo "FAIL F7: BASE-VERSION='${BV:-<absent>}' != $HOST"; B=$((B+1))
  grep -h "BASE-VERSION-EVIDENCE" logs/acceptance_run.out 2>/dev/null | head -10 | sed 's/^/    /'
fi
if grep -q "env=standalone" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then echo "FAIL F7: env=standalone present"; B=$((B+1)); else echo "PASS F7: no env=standalone"; A=$((A+1)); fi
check "F11-TRANSPILER" "F11: transpiler boot evidence"
check "F12-OPENGL-BRIDGE" "F12: OpenGL bridge boot evidence"
check "presence mixins INSTALLED" "F7: presence mixins installed"

# ---------- [4b] V9.6 红线 3：负面门禁（零容忍） ----------
# 任何 VerifyError / APPLICATION_ERROR，或被测实例 crash-reports 非空 → FAILED
NEG_TRIPPED=0
if grep -qE "VerifyError|APPLICATION_ERROR" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then
  echo "FAIL NEGATIVE-GATE: VerifyError/APPLICATION_ERROR present in acceptance logs"; B=$((B+1)); NEG_TRIPPED=1
else
  echo "PASS NEGATIVE-GATE: no VerifyError/APPLICATION_ERROR in acceptance logs"; A=$((A+1))
fi
if [ -d server/crash-reports ] && [ -n "$(ls -A server/crash-reports 2>/dev/null)" ]; then
  echo "FAIL NEGATIVE-GATE: server crash-reports non-empty ($(ls -A server/crash-reports | wc -l) files)"; B=$((B+1)); NEG_TRIPPED=1
else
  echo "PASS NEGATIVE-GATE: crash-reports empty"; A=$((A+1))
fi
# BASE-VERSION 精确匹配已在上方 [4] 断言（缺省宿主 = 1.21.1，检测值必须精确相等）

# ---------- [5] F10 状态伪装网关端到端（真实 socket 双端对账） ----------
GW_PORT=25564
( exec "$JAVABIN" -cp "dist/nexus-loader.jar" nexus.net.ProtocolSpoofingHandler \
    --spoof-run $GW_PORT 25565 753 1.16.5 > logs/f10_gateway.out 2>&1 & echo $! > logs/f10_gateway.pid )
sleep 3
python3 - <<'PY' > logs/f10_e2e.out 2>&1
import json, socket, struct, sys

def status_ping(port):
    host = b"127.0.0.1"
    hs = b"\x00" + varint(753) + varint(len(host)) + host + struct.pack(">H", port) + varint(1)
    req = b"\x00"
    s = socket.create_connection(("127.0.0.1", port), timeout=8)
    send_frame(s, hs); send_frame(s, req)
    resp = read_frame(s)
    s.close()
    idx = [0]
    def rv(buf):
        v = 0; sh = 0
        while True:
            b = buf[idx[0]]; idx[0] += 1
            v |= (b & 0x7F) << sh
            if not (b & 0x80): return v
            sh += 7
    _pid = rv(resp)
    slen = rv(resp)
    return json.loads(resp[idx[0]:idx[0]+slen].decode())

def varint(n):
    out = b""
    while True:
        if n & ~0x7F == 0:
            return out + bytes([n])
        out += bytes([(n & 0x7F) | 0x80]); n >>= 7
    return out

def send_frame(s, payload):
    s.sendall(varint(len(payload)) + payload)

def read_frame(s):
    def read_varint_sock():
        v = 0; sh = 0
        while True:
            b = s.recv(1)
            if not b: raise EOFError
            v |= (b[0] & 0x7F) << sh
            if not (b[0] & 0x80): return v
            sh += 7
    ln = read_varint_sock()
    data = b""
    while len(data) < ln:
        chunk = s.recv(ln - len(data))
        if not chunk: raise EOFError
        data += chunk
    return data

direct = status_ping(25565)
via_gw = status_ping(25564)
print("DIRECT  = %s / %s" % (direct["version"]["name"], direct["version"]["protocol"]))
print("VIA_GW  = %s / %s" % (via_gw["version"]["name"], via_gw["version"]["protocol"]))
ok_name = via_gw["version"]["name"] == "1.16.5"
ok_proto = via_gw["version"]["protocol"] == 753
ok_motd = via_gw.get("description") is not None
print("SPOOF-NAME %s | SPOOF-PROTO %s | MOTD-PASSTHROUGH %s => %s"
      % (ok_name, ok_proto, ok_motd, "PASS" if (ok_name and ok_proto and ok_motd) else "FAIL"))
sys.exit(0 if (ok_name and ok_proto and ok_motd) else 1)
PY
if [ $? -eq 0 ]; then echo "PASS F10: spoof gateway E2E (1.21.1/767 -> presented 1.16.5/753)"; A=$((A+1)); else echo "FAIL F10: spoof gateway E2E"; B=$((B+1)); cat logs/f10_e2e.out; fi
pkill -f "spoof-run" 2>/dev/null || true

# ---------- [6] 停止 + 汇总 ----------
echo "stop" > /dev/null
pkill -f "server.jar" 2>/dev/null || true
sleep 2
pkill -9 -f "server.jar" 2>/dev/null || true
mkdir -p results/acceptance_v8
cp logs/acceptance_run.out logs/f10_gateway.out logs/f10_e2e.out nexus-loader.log \
    results/acceptance_v8/ 2>/dev/null || true
echo ""
echo "=== ACCEPTANCE SUMMARY: PASS=$A FAIL=$B ==="
[ "$B" = "0" ] && echo "ACCEPTANCE_V8: ALL PASS" || echo "ACCEPTANCE_V8: FAILURES PRESENT"
# V9.6 红线 3：负面门禁摘要行（与 master_test_runner_v8.sh 同构）
if [ "$NEG_TRIPPED" = "1" ]; then
  echo "NEGATIVE-GATE: TRIPPED (VerifyError/APPLICATION_ERROR or crash-reports non-empty)"
else
  echo "NEGATIVE-GATE: OK"
fi
exit $([ "$B" = "0" ] && echo 0 || echo 1)
