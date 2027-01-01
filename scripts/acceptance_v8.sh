#!/usr/bin/env bash
# acceptance_v8.sh — v8 阻塞式真实验收（F7 服务端侧别 + 版本 + F10 状态伪装网关端到端）
# 用法: bash scripts/acceptance_v8.sh <hostVersion>   （缺省 1.21.1）
# R2-11：特征日志断言统一引用 scripts/gate_literals.sh 契约字面量，
#        并全部改为固定字符串匹配（grep -qF，防正则误匹配）。
# R3-1（R2-14 REQUEST 落地）：F12 段新增 OpenGLRendererBridge 自检 main 真实
#        运行 + [F12-GL-MATRIX] 证据断言（java 缺失/类缺失 => FAILED，不 SKIP）。
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
source "$ROOT/scripts/gate_literals.sh"
JDK="${JDK:-/home/z/my-project/jdk17/jdk-17.0.21.1+2}"
# V9.6 R4 集成修复：硬编码 JDK 路径随沙箱回收失效（12:35 混沌 FATAL 根因）。
if [ ! -x "$JDK/bin/java" ]; then
  for __cand in "/home/z/my-project/tools/jdk21" /home/z/my-project/jdk* /usr/lib/jvm/*; do
    if [ -x "${__cand%/}/bin/java" ]; then JDK="${__cand%/}"; break; fi
  done
fi
JAVABIN="$JDK/bin/java"
# R3-1：F12-GL-MATRIX 自检 main 的独立 JVM（服务端主链路仍用 $JAVABIN；
# 自检按约定走 tools/jdk21，可用环境变量 JDK_GL 覆盖）
JDK_GL="${JDK_GL:-/home/z/my-project/tools/jdk21}"
# V9.6 R5 加固：tools/jdk21 随沙箱回收/误删丢失时回退到主 JDK（同 JVM 版本面）。
if [ ! -x "$JDK_GL/bin/java" ]; then
  JDK_GL="$JDK"
fi
JAVABIN_GL="$JDK_GL/bin/java"
F12_GL_MATRIX_OUT="logs/f12_gl_matrix.out"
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
# R5-9：残留态清理补齐——上一轮崩溃若留下 server/crash-reports，会假触发
# [4b] 负面门禁（crash-reports non-empty => FAIL）；F10 产物一并清。
rm -rf server/world server/world_nether server/world_the_end server/libraries \
    server/logs server/usercache.json server/crash-reports
rm -rf nexus-quarantine
rm -f nexus-report.json nexus-loader.log logs/acceptance_run.out "$F12_GL_MATRIX_OUT" \
    logs/f10_gateway.out logs/f10_gateway.pid logs/f10_e2e.out

# ---------- [3] 启动真实服务端（不设 -Dnexus.side：检验启动参数通道） ----------
echo "-- launching real server (no -Dnexus.side: launch-arg channel under test)"
( cd server && exec "$JAVABIN" -Xmx2200M -XX:MaxMetaspaceSize=768m \
    -Dnexus.home="$ROOT" \
    --add-opens java.base/java.lang=ALL-UNNAMED \
    --add-opens java.base/java.net=ALL-UNNAMED \
    -javaagent:"$ROOT/dist/nexus-loader.jar" \
    -jar server.jar nogui < /dev/null > "$ROOT/logs/acceptance_run.out" 2>&1 & echo $! > "$ROOT/server/.pid" )

# R5-9：Done 等待预算可调（ACCEPT_DONE_WAIT_ITERS）。实测 boot ≈1s
# （历史 run: "Done (1.028s)"），旧 240×2s=480s 仅在挂死场景拖慢 CI 失败反馈；
# 降为 90×2s=180s（≈90 倍余量），慢环境可用环境变量放大。
DONE_WAIT_ITERS="${ACCEPT_DONE_WAIT_ITERS:-90}"
DONE=0
for i in $(seq 1 "$DONE_WAIT_ITERS"); do
  if grep -qF "$LIT_SERVER_DONE" logs/acceptance_run.out 2>/dev/null; then DONE=1; break; fi
  if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
  sleep 2
done
if [ "$DONE" != "1" ]; then
  echo "FATAL: server did not reach Done (expect literal '$LIT_SERVER_DONE' in logs/acceptance_run.out; waited ~$((DONE_WAIT_ITERS*2))s, pid=$(cat server/.pid 2>/dev/null || echo '?'))"
  tail -30 logs/acceptance_run.out
  pkill -9 -f "server.jar" 2>/dev/null || true; exit 1
fi
echo "   server Done after ~$((i*2))s"

# ---------- [4] F7/F11/F12 日志断言（直接 grep 文件，零变量捕获竞态） ----------
# R2-11：check 改 grep -qF 固定字符串匹配（旧 grep -q 的 "." 等会当正则通配，
#        如 sun.java.command / baseGameVersion=1.21.1 里的点可被任意字符蒙混）。
A=0; B=0
# R3-1：check 新增可选第 3 参 = 附加 grep 目标文件（F12-GL-MATRIX 自检产物）；
# 不传时目标集与旧版完全一致（logs/acceptance_run.out nexus-loader.log）。
# R5-9：失败诊断增强——FAIL 时打印期望字面量 vs 实际（未命中）+ 目标文件 +
# 可直接复制执行的 diag 命令（含 tail 日志引用），不再只有 check 名。
check() {
  local lit="$1" label="$2" extra="${3:-}"
  if grep -qF "$lit" logs/acceptance_run.out nexus-loader.log ${3:+"$3"} 2>/dev/null; then
    echo "PASS $label"; A=$((A+1))
  else
    echo "FAIL $label"
    echo "  expect(grep -qF): '$lit'  |  actual: NOT FOUND"
    echo "  target files : logs/acceptance_run.out nexus-loader.log${extra:+ $extra}"
    echo "  diag        : grep -nF -- '$lit' logs/acceptance_run.out nexus-loader.log${extra:+ $extra}; tail -50 logs/acceptance_run.out"
    B=$((B+1))
  fi
}
check "$LIT_SIDE_DETECTION" "F7: SIDE-DETECTION-CONFIRMED env=server-dedicated"
check "$LIT_LAUNCH_ARG_EVIDENCE" "F7: launch-arg channel (nogui/server.jar family)"
check "${LIT_BASE_GAME_VERSION_PREFIX}${HOST}" "F7: baseGameVersion=$HOST (dual-channel)"
# V9.2 红线 1：BASE-VERSION 精确断言（禁止 4.5.13 之类 classpath 库版本误报蒙混）
# R2-11：提取改为字面前缀剥离（旧 grep -o 'BASE-VERSION: [^ ]*' 是正则形态）
BV_LINE=$(grep -hF -m1 "$LIT_BASE_VERSION_PREFIX" logs/acceptance_run.out nexus-loader.log 2>/dev/null | head -1)
BV="${BV_LINE#*"$LIT_BASE_VERSION_PREFIX"}"
BV="${BV%% *}"
if [ "$BV" = "$HOST" ]; then
  echo "PASS F7: BASE-VERSION=$BV exact"; A=$((A+1))
else
  echo "FAIL F7: BASE-VERSION='${BV:-<absent>}' != $HOST"; B=$((B+1))
  echo "  expect: exact '$LIT_BASE_VERSION_PREFIX$HOST'  |  actual: '${BV:-<absent>}'"
  echo "  diag  : grep -nF 'BASE-VERSION: ' logs/acceptance_run.out nexus-loader.log; tail -50 logs/acceptance_run.out"
  grep -hF "$LIT_BASE_VERSION_EVIDENCE" logs/acceptance_run.out nexus-loader.log 2>/dev/null | head -10 | sed 's/^/    /'
fi
if grep -qF "$LIT_ENV_STANDALONE" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then
  echo "FAIL F7: env=standalone present"; B=$((B+1))
  echo "  expect: ABSENT '$LIT_ENV_STANDALONE'  |  actual: FOUND at:";
  grep -nF "$LIT_ENV_STANDALONE" logs/acceptance_run.out nexus-loader.log 2>/dev/null | head -3 | sed 's/^/    /'
else echo "PASS F7: no env=standalone"; A=$((A+1)); fi
check "$LIT_F11_TRANSPILER" "F11: transpiler boot evidence"
check "$LIT_F12_OPENGL_BRIDGE" "F12: OpenGL bridge boot evidence"
# R3-1（R2-14 REQUEST 落地）：F12-GL-MATRIX 自检 main 真实运行一次（独立 JVM，
# 输出捕获到 logs/f12_gl_matrix.out），再断言 [F12-GL-MATRIX] 证据行；
# java 不存在 / 类缺失 → 输出无证据行 → check 判 FAILED（不 SKIP）。
if [ -x "$JAVABIN_GL" ]; then
  "$JAVABIN_GL" -cp "dist/nexus-loader.jar:dist/lib/*" \
      nexus.render.opengl.OpenGLRendererBridge > "$F12_GL_MATRIX_OUT" 2>&1 || true
else
  echo "F12: GL-MATRIX self-test java absent: $JAVABIN_GL" > "$F12_GL_MATRIX_OUT"
fi
check "$LIT_F12_GL_MATRIX" "F12: GL matrix + list-family self-test evidence" "$F12_GL_MATRIX_OUT"
# R5 集成：presence 分片语义门——mojmap 宿主注册（INSTALLED）或 obf 宿主显式
# 降级到版本化捕获分片（SKIPPED）。两者之一必须出现；都缺失才是 FAIL。
if grep -qF "$LIT_PRESENCE_MIXINS" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then
  echo "PASS F7: presence mixins installed"; A=$((A+1))
elif grep -qF "presence mixins SKIPPED (obfuscated host=" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then
  echo "PASS F7: presence mixins skipped on obf host (versioned capture shard active)"; A=$((A+1))
else
  echo "FAIL F7: presence mixins neither INSTALLED nor obf-SKIPPED"; B=$((B+1))
  echo "  expect: '$LIT_PRESENCE_MIXINS' or 'presence mixins SKIPPED (obfuscated host=' |  actual: NOT FOUND"
  echo "  diag: grep -nF 'presence mixins' logs/acceptance_run.out nexus-loader.log | head -5; tail -50 logs/acceptance_run.out"
fi

# ---------- [4b] V9.6 红线 3：负面门禁（零容忍，固定字符串匹配） ----------
# 任何 VerifyError / APPLICATION_ERROR，或被测实例 crash-reports 非空 → FAILED
# R2-11：旧 grep -qE "VerifyError|APPLICATION_ERROR" 改为逐字面量 grep -qF
NEG_TRIPPED=0
NEG_HIT=""
for NEG in "${NEGATIVE_MARKERS[@]}"; do
  if grep -qF "$NEG" logs/acceptance_run.out nexus-loader.log 2>/dev/null; then NEG_HIT="$NEG"; break; fi
done
if [ -n "$NEG_HIT" ]; then
  echo "FAIL $LIT_NEGATIVE_GATE: $NEG_HIT present in acceptance logs"; B=$((B+1)); NEG_TRIPPED=1
  echo "  expect: ABSENT '$NEG_HIT'  |  actual: FOUND at:"
  grep -nF -- "$NEG_HIT" logs/acceptance_run.out nexus-loader.log 2>/dev/null | head -5 | sed 's/^/    /'
  echo "  diag: tail -80 logs/acceptance_run.out nexus-loader.log | tail -60"
else
  echo "PASS $LIT_NEGATIVE_GATE: no ${LIT_VERIFY_ERROR}/${LIT_APPLICATION_ERROR} in acceptance logs"; A=$((A+1))
fi
if [ -d server/crash-reports ] && [ -n "$(ls -A server/crash-reports 2>/dev/null)" ]; then
  echo "FAIL $LIT_NEGATIVE_GATE: server crash-reports non-empty ($(ls -A server/crash-reports | wc -l) files)"; B=$((B+1)); NEG_TRIPPED=1
  echo "  diag: ls -lt server/crash-reports | head -5; tail -100 server/crash-reports/$(ls -t server/crash-reports 2>/dev/null | head -1)"
else
  echo "PASS $LIT_NEGATIVE_GATE: crash-reports empty"; A=$((A+1))
fi
# BASE-VERSION 精确匹配已在上方 [4] 断言（缺省宿主 = 1.21.1，检测值必须精确相等）

# ---------- [5] F10 状态伪装网关端到端（真实 socket 双端对账） ----------
GW_PORT=25564
( exec "$JAVABIN" -cp "dist/nexus-loader.jar" nexus.net.ProtocolSpoofingHandler \
    --spoof-run $GW_PORT 25565 753 1.16.5 > logs/f10_gateway.out 2>&1 & echo $! > logs/f10_gateway.pid )
sleep 3
python3 - <<'PY' > logs/f10_e2e.out 2>&1
import json, socket, struct, sys, time

def status_ping_retry(port, tries, wait):
    # R5-9：网关 JVM 绑定竞态防护——连接被拒/超时按 tries 次重试（假失败消除）
    last = None
    for _ in range(tries):
        try:
            return status_ping(port)
        except Exception as e:
            last = e
            time.sleep(wait)
    raise last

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

direct = status_ping_retry(25565, 3, 2.0)
via_gw = status_ping_retry(25564, 8, 2.0)
print("DIRECT  = %s / %s" % (direct["version"]["name"], direct["version"]["protocol"]))
print("VIA_GW  = %s / %s" % (via_gw["version"]["name"], via_gw["version"]["protocol"]))
ok_name = via_gw["version"]["name"] == "1.16.5"
ok_proto = via_gw["version"]["protocol"] == 753
ok_motd = via_gw.get("description") is not None
print("SPOOF-NAME %s | SPOOF-PROTO %s | MOTD-PASSTHROUGH %s => %s"
      % (ok_name, ok_proto, ok_motd, "PASS" if (ok_name and ok_proto and ok_motd) else "FAIL"))
sys.exit(0 if (ok_name and ok_proto and ok_motd) else 1)
PY
if [ $? -eq 0 ]; then echo "PASS F10: spoof gateway E2E (1.21.1/767 -> presented 1.16.5/753)"; A=$((A+1)); else echo "FAIL F10: spoof gateway E2E"; B=$((B+1)); cat logs/f10_e2e.out; echo "  diag: tail -20 logs/f10_gateway.out (gateway JVM output; pid file logs/f10_gateway.pid)"; fi
pkill -f "spoof-run" 2>/dev/null || true

# ---------- [6] 停止 + 汇总 ----------
echo "stop" > /dev/null
pkill -f "server.jar" 2>/dev/null || true
sleep 2
pkill -9 -f "server.jar" 2>/dev/null || true
mkdir -p results/acceptance_v8
cp logs/acceptance_run.out logs/f10_gateway.out logs/f10_e2e.out "$F12_GL_MATRIX_OUT" nexus-loader.log \
    results/acceptance_v8/ 2>/dev/null || true
echo ""
echo "=== ACCEPTANCE SUMMARY: PASS=$A FAIL=$B ==="
[ "$B" = "0" ] && echo "ACCEPTANCE_V8: ALL PASS" || echo "ACCEPTANCE_V8: FAILURES PRESENT"
# V9.6 红线 3：负面门禁摘要行（与 master_test_runner_v8.sh 同构；R2-11 走契约字面量）
if [ "$NEG_TRIPPED" = "1" ]; then
  echo "$LIT_NEGATIVE_GATE_TRIPPED_PREFIX (${LIT_VERIFY_ERROR}/${LIT_APPLICATION_ERROR} or crash-reports non-empty)"
else
  echo "$LIT_NEGATIVE_GATE_OK"
fi
exit $([ "$B" = "0" ] && echo 0 || echo 1)
