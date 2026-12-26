#!/usr/bin/env bash
# NexusLoader 构建脚本 v2：真实依赖下载 + javac 编译 + verifier mod 构建 + 打包
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/jdks/jdk21}"
LIB="$ROOT/lib"
DIST="$ROOT/dist"
BUILD="$ROOT/build"
ASMFMT="https://repo.maven.apache.org/maven2/org/ow2/asm/%s/%s/%s-%s.jar"
GSON_URL="https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar"
FABRIC_MAVEN="https://maven.fabricmc.net"

ASM_VER="9.11.1"   # 9.11.1：支持解析 class file V69+（Java 25 mod 的 ExitGuard 必需，Round 7 真实案例）
mkdir -p "$LIB" "$DIST/lib" "$BUILD/classes"

echo "== [1/6] 下载真实依赖"
for a in asm asm-tree asm-commons asm-util; do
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
if [ ! -s "$LIB/sponge-mixin.jar" ]; then
  echo "   net.fabricmc:sponge-mixin (latest release)"
  MIXVER=$(curl -fsSL "$FABRIC_MAVEN/net/fabricmc/sponge-mixin/maven-metadata.xml" | sed -n 's/.*<release>\([^<]*\)<\/release>.*/\1/p')
  echo "   -> $MIXVER"
  curl -fsSL -o "$LIB/sponge-mixin.jar" "$FABRIC_MAVEN/net/fabricmc/sponge-mixin/$MIXVER/sponge-mixin-$MIXVER.jar"
fi
if [ ! -s "$LIB/fabric-loader.jar" ]; then
  echo "   net.fabricmc:fabric-loader (latest stable)"
  FLVER=$(curl -fsSL "https://meta.fabricmc.net/v2/versions/loader" | python3 -c "import json,sys;d=json.load(sys.stdin);print(next(v['version'] for v in d if v.get('stable')))")
  echo "   -> $FLVER"
  curl -fsSL -o "$LIB/fabric-loader.jar" "$FABRIC_MAVEN/net/fabricmc/fabric-loader/$FLVER/fabric-loader-$FLVER.jar"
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

CP="$LIB/nightconfig-core.jar:$LIB/nightconfig-toml.jar:$LIB/joml.jar:$LIB/datafixerupper.jar:$LIB/authlib.jar:$LIB/guava.jar:$LIB/netty.jar:$LIB/fastutil.jar:$LIB/commons-lang3.jar:$LIB/maven-artifact.jar:$LIB/adventure-api.jar:$LIB/adventure-key.jar:$LIB/adventure-text.jar:$LIB/asm.jar:$LIB/asm-tree.jar:$LIB/asm-commons.jar:$LIB/asm-util.jar:$LIB/gson.jar:$LIB/sponge-mixin.jar:$LIB/tiny-remapper.jar:$LIB/mapping-io.jar:$LIB/brigadier.jar:$LIB/slf4j-api.jar:$LIB/log4j-api.jar:$LIB/fabric-loader.jar"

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
cp "$LIB"/nightconfig-core.jar "$LIB"/nightconfig-toml.jar "$LIB"/joml.jar "$LIB"/datafixerupper.jar "$LIB"/authlib.jar "$LIB"/guava.jar "$LIB"/netty.jar "$LIB"/fastutil.jar "$LIB"/commons-lang3.jar "$LIB"/maven-artifact.jar "$LIB"/adventure-api.jar "$LIB"/adventure-key.jar "$LIB"/adventure-text.jar "$LIB"/asm.jar "$LIB"/asm-tree.jar "$LIB"/asm-commons.jar "$LIB"/asm-util.jar \
   "$LIB"/gson.jar "$LIB"/sponge-mixin.jar "$LIB"/fabric-loader.jar \
   "$LIB"/tiny-remapper.jar "$LIB"/mapping-io.jar "$LIB"/slf4j-api.jar "$LIB"/log4j-api.jar "$DIST/lib/"

echo "== [6/6] 产物"
ls -la "$DIST" "$DIST/lib"
echo "BUILD OK: $DIST/nexus-loader.jar + $DIST/nexus-verifier.jar"
