#!/usr/bin/env bash
# real_client_gui_test.sh — V9.7 红线 1/2：真实 Minecraft 客户端 GUI 注入
# 截图 + 特征日志双重验证（绝对证据链）。
#
# 与 ClientHarness --verify-gui（桩 TitleScreen）的本质区别：本脚本启动
# 【真实 Mojang 客户端】（piston-meta client.jar + 全量 libraries + assets），
# 经 -javaagent 挂 NexusLoader，等真实 TitleScreen(<版本对应 obf 类，见
# resources/nexus/obf/titlescreen.properties <version>.target>).init() 执行，
# 断言 [NEXUS-GUI-PROOF] 特征日志 + Xvfb 帧缓冲真实截图（>50KB），
# VerifyError / APPLICATION_ERROR / crash-reports 非空 => 立即 FAILED。
#
# 用法:
#   bash scripts/real_client_gui_test.sh --version 1.21.1 --work <dir> [--timeout 420]
# 产出（--work 目录）:
#   real_client_gui.out      客户端全量 stdout/stderr（含 [NEXUS-GUI-PROOF]）
#   real_client_screenshot.png  真实标题界面截图（Xvfb 帧缓冲 -> PNG）
#   real_client_gui.json     结构化判定（PROOF/截图/崩溃三面）
# 退出码: 0=PASS; 1=FAILED（含崩溃/无 PROOF/截图缺失或过小）; 2=资产缺失
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

JDK="${JDK:-/home/z/my-project/tools/jdk21}"
VERSION="1.21.1"
WORK=""
TIMEOUT=600
XMX="${REAL_CLIENT_XMX:-1400M}"

while [ $# -gt 0 ]; do
  case "$1" in
    --version) VERSION="${2:?}"; shift 2 ;;
    --work) WORK="${2:?}"; shift 2 ;;
    --timeout) TIMEOUT="${2:?}"; shift 2 ;;
    *) echo "FATAL: unknown arg: $1" >&2; exit 64 ;;
  esac
done
[ -n "$WORK" ] || { echo "FATAL: --work required" >&2; exit 64; }
# V9.7 R2-1：绝对化——后续 cd "$GAME_DIR" 后相对 --gameDir/--work 会解析到嵌套路径，
# 预置 options.txt（onboardAccessibility:false）与 crash-reports 断言全部错位
# （SA-2.15 实证：真实游戏目录变成 <work>/game/<work>/game/）。
mkdir -p "$WORK"
WORK="$(cd "$WORK" && pwd)"
OUT="$WORK/real_client_gui.out"
SHOT="$WORK/real_client_screenshot.png"
JSON="$WORK/real_client_gui.json"
CP_FILE="$ROOT/real_client/$VERSION/classpath.txt"
LAUNCH_PROP="$ROOT/real_client/$VERSION/launch.properties"

fail() { echo "REAL-CLIENT-GUI: FAIL ($1)"; echo "{\"verdict\":\"FAILED\",\"reason\":\"$1\"}" > "$JSON"; exit 1; }

# ---------------- [1] 资产就位硬门禁 ----------------
[ -f "$CP_FILE" ] || { echo "FATAL: real client assets missing ($CP_FILE); run: python3 scripts/fetch_real_client.py --version $VERSION" >&2; exit 2; }
[ -x "$JDK/bin/java" ] || { echo "FATAL: JDK missing: $JDK" >&2; exit 2; }
getprop() { sed -n "s/^$1=//p" "$LAUNCH_PROP" | head -1; }
ASSET_INDEX="$(getprop assetIndex)"
MAIN_CLASS="$(getprop mainClass)"
NATIVES="$(getprop natives)"
ASSETS_DIR="$(getprop assetsDir)"
JAVA_MAJOR="$(getprop javaVersion)"
[ -n "$ASSET_INDEX" ] && [ -n "$MAIN_CLASS" ] && [ -n "$NATIVES" ] || fail "launch.properties incomplete"

# V9.7 R3：期望 obf TitleScreen 名按版本解析（1.21.1=fof / 1.20.4=fdg / 1.18.2=eeb /
# 1.16.5=doy / 24w06a=fhk）——dual_end 全宿主复测（SA-5.11）下硬编码 fof 会误判
# （fdg 注入成功却 FAIL 实证）。SA-5.11：VERSION 中的 "." 按字面转义（1.16.5 等三段式
# 版本不被当作正则通配），映射缺失回退 fof 时打 WARN（仅 1.21.1 等价，其它版本必 FAIL）。
EXPECTED_OBF="$(sed -n "s/^$(printf '%s' "$VERSION" | sed 's/\./\\./g')\.target=//p" resources/nexus/obf/titlescreen.properties 2>/dev/null | head -1)"
if [ -z "$EXPECTED_OBF" ]; then
  EXPECTED_OBF="fof"
  echo "WARN: no $VERSION.target in resources/nexus/obf/titlescreen.properties -> EXPECTED_OBF falls back to fof (only valid for 1.21.1)"
fi
echo "== [1/5] real client assets: version=$VERSION assetIndex=$ASSET_INDEX natives=$NATIVES expectedObfTitle=$EXPECTED_OBF"

# ---------------- [2] 虚拟显示（Xvfb + 帧缓冲目录，截图零外部工具） ----------------
FB_DIR="$WORK/fb"
mkdir -p "$FB_DIR"
DISPLAY_NUM="${REAL_CLIENT_DISPLAY:-97}"
XVFB_PID=""
if [ -n "${DISPLAY:-}" ] && xdpyinfo >/dev/null 2>&1; then
  echo "== [2/5] using existing DISPLAY=$DISPLAY"
  FB_DIR=""
else
  Xvfb ":$DISPLAY_NUM" -screen 0 1024x768x24 -fbdir "$FB_DIR" \
    >"$WORK/xvfb.out" 2>&1 &
  XVFB_PID=$!
  export DISPLAY=":$DISPLAY_NUM"
  for i in $(seq 1 40); do
    [ -f "$FB_DIR/Xvfb_screen0" ] && break
    sleep 0.5
  done
  [ -f "$FB_DIR/Xvfb_screen0" ] || { kill "$XVFB_PID" 2>/dev/null; fail "Xvfb framebuffer unavailable"; }
  echo "== [2/5] Xvfb started (display=$DISPLAY, fbdir=$FB_DIR)"
fi

# ---------------- [3] 启动真实客户端 + Nexus javaagent ----------------
GAME_DIR="$WORK/game"
mkdir -p "$GAME_DIR"
# V9.7：预置 options.txt 跳过首次启动无障碍引导（onboardAccessibility）——
# 否则客户端停在 "Welcome to Minecraft!" 引导界面，TitleScreen.init() 永不执行
# （实测截图证据：引导界面 1024x768 渲染正常但无 PROOF）。
cat > "$GAME_DIR/options.txt" <<'OPTS'
onboardAccessibility:false
OPTS
CP="$(tr '\n' ':' < "$CP_FILE")"
LOG_ARGS=""
# 混淆宿主：IRemapper 主路径（refmap 目标重映射 TitleScreen-><EXPECTED_OBF>，按 --version）
JVM_OPTS="-Xmx$XMX -Xms512M -XX:MaxMetaspaceSize=384m"
JVM_OPTS="$JVM_OPTS -Djava.awt.headless=false -Dmixin.env.remapRefMap=true"
JVM_OPTS="$JVM_OPTS -Dnexus.side=client -Dnexus.home=$GAME_DIR"
JVM_OPTS="$JVM_OPTS -Djava.library.path=$NATIVES -Dorg.lwjgl.librarypath=$NATIVES"
echo "== [3/5] launching REAL Minecraft client $VERSION (javaagent=nexus-loader, Xmx=$XMX)"
( cd "$GAME_DIR" && exec "$JDK/bin/java" $JVM_OPTS \
    -javaagent:"$ROOT/dist/nexus-loader.jar=nexus.home=$GAME_DIR" \
    -cp "$CP" "$MAIN_CLASS" \
    --username NexusProof --version "$VERSION" --gameDir "$GAME_DIR" \
    --assetsDir "$ASSETS_DIR" --assetIndex "$ASSET_INDEX" \
    --accessToken 0 --userType legacy --width 1024 --height 768 ) \
  >"$OUT" 2>&1 &
CLIENT_PID=$!
trap 'kill $CLIENT_PID 2>/dev/null; [ -n "$XVFB_PID" ] && kill $XVFB_PID 2>/dev/null' EXIT INT TERM
echo "   client pid=$CLIENT_PID"

# ---------------- [4] 轮询（红线 3：sleep 轮询直到 PROOF 或崩溃或超时） ----------------
echo "== [4/5] polling for [NEXUS-GUI-PROOF] / crash markers (timeout ${TIMEOUT}s)"
PROOF_SEEN=0
CRASH_SEEN=""
ELAPSED=0
while [ "$ELAPSED" -lt "$TIMEOUT" ]; do
  if grep -q "\[NEXUS-GUI-PROOF\]" "$OUT" 2>/dev/null; then
    PROOF_SEEN=1
    echo "   [${ELAPSED}s] GUI PROOF detected"
    break
  fi
  CRASH_SEEN="$(grep -m1 -E "VerifyError|APPLICATION_ERROR|MixinApplyError|Exception in thread \"main\"" "$OUT" 2>/dev/null || true)"
  if [ -n "$CRASH_SEEN" ]; then
    echo "   [${ELAPSED}s] FATAL marker: $CRASH_SEEN"
    break
  fi
  if ! kill -0 "$CLIENT_PID" 2>/dev/null; then
    echo "   [${ELAPSED}s] client exited before PROOF"
    break
  fi
  sleep 5
  ELAPSED=$((ELAPSED + 5))
done

# ---------------- [5] 截图 + 断言 ----------------
echo "== [5/5] capturing screenshot from Xvfb framebuffer"
SHOT_OK=0
if [ -n "$FB_DIR" ] && [ -f "$FB_DIR/Xvfb_screen0" ]; then
  # 等待标题界面完全渲染（PROOF 之后再给 8s，让按钮/贴图完成绘制）
  [ "$PROOF_SEEN" = "1" ] && sleep 8
  if python3 tools/xwd2png.py "$FB_DIR/Xvfb_screen0" "$SHOT" >>"$WORK/shot.log" 2>&1 \
      && [ -f "$SHOT" ]; then
    SHOT_SIZE=$(stat -c%s "$SHOT" 2>/dev/null || echo 0)
    [ "$SHOT_SIZE" -gt 50000 ] && SHOT_OK=1
    echo "   screenshot: $SHOT ($SHOT_SIZE bytes)"
  fi
fi

CRASH_DIR="$GAME_DIR/crash-reports"
CRASH_REPORTS=0
[ -d "$CRASH_DIR" ] && [ -n "$(ls -A "$CRASH_DIR" 2>/dev/null)" ] && CRASH_REPORTS=1
# per-mod 诊断行（[NexusLoader] ... NEXUS-MOD / classload failed: [VERIFY]）属模组
# 判定计数面，非宿主崩溃——过滤后只对宿主级 VerifyError/APPLICATION_ERROR 零容忍
FATALS="$(grep -E "VerifyError|APPLICATION_ERROR" "$OUT" 2>/dev/null | grep -cvE "CLIENT-HARNESS diagnostic=|NEXUS-MOD|\[FORGE\] (mod|bus)=|\[BUKKIT\] stage=|classload failed:" || true)"
# 织入证据标记：MixinSupport.java 输出 "[NEXUS] Mixin applied to <运行时目标类名>"。SA-5.11：
# 目标类名随 --version 解析（EXPECTED_OBF）；1.21.1 整串即 R2-11 契约字面量（gate_literals.sh
# LIT_MIXIN_APPLIED_FOF / code_review.sh [8/8] G2 静态核验，须在本断言方逐字出现），其它宿主
# 以同一前缀派生同构标记（grep 子串匹配语义不变）。
MIXIN_MARKER="Mixin applied to $EXPECTED_OBF"
if [ "$EXPECTED_OBF" = "fof" ]; then
  MIXIN_MARKER='Mixin applied to fof'   # 1.21.1：与契约字面量逐字一致
fi
MIXIN_APPLIED="$(grep -c "$MIXIN_MARKER" "$OUT" 2>/dev/null || true)"
TARGET_MISSING="$(grep -c "was not found" "$OUT" 2>/dev/null || true)"

kill "$CLIENT_PID" 2>/dev/null
sleep 2
kill -9 "$CLIENT_PID" 2>/dev/null
[ -n "$XVFB_PID" ] && kill "$XVFB_PID" 2>/dev/null
trap - EXIT INT TERM

echo "   PROOF=$PROOF_SEEN SHOT_OK=$SHOT_OK crashReports=$CRASH_REPORTS fatalMarkers=$FATALS mixinAppliedObf=$MIXIN_APPLIED(obf=$EXPECTED_OBF) targetMissing=$TARGET_MISSING"
# 注：JSON 键 mixinAppliedFoF 为历史名（dual_end_judge.py real_client_gui_assert 按此键读取），
# 其值 = "Mixin applied to <EXPECTED_OBF>" 计数（EXPECTED_OBF 随 --version 解析），键名不改。
printf '{"verdict":"%s","proof":%s,"screenshot":%s,"shotBytes":%s,"crashReports":%s,"fatalMarkers":%s,"mixinAppliedFoF":%s,"targetMissing":%s,"elapsedSec":%s}\n' \
  PENDING "$PROOF_SEEN" "$SHOT_OK" "${SHOT_SIZE:-0}" "$CRASH_REPORTS" "$FATALS" "$MIXIN_APPLIED" "$TARGET_MISSING" "$ELAPSED" > "$JSON"

# 红线 1 强制断言（缺一即 FAILED）
[ "$PROOF_SEEN" = "1" ] || fail "no [NEXUS-GUI-PROOF] in real client log"
[ "$SHOT_OK" = "1" ] || fail "real screenshot missing or <=50000 bytes"
[ "$CRASH_REPORTS" = "0" ] || fail "crash-reports/ non-empty"
[ "$FATALS" = "0" ] || fail "VerifyError/APPLICATION_ERROR markers present"
[ "$TARGET_MISSING" = "0" ] || fail "@Mixin target ... was not found (runtime remap broken)"
MIXIN_APPLIED="${MIXIN_APPLIED:-0}"
[ "$MIXIN_APPLIED" -ge 1 ] || fail "Mixin applied to $EXPECTED_OBF evidence missing (version=$VERSION)"

sed -i 's/"verdict":"PENDING"/"verdict":"PASS"/' "$JSON"
echo "REAL-CLIENT-GUI: PASS (version=$VERSION proof+screenshot+mixin-applied-to-$EXPECTED_OBF, no crash)"
exit 0
