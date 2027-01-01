#!/usr/bin/env bash
# dual_end_test_runner.sh — 红线 11：双端（服务端 + 客户端）联合测试 Harness（T2-L）。
#
# 目标：同一模组集在【真实服务端 JVM】与【ClientHarness 无头客户端】两端真实装载，
#       采集 per-mod 判定并联合判定（DUAL_OK / SERVER_ONLY / CLIENT_FAIL / ...），
#       绝不退化为单宿主、单端测试。
#
# 用法:
#   bash scripts/dual_end_test_runner.sh [--hosts 1.16.5,1.18.2,1.20.4,1.21.1,24w06a]
#                                        [--slots 16] [--modset a.jar,b.jar]
#                                        [--dry-run] [--client-host 1.20.4]
#                                        [--timeout-done 600] [--timeout-probe 900]
#                                        [--timeout-client 300]
#
# 流程（真实执行时，每宿主依次）:
#   [0] dual_end_plan.py：模组集解析 + 资产就位硬门禁（缺失即退出 2）
#   [1] 服务端端：宿主 server jar（保留版本化文件名 server-<host>.jar，
#       供 VersionDetector L4 classpath 通道真实命中）+ nexus-loader javaagent 启动，
#       等待 "Done (" + NEXUS-ROUND-SUMMARY，采集 nexus-report.json per-mod 判定
#   [2] 客户端端：nexus.load.ClientHarness 无头驱动（-Dnexus.side=client + 真实
#       client.jar 隔离舱类路径），同一模组集逐 mod 采集客户端判定
#   [3] dual_end_judge.py：联合判定 + BASE-VERSION 断言（检测值 != unknown/unresolved
#       且 == 宿主真实版本），写 results/dual_end/dual_<host>.json + summary.json
#
# 启动参数来源（设计决策，全部从既有脚本逐字提取）:
#   服务端 JVM 参数  <- scripts/master_test_runner_v8.sh [4/8]（-Xmx2200M
#     -XX:MaxMetaspaceSize=768m -Dnexus.home -Dnexus.conflict.auto=true
#     -Dnexus.channel.port=25999 --add-opens×2 -javaagent + nogui；cwd=server/）
#   等待/判定标志    <- master_test_runner_v8.sh [5/8]（"Done (" / NEXUS-ROUND-SUMMARY）
#   服务端目录隔离   <- scripts/modpack_test_runner.sh（stage 目录 + -Dnexus.home=stage）
#   客户端 harness   <- master_test_runner_v8.sh [8/8]（-Dnexus.side=client + 显式
#     枚举 dist/lib/*.jar classpath——引号内 glob 不展开的 Round 1 事故教训）
#
# 退出码: 0=全部宿主 HOST_OK；1=存在 HOST_SERVER_CRASH/HOST_BASE_VERSION_MISMATCH；
#         2=资产缺失（dry-run 对账单）；3=已有 dual_end 运行；64=参数错误
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# ---------------- 路径与默认值（与 dual_end_plan.py 保持一致；T2-K 布局变量化） -------
JDK="${DUAL_END_JDK:-${JDK:-/home/z/my-project/tools/jdk21}}"
JAVABIN="$JDK/bin/java"
KNOWN_HOSTS="1.16.5 1.18.2 1.20.4 1.21.1 24w06a"

VERSION_MANIFEST_PRIMARY="data/version_manifest.json"     # T2-K 新布局
VERSION_MANIFEST_FALLBACK="data/version_manifest_v2.json" # master_v8 旧名
VERSION_DETAILS_DIR="data/version_details"                 # <host>.json（sha1 来源）
SERVER_JAR_FMT="versions/%s/server-%s.jar"                  # 与 master_v8 / T2-K 一致
CLIENT_JAR_FMT="versions/%s/client-%s.jar"                 # 真实 client.jar（harness 类路径）
LOADER_JAR="dist/nexus-loader.jar"
MAPPINGS_FMT="data/mappings/%s_server_mappings.txt"         # TranslationEngine 数据源

RESULTS_DIR="$ROOT/results/dual_end"
WORK_DIR="$RESULTS_DIR/work"
PLAN_JSON="$RESULTS_DIR/plan.json"
RUNNER_PID="$RESULTS_DIR/runner.pid"

SERVER_PORT=25565
RCON_PORT=25575
RCON_PASS="nexusrcon"
NEXUS_CHANNEL_PORT=25999

HOSTS_ARG="1.16.5,1.18.2,1.20.4,1.21.1,24w06a"
SLOTS=16
MODSET_ARG=""
CLIENT_HOST="1.20.4"
TIMEOUT_DONE=600     # 服务端到达 Done 的最长秒数（master_v8: 300×2s）
TIMEOUT_PROBE=900    # NEXUS-ROUND-SUMMARY 的最长秒数（master_v8: 450×2s）
TIMEOUT_CLIENT=300   # 单 mod ClientHarness 的最长秒数（内部探测看门狗 20s）
DRY_RUN=0

usage() {
  sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'
  cat <<'EOF'
参数:
  --hosts <csv>     宿主版本子集（缺省全部五个；未知宿主拒绝执行）
  --slots N         每宿主槽位数（缺省 16；缺省模组集 = 配额 manifest 前 N 槽）
  --modset <csv>    显式模组集（文件名或 ROOT 相对路径；缺省走配额 manifest）
  --dry-run         只验证资产就位并打印计划，不启动任何游戏进程
  --client-host V   客户端 harness 真实 client.jar 宿主（缺省 1.20.4）
  --timeout-done S / --timeout-probe S / --timeout-client S   超时（秒）
环境变量: DUAL_END_JDK / JDK 覆盖 JDK21 路径
EOF
}

# ---------------- 参数解析 ----------------
while [ $# -gt 0 ]; do
  case "$1" in
    --hosts) HOSTS_ARG="${2:?--hosts 需要值}"; shift 2 ;;
    --slots) SLOTS="${2:?--slots 需要值}"; shift 2 ;;
    --modset) MODSET_ARG="${2:?--modset 需要值}"; shift 2 ;;
    --client-host) CLIENT_HOST="${2:?--client-host 需要值}"; shift 2 ;;
    --timeout-done) TIMEOUT_DONE="${2:?}"; shift 2 ;;
    --timeout-probe) TIMEOUT_PROBE="${2:?}"; shift 2 ;;
    --timeout-client) TIMEOUT_CLIENT="${2:?}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "FATAL: 未知参数: $1" >&2; usage >&2; exit 64 ;;
  esac
done

if ! [ "$SLOTS" -ge 1 ] 2>/dev/null; then
  echo "FATAL: --slots 必须为正整数（得到: $SLOTS）" >&2; exit 64
fi
for t in "$TIMEOUT_DONE" "$TIMEOUT_PROBE" "$TIMEOUT_CLIENT"; do
  if ! [ "$t" -ge 1 ] 2>/dev/null; then echo "FATAL: 超时必须为正整数" >&2; exit 64; fi
done

HOSTS=""
for h in $(echo "$HOSTS_ARG" | tr ',' ' '); do
  [ -z "$h" ] && continue
  if ! echo " $KNOWN_HOSTS " | grep -q " $h "; then
    echo "FATAL: 未知宿主版本: $h（合法集合: $KNOWN_HOSTS）" >&2; exit 64
  fi
  case " $HOSTS " in *" $h "*) echo "FATAL: --hosts 重复项: $h" >&2; exit 64 ;; esac
  HOSTS="$HOSTS $h"
done
HOSTS=$(echo "$HOSTS" | xargs)   # 去首尾空格
[ -z "$HOSTS" ] && { echo "FATAL: --hosts 为空" >&2; exit 64; }

echo "===== NEXUS 双端联合测试 RUNNER (T2-L dual_end) ====="
echo "root:   $ROOT"
echo "jdk:    $JDK ($("$JAVABIN" -version 2>&1 | head -1))"
echo "hosts:  $HOSTS | slots/host=$SLOTS | client-host=$CLIENT_HOST | dry-run=$DRY_RUN"
echo "start:  $(date -u +%FT%TZ)"

# ---------------- [0] 计划构建 + 资产就位（硬门禁） ----------------
PLAN_ARGS=(--hosts "$HOSTS_ARG" --slots "$SLOTS" --client-host "$CLIENT_HOST"
           --plan-out "$PLAN_JSON")
[ -n "$MODSET_ARG" ] && PLAN_ARGS+=(--modset "$MODSET_ARG")

mkdir -p "$RESULTS_DIR"
echo "-- [0/3] 计划构建 + 资产就位校验（dual_end_plan.py）"
if python3 scripts/dual_end_plan.py "${PLAN_ARGS[@]}"; then
  echo "   资产门禁: PASS"
else
  RC=$?
  if [ "$RC" = "2" ]; then
    echo "FATAL: 资产缺失（上方缺失清单 = T2-K 对账单；计划已写入 $PLAN_JSON）" >&2
    echo "       缺失明细: $(python3 -c "import json;print('; '.join(json.load(open('$PLAN_JSON'))['missing']))" 2>/dev/null)" >&2
  else
    echo "FATAL: 计划构建失败（exit $RC）" >&2
  fi
  exit "$RC"
fi

if [ "$DRY_RUN" = "1" ]; then
  echo "-- dry-run 模式：不启动任何游戏进程，计划与资产校验完成。"
  echo "===== DUAL-END DRY-RUN COMPLETE（资产齐备） ====="
  exit 0
fi

# ---------------- 真实执行：单实例守卫 ----------------
if [ -f "$RUNNER_PID" ] && kill -0 "$(cat "$RUNNER_PID" 2>/dev/null)" 2>/dev/null; then
  echo "FATAL: 另一个 dual_end 运行中 (pid $(cat "$RUNNER_PID"))" >&2
  exit 3
fi
echo $$ > "$RUNNER_PID"
trap 'rm -f "$RUNNER_PID"' EXIT

[ -x "$JAVABIN" ] || { echo "FATAL: JAVABIN 不可执行: $JAVABIN" >&2; exit 2; }
command -v timeout >/dev/null 2>&1 || { echo "FATAL: 需要 coreutils timeout" >&2; exit 2; }

# 客户端 harness classpath：显式枚举（引号内 glob 不展开——Round 1 gson NCDFE 事故）
HARNESS_CP="$ROOT/$LOADER_JAR"
for j in "$ROOT"/dist/lib/*.jar; do HARNESS_CP="$HARNESS_CP:$j"; done

CLIENT_JAR=$(printf "$CLIENT_JAR_FMT" "$CLIENT_HOST" "$CLIENT_HOST")
CLIENT_JAR_ABS="$ROOT/$CLIENT_JAR"

HOSTS_FAILED=0
HOST_COUNT=0

for HOST in $HOSTS; do
  HOST_COUNT=$((HOST_COUNT+1))
  STAGE="$WORK_DIR/$HOST"
  SRV="$STAGE/server"
  echo ""
  echo "===== HOST $HOST_COUNT/$(echo $HOSTS | wc -w): $HOST ====="
  echo "   stage: $STAGE"

  # ---------- [1] 服务端端：真实启动（宿主 server jar + nexus-loader javaagent） ----------
  rm -rf "$STAGE"
  mkdir -p "$STAGE/mods" "$STAGE/plugins" "$STAGE/data/mappings" "$SRV" "$STAGE/client"

  # 版本化 jar 名保留（VersionDetector L4 classpath 通道真实命中 + 侧别 nogui 通道）
  HOST_JAR_NAME="server-$HOST.jar"
  cp "$(printf "$SERVER_JAR_FMT" "$HOST" "$HOST")" "$SRV/$HOST_JAR_NAME"
  # 真实启动器惯例的 version.json（VersionDetector L5 通道：id == 宿主真实版本）
  printf '{"id": "%s", "type": "dual-end-harness"}\n' "$HOST" > "$SRV/version.json"
  echo "eula=true" > "$SRV/eula.txt"
  cat > "$SRV/server.properties" <<EOF
online-mode=false
server-port=$SERVER_PORT
level-type=minecraft\\:flat
generate-structures=false
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=5
motd=NexusLoader dual-end $HOST
enable-rcon=true
rcon.port=$RCON_PORT
rcon.password=$RCON_PASS
max-tick-time=-1
sync-chunk-writes=false
EOF

  # 模组集放置（bukkit 家族 -> plugins/，其余 -> mods/；镜像 fetch_round_v8 规则）
  python3 - "$PLAN_JSON" "$STAGE" <<'PY'
import json, os, shutil, sys
plan = json.load(open(sys.argv[1]))
stage = sys.argv[2]
staged = 0
for m in plan["modset"]:
    if not m.get("path"):
        continue  # 资产门禁已保证存在；此处防御性跳过
    dest = os.path.join(stage, m.get("stageDir", "mods"), m["file"])
    shutil.copyfile(m["path"], dest)   # path 相对 ROOT（脚本 cwd = ROOT）
    staged += 1
print("modset staged: %d files -> %s/{mods,plugins}" % (staged, stage))
PY

  # 官方映射（TranslationEngine；缺失仅降级跨版本转译，非阻塞）
  MAP_SRC=$(printf "$MAPPINGS_FMT" "$HOST")
  [ -f "$MAP_SRC" ] && ln -sf "$ROOT/$MAP_SRC" "$STAGE/data/mappings/$(basename "$MAP_SRC")" \
    && echo "   mappings linked: $MAP_SRC" \
    || echo "   mappings 缺失: $MAP_SRC（跨版本转译降级，继续）"

  # v9.1 根因修复（主代理）：内核在 $nexus.home/dist/lib/nexus-api.jar 定位 API 下沉面
  # （NexusKernel.resolveHome -> home.resolve("dist").resolve("lib")...）。stage 隔离
  # 设计（T2-L，为 VersionDetector L5 隔离证据）此前缺 dist/ -> bays 全量 net.minecraft
  # CNFE（55 槽 BOTH_FAIL 的家族根因，1.16.5 实测：not in own jars, kernel chain, or
  # host loader）。软链 dist 进 stage：版本检测隔离性保留（version.json 在 stage 根，
  # dist 符号链接仅补内核基建），装载面完整。
  if [ ! -e "$STAGE/dist" ]; then
    ln -sfn "$ROOT/dist" "$STAGE/dist"
    echo "   dist/ linked into stage (kernel api face + lib jars)"
  fi

  # 启动真实服务端 JVM（参数逐字取自 master_test_runner_v8.sh [4/8]；cwd=stage/server；
  # 注意：-Dnexus.home 必须绝对路径——内核 Paths.get(prop).toAbsolutePath() 以
  # JVM cwd 为基准，相对路径会被错误解析到 cwd 之下）
  rm -f "$SRV/run.out" "$SRV/.pid" "$STAGE/nexus-loader.log" "$STAGE/nexus-report.json"
  ( cd "$SRV" && exec "$JAVABIN" -Xmx2200M -XX:MaxMetaspaceSize=768m \
      -Dnexus.home="$STAGE" \
      -Dnexus.conflict.auto=true \
      -Dnexus.channel.port=$NEXUS_CHANNEL_PORT \
      --add-opens java.base/java.lang=ALL-UNNAMED \
      --add-opens java.base/java.net=ALL-UNNAMED \
      -javaagent:"$ROOT/$LOADER_JAR" \
      -jar "$HOST_JAR_NAME" nogui < /dev/null > run.out 2>&1 & echo $! > "$SRV/.pid" )
  echo "   服务端 JVM 已启动 (pid $(cat "$SRV/.pid"))"

  # 等待 Done（master_v8 [5/8] 同构：grep "Done ("）
  DONE=0
  for i in $(seq 1 $((TIMEOUT_DONE / 2))); do
    if grep -q "Done (" "$SRV/run.out" 2>/dev/null; then DONE=1; break; fi
    if ! kill -0 "$(cat "$SRV/.pid" 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
  done
  if [ "$DONE" != "1" ]; then
    echo "   FATAL: 服务端 $((TIMEOUT_DONE))s 内未到达 Done（崩溃或超时）"
    tail -20 "$SRV/run.out" 2>/dev/null | sed 's/^/     /'
  else
    echo "   服务端 Done (~$((i*2))s)，等待 NEXUS-ROUND-SUMMARY ..."
  fi

  SUMMARY=0
  if [ "$DONE" = "1" ]; then
    for j in $(seq 1 $((TIMEOUT_PROBE / 2))); do
      if grep -q "NEXUS-ROUND-SUMMARY" "$STAGE/nexus-loader.log" 2>/dev/null; then SUMMARY=1; break; fi
      if ! kill -0 "$(cat "$SRV/.pid" 2>/dev/null)" 2>/dev/null; then break; fi
      sleep 2
    done
    echo "   探测完成标志 NEXUS-ROUND-SUMMARY: $SUMMARY (~$((j*2))s)"
  fi

  # BASE-VERSION 实时抓取（联合断言在 judge 内完成；此处提前打印证据）
  BASE_LINE_HIT=$(grep -h -m1 "BASE-VERSION:" "$STAGE/nexus-loader.log" "$SRV/run.out" 2>/dev/null | head -1)
  echo "   ${BASE_LINE_HIT:-BASE-VERSION: <absent>}"

  # 优雅停止（仅按 pid 精确终止——并行安全，绝不用全局 pkill）
  STOP_CLEAN=1
  if kill -0 "$(cat "$SRV/.pid" 2>/dev/null)" 2>/dev/null; then
    kill "$(cat "$SRV/.pid")" 2>/dev/null
    for k in $(seq 1 30); do
      kill -0 "$(cat "$SRV/.pid" 2>/dev/null)" 2>/dev/null || break
      sleep 2
    done
    if kill -0 "$(cat "$SRV/.pid" 2>/dev/null)" 2>/dev/null; then
      kill -9 "$(cat "$SRV/.pid")" 2>/dev/null; STOP_CLEAN=0
    fi
  fi
  echo "   服务端已停止 (clean=$STOP_CLEAN)"

  # ---------- [2] 客户端端：ClientHarness 无头驱动（同模组集逐 mod） ----------
  if [ "$DONE" = "1" ]; then
    echo "   -- 客户端端（ClientHarness + 真实 client.jar: $CLIENT_JAR）"
    N=0
    while IFS=$'\t' read -r IDX FILE RELPATH; do
      N=$((N+1))
      NN=$(printf "%02d" "$N")
      CDIR="$STAGE/client/$NN"
      mkdir -p "$CDIR"
      echo "$FILE" > "$CDIR/mod.txt"
      MOD_ABS="$ROOT/$RELPATH"
      # cwd=$CDIR：ClientHarness 把 client-harness-report.json 写到进程 cwd
      # （master_v8 [8/8] 同构：cd "$RDIR/client" 再启动）
      ( cd "$CDIR" && timeout "$TIMEOUT_CLIENT" "$JAVABIN" -Dnexus.side=client \
          -Dnexus.home="$STAGE" -cp "$HARNESS_CP" \
          nexus.load.ClientHarness "$MOD_ABS" "$CLIENT_JAR_ABS" > harness.out 2>&1 )
      RC=$?
      echo "$RC" > "$CDIR/exit.code"
      CV=$(grep -o "CLIENT-HARNESS verdict=[A-Z_]*" "$CDIR/harness.out" | head -1 | cut -d= -f2)
      ENVOK=$(grep -c "CLIENT-HARNESS env=client" "$CDIR/harness.out" || true)
      echo "     [$NN] $FILE -> ${CV:-NO_VERDICT} (exit=$RC env=$ENVOK)"
    done < <(python3 -c "
import json
plan = json.load(open('$PLAN_JSON'))
for m in plan['modset']:
    print('%s\t%s\t%s' % (m['idx'], m['file'], m['path']))
")
    echo "   客户端端完成: $N mods"
  else
    echo "   -- 服务端未 Done，客户端端跳过（该宿主判 HOST_SERVER_CRASH）"
  fi

  # V9.2 红线 1：BASE-VERSION 硬断言（judge 亦断言，此处先给出明确失败证据）
  BV=$(grep -h -m1 -o 'BASE-VERSION: [^ ]*' "$SRV/run.out" 2>/dev/null | head -1 | cut -d' ' -f2)
  if [ "$DONE" = "1" ] && [ "$BV" != "$HOST" ]; then
    echo "   FAIL BASE-VERSION: detected='${BV:-<absent>}' expected='$HOST'"
    echo "$HOST base-version-mismatch detected=${BV:-absent}" >> "$RESULTS_DIR/failures.txt"
  fi

  # V9.2 红线 1：F3 GUI 注入行为级证据（无头 GUI 验证 JVM，真实 Mixin 织入）
  GUI_OK=1
  GUI_DIR="$STAGE/gui"; mkdir -p "$GUI_DIR"
  ( cd "$GUI_DIR" && timeout 180 "$JAVABIN" -Dnexus.side=client \
      -cp "$ROOT/dist/nexus-loader-fat.jar" \
      nexus.load.ClientHarness --verify-gui > gui.out 2>&1 )
  if grep -qF "Env=CLIENT" "$GUI_DIR/gui.out" 2>/dev/null \
      && grep -qF "F3 GUI: TitleScreen init() injected successfully" "$GUI_DIR/gui.out" 2>/dev/null; then
    echo "   F3-GUI: Env=CLIENT + TitleScreen injection evidence PASS"
  else
    GUI_OK=0
    echo "   FAIL F3-GUI: injection evidence absent"
    echo "$HOST f3-gui-missing" >> "$RESULTS_DIR/failures.txt"
  fi

  # V9.5 红线 3：任何 VerifyError / APPLICATION_ERROR 即该宿主 FAILED
  if [ "$DONE" = "1" ] && grep -qE "VerifyError|APPLICATION_ERROR" "$SRV/run.out" "$STAGE/nexus-loader.log" 2>/dev/null; then
    echo "   FATAL: VerifyError/APPLICATION_ERROR present — host $HOST 判 FAILED"
    echo "$HOST verify-error-crash" >> "$RESULTS_DIR/failures.txt"
    HOSTS_FAILED=$((HOSTS_FAILED+1))
  fi

  # ---------- [3] 联合判定 + 结果落盘 ----------
  if python3 scripts/dual_end_judge.py --host "$HOST" --stage "$STAGE" \
      --plan "$PLAN_JSON" --out "$RESULTS_DIR" \
      --server-done "$DONE" --round-summary "$SUMMARY" --stopped-clean "$STOP_CLEAN" \
      --gui-ok "$GUI_OK"; then
    HOST_VERDICT=$(python3 -c "
import json
r = json.load(open('$RESULTS_DIR/dual_$HOST.json'))
print(r['verdict'])")
    [ "$HOST_VERDICT" = "HOST_OK" ] || HOSTS_FAILED=$((HOSTS_FAILED+1))
    echo "   host verdict: $HOST_VERDICT"
  else
    echo "   FATAL: 联合判定失败（judge exit $?）" >&2
    HOSTS_FAILED=$((HOSTS_FAILED+1))
  fi

  # 释放重型中间产物（保留全部日志/报告证据；world/libraries 与下一宿主无关）
  rm -rf "$SRV/world" "$SRV/world_nether" "$SRV/world_the_end" \
         "$SRV/libraries" "$SRV/logs" "$SRV/usercache.json" "$SRV/level.dat"*
done

# ---------------- 汇总 ----------------
echo ""
if [ ! -f "$RESULTS_DIR/summary.json" ]; then
  echo "FATAL: $RESULTS_DIR/summary.json 缺失（本轮无任何宿主完成联合判定）" >&2
  echo "===== DUAL-END RUN COMPLETE WITH FAILURES（$HOSTS_FAILED 个宿主异常） ====="
  exit 1
fi
echo "===== 双端联合测试汇总（results/dual_end/summary.json） ====="
python3 -c "
import json
s = json.load(open('$RESULTS_DIR/summary.json'))
print('hosts=%s totalMods=%s slots/host=%s' % (s['hosts'], s['totalMods'], s['slotsPerHost']))
print('joint: %s' % json.dumps(s['jointCounts'], ensure_ascii=False))
for h in sorted(s['perHost']):
    p = s['perHost'][h]
    b = s['baseVersionAsserts'][h]
    print('  %-8s %-26s BASE-VERSION %s(期望 %s)=%s dualOkRate=%s'
          % (h, p['hostVerdict'], b['detected'] or '<absent>', b['expected'],
             'PASS' if b['ok'] else 'FAIL', p['dualOkRate']))
"
echo "end:    $(date -u +%FT%TZ)"
if [ "$HOSTS_FAILED" = "0" ]; then
  echo "===== DUAL-END RUN COMPLETE: ALL HOSTS OK ====="
  exit 0
fi
echo "===== DUAL-END RUN COMPLETE WITH FAILURES（$HOSTS_FAILED 个宿主异常） ====="
exit 1
