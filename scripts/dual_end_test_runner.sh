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
#                                        [--timeout-client 300] [--timeout-real-gui 420]
#
# 流程（真实执行时，每宿主依次）:
#   [0] dual_end_plan.py：模组集解析 + 资产就位硬门禁（缺失即退出 2）
#   [0b] R6-11 依赖解析：模组集 mods.toml/neoforge.mods.toml dependencies 声明
#       （ModScanner 同口径）-> data/components 池 modId+生态双实证定位依赖 jar
#       （waystones->balm；依赖槽在配额窗口外 = ×4 NCDFE 根因）-> stage_deps.json
#   [0c] V9.7 红线 1（SA-1.4）真实客户端资产版本解析（只读探测，不启动进程）：
#       real_client/<版本>/{classpath.txt,launch.properties} 不全于 $CLIENT_HOST 则回退 1.21.1
#       并说明；[2b-A] 每宿主优先 real_client/<HOST>；dry-run 按宿主逐行打 DRYRUN（同解析函数）
#   [1] 服务端端：宿主 server jar（保留版本化文件名 server-<host>.jar，
#       供 VersionDetector L4 classpath 通道真实命中）+ nexus-loader javaagent 启动，
#       等待 "Done (" + NEXUS-ROUND-SUMMARY，采集 nexus-report.json per-mod 判定
#       （R6-11：[0b] 依赖 jar 同批并入 stage/mods，内核 BY_MODID 挂载链获得候选）
#       （R7-10：<jar>.nexus-meta sidecar 同批拷入 stage —— readSidecarVersion
#       sibling 命中 -> modVersion 就位 -> remapForgeSrgForHost+attachSrgChain 挂链
#       前置解锁，R6-8 §4 Mekanism NSME 复跑根因修复）
#   [1-RCON] Round 7 SA-7.8（SA-4.9 REQUEST#1 / SA-6.14 REQUEST#3 落地）：Done 之后、
#       NEXUS-ROUND-SUMMARY 等待之前发 RCON 子命令探针（本 runner 此前配置了
#       enable-rcon 却从不调用 rcon_client.py —— 双端 Bukkit 插件永远拿不到 (a) 类
#       行为证据）。命令集按 stage 内 Bukkit 插件动态选择：$STAGE/{mods,plugins}/*.jar
#       的 plugin.yml commands: 首键（= HostCommandBridge.registerLiteral 注册的字面量，
#       别名不注册），每插件取首个命令 c 发 c / "c version" / "c info" 三形态 + 固定
#       list / nexus-verify；落 $STAGE/rcon.log（dual_end_judge.py 与 verify_round --dir
#       同读）。dry-run 不启动 RCON，只打 RCON-PROBE: DRYRUN 行（命令集同函数解析）。
#   [2] 客户端端：nexus.load.ClientHarness 无头驱动（-Dnexus.side=client + 真实
#       client.jar 隔离舱类路径），同一模组集逐 mod 采集客户端判定
#       （R6-11：声明依赖 jar 经 extras 参数传入舱内，双端依赖可见性一致）
#   [2b] V9.7 红线 1（SA-1.4）GUI 双轨验证——桩 TitleScreen 上注入成功（副轨）不能
#       证明真实混淆客户端菜单出现，故主轨必须跑【真实 Mojang 客户端】：
#       [2b-A] 主轨：bash scripts/real_client_gui_test.sh --version <[0c] 解析版本>
#           --work <stage>/gui_real（Xvfb 帧缓冲 + -javaagent nexus-loader 启动真实
#           客户端，轮询 [NEXUS-GUI-PROOF]）。红线 1 四断言缺一即 FAILED：
#           (1) PROOF 特征日志 [NEXUS-GUI-PROOF] 出现；
#           (2) 真实截图 real_client_screenshot.png >50KB（Xvfb 帧缓冲 -> PNG）；
#           (3) 客户端输出无 VerifyError / APPLICATION_ERROR；
#           (4) crash-reports/ 为空。
#           子脚本退出码 -> REAL_GUI_RC（0=PASS/1=FAILED/2=资产缺失），其 stdout 的
#           REAL-CLIENT-GUI 行原样透传；REAL_GUI_RC!=0 -> failures.txt + 立即 exit 1
#           （崩溃零容忍，副轨与联合判定均不再执行）
#       [2b-B] 副轨（V9.6 R1-2 桩回归，保留）：虚拟显示（xvfb-run，损坏时直启 Xvfb）下
#           启动 ClientHarness --verify-gui（-Djava.awt.headless=false）+ sleep 10 +
#           真实截图（scrot -> xwd -> Java AWT Robot 兜底；>10240 字节 -> GUI_SHOT=OK），
#           断言 [NEXUS-GUI-PROOF] / "Mixin applied to" 特征日志；VerifyError /
#           APPLICATION_ERROR / crash-reports 非空 -> 立即 FAILED + exit 1
#   [3] dual_end_judge.py：联合判定 + BASE-VERSION 断言（检测值 != unknown/unresolved
#       且 == 宿主真实版本），写 results/dual_end/dual_<host>.json + summary.json
#       （V9.7：合并 real_client_gui.json -> 字段 realClientGui；verdict!=PASS 或四断言
#       独立复验不过 -> HOST_REAL_CLIENT_GUI_FAILED，退出码非 0）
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
# 退出码: 0=全部宿主 HOST_OK；1=存在 HOST_SERVER_CRASH/HOST_BASE_VERSION_MISMATCH/
#         GUI 段红线 3 崩溃证据 / 真实客户端 GUI 主轨失败（REAL_GUI_RC!=0，含资产
#         缺失 rc=2——V9.7 红线 1 下无真实截图即未验证，均立即 exit 1）；
#         2=资产缺失（dry-run 对账单）；
#         3=已有 dual_end 运行；64=参数错误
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
TIMEOUT_REAL_GUI=420 # [2b-A] 真实客户端 GUI 主轨轮询上限秒数（real_client_gui_test.sh --timeout）
DRY_RUN=0
# [1-RCON] SA-7.8：动态命令集参数——每宿主最多取前 N 个 Bukkit 插件（plugin.yml commands:
# 首键，jar 文件名序；缺省 6 覆盖 1.21.1 模组集全部 6 个带命令插件：Chunky/CoreProtect/
# Dynmap/EssentialsX/GriefPrevention/LuckPerms），每命令 c 发 c / "c version" / "c info"
# 三形态；固定前缀 list / nexus-verify。环境变量 DUAL_END_RCON_PLUGINS_MAX 覆盖。
RCON_PROBE_PLUGINS_MAX="${DUAL_END_RCON_PLUGINS_MAX:-6}"
RCON_PROBE_SUBCMDS="version info"

usage() {
   sed -n '2,66p' "$0" | sed 's/^# \{0,1\}//'   # 止于"启动参数来源"服务端 JVM 参数条（改头部需同步；R7-8 +8 行）
  cat <<'EOF'
参数:
  --hosts <csv>     宿主版本子集（缺省全部五个；未知宿主拒绝执行）
  --slots N         每宿主槽位数（缺省 16；缺省模组集 = 配额 manifest 前 N 槽）
  --modset <csv>    显式模组集（文件名或 ROOT 相对路径；缺省走配额 manifest）
  --dry-run         只验证资产就位并打印计划，不启动任何游戏进程
  --client-host V   客户端 harness 真实 client.jar 宿主（缺省 1.20.4）
  --timeout-done S / --timeout-probe S / --timeout-client S / --timeout-real-gui S
                    超时（秒；real-gui = [2b-A] 真实客户端 GUI 主轨轮询上限，缺省 420）
环境变量: DUAL_END_JDK / JDK 覆盖 JDK21 路径；REAL_CLIENT_XMX / REAL_CLIENT_DISPLAY
          透传 real_client_gui_test.sh（真实客户端堆上限 / Xvfb 显示号）
          DUAL_END_RCON_PLUGINS_MAX 覆盖 [1-RCON] 探针取前 N 个 Bukkit 插件命令（缺省 6）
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
    --timeout-real-gui) TIMEOUT_REAL_GUI="${2:?}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "FATAL: 未知参数: $1" >&2; usage >&2; exit 64 ;;
  esac
done

if ! [ "$SLOTS" -ge 1 ] 2>/dev/null; then
  echo "FATAL: --slots 必须为正整数（得到: $SLOTS）" >&2; exit 64
fi
for t in "$TIMEOUT_DONE" "$TIMEOUT_PROBE" "$TIMEOUT_CLIENT" "$TIMEOUT_REAL_GUI"; do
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

# ---------------- [1-RCON] SA-7.8：RCON 探针命令集解析（dry-run 与真实执行共用同一函数） ----------------
# 命令集 = 固定 list / nexus-verify（会话 sanity + 内核翻译验收，与 master_test_runner_v8.sh
# [7/8] 同集）+ 按 modset 中 Bukkit 插件动态选择：jar 根 plugin.yml 的 commands: 一级键即
# Bukkit PluginCommand 注册名，亦即内核 HostCommandBridge.registerLiteral 注册进宿主 Brigadier
# 的字面量名（src/nexus/bukkit/HostCommandBridge.java:128 只注册 cmd.getName()，plugin.yml
# aliases 不注册——'lp' 不在注册面，'luckperms' 才是；故命令集必须取 commands: 键而非别名）。
# 每插件取首个注册命令 c（文件名序，最多 N 个插件），发 c / "c version" / "c info" 三形态：
#   - 子命令形态（主代理指定验收面）：当前桥为 bare literal 无参数节点，Brigadier 对带尾随
#     输入的 bare literal 抛 "Incorrect argument for command"（brigadier 1.0.18/1.3.10 实测，
#     executor 不被调用；round_16 'nexus diag' 同症），judge 按 SA-6.14 否定文案过滤为 SYNTAX
#     不计证据——桥注册参数节点后无需改 runner 即自动生效；
#   - bare 形态在当前桥下才真实到达插件 executor（SA-6.14 dispatch 旁证亦只认 bare 标签）。
# 解析口径与 dual_end_judge.py rcon_plugin_commands 同构（归属判定需同一命令集；改动需同步）。
rcon_probe_cmds() {   # $1=最多插件数；$2=子命令列表（空格分隔）；其余参数=jar 路径（可空）。stdout 每行一条命令。
  python3 - "$@" <<'PY'
import os, re, sys, zipfile

max_plugins = max(0, int(sys.argv[1]))
SUBCMDS = sys.argv[2].split()
jars = [p for p in sys.argv[3:] if os.path.isfile(p)]
FIXED = ["list", "nexus-verify"]


def plugin_commands(path):
    """jar 根 plugin.yml commands: 一级键列表（容忍 2/4 空格缩进与注释；流式 {} 写法不解析）。"""
    try:
        with zipfile.ZipFile(path) as z:
            if "plugin.yml" not in z.namelist():
                return []
            txt = z.read("plugin.yml").decode("utf-8", "replace")
    except Exception:
        return []
    cmds, in_cmds, indent = [], False, None
    for line in txt.splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if not line[0].isspace():
            in_cmds = line.rstrip() == "commands:"
            indent = None
            continue
        if not in_cmds:
            continue
        cur = len(line) - len(line.lstrip())
        if indent is None:
            indent = cur
        if cur == indent:
            m = re.match(r"^[A-Za-z0-9_.\-]+(?=\s*:)", line.strip())
            if m:
                cmds.append(m.group(0))
    return cmds


picked = []
for jp in sorted(jars, key=lambda p: os.path.basename(p).lower()):
    if len(picked) >= max_plugins:
        break
    cs = plugin_commands(jp)
    if cs:
        picked.append((os.path.basename(jp), cs[0]))
out = list(FIXED)
for _jar, c in picked:
    out.append(c)
    out.extend("%s %s" % (c, s) for s in SUBCMDS)
for c in out:
    print(c)
PY
}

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

# ---------------- [0b] R6-11：mods.toml 依赖解析 + 同批依赖定位（waystones->balm） ----------------
# 根因（R6-11，t3c_forge_failures.json 实证）：dual_end 模组集 = 配额 manifest 前 N 槽，
# waystones 在窗口内（idx 15/27）而其 mods.toml 声明依赖 balm 落在窗口外（idx 65/66，
# tag dependency-of:waystones）-> balm 从未进入 stage/{mods,plugins} ->
# 内核 BY_MODID 同批挂载（NexusKernel.buildLoader v6 F5）无候选 ->
# waystones ×4 NCDFE/CNFE net.blay09.mods.balm.api.Balm。内核挂载链完好，缺的是
# stage 段的依赖同批组装：此处对模组集逐 jar 解析 META-INF/mods.toml /
# neoforge.mods.toml 的 [[dependencies.<modId>]] 声明（ModScanner.readForgeToml
# 同口径：platform 项剔除 + 损坏 [[mods]] 表头容忍回退 + dependencies.* 轮询），
# 从 data/components 依赖池按 modId+生态实证定位依赖 jar，写入 stage_deps.json
# 供 [1] 服务端 stage 同批并入 + [2] 客户端 harness extras 传入。
DEPS_JSON="$RESULTS_DIR/stage_deps.json"
if ! python3 - "$PLAN_JSON" "$DEPS_JSON" <<'PY'
import json, os, re, sys, zipfile

PLAN_JSON, OUT = sys.argv[1], sys.argv[2]
ROOT = os.getcwd()
PLATFORM_DEPS = {"minecraft", "forge", "neoforge", "java"}   # ModScanner 剔除面同构
TOML_ENTRIES = (("META-INF/mods.toml", "forge"),
                ("META-INF/neoforge.mods.toml", "neoforge"))
POOL_DIRS = ["data/components", "data/component_pool", "data/heavy_pool"]


def parse_mini_toml(txt):
    """MiniToml 最小同构：表头 -> 标量 kv；''' 多行块按出现奇偶翻页（关闭行不泄漏）。"""
    tables, in_ml = [], False
    for line in txt.splitlines():
        s = line.strip()
        if s.count("'''") % 2 == 1:
            in_ml = not in_ml
        if in_ml or s.count("'''") % 2 == 1:
            continue
        m = re.match(r"^\[\[(.*?)\]\]\s*$", s) or re.match(r"^\[(.*?)\]\s*$", s)
        if m:
            tables.append([m.group(1).strip(), []])
            continue
        if not tables:
            continue
        kv = re.match(r'^([A-Za-z0-9_.\-]+)\s*=\s*"([^"]*)"', s)
        if kv:
            tables[-1][1].append((kv.group(1), kv.group(2)))
    return tables


def scan_forge(jarpath):
    """(modId, eco, deps) —— ModScanner.readForgeToml / EcosystemDetector 容忍回退同口径。"""
    try:
        with zipfile.ZipFile(jarpath) as z:
            names = set(z.namelist())
            for entry, eco in TOML_ENTRIES:
                if entry not in names:
                    continue
                tables = parse_mini_toml(z.read(entry).decode("utf-8", "replace"))
                mods_tbl = next((kv for h, kv in tables
                                 if h == "mods" and any(k == "modId" for k, _ in kv)), None)
                tolerant = mods_tbl is None
                if mods_tbl is None:   # 损坏 [[mods]] 表头：首个非 dependencies.* 且含 modId 的表
                    mods_tbl = next((kv for h, kv in tables
                                     if not h.startswith("dependencies")
                                     and any(k == "modId" for k, _ in kv)), None)
                if mods_tbl is None:
                    return ("", eco, [])
                modid = next((v for k, v in mods_tbl if k == "modId"), "")
                deps = []
                for h, kvs in tables:
                    if not h.startswith("dependencies."):
                        continue
                    if not tolerant and h != "dependencies." + modid:
                        continue
                    dm = next((v for k, v in kvs if k == "modId"), None)
                    if dm and dm.lower() not in PLATFORM_DEPS and dm not in deps:
                        deps.append(dm)
                return (modid, eco, deps)
    except Exception:
        pass
    return None


def main():
    plan = json.load(open(PLAN_JSON))
    modset = [m for m in plan.get("modset", []) if m.get("path")]
    # 配额 manifest sha1 记账面（依赖槽依赖文件名附带 sha1；缺 manifest 时降级为 None）
    quota_sha1 = {}
    for cand in ("data/round_v4_01.json", "data/round_v3_01.json"):
        p = os.path.join(ROOT, cand)
        if os.path.isfile(p):
            try:
                for s in json.load(open(p)).get("slots", []):
                    if s.get("file") and s.get("sha1"):
                        quota_sha1[s["file"]] = s["sha1"]
            except Exception:
                pass
            break
    staged_files = {m["file"] for m in modset}
    by_mod, stage_files = {}, []
    for m in modset:
        r = scan_forge(os.path.join(ROOT, m["path"]))
        if not r:
            continue    # 非 forge/neoforge 元数据（bukkit/fabric/远古）不在本解析面
        _, eco, deps = r
        for dep in deps:
            key = dep.lower().replace("_", "-")
            hit = None
            for d in POOL_DIRS:
                if not os.path.isdir(os.path.join(ROOT, d)):
                    continue
                for fn in sorted(os.listdir(os.path.join(ROOT, d))):
                    if not fn.endswith(".jar"):
                        continue
                    n = fn.lower()
                    if not (n.startswith(key + "-") or key + "-" in n):
                        continue    # 内核 findPoolDependency 文件名前缀探测同构
                    if fn in staged_files:
                        continue    # 已在模组集内（同批挂载由内核 BY_MODID 完成）
                    c = os.path.join(ROOT, d, fn)
                    cr = scan_forge(c)
                    if cr and cr[0] == dep and cr[1] == eco:
                        hit = c     # modId + 生态双实证（内核 buildLoader 精确生态同构）
                        break
                if hit:
                    break
            if hit:
                fn = os.path.basename(hit)
                staged_files.add(fn)
                rec = dict(dep=dep, file=fn, path=os.path.relpath(hit, ROOT),
                           eco=eco, sha1=quota_sha1.get(fn))
                by_mod.setdefault(m["file"], []).append(rec)
                stage_files.append(dict(file=fn, path=rec["path"], eco=eco, dep=dep,
                                        sha1=rec["sha1"], **{"for": m["file"]}))
                print("   dep-resolve: %s -> %s (dep=%s, %s, sha1=%s)"
                      % (m["file"], fn, dep, eco,
                         rec["sha1"][:12] if rec["sha1"] else "unverified"))
            else:
                print("   WARN dep-unresolved: %s declares %s (%s) — 依赖池无同生态 jar，"
                      "仅记录（与内核 'not present in batch' 同态，不阻断）"
                      % (m["file"], dep, eco))
    json.dump(dict(generatedAt=__import__("datetime").datetime.now()
                   .astimezone().isoformat(timespec="seconds"),
                   modsetCount=len(modset), byMod=by_mod, stageFiles=stage_files),
              open(OUT, "w", encoding="utf-8"), indent=1, ensure_ascii=False)
    print("   依赖解析: %d jar 扫描, %d 依赖 jar 定位 -> %s" % (len(modset), len(stage_files), OUT))


main()
PY
then
  echo "WARN: [0b] 依赖解析失败（继续，依赖并入降级为空集）" >&2
  printf '{"modsetCount":0,"byMod":{},"stageFiles":[]}' > "$DEPS_JSON"
fi

# ---------------- [0c] V9.7 红线 1（SA-1.4）：真实客户端资产版本解析（只读探测） ----------------
# [2b-A] 主轨 real_client_gui_test.sh 依赖 real_client/<版本>/classpath.txt +
# launch.properties（scripts/fetch_real_client.py 产出）。SA-5.11：两文件同检——子脚本对
# 缺 classpath.txt 退 2（资产缺失）但对 launch.properties 缺失/不全退 1（FAILED），只探
# classpath.txt 会把"资产未就位"误报成"注入失败"。
# 解析（[2b-A] 与 dry-run 共用同一函数，三处版本不漂移）：$CLIENT_HOST（缺省 1.20.4）
# 资产就位则用 $CLIENT_HOST；否则回退 1.21.1（首个就位的真实客户端资产）并打一行说明；
# 两者皆无则保持 $CLIENT_HOST 交给主轨脚本以退出码 2 报资产缺失（runner 判 FAILED +
# exit 1）。[2b-A] 逐宿主再优先 real_client/<HOST>（与被测宿主语义对齐）。
# 本段只做 [ -f ] 探测，不启动任何进程（dry-run 语义保持）。
real_client_assets_ready() {
  [ -f "$ROOT/real_client/$1/classpath.txt" ] && [ -f "$ROOT/real_client/$1/launch.properties" ]
}
REAL_GUI_VERSION="$CLIENT_HOST"
if ! real_client_assets_ready "$CLIENT_HOST" && [ "$CLIENT_HOST" != "1.21.1" ] \
    && real_client_assets_ready "1.21.1"; then
  REAL_GUI_VERSION="1.21.1"
  echo "-- [0c] 真实客户端资产: real_client/$CLIENT_HOST/{classpath.txt,launch.properties} 不全 -> [2b-A] 主轨回退 1.21.1"
fi
REAL_GUI_VERSION_FALLBACK="$REAL_GUI_VERSION"   # [2b-A] 每宿主解析起点（[0c] 解析值）

if [ "$DRY_RUN" = "1" ]; then
  echo "-- dry-run 模式：不启动任何游戏进程，计划与资产校验完成。"
  # V9.7 红线 1：dry-run 跳过真实客户端段（不启动 Xvfb / java），仅打印资产探测结果。
  # SA-5.11：按宿主逐行打印，解析与 [2b-A] 同口径（real_client/<HOST> 就位 -> version=<HOST>，
  # 否则 -> [0c] 回退值），使 DRYRUN 行与真实执行启动的客户端版本一致（原先只打 [0c]
  # 的 $CLIENT_HOST 值，--hosts 1.16.5 的 dry-run 误报 version=1.20.4）。
  for DRY_HOST in $HOSTS; do
    DRY_GUI_VERSION="$REAL_GUI_VERSION_FALLBACK"
    real_client_assets_ready "$DRY_HOST" && DRY_GUI_VERSION="$DRY_HOST"
    if real_client_assets_ready "$DRY_GUI_VERSION"; then
      echo "REAL-CLIENT-GUI: DRYRUN (version=$DRY_GUI_VERSION host=$DRY_HOST 资产就位; 真实客户端未启动)"
    else
      echo "REAL-CLIENT-GUI: DRYRUN (version=$DRY_GUI_VERSION host=$DRY_HOST 资产缺失 real_client/$DRY_GUI_VERSION/{classpath.txt,launch.properties}; 真实执行前需: python3 scripts/fetch_real_client.py --version $DRY_GUI_VERSION)"
    fi
  done
  # [1-RCON] SA-7.8：dry-run 不启动 RCON 会话，只按同一解析函数（rcon_probe_cmds）打印
  # 将要发送的命令集——jar 来源 = 计划模组集 + [0b] 依赖 jar（真实执行扫 $STAGE/{mods,plugins}
  # 的同一批文件），命令集与宿主无关故只打一行。
  mapfile -t DRY_RCON_JARS < <(python3 -c "
import json
for m in json.load(open('$PLAN_JSON')).get('modset', []):
    if m.get('path'):
        print(m['path'])
try:
    for d in json.load(open('$DEPS_JSON')).get('stageFiles', []):
        print(d['path'])
except Exception:
    pass
")
  mapfile -t DRY_RCON_CMDS < <(rcon_probe_cmds "$RCON_PROBE_PLUGINS_MAX" "$RCON_PROBE_SUBCMDS" "${DRY_RCON_JARS[@]}")
  RCON_SUB_N=$(wc -w <<< "$RCON_PROBE_SUBCMDS")
  DRY_RCON_PLUGINS=$(( (${#DRY_RCON_CMDS[@]} - 2) / (1 + RCON_SUB_N) ))
  echo "RCON-PROBE: DRYRUN (port=$RCON_PORT plugins<=$RCON_PROBE_PLUGINS_MAX picked=$DRY_RCON_PLUGINS cmds=${#DRY_RCON_CMDS[@]}: $(IFS='|'; echo "${DRY_RCON_CMDS[*]}"); RCON 会话未启动)"
  python3 -c "
import json
d = json.load(open('$DEPS_JSON'))
sf = d.get('stageFiles', [])
print('-- dry-run staging 模拟（R6-11 依赖同批并入）: modset %d + dep jars %d'
      % (d.get('modsetCount', 0), len(sf)))
for s in sf:
    print('   DEP-STAGED(sim) %-46s (for %s, dep=%s, %s, sha1=%s)'
          % (s['file'], s['for'], s['dep'], s['eco'],
             (s.get('sha1') or 'unverified')[:12]))
"
  # R7-10：sidecar 覆盖率对账（只读探测；探测逻辑与 [1] staging 块 find_sidecar
  # 同构——sibling -> MOD_POOL_DIRS -> nexus-quarantine，sha1 防错配；改动需同步）
  python3 - "$PLAN_JSON" "$DEPS_JSON" <<'PY'
import hashlib, json, os, sys
plan = json.load(open(sys.argv[1]))
try:
    deps = json.load(open(sys.argv[2])).get("stageFiles", [])
except Exception:
    deps = []
MOD_POOL_DIRS = ["mods", "plugins", "data/components", "data/component_pool",
                 "data/heavy_pool", "dist/fixtures"]
SIDECAR_DIRS = MOD_POOL_DIRS + ["nexus-quarantine"]
def sha1_of(p):
    h = hashlib.sha1()
    with open(p, "rb") as f:
        for c in iter(lambda: f.read(1 << 20), b""):
            h.update(c)
    return h.hexdigest()
def find_sidecar(jar, fname):
    cands = []
    for c in [jar + ".nexus-meta"] + \
             [os.path.join(d, fname + ".nexus-meta") for d in SIDECAR_DIRS]:
        c = os.path.normpath(c)
        if c not in cands:
            cands.append(c)
    for c in cands:
        if os.path.isfile(c):
            try:
                m = json.load(open(c))
                if m.get("sha1") and m["sha1"] != sha1_of(jar):
                    continue
                return c
            except Exception:
                continue
    return None
have, lack = [], []
for m in plan.get("modset", []):
    if m.get("path"):
        (have if find_sidecar(m["path"], m["file"]) else lack).append(m["file"])
for d in deps:
    if os.path.isfile(d["path"]):
        (have if find_sidecar(d["path"], d["file"])
         else lack).append(d["file"] + " (dep)")
print('-- dry-run sidecar 覆盖（R7-10）: %d 有 / %d 缺 .nexus-meta'
      % (len(have), len(lack)))
for f in lack:
    print('   SIDECAR-MISS(sim) %s（SRG 链前置缺失，forge 跨宿主槽 NSME 风险）' % f)
PY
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

# ---------------- V9.6 R1-2（SA-1.2）：GUI 截图工具链一次性就位 ----------------
# (a) 编译 tools/ScreenCapture.java（含 DisplayProbe 显示活跃性探针）到 /tmp/r1a2；
# (b) 无 root 沙箱实测：OpenJDK 的 libawt_xawt.so 链接 libXtst.so.6（系统缺失时
#     Toolkit 初始化 UnsatisfiedLinkError；Robot 构造另要求 XTEST 2.2 在场）。
#     gcc 可用时构建最小 libXtst shim（仅事件注入桩为空实现；截图本身走 libX11
#     XGetImage，不受影响）；真 VM 有 libXtst 时自动跳过（shim 不构建不生效）；
# (c) 显示包装层选择：xvfb-run 实测可用（沙箱实测缺 xauth 时它自报错误退出）
#     优先，降级直启 Xvfb；两者皆无 -> GUI 段回退原无头方式并标记 GUI_SHOT=SKIP。
SCREENSHOT_CP="/tmp/r1a2"
SHIM_DIR="$SCREENSHOT_CP/lib"
NEXUS_SHOT_LD_PATH=""
GUI_DISPLAY_MODE=""
if [ ! -f "$SCREENSHOT_CP/ScreenCapture.class" ] \
    && [ -f "$ROOT/tools/ScreenCapture.java" ] && [ -x "$JDK/bin/javac" ]; then
  mkdir -p "$SCREENSHOT_CP"
  "$JDK/bin/javac" -d "$SCREENSHOT_CP" "$ROOT/tools/ScreenCapture.java" \
    > "$RESULTS_DIR/r1a2_screencapture_build.log" 2>&1 \
    || echo "WARN: ScreenCapture 编译失败（java-robot 截图兜底不可用）" >&2
fi
if [ -f "$JDK/lib/libawt_xawt.so" ] && command -v ldd >/dev/null 2>&1 \
    && command -v gcc >/dev/null 2>&1 \
    && ldd "$JDK/lib/libawt_xawt.so" 2>/dev/null | grep -q "libXtst.*not found"; then
  if [ ! -f "$SHIM_DIR/libXtst.so.6" ]; then
    mkdir -p "$SHIM_DIR"
    cat > "$SHIM_DIR/xtst_shim.c" <<'CSHIM'
/* R1-2 (SA-1.2): minimal libXtst.so.6 shim for libawt_xawt.so in no-root sandboxes.
 * OpenJDK Robot construction requires XTEST 2.2 present; capture itself uses
 * XGetImage (libX11) and never invokes XTEST event-injection entry points.
 * This shim reports XTEST 2.2 and no-ops the injection stubs. */
int XTestFakeKeyEvent(void *dpy, unsigned int keycode, int down, unsigned long delay)
{ (void)dpy; (void)keycode; (void)down; (void)delay; return 1; }
int XTestFakeButtonEvent(void *dpy, unsigned int button, int down, unsigned long delay)
{ (void)dpy; (void)button; (void)down; (void)delay; return 1; }
int XTestGrabControl(void *dpy, int impervious)
{ (void)dpy; (void)impervious; return 1; }
int XTestQueryExtension(void *dpy, int *ev, int *err, int *maj, int *min)
{ (void)dpy; if (ev) *ev = 80; if (err) *err = 81; if (maj) *maj = 2; if (min) *min = 2; return 1; }
CSHIM
    gcc -shared -fPIC -o "$SHIM_DIR/libXtst.so.6" "$SHIM_DIR/xtst_shim.c" \
      >> "$RESULTS_DIR/r1a2_screencapture_build.log" 2>&1 \
      || echo "WARN: libXtst shim 构建失败（java-robot 截图可能不可用）" >&2
  fi
  [ -f "$SHIM_DIR/libXtst.so.6" ] && NEXUS_SHOT_LD_PATH="$SHIM_DIR"
fi
if command -v xvfb-run >/dev/null 2>&1 \
    && timeout 30 xvfb-run -a -s "-screen 0 1024x768x24" true >/dev/null 2>&1; then
  GUI_DISPLAY_MODE="xvfb-run"
elif command -v Xvfb >/dev/null 2>&1; then
  GUI_DISPLAY_MODE="direct"
fi
echo "-- [R1-2] GUI 截图工具链: ScreenCapture=$([ -f "$SCREENSHOT_CP/ScreenCapture.class" ] && echo ready || echo absent)"
echo "   libXtst shim: $([ -n "$NEXUS_SHOT_LD_PATH" ] && echo active || echo not-needed) | 显示包装层: ${GUI_DISPLAY_MODE:-none}"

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
  # R6-11：[0b] 解析出的 mods.toml 声明依赖（waystones->balm）同批并入 stage/mods
  # （内核 buildLoader BY_MODID 同批挂载链因此获得候选；依赖槽在配额窗口外是
  # NCDFE/CNFE net.blay09.mods.balm.api.Balm ×4 的根因）
  python3 - "$PLAN_JSON" "$STAGE" "$DEPS_JSON" <<'PY'
import hashlib, json, os, shutil, sys
plan = json.load(open(sys.argv[1]))
stage = sys.argv[2]
try:
    stage_deps = json.load(open(sys.argv[3])).get("stageFiles", [])
except Exception:
    stage_deps = []
# R7-10（R6-8 REQUEST#1 落地）：.nexus-meta sidecar 同批拷入 stage。
# 根因：内核 readSidecarVersion 只认 <jar> 同目录 sibling（NexusKernel L1072-1083），
# 此前 stage 只拷 jar 不拷 sidecar -> modVersion=null -> NexusKernel L971
# remapForgeSrgForHost + attachSrgChain 从未挂链（Mekanism m_137492_ NSME 复跑
# 根因，R6-8 §4）。探测顺序：源 jar 同目录 sibling -> MOD_POOL_DIRS（与
# dual_end_plan.py 同序）-> nexus-quarantine（内核 quarantine 把 sidecar 随 jar
# 一起搬入，NexusKernel L207-212 热修 #1b；混沌/复跑常态下 ROOT/mods 已被
# 清空，sidecar 真身随 jar 落在 quarantine）。sidecar 自带 sha1 与源 jar 不符
# = 描述他版 jar，跳过（防错配 modVersion/tsrg）。
MOD_POOL_DIRS = ["mods", "plugins", "data/components", "data/component_pool",
                 "data/heavy_pool", "dist/fixtures"]
SIDECAR_DIRS = MOD_POOL_DIRS + ["nexus-quarantine"]
def sha1_of(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()
def find_sidecar(src_jar, fname):
    cands = []
    for c in [src_jar + ".nexus-meta"] + \
             [os.path.join(d, fname + ".nexus-meta") for d in SIDECAR_DIRS]:
        c = os.path.normpath(c)
        if c not in cands:   # 去重：sibling 命中池目录同一路径时不重复探测
            cands.append(c)
    for c in cands:
        if not os.path.isfile(c):
            continue
        try:
            meta = json.load(open(c))
            if meta.get("sha1") and meta["sha1"] != sha1_of(src_jar):
                print("   WARN sidecar-sha1-mismatch: %s（sidecar 描述他版 jar，不拷）" % c)
                continue
            return c
        except Exception as e:
            print("   WARN sidecar 读取失败 %s: %s" % (c, e))
    return None
staged = sidecar_staged = 0
no_sidecar = []
for m in plan["modset"]:
    if not m.get("path"):
        continue  # 资产门禁已保证存在；此处防御性跳过
    sdir = m.get("stageDir", "mods")
    dest = os.path.join(stage, sdir, m["file"])
    shutil.copyfile(m["path"], dest)   # path 相对 ROOT（脚本 cwd = ROOT）
    staged += 1
    sc = find_sidecar(m["path"], m["file"])
    if sc:
        shutil.copyfile(sc, dest + ".nexus-meta")
        sidecar_staged += 1
    else:
        no_sidecar.append((m["file"], m.get("eco", "")))
dep_staged = dep_sidecar = 0
for d in stage_deps:
    if not os.path.isfile(d["path"]):
        continue
    # 依赖均为 forge/neoforge 生态（[0b] 解析面），统一落 mods/
    shutil.copyfile(d["path"], os.path.join(stage, "mods", d["file"]))
    dep_staged += 1
    sc = find_sidecar(d["path"], d["file"])
    if sc:
        shutil.copyfile(sc, os.path.join(stage, "mods", d["file"] + ".nexus-meta"))
        dep_sidecar += 1
    else:
        no_sidecar.append((d["file"] + " (dep)", d.get("eco", "forge")))
print("modset staged: %d files (+%d sidecar) + %d dep jars (+%d sidecar) -> %s/{mods,plugins}"
      % (staged, sidecar_staged, dep_staged, dep_sidecar, stage))
for d in stage_deps:
    print("   DEP-STAGED: %s (for %s, dep=%s)"
          % (d["file"], d["for"], d["dep"]))
for f, eco in no_sidecar:
    if eco in ("forge", "neoforge"):
        print("   WARN sidecar-absent: %s（%s，SRG 链前置缺失，跨宿主槽 NSME 风险）"
              % (f, eco))
    else:
        print("   note sidecar-absent: %s（%s，非 SRG 生态，无影响）" % (f, eco))
PY

  # R7-10：Mekanism sidecar 落位断言（SRG 链解锁关键模组，R6-8 §3 已证链路；
  # 缺 sidecar = 链前置缺失 -> NSME 必复发，记 failures.txt 证据账，不中断本宿主）
  MEK_JARS=$(cd "$STAGE/mods" 2>/dev/null && ls Mekanism-*.jar 2>/dev/null | wc -l)
  MEK_META=$(cd "$STAGE/mods" 2>/dev/null && ls Mekanism-*.jar.nexus-meta 2>/dev/null | wc -l)
  if [ "$MEK_JARS" -gt 0 ]; then
    if [ "$MEK_META" -ge "$MEK_JARS" ]; then
      echo "   sidecar-assert: Mekanism OK ($MEK_META/$MEK_JARS .nexus-meta 落位（SRG 链前置）)"
    else
      echo "   FAIL sidecar-assert: Mekanism $MEK_META/$MEK_JARS .nexus-meta 缺失（SRG 链前置，NSME 将复发）" >&2
      echo "$HOST mekanism-sidecar-missing $MEK_META/$MEK_JARS" >> "$RESULTS_DIR/failures.txt"
    fi
  fi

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
  # R4-1（SA-4.1）目录约定已核验对齐：内核探测面 = <nexus.home>/mods + <nexus.home>/plugins
  # （NexusKernel.boot scanDirectory），本段 staging $STAGE/{mods,plugins} 与 -Dnexus.home=$STAGE
  # 一致（work/1.21.1 实测 SCAN 命中全部 4 jar）。cwd 回退路径的实例根定位由
  # NexusKernel.resolveHome/locateInstanceRoot（R4-1）处理，harness 不受影响。
  # 未竟事项：NEXUS-ROUND-SUMMARY 依赖探测线程收尾——R1-1 删除 HostWeaver 后，
  # 版本化 MixinDedicatedServer_* 的宿主可见性门控在 bundler 宿主上恒 skip，
  # DedicatedServer 捕获不再发生 -> forge/fabric/bukkit 系每 mod 空等 180s
  # （见 progress/round_4_agent_1.md 根因链，属 R4 capture 域修复）。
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

  # ---------- [1-RCON] RCON 子命令验收探针（Round 7 SA-7.8；SA-4.9 REQUEST#1 / SA-6.14 REQUEST#3） ----------
  # 根因：本 runner 配置了 enable-rcon/rcon.port/rcon.password 却从不调用 rcon_client.py——
  # 双端测试中 Bukkit 插件永远拿不到 (a) 类 RCON 行为证据（results/dual_end/work/1.21.1 无
  # rcon.log，CoreProtect co:NONE），而混沌主控 [7/8] 有 RCON 段、双端没有。
  # 位置：Done 之后、NEXUS-ROUND-SUMMARY 等待之前——Done 时插件 onEnable 已完成（命令已注册
  # 进宿主 Brigadier），且不依赖探测是否在窗口内收尾（R4 capture 域：forge/bukkit 系每 mod
  # 空待 180s 时 SUMMARY 可能缺席，RCON 证据仍落盘）。
  # 命令集：rcon_probe_cmds（见函数注释：固定 list/nexus-verify + stage 内 Bukkit 插件
  # plugin.yml commands: 首键的 c / "c version" / "c info" 三形态）；rcon.log 落 $STAGE/rcon.log
  # （dual_end_judge.py --stage 同读；verify_round.py --dir $STAGE 亦可直接消费）。
  # 会话失败（rcon_client.py 非零：截断/断连/认证失败）记 failures.txt 证据账，不中断宿主——
  # 证据缺席不等于宿主失败，judge 记 rconProbe.sessionOk=false 供人工复核。
  RCON_LOG="$STAGE/rcon.log"
  RCON_RC=""
  rm -f "$RCON_LOG"
  if [ "$DONE" = "1" ]; then
    RCON_JARS=()
    for j in "$STAGE"/mods/*.jar "$STAGE"/plugins/*.jar; do
      [ -f "$j" ] && RCON_JARS+=("$j")
    done
    mapfile -t RCON_CMDS < <(rcon_probe_cmds "$RCON_PROBE_PLUGINS_MAX" "$RCON_PROBE_SUBCMDS" "${RCON_JARS[@]}")
    RCON_SUB_N=$(wc -w <<< "$RCON_PROBE_SUBCMDS")
    RCON_PLUGINS=$(( (${#RCON_CMDS[@]} - 2) / (1 + RCON_SUB_N) ))
    echo "   -- [1-RCON] RCON 子命令验收探针: 127.0.0.1:$RCON_PORT cmds=${#RCON_CMDS[@]} (plugins=$RCON_PLUGINS/$RCON_PROBE_PLUGINS_MAX, jars=${#RCON_JARS[@]})"
    echo "      RCON-CMDS: $(IFS='|'; echo "${RCON_CMDS[*]}")"
    RCON_RC=0
    python3 scripts/rcon_client.py 127.0.0.1 "$RCON_PORT" "$RCON_PASS" "${RCON_CMDS[@]}" \
      > "$RCON_LOG" 2>&1 || RCON_RC=$?
    RCON_SUMMARY_LINE=$(grep -m1 "^RCON-SUMMARY " "$RCON_LOG" 2>/dev/null)
    if [ "$RCON_RC" = "0" ]; then
      echo "   RCON-PROBE: OK (rc=0 ${RCON_SUMMARY_LINE:-RCON-SUMMARY absent} -> rcon.log)"
    else
      echo "   RCON-PROBE: FAIL (rc=$RCON_RC ${RCON_SUMMARY_LINE:-RCON-SUMMARY absent} -> rcon.log；证据按已落盘段计)"
      echo "$HOST rcon-session-failed rc=$RCON_RC ${RCON_SUMMARY_LINE#RCON-SUMMARY }" >> "$RESULTS_DIR/failures.txt"
    fi
    head -8 "$RCON_LOG" 2>/dev/null | sed 's/^/      /'
  else
    echo "   RCON-PROBE: SKIP (服务端未 Done——不启动 RCON 会话)"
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
    while IFS=$'\t' read -r IDX FILE RELPATH MODDEPS; do
      N=$((N+1))
      NN=$(printf "%02d" "$N")
      CDIR="$STAGE/client/$NN"
      mkdir -p "$CDIR"
      echo "$FILE" > "$CDIR/mod.txt"
      MOD_ABS="$ROOT/$RELPATH"
      # R6-11：mods.toml 声明依赖 jar 作为 ClientHarness extras 传入（舱内
      # jar URL 装载，依赖类在客户端端同样可见——服务端 stage 同批并入的镜像）
      DEP_LIST=()
      if [ -n "${MODDEPS:-}" ] && [ "${MODDEPS:-}" != "-" ]; then
        IFS=':' read -ra DEP_LIST <<< "$MODDEPS"
      fi
      # cwd=$CDIR：ClientHarness 把 client-harness-report.json 写到进程 cwd
      # （master_v8 [8/8] 同构：cd "$RDIR/client" 再启动）
      ( cd "$CDIR" && timeout "$TIMEOUT_CLIENT" "$JAVABIN" -Dnexus.side=client \
          -Dnexus.home="$STAGE" -cp "$HARNESS_CP" \
          nexus.load.ClientHarness "$MOD_ABS" "${DEP_LIST[@]}" "$CLIENT_JAR_ABS" > harness.out 2>&1 )
      RC=$?
      echo "$RC" > "$CDIR/exit.code"
      CV=$(grep -o "CLIENT-HARNESS verdict=[A-Z_]*" "$CDIR/harness.out" | head -1 | cut -d= -f2)
      ENVOK=$(grep -c "CLIENT-HARNESS env=client" "$CDIR/harness.out" || true)
      echo "     [$NN] $FILE -> ${CV:-NO_VERDICT} (exit=$RC env=$ENVOK deps=${#DEP_LIST[@]})"
    done < <(python3 -c "
import json, os
plan = json.load(open('$PLAN_JSON'))
deps = {}
try:
    deps = json.load(open('$DEPS_JSON')).get('byMod', {})
except Exception:
    pass
for m in plan['modset']:
    ds = deps.get(m['file']) or []
    print('%s\t%s\t%s\t%s' % (
        m['idx'], m['file'], m['path'],
        ':'.join(os.path.abspath(d['path']) for d in ds) or '-'))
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

  # ---------- [2b-A] 主轨（V9.7 红线 1，SA-1.4）：真实混淆客户端 GUI 截图验证 ----------
  # 桩 TitleScreen（副轨 [2b-B]）只能证明注入链在桩上工作，不能证明真实混淆客户端
  # 上菜单出现。主轨调用 scripts/real_client_gui_test.sh：Xvfb 帧缓冲下以
  # -javaagent nexus-loader 启动真实 Mojang 客户端（版本 = [0c] 解析），轮询
  # [NEXUS-GUI-PROOF]，红线 1 四断言缺一即 FAILED：(1) PROOF 特征日志 (2) 真实截图
  # >50KB (3) 无 VerifyError/APPLICATION_ERROR (4) crash-reports/ 为空。
  # 工作目录独立于副轨 $GUI_DIR（副轨会 rm -f 同名 xvfb.out 等残留）；stdout/stderr
  # 经 tee 原样透传并落盘 runner_stdout.out；PIPESTATUS[0] 取子脚本退出码（pipefail
  # 下管道整体状态不等于子脚本状态）。REAL_GUI_RC!=0 -> failures.txt + 立即 exit 1
  # （崩溃零容忍：副轨与联合判定均不再执行；资产缺失 rc=2 同样不放行——无真实截图
  # 即未验证）。
  GUI_OK=1
  GUI_REAL_DIR="$STAGE/gui_real"; mkdir -p "$GUI_REAL_DIR"
  GUI_REAL_OUT="$GUI_REAL_DIR/runner_stdout.out"
  GUI_REAL_JSON="$GUI_REAL_DIR/real_client_gui.json"
  GUI_REAL_RC=0
  # V9.7 R3：宿主版本资产就位时优先（宿主 1.21.1 轮用 1.21.1 客户端做 GUI 证明，
  # 与被测宿主语义对齐；无资产回退 [0c] 解析值）。SA-5.11：每宿主从 [0c] 回退值起算
  # （不继承上一宿主的解析结果），并复用 [0c]/dry-run 同一判定函数（classpath.txt +
  # launch.properties 两文件同检），避免 dry-run 与真实执行启动的客户端版本漂移。
  REAL_GUI_VERSION="$REAL_GUI_VERSION_FALLBACK"
  if real_client_assets_ready "$HOST"; then
    REAL_GUI_VERSION="$HOST"
  fi
  echo "   -- [2b-A] 真实客户端 GUI 主轨（real_client_gui_test.sh version=$REAL_GUI_VERSION timeout=${TIMEOUT_REAL_GUI}s work=$GUI_REAL_DIR）"
  bash "$ROOT/scripts/real_client_gui_test.sh" --version "$REAL_GUI_VERSION" \
      --work "$GUI_REAL_DIR" --timeout "$TIMEOUT_REAL_GUI" 2>&1 | tee "$GUI_REAL_OUT"
  GUI_REAL_RC=${PIPESTATUS[0]}
  if ! grep -q '^REAL-CLIENT-GUI:' "$GUI_REAL_OUT" 2>/dev/null; then
    # 子脚本未产出判定行（exit 2 资产缺失 / 64 参数错误只打 FATAL 到 stderr）
    echo "REAL-CLIENT-GUI: FAIL (real_client_gui_test.sh exit=$GUI_REAL_RC 未产出判定行; 见 $GUI_REAL_OUT)"
  fi
  if [ "$GUI_REAL_RC" != "0" ]; then
    GUI_OK=0
    [ "$GUI_REAL_RC" = "2" ] && echo "   HINT: 真实客户端资产缺失 -> python3 scripts/fetch_real_client.py --version $REAL_GUI_VERSION"
    echo "$HOST real-client-gui-failed rc=$GUI_REAL_RC" >> "$RESULTS_DIR/failures.txt"
    echo "===== DUAL-END RUN COMPLETE WITH FAILURES（真实客户端 GUI 主轨未通过，红线 1 零容忍） ====="
    exit 1
  fi

  # ---------- [2b-B] 副轨（V9.6 R1-2 桩回归，保留）：ClientHarness --verify-gui ----------
  # V9.2 红线 1：F3 GUI 注入行为级证据（GUI 验证 JVM，真实 Mixin 织入）
  # V9.6 R1-2（SA-1.2）：双重验证——
  #   (a) 虚拟显示（xvfb-run；损坏时直启 Xvfb）下启动被测 GUI 验证 JVM
  #       （-Djava.awt.headless=false）+ sleep 10 + 真实截图（scrot -> xwd ->
  #       Java AWT Robot 兜底，首个成功即止；>10240 字节判 GUI_SHOT=OK）；
  #   (b) 特征日志断言：原断言（Env=CLIENT + 注入标记）+ [NEXUS-GUI-PROOF] +
  #       "Mixin applied to"；
  #   (c) 红线 3 负面断言：VerifyError / APPLICATION_ERROR / crash-reports 非空
  #       -> 立即 FAILED 行 + exit 1。
  # 显示包装层完全不可用 -> 回退原无头方式并标记 GUI_SHOT=SKIP（其余断言照常）。
  GUI_DIR="$STAGE/gui"; mkdir -p "$GUI_DIR"
  GUI_OUT="$GUI_DIR/gui.out"
  GUI_SHOT="SKIP"
  SHOT_CP="$SCREENSHOT_CP"     # /tmp/r1a2（prep 段编译的 ScreenCapture/DisplayProbe）
  SHOT_PNG="/tmp/nexus_screen.png"
  SHOT_XWD="/tmp/nexus_screen.xwd"
  SHOT_MIN_BYTES=10240
  # 幂等：清除上一轮残留标记（stage 通常已整体重建，此处防御性兜底）
  rm -f "$GUI_DIR/display.mode" "$GUI_DIR/shot.result" "$GUI_DIR/shot.err" \
        "$GUI_DIR/gui.out" "$GUI_DIR/xvfb.out" "$GUI_DIR/xvfb-server.out"

  # R1-2 内嵌脚本：与被测 GUI 验证 JVM 同 DISPLAY 执行（DISPLAY 由包装层继承）——
  # 启动显示活跃性探针（DisplayProbe，纯 AWT 桩非游戏）-> 启动被测 JVM -> sleep 10
  # -> 截图 -> 等待 JVM 退出；trap 兜底清理，绝不遗留死进程（幂等）。
  cat > "$GUI_DIR/gui_inner.sh" <<'INNER_EOS'
#!/usr/bin/env bash
set -u
PROBE_PID=""
JVM_PID=""
cleanup() {
  if [ -n "$JVM_PID" ]; then kill "$JVM_PID" 2>/dev/null; fi
  if [ -n "$PROBE_PID" ]; then kill "$PROBE_PID" 2>/dev/null; fi
}
trap cleanup EXIT INT TERM

# libXtst shim（无 libXtst 的无 root 环境；正常环境为空 -> 无影响）
if [ -n "${NEXUS_SHOT_LD_PATH:-}" ]; then
  export LD_LIBRARY_PATH="$NEXUS_SHOT_LD_PATH${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi

# 显示活跃性探针：被测 GUI 验证 JVM 运行在桩 TitleScreen 上（无真实像素输出），
# 探针令截图包含真实 Java2D 渲染像素，证明显示/渲染/捕获全链路真实工作
if [ -f "$SHOT_CP/DisplayProbe.class" ]; then
  "$JAVABIN" -Djava.awt.headless=false -cp "$SHOT_CP" DisplayProbe \
    > "$GUI_DIR/display-probe.out" 2>&1 & PROBE_PID=$!
fi

# 被测 GUI 验证 JVM（原 JVM 参数 + R1-2 的 -Djava.awt.headless=false；timeout 180 兜底）
( cd "$GUI_DIR" && timeout 180 "$JAVABIN" -Djava.awt.headless=false -Dnexus.side=client \
    -cp "$FATJAR" nexus.load.ClientHarness --verify-gui > gui.out 2>&1 ) &
JVM_PID=$!

sleep 10

# 真实截图（按序尝试，首个成功即止）：scrot -> xwd -root -> Java AWT Robot 兜底
SHOT_TOOL="none"
SHOT_FILE=""
if command -v scrot >/dev/null 2>&1 \
    && scrot "$SHOT_PNG" >>"$GUI_DIR/shot.err" 2>&1 && [ -s "$SHOT_PNG" ]; then
  SHOT_TOOL="scrot"; SHOT_FILE="$SHOT_PNG"
fi
if [ -z "$SHOT_FILE" ] && command -v xwd >/dev/null 2>&1 \
    && xwd -root -out "$SHOT_XWD" >>"$GUI_DIR/shot.err" 2>&1 && [ -s "$SHOT_XWD" ]; then
  SHOT_TOOL="xwd"; SHOT_FILE="$SHOT_XWD"
fi
if [ -z "$SHOT_FILE" ] && [ -f "$SHOT_CP/ScreenCapture.class" ] \
    && "$JAVABIN" -Djava.awt.headless=false -cp "$SHOT_CP" ScreenCapture "$SHOT_PNG" \
      >>"$GUI_DIR/shot.err" 2>&1 && [ -s "$SHOT_PNG" ]; then
  SHOT_TOOL="java-robot"; SHOT_FILE="$SHOT_PNG"
fi
printf '%s\n%s\n' "$SHOT_TOOL" "$SHOT_FILE" > "$GUI_DIR/shot.result"

# 等待被测 JVM 退出（timeout 180 硬界；截图后不留死进程）
wait "$JVM_PID" 2>/dev/null
GUI_JVM_RC=$?
printf 'GUI_JVM_EXIT=%s\n' "$GUI_JVM_RC" >> "$GUI_DIR/shot.result"
cleanup
trap - EXIT INT TERM
exit 0
INNER_EOS

  if [ "$GUI_DISPLAY_MODE" = "xvfb-run" ]; then
    ( export GUI_DIR JAVABIN FATJAR="$ROOT/dist/nexus-loader-fat.jar" \
        SHOT_PNG SHOT_XWD SHOT_CP NEXUS_SHOT_LD_PATH="${NEXUS_SHOT_LD_PATH:-}"
      xvfb-run -a -s "-screen 0 1024x768x24" bash "$GUI_DIR/gui_inner.sh" \
        > "$GUI_DIR/xvfb.out" 2>&1 )
  elif [ "$GUI_DISPLAY_MODE" = "direct" ]; then
    ( XVFB_PID=""
      xvfb_cleanup() { if [ -n "$XVFB_PID" ]; then kill "$XVFB_PID" 2>/dev/null; fi; }
      trap xvfb_cleanup EXIT INT TERM
      for SN in 99 98 97 96 95 94 93 92 91 90; do
        Xvfb ":$SN" -screen 0 1024x768x24 -nolisten tcp \
          > "$GUI_DIR/xvfb-server.out" 2>&1 & XVFB_PID=$!
        sleep 1.5
        if kill -0 "$XVFB_PID" 2>/dev/null; then break; fi
        XVFB_PID=""
      done
      if [ -n "$XVFB_PID" ]; then
        ( export GUI_DIR JAVABIN FATJAR="$ROOT/dist/nexus-loader-fat.jar" \
            SHOT_PNG SHOT_XWD SHOT_CP NEXUS_SHOT_LD_PATH="${NEXUS_SHOT_LD_PATH:-}" DISPLAY=":$SN"
          bash "$GUI_DIR/gui_inner.sh" > "$GUI_DIR/xvfb.out" 2>&1 )
      else
        echo "GUI_DISPLAY=direct-xvfb-unavailable" > "$GUI_DIR/display.mode"
      fi
      xvfb_cleanup
      trap - EXIT INT TERM )
  else
    # 显示包装层不可用：回退原方式（原 JVM 参数原样），GUI_SHOT 保持 SKIP
    echo "GUI_DISPLAY=unavailable" > "$GUI_DIR/display.mode"
    ( cd "$GUI_DIR" && timeout 180 "$JAVABIN" -Dnexus.side=client \
        -cp "$ROOT/dist/nexus-loader-fat.jar" \
        nexus.load.ClientHarness --verify-gui > gui.out 2>&1 )
  fi

  # --- R1-2 截图断言：文件存在且 > 10240 字节 -> GUI_SHOT=OK；否则 FAILED ---
  if [ "$GUI_DISPLAY_MODE" != "" ] && [ ! -f "$GUI_DIR/display.mode" ]; then
    SHOT_TOOL=$(sed -n '1p' "$GUI_DIR/shot.result" 2>/dev/null)
    SHOT_FILE=$(sed -n '2p' "$GUI_DIR/shot.result" 2>/dev/null)
    SHOT_BYTES=0
    [ -f "$SHOT_FILE" ] && SHOT_BYTES=$(wc -c < "$SHOT_FILE" | tr -d ' ')
    if [ -n "$SHOT_FILE" ] && [ -f "$SHOT_FILE" ] \
        && [ "$SHOT_BYTES" -gt "$SHOT_MIN_BYTES" ] 2>/dev/null; then
      GUI_SHOT="OK"
      echo "   GUI_SHOT=OK ($SHOT_BYTES bytes) [tool=$SHOT_TOOL display=$GUI_DISPLAY_MODE]"
      case "$SHOT_FILE" in
        *.xwd) cp -f "$SHOT_FILE" "$GUI_DIR/screen-capture.xwd" ;;
        *) cp -f "$SHOT_FILE" "$GUI_DIR/screen-capture.png" ;;
      esac
    else
      GUI_SHOT="FAILED"
      GUI_OK=0
      echo "   GUI_SHOT=FAILED (tool=${SHOT_TOOL:-none} file=${SHOT_FILE:-absent} bytes=${SHOT_BYTES} 阈值>$SHOT_MIN_BYTES)"
      echo "$HOST gui-shot-failed" >> "$RESULTS_DIR/failures.txt"
      [ -f "$SHOT_FILE" ] && cp -f "$SHOT_FILE" "$GUI_DIR/screen-capture-evidence" 2>/dev/null
    fi
  elif [ "$GUI_DISPLAY_MODE" != "" ]; then
    GUI_SHOT="FAILED"
    GUI_OK=0
    echo "   GUI_SHOT=FAILED (display wrapper 启动失败——见 $GUI_DIR/display.mode)"
    echo "$HOST gui-shot-display-failed" >> "$RESULTS_DIR/failures.txt"
  else
    echo "   GUI_SHOT=SKIP (xvfb-run 与 Xvfb 均不可用——回退原无头方式，其余断言照常执行)"
  fi

  # --- 日志断言：原断言保留（Env=CLIENT + F3 GUI 注入标记）+ R1-2 特征日志 ---
  GUI_LOG_OK=1
  grep -qF "Env=CLIENT" "$GUI_OUT" 2>/dev/null \
    || { GUI_LOG_OK=0; echo "   FAIL F3-GUI: Env=CLIENT 证据缺失"; }
  grep -qF "F3 GUI: TitleScreen init() injected successfully" "$GUI_OUT" 2>/dev/null \
    || { GUI_LOG_OK=0; echo "   FAIL F3-GUI: TitleScreen injection evidence absent"; }
  grep -qF "[NEXUS-GUI-PROOF]" "$GUI_OUT" 2>/dev/null \
    || { GUI_LOG_OK=0; echo "   FAIL F3-GUI: [NEXUS-GUI-PROOF] 特征日志缺失（红线 3）"; }
  grep -qF "Mixin applied to" "$GUI_OUT" 2>/dev/null \
    || { GUI_LOG_OK=0; echo "   FAIL F3-GUI: 'Mixin applied to' 特征日志缺失"; }
  if [ "$GUI_LOG_OK" = "1" ]; then
    echo "   F3-GUI: Env=CLIENT + injection evidence + [NEXUS-GUI-PROOF] + 'Mixin applied to' 特征日志 PASS (GUI_SHOT=$GUI_SHOT)"
  else
    GUI_OK=0
    echo "$HOST f3-gui-logs-missing" >> "$RESULTS_DIR/failures.txt"
  fi

  # --- V9.6 R1-2 红线 3（GUI 段负面断言）：立即 FAILED 行 + exit 1 ---
  if grep -qE "VerifyError|APPLICATION_ERROR" "$GUI_OUT" "$GUI_DIR/nexus-loader.log" 2>/dev/null \
      || [ -n "$(find "$GUI_DIR/crash-reports" "$STAGE/crash-reports" -type f -print -quit 2>/dev/null)" ]; then
    echo "   FATAL: GUI 段检测到 VerifyError / APPLICATION_ERROR / crash-report — host $HOST FAILED"
    echo "$HOST gui-verify-error-crash" >> "$RESULTS_DIR/failures.txt"
    echo "===== DUAL-END RUN COMPLETE WITH FAILURES（GUI 段红线 3 崩溃证据） ====="
    exit 1
  fi

  # V9.5 红线 3：任何 VerifyError / APPLICATION_ERROR 即该宿主 FAILED
  if [ "$DONE" = "1" ] && grep -qE "VerifyError|APPLICATION_ERROR" "$SRV/run.out" "$STAGE/nexus-loader.log" 2>/dev/null; then
    echo "   FATAL: VerifyError/APPLICATION_ERROR present — host $HOST 判 FAILED"
    echo "$HOST verify-error-crash" >> "$RESULTS_DIR/failures.txt"
    HOSTS_FAILED=$((HOSTS_FAILED+1))
  fi

  # ---------- [3] 联合判定 + 结果落盘（V9.7：real_client_gui.json 经 --real-client-gui-*
  # 双通道合入 judge -> realClientGui 字段；主轨已 PASS 才会走到这里。
  # SA-7.8：[1-RCON] 探针退出码经 --rcon-probe-rc 传入（runner 通道；judge 独立读
  # stage/rcon.log 复验，证据缺席不影响 verdict） ----------
  JUDGE_RCON_ARGS=()
  [ -n "$RCON_RC" ] && JUDGE_RCON_ARGS=(--rcon-probe-rc "$RCON_RC")
  if python3 scripts/dual_end_judge.py --host "$HOST" --stage "$STAGE" \
      --plan "$PLAN_JSON" --out "$RESULTS_DIR" \
      --server-done "$DONE" --round-summary "$SUMMARY" --stopped-clean "$STOP_CLEAN" \
      --gui-ok "$GUI_OK" \
      --real-client-gui-json "$GUI_REAL_JSON" --real-client-gui-rc "$GUI_REAL_RC" \
      "${JUDGE_RCON_ARGS[@]}"; then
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
    print('  %-8s %-26s BASE-VERSION %s(期望 %s)=%s dualOkRate=%s realClientGui=%s'
          % (h, p['hostVerdict'], b['detected'] or '<absent>', b['expected'],
             'PASS' if b['ok'] else 'FAIL', p['dualOkRate'],
             'PASS' if p.get('realClientGuiOk') else 'FAIL'))
"
echo "end:    $(date -u +%FT%TZ)"
if [ "$HOSTS_FAILED" = "0" ]; then
  echo "===== DUAL-END RUN COMPLETE: ALL HOSTS OK ====="
  exit 0
fi
echo "===== DUAL-END RUN COMPLETE WITH FAILURES（$HOSTS_FAILED 个宿主异常） ====="
exit 1
