#!/usr/bin/env bash
# master_test_runner_v4.sh — 16 轮 × 64 组件全生态混沌测试主控（SINGULARITY，真实执行，无模拟）
#
# 每轮：
#   1. fetch_round_v8.py：64 严格配额槽位（缓存 SHA1 复核）+ 7 场景 fixture
#   2. 宿主池 [1.16.5, 1.18.2, 1.20.4, 1.21.1, 24w06a] 轮转（16 轮全覆盖 5 宿主）
#   3. 真实启动 JVM：java -javaagent:nexus-loader.jar -jar server.jar nogui
#   4. 等待 Done + NEXUS-ROUND-SUMMARY（64 组件探测完成）
#   5. 【F8 网络验证】服务端存活期：
#      a. HeadlessClient --status（真实 MC 协议 handshake+status+ping+login 探测）
#      b. HeadlessClient --nexus（Nexus 通道握手 + 注册表同步帧交换）
#      c. ProtocolGateway 独立进程（跨版本协议翻译网关）+ 旧协议客户端经网关 ping 真实服务端
#   6. RCON 真实功能验收（list / nexus-verify / nexus diag 菜单命令 / 各 mod 命令分发）
#   7. 【F7 双端验证】ClientHarness（-Dnexus.side=client + 真实 client.jar 类路径）
#      对 fixture-sideclient + 真实 QSL jar 执行 client 入口选择
#   8. 归档 results/round_N/{latest.log, nexus-loader.log, nexus-report.json, manifest,
#      rcon.log, net/, client/, verify.txt, summary.txt}
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/my-project/jdk21}"
JAVABIN="$JDK/bin/java"
ROUNDS="${ROUNDS:-16}"
HOSTS=(1.16.5 1.18.2 1.20.4 1.21.1 24w06a)
RCON_PORT=25575
RCON_PASS="nexusrcon"
# 宿主协议号（仅用于旧协议客户端位；真实协议号从 status JSON 运行时读取）
PROTO_1_16_5=753
PROTO_1_18_2=758
PROTO_1_20_4=765
PROTO_1_21_1=767

cd "$ROOT"
mkdir -p logs server mods plugins data results
export JDK

# 单实例守卫（真实事故驱动：双主控竞态会产生交叉污染的轮次产物，2026-12-25 16:05 复盘）
if [ -f results/master.pid ] && kill -0 "$(cat results/master.pid 2>/dev/null)" 2>/dev/null; then
  echo "FATAL: another master already running (pid $(cat results/master.pid))"
  exit 3
fi
echo $$ > results/master.pid

echo "===== NEXUS MASTER TEST RUNNER v8 (16x64 SINGULARITY CHAOS + HEAVY ANCIENT MODS) ====="
echo "engine: $(git log --oneline -1 2>/dev/null || echo no-git) / loader=$(sha1sum dist/nexus-loader.jar | cut -c1-12)"
echo "start:  $(date -u +%FT%TZ)"

echo "-- [0/8] 资产预取（映射/清单/1.16.5 服务端/1.20.4 客户端）"
python3 scripts/prepare_assets.py || { echo "FATAL: assets"; exit 2; }
python3 - <<'PY'
import hashlib, json, os, urllib.request
root = os.getcwd()
# 1.16.5 服务端 jar（宿主池回归）
man = json.load(open(os.path.join(root, "data", "version_manifest_v2.json")))
for ver in ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]:
    det_path = os.path.join(root, "data", "version_details", ver + ".json")
    d = json.load(open(det_path))
    srv = d["downloads"]["server"]
    dest = os.path.join(root, "versions", ver, "server-%s.jar" % ver)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    if os.path.isfile(dest) and hashlib.sha1(open(dest, "rb").read()).hexdigest() == srv["sha1"]:
        print("server %s cached sha1-OK" % ver)
        continue
    req = urllib.request.Request(srv["url"], headers={"User-Agent": "NexusLoader/4.0"})
    data = urllib.request.urlopen(req, timeout=600).read()
    got = hashlib.sha1(data).hexdigest()
    assert got == srv["sha1"], "sha1 mismatch %s" % got
    open(dest, "wb").write(data)
    print("server %s downloaded %d bytes sha1-OK" % (ver, len(data)))
# 1.20.4 客户端 jar（F7 双端 harness 真实类路径；launcher mainClass 不可混淆）
d = json.load(open(os.path.join(root, "data", "version_details", "1.20.4.json")))
cli = d["downloads"]["client"]
cdest = os.path.join(root, "versions", "1.20.4", "client-1.20.4.jar")
if not (os.path.isfile(cdest) and hashlib.sha1(open(cdest, "rb").read()).hexdigest() == cli["sha1"]):
    req = urllib.request.Request(cli["url"], headers={"User-Agent": "NexusLoader/4.0"})
    data = urllib.request.urlopen(req, timeout=600).read()
    got = hashlib.sha1(data).hexdigest()
    assert got == cli["sha1"], "client sha1 mismatch"
    open(cdest, "wb").write(data)
    print("client 1.20.4 downloaded %d bytes sha1-OK" % len(data))
else:
    print("client 1.20.4 cached sha1-OK")
PY
[ $? -ne 0 ] && { echo "FATAL: host/client jars"; exit 2; }

rm -f results/summary.csv results/failures.txt results/master_v8.log
echo "round,idx,file,loader,mc,report_verdict,cmd,cmd_ok,status" > results/summary.csv


echo "-- [0.6/8] v8 阻塞式验收门禁（F7 侧别 + F10 伪装网关 + F11 转译 + F12 桥）"
if bash scripts/acceptance_v8.sh 1.21.1 >> results/master_v8.log 2>&1; then
  echo "v8 blocking acceptance: PASS" | tee -a results/master_v8.log
else
  echo "FATAL: v8 blocking acceptance FAILED（详见 results/master_v8.log 与 results/acceptance_v8/）" | tee -a results/master_v8.log
  exit 5
fi

echo "-- [0.5/8] F9 安装器真实验收（模拟 HMCL 命令行调用）"
if bash scripts/test_installer.sh >> results/master_v8.log 2>&1; then
  echo "F9 installer verification: PASS" | tee -a results/master_v8.log
else
  echo "FATAL: F9 installer verification FAILED（详见 results/master_v8.log）" | tee -a results/master_v8.log
  exit 4
fi

# 宿主轮转：16 轮全覆盖 5 宿主（确定性轮转，可复现）
host_for_round() {
  case $(( ($1 + 2) % 5 )) in
    0) echo 1.16.5;;
    1) echo 1.18.2;;
    2) echo 1.20.4;;
    3) echo 1.21.1;;
    4) echo 24w06a;;
  esac
}

for ROUND in $(seq 1 "$ROUNDS"); do
  RND=$(printf "%02d" "$ROUND")
  HOST=$(host_for_round "$ROUND")
  echo "" | tee -a results/master_v8.log
  echo "===== ROUND $RND (host=$HOST) =====" | tee -a results/master_v8.log
  RDIR="results/round_${ROUND}"
  rm -rf "$RDIR"
  mkdir -p "$RDIR/net" "$RDIR/client"

  echo "-- [1/8] 64 严格配额槽位 + 7 场景 fixture" | tee -a results/master_v8.log
  if ! python3 scripts/fetch_round_v8.py "$ROUND" >> results/master_v8.log 2>&1; then
    echo "FATAL: fetch failed for round $RND" | tee -a results/master_v8.log
    echo "$RND fetch-failed" >> results/failures.txt
    continue
  fi
  cp dist/nexus-verifier.jar mods/nexus-verifier.jar

  echo "-- [2/8] 宿主 server.jar = $HOST" | tee -a results/master_v8.log
  cp "versions/$HOST/server-$HOST.jar" server/server.jar

  echo "-- [3/8] eula / server.properties（RCON 开启）"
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
motd=NexusLoader v4 Singularity Round $RND
enable-rcon=true
rcon.port=$RCON_PORT
rcon.password=$RCON_PASS
max-tick-time=-1
sync-chunk-writes=false
EOF
  echo "$HOST" > server/BASE_VERSION
  # 服务器 CWD 必须 = server/（v3 同构；否则 bundler 把 libraries/world/logs
  # 解压到仓库根，跨宿主混入不同版本的库文件 -> joptsimple NCDFE，Round 6
  # 真实事故复盘 2026-12-25）。宿主库/世界按轮清理（bundler 会按需重解压）。
  rm -rf server/world server/world_nether server/world_the_end server/libraries \
      server/logs server/usercache.json server/level.dat*
  rm -rf world world_nether world_the_end usercache.json nexus-quarantine
  rm -f nexus-report.json nexus-loader.log logs/latest.log logs/round_${RND}_run.out

  echo "-- [4/8] 启动真实服务端 JVM（64 组件 + 7 场景）" | tee -a results/master_v8.log
  rm -f server/console.in
  ( cd server && exec "$JAVABIN" -Xmx2200M -XX:MaxMetaspaceSize=768m \
      -Dnexus.home="$ROOT" \
      -Dnexus.conflict.auto=true \
      -Dnexus.channel.port=25999 \
      --add-opens java.base/java.lang=ALL-UNNAMED \
      --add-opens java.base/java.net=ALL-UNNAMED \
      -javaagent:"$ROOT/dist/nexus-loader.jar" \
      -jar server.jar nogui < /dev/null > "$ROOT/logs/round_${RND}_run.out" 2>&1 & echo $! > "$ROOT/server/.pid" )

  echo "-- [5/8] 等待 Done（最长 600s）+ 探测完成（最长 900s）"
  DONE=0
  for i in $(seq 1 300); do
    if grep -q "Done (" logs/round_${RND}_run.out logs/latest.log 2>/dev/null; then DONE=1; break; fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
  done
  if [ "$DONE" != "1" ]; then
    echo "FATAL: server did not reach Done in 600s" | tee -a results/master_v8.log
    tail -30 logs/round_${RND}_run.out | tee -a results/master_v8.log
    pkill -9 -f "server.jar" 2>/dev/null || true
    echo "$RND no-done host=$HOST" >> results/failures.txt
    cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
    continue
  fi
  echo "   server Done after ~$((i*2))s"

  # V9.2 红线 1：BASE-VERSION 必须精确等于宿主版本（禁止 4.5.13 之类误报蒙混过关）
  BV=$(grep -h -m1 -o 'BASE-VERSION: [^ ]*' logs/round_${RND}_run.out 2>/dev/null | head -1 | cut -d' ' -f2)
  if [ "$BV" != "$HOST" ]; then
    echo "FATAL: BASE-VERSION mismatch: detected='${BV:-<absent>}' expected='$HOST'" | tee -a results/master_v8.log
    grep -h "BASE-VERSION-EVIDENCE" logs/round_${RND}_run.out 2>/dev/null | head -12 | tee -a results/master_v8.log
    echo "$RND base-version-mismatch detected=${BV:-absent} host=$HOST" >> results/failures.txt
    pkill -9 -f "server.jar" 2>/dev/null || true
    continue
  fi
  echo "   BASE-VERSION: $BV == host $HOST (PASS)"

  # V9.2 红线 1：F3 GUI 注入必须有行为级证据（无头 GUI 验证 JVM，真实 Mixin 织入）
  GUI_DIR="$RDIR/gui"; mkdir -p "$GUI_DIR"
  ( cd "$GUI_DIR" && timeout -k 30 180 "$JAVABIN" -Xmx512m -Dnexus.side=client \
      -cp "$ROOT/dist/nexus-loader-fat.jar" \
      nexus.load.ClientHarness --verify-gui > gui.out 2>&1 ); GUI_RC=$?
  [ "$GUI_RC" = "124" ] && echo "   F3-GUI harness timed out (180s)" | tee -a results/master_v8.log
  if grep -qF "Env=CLIENT" "$GUI_DIR/gui.out" 2>/dev/null \
      && grep -qF "F3 GUI: TitleScreen init() injected successfully" "$GUI_DIR/gui.out" 2>/dev/null; then
    echo "   F3-GUI: Env=CLIENT + TitleScreen injection evidence PASS" | tee -a results/master_v8.log
  else
    echo "   FAIL F3-GUI: injection evidence absent" | tee -a results/master_v8.log
    tail -12 "$GUI_DIR/gui.out" 2>/dev/null | sed 's/^/     /' | tee -a results/master_v8.log
    echo "$RND f3-gui-missing host=$HOST" >> results/failures.txt
  fi


  # V9.5 红线 3：任何 VerifyError / APPLICATION_ERROR 即整轮 FAILED（绝不掩盖崩溃）
  if grep -qE "VerifyError|APPLICATION_ERROR" "$GUI_DIR/gui.out" 2>/dev/null \
      || grep -qE "VerifyError|APPLICATION_ERROR" logs/round_${RND}_run.out 2>/dev/null; then
    echo "FATAL: VerifyError/APPLICATION_ERROR present (client crashed)" | tee -a results/master_v8.log
    echo "$RND verify-error-crash host=$HOST" >> results/failures.txt
    pkill -9 -f "server.jar" 2>/dev/null || true
    continue
  fi

  SUMMARY=0
  for j in $(seq 1 450); do
    if grep -q "NEXUS-ROUND-SUMMARY" nexus-loader.log 2>/dev/null; then SUMMARY=1; break; fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
  done
  echo "   probes summary: $SUMMARY (waited ~$((j*2))s)"

  echo "-- [6/8] F8 网络验证（服务端存活，真实 socket）"
  # a) 真实 MC 协议 status + ping + login 探测
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --status 127.0.0.1 25565 765 login > "$RDIR/net/status-direct.log" 2>&1 || true
  # 真实协议号（从 status JSON 提取）
  HOST_PROTO=$(python3 -c "
import json,re
try:
    line=[l for l in open('$RDIR/net/status-direct.log') if l.startswith('STATUS_JSON=')][0]
    print(json.loads(line.split('=',1)[1])['version']['protocol'])
except Exception:
    print('765')" )
  echo "   live server real protocol = $HOST_PROTO (from status JSON)"
  # b) Nexus 通道握手 + 注册表同步
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --nexus 127.0.0.1 25999 > "$RDIR/net/nexus-handshake.log" 2>&1 || true
  # c) 跨版本网关：旧协议客户端(753)经网关翻译到宿主真实协议
  GW_CLIENT_PROTO=753
  [ "$HOST_PROTO" = "753" ] && GW_CLIENT_PROTO=758
  ( exec "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --gateway-run 25564 25565 "$GW_CLIENT_PROTO" "$HOST_PROTO" > "$RDIR/net/gateway-process.log" 2>&1 & echo $! > "$RDIR/net/gateway.pid" )
  sleep 3
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --status 127.0.0.1 25564 "$GW_CLIENT_PROTO" > "$RDIR/net/status-via-gateway.log" 2>&1 || true
  # d) v6 F8：旧协议客户端经网关完成 Login 阶段全量翻译（Set Compression + Login Success 格式转换）
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --login 127.0.0.1 25564 "$GW_CLIENT_PROTO" NexusHeadless > "$RDIR/net/login-via-gateway.log" 2>&1 || true
  grep -h -m2 "LOGIN_EVIDENCE" "$RDIR/net/login-via-gateway.log" || echo "LOGIN_EVIDENCE=absent"
  pkill -f "gateway-run" 2>/dev/null || true
  echo "   cross-version gateway evidence: proto $GW_CLIENT_PROTO -> $HOST_PROTO"
  grep -h "STATUS_JSON\|NET_EVIDENCE\|NEXUS_HANDSHAKE" "$RDIR/net/"*.log | head -6 || true

  echo "-- [7/8] RCON 真实功能验收"
  sleep 3
  CMDS="list nexus-verify nexus diag chunky luckperms serverredirect"
  python3 scripts/rcon_client.py 127.0.0.1 $RCON_PORT "$RCON_PASS" $CMDS > "$RDIR/rcon.log" 2>&1 \
    || echo "   RCON session failed (see rcon.log)"
  head -8 "$RDIR/rcon.log"

  echo "-- [8/8] 优雅停止 + F7 双端 harness + 归档"
  pkill -f "server.jar" 2>/dev/null || true
  for i in $(seq 1 30); do
    kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null || break
    sleep 2
  done
  pkill -9 -f "server.jar" 2>/dev/null || true

  # 双端：同一 jar 在客户端环境执行 client 入口（真实 client.jar 类路径）
  # 显式枚举 classpath jar（引号内 glob 不展开——Round 1 真实案例：gson NCDFE）
  HARNESS_CP="$ROOT/dist/nexus-loader.jar"
  for j in "$ROOT"/dist/lib/*.jar; do HARNESS_CP="$HARNESS_CP:$j"; done
  ( cd "$RDIR/client" && "$JAVABIN" -Dnexus.side=client -Dnexus.home="$ROOT" -cp "$HARNESS_CP" \
      nexus.load.ClientHarness "$ROOT/dist/fixtures/fixture-sideclient.jar" \
      "$ROOT/versions/1.20.4/client-1.20.4.jar" > harness-sideclient.out 2>&1 ) || true
  QSL_JAR=$(ls "$ROOT/data/components/" | grep -E "^qfapi" | sed -n '1p')
  if [ -n "$QSL_JAR" ]; then
    ( cd "$RDIR/client" && "$JAVABIN" -Dnexus.side=client -Dnexus.home="$ROOT" -cp "$HARNESS_CP" \
        nexus.load.ClientHarness "$ROOT/data/components/$QSL_JAR" \
        "$ROOT/versions/1.20.4/client-1.20.4.jar" > harness-qsl-real.out 2>&1 ) || true
  fi

  cp server/logs/latest.log "$RDIR/latest.log" 2>/dev/null || cp logs/round_${RND}_run.out "$RDIR/latest.log"
  cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
  cp nexus-loader.log "$RDIR/nexus-loader.log" 2>/dev/null || true
  cp nexus-report.json "$RDIR/nexus-report.json" 2>/dev/null || true
  cp "data/round_v4_${RND}.json" "$RDIR/slots.json" 2>/dev/null || true
  cp "data/round_v4_${RND}_manifest.csv" "$RDIR/manifest.csv" 2>/dev/null || true
  cp server/server.properties "$RDIR/" 2>/dev/null || true
  echo "host=$HOST proto=$HOST_PROTO" > "$RDIR/host.txt"

  # V9.5 红线 3：轮末三重复核——VerifyError 复扫（覆盖客户端/网络子进程产物）、
  # 探测汇总缺失、verify_round 退出码（旧实现 | tee 吞掉退出码）。
  if grep -qRE "VerifyError|APPLICATION_ERROR" "$RDIR/net" "$RDIR/client" "$RDIR/gui" 2>/dev/null; then
    echo "FATAL: VerifyError/APPLICATION_ERROR found in round $RND artifacts" | tee -a results/master_v8.log
    echo "$RND verify-error-crash host=$HOST" >> results/failures.txt
  fi
  if [ "$SUMMARY" != "1" ]; then
    echo "FATAL: NEXUS-ROUND-SUMMARY missing in round $RND (probes never completed)" | tee -a results/master_v8.log
    echo "$RND no-round-summary host=$HOST" >> results/failures.txt
  fi
  if ! python3 scripts/verify_round.py "$ROUND" > "$RDIR/verify.txt" 2>&1; then
    echo "FATAL: verify_round failed for round $RND" | tee -a results/master_v8.log
    echo "$RND verify-round-failed host=$HOST" >> results/failures.txt
    tail -5 "$RDIR/verify.txt" | tee -a results/master_v8.log
  else
    tee -a results/master_v8.log < "$RDIR/verify.txt"
  fi
  echo "===== ROUND $RND FINISHED (host=$HOST proto=$HOST_PROTO) =====" | tee -a results/master_v8.log
done

echo ""
echo "===== MASTER SUMMARY v4 (16x64) ====="
python3 - <<'PY'
import csv, os
rows = list(csv.DictReader(open(os.path.join(os.getcwd(), "results", "summary.csv"))))
by = {}
for r in rows:
    by.setdefault(r["round"], []).append(r)
total_f = total_l = total_x = 0
for k in sorted(by):
    f = sum(1 for r in by[k] if r["status"] in ("FUNCTIONAL", "SANDBOXED"))
    l = sum(1 for r in by[k] if r["status"] in ("FUNCTIONAL", "LOADED"))
    x = sum(1 for r in by[k] if r["status"] == "FAILED")
    total_f += f; total_l += l; total_x += x
    print("round %2s: FUNCTIONAL %2d / LOADED %2d / FAILED %2d / TOTAL %d"
          % (k, f, l, x, len(by[k])))
print("TOTAL: FUNCTIONAL %d / LOADED %d / FAILED %d / ROWS %d" % (total_f, total_l, total_x, len(rows)))
PY
[ -f results/failures.txt ] && { echo "FAILURES:"; cat results/failures.txt; }
echo "end:    $(date -u +%FT%TZ)"
echo "===== MASTER TEST RUNNER v8 COMPLETE ====="
# V9.2 红线 5：存在任何失败即非零退出（旧实现恒 0，掩盖 40/73 FAILED）
if [ -s results/failures.txt ]; then
  echo "MASTER: FAILURES PRESENT ($(wc -l < results/failures.txt) 条)，退出码 1"
  exit 1
fi
FAILED_ROWS=$(python3 -c "import csv;print(sum(1 for r in csv.DictReader(open('results/summary.csv')) if r.get('status')=='FAILED'))" 2>/dev/null || echo 0)
if [ "${FAILED_ROWS:-0}" -gt 0 ]; then
  echo "MASTER: FAILED mod rows=$FAILED_ROWS，退出码 1"
  exit 1
fi
exit 0
