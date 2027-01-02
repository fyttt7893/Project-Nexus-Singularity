#!/usr/bin/env bash
# NexusLoader 构建脚本 v2：真实依赖下载 + javac 编译 + verifier mod 构建 + 打包
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# v9 修复：JDK 探测（旧路径硬编码已失效——环境 JDK 位置随沙箱变化）。
# 顺序：$JDK 环境变量 -> 仓库约定 tools/jdk21 -> 历史路径 -> PATH 上的 javac。
if [ -z "${JDK:-}" ]; then
  for __cand in "$ROOT/tools/jdk21" "/home/z/my-project/tools/jdk21" \
                "/home/z/my-project/jdk17/jdk-17.0.21.1+2" /usr/lib/jvm/*; do
    if [ -x "${__cand%/}/bin/javac" ]; then JDK="${__cand%/}"; break; fi
  done
fi
if [ -z "${JDK:-}" ] && command -v javac >/dev/null 2>&1; then
  JDK="$(dirname "$(dirname "$(command -v javac)")")"
fi
if [ ! -x "$JDK/bin/javac" ]; then
  echo "FATAL: no JDK with javac found (set JDK=/path/to/jdk)" >&2
  exit 1
fi
echo "   JDK: $JDK ($("$JDK/bin/javac" -version 2>&1))"
LIB="$ROOT/lib"
DIST="$ROOT/dist"
BUILD="$ROOT/build"
ASMFMT="https://repo.maven.apache.org/maven2/org/ow2/asm/%s/%s/%s-%s.jar"
GSON_URL="https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar"
FABRIC_MAVEN="https://maven.fabricmc.net"

# ---------- R9-12 / R9-15：dist 混沌互斥锁（排他锁，触碰 dist/ 前获取） ----------
# 根因：R15 GUI CNFE + R16 数据有效性均系 mid-run dist 重建竞态——混沌运行中重建
# dist/ 导致引擎漂移。约定（对端：scripts/master_test_runner_v8.sh 锁段）：
#   混沌主控运行期对 /tmp/nexus-dist.lock 持共享锁（fd 9，启动获取/结束释放）；
#   构建在此取排他锁：默认非阻塞，被持即明确拒绝（exit 7，打印
#   「混沌运行中，--force 跳过」）；NEXUS_DIST_LOCK_WAIT>0 改为有界等待秒数；
#   --force 参数跳过锁（操作者自担 mid-run 漂移风险）。
# 已知限制：早于本修复启动的混沌实例无锁态（锁感知不到）——辅以 results/master.pid
# 存活探测兜底（master_test_runner_v8 单实例守卫产物），老实例同样拒绝重建。
DIST_LOCK="${NEXUS_DIST_LOCK:-/tmp/nexus-dist.lock}"
DIST_LOCK_WAIT="${NEXUS_DIST_LOCK_WAIT:-0}"
FORCE_BUILD=0
for __arg in "$@"; do
  case "$__arg" in
    --force) FORCE_BUILD=1 ;;
    *) echo "build.sh: 未知参数：$__arg（仅支持 --force）" >&2; exit 2 ;;
  esac
done
if [ "$FORCE_BUILD" = "1" ]; then
  echo "WARN: --force 跳过 dist 互斥锁——若混沌运行中，dist 将 mid-run 漂移（后果自担）"
else
  # 兜底 1：master.pid 存活探测（覆盖无锁态老混沌实例）
  MASTER_PID="$(cat "$ROOT/results/master.pid" 2>/dev/null || true)"
  if [ -n "$MASTER_PID" ] && kill -0 "$MASTER_PID" 2>/dev/null; then
    echo "混沌运行中，--force 跳过（master_test_runner pid $MASTER_PID 存活，dist 重建拒绝）" >&2
    exit 7
  fi
  # 兜底 2：flock 文件锁（新混沌实例共享锁 / 并发构建排他锁）
  command -v flock >/dev/null 2>&1 \
    || { echo "FATAL: flock 不可用（装 util-linux，或 --force 跳过）" >&2; exit 7; }
  exec 9>>"$DIST_LOCK" || { echo "FATAL: 无法打开锁文件 $DIST_LOCK" >&2; exit 7; }
  LOCK_OK=0
  if [ "$DIST_LOCK_WAIT" -gt 0 ] 2>/dev/null && flock -w "$DIST_LOCK_WAIT" 9; then
    LOCK_OK=1
    echo "dist-lock: 排他锁已持有（$DIST_LOCK，有界等待模式 ${DIST_LOCK_WAIT}s）"
  elif flock -n 9; then
    LOCK_OK=1
    echo "dist-lock: 排他锁已持有（$DIST_LOCK fd 9）——dist 重建受互斥保护"
  fi
  if [ "$LOCK_OK" != "1" ]; then
    echo "混沌运行中，--force 跳过（$DIST_LOCK 被混沌/其他构建持有，dist 重建拒绝）" >&2
    exec 9>&- || true
    exit 7
  fi
fi
# 排他锁经 fd 9 持有至脚本退出（含 exit 6 门禁等全部退出路径；进程退出内核自动释放兜底）。

ASM_VER="9.11.1"   # 9.11.1：支持解析 class file V69+（Java 25 mod 的 ExitGuard 必需，Round 7 真实案例）
mkdir -p "$LIB" "$DIST/lib" "$BUILD/classes"

# v9.1 门禁前置（T2-J）：代码审查 5 道门禁（工具由 T2-G/T2-H 并行建设），
# 任一 FAIL -> exit 6（与后续阶段失败码区分）；行为化未完成时预期 FAIL，
# 留待主代理管线统一重跑。历史阶段编号 [1/6]…[8/8] 保持不动。
# Round 4 SA-4.15：审查自检前置——code_review.sh --selftest（SA-2.14，[4/8] 豁免负样本自检）
# 与默认门禁共用门 4 同一双引擎实现，在 /tmp 构造隔离样本根，不触碰仓库源码与 dist/；
# 验证 FAIL_REVIEWED / ASM 白名单无过匹配（新文件 / 同名形态漂移 / 白名单同名新文件均不放行，
# 自有生成 / 干净文件 / 真实复核豁免保持放行）。豁免表漂移即在此处以 exit 6 终止构建——
# 与下方门禁失败同码，且先于门禁运行（输出透传，SELFCHECK PASS n/n 可见于构建日志）。
echo "== [0/8] 审查自检前置 (code_review.sh --selftest：豁免表无过匹配)"
if ! bash "$ROOT/scripts/code_review.sh" --selftest; then
  echo "FATAL: code review selftest failed (exit 6)" >&2
  exit 6
fi

echo "== [0/8] 代码审查门禁 (code_review.sh)"
if ! bash "$ROOT/scripts/code_review.sh"; then
  echo "FATAL: code review gate failed (exit 6)" >&2
  exit 6
fi

echo "== [1/6] 下载真实依赖"
for a in asm asm-tree asm-commons asm-util asm-analysis; do
  if [ ! -s "$LIB/$a.jar" ]; then
    url=$(printf "$ASMFMT" "$a" "$ASM_VER" "$a" "$ASM_VER")
    echo "   $a $ASM_VER"
    curl -fsSL -o "$LIB/$a.jar" "$url"
  fi
done
if [ ! -s "$LIB/gson.jar" ]; then
  echo "   gson 2.11.0"
  curl -fsSL -o "$LIB/gson.jar" "$GSON_URL"
fi
if [ ! -s "$LIB/snakeyaml.jar" ]; then
  echo "   snakeyaml 2.2"
  curl -fsSL -o "$LIB/snakeyaml.jar" "https://maven.aliyun.com/repository/public/org/yaml/snakeyaml/2.2/snakeyaml-2.2.jar"
fi
if [ ! -s "$LIB/json-simple.jar" ]; then
  echo "   json-simple 1.1.1"
  curl -fsSL -o "$LIB/json-simple.jar" "https://maven.aliyun.com/repository/public/com/googlecode/json-simple/json-simple/1.1.1/json-simple-1.1.1.jar"
fi
if [ ! -s "$LIB/sponge-mixin.jar" ]; then
  echo "   net.fabricmc:sponge-mixin (latest release)"
  MIXVER=$(curl -fsSL "$FABRIC_MAVEN/net/fabricmc/sponge-mixin/maven-metadata.xml" | sed -n 's/.*<release>\([^<]*\)<\/release>.*/\1/p')
  echo "   -> $MIXVER"
  curl -fsSL -o "$LIB/sponge-mixin.jar" "$FABRIC_MAVEN/net/fabricmc/sponge-mixin/$MIXVER/sponge-mixin-$MIXVER.jar"
fi
# v9 修复：fabric-loader 版本必须落 sidecar（lib/fabric-loader.version）。
# 旧逻辑：jar manifest 无 Implementation-Version -> 安装器清单回退 "1.0.0" 假坐标
# -> dist/maven 发布 fabric-loader-1.0.0.jar -> 远端 404。真实版本自 jar 内
# fabric.mod.json 的 version 字段提取（或 meta.fabricmc.net 下载时直接记录）。
if [ ! -s "$LIB/fabric-loader.jar" ]; then
  echo "   net.fabricmc:fabric-loader (latest stable)"
  FLVER=$(curl -fsSL "https://meta.fabricmc.net/v2/versions/loader" | python3 -c "import json,sys;d=json.load(sys.stdin);print(next(v['version'] for v in d if v.get('stable')))")
  echo "   -> $FLVER"
  curl -fsSL -o "$LIB/fabric-loader.jar" "$FABRIC_MAVEN/net/fabricmc/fabric-loader/$FLVER/fabric-loader-$FLVER.jar"
  printf '%s' "$FLVER" > "$LIB/fabric-loader.version"
elif [ ! -s "$LIB/fabric-loader.version" ]; then
  FLVER=$(unzip -p "$LIB/fabric-loader.jar" fabric.mod.json | python3 -c "import json,sys;print(json.load(sys.stdin)['version'])")
  printf '%s' "$FLVER" > "$LIB/fabric-loader.version"
  echo "   fabric-loader (cached) real version: $FLVER"
else
  echo "   fabric-loader (cached) version: $(cat "$LIB/fabric-loader.version")"
fi
if [ ! -s "$LIB/tiny-remapper.jar" ]; then
  echo "   net.fabricmc:tiny-remapper (latest release)"
  TRVER=$(curl -fsSL "$FABRIC_MAVEN/net/fabricmc/tiny-remapper/maven-metadata.xml" | sed -n 's/.*<release>\([^<]*\)<\/release>.*/\1/p')
  echo "   -> $TRVER"
  curl -fsSL -o "$LIB/tiny-remapper.jar" "$FABRIC_MAVEN/net/fabricmc/tiny-remapper/$TRVER/tiny-remapper-$TRVER.jar"
fi
if [ ! -s "$LIB/mapping-io.jar" ]; then
  echo "   net.fabricmc:mapping-io 0.7.1 (tiny-remapper runtime dep)"
  curl -fsSL -o "$LIB/mapping-io.jar" "$FABRIC_MAVEN/net/fabricmc/mapping-io/0.7.1/mapping-io-0.7.1.jar"
fi
if [ ! -s "$LIB/log4j-api.jar" ]; then
  echo "   org.apache.logging:log4j-api 2.22.1（内核/宿主共享 API 面）"
  curl -fsSL -o "$LIB/log4j-api.jar" "https://repo.maven.apache.org/maven2/org/apache/logging/log4j/log4j-api/2.22.1/log4j-api-2.22.1.jar"
fi
if [ ! -s "$LIB/slf4j-api.jar" ]; then
  echo "   org.slf4j:slf4j-api 2.0.13（fabric mod 依赖，内核提供）"
  curl -fsSL -o "$LIB/slf4j-api.jar" "https://repo.maven.apache.org/maven2/org/slf4j/slf4j-api/2.0.13/slf4j-api-2.0.13.jar"
fi
if [ ! -s "$LIB/brigadier.jar" ]; then
  echo "   com.mojang:brigadier 1.2.9 (Mojang 官方 libraries，并入 agent jar 单副本)"
  curl -fsSL -o "$LIB/brigadier.jar" "https://libraries.minecraft.net/com/mojang/brigadier/1.2.9/brigadier-1.2.9.jar"
fi
# v9.1 修复：adventure 真品三件（历史 lib/adventure-key.jar 内容被 examination 投毒——
# 经自托管 dist/maven 循环进入 git；现改为 Central 直取 + Aliyun 镜像兜底，内容
# 已验证：key/Key、legacy/LegacyComponentSerializer、logger/slf4j/ComponentLogger）
fetch_adv() {
  local name="$1"; local path="$2"
  if [ ! -s "$LIB/$name.jar" ]; then
    echo "   net.kyori:$name"
    curl -fsSL --retry 3 --retry-delay 5 -o "$LIB/$name.jar" \
      "https://repo.maven.apache.org/maven2/$path" \
      || curl -fsSL --retry 3 --retry-delay 5 -o "$LIB/$name.jar" \
      "https://maven.aliyun.com/repository/public/$path" || { rm -f "$LIB/$name.jar"; return 1; }
  fi
}
fetch_adv adventure-key "net/kyori/adventure-key/4.17.0/adventure-key-4.17.0.jar"        || exit 1
fetch_adv adventure-legacy "net/kyori/adventure-text-serializer-legacy/4.17.0/adventure-text-serializer-legacy-4.17.0.jar" || exit 1
fetch_adv adventure-logger-slf4j "net/kyori/adventure-text-logger-slf4j/4.17.0/adventure-text-logger-slf4j-4.17.0.jar" || exit 1
# v9.1：examination-api——adventure 的真实编译依赖（历史被捆进坏 adventure-key.jar
# 里供编译，换真品后必须独立补齐）
fetch_adv examination "net/kyori/examination-api/1.3.0/examination-api-1.3.0.jar" || exit 1

CP="$LIB/nightconfig-core.jar:$LIB/nightconfig-toml.jar:$LIB/joml.jar:$LIB/datafixerupper.jar:$LIB/authlib.jar:$LIB/guava.jar:$LIB/netty.jar:$LIB/fastutil.jar:$LIB/commons-lang3.jar:$LIB/maven-artifact.jar:$LIB/adventure-api.jar:$LIB/adventure-key.jar:$LIB/adventure-text.jar:$LIB/adventure-legacy.jar:$LIB/adventure-logger-slf4j.jar:$LIB/examination.jar:$LIB/asm.jar:$LIB/asm-tree.jar:$LIB/asm-commons.jar:$LIB/asm-util.jar:$LIB/asm-analysis.jar:$LIB/gson.jar:$LIB/snakeyaml.jar:$LIB/json-simple.jar:$LIB/sponge-mixin.jar:$LIB/tiny-remapper.jar:$LIB/mapping-io.jar:$LIB/brigadier.jar:$LIB/slf4j-api.jar:$LIB/log4j-api.jar:$LIB/fabric-loader.jar"

echo "== [2/6] 编译全部内核源码 (javac, 含 nexus.translate / nexus.bukkit / org.bukkit 内核)"
rm -rf "$BUILD/classes"
mkdir -p "$BUILD/classes"
find "$ROOT/src" -name '*.java' | sort > "$BUILD/sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none -cp "$CP" -d "$BUILD/classes" @"$BUILD/sources.txt"
echo "   compiled: $(wc -l < "$BUILD/sources.txt") files"

echo "== [3/6] 编译 1.16.5 mojmap 存根 + nexus-verifier mod"
rm -rf "$BUILD/stubs" "$BUILD/verifier"
mkdir -p "$BUILD/stubs" "$BUILD/verifier"
find "$ROOT/legacy-stubs/src" -name '*.java' | sort > "$BUILD/stub_sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$BUILD/stubs" @"$BUILD/stub_sources.txt"
find "$ROOT/verifier-src" -name '*.java' | sort > "$BUILD/verifier_sources.txt"
# verifier 引用 nexus.api.NexusMod（内核编译产物）与存根
# CP 顺序：stubs 优先（v5：内核生成的 net.minecraft 桥接面不得遮蔽 1.16.5 mojmap 存根）
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none \
  -cp "$BUILD/stubs:$BUILD/classes" -d "$BUILD/verifier" @"$BUILD/verifier_sources.txt"
"$JDK/bin/jar" cf "$DIST/nexus-verifier.jar" -C "$BUILD/verifier" . \
  -C "$ROOT/verifier-src" fabric.mod.json
sha1sum "$DIST/nexus-verifier.jar" | cut -c1-40
echo "   verifier: $DIST/nexus-verifier.jar"

echo "== [3.5/6] 编译 v4 场景 fixtures（drop-in / mixin 冲突对 / 同名类库对 / 自动补全探针 / 双端探针）"
FIX="$DIST/fixtures"
rm -rf "$BUILD/fixtures" "$FIX"
mkdir -p "$BUILD/fixtures" "$FIX"
build_fixture() {
  local name="$1"; shift
  local has_meta="$1"; shift
  local srcdir="$ROOT/fixtures/src/$name"
  rm -rf "$BUILD/fixtures/$name"
  mkdir -p "$BUILD/fixtures/$name"
  find "$srcdir" -name '*.java' | sort > "$BUILD/fixtures/$name.sources.txt"
  "$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none \
    -cp "$BUILD/classes" -d "$BUILD/fixtures/$name" @"$BUILD/fixtures/$name.sources.txt"
  local jarargs=(-C "$BUILD/fixtures/$name" .)
  if [ "$has_meta" = "true" ]; then
    jarargs+=(-C "$srcdir" fabric.mod.json -C "$srcdir" "$name.mixins.json")
  fi
  "$JDK/bin/jar" cf "$FIX/fixture-$name.jar" "${jarargs[@]}"
  echo "   fixture: $FIX/fixture-$name.jar ($(sha1sum "$FIX/fixture-$name.jar" | cut -c1-12))"
}
build_fixture dropin false
build_fixture sharedlib-v1 false
build_fixture sharedlib-v2 false
build_fixture mixina true
build_fixture mixinb true
# autocontent / sideclient：元数据文件为 fabric.mod.json（无 mixins）
rm -rf "$BUILD/fixtures/autocontent" "$BUILD/fixtures/sideclient"
mkdir -p "$BUILD/fixtures/autocontent" "$BUILD/fixtures/sideclient"
find "$ROOT/fixtures/src/autocontent" -name '*.java' | sort > "$BUILD/fixtures/autocontent.sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none \
  -cp "$BUILD/classes" -d "$BUILD/fixtures/autocontent" @"$BUILD/fixtures/autocontent.sources.txt"
"$JDK/bin/jar" cf "$FIX/fixture-autocontent.jar" -C "$BUILD/fixtures/autocontent" . \
  -C "$ROOT/fixtures/src/autocontent" fabric.mod.json
find "$ROOT/fixtures/src/sideclient" -name '*.java' | sort > "$BUILD/fixtures/sideclient.sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none \
  -cp "$BUILD/classes" -d "$BUILD/fixtures/sideclient" @"$BUILD/fixtures/sideclient.sources.txt"
"$JDK/bin/jar" cf "$FIX/fixture-sideclient.jar" -C "$BUILD/fixtures/sideclient" . \
  -C "$ROOT/fixtures/src/sideclient" fabric.mod.json
echo "   fixtures complete: $(ls "$FIX" | wc -l) jars in $FIX"

echo "== [4/6] 打包资源"
cp -r "$ROOT/resources/." "$BUILD/classes/"

# v5 架构分离：MC 类型 API 类下沉 bay 本地重映射面（nexus-api.jar）
# （VerifyError 根治——见 scripts/split-kernel-api.py 头注释）
python3 "$ROOT/scripts/split-kernel-api.py" "$BUILD"
"$JDK/bin/jar" cf "$DIST/lib/nexus-api.jar" -C "$BUILD/api-classes" .

echo "== [5/6] 打 manifest 与 agent jar"
cat > "$BUILD/MANIFEST.MF" <<EOF
Manifest-Version: 1.0
Premain-Class: nexus.agent.NexusAgent
Agent-Class: nexus.agent.NexusAgent
Main-Class: nexus.selftest.SelfTest
Can-Redefine-Classes: true
Can-Retransform-Classes: true
Implementation-Title: NexusLoader
Implementation-Version: 2.0.0
EOF
# 注意：不声明 Class-Path！依赖全部经 NexusAgent 的 nexus-kernel URLClassLoader 隔离装载，
# 否则 fabric 宿主 LoaderUtil.verifyClasspath 会因 duplicate ASM/fabric-loader 类拒绝启动。
# v3: brigadier 并入 agent jar（system classpath 单副本——内核/宿主/mod 三方同一 Class，
# RegisterCommandsEvent.getDispatcher() 的跨加载器类型一致性的根基）
mkdir -p "$BUILD/brigadier"
(cd "$BUILD/brigadier" && "$JDK/bin/jar" xf "$ROOT/lib/brigadier.jar")
cp -r "$BUILD/brigadier/com" "$BUILD/classes/"
"$JDK/bin/jar" cfm "$DIST/nexus-loader.jar" "$BUILD/MANIFEST.MF" -C "$BUILD/classes" .
cp "$LIB"/nightconfig-core.jar "$LIB"/nightconfig-toml.jar "$LIB"/joml.jar "$LIB"/datafixerupper.jar "$LIB"/authlib.jar "$LIB"/guava.jar "$LIB"/netty.jar "$LIB"/fastutil.jar "$LIB"/commons-lang3.jar "$LIB"/maven-artifact.jar "$LIB"/adventure-api.jar "$LIB"/adventure-key.jar "$LIB"/adventure-text.jar "$LIB"/adventure-legacy.jar "$LIB"/adventure-logger-slf4j.jar "$LIB"/examination.jar "$LIB"/asm.jar "$LIB"/asm-tree.jar "$LIB"/asm-commons.jar "$LIB"/asm-util.jar "$LIB"/asm-analysis.jar \
   "$LIB"/gson.jar "$LIB"/snakeyaml.jar "$LIB"/json-simple.jar "$LIB"/sponge-mixin.jar "$LIB"/fabric-loader.jar \
   "$LIB"/tiny-remapper.jar "$LIB"/mapping-io.jar "$LIB"/slf4j-api.jar "$LIB"/log4j-api.jar "$DIST/lib/"

echo "== [6/6] 产物"
ls -la "$DIST" "$DIST/lib"
echo "BUILD OK: $DIST/nexus-loader.jar + $DIST/nexus-verifier.jar"

echo "== [6.5/7] Fat Jar（自测用，含 MC 桩）+ Universal Jar（安装器用，剔除 MC 桩防 classpath 遮蔽）"
python3 "$ROOT/scripts/build_fatjar.py" "$ROOT"
python3 "$ROOT/scripts/build_fatjar.py" "$ROOT" --universal

echo "== [7/7] F9: nexus-installer.jar（HMCL 兼容安装器）+ 内嵌依赖清单"
INST_BUILD="$BUILD/installer"
rm -rf "$INST_BUILD"
mkdir -p "$INST_BUILD"
find "$ROOT/installer/src" -name '*.java' | sort > "$INST_BUILD/sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$INST_BUILD" @"$INST_BUILD/sources.txt"
# 内嵌清单：dist/lib 真实 SHA1/大小 + Maven 坐标 + 仓库来源 + dist/maven 布局导出
python3 - "$ROOT" "$INST_BUILD" <<'PY'
import hashlib, json, os, shutil, sys
root, inst = sys.argv[1], sys.argv[2]

def sha1(p):
    return hashlib.sha1(open(p, "rb").read()).hexdigest()

CENTRAL = "https://repo.maven.apache.org/maven2"
FABRIC = "https://maven.fabricmc.net"
MOJANG = "https://libraries.minecraft.net"
NEXUS = "https://raw.githubusercontent.com/fyttt7893/Project-Nexus-Singularity/main/dist/maven"

# localFile -> (group, artifact, repo, version or None=从 jar manifest 读)
TABLE = {
    "asm.jar":            ("org.ow2.asm", "asm", CENTRAL, "9.11.1"),
    "asm-tree.jar":       ("org.ow2.asm", "asm-tree", CENTRAL, "9.11.1"),
    "asm-commons.jar":    ("org.ow2.asm", "asm-commons", CENTRAL, "9.11.1"),
    "asm-util.jar":       ("org.ow2.asm", "asm-util", CENTRAL, "9.11.1"),
    "asm-analysis.jar":   ("org.ow2.asm", "asm-analysis", CENTRAL, "9.11.1"),
    "gson.jar":           ("com.google.code.gson", "gson", CENTRAL, "2.11.0"),
    "snakeyaml.jar":      ("org.yaml", "snakeyaml", CENTRAL, "2.2"),
    "json-simple.jar":    ("com.googlecode.json-simple", "json-simple", CENTRAL, "1.1.1"),
    "sponge-mixin.jar":   ("net.fabricmc", "sponge-mixin", FABRIC, None),
    "fabric-loader.jar":  ("net.fabricmc", "fabric-loader", FABRIC, None),
    "tiny-remapper.jar":  ("net.fabricmc", "tiny-remapper", FABRIC, None),
    "mapping-io.jar":     ("net.fabricmc", "mapping-io", FABRIC, "0.7.1"),
    "slf4j-api.jar":      ("org.slf4j", "slf4j-api", CENTRAL, "2.0.13"),
    "log4j-api.jar":      ("org.apache.logging.log4j", "log4j-api", CENTRAL, "2.22.1"),
    "joml.jar":           ("org.joml", "joml", CENTRAL, "1.10.5"),
    "datafixerupper.jar": ("com.mojang", "datafixerupper", MOJANG, "6.0.8"),
    "authlib.jar":        ("com.mojang", "authlib", MOJANG, "3.11.49"),
    "guava.jar":          ("io.github.nexusloader", "guava-nexus", NEXUS, "32.1.2-nexus"),
    "netty.jar":          ("io.github.nexusloader", "netty-merged", NEXUS, "1.0.0"),
    "fastutil.jar":       ("it.unimi.dsi", "fastutil", CENTRAL, "8.5.12"),
    "commons-lang3.jar":  ("org.apache.commons", "commons-lang3", CENTRAL, "3.14.0"),
    "maven-artifact.jar": ("org.apache.maven", "maven-artifact", CENTRAL, "3.9.6"),
    "nightconfig-core.jar": ("com.electronwill.nightconfig", "core", CENTRAL, "3.6.7"),
    "nightconfig-toml.jar": ("com.electronwill.nightconfig", "toml", CENTRAL, "3.6.7"),
    # v9.1：adventure 家族坐标修正——key 历史自托管 jar 内容投毒（examination 冒充
    # Key），改指 Central 真品；legacy/logger-slf4j 为 90 编译错误补齐的新增真依赖
    "adventure-api.jar":  ("net.kyori", "adventure-api", CENTRAL, "4.17.0"),
    "adventure-key.jar":   ("net.kyori", "adventure-key", CENTRAL, "4.17.0"),
    "adventure-text.jar":  ("net.kyori", "adventure-text-serializer-plain", CENTRAL, "4.17.0"),
    "adventure-legacy.jar": ("net.kyori", "adventure-text-serializer-legacy", CENTRAL, "4.17.0"),
    "adventure-logger-slf4j.jar": ("net.kyori", "adventure-text-logger-slf4j", CENTRAL, "4.17.0"),
    "examination.jar":    ("net.kyori", "examination-api", CENTRAL, "1.3.0"),
}

def sidecar_version(fname):
    """v9：下载期落盘的真实版本 sidecar（lib/<artifact>.version）优先于 manifest。"""
    sc = os.path.join(root, "lib", fname.replace(".jar", ".version"))
    if os.path.isfile(sc):
        ver = open(sc).read().strip()
        if ver:
            return ver
    return None


def jar_version(path, fallback):
    try:
        with __import__("zipfile").ZipFile(path) as zf:
            mf = zf.read("META-INF/MANIFEST.MF").decode("utf-8", "replace")
        for line in mf.splitlines():
            if line.startswith("Implementation-Version:"):
                return line.split(":", 1)[1].strip()
    except Exception:
        pass
    return fallback

libs = []
maven_layout = []
for fname in sorted(os.listdir(os.path.join(root, "dist", "lib"))):
    if not fname.endswith(".jar"):
        continue
    entry = TABLE.get(fname)
    if entry is None:
        continue
    group, artifact, repo, ver = entry
    p = os.path.join(root, "dist", "lib", fname)
    if ver is None:
        # v9：sidecar（真实版本） -> jar manifest -> 显式失败（绝不发布 1.0.0 假坐标）
        ver = sidecar_version(fname) or jar_version(p, None)
        if ver is None:
            raise SystemExit("FATAL: cannot resolve real version of %s "
                             "(no sidecar, no manifest Implementation-Version)" % fname)
    coord = "%s:%s:%s" % (group, artifact, ver)
    sha = sha1(p)
    size = os.path.getsize(p)
    libs.append({"name": coord, "sha1": sha, "size": size, "repo": repo,
                 "localFile": fname})
    # dist/maven 布局（GitHub raw 托管面）
    dest = os.path.join(root, "dist", "maven",
                        group.replace(".", "/"), artifact, ver,
                        "%s-%s.jar" % (artifact, ver))
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    shutil.copyfile(p, dest)
    maven_layout.append(dest)

manifest = {"installerVersion": "1.0.0", "libraries": libs}
with open(os.path.join(inst, "nexus-installer-manifest.json"), "w") as f:
    json.dump(manifest, f, indent=2)
print("installer manifest: %d libraries (real sha1) + dist/maven layout exported" % len(libs))
PY
cat > "$BUILD/INSTALLER_MANIFEST.MF" <<EOF
Manifest-Version: 1.0
Main-Class: nexus.installer.InstallerMain
Implementation-Title: NexusLoader-Installer
Implementation-Version: 1.0.0
EOF
# HMCL 本地文件安装识别面：Forge 旧式 install_profile.json（ForgeOldInstallTask 真实消费字段：
# install.path=库坐标、install.filePath=jar 内 universal 布局路径、versionInfo=完整版本 JSON）
python3 - "$ROOT" "$INST_BUILD" <<'PROFILE'
import json, os, sys
root, inst = sys.argv[1], sys.argv[2]
manifest = json.load(open(os.path.join(inst, "nexus-installer-manifest.json")))


def sha1(path):
    import hashlib
    return hashlib.sha1(open(path, "rb").read()).hexdigest()


# nexus-loader 本体条目（V9.2：优先 fat jar——自包含全部运行时依赖，
# HMCL old-install 仅需提取这一个 universal jar，无需下载 asm/gson/fabric-loader）
loader_jar = os.path.join(root, "dist", "nexus-loader-universal.jar")
if not os.path.isfile(loader_jar):
    loader_jar = os.path.join(root, "dist", "nexus-loader-fat.jar")
if not os.path.isfile(loader_jar):
    loader_jar = os.path.join(root, "dist", "nexus-loader.jar")
loader_ver = "2.0.0"
try:
    import zipfile
    with zipfile.ZipFile(loader_jar) as zf:
        mf = zf.read("META-INF/MANIFEST.MF").decode("utf-8", "replace")
    for line in mf.splitlines():
        if line.startswith("Implementation-Version:"):
            loader_ver = line.split(":", 1)[1].strip()
except Exception:
    pass
loader_entry = {
    "name": "io.github.nexusloader:nexus-loader:" + loader_ver,
    "downloads": {"artifact": {
        "path": "io/github/nexusloader/nexus-loader/%s/nexus-loader-%s.jar" % (loader_ver, loader_ver),
        "sha1": sha1(loader_jar), "size": os.path.getsize(loader_jar),
        "url": "https://raw.githubusercontent.com/fyttt7893/Project-Nexus-Singularity/main/dist/maven/io/github/nexusloader/nexus-loader/%s/nexus-loader-%s.jar" % (loader_ver, loader_ver)}},
}
libs = [loader_entry]
# V9.2：HMCL 内嵌 profile 只声明自包含 fat loader（1 项）。
# 旧实现声明 27 项独立库但安装器内并不内嵌它们，HMCL 需逐项联网下载；
# Maven Central 限流/内网环境下即出现“asm/gson/fabric-loader 缺失”。
# fat jar 已包含全部依赖（org/objectweb/asm、com/google/gson、net/fabricmc），
# 且 NexusAgent 的内核类加载器以自身 jar 为首选 URL，缺 dist/lib 也能运行。
maven_path = loader_entry["downloads"]["artifact"]["path"]
version_info = {
    "id": "NexusLoader",
    "inheritsFrom": "1.21.1",
    "releaseTime": "2026-12-27T00:00:00+00:00",
    "time": "2026-12-27T00:00:00+00:00",
    "type": "release",
    "formatVersion": 1,
    "arguments": {
        "game": ["--nexusInstance", "NexusLoader"],
        "jvm": ["-javaagent:${library_directory}/" + maven_path,
                "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                "--add-opens", "java.base/java.net=ALL-UNNAMED",
                "-Dnexus.home=${game_directory}", "-Xmx4G"]},
    "minecraftArguments": "--nexusInstance NexusLoader",
    "libraries": libs,
    "minimumLauncherVersion": 21,
}
# v8 F9 修复：install 对象补全 HMCL ForgeInstall 真实契约字段
# （reference/HMCL ForgeInstallProfile.java：profileName/target/minecraft/version/
#   path/filePath —— v6 只写 path/filePath 导致 HMCL 读 install.minecraft 为 null，
#   报"需要的游戏版本为 null"；v8 补 minecraft/target/version/profileName 根治）
profile = {
    "profile": "NexusLoader",
    "version": loader_ver,
    "minecraft": "1.21.1",
    "install": {
        "profileName": "NexusLoader",
        "minecraft": "1.21.1",
        "target": loader_ver,
        "version": loader_ver,
        "path": "io.github.nexusloader:nexus-loader:" + loader_ver,
        "filePath": "maven/" + maven_path,
        "hideServer": False,
    },
    "versionInfo": version_info,
}
with open(os.path.join(inst, "install_profile.json"), "w") as f:
    json.dump(profile, f, indent=2)
print("install_profile.json embedded (HMCL ForgeOldInstallTask-compatible)")
PROFILE
# universal jar 内嵌（HMCL old-install 提取目标）
mkdir -p "$INST_BUILD/maven/$(dirname x)/" 2>/dev/null || true
UPATH="$INST_BUILD/$(python3 -c "
import json
p = json.load(open('$INST_BUILD/install_profile.json'))
g, a, v = p['install']['path'].split(':')
print('maven/%s/%s/%s/%s-%s.jar' % (g.replace('.', '/'), a, v, a, v))")"
mkdir -p "$(dirname "$UPATH")"
cp "$ROOT/dist/nexus-loader-universal.jar" "$UPATH" 2>/dev/null \
  || cp "$ROOT/dist/nexus-loader-fat.jar" "$UPATH" 2>/dev/null \
  || cp "$ROOT/dist/nexus-loader.jar" "$UPATH"
# V9.2：同步导出 loader 到 dist/maven（修复 raw.githubusercontent 404：
# 旧构建只导出 dist/lib 下的依赖，loader 自身从未进入 maven 布局）
LOADER_REL="$(python3 -c "
import json
p = json.load(open('$INST_BUILD/install_profile.json'))
print(p['install']['filePath'])")"
mkdir -p "$ROOT/dist/$(dirname "$LOADER_REL")"
cp "$ROOT/dist/nexus-loader-universal.jar" "$ROOT/dist/$LOADER_REL" 2>/dev/null \
  || cp "$ROOT/dist/nexus-loader-fat.jar" "$ROOT/dist/$LOADER_REL" 2>/dev/null \
  || cp "$ROOT/dist/nexus-loader.jar" "$ROOT/dist/$LOADER_REL"
"$JDK/bin/jar" cfm "$DIST/nexus-installer.jar" "$BUILD/INSTALLER_MANIFEST.MF" \
  -C "$INST_BUILD" .
sha1sum "$DIST/nexus-installer.jar" | cut -c1-40
echo "   installer: $DIST/nexus-installer.jar"

# v9：剔除 dist/maven 中 fabric-loader 的历史假版本目录（1.0.0 从未存在于
# maven.fabricmc.net——远端解析必 404 的根因），只保留 sidecar 记录的真实版本。
FLVER_REAL="$(cat "$LIB/fabric-loader.version")"
for stale in "$ROOT"/dist/maven/net/fabricmc/fabric-loader/*/; do
  stale_name="$(basename "$stale")"
  if [ "$stale_name" != "$FLVER_REAL" ]; then
    echo "   removing stale fake fabric-loader version dir: $stale_name"
    rm -rf "$stale"
  fi
done

echo "BUILD OK: $DIST/nexus-loader.jar + $DIST/nexus-verifier.jar + $DIST/nexus-installer.jar + $DIST/nexus-loader-fat.jar"
