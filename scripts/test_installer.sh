#!/usr/bin/env bash
# test_installer.sh — nexus-installer 沙箱验收（模拟 HMCL 命令行调用；非游戏测试）
# 用法: bash scripts/test_installer.sh            # 被测对象 = installer/src 现场构建
#       INSTALLER_JAR=dist/nexus-installer.jar bash scripts/test_installer.sh   # 验收预构建产物
# 判定: 全部断言通过 -> exit 0；任一失败 -> exit 1（带证据输出）
#
# SA-1.3 变更：
#  - 被测安装器默认从当前 installer/src 现场编译打包（此前只跑 dist/nexus-installer.jar，
#    源码改动不会被本脚本行使；dist/ 产物不动，资源复用 dist 侧真实 universal）。
#  - 新增红线断言：version.json / sidecar 零外部仓库引用（maven central / fabricmc / mojang）；
#    自包含但含宿主桩名的 loader 在 client / server / --jar 三条路径均被写盘前拒绝且零写盘；
#    thin loader 在 server 模式同样拒绝（此前 server 模式无任何门）。
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# JDK 探测顺序：$JDK -> 仓库约定 tools/jdk21 -> 历史沙箱路径（沙箱 JDK 位置会漂移）
if [ -z "${JDK:-}" ]; then
  for __j in "$ROOT/tools/jdk21" "/home/z/my-project/tools/jdk21" "/home/z/jdks/jdk21"; do
    [ -x "$__j/bin/java" ] && JDK="$__j" && break
  done
fi
JDK="${JDK:-/home/z/jdks/jdk21}"
JAVABIN="$JDK/bin/java"
JAVACBIN="$JDK/bin/javac"
JARBIN="$JDK/bin/jar"
UNIVERSAL="$ROOT/dist/nexus-loader-universal.jar"
THIN_SRC="$ROOT/dist/nexus-loader.jar"
PREBUILT="$ROOT/dist/nexus-installer.jar"
PASS=0
FAIL=0

say() { echo "[F9-TEST] $*"; }
ok()  { PASS=$((PASS+1)); say "PASS: $*"; }
bad() { FAIL=$((FAIL+1)); say "FAIL: $*"; }
fatal() { echo "FATAL: $*"; exit 2; }

# 外部仓库黑名单（与 VersionJsonGenerator.FORBIDDEN_HOSTS 同步；文本级断言用）
FORBID_RE='maven\.apache\.org|maven\.fabricmc\.net|meta\.fabricmc\.net|libraries\.minecraft\.net|launchermeta\.mojang\.com|mojang\.com'

# ---------- 临时目录与清理 ----------
TMC=""; BUILD=""; EMPTY=""; THIN=""; STUB=""; SRV=""; EXPL=""; PROBE=""
cleanup() {
  rm -rf "$TMC" "$BUILD" "$EMPTY" "$THIN" "$STUB" "$SRV" "$EXPL" "$PROBE" 2>/dev/null
}
trap cleanup EXIT

# ---------- 前置：JDK + 资源来源 ----------
[ -x "$JAVABIN" ] || fatal "no java under $JDK (set JDK=/path/to/jdk21)"
[ -x "$JAVACBIN" ] || fatal "no javac under $JDK (set JDK=/path/to/jdk21)"
[ -x "$JARBIN" ] || fatal "no jar tool under $JDK"
[ -f "$UNIVERSAL" ] || fatal "$UNIVERSAL missing (run build.sh; 自包含 loader 来源)"
[ -f "$PREBUILT" ] || fatal "$PREBUILT missing (run build.sh; 内嵌依赖清单来源)"
[ -f "$THIN_SRC" ] || fatal "$THIN_SRC missing (run build.sh; thin loader 负例来源)"

# ---------- 被测对象：默认现场构建自 installer/src；INSTALLER_JAR 可指定预构建产物 ----------
if [ -n "${INSTALLER_JAR:-}" ]; then
  INSTALLER="$INSTALLER_JAR"
  [ -f "$INSTALLER" ] || fatal "INSTALLER_JAR=$INSTALLER not found"
  say "被测安装器: 预构建产物 $INSTALLER"
else
  BUILD="$(mktemp -d /tmp/nexus-f9-build-XXXXXX)"
  say "被测安装器: 现场构建自 installer/src（资源复用 dist/ 真实 universal）"
  find "$ROOT/installer/src" -name '*.java' | sort > "$BUILD/sources.txt"
  "$JAVACBIN" -encoding UTF-8 -nowarn -proc:none -d "$BUILD/classes" @"$BUILD/sources.txt" \
    || fatal "installer/src 编译失败"
  # 资源 1：内嵌依赖清单（仅诊断面；自包含单库安装不消费）—— 复用 dist 产物
  (cd "$BUILD/classes" && "$JARBIN" xf "$PREBUILT" nexus-installer-manifest.json) \
    || fatal "提取 nexus-installer-manifest.json 失败"
  # 资源 2：install_profile.json —— 走 InstallProfileBuilder --emit 真实路径
  #          （内含单库 / 自包含 / 非桩门；与 build.sh 内嵌面契约一致）
  "$JAVABIN" -cp "$BUILD/classes" nexus.installer.InstallProfileBuilder \
    --emit "$BUILD/classes/install_profile.json" 1.21.1 --loader-jar "$UNIVERSAL" \
    || fatal "InstallProfileBuilder --emit 失败"
  FP="$(python3 -c "import json;print(json.load(open('$BUILD/classes/install_profile.json'))['install']['filePath'])")"
  case "$FP" in
    maven/io/github/nexusloader/nexus-loader/*) ;;
    *) fatal "install_profile.filePath 异常: $FP";;
  esac
  mkdir -p "$BUILD/classes/$(dirname "$FP")"
  cp "$UNIVERSAL" "$BUILD/classes/$FP"
  printf 'Manifest-Version: 1.0\nMain-Class: nexus.installer.InstallerMain\nImplementation-Title: NexusLoader-Installer\n' \
    > "$BUILD/MANIFEST.MF"
  "$JARBIN" cfm "$BUILD/nexus-installer.jar" "$BUILD/MANIFEST.MF" -C "$BUILD/classes" . \
    || fatal "打包被测安装器失败"
  INSTALLER="$BUILD/nexus-installer.jar"
fi
say "INSTALLER=$INSTALLER"

# ---------- 夹具：自包含但夹带宿主桩名条目的 loader（名字探针，非真实类；不触碰任何 net/minecraft 类） ----------
# loaderHardVerify 按 zip 条目名前缀判定，故仅需在真实 universal 上追加两条桩名条目即可
# 确定性复现"自包含门通过但含桩"的缺陷形态（dist/nexus-loader-fat.jar 的真实缺陷即此类）。
make_stub_loader() {  # $1 = 输出 jar 路径
  local out="$1" pd
  pd="$(mktemp -d /tmp/nexus-f9-probe-XXXXXX)"
  mkdir -p "$pd/net/minecraft" "$pd/com/mojang"
  echo "SA-1.3 stub-name probe (not a class)" > "$pd/net/minecraft/STUB_PROBE.txt"
  echo "SA-1.3 stub-name probe (not a class)" > "$pd/com/mojang/STUB_PROBE.txt"
  cp "$UNIVERSAL" "$out"
  (cd "$pd" && "$JARBIN" uf "$out" net/minecraft/STUB_PROBE.txt com/mojang/STUB_PROBE.txt)
  rm -rf "$pd"
}
# 基础版本夹具（vanilla 1.21.1 最小 JSON）
seed_mc_dir() {  # $1 = 目标 .minecraft 目录
  mkdir -p "$1/versions/1.21.1"
  cat > "$1/versions/1.21.1/1.21.1.json" <<'EOF'
{"id":"1.21.1","type":"release","mainClass":"net.minecraft.client.main.Main",
 "releaseTime":"2024-08-08T13:23:49+00:00",
 "minecraftArguments":"--username ${auth_player_name}",
 "libraries":[{"name":"com.mojang:brigadier:1.2.9"}]}
EOF
}

# ---------- 环境准备：全新假 .minecraft ----------
TMC="$(mktemp -d /tmp/nexus-f9-XXXXXX)"
seed_mc_dir "$TMC"
say "fake .minecraft at $TMC (with versions/1.21.1)"

# ---------- [1] --help ----------
if "$JAVABIN" -jar "$INSTALLER" --help > "$TMC/help.out" 2>&1; then
  grep -q "installClient" "$TMC/help.out" && ok "--help 输出用法（含 installClient 约定）" \
    || bad "--help 缺少用法说明"
else
  bad "--help 退出码非 0"
fi
# 帮助文本不得再宣传外部镜像（29 库时代残留）
if grep -qE "Maven Central|Fabric Maven|maven\.apache|fabricmc\.net" "$TMC/help.out"; then
  bad "--help 仍宣传外部镜像（Maven Central / Fabric Maven）"
else
  ok "--help 零外部镜像宣传（单库自包含）"
fi

# ---------- [2] 模拟 HMCL 调用：--installClient <dir> --version 1.21.1 ----------
OUT="$("$JAVABIN" -jar "$INSTALLER" --installClient "$TMC" --version 1.21.1 --offline --verbose 2>&1)"
CODE=$?
if [ $CODE -eq 0 ]; then
  ok "HMCL 约定调用 --installClient <dir> 退出码 0"
else
  bad "安装退出码 $CODE：$OUT"
fi
echo "$OUT" | tail -6 | sed 's/^/    /'
echo "$OUT" | grep -qE "下载=[1-9]" && bad "自包含安装触发了联网下载" \
  || ok "自包含安装零下载（downloaded=0）"

# ---------- [3] version JSON 存在 + 真实结构 ----------
VJ="$TMC/versions/NexusLoader/NexusLoader.json"
[ -f "$VJ" ] && ok "生成 versions/NexusLoader/NexusLoader.json" || bad "缺少 $VJ"
STRUCT=$(python3 - "$VJ" <<'PY'
import json, os, sys
p = sys.argv[1]
v = json.load(open(p))
errs = []
if v.get("id") != "NexusLoader": errs.append("id != NexusLoader")
if v.get("inheritsFrom") != "1.21.1": errs.append("inheritsFrom != 1.21.1")
if v.get("type") != "release": errs.append("type != release")
if "mainClass" in v: errs.append("mainClass 应由 inheritsFrom 继承（不得硬编码）")
args = v.get("arguments") or {}
jvm = args.get("jvm") or []
if not any(isinstance(a, str) and a.startswith("-javaagent:") for a in jvm):
    errs.append("jvmArguments 缺少 -javaagent 注入")
if not any(a == "--add-opens" for a in jvm): errs.append("jvmArguments 缺少 --add-opens")
libs = v.get("libraries") or []
names = [l.get("name", "?") for l in libs]
if len(libs) < 1: errs.append("libraries 为空（loader 本体缺失）")
# V9.3：自包含 loader —— version.json 不得声明任何需 HMCL 联网下载的内部依赖
if len(libs) != 1: errs.append("libraries 应仅含自包含 loader，实得 %d 项: %s" % (len(libs), names))
elif not names[0].startswith("io.github.nexusloader:nexus-loader:"):
    errs.append("唯一 library 非 nexus-loader: " + names[0])
if not any(n.startswith("io.github.nexusloader:nexus-loader:") for n in names):
    errs.append("缺少 nexus-loader 本体库条目")
# SA-1.3：-javaagent 必须指向唯一声明库的本地 maven 路径（不得指向其它 jar）
if libs:
    want = libs[0].get("downloads", {}).get("artifact", {}).get("path")
    if not any(a == "-javaagent:${library_directory}/" + want for a in jvm):
        errs.append("-javaagent 未指向唯一声明库路径: " + str(want))
forbidden = ("maven.apache.org", "maven.fabricmc.net", "meta.fabricmc.net",
             "libraries.minecraft.net", "launchermeta.mojang.com", "mojang.com")
for l in libs:
    dl = (l.get("downloads") or {}).get("artifact") or {}
    if not dl.get("sha1"): errs.append(l.get("name", "?") + " 无 sha1"); break
    path = dl.get("path")
    if not path: errs.append(l.get("name", "?") + " 无 path"); break
    url = dl.get("url", "")
    # SA-1.3：artifact.url 只允许 Nexus 自托管仓库，绝不指向 maven central / fabricmc / mojang
    hit = [f for f in forbidden if f in url]
    if hit: errs.append("artifact.url 指向外部仓库 %s: %s" % (hit[0], url)); break
    if "Project-Nexus-Singularity" not in url: errs.append("artifact.url 非 Nexus 自托管仓库: " + url); break
    fp = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(p))), "libraries", path)
    if not os.path.isfile(fp): errs.append("声明文件不存在: " + path); break
    import hashlib
    got = hashlib.sha1(open(fp, "rb").read()).hexdigest()
    if got != dl["sha1"]: errs.append("SHA1 不符: " + path); break
print("STRUCTURE_ERR: " + "; ".join(errs) if errs else "STRUCTURE_OK %d libs verified" % len(libs))
PY
)
echo "$STRUCT" | sed 's/^/    /'
case "$STRUCT" in
  STRUCTURE_OK*) ok "version JSON 结构（id/inheritsFrom/jvmArguments/libraries==1/SHA1 全库校验/artifact.url 自托管）";;
  *) bad "version JSON 结构或依赖声明异常: $STRUCT";;
esac
# SA-1.3：文本级零外部仓库引用（覆盖 jvm 参数等任何角落）
if grep -qE "$FORBID_RE" "$VJ" 2>/dev/null; then
  bad "version.json 含外部仓库引用: $(grep -oE "$FORBID_RE" "$VJ" | sort -u | tr '\n' ' ')"
else
  ok "version.json 零外部仓库引用（maven central / fabricmc / mojang）"
fi

# ---------- [4] 依赖真实落位 + libraries/ 下绝无宿主桩 jar ----------
NL="$TMC/libraries/io/github/nexusloader/nexus-loader"
if ls "$NL"/*/nexus-loader-*.jar >/dev/null 2>&1; then
  ok "nexus-loader.jar 部署至 libraries（maven 布局）"
else
  bad "libraries 中无 nexus-loader jar"
fi
CNT=$(python3 -c "
import json
v = json.load(open('$VJ'))
print(sum(1 for l in v['libraries']
         if __import__('os').path.isfile(__import__('os').path.join('$TMC','libraries',
             l['downloads']['artifact']['path']))))
" 2>/dev/null || echo 0)
TOT=$(python3 -c "
import json
print(len(json.load(open('$VJ'))['libraries']))" 2>/dev/null || echo 0)
if [ "$CNT" = "$TOT" ] && [ "$TOT" -ge 1 ]; then
  ok "全部 $TOT 项依赖文件真实存在（$CNT 项验证通过）"
else
  bad "依赖落位不完整（$CNT/$TOT）"
fi
# SA-1.3：libraries/ 下不得多出任何未声明 jar（29 库残留面），且落盘 loader 零 net/minecraft、com/mojang 条目
LIBCNT=$(python3 -c "
import os, zipfile
root = '$TMC/libraries'
jars = [os.path.join(dp, f) for dp, _, fs in os.walk(root) for f in fs if f.endswith('.jar')]
stubs = []
for j in jars:
    with zipfile.ZipFile(j) as z:
        stubs += [(os.path.basename(j), n) for n in z.namelist()
                  if n.startswith('net/minecraft/') or n.startswith('com/mojang/')]
print('%d jars, stubs=%d' % (len(jars), len(stubs)))
" 2>/dev/null || echo "scan-failed")
case "$LIBCNT" in
  "1 jars, stubs=0") ok "libraries/ 仅 1 个 jar 且零宿主桩条目（无 29 库残留、无 classpath 遮蔽）";;
  *) bad "libraries/ 异常: $LIBCNT";;
esac

# ---------- [4b] install_profile.json（运行期 + jar 内嵌，HMCL ForgeOldInstallTask 面）----------
IP="$TMC/versions/NexusLoader/install_profile.json"
RES=$(python3 - "$TMC" "$INSTALLER" "$IP" <<'PY'
import hashlib, io, json, os, sys, zipfile
tmc, inst, ip = sys.argv[1:4]; errs = []
def sha(p): return hashlib.sha1(open(p, "rb").read()).hexdigest()
if not os.path.isfile(ip): errs.append("缺少 versions/NexusLoader/install_profile.json")
else:
    prof = json.load(open(ip))
    libs = prof.get("versionInfo", {}).get("libraries") or []
    if not libs: errs.append("运行期 install_profile libraries 为空")
    # V9.6 红线：运行期 install_profile 与 version.json 同样只允许自包含单库
    if len(libs) != 1:
        errs.append("运行期 install_profile libraries 应为单库，实得 %d 项: %s"
                    % (len(libs), [l.get("name", "?") for l in libs]))
    elif not libs[0].get("name", "").startswith("io.github.nexusloader:nexus-loader:"):
        errs.append("运行期 install_profile 唯一库非 nexus-loader: "
                    + libs[0].get("name", "?"))
    for l in libs:
        a = (l.get("downloads") or {}).get("artifact") or {}
        f = os.path.join(tmc, "libraries", a.get("path", ""))
        if not os.path.isfile(f): errs.append("声明文件不存在: " + a.get("path", "?")); break
        if sha(f) != a.get("sha1"): errs.append("SHA1 不符: " + a["path"]); break
    # SA-1.3：运行期 install_profile 全文零外部仓库引用
    forbidden = ("maven.apache.org", "maven.fabricmc.net", "meta.fabricmc.net",
                 "libraries.minecraft.net", "launchermeta.mojang.com", "mojang.com")
    text = open(ip, encoding="utf-8").read()
    hit = sorted({f for f in forbidden if f in text})
    if hit: errs.append("运行期 install_profile 含外部仓库引用: %s" % hit)
    for k in ("minecraft", "target", "version", "profileName", "path", "filePath"):
        if k not in prof.get("install", {}): errs.append("install 缺字段: " + k)
z = zipfile.ZipFile(inst)
if "install_profile.json" not in z.namelist():
    errs.append("安装器 jar 缺内嵌 install_profile.json")
else:
    emb = json.loads(z.read("install_profile.json"))
    emb_libs = emb["versionInfo"]["libraries"]
    # V9.6 红线：内嵌 install_profile 只允许声明自包含单库（V9.4 前曾把 29 项
    # 内部库写入 -> HMCL old-install 逐项联网下载 -> 自托管坐标 404 崩溃）
    if len(emb_libs) != 1:
        errs.append("内嵌 install_profile libraries 应为单库，实得 %d 项: %s"
                    % (len(emb_libs), [l.get("name", "?") for l in emb_libs]))
    fp = emb["install"]["filePath"]
    if fp not in z.namelist(): errs.append("安装器 jar 缺 universal: " + fp)
    else:
        # V9.2：HMCL 内嵌面必须自包含——universal jar 内含 asm/gson/fabric-loader
        uz = zipfile.ZipFile(io.BytesIO(z.read(fp)))
        names = set(uz.namelist())
        for probe in ("org/objectweb/asm/ClassReader.class",
                      "com/google/gson/Gson.class",
                      "net/fabricmc/loader/api/FabricLoader.class",
                      "org/spongepowered/asm/mixin/Mixin.class"):
            if probe not in names: errs.append("universal 缺核心依赖类: " + probe)
        # V9.3/V9.6：universal 绝不能含 MC 桩类——它在启动器 classpath 首位，
        # 会遮蔽真实宿主类（不限于 TitleScreen，任一 net/minecraft、com/mojang 条目即拒）
        stubs = [n for n in names
                 if n.startswith("net/minecraft/") or n.startswith("com/mojang/")]
        if stubs:
            errs.append("universal 含宿主桩类 %d 个（首位 classpath 遮蔽宿主，如 %s）"
                        % (len(stubs), sorted(stubs)[0]))
        want = [l for l in emb_libs
                if l["name"].startswith("io.github.nexusloader:nexus-loader:")][0]
        if hashlib.sha1(z.read(fp)).hexdigest() != want["downloads"]["artifact"]["sha1"]:
            errs.append("内嵌 universal SHA1 与清单不符")
print("PROFILE_ERR: " + "; ".join(errs) if errs else "PROFILE_OK")
PY
)
case "$RES" in
  PROFILE_OK) ok "install_profile（运行期+内嵌）单库在位且 SHA1 一致；universal 自包含 asm/gson/fabric-loader 且零桩；零外部仓库引用";;
  *) bad "install_profile 校验失败: $RES";;
esac

# ---------- [5] sidecar：存在 + 单库 + 零外部仓库 ----------
SC="$TMC/versions/NexusLoader/nexus-installer.json"
if [ -f "$SC" ]; then ok "sidecar nexus-installer.json（启动器发现面）生成"; else bad "缺少 sidecar"; fi
SCRES=$(python3 - "$SC" <<'PY'
import json, sys
p = sys.argv[1]; errs = []
try:
    sc = json.load(open(p, encoding="utf-8"))
except Exception as e:
    print("SC_ERR: 不可解析 " + str(e)); sys.exit(0)
libs = sc.get("libraries") or []
if len(libs) != 1 or not libs[0].get("name", "").startswith("io.github.nexusloader:nexus-loader:"):
    errs.append("sidecar libraries 应为 loader 单库，实得 %s" % [l.get("name", "?") for l in libs])
forbidden = ("maven.apache.org", "maven.fabricmc.net", "meta.fabricmc.net",
             "libraries.minecraft.net", "launchermeta.mojang.com", "mojang.com")
for m in sc.get("mirrors") or []:
    hit = [f for f in forbidden if f in m]
    if hit: errs.append("sidecar mirrors 残留外部仓库 %s: %s" % (hit[0], m))
text = open(p, encoding="utf-8").read()
hit = sorted({f for f in forbidden if f in text})
if hit: errs.append("sidecar 含外部仓库引用: %s" % hit)
print("SC_ERR: " + "; ".join(errs) if errs else "SC_OK")
PY
)
case "$SCRES" in
  SC_OK) ok "sidecar 单库声明 + mirrors 仅 Nexus 自托管仓库（零 maven central / fabricmc 残留）";;
  *) bad "sidecar 校验失败: $SCRES";;
esac

# ---------- [6] 幂等重装 ----------
if "$JAVABIN" -jar "$INSTALLER" --installClient "$TMC" --version 1.21.1 \
    --offline > "$TMC/rerun.out" 2>&1; then
  if grep -qE "\[失败\]|缺失=[1-9]|missing=[1-9]" "$TMC/rerun.out"; then
    bad "幂等重装输出含失败项：$(tail -3 "$TMC/rerun.out")"
  else
    ok "幂等重装（退出码 0 且无缺失项）"
  fi
else
  bad "幂等重装失败：$(tail -3 "$TMC/rerun.out")"
fi

# ---------- [7] 坏参数 ----------
"$JAVABIN" -jar "$INSTALLER" --nonsense-flag > "$TMC/bad.out" 2>&1
[ $? -eq 1 ] && ok "未知选项 -> 退出码 1" || bad "未知选项退出码 != 1"

# ---------- [8] 单文件安装器离线自包含（隔离目录：无 dist/lib） ----------
EMPTY="$(mktemp -d /tmp/nexus-f9-empty-XXXXXX)"
seed_mc_dir "$EMPTY"
cp "$INSTALLER" "$EMPTY/nexus-installer.jar"   # 无 dist/lib：必须从自身内嵌 universal 提取
"$JAVABIN" -jar "$EMPTY/nexus-installer.jar" --installClient "$EMPTY" --version 1.21.1 \
    --offline > "$EMPTY/out.txt" 2>&1
RC=$?
if [ "$RC" -eq 0 ] && ls "$EMPTY"/libraries/io/github/nexusloader/nexus-loader/*/nexus-loader-*.jar >/dev/null 2>&1; then
  ok "单文件安装器离线自包含成功（内嵌 universal 提取，无联网）"
else
  bad "单文件安装器离线自包含失败（$RC）：$(tail -3 "$EMPTY/out.txt")"
fi

# ---------- [8b] V9.6 红线：thin loader 客户端安装必须被拒绝且零写盘 ----------
# thin nexus-loader.jar（未内嵌 asm/gson）作为唯一声明库会生成启动即坏的实例；
# 安装器必须在写盘前拒绝（不生成 version.json，不落盘 libraries/）。
THIN="$(mktemp -d /tmp/nexus-f9-thin-XXXXXX)"
seed_mc_dir "$THIN"
cp "$INSTALLER" "$THIN/nexus-installer.jar"
cp "$THIN_SRC" "$THIN/nexus-loader.jar"   # thin：非自包含
"$JAVABIN" -jar "$THIN/nexus-installer.jar" --installClient "$THIN" --version 1.21.1 \
    --offline > "$THIN/out.txt" 2>&1
TRC=$?
if [ "$TRC" -eq 3 ] && [ ! -e "$THIN/versions/NexusLoader" ] && [ ! -e "$THIN/libraries" ] \
   && grep -q "非自包含" "$THIN/out.txt"; then
  ok "thin loader 客户端安装被拒绝（退出 3，原因=非自包含）且零写盘（无 versions/NexusLoader、无 libraries/）"
else
  bad "thin loader 未被正确拒绝（RC=$TRC）或存在部分写盘：$(tail -2 "$THIN/out.txt")"
fi

# ---------- [8c] SA-1.3 红线：自包含但含宿主桩名的 loader —— 客户端路径写盘前拒绝且零写盘 ----------
# 历史缺陷：dist/nexus-loader-fat.jar 自包含（有 asm/gson）却含数千 net/minecraft 桩，能通过
# isSelfContained 门，先被整包拷进 libraries/ 再被落盘校验拒绝 -> 桩 jar 残留于 classpath 首位。
STUB="$(mktemp -d /tmp/nexus-f9-stub-XXXXXX)"
seed_mc_dir "$STUB"
cp "$INSTALLER" "$STUB/nexus-installer.jar"
make_stub_loader "$STUB/nexus-loader-universal.jar"   # 同目录优先级最高候选（但含桩名条目）
"$JAVABIN" -jar "$STUB/nexus-installer.jar" --installClient "$STUB" --version 1.21.1 \
    --offline > "$STUB/out.txt" 2>&1
SRC=$?
if [ "$SRC" -eq 3 ] && [ ! -e "$STUB/versions/NexusLoader" ] && [ ! -e "$STUB/libraries" ] \
   && grep -q "桩" "$STUB/out.txt"; then
  ok "含宿主桩的自包含 loader 客户端安装被拒绝（退出 3，原因=含宿主桩类）且零写盘"
else
  bad "含桩 loader 未被写盘前拒绝（RC=$SRC）或存在部分写盘：$(tail -2 "$STUB/out.txt")"
fi

# ---------- [8d] SA-1.3：--jar 显式指定含桩 loader 同样不得绕过写盘前门 ----------
EXPL="$(mktemp -d /tmp/nexus-f9-expl-XXXXXX)"
seed_mc_dir "$EXPL"
cp "$INSTALLER" "$EXPL/nexus-installer.jar"
cp "$UNIVERSAL" "$EXPL/nexus-loader-universal.jar"   # 同目录放一份干净 universal（本应可用）
make_stub_loader "$EXPL/stub-loader.jar"             # 但 --jar 显式指向含桩 loader
"$JAVABIN" -jar "$EXPL/nexus-installer.jar" --installClient "$EXPL" --version 1.21.1 \
    --jar "$EXPL/stub-loader.jar" --offline > "$EXPL/out.txt" 2>&1
ERC=$?
if [ "$ERC" -eq 3 ] && [ ! -e "$EXPL/versions/NexusLoader" ] && [ ! -e "$EXPL/libraries" ] \
   && grep -q "桩" "$EXPL/out.txt"; then
  ok "--jar 显式含桩 loader 被拒绝（退出 3）且零写盘（显式路径不绕过门）"
else
  bad "--jar 含桩 loader 未被拒绝（RC=$ERC）：$(tail -2 "$EXPL/out.txt")"
fi

# ---------- [8e] SA-1.3：服务端模式同规 —— 含桩 / thin loader 均拒绝且零写盘 ----------
# -javaagent 会进入系统 classpath：桩类遮蔽真实服务端类；thin 缺 asm/gson 启动即崩。
SRV="$(mktemp -d /tmp/nexus-f9-srv-XXXXXX)"
seed_mc_dir "$SRV"
cp "$INSTALLER" "$SRV/nexus-installer.jar"
make_stub_loader "$SRV/nexus-loader-universal.jar"
"$JAVABIN" -jar "$SRV/nexus-installer.jar" --installServer "$SRV" --version 1.21.1 \
    --offline > "$SRV/out-stub.txt" 2>&1
S1=$?
if [ "$S1" -eq 3 ] && [ ! -e "$SRV/nexus-loader.jar" ] && [ ! -e "$SRV/nexus-server.sh" ] \
   && [ ! -e "$SRV/libraries" ] && grep -q "桩" "$SRV/out-stub.txt"; then
  ok "服务端模式：含桩 loader 被拒绝（退出 3）且零写盘（无 nexus-loader.jar / 启动脚本）"
else
  bad "服务端模式含桩 loader 未被拒绝（RC=$S1）：$(tail -2 "$SRV/out-stub.txt")"
fi
rm -f "$SRV/nexus-loader-universal.jar"
cp "$THIN_SRC" "$SRV/thin-src.jar"   # thin：非自包含（--jar 显式，避免与服务端输出 nexus-loader.jar 同名）
"$JAVABIN" -jar "$SRV/nexus-installer.jar" --installServer "$SRV" --version 1.21.1 \
    --jar "$SRV/thin-src.jar" --offline > "$SRV/out-thin.txt" 2>&1
S2=$?
if [ "$S2" -eq 3 ] && [ ! -e "$SRV/nexus-loader.jar" ] && [ ! -e "$SRV/nexus-server.sh" ] \
   && [ ! -e "$SRV/libraries" ] && grep -q "非自包含" "$SRV/out-thin.txt"; then
  ok "服务端模式：thin loader 被拒绝（退出 3，原因=非自包含）且零写盘"
else
  bad "服务端模式 thin loader 未被拒绝（RC=$S2）：$(tail -2 "$SRV/out-thin.txt")"
fi

# ---------- 汇总 ----------
echo ""
say "RESULT: $PASS passed / $FAIL failed (installer verification)"
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
