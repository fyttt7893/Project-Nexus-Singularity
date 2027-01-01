#!/usr/bin/env bash
# test_installer.sh — F9 nexus-installer.jar 真实验收（模拟 HMCL 命令行调用）
# 用法: bash scripts/test_installer.sh
# 判定: 10 组断言全部通过 -> exit 0；任一失败 -> exit 1（带证据输出）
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
INSTALLER="$ROOT/dist/nexus-installer.jar"
PASS=0
FAIL=0

say() { echo "[F9-TEST] $*"; }
ok()  { PASS=$((PASS+1)); say "PASS: $*"; }
bad() { FAIL=$((FAIL+1)); say "FAIL: $*"; }

[ -f "$INSTALLER" ] || { echo "FATAL: $INSTALLER missing (run build.sh)"; exit 2; }

# ---------- 环境准备：全新假 .minecraft ----------
TMC="$(mktemp -d /tmp/nexus-f9-XXXXXX)"
trap 'rm -rf "$TMC"' EXIT
mkdir -p "$TMC/versions/1.21.1"
cat > "$TMC/versions/1.21.1/1.21.1.json" <<'EOF'
{"id":"1.21.1","type":"release","mainClass":"net.minecraft.client.main.Main",
 "releaseTime":"2024-08-08T13:23:49+00:00",
 "minecraftArguments":"--username ${auth_player_name}",
 "libraries":[{"name":"com.mojang:brigadier:1.2.9"}]}
EOF
say "fake .minecraft at $TMC (with versions/1.21.1)"

# ---------- [1] --help ----------
if "$JAVABIN" -jar "$INSTALLER" --help > "$TMC/help.out" 2>&1; then
  grep -q "installClient" "$TMC/help.out" && ok "--help 输出用法（含 installClient 约定）" \
    || bad "--help 缺少用法说明"
else
  bad "--help 退出码非 0"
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
# V9.3：自包含 fat loader —— version.json 不得声明任何需 HMCL 联网下载的内部依赖
if len(libs) != 1: errs.append("libraries 应仅含自包含 loader，实得 %d 项: %s" % (len(libs), names))
elif not names[0].startswith("io.github.nexusloader:nexus-loader:"):
    errs.append("唯一 library 非 nexus-loader: " + names[0])
if not any(n.startswith("io.github.nexusloader:nexus-loader:") for n in names):
    errs.append("缺少 nexus-loader 本体库条目")
for l in libs:
    dl = (l.get("downloads") or {}).get("artifact") or {}
    if not dl.get("sha1"): errs.append(l.get("name", "?") + " 无 sha1"); break
    path = dl.get("path")
    if not path: errs.append(l.get("name", "?") + " 无 path"); break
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
  STRUCTURE_OK*) ok "version JSON 结构（id/inheritsFrom/jvmArguments/libraries==1/SHA1 全库校验）";;
  *) bad "version JSON 结构或依赖声明异常: $STRUCT";;
esac

# ---------- [4] 依赖真实落位 ----------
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
  PROFILE_OK) ok "install_profile（运行期+内嵌）全库在位且 SHA1 一致；universal 自包含 asm/gson/fabric-loader";;
  *) bad "install_profile 校验失败: $RES";;
esac

# ---------- [5] sidecar ----------
SC="$TMC/versions/NexusLoader/nexus-installer.json"
[ -f "$SC" ] && ok "sidecar nexus-installer.json（启动器发现面）生成" || bad "缺少 sidecar"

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
mkdir -p "$EMPTY/versions/1.21.1"
cp "$TMC/versions/1.21.1/1.21.1.json" "$EMPTY/versions/1.21.1/"
cp "$INSTALLER" "$EMPTY/nexus-installer.jar"   # 无 dist/lib：必须从自身内嵌 universal 提取
"$JAVABIN" -jar "$EMPTY/nexus-installer.jar" --installClient "$EMPTY" --version 1.21.1 \
    --offline > "$EMPTY/out.txt" 2>&1
RC=$?
if [ "$RC" -eq 0 ] && ls "$EMPTY"/libraries/io/github/nexusloader/nexus-loader/*/nexus-loader-*.jar >/dev/null 2>&1; then
  ok "单文件安装器离线自包含成功（内嵌 universal 提取，无联网）"
else
  bad "单文件安装器离线自包含失败（$RC）：$(tail -3 "$EMPTY/out.txt")"
fi
rm -rf "$EMPTY"

# ---------- [8b] V9.6 红线：thin loader 客户端安装必须被拒绝且零写盘 ----------
# thin nexus-loader.jar（未内嵌 asm/gson）作为唯一声明库会生成启动即坏的实例；
# 安装器必须在写盘前拒绝（不生成 version.json，也不做部分部署）。
THIN="$(mktemp -d /tmp/nexus-f9-thin-XXXXXX)"
mkdir -p "$THIN/versions/1.21.1"
cp "$TMC/versions/1.21.1/1.21.1.json" "$THIN/versions/1.21.1/"
cp "$INSTALLER" "$THIN/nexus-installer.jar"
cp "$ROOT/dist/nexus-loader.jar" "$THIN/nexus-loader.jar"   # thin：非自包含
"$JAVABIN" -jar "$THIN/nexus-installer.jar" --installClient "$THIN" --version 1.21.1 \
    --offline > "$THIN/out.txt" 2>&1
TRC=$?
if [ "$TRC" -ne 0 ] \
   && [ ! -f "$THIN/versions/NexusLoader/NexusLoader.json" ] \
   && ! ls "$THIN"/libraries/io/github/nexusloader/nexus-loader/*/nexus-loader-*.jar >/dev/null 2>&1; then
  ok "thin loader 客户端安装被拒绝且零写盘（单库红线：非自包含即失败）"
else
  bad "thin loader 未被拒绝（RC=$TRC）或存在部分写盘：$(tail -2 "$THIN/out.txt")"
fi
rm -rf "$THIN"

# ---------- 汇总 ----------
echo ""
say "RESULT: $PASS passed / $FAIL failed (F9 installer verification)"
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
