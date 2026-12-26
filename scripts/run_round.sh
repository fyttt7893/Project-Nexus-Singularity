#!/usr/bin/env bash
# 一轮完整混沌测试：随机抓取 -> 启动真实服务端 -> 保存证据
# 用法: bash scripts/run_round.sh <round_no>
# 幂等：data/round_NN.json 已存在时不重新抽签（同轮修复后重跑）
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/jdks/jdk21}"
N="${1:?round number required}"
RND=$(printf "%02d" "$N")

echo "===== NEXUS ROUND $RND ====="
cd "$ROOT"

echo "-- [0/5] 僵尸进程防护（残留 MC 服务端会占用 25565 端口导致 bind 失败，Round 2 真实案例）"
pkill -f "fabric-server-launch" 2>/dev/null && { echo "   killed leftover fabric-server-launch"; sleep 3; }
pkill -f "FabricServerLauncher" 2>/dev/null && sleep 2
pkill -f "fabric-loader-server-" 2>/dev/null && sleep 2
pgrep -fa "java.*server" | sed -n '1,3p' || echo "   no leftover server processes"

echo "-- [1/5] 清场（跨版本世界/宿主 mods/旧轮次 jar 均不复用）"
rm -rf server/world server/world_nether server/world_the_end server/mods server/usercache.json 2>/dev/null
mkdir -p server/mods
rm -f nexus-report.json nexus-loader.log
# 残留 .tmp = 上次被中断的 fabric 重映射，必须清除
find server/.fabric/remappedJars -name '*.tmp' -delete 2>/dev/null && echo "   cleaned remap .tmp leftovers"
if [ ! -f "data/round_${RND}.json" ]; then
  rm -f mods/*.jar plugins/*.jar nexus-quarantine/*.jar 2>/dev/null
else
  # 同轮重跑：从隔离舱还原本轮 jar（缺失则重新抓取并覆盖抽签记录）
  python3 scripts/restore_round.py "$N" >/dev/null 2>&1 || true
  if ! ls mods/r${RND}-*.jar plugins/r${RND}-*.jar >/dev/null 2>&1; then
    echo "   本轮 jar 丢失，重新抓取"
    rm -f mods/*.jar plugins/*.jar nexus-quarantine/*.jar 2>/dev/null
    rm -f "data/round_${RND}.json"
  fi
fi

echo "-- [2/5] 真实抓取 (随机基准版本 + 16 跨生态 Mod/Plugin)"
if [ -f "data/round_${RND}.json" ]; then
  echo "data/round_${RND}.json 已存在，跳过抽签（同轮重跑）"
else
  python3 scripts/fetch_round.py "$N" || echo "fetch_round.py 报告槽位缺口，继续测试"
fi
BASE=$(sed -n '1p' server/BASE_VERSION)
echo "base game version: $BASE"

echo "-- [3/5] 启动真实服务端 JVM"
# 旧抽签记录无 JAVA_MAJOR 时，从缓存的 piston 版本详情推导
if [ ! -s server/JAVA_MAJOR ] && [ -f "data/version_details/$BASE.json" ]; then
  python3 -c "import json;d=json.load(open('data/version_details/$BASE.json'));print(d.get('javaVersion',{}).get('majorVersion',21))" > server/JAVA_MAJOR
fi
# 按该版本服务端要求的 Java 大版本选择 JDK（26.x = Java25 class file 69.0，真实案例 Round 5）
JAVAMAJOR=$(sed -n '1p' server/JAVA_MAJOR 2>/dev/null || echo 21)
JAVABIN="$JDK/bin/java"
if [ "$JAVAMAJOR" -gt 21 ] 2>/dev/null && [ -x /home/z/jdk25/bin/java ]; then
  JAVABIN=/home/z/jdk25/bin/java
  echo "   base requires Java $JAVAMAJOR -> using Temurin 25 ($JAVABIN)"
fi
# 3a. 若该版本尚无已生成的 fabric launch.jar，先运行官方安装启动器完成库下载+重映射
#     注意：必须等到 remap 完成（日志出现 Loading mods / Done）才能杀进程，
#     否则 .fabric/remappedJars 残留 .tmp 半成品导致下次启动 NoSuchFileException（Round 2 真实案例）
GENERATED=$(ls server/.fabric/server/fabric-loader-server-*-"minecraft-$BASE.jar" 2>/dev/null | sed -n '1p')
if [ -z "$GENERATED" ] && [ -f server/fabric-server-launch.jar ]; then
  echo "-- fabric 安装阶段（首次为 $BASE 下载库 + intermediary 重映射 + 生成 launch.jar）"
  ( cd server && "$JAVABIN" -jar fabric-server-launch.jar nogui < /dev/null > "$ROOT/logs/round_${RND}_install.log" 2>&1 & echo $! > .installer.pid )
  for i in $(seq 1 60); do
    sleep 5
    if grep -qE "Loading [0-9]+ mods|Done \(|An exception occurred" "$ROOT/logs/round_${RND}_install.log" 2>/dev/null; then break; fi
    if ! kill -0 "$(cat server/.installer.pid 2>/dev/null)" 2>/dev/null; then break; fi
  done
  sleep 2
  # 必须杀干净「安装器父进程 + agentless 子服务端」两个进程并等待退出
  # （Round 3 真实案例：父进程存活 + 子服务端持 world/session.lock 优雅关闭超时 -> 主运行撞锁）
  pkill -f "fabric-server-launch" 2>/dev/null
  pkill -f "FabricServerLauncher" 2>/dev/null
  pkill -f "fabric-loader-server-.*minecraft-$BASE" 2>/dev/null
  for i in 1 2 3 4 5 6 7 8; do
    pgrep -f "minecraft-$BASE" >/dev/null 2>&1 || break
    sleep 3
    pkill -9 -f "minecraft-$BASE" 2>/dev/null
  done
  sleep 2
  # 安装阶段子服务端创建的世界（含 session.lock）清理，主运行全新生成
  rm -rf server/world server/world_nether server/world_the_end 2>/dev/null
  # 若仍未完成重映射（被超时打断），清理半成品
  if find server/.fabric/remappedJars -name '*.tmp' 2>/dev/null | grep -q tmp; then
    echo "   安装阶段被中断，清理 remappedJars 半成品"
    rm -rf server/.fabric/remappedJars
  fi
  GENERATED=$(ls server/.fabric/server/fabric-loader-server-*-"minecraft-$BASE.jar" 2>/dev/null | sed -n '1p')
fi

if [ -n "$GENERATED" ]; then
  LAUNCH="$GENERATED"
  echo "fabric host: $LAUNCH"
else
  LAUNCH="server.jar"
  echo "vanilla host: server.jar"
fi

( cd server && timeout -k 15 240 "$JAVABIN" -Xmx1300M \
    -javaagent:"$ROOT/dist/nexus-loader.jar=nexus.home=$ROOT" \
    -jar "${LAUNCH#server/}" nogui < /dev/null > "$ROOT/logs/round_${RND}_server.log" 2>&1 )
EXIT=$?
echo "java exit: $EXIT"

echo "-- [4/5] 保存证据"
[ -f nexus-report.json ] && cp nexus-report.json "logs/round_${RND}_report.json"
[ -f nexus-loader.log ] && cp nexus-loader.log "logs/round_${RND}_loader.log"
cp server/logs/latest.log "logs/round_${RND}_latest.log" 2>/dev/null

echo "-- [5/5] 摘要"
grep -E "NEXUS-ROUND-SUMMARY|MIXIN-PIPELINE" "logs/round_${RND}_loader.log" 2>/dev/null || echo "no summary line (loader log missing?)"
if grep -q "Done (" "logs/round_${RND}_server.log" 2>/dev/null; then
  echo "SERVER: booted to Done"
else
  echo "SERVER: did NOT reach Done (check logs/round_${RND}_server.log)"
fi
echo "===== ROUND $RND COMPLETE ====="
