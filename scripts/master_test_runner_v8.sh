#!/usr/bin/env bash
# master_test_runner_v4.sh — 16 轮 × 64 组件全生态混沌测试主控（SINGULARITY，真实执行，无模拟）
#
# 每轮：
#   1. fetch_round_v8.py：64 严格配额槽位（缓存 SHA1 复核）+ 7 场景 fixture
#   2. 宿主池 [1.16.5, 1.18.2, 1.20.4, 1.21.1, 24w06a] 轮转（16 轮全覆盖 5 宿主）
#   3. 真实启动 JVM：java -javaagent:nexus-loader.jar -jar server.jar nogui
#   4. 等待 Done + NEXUS-ROUND-SUMMARY（64 组件探测完成；while+sleep 轮询，
#      crash 标记 VerifyError/APPLICATION_ERROR/主线程异常命中即该轮 FAILED）
#   5. 【F8 网络验证】服务端存活期：
#      a. HeadlessClient --status（真实 MC 协议 handshake+status+ping+login 探测）
#      b. HeadlessClient --nexus（Nexus 通道握手 + 注册表同步帧交换）
#      c. ProtocolGateway 独立进程（跨版本协议翻译网关）+ 旧协议客户端经网关 ping 真实服务端
#   6. RCON 真实功能验收（list / nexus-verify / nexus diag 菜单命令 / 各 mod 命令分发）
#   7. 【F7 双端验证】ClientHarness（-Dnexus.side=client + 真实 client.jar 类路径）
#      对 fixture-sideclient + 真实 QSL jar 执行 client 入口选择
#   7.5 【V9.7 真实客户端 GUI】每轮一次（非每宿主）：real_client_gui_test.sh
#      （真实 Mojang 客户端 + javaagent，TitleScreen 注入 + Xvfb 截图双证据；
#      资产缺失 → SKIP(assets)；rc!=0 → 记 FAILED 继续不中断整轮）
#   8. 归档 results/round_N/{latest.log, nexus-loader.log, nexus-report.json, manifest,
#      rcon.log, net/, client/, verify.txt, summary.txt, plugins/（非 jar 数据文件，R5-10）,
#      plugins_manifest.txt（非 jar 清单 size/mtime/path）}
#      R5-10（SA-5.10）：plugins/ + 锚点文件 -p 保留 mtime → verify_round (c) 类数据文件
#      证据（LuckPerms H2 / Chunky config.yml）跨轮复核可进行；非 jar 负载 >50MB 退化清单+前 10 文件
#      R6-13（SA-6.13）：plugins/ 归档抽为 archive_plugins_slot <rdir>，早停路径（neg_trip / Done 期 crash /
#      no-done / BASE-VERSION 不符 / 探测期 crash / HARNESS-WIPEOUT）在 continue/exit 前同款归档
#   8.5 【R4-12 NSME 报告门禁】归档后 nsme_report_slot：scripts/nsme_report.py 对本轮
#      nexus-loader.log 出 results/round_N/nsme_report.json（[NSME-RESOLVE] 统计）；
#      无匹配行 exit 0 继续；--fail-on-unresolved 暂不启用（先观察分布，Round 5+ 定点清除）；
#      轮末 NSME-ROUND 行 + MASTER SUMMARY NSME digest 追加 nsmeResolved/nsmeUnresolved（缺省 0）
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK:-/home/z/my-project/jdk21}"
# V9.6 R4 集成修复：沙箱 JDK 位置随回收变化，历史硬编码路径已失效（12:35 混沌 FATAL 根因）。
# 探测链：env JDK -> tools/jdk21 -> 任意 jdk* 目录 -> PATH java。
if [ ! -x "$JDK/bin/java" ]; then
  for __cand in "/home/z/my-project/tools/jdk21" /home/z/my-project/jdk* /usr/lib/jvm/*; do
    if [ -x "${__cand%/}/bin/java" ]; then JDK="${__cand%/}"; break; fi
  done
fi
if [ ! -x "$JDK/bin/java" ] && command -v java >/dev/null 2>&1; then
  JDK="$(dirname "$(dirname "$(command -v java)")")"
fi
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
# R3-1（R2-11 REQUEST 落地）：特征日志字面量契约单一来源
# （scripts/gate_literals.sh；全部特征 grep 改 grep -qF "$LIT_*"，语义不变）
source "$ROOT/scripts/gate_literals.sh"
mkdir -p logs server mods plugins data results
export JDK

# R7-3: harness 自毁早停特征字面量（round7_plan R7-4 / R6-13 事故）。名下文件纪律
# 暂内联于此（上移 gate_literals.sh 需同步 R3-1 契约清单，留待后续轮）。
# NexusAgent.java:52 premain 兜底 System.err 固定子串——premain 失败点 NexusLogger
# 尚未初始化，该栈只进 run.out，不进 nexus-loader.log（判定必须 grep run.out）。
LIT_PREMAIN_FAILED='premain failed'
# NexusKernel.java:192/277/444/487 逐槽 verdict 行前缀（含尾随空格；NexusLogger
# 双写 stdout(run.out) + nexus-loader.log，两侧合计 >0 即视为探测链存活）。
LIT_NEXUS_MOD='NEXUS-MOD '
# 连续自毁追踪：最近一个 HARNESS-WIPEOUT 轮号（0=尚无）。
LAST_WIPEOUT_ROUND=0

# 单实例守卫（真实事故驱动：双主控竞态会产生交叉污染的轮次产物，2026-12-25 16:05 复盘）
if [ -f results/master.pid ] && kill -0 "$(cat results/master.pid 2>/dev/null)" 2>/dev/null; then
  echo "FATAL: another master already running (pid $(cat results/master.pid))"
  exit 3
fi
echo $$ > results/master.pid

# R9-12 / R9-15：dist 混沌互斥锁（共享锁，运行期持有）。
# 启动时获取 /tmp/nexus-dist.lock 共享锁（对端：scripts/build.sh 排他锁——被本锁
# 持有期间构建默认明确拒绝并打印「混沌运行中，--force 跳过」，或按
# NEXUS_DIST_LOCK_WAIT 有界等待）。杜绝 mid-run dist 重建（R15 GUI CNFE +
# R16 数据有效性根因）。EXIT trap 显式释放 + 进程退出内核兜底（覆盖 neg_trip
# exit 1 / exit 2/3/5 / pkill -9 全部退出路径）。fd 9 会被子进程继承，
# 异常残留子进程可能延长持锁——构建侧 --force 为逃生口。
# 已知限制：早于本修复启动的混沌实例无锁态（构建侧 master.pid 存活探测兜底）。
DIST_LOCK="${NEXUS_DIST_LOCK:-/tmp/nexus-dist.lock}"
if ! command -v flock >/dev/null 2>&1; then
  echo "FATAL: flock 不可用，无法持有 dist 共享锁（R9-12；装 util-linux 后重试）" >&2
  exit 3
fi
exec 9>>"$DIST_LOCK"
if ! flock -s -w "${NEXUS_DIST_LOCK_WAIT:-600}" 9; then
  echo "FATAL: dist 共享锁获取失败（构建持排他锁且等待超时）：$DIST_LOCK" >&2
  exit 3
fi
trap 'flock -u 9 2>/dev/null; exec 9>&- 2>/dev/null' EXIT
echo "dist-lock: 共享锁已持有（$DIST_LOCK fd 9；构建将被拒绝或等待）"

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

# ---------------- V9.6 红线 3：负面门禁（负面断言零容忍） ----------------
# 任何槽位输出（GUI / 客户端 harness / 网络子进程产物）出现 VerifyError 或
# APPLICATION_ERROR，或被测实例 crash-reports 目录非空 → 该槽位立即 FAILED
# 并在脚本层 exit 1（非零退出码，绝不“仅计数后继续”——历史盲区：没崩溃≠通过，
# GUI 注入静默失败曾被判过通过）。运行结束摘要输出 NEGATIVE-GATE 行：
#   未触发（跑完全部轮） -> “NEGATIVE-GATE: OK”
#   触发（提前退出）     -> “NEGATIVE-GATE: TRIPPED (<原因>)”
NEG_GATE_TRIPPED=0
neg_trip() {  # neg_trip "<原因>"
  NEG_GATE_TRIPPED=1
  local reason="$1"
  # R3-1：门禁行改契约字面量拼接（输出与旧内联逐字一致）
  echo "FATAL ${LIT_NEGATIVE_GATE_FATAL}: $reason" | tee -a results/master_v8.log
  echo "${LIT_NEGATIVE_GATE_TRIPPED_PREFIX} ($reason)" | tee -a results/master_v8.log
  echo "${RND:--} negative-gate: $reason host=${HOST:--}" >> results/failures.txt
  { [ -d "${RDIR:-}" ] && cp logs/round_${RND:-X}_run.out "$RDIR/run.out" 2>/dev/null; } || true
  pkill -9 -f "server.jar" 2>/dev/null || true
  pkill -f "gateway-run" 2>/dev/null || true
  # R6-13（SA-6.13）：早停轮同样归档 plugins/ 数据文件（负面门禁轮最需证据；进程已停。
  # 函数定义在下方 R6-13 段，调用期已就位；RDIR 未设时函数自守卫 return 0）
  archive_plugins_slot "${RDIR:-}"
  exit 1
}

# V9.6 红线 1：GUI 槽位特征日志断言辅助（tail 只打一次，避免重复噪音）
GUI_TAILED=0
gui_marker_fail() {  # gui_marker_fail "<marker>"
  echo "   FAIL F3-GUI: required marker absent: '$1'" | tee -a results/master_v8.log
  echo "${RND:--} gui-marker-missing:'$1' host=${HOST:--}" >> results/failures.txt
  if [ "$GUI_TAILED" = "0" ]; then
    tail -12 "${GUI_DIR:-}/gui.out" 2>/dev/null | sed 's/^/     /' | tee -a results/master_v8.log
    GUI_TAILED=1
  fi
}

# V9.6 红线 3：crash-reports 非空检查（被测实例 = server/ + 各 harness 工作目录）
crash_reports_nonempty() {  # crash_reports_nonempty <dir> → 非空输出文件数
  [ -d "$1" ] && [ -n "$(ls -A "$1" 2>/dev/null)" ] && { ls -A "$1" | wc -l; return 0; }
  return 1
}

# ---------------- V9.7 红线 3（SA-2.4）：服务端等待循环崩溃标记轮询 ----------------
# 命中即 FATAL + 该轮 FAILED（记 results/failures.txt → 末尾非零退出），继续下一轮
# 不中断主控（与 neg_trip 的脚本级 exit 1 区分：崩溃发生在服务端启动/探测期，
# 止损该轮即可，剩余轮次仍有验收价值）。
# 崩溃面 = 宿主 JVM 级特征：VerifyError / APPLICATION_ERROR / 主线程未捕获异常。
# per-mod 诊断行（NexusLogger 双写 run.out + nexus-loader.log 的
# "NEXUS-MOD … :: java.lang.VerifyError: …" / CastShim 降级告警等）属 verify_round
# 计数面，不是宿主崩溃——一律带 "[NexusLoader]" 标签，过滤后仍命中才算崩溃
# （与下方轮末负面门禁"服务端诊断串不在门禁 grep 面"的既有边界一致）。
LIT_CRASH_MAIN_THREAD='Exception in thread "main"' # real_client_gui_test.sh:120 同款崩溃标记（gate_literals.sh 非本代理名下，暂内联）
SERVER_CRASH_MARKERS=("${NEGATIVE_MARKERS[@]}" "$LIT_CRASH_MAIN_THREAD")
server_crash_marker() {  # → stdout 命中行（空=无宿主级崩溃）；rc 0=命中 / 1=无
  local __m __args=() __line
  for __m in "${SERVER_CRASH_MARKERS[@]}"; do __args+=(-e "$__m"); done
  __line="$(grep -hF "${__args[@]}" "logs/round_${RND:-X}_run.out" nexus-loader.log 2>/dev/null \
      | grep -vF -e '[NexusLoader]' -e "$LIT_NEXUS_MOD" | head -1)"
  if [ -n "$__line" ]; then echo "$__line"; return 0; fi
  return 1
}
server_crash_fail() {  # server_crash_fail "<阶段>" "<命中行>"：该轮记 FAILED（轮级+全局）
  local __stage="$1" __hit="$2"
  echo "FATAL: server crash marker during ${__stage}: ${__hit}" | tee -a results/master_v8.log
  echo "${RND:--} server-crash-marker[${__stage}] host=${HOST:--} line=${__hit:0:200}" >> results/failures.txt
  if [ -n "${RDIR:-}" ]; then
    mkdir -p "$RDIR"
    { echo "${RND:--} SERVER-CRASH-MARKER stage=${__stage} host=${HOST:--}"
      echo "marker: $__hit"
      echo "hint: 完整栈见 run.out / nexus-loader.log（per-mod 诊断行已排除，此为宿主级崩溃）"
    } > "$RDIR/failures.txt" 2>/dev/null || true
    cp "logs/round_${RND:-X}_run.out" "$RDIR/run.out" 2>/dev/null || true
    cp nexus-loader.log "$RDIR/nexus-loader.log" 2>/dev/null || true
    cp server/logs/latest.log "$RDIR/latest.log" 2>/dev/null || true
  fi
}

# ---------------- R6-13（SA-6.13）：plugins/ 数据文件归档函数（SA-5.10 归档块抽出） ----------------
# results/round_N/plugins/ + plugins_manifest.txt 的唯一实现；正常路径（第 8 步归档段）与
# 早停路径（neg_trip / Done 期 crash / no-done / BASE-VERSION 不符 / 探测期 crash /
# HARNESS-WIPEOUT）共用——早停轮恰是最需要 Bukkit 插件数据文件证据的轮（SA-5.10 REQUEST #3）。
# 块体自 SA-5.10 原样抽出（行为逐字保持，仅 RDIR → 参数）：verify_round (c) 类行为证据
# （LuckPerms luckperms-h2-v2.mv.db / Chunky config.yml 等运行期写出）要求 <rdir>/plugins/
# 在场（verify_round.py 轮模式候选根 rdir/plugins → rdir/server/plugins）。源 = server/plugins/
# （服务端 CWD=server/；相对 ROOT——主控 cd "$ROOT" 后主 shell 不切换 cwd）。仅归档非 .jar
# 文件：.jar 为依赖下载非数据文件（DATA_EXTS_EXCLUDED）；-p 保留 mtime 供锚点比较。非 jar
# 负载 >50MB → 退化为 plugins_manifest.txt 清单 + 前 10 个文件（磁盘保护，16 轮预算）。
# 清单任何路径都写。
# 仅新增守卫（既有路径下均为 no-op）：空 <rdir> / 源目录缺失 → return 0；复制前清掉旧
# <rdir>/plugins（轮末 neg_trip 在正常归档之后再次调用 → 重复调用不产生 plugins/plugins 嵌套）。
# 全部 || true，恒 return 0（不碰退出码面、不写 failures.txt）。
# 调用约定：服务端进程已停（pkill 之后）再调用，避免拷贝写入中的数据文件。
# 早停轮提示：rdir 内若无启动锚点文件（server.properties/eula.txt 的 -p 副本仅正常路径第 8 步
# 归档），verify_round (c) 的 mtime 过滤退化为不过滤（verify_round.py _data_evidence：
# anchor is None → 不比较）；server/plugins/ 跨轮不重置（SA-5.10 REQUEST #4），复核早停轮
# plugins/ 时以本轮 run.out 时间为准，旧轮残留文件可能在场。
archive_plugins_slot() {  # archive_plugins_slot <rdir>；恒 return 0
  local __rdir="${1:-}" __src="server/plugins" __bytes=0
  [ -n "$__rdir" ] || return 0
  [ -d "$__src" ] || return 0
  mkdir -p "$__rdir" 2>/dev/null || true
  __bytes=$(find "$__src" -type f ! -name '*.jar' -printf '%s\n' 2>/dev/null \
      | awk '{s+=$1} END{print s+0}')
  { echo "# plugins non-jar manifest: bytes=$__bytes source=$__src (size<TAB>mtime_epoch<TAB>path; R5-10)"
    find "$__src" -type f ! -name '*.jar' -printf '%s\t%T@\t%P\n' 2>/dev/null | sort -t "$(printf '\t')" -k3,3
  } > "$__rdir/plugins_manifest.txt"
  if [ "$__bytes" -le 52428800 ]; then
    rm -rf "$__rdir/plugins" 2>/dev/null || true
    cp -rp "$__src" "$__rdir/plugins" 2>/dev/null || true
    find "$__rdir/plugins" -type f -name '*.jar' -delete 2>/dev/null || true
  else
    echo "   WARN: plugins non-jar payload ${__bytes}B > 50MB — archived manifest + first 10 files only (R5-10)" | tee -a results/master_v8.log
    rm -rf "$__rdir/plugins" 2>/dev/null || true
    find "$__src" -type f ! -name '*.jar' 2>/dev/null | LC_ALL=C sort | head -10 \
      | while IFS= read -r f; do
          rel="${f#"$__src"/}"
          mkdir -p "$__rdir/plugins/$(dirname "$rel")"
          cp -p "$f" "$__rdir/plugins/$rel" 2>/dev/null || true
        done || true
  fi
  return 0
}

# ---------------- V9.7 真实客户端 GUI 验证（SA-2.4：每轮一次，非每宿主） ----------------
# 真实 Mojang 客户端（piston-meta client.jar + libraries + assets）经 -javaagent 挂
# NexusLoader → TitleScreen(fof).init() 注入 + Xvfb 帧缓冲截图双重证据
# （scripts/real_client_gui_test.sh）。仅当 real_client/<ver>/classpath.txt 就位时执行，
# 否则打印 SKIP(assets)（不记失败）。rc!=0 → 记 FAILED 并继续（不中断整轮；崩溃/截图
# 判定由该脚本自带断言负责，此处不 neg_trip——真实 GUI 失败不该终止剩余轮次）。
# 每轮调用点：轮末归档前（正常路径）。早停轮（fetch 失败 / no-done / BASE-VERSION
# 不符 / HARNESS-WIPEOUT）该轮已 FAILED，跳过以省 ~10min/轮 算力（同 WIPEOUT 跳过
# F8/RCON/双端的既有纪律）。
REAL_GUI_VERSION="${REAL_GUI_VERSION:-1.21.1}"
REAL_GUI_TIMEOUT="${REAL_GUI_TIMEOUT:-600}"
real_client_gui_slot() {  # 每轮结束前调用一次；恒 return 0（失败走 failures.txt）
  local __cp="$ROOT/real_client/$REAL_GUI_VERSION/classpath.txt"
  local __work="results/master_v8/real_gui_r${ROUND:-X}"
  local __rc=0
  if [ ! -f "$__cp" ]; then
    echo "REAL-CLIENT-GUI: SKIP(assets) (missing $__cp)" | tee -a results/master_v8.log
    return 0
  fi
  mkdir -p results/master_v8
  rm -rf "$__work"  # 清陈旧 crash-reports（残留会污染下一轮 crash-reports 断言）
  echo "-- [7.7/8] V9.7 真实客户端 GUI 验证（version=$REAL_GUI_VERSION timeout=${REAL_GUI_TIMEOUT}s，每轮一次）" | tee -a results/master_v8.log
  bash scripts/real_client_gui_test.sh --version "$REAL_GUI_VERSION" --work "$__work" \
      --timeout "$REAL_GUI_TIMEOUT" >> results/master_v8.log 2>&1 || __rc=$?
  if [ "$__rc" -ne 0 ]; then
    echo "   FAIL REAL-CLIENT-GUI: rc=$__rc (evidence: $__work)" | tee -a results/master_v8.log
    echo "${RND:--} real-client-gui-failed rc=$__rc host=${HOST:--}" >> results/failures.txt
  else
    echo "   REAL-CLIENT-GUI: PASS (evidence: $__work)" | tee -a results/master_v8.log
  fi
  return 0
}

# ---------------- R4-12 NSME 报告门禁（SA-4.12：归档后每轮一次，先观察分布） ----------------
# SA-2.3 交付 scripts/nsme_report.py（[NSME-RESOLVE] 结构化日志汇总 + --fail-on-unresolved
# 门禁）。每轮归档后对本轮 results/round_N/nexus-loader.log 产出机器可读报告
# results/round_N/nsme_report.json（人读全文 → 同目录 nsme_report.txt），计数从 JSON 读入
# NSME_RESOLVED/NSME_UNRESOLVED（缺省 0），供轮末 NSME-ROUND 行、MASTER SUMMARY NSME digest
# 与 Round 5+ 按 unresolved_symbols/gap 分类定点清除。
# 契约：--fail-on-unresolved 暂不启用（先观察分布）；nsme_report.py 无匹配行 exit 0、
# 输入路径不存在 exit 2、工具自身异常——均不判轮失败（SKIP/WARN 只进 master_v8.log，
# 不写 failures.txt、不碰退出码面、不中断整轮）。恒 return 0（与 real_client_gui_slot 同律）。
NSME_RESOLVED=0
NSME_UNRESOLVED=0
nsme_report_slot() {  # 归档后调用（real_client_gui_slot + cp 归档之后）；恒 return 0
  local __log="$RDIR/nexus-loader.log" __json="$RDIR/nsme_report.json" __txt="$RDIR/nsme_report.txt"
  local __rc=0 __counts=""
  NSME_RESOLVED=0
  NSME_UNRESOLVED=0
  if [ ! -f "$ROOT/scripts/nsme_report.py" ]; then
    echo "NSME-REPORT: SKIP(no-tool) scripts/nsme_report.py absent（不判失败）" | tee -a results/master_v8.log
    return 0
  fi
  if [ ! -f "$__log" ]; then
    echo "NSME-REPORT: SKIP(no-log) $__log absent（本轮无 loader 日志，不判失败）" | tee -a results/master_v8.log
    return 0
  fi
  # 观察模式：不加 --fail-on-unresolved（rc 仅可能 0=正常含无匹配行 / 2=路径或 JSON 写失败）
  python3 scripts/nsme_report.py "$__log" --json "$__json" > "$__txt" 2>&1 || __rc=$?
  if [ "$__rc" -ne 0 ]; then
    echo "   WARN NSME-REPORT: nsme_report.py rc=$__rc（观察模式不判失败；详见 $__txt）" | tee -a results/master_v8.log
    tail -5 "$__txt" 2>/dev/null | sed 's/^/     /' | tee -a results/master_v8.log
  fi
  # 计数一律从 JSON 读（缺省 0；JSON 缺失/损坏 → 0/0，不判失败）
  __counts=$(python3 -c '
import json, sys
try:
    d = json.load(open(sys.argv[1]))
    print(int(d.get("resolved", 0)), int(d.get("unresolved", 0)))
except Exception:
    print("0 0")
' "$__json" 2>/dev/null) || __counts=""
  [ -n "$__counts" ] || __counts="0 0"
  NSME_RESOLVED="${__counts%% *}"
  NSME_UNRESOLVED="${__counts##* }"
  echo "   NSME-REPORT: nsmeResolved=$NSME_RESOLVED nsmeUnresolved=$NSME_UNRESOLVED (json=$__json txt=$__txt)" | tee -a results/master_v8.log
  return 0
}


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
  CRASH_HIT=""
  i=0
  # V9.7 红线 3：while+sleep 轮询（Done / crash 标记 / 进程存活三面，2s 一拍，上限 300 拍）
  while [ "$i" -lt 300 ]; do
    if grep -qF "$LIT_SERVER_DONE" logs/round_${RND}_run.out logs/latest.log 2>/dev/null; then DONE=1; break; fi
    CRASH_HIT="$(server_crash_marker)" || true
    if [ -n "$CRASH_HIT" ]; then break; fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
    i=$((i + 1))
  done
  # V9.7 红线 3：crash 标记命中 → FATAL + 该轮 FAILED，继续下一轮（末尾汇总非零退出）
  if [ -n "$CRASH_HIT" ]; then
    server_crash_fail "Done wait" "$CRASH_HIT"
    tail -30 logs/round_${RND}_run.out | tee -a results/master_v8.log
    pkill -9 -f "server.jar" 2>/dev/null || true
    archive_plugins_slot "$RDIR"  # R6-13：早停轮归档 plugins/（进程已停）
    continue
  fi
  if [ "$DONE" != "1" ]; then
    echo "FATAL: server did not reach Done in 600s" | tee -a results/master_v8.log
    tail -30 logs/round_${RND}_run.out | tee -a results/master_v8.log
    pkill -9 -f "server.jar" 2>/dev/null || true
    echo "$RND no-done host=$HOST" >> results/failures.txt
    cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
    archive_plugins_slot "$RDIR"  # R6-13：早停轮归档 plugins/（进程已停；Bukkit 插件在 Done 前已 enable）
    continue
  fi
  echo "   server Done after ~$((i*2))s"

  # V9.2 红线 1：BASE-VERSION 必须精确等于宿主版本（禁止 4.5.13 之类误报蒙混过关）
  # R3-1：提取改契约前缀 + 参数展开字面剥离（与 acceptance_v8.sh 同构；
  # 旧 `grep -o 'BASE-VERSION: [^ ]*'` 是正则形态）
  BV_LINE=$(grep -hF -m1 "$LIT_BASE_VERSION_PREFIX" logs/round_${RND}_run.out 2>/dev/null | head -1)
  BV="${BV_LINE#*"$LIT_BASE_VERSION_PREFIX"}"
  BV="${BV%% *}"
  if [ "$BV" != "$HOST" ]; then
    echo "FATAL: BASE-VERSION mismatch: detected='${BV:-<absent>}' expected='$HOST'" | tee -a results/master_v8.log
    grep -hF "$LIT_BASE_VERSION_EVIDENCE" logs/round_${RND}_run.out 2>/dev/null | head -12 | tee -a results/master_v8.log
    echo "$RND base-version-mismatch detected=${BV:-absent} host=$HOST" >> results/failures.txt
    pkill -9 -f "server.jar" 2>/dev/null || true
    archive_plugins_slot "$RDIR"  # R6-13：早停轮归档 plugins/（Done 已达，插件数据已写出；进程已停）
    continue
  fi
  echo "   BASE-VERSION: $BV == host $HOST (PASS)"

  # V9.6 红线 1+3：F3 GUI 注入必须有行为级证据（无头 GUI 验证 JVM，真实 Mixin 织入）
  #   负面门禁先行（零容忍）：GUI 槽位输出出现 VerifyError / APPLICATION_ERROR，
  #   或 GUI 实例 crash-reports 非空 → neg_trip（立即 FAILED + 脚本级 exit 1）。
  #   正向断言（任一缺失 → 该 GUI 槽位 FAILED，记 failures；不再“没崩溃=通过”）：
  #     Env=CLIENT（既有保留）/ “F3 GUI: TitleScreen init() injected successfully”（既有保留）
  #     [NEXUS-GUI-PROOF]（V9.6 新增）/ “Mixin applied to”（V9.6 新增）
  GUI_DIR="$RDIR/gui"; mkdir -p "$GUI_DIR"; GUI_TAILED=0
  ( cd "$GUI_DIR" && timeout -k 30 180 "$JAVABIN" -Xmx512m -Dnexus.side=client \
      -cp "$ROOT/dist/nexus-loader-fat.jar" \
      nexus.load.ClientHarness --verify-gui > gui.out 2>&1 ); GUI_RC=$?
  # R3-1：负面标记改走 NEGATIVE_MARKERS 契约数组（旧两行逐字面量 grep -q）
  GUI_NEG_HIT=""
  for NEG in "${NEGATIVE_MARKERS[@]}"; do
    grep -qF "$NEG" "$GUI_DIR/gui.out" 2>/dev/null && { GUI_NEG_HIT="$NEG"; break; }
  done
  if [ -n "$GUI_NEG_HIT" ]; then
    neg_trip "round $RND GUI slot: VerifyError/APPLICATION_ERROR in gui.out (client crashed)"
  fi
  CRN=$(crash_reports_nonempty "$GUI_DIR/crash-reports" 2>/dev/null) \
      && neg_trip "round $RND GUI slot: crash-reports non-empty ($CRN files)" || true
  if [ "$GUI_RC" = "124" ]; then
    echo "   FAIL F3-GUI: harness timed out after 180s" | tee -a results/master_v8.log
    echo "$RND gui-harness-timeout host=$HOST" >> results/failures.txt
  elif [ "$GUI_RC" != "0" ]; then
    echo "   FAIL F3-GUI: harness exit code $GUI_RC" | tee -a results/master_v8.log
    echo "$RND gui-harness-rc=$GUI_RC host=$HOST" >> results/failures.txt
  fi
  GUI_MARKERS_OK=1
  # R3-1：4 标记改走 GUI_PROOF_MARKERS 契约数组（顺序/值与旧内联一致）
  for MARKER in "${GUI_PROOF_MARKERS[@]}"; do
    if grep -qF "$MARKER" "$GUI_DIR/gui.out" 2>/dev/null; then
      echo "   F3-GUI evidence: $MARKER" | tee -a results/master_v8.log
    else
      gui_marker_fail "$MARKER"
      GUI_MARKERS_OK=0
    fi
  done
  [ "$GUI_MARKERS_OK" = "1" ] \
      && echo "   F3-GUI: all behavior evidence PASS (Env=CLIENT + proof + mixin)" | tee -a results/master_v8.log \
      || true


  # R7-3: harness 自毁早停（R6-13/R01/R02 形态固化，round7_dispatch_plan §1）。
  # premain 兜底吞栈 → 宿主健康（Done/BASE-VERSION/F3-GUI 全 PASS）但 kernel boot
  # 后半段未执行：nexus-probes 线程从未产出 → NEXUS-MOD 逐槽 verdict=0 行 +
  # NEXUS-ROUND-SUMMARY 永不出现 → 旧逻辑等满 900s 且 F8/RCON/双端全白跑
  # （R03-R16 每轮 ~20min 纯烧算力）。两个触发器，语义保守——SUMMARY 出现即
  # 下方首判 break；NEXUS-MOD>0 即不早停；正常路径零影响：
  #   T1: run.out 出现 premain 兜底栈特征 且 NEXUS-MOD=0（立即触发，不等 300s）
  #   T2: NEXUS-MOD 行数=0 且已等待 >300s（无 premain 栈的静默自灭兜底）
  SUMMARY=0
  WIPEOUT=0
  PREMAIN_HIT=0
  CRASH_HIT=""
  j=0
  # V9.7 红线 3：while+sleep 轮询（SUMMARY / crash 标记 / 自毁采样 / 进程存活四面，2s 一拍，上限 450 拍）
  while [ "$j" -lt 450 ]; do
    if grep -qF "$LIT_ROUND_SUMMARY" nexus-loader.log 2>/dev/null; then SUMMARY=1; break; fi
    CRASH_HIT="$(server_crash_marker)" || true
    if [ -n "$CRASH_HIT" ]; then break; fi
    # 自毁判定采样：前 3 拍逐拍（premain 栈 JVM 启动即已落 run.out）+ 之后每 15 拍（~30s）
    if [ $(( j % 15 )) -eq 0 ] || [ "$j" -le 3 ]; then
      NEXUSMOD_LINES=$(grep -hcF "$LIT_NEXUS_MOD" nexus-loader.log logs/round_${RND}_run.out 2>/dev/null | awk '{s+=$1} END {print s+0}')
      if [ "${NEXUSMOD_LINES:-0}" -eq 0 ]; then
        if grep -qF "$LIT_PREMAIN_FAILED" logs/round_${RND}_run.out 2>/dev/null; then PREMAIN_HIT=1; WIPEOUT=1; break; fi
        if [ $(( j * 2 )) -gt 300 ]; then WIPEOUT=1; break; fi
      fi
    fi
    if ! kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null; then break; fi
    sleep 2
    j=$((j + 1))
  done
  echo "   probes summary: $SUMMARY (waited ~$((j*2))s)"

  # V9.7 红线 3：探测期 crash 标记命中 → FATAL + 该轮 FAILED，继续下一轮
  # （优先于 WIPEOUT 判定：宿主级崩溃证据比"探测链未启动"更具体）
  if [ -n "$CRASH_HIT" ]; then
    server_crash_fail "probes wait" "$CRASH_HIT"
    pkill -9 -f "server.jar" 2>/dev/null || true
    archive_plugins_slot "$RDIR"  # R6-13：早停轮归档 plugins/（进程已停）
    continue
  fi

  # HARNESS-WIPEOUT 失败处理：F8/RCON/双端段在自灭下无意义 → 跳过（continue），
  # 证据归档 + 双层 failures.txt（轮级含根因摘要行 + 全局计数行供末尾退出码判定）。
  # 连续 2 轮自毁（上一自毁轮号 == 本轮-1）→ 整个主控 abort（止损剩余轮次）。
  if [ "$WIPEOUT" = "1" ]; then
    WAITED_S=$(( j * 2 ))
    ROOT_CAUSE="kernel boot chain aborted before nexus-probes thread (NEXUS-MOD lines=0, NEXUS-ROUND-SUMMARY absent after ${WAITED_S}s)"
    if [ "$PREMAIN_HIT" = "1" ]; then
      PREMAIN_LINE=$(grep -hF -m1 "$LIT_PREMAIN_FAILED" logs/round_${RND}_run.out 2>/dev/null || true)
      CAUSED_BY=$(grep -A2 -m1 -F "$LIT_PREMAIN_FAILED" logs/round_${RND}_run.out 2>/dev/null | grep -m1 -F 'Caused by:' || true)
      ROOT_CAUSE="agent premain failed, host JVM survived without Nexus protection: ${PREMAIN_LINE:-<line uncaught>} | ${CAUSED_BY:-<no Caused-by>}"
    fi
    echo "HARNESS-WIPEOUT: round $RND self-destruct (probes summary=0 + NEXUS-MOD lines=0, waited ~${WAITED_S}s, premain_failed=$PREMAIN_HIT) — skip F8/RCON/dual-end" | tee -a results/master_v8.log
    pkill -9 -f "server.jar" 2>/dev/null || true
    { echo "$RND HARNESS-WIPEOUT host=$HOST waited=${WAITED_S}s nexusmod_lines=0 summary=0 premain_failed=$PREMAIN_HIT"
      echo "root-cause: $ROOT_CAUSE"
      echo "hint: 查 nexus-boot-failed.txt（R7-6 落点）/ 白名单闭包门禁（R6-13 形态：bootstrap 白名单缺 nexus/core/Ecosystem → NCDFE；R7-2 闭包自检）"
    } > "$RDIR/failures.txt"
    cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
    cp nexus-loader.log "$RDIR/nexus-loader.log" 2>/dev/null || true
    cp server/logs/latest.log "$RDIR/latest.log" 2>/dev/null || true
    archive_plugins_slot "$RDIR"  # R6-13：早停轮归档 plugins/（continue 与 exit 6 两路均覆盖）
    echo "$RND harness-wipeout host=$HOST premain_failed=$PREMAIN_HIT" >> results/failures.txt
    if [ "$LAST_WIPEOUT_ROUND" -eq $(( ROUND - 1 )) ]; then
      echo "FATAL: HARNESS-WIPEOUT 2 consecutive rounds ($(( ROUND - 1 )) + $RND) — master aborted（R6-13 自灭形态；放行则剩余轮次 ~20min/轮 白烧）" | tee -a results/master_v8.log
      echo "   hint: 查 nexus-boot-failed.txt / 白名单闭包门禁（nexus/core/Ecosystem 类闭包，R7-2）" | tee -a results/master_v8.log
      echo "$RND wipeout-consecutive-2 master-aborted" >> results/failures.txt
      exit 6
    fi
    LAST_WIPEOUT_ROUND=$ROUND
    continue
  fi

  echo "-- [6/8] F8 网络验证（服务端存活，真实 socket）"
  # a) 真实 MC 协议 status + ping + login 探测
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --status 127.0.0.1 25565 765 login > "$RDIR/net/status-direct.log" 2>&1 || true
  # 真实协议号（从 status JSON 提取；R3-1：startswith 前缀改契约字面量）
  HOST_PROTO=$(python3 -c "
import json,re
try:
    line=[l for l in open('$RDIR/net/status-direct.log') if l.startswith('$LIT_NET_STATUS_JSON')][0]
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
  # V9.7 红线 3：网关就绪改 while+sleep 轮询到 GATEWAY_RUNNING 完成标记（原裸 sleep 3：
  # 网关绑定慢于 3s 时 status-via-gateway 证据缺失 → 假 FAILED）；上限 30s + 3s 稳态窗口。
  # 完成标记字面量锚点 HeadlessClient.java:253（gate_literals.sh 非本代理名下，暂内联）。
  GW_READY=0
  GW_TICK=0
  while [ "$GW_TICK" -lt 30 ]; do
    if grep -qF "GATEWAY_RUNNING" "$RDIR/net/gateway-process.log" 2>/dev/null; then GW_READY=1; break; fi
    kill -0 "$(cat "$RDIR/net/gateway.pid" 2>/dev/null)" 2>/dev/null || break
    sleep 1
    GW_TICK=$((GW_TICK + 1))
  done
  echo "   gateway ready=$GW_READY (waited ${GW_TICK}s for GATEWAY_RUNNING)"
  sleep 3
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --status 127.0.0.1 25564 "$GW_CLIENT_PROTO" > "$RDIR/net/status-via-gateway.log" 2>&1 || true
  # d) v6 F8：旧协议客户端经网关完成 Login 阶段全量翻译（Set Compression + Login Success 格式转换）
  "$JAVABIN" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.net.HeadlessClient \
      --login 127.0.0.1 25564 "$GW_CLIENT_PROTO" NexusHeadless > "$RDIR/net/login-via-gateway.log" 2>&1 || true
  grep -hF -m2 "$LIT_NET_LOGIN_EVIDENCE" "$RDIR/net/login-via-gateway.log" || echo "LOGIN_EVIDENCE=absent"
  pkill -f "gateway-run" 2>/dev/null || true
  echo "   cross-version gateway evidence: proto $GW_CLIENT_PROTO -> $HOST_PROTO"
  # R3-1：展示面 grep 改 -e 多模式固定字符串（旧 BRE 交替 "A\|B\|C"）
  grep -hF -e "$LIT_NET_STATUS_JSON" -e "$LIT_NET_EVIDENCE" -e "$LIT_NET_NEXUS_HANDSHAKE" "$RDIR/net/"*.log | head -6 || true

  # V9.6 收紧（历史宽松分支）：网络证据原先只打印不判定（命令 || true +
  # “|| echo absent” 兜底），现改为硬断言——四类证据任一缺失即记 FAILED。
  grep -qF "$LIT_NET_STATUS_JSON" "$RDIR/net/status-direct.log" 2>/dev/null \
    || { echo "   FAIL net: STATUS_JSON absent in status-direct.log" | tee -a results/master_v8.log
         echo "$RND net-status-direct-evidence-missing host=$HOST" >> results/failures.txt; }
  grep -qF "$LIT_NET_NEXUS_HANDSHAKE" "$RDIR/net/nexus-handshake.log" 2>/dev/null \
    || { echo "   FAIL net: NEXUS_HANDSHAKE absent in nexus-handshake.log" | tee -a results/master_v8.log
         echo "$RND net-nexus-handshake-evidence-missing host=$HOST" >> results/failures.txt; }
  grep -qF "$LIT_NET_STATUS_JSON" "$RDIR/net/status-via-gateway.log" 2>/dev/null \
    || { echo "   FAIL net: STATUS_JSON absent in status-via-gateway.log" | tee -a results/master_v8.log
         echo "$RND net-gateway-status-evidence-missing host=$HOST" >> results/failures.txt; }
  grep -qF "$LIT_NET_LOGIN_EVIDENCE" "$RDIR/net/login-via-gateway.log" 2>/dev/null \
    || { echo "   FAIL net: LOGIN_EVIDENCE absent in login-via-gateway.log" | tee -a results/master_v8.log
         echo "$RND net-login-evidence-missing host=$HOST" >> results/failures.txt; }
  # V9.6 红线 3：网络子进程产物负面门禁（立即 exit 1）
  # R3-1：旧 grep -qRE 交替改 NEGATIVE_MARKERS 逐字面量 -qRF
  NET_NEG_HIT=""
  for NEG in "${NEGATIVE_MARKERS[@]}"; do
    grep -qRF "$NEG" "$RDIR/net" 2>/dev/null && { NET_NEG_HIT="$NEG"; break; }
  done
  if [ -n "$NET_NEG_HIT" ]; then
    neg_trip "round $RND net slots: VerifyError/APPLICATION_ERROR in net artifacts"
  fi

  echo "-- [7/8] RCON 真实功能验收"
  sleep 3
  # R5-8（R4-13 REQUEST ①）：改 bash 数组形态，"nexus diag" 必须单条 RCON 下发。
  # 原字符串 $CMDS 未引号展开会拆成 "nexus"+"diag" 两条独立命令（"diag" 单发必为
  # Unknown command，results_v8_0/round_16/rcon.log 已实证），菜单 diag 验收从未
  # 真正走过目标路径。rcon_client.py 按 argv 逐条发送，数组元素即单条命令。
  # V9.7 R4：功能探针命令升级——裸命令（chunky/luckperms）常返回空（无子命令时
  # 多数插件静默），补齐子命令形态（version/info/help）使 FUNCTIONAL 行为级证据
  # （RCON 分发响应非空，SA-4.9 verify_round 收紧面）可真实达成。
  CMDS=(list nexus-verify "nexus diag" chunky "chunky version" luckperms "lp info" serverredirect "serverredirect version")
  # V9.6 收紧（历史宽松分支）：RCON 会话失败原先仅 echo 不计失败，现记 FAILED
  # （单条命令“未知命令”文案仍由 verify_round.py 的 cmd_ok 逻辑逐模组判定）
  RCON_RC=0
  python3 scripts/rcon_client.py 127.0.0.1 $RCON_PORT "$RCON_PASS" "${CMDS[@]}" > "$RDIR/rcon.log" 2>&1 || RCON_RC=$?
  # R8-8（SA-8.8，落地 SA-7.14 REQUEST #1）：消费 rcon_client 末行会话汇总
  # "RCON-SUMMARY sent=N received=M"（rcon_client.py finally 块恒打印：rc=0 全响应 /
  # rc=1 会话不完整 / rc=2 认证失败 sent=0 received=0；仅进程被杀或 python 自身崩溃时缺席）。
  # 取最后一处匹配（与 verify_round._rcon_session 同口径）；received<sent → 记
  # rcon-session-incomplete（verify_round 同轮输出 "RCON-SESSION incomplete: …" 信息行，两面闭环）。
  # rc!=0 的 rcon-session-failed 记账保持不变——两者可同时出现：received<sent 必然 rc=1，
  # 而 sent=0 的连接/认证失败（received==sent）只有前者；每行各记一个失败事实。
  RCON_SUMMARY_LINE="$(grep '^RCON-SUMMARY ' "$RDIR/rcon.log" 2>/dev/null | tail -1 || true)"
  RCON_SENT="" RCON_RECV=""
  if [[ "$RCON_SUMMARY_LINE" =~ ^RCON-SUMMARY[[:space:]]+sent=([0-9]+)[[:space:]]+received=([0-9]+) ]]; then
    RCON_SENT="${BASH_REMATCH[1]}" RCON_RECV="${BASH_REMATCH[2]}"
  fi
  if [ "$RCON_RC" -ne 0 ]; then
    echo "   FAIL RCON: session failed (rc=$RCON_RC ${RCON_SUMMARY_LINE:-RCON-SUMMARY absent}; see rcon.log)" | tee -a results/master_v8.log
    echo "$RND rcon-session-failed host=$HOST" >> results/failures.txt
  fi
  if [ -n "$RCON_SENT" ] && [ "$RCON_RECV" -lt "$RCON_SENT" ]; then
    echo "   FAIL RCON: session incomplete (received<sent: sent=$RCON_SENT received=$RCON_RECV; verify_round marks this round RCON-SESSION incomplete)" | tee -a results/master_v8.log
    echo "$RND rcon-session-incomplete sent=$RCON_SENT received=$RCON_RECV host=$HOST" >> results/failures.txt
  fi
  # R8-8：rcon.log 头 8 行 + 末行（RCON-SUMMARY）一并 tee 进 master_v8.log（旧实现 head -8 只打
  # 终端、且看不到末行汇总——会话截断对主控日志不可见）。>9 行时中段以省略行提示；≤8 行时末行
  # 已含于 head 不重复（tail -n +9 为空）。5 空格缩进与 tail 子转储同款，避开 chaos_monitor
  # 的行首锚定正则。行数用 grep -c ''（含末行无换行形态；wc -l 会少计 1）。
  RCON_LINES=$(( $(grep -c '' "$RDIR/rcon.log" 2>/dev/null) + 0 ))
  { head -8 "$RDIR/rcon.log" 2>/dev/null
    if [ "$RCON_LINES" -gt 9 ]; then
      echo "   ... ($((RCON_LINES - 9)) more lines; full: $RDIR/rcon.log)"
    fi
    tail -n +9 "$RDIR/rcon.log" 2>/dev/null | tail -n 1
  } | sed 's/^/     /' | tee -a results/master_v8.log

  echo "-- [8/8] 优雅停止 + F7 双端 harness + 归档"
  pkill -f "server.jar" 2>/dev/null || true
  i=0
  # V9.7 红线 3：while+sleep 轮询等待优雅退出（2s 一拍，上限 30 拍=60s）+ 崩溃标记监测
  while [ "$i" -lt 30 ]; do
    kill -0 "$(cat server/.pid 2>/dev/null)" 2>/dev/null || break
    CRASH_HIT="$(server_crash_marker)" || true
    if [ -n "$CRASH_HIT" ]; then
      # 停止期崩溃：记 FAILED 后照常归档（证据保留），不中断本轮收尾
      server_crash_fail "graceful stop" "$CRASH_HIT"
      break
    fi
    sleep 2
    i=$((i + 1))
  done
  pkill -9 -f "server.jar" 2>/dev/null || true

  # V9.6 红线 3：服务端实例 crash-reports 非空即 FAILED（立即 exit 1）
  CRN=$(crash_reports_nonempty server/crash-reports 2>/dev/null) \
      && neg_trip "round $RND server instance: crash-reports non-empty ($CRN files)" || true

  # 双端：同一 jar 在客户端环境执行 client 入口（真实 client.jar 类路径）
  # 显式枚举 classpath jar（引号内 glob 不展开——Round 1 真实案例：gson NCDFE）
  HARNESS_CP="$ROOT/dist/nexus-loader.jar"
  for j in "$ROOT"/dist/lib/*.jar; do HARNESS_CP="$HARNESS_CP:$j"; done
  ( cd "$RDIR/client" && "$JAVABIN" -Dnexus.side=client -Dnexus.home="$ROOT" -cp "$HARNESS_CP" \
      nexus.load.ClientHarness "$ROOT/dist/fixtures/fixture-sideclient.jar" \
      "$ROOT/versions/1.20.4/client-1.20.4.jar" > harness-sideclient.out 2>&1 ) || true
  # V9.6 红线 3：客户端槽位负面门禁（立即 exit 1；旧实现仅轮末计数）
  # R3-1：旧 grep -qE 交替改 NEGATIVE_MARKERS 逐字面量 grep -qF
  for NEG in "${NEGATIVE_MARKERS[@]}"; do
    grep -qF "$NEG" "$RDIR/client/harness-sideclient.out" 2>/dev/null \
        && neg_trip "round $RND client slot fixture-sideclient: VerifyError/APPLICATION_ERROR in harness-sideclient.out"
  done
  QSL_JAR=$(ls "$ROOT/data/components/" | grep -E "^qfapi" | sed -n '1p')
  if [ -n "$QSL_JAR" ]; then
    ( cd "$RDIR/client" && "$JAVABIN" -Dnexus.side=client -Dnexus.home="$ROOT" -cp "$HARNESS_CP" \
        nexus.load.ClientHarness "$ROOT/data/components/$QSL_JAR" \
        "$ROOT/versions/1.20.4/client-1.20.4.jar" > harness-qsl-real.out 2>&1 ) || true
    # R3-1：旧 grep -qE 交替改 NEGATIVE_MARKERS 逐字面量 grep -qF
    for NEG in "${NEGATIVE_MARKERS[@]}"; do
      grep -qF "$NEG" "$RDIR/client/harness-qsl-real.out" 2>/dev/null \
          && neg_trip "round $RND client slot $QSL_JAR: VerifyError/APPLICATION_ERROR in harness-qsl-real.out"
    done
  fi
  # V9.6 红线 3：客户端实例 crash-reports 非空即 FAILED（立即 exit 1）
  CRN=$(crash_reports_nonempty "$RDIR/client/crash-reports" 2>/dev/null) \
      && neg_trip "round $RND client slots: crash-reports non-empty ($CRN files)" || true

  # V9.7（SA-2.4）：真实客户端 GUI 验证——每轮一次（非每宿主），轮末归档前执行；
  # classpath.txt 缺失 → SKIP(assets)；rc!=0 → 记 FAILED 并继续（不中断整轮）。
  real_client_gui_slot

  cp server/logs/latest.log "$RDIR/latest.log" 2>/dev/null || cp logs/round_${RND}_run.out "$RDIR/latest.log"
  cp logs/round_${RND}_run.out "$RDIR/run.out" 2>/dev/null || true
  cp nexus-loader.log "$RDIR/nexus-loader.log" 2>/dev/null || true
  cp nexus-report.json "$RDIR/nexus-report.json" 2>/dev/null || true
  cp "data/round_v4_${RND}.json" "$RDIR/slots.json" 2>/dev/null || true
  cp "data/round_v4_${RND}_manifest.csv" "$RDIR/manifest.csv" 2>/dev/null || true
  # R5-10（SA-5.10）：-p 保留 mtime——server.properties/eula.txt 是 JVM 启动前落盘的
  # 启动锚点文件（verify_round.py ANCHOR_FILES 取最早 mtime），(c) 类数据文件证据以
  # "mtime ≥ 锚点"区分运行期写出与预置/旧轮文件。旧版无 -p → 归档副本 mtime=归档时刻
  # （晚于全部运行期写出，R16 实测 08:24:42 vs H2 08:24:13）→ 跨轮复核 (c) 恒不成立。
  cp -p server/server.properties "$RDIR/" 2>/dev/null || true
  cp -p server/eula.txt "$RDIR/" 2>/dev/null || true
  echo "host=$HOST proto=$HOST_PROTO" > "$RDIR/host.txt"

  # R5-10（SA-5.10 / SA-4.9 REQUEST #3）：plugins/<id>/ 数据文件归档（非 jar，-p 保留 mtime；
  # >50MB 退化清单 + 前 10 文件）——R6-13 抽为 archive_plugins_slot，实现与根因注释见函数定义处；
  # 早停路径（no-done / crash / WIPEOUT / neg_trip 等）在 continue/exit 前同款调用。
  archive_plugins_slot "$RDIR"

  # R4-12（SA-4.12）：NSME 报告门禁——归档后对本轮 nexus-loader.log 出 nsme_report.json
  # （--fail-on-unresolved 暂不启用，先观察分布）；计数进轮末 NSME-ROUND 行与 MASTER SUMMARY。
  nsme_report_slot

  # V9.5→V9.6 红线 3：轮末三重复核——VerifyError 复扫（覆盖客户端/网络/GUI 子进程
  # 产物）升级为负面门禁（立即 exit 1；旧实现仅记 failures 后继续）；服务端
  # nexus-loader.log/run.out 中的 per-mod FAILED_DIAGNOSED 诊断串属 verify_round
  # 计数面，不在门禁 grep 面（与槽位级崩溃区分）。
  # R3-1：旧 grep -qRE 交替改 NEGATIVE_MARKERS 逐字面量 -qRF
  ROUND_NEG_HIT=""
  for NEG in "${NEGATIVE_MARKERS[@]}"; do
    grep -qRF "$NEG" "$RDIR/net" "$RDIR/client" "$RDIR/gui" 2>/dev/null \
        && { ROUND_NEG_HIT="$NEG"; break; }
  done
  if [ -n "$ROUND_NEG_HIT" ]; then
    neg_trip "round $RND: VerifyError/APPLICATION_ERROR in round artifacts (net/client/gui)"
  fi
  if [ "$SUMMARY" != "1" ]; then
    echo "FATAL: NEXUS-ROUND-SUMMARY missing in round $RND (probes never completed)" | tee -a results/master_v8.log
    echo "$RND no-round-summary host=$HOST" >> results/failures.txt
  fi
  VR_RC=0
  python3 scripts/verify_round.py "$ROUND" > "$RDIR/verify.txt" 2>&1 || VR_RC=$?
  if [ "$VR_RC" -ge 2 ]; then
    echo "FATAL: verify_round script failed for round $RND (exit $VR_RC)" | tee -a results/master_v8.log
    echo "$RND verify-round-failed host=$HOST" >> results/failures.txt
    tail -5 "$RDIR/verify.txt" | tee -a results/master_v8.log
  else
    tee -a results/master_v8.log < "$RDIR/verify.txt"
  fi
  echo "===== ROUND $RND FINISHED (host=$HOST proto=$HOST_PROTO) =====" | tee -a results/master_v8.log
  # R4-12（SA-4.12）：轮汇总追加 NSME 计数（独立行——FINISHED 行本身是
  # scripts/chaos_monitor.py RE_ROUND_FIN 锚定契约，格式不可改）
  echo "NSME-ROUND $RND: nsmeResolved=$NSME_RESOLVED nsmeUnresolved=$NSME_UNRESOLVED (json=$RDIR/nsme_report.json)" | tee -a results/master_v8.log
done

echo ""
echo "===== MASTER SUMMARY v4 (16x64) ====="
python3 - <<'PY'
import csv, json, os
rows = list(csv.DictReader(open(os.path.join(os.getcwd(), "results", "summary.csv"))))
by = {}
for r in rows:
    by.setdefault(r["round"], []).append(r)
total_f = total_l = total_x = 0
nsme_by = {}
for k in sorted(by):
    f = sum(1 for r in by[k] if r["status"] in ("FUNCTIONAL", "SANDBOXED"))
    l = sum(1 for r in by[k] if r["status"] in ("FUNCTIONAL", "LOADED"))
    x = sum(1 for r in by[k] if r["status"] == "FAILED")
    total_f += f; total_l += l; total_x += x
    print("round %2s: FUNCTIONAL %2d / LOADED %2d / FAILED %2d / TOTAL %d"
          % (k, f, l, x, len(by[k])))
    # R4-12（SA-4.12）：NSME 计数从 results/round_<N>/nsme_report.json 读（缺省 0）
    nr = nu = 0
    try:
        with open(os.path.join(os.getcwd(), "results", "round_%d" % int(k),
                               "nsme_report.json")) as fh:
            d = json.load(fh)
        nr, nu = int(d.get("resolved", 0)), int(d.get("unresolved", 0))
    except Exception:
        nr = nu = 0
    nsme_by[k] = (nr, nu)
print("TOTAL: FUNCTIONAL %d / LOADED %d / FAILED %d / ROWS %d" % (total_f, total_l, total_x, len(rows)))
# R4-12（SA-4.12）：NSME 每轮计数 digest（独立行；上方 round/TOTAL 行是
# scripts/chaos_monitor.py RE_MS_ROUND/RE_MS_TOTAL 锚定契约，格式不可改）
for k in sorted(nsme_by):
    print("NSME round %2s: nsmeResolved=%d nsmeUnresolved=%d"
          % (k, nsme_by[k][0], nsme_by[k][1]))
print("NSME TOTAL: nsmeResolved=%d nsmeUnresolved=%d rounds=%d"
      % (sum(v[0] for v in nsme_by.values()), sum(v[1] for v in nsme_by.values()), len(nsme_by)))
PY
[ -f results/failures.txt ] && { echo "FAILURES:"; cat results/failures.txt; }
# V9.6 红线 3：运行结束摘要新增负面门禁行（触发路径在 neg_trip 内以
# “NEGATIVE-GATE: TRIPPED (<原因>)” 提前 exit 1，此处只可能为 OK）
if [ "$NEG_GATE_TRIPPED" = "0" ]; then
  echo "$LIT_NEGATIVE_GATE_OK" | tee -a results/master_v8.log
else
  echo "${LIT_NEGATIVE_GATE_TRIPPED_PREFIX} (see FATAL ${LIT_NEGATIVE_GATE_FATAL} above)" | tee -a results/master_v8.log
fi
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
