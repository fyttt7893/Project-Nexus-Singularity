#!/usr/bin/env bash
# modpack_test_runner.sh v10.2 — 极限整合包测试 Runner（分卷 7z / 已解包 mods / 槽位验证）。
#
# v10.2 变更（Round 4，SA-4.16）—— 单包冒烟可用性（纯提示，0 行为变更）：
#   * 清单为空且未指定 --mods-dir 时（本仓语料在 modpacks/ 而非 upload/ 分卷），错误路径在
#     DEGRADED 通知后枚举 modpacks/<slug>/mods（mods/*.jar ≥1 的包）并打印可直接复制的
#     单包冒烟命令（--dry-run --limit 1 --mods-dir modpacks/<slug>/mods）；退出码 2 与既有
#     输出/语义不变（dry-run 仍 0 JVM、round_*.json/MODPACK-SUMMARY 契约不动）。
#   * 冒烟验证（Round 4）：--preflight 1.21.1 → PREFLIGHT-PASS items=6 missing=0；
#     --dry-run --limit 1 --mods-dir modpacks/fabulously-optimized/mods → exit 0，
#     results/modpack/round_1.json（verdict=PASS slots=[SLOT-0001] mode=dry-run）结构合法
#     + MODPACK-SUMMARY rounds=1 round_failed=0；-j 2 --limit 3 → 2 轮 per-round JSON 均合法。
# v10.1 变更（Round 2，SA-2.13）—— 资产预检（--preflight）+ 真跑前置自动预检：
#   * --preflight：只读资产检查（0 进程 / 0 JVM / 不加锁、不建时间戳目录、不清理 round_*.json），
#     逐项打印 OK/MISSING 清单 + 末行 PREFLIGHT-PASS / PREFLIGHT-FAIL（missing=N），exit 0/2。
#     检查项：[1] modpacks/manifest.json；[2] 各整合包资产（status=downloaded 的包逐项检查
#     modpacks/<slug>/mods/*.jar 或 manifest file 字段所指包文件 .mrpack 等；
#     unavailable-on-modrinth 仅计数不参与判据）；[3] versions/<host>/server-<host>.jar
#     （host = 位置参数，缺省 1.20.1）；[4] dist/nexus-loader.jar。
#   * 真跑模式（非 dry-run 主流程与 --legacy-fetch）启动前自动调用同一预检：任一资产 MISSING
#     → exit 2 并打印重建命令（python3 scripts/fetch_modpack.py ... /
#     scripts/fetch_deps_and_assets.sh --only host,mods）——fail-closed，防语料/宿主被
#     环境清除后盲跑；dry-run 不预检（0 JVM 占位、rc 恒 0 语义不变）。自动预检位于单实例锁内、
#     round_*.json 清理之前（预检失败不破坏上一轮结果）。
# v10.0 变更（Round 1，SA-1.14 runner 加固）—— per-round 结构化结果 + 轮询锁死 + 单实例锁：
#   * per-round JSON：每轮结束写 results/modpack/round_<N>.json（round/verdict=PASS|FAILED/
#     functional/failed/elapsed_s/mode/slots/stamp_dir）——真实模式 1 轮 = 1 个并发批次
#     （launch_batch），dry-run 1 轮 = 1 个选中 wave，--legacy-fetch 1 轮 = 1 个整合包 boot。
#     每次运行重写全套（单实例锁内清理上一轮 round_*.json，幂等）。
#   * MODPACK-SUMMARY 行：全部轮次结束后打印（并落在 STAMPDIR/summary.txt 末行）——
#     rounds/round_failed/functional/failed/elapsed 计数；任一轮 verdict=FAILED → 非零退出
#     （真实模式 exit 1；dry-run 占位 .rc 恒 0 → 恒 PASS、rc=0 语义不变；--depscan-strict
#     exit 3 优先级不变；--legacy-fetch round_failed>0 亦 exit 1）。
#   * 红线 3（后台轮询锁死）：--legacy-fetch 服务端 Popen 后必须 while+sleep(3s) 轮询至
#     "Done (" / NEXUS-ROUND-SUMMARY / crash 标记（"Exception in thread \"main\"" / LinkageError）
#     / 进程退出 之一（带 deadline），禁止 nohup 后直接返回；本轮补 crash 标记提前终止
#     （原仅 proc.poll()+Done+SUMMARY）。真实模式并发批次后台子壳全部 wait 收割 +
#     jobs -p 自检 0 残留。
#   * 单实例锁：flock results/modpack.lock（原 /tmp/nexus_modpack/runner.lock → 仓库级锁，
#     覆盖 --legacy-fetch 与主流程；--clean 在锁前退出不受影响）。
#   * 入口顺序加固：先 cd 仓库根再加锁/建时间戳目录（修复旧版 --out 相对路径时 STAMPDIR
#     创建目录与写入目录不一致的隐患）。
#   * 参数与既有行为全兼容（--dry-run/--mods-dir/--limit/--wave/-j/--depscan*/--verify-cmd/
#     --slot-timeout/--clean/--legacy-fetch/--keep* 语义均不变）。
# v9.9 变更（R5-12，SA-5.12）—— R4-6 REQUESTS 消账（预期 FAILED 语义 + strict 门禁）：
#   * 预期 FAILED 类别语义完善（REQUESTS#1）：depscan.json 的 B/F 清单（「预期FAILED:
#     缺依赖」）在真跑结果中逐槽标注——per-slot 回显/失败明细加 [预期FAILED:缺依赖]
#     标记；[NO-ENTRYPOINT]（RECOGNIZED_ISOLATED 的 "no entrypoint in metadata"
#     输出）单列，勿与缺依赖混淆；两者均不计入 needs_fix 口径，summary failed 行
#     拆分 expected/no_entrypoint/needs_fix（退出码语义不变：真跑失败槽位仍 exit 1）。
#   * --depscan-strict（REQUESTS#5，opt-in）：--depscan 后 B(missing_deps)+
#     F(beta_class_refs) 非空 → exit 3 严格门禁（fail-closed：strict 而无 depscan
#     数据亦 exit 3）；默认关闭，恒不改既有退出码；优先级高于真跑失败 exit 1。
#   * depscan.py（R5-12 同轮）新增 F2 跨文件可达性 + 组包建议（连通分量），报告
#     见 STAMPDIR/depscan.txt F2 段；summary 两行计数行格式不变。
# v9.8 变更（R4-6，SA-4.6）—— depscan 落地 + 清单盲区修复（R3-14 REQUESTS 落地）：
#   * --depscan（REQUESTS#1）：清单落盘后、plan_slots 前自动跑 scripts/depscan.py
#     （查找顺序：仓库 scripts/ → tools/ → /tmp/depscan.py）——依赖三清单（重复 modid /
#     依赖缺失/版本冲突）+ beta 服 Mod 类引用闭环 → STAMPDIR/depscan.txt + depscan.json；
#     缺失依赖标注「预期 FAILED：缺依赖」（沙箱单槽位真跑预期结果，非崩溃语义）；
#     纯静态前置分析，恒不改变既有退出码（执行失败仅告警）；summary 注入两行计数。
#   * expand_nested_packs 盲区修复（REQUESTS#2）：内层清点从 /mods/*.jar 扩到
#     /mods/*.(jar|zip)（b174 有 14 件 zip 格式服 Mod）+ 递归收 plugins/*.jar（6 件
#     Bukkit 插件）；server-core（org/bukkit/ 且 >5000 条目的 jar，如 174Bukkit.jar）
#     显式排除不占槽位（内嵌 mod_* 仅作类基线）；mods/ 加载 shim（如
#     Bukkit_1060_OverrideAPI）保持占位。幂等：重复运行输出到新时间戳目录，
#     同目录重跑 extractall 覆盖语义不变。
# v9.7 变更（R3-4，SA-3.4）—— gate_literals 接入 + 真并发 + F7 客户端模板（R2-13 REQUESTS 落地）：
#   * gate_literals 接入（REQUESTS#1）：失败归纳字面量由内置 grep -F 改为
#     source scripts/gate_literals.sh（SA-2.11 单一来源）——采用零容忍负面标记
#     NEGATIVE_MARKERS=("$LIT_VERIFY_ERROR" "$LIT_APPLICATION_ERROR")；契约文件缺失/无效
#     → 回退内置 VerifyError/APPLICATION_ERROR/Exception。
#   * 真实模式并发（REQUESTS#2）：-j N（默认 1）真并发——选中槽位清单按 N 分块，一块 =
#     后台子壳 ( run_slot ) & 任务表（pid→SLOT-ID）+ wait 全量收割；输出 per-slot 重定向
#     （.out/.rc/.cmd/.wd 独立文件 = 线程安全，.rc 即计数临时文件），跑后按编号顺序
#     per-slot rc 合并回显；--limit/--wave 与并发正交（选择 vs 分块）。
#   * F7 客户端模板（REQUESTS#3）：「验证入口」注释补完整示例——JVM 参数逐字提取自
#     scripts/dual_end_test_runner.sh（[2] 客户端 per-mod / [2b] GUI 段形态），不臆造参数。
#   * 进程清理断言：timeout 组杀 + wait 收割后 ps 计数断言本轮 0 新增残留
#     ClientHarness 进程（跑前基线快照差分，防误伤其他实例 JVM），写入 run 日志与 summary。
# v9.6 变更（R2-13，SA-2.13）—— --verify-cmd 验证入口接线（R1-14 REQUEST 落地）：
#   * --verify-cmd "<template>"：每槽位替换占位符后 shell 执行；退出码 0=FUNCTIONAL
#     非 0=FAILED。占位符：{JAR} {MODDIR} {HOST} {IDX}（另 {SLOT} {JAVA} {NEXUS_HOME}
#     {LOADER} {LOADER_CP}）；template 无任何占位符时按 R1-14 旧接口把 jar 以 %q 引用
#     追加为最后一个参数。缺省 template = nexus 内核单模组探测最小命令（JVM 参数
#     逐字提取自 master_test_runner_v8.sh [8/8] / dual_end_test_runner.sh [2]）：
#       {JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' \
#         nexus.load.ClientHarness '{JAR}'
#   * --limit N（只跑前 N 槽）/ --wave W（只跑第 W 波；组合时先 wave 再 limit）/
#     --slot-timeout S（单槽位秒数，默认 300，0=不限；挂死自动 TERM→KILL→rc124）。
#   * 失败归纳：gate literals 契约 scripts/gate_literals.txt（SA-2.11 落地后自动接管）——已被 v9.7 取代；
#     不存在则内置 grep -F 字面量 VerifyError / APPLICATION_ERROR / Exception；
#     failed_summary.txt 增加 per-slot 失败明细（rc + 首个命中字面量行）+ 退出码统计。
#   * 真实模式 -j>1 本轮为串行实现（-j 仅用于 wave/seat 排布与摘要）——已被 v9.7 真并发取代。
#   * 真实模式存在失败槽位 → 脚本 exit 1；dry-run 语义不变（恒占位、0 JVM、rc=0）。
# v9 变更（R1-14，SA-1.14）：
#   * --dry-run / 分卷 7z 解包（7z>7za>7zr>p7zip>py7zr>降级）/ --mods-dir / 槽位计划
#     slots.csv / sha8 去重 / 幂等时间戳目录 + flock / --legacy-fetch 旧接口保留。
#
# 用法：
#   bash scripts/modpack_test_runner.sh --dry-run                         # 全量占位排队（0 JVM）
#   bash scripts/modpack_test_runner.sh --dry-run --depscan             # 全量占位 + 依赖三清单静态扫描
#   bash scripts/modpack_test_runner.sh --dry-run --depscan --depscan-strict # 静态门禁（B/F 非空 → exit 3）
#   bash scripts/modpack_test_runner.sh --dry-run --wave 2 --limit 3     # 选择过滤预览
#   bash scripts/modpack_test_runner.sh --limit 4 -j 2                    # 真跑 4 槽 2 并发（JVM 级单模组探测）
#   bash scripts/modpack_test_runner.sh --verify-cmd '<F7 template>' 1.20.4 # 完整模板见「验证入口」节（F7 完整示例）
#   bash scripts/modpack_test_runner.sh --clean --keep 2                  # 清理 /tmp/nexus_modpack 历史目录
#   bash scripts/modpack_test_runner.sh --legacy-fetch 1.20.1             # 旧 v8 fetch+boot 流程（真实测试）
#   bash scripts/modpack_test_runner.sh --preflight                      # 只读资产预检（0 进程，exit 0/2）
#   bash scripts/modpack_test_runner.sh --preflight 1.21.1                # 预检并按 host=1.21.1 检查 server jar
#
# 测试钩子（仅用于验证降级路径）：MODPACK_RUNNER_NO_PY7ZR=1 视为 py7zr 不存在。
set -uo pipefail

# ---------------------------------------------------------------- 常量与全局
UPLOAD_DEFAULT="/home/z/my-project/upload"
WORKBASE_DEFAULT="/tmp/nexus_modpack"
DRY_RUN=0
MODS_DIR=""
VOLUMES=""
JOBS=1                 # -j N 真并发（默认 1=串行；选中槽位按 N 分块，见 launch_batch）
TOPN=10
CLEAN=0
KEEP=5
NESTED_PACKS=1          # 1=展开 7z 内嵌套整合包 zip（mods/*.jar → 槽位）；--no-nested 关闭
WORKBASE="$WORKBASE_DEFAULT"
VERIFY_CMD=""
LEGACY_FETCH=0
PREFLIGHT=0             # --preflight（v10.1）：只读资产预检模式（不启动任何进程，exit 0/2）
PREFLIGHT_MISSING=0     # v10.1：预检 MISSING 项计数（>0 → FAIL）
PREFLIGHT_ITEMS=0       # v10.1：预检参与判据的条目总数（OK+MISSING，不含 INFO）
KEEP_MERGED=0
HOST="1.20.1"          # 旧接口：位置参数 hostVersion
VOL_COUNT=0            # --mods-dir 模式下 find_volumes 不执行，保持 0
VOL_DIR=""
LIMIT=0                # --limit N：只执行前 N 个选中槽位（0=不限）
WAVE_ONLY=0            # --wave W：只执行第 W 波（0=不限；wave 基于全量清单的 -j 排布）
SLOT_TIMEOUT=300       # --slot-timeout S：单槽位验证命令秒数（0=不限；超时 TERM→KILL→124）
DEPSCAN=0              # --depscan：清单落盘后跑依赖三清单静态扫描（R4-6；恒不改退出码）
DEPSCAN_STRICT=0       # --depscan-strict（R5-12，R4-6 REQUESTS#5）：B/F 非空 → exit 3 门禁
DEPSCAN_BF_TOTAL=0     # depscan B(missing)+F(beta类引用) 总数（strict 门禁判据）
EXPECTED_FAILED_FILES=""  # depscan B/F 清单文件名集合（换行分隔；真跑「预期FAILED:缺依赖」标注用）
DEPSCAN_LINE1=""       # summary 注入：depscan 计数行 1（三清单 total）
DEPSCAN_LINE2=""       # summary 注入：depscan 计数行 2（重复/冲突 total）
JAVABIN=""             # {JAVA} 占位符（JDK env → /home/z/my-project/tools/jdk21 → /home/z/my-project/jdk21）
NEXUS_HOME=""         # {NEXUS_HOME} 仓库根（dist/nexus-loader.jar 与 dist/lib/ 所在）
LOADER_JAR=""         # {LOADER} dist/nexus-loader.jar
HARNESS_CP=""          # {LOADER_CP} loader + dist/lib/*.jar 显式枚举
SELECTED_IDX=()        # 选中的槽位下标（0 起始；--wave/--limit 过滤结果）
GATE_LITERALS=()       # 失败归纳字面量（gate_literals 契约或内置）
FAILED_COUNT=0
FAILED_EXPECTED=0      # R5-12：失败槽中属 depscan 预期FAILED:缺依赖 的数量
FAILED_NOENTRY=0       # R5-12：失败槽中 no-entrypoint（RECOGNIZED_ISOLATED）数量
FAILED_NEEDS_FIX=0     # R5-12：失败槽中需修复口径 = failed - expected - no_entrypoint
EXECUTED_COUNT=0
CLEANUP_LEFTOVER=0     # R3-4：收尾 ps 计数断言的残留 ClientHarness 进程数（0=无泄漏）
REPO_ROOT=""           # v10.0：仓库根绝对路径（入口 cd 后设定）
ROUNDS_DIR=""          # v10.0：results/modpack 绝对路径（per-round round_<N>.json 落盘目录）
ROUND_SEQ=0            # v10.0：已写 round_<N>.json 个数（1 起始轮次编号）
ROUND_FAILED_TOTAL=0   # v10.0：verdict=FAILED 的轮数（>0 → 汇总后非零退出）
RUN_T0=0               # v10.0：main()/legacy 起点 SECONDS（MODPACK-SUMMARY 总耗时）
# 缺省验证入口（逐字提取自 master_test_runner_v8.sh [8/8]；详见下方「验证入口」节）
DEFAULT_VERIFY_TEMPLATE="{JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' nexus.load.ClientHarness '{JAR}'"

STAMP=""
STAMPDIR=""
EXTRACT_DIR=""
SLOTS_DIR=""
SUMMARY_DIR=""
MANIFEST_CSV=""
SLOTS_CSV=""
declare -A SEEN_SHA   # sha8 → 首见文件名（去重用，字符串键）

log()   { printf '[INFO] %s\n' "$*"; }
warn()  { printf '[WARN] %s\n' "$*"; }
err()   { printf '[ERROR] %s\n' "$*" >&2; }
die()   { err "$*"; exit 1; }

usage() {
  sed -n '2,/^# 测试钩子/p' "$0" | sed 's/^# \{0,1\}//'
}

# ---------------------------------------------------------------- 参数解析
parse_args() {
  while [ $# -gt 0 ]; do
    case "$1" in
      --dry-run)     DRY_RUN=1 ;;
      --mods-dir)    [ $# -ge 2 ] || die "--mods-dir 需要参数"; MODS_DIR="$2"; shift ;;
      --volumes)     [ $# -ge 2 ] || die "--volumes 需要参数"; VOLUMES="$2"; shift ;;
      -j|--jobs)     [ $# -ge 2 ] || die "-j 需要参数"; JOBS="$2"; shift ;;
      --top)         [ $# -ge 2 ] || die "--top 需要参数"; TOPN="$2"; shift ;;
      --keep)        [ $# -ge 2 ] || die "--keep 需要参数"; KEEP="$2"; shift ;;
      --out)         [ $# -ge 2 ] || die "--out 需要参数"; WORKBASE="$2"; shift ;;
      --verify-cmd)  [ $# -ge 2 ] || die "--verify-cmd 需要参数"; VERIFY_CMD="$2"; shift ;;
      --limit)      [ $# -ge 2 ] || die "--limit 需要参数"; LIMIT="$2"; shift ;;
      --depscan)     DEPSCAN=1 ;;
      --depscan-strict) DEPSCAN_STRICT=1; DEPSCAN=1 ;;   # R5-12：strict 隐含 --depscan
      --wave)       [ $# -ge 2 ] || die "--wave 需要参数"; WAVE_ONLY="$2"; shift ;;
      --slot-timeout) [ $# -ge 2 ] || die "--slot-timeout 需要参数"; SLOT_TIMEOUT="$2"; shift ;;
      --keep-merged)  KEEP_MERGED=1 ;;
      --no-nested)   NESTED_PACKS=0 ;;
      --legacy-fetch) LEGACY_FETCH=1 ;;
      --preflight)   PREFLIGHT=1 ;;   # v10.1：只读资产预检（与其他运行模式互斥，优先退出）
      --clean)       CLEAN=1 ;;
      -h|--help)     usage; exit 0 ;;
      --)            shift; while [ $# -gt 0 ]; do HOST="$1"; shift; done; break ;;
      -*)            die "未知选项: $1（--help 查看用法）" ;;
      *)             HOST="$1" ;;   # 旧接口：hostVersion 位置参数
    esac
    shift
  done
  [[ "$JOBS"  =~ ^[1-9][0-9]*$ ]] || die "-j 必须为正整数（当前: $JOBS）"
  [[ "$TOPN"  =~ ^[0-9]+$ ]]      || die "--top 必须为非负整数（当前: $TOPN）"
  [[ "$KEEP"  =~ ^[0-9]+$ ]]      || die "--keep 必须为非负整数（当前: $KEEP）"
  [[ "$LIMIT" =~ ^[0-9]+$ ]]      || die "--limit 必须为非负整数（当前: $LIMIT）"
  [[ "$WAVE_ONLY" =~ ^[0-9]+$ ]]  || die "--wave 必须为非负整数（当前: $WAVE_ONLY）"
  [[ "$SLOT_TIMEOUT" =~ ^[0-9]+$ ]] || die "--slot-timeout 必须为非负整数（当前: $SLOT_TIMEOUT）"
}

# ---------------------------------------------------------------- 解包器探测
# 设置 EXTRACT_MODE: "7z-bin:<bin>" | "py7zr" | "none"
detect_extractor() {
  EXTRACT_MODE="none"
  local t
  for t in 7z 7za 7zr p7zip; do
    if command -v "$t" >/dev/null 2>&1; then EXTRACT_MODE="7z-bin:$t"; return 0; fi
  done
  if [ "${MODPACK_RUNNER_NO_PY7ZR:-0}" != "1" ] && command -v python3 >/dev/null 2>&1 \
     && python3 -c "import py7zr" >/dev/null 2>&1; then
    EXTRACT_MODE="py7zr"
    return 0
  fi
  return 0
}

print_degraded_notice() {
  cat <<'EOS'
[DEGRADED] 未检测到 7z / 7za / 7zr / p7zip，且 python3 无 py7zr —— 无法解包 7z 分卷整合包。
  方案 A（推荐）: 提供已解包 mods 目录  bash scripts/modpack_test_runner.sh --mods-dir <path> ...
  方案 B        : python3 -m pip install py7zr  （脚本将自动用 py7zr 合并解包分卷）
  方案 C        : 安装 p7zip-full 提供 7z 命令
  说明          : 降级模式下分卷内 mods 不会进入本轮清单；upload/ 顶层单模组 jar/zip 仍会入列。
EOS
}

# v10.2（SA-4.16）：清单为空且未指定 --mods-dir 时的单包冒烟提示——枚举 modpacks/<slug>/mods
# （mods/*.jar ≥1）并打印可直接复制的 --dry-run --limit 1 --mods-dir 命令。纯提示：0 行为变更
# （不改退出码/不清单/不预检），与 preflight [2] 的语料判据同源（mods/*.jar 存在即可装载）。
print_modpack_dir_hints() {
  local -a hints=()
  local d jars
  for d in modpacks/*/mods; do
    [ -d "$d" ] || continue
    jars="$(find "$d" -maxdepth 1 -name '*.jar' -type f 2>/dev/null | wc -l | tr -d ' ')"
    [ "${jars:-0}" -gt 0 ] && hints+=("$(printf '%s\t%s' "$d" "$jars")")
  done
  [ "${#hints[@]}" -gt 0 ] || return 0
  local h
  log "检测到已解包整合包语料（单包冒烟可直接复制；dry-run 0 JVM）："
  for h in ${hints[@]+"${hints[@]}"}; do
    printf '  bash scripts/modpack_test_runner.sh --dry-run --limit 1 --mods-dir %s   # mods/ %s jars\n' \
      "${h%%$'\t'*}" "${h##*$'\t'}"
  done
}

# ---------------------------------------------------------------- 分卷发现
# 输出全局: VOL_FIRST VOL_DIR VOL_BASE VOL_COUNT VOL_TOTAL_BYTES VOL_LIST(Bash 数组)
find_volumes() {
  local src="${1:-$UPLOAD_DEFAULT}"
  VOL_LIST=()
  VOL_FIRST="" ; VOL_DIR="" ; VOL_BASE="" ; VOL_COUNT=0 ; VOL_TOTAL_BYTES=0
  if [ -f "$src" ]; then
    VOL_FIRST="$src"; VOL_DIR="$(cd "$(dirname "$src")" && pwd)"
  elif [ -d "$src" ]; then
    VOL_DIR="$(cd "$src" && pwd)"
    VOL_FIRST="$(find "$VOL_DIR" -maxdepth 1 -name '*.7z.001' -type f | LC_ALL=C sort | head -n 1)"
    local extra
    extra="$(find "$VOL_DIR" -maxdepth 1 -name '*.7z.001' -type f | LC_ALL=C sort | tail -n +2)"
    [ -n "$extra" ] && warn "发现多套分卷，本次仅处理第一套: $(basename "$VOL_FIRST")"
  else
    return 1
  fi
  [ -n "$VOL_FIRST" ] || return 1
  VOL_BASE="${VOL_FIRST%.001}"
  local i=1 p
  while :; do
    p="$(printf '%s.%03d' "$VOL_BASE" "$i")"
    [ -f "$p" ] || break
    VOL_LIST+=("$p")
    i=$((i + 1))
  done
  # 连续性检查：存在编号大于已收集数量的分卷 ⇒ 中间缺卷
  local last_have=${#VOL_LIST[@]}
  local gap=0
  for p in "${VOL_BASE}".0[0-9][0-9]; do
    [ -f "$p" ] || continue
    local n=$((10#${p##*.}))
    [ "$n" -gt "$last_have" ] && gap=1
  done
  [ "$gap" -eq 1 ] && die "分卷不连续（.001..$(printf '%03d' "$last_have") 之外还有更高编号分卷），请补全后重试"
  VOL_COUNT=${#VOL_LIST[@]}
  [ "$VOL_COUNT" -gt 0 ] || return 1
  local f
  for f in "${VOL_LIST[@]}"; do VOL_TOTAL_BYTES=$(( VOL_TOTAL_BYTES + $(stat -c%s "$f") )); done
  return 0
}

# ---------------------------------------------------------------- 合并 + 解包
# $1 = 解包目标目录（必须位于 /tmp 之下，绝不解到仓库内）
merge_and_extract() {
  local dest="$1"
  mkdir -p "$dest" || die "无法创建解包目录: $dest"
  case "$dest" in
    /tmp/*|/var/tmp/*) : ;;
    *) die "拒绝解包到非临时目录: $dest（策略：绝不解到仓库内）" ;;
  esac
  local sig
  sig="$(head -c 6 "${VOL_LIST[0]}" | od -A n -t x1 | tr -d ' \n')"
  if [ "$sig" != "377abc af271c" ] && [ "$sig" != "377abcaf271c" ]; then
    warn "首分卷 7z 签名异常（$sig），仍尝试解包"
  fi
  local t0=$SECONDS
  case "$EXTRACT_MODE" in
    7z-bin:*)
      local bin="${EXTRACT_MODE#7z-bin:}"
      log "使用 $bin 原生分卷解包（$VOL_COUNT 卷, $(numfmt --to=iec "$VOL_TOTAL_BYTES" 2>/dev/null || echo "${VOL_TOTAL_BYTES}B")）→ $dest"
      if "$bin" x -y -o"$dest" "${VOL_LIST[0]}"; then
        log "$bin 原生解包完成（$((SECONDS - t0))s）"
        return 0
      fi
      warn "$bin 原生分卷解包失败，回退到合并模式"
      ;;&
    7z-bin:*|py7zr)
      local merged="$STAMPDIR/merged/mods_merged.7z"
      mkdir -p "$STAMPDIR/merged"
      log "cat 合并 $VOL_COUNT 个分卷 → $merged"
      t0=$SECONDS
      cat -- "${VOL_LIST[@]}" > "$merged" || die "分卷合并失败（磁盘空间不足?）"
      log "合并完成（$((SECONDS - t0))s, $(stat -c%s "$merged") 字节）"
      if [ "${EXTRACT_MODE#7z-bin:}" != "$EXTRACT_MODE" ]; then
        local bin="${EXTRACT_MODE#7z-bin:}"
        if "$bin" x -y -o"$dest" "$merged"; then
          log "合并档解包完成（$((SECONDS - t0))s）"
          finish_merge "$merged"; return 0
        fi
        warn "7z 合并档解包失败: $bin"
      fi
      if [ "${MODPACK_RUNNER_NO_PY7ZR:-0}" != "1" ]; then
        log "py7zr 解包合并档 → $dest"
        t0=$SECONDS
        if python3 - "$merged" "$dest" <<'PY'
import sys, py7zr
src, dst = sys.argv[1], sys.argv[2]
with py7zr.SevenZipFile(src, mode="r") as z:
    z.extractall(path=dst)
PY
        then
          log "py7zr 解包完成（$((SECONDS - t0))s）"
          finish_merge "$merged"; return 0
        fi
        err "py7zr 解包失败（分卷损坏或格式不兼容?）"
      fi
      return 1
      ;;
    none)
      err "无可用解包器（EXTRACT_MODE=none）"
      return 1
      ;;
  esac
}

finish_merge() {
  local merged="$1"
  if [ "$KEEP_MERGED" -eq 1 ]; then
    log "保留合并档: $merged（--keep-merged）"
  else
    rm -f -- "$merged" && log "已删除合并档以释放空间（--keep-merged 可保留）"
  fi
}

# ---------------------------------------------------------------- 清单构建
# 非模组工件排除表（我们自己的 loader/服务器/崩溃报告/仓库快照等）
is_nonmod_artifact() {
  local b="${1,,}"
  case "$b" in
    nexus-loader*|nexus-verifier*|nexus-installer*|fixture-*|server-*.jar|\
    minecraft-exported-crash-info*|nexus-source.zip|file.zip|runner.lock)
      return 0 ;;
  esac
  return 1
}

# build_manifest_src <dir> <source-tag> <recursive:0|1> <manifest.tmp 追加目标>
build_manifest_src() {
  local dir="$1" tag="$2" rec="$3" out="$4"
  [ -d "$dir" ] || return 0
  local depth
  [ "$rec" -eq 1 ] && depth="" || depth="-maxdepth 1"
  # shellcheck disable=SC2086
  find "$dir" $depth -type f \( -name '*.jar' -o -name '*.zip' \) -print0 |
  LC_ALL=C sort -z |
  while IFS= read -r -d '' f; do
    b="$(basename "$f")"
    is_nonmod_artifact "$b" && continue
    sz="$(stat -c%s "$f" 2>/dev/null)" || continue
    s8="$(sha256sum "$f" 2>/dev/null | cut -c1-8)" || continue
    k="jar"; case "$b" in *.zip) k="zip" ;; esac
    printf '%s,%s,%s,%s,%s,%s\n' "$b" "$sz" "$s8" "$tag" "$k" "$f" >> "$out"
  done
  return 0
}

# 汇总 manifest.csv：排序 + sha8 去重标记（dup 列为空 或 DUP_OF:<首个文件名>）
# 输出全局: MANIFEST_ROWS(Bash 数组, 每行 manifest 行), DUP_ROWS(Bash 数组)
finalize_manifest() {
  local tmp="$1"
  MANIFEST_ROWS=() ; DUP_ROWS=()
  local line
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    local s8
    s8="$(printf '%s' "$line" | cut -d, -f3)"
    local key
    if [ -n "${SEEN_SHA[$s8]:-}" ]; then
      DUP_ROWS+=("$line,DUP_OF:${SEEN_SHA[$s8]}")
    else
      SEEN_SHA[$s8]="$(printf '%s' "$line" | cut -d, -f1)"
      MANIFEST_ROWS+=("$line")
    fi
  done < <(LC_ALL=C sort -t, -k4,4 -k1,1 "$tmp")
}

# 嵌套整合包展开：7z 解包出的顶层 zip（如 Beta 1.7.4 整合包）内含 mods/*.(jar|zip) 或
# plugins/*.jar，展开到 <stamp>/extracted/__nested__/<包名>/ 并把内层 mod 记入清单（原 zip
# 不再作为槽位）。
# v9.8（R4-6，R3-14 REQUESTS#2 盲区修复）：
#   * /mods/ 清点从 *.jar 扩到 *.(jar|zip)（b174：14 件 zip 格式服 Mod 盲区）；
#   * 递归收 plugins/*.jar（b174：6 件 Bukkit 插件，数据目录只含 yml/properties 无 jar）；
#   * server-core 排除：org/bukkit/ 且 >5000 条目的 jar（174Bukkit.jar 型修改版 CraftBukkit
#     核心）显式不占槽位（内嵌 mod_* 仅作 depscan 类基线）；mods/ 加载 shim
#     （Bukkit_1060_OverrideAPI 等）保持占位；
#   * 仅展开 source=modpack.7z 的 zip；无内层 mods/plugins 文件的 zip（如 MITE/BTW 松散类
#     分布）保持整体 1 槽位。
expand_nested_packs() {
  local tmp="$1"
  if [ "$NESTED_PACKS" -ne 1 ]; then
    log "嵌套包展开已关闭（--no-nested）"
    return 0
  fi
  python3 - "$tmp" "$STAMPDIR/extracted/__nested__" <<'PY'
import hashlib, os, sys, zipfile

tmp, nested_root = sys.argv[1], sys.argv[2]
lines = open(tmp, encoding="utf-8", errors="replace").read().splitlines()
kept, appended, n_exp = [], [], 0

SKIP_PAT = ("nexus-loader", "nexus-verifier", "nexus-installer", "fixture-",
            "minecraft-exported-crash-info", "nexus-source", "file.zip")

def sha8(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()[:8]

def is_server_core(p):
    """org/bukkit/ 且 >5000 条目的 jar = 修改版 CraftBukkit 核心（类基线，非模组槽位）。"""
    try:
        with zipfile.ZipFile(p) as z:
            names = z.namelist()
            return "org/bukkit/" in names and len(names) > 5000
    except Exception:
        return False

for line in lines:
    parts = line.split(",")
    if len(parts) < 6:
        kept.append(line); continue
    name, source, kind, path = parts[0], parts[3], parts[4], parts[5]
    if source != "modpack.7z" or kind != "zip":
        kept.append(line); continue
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
    except Exception as e:
        print("[WARN] 嵌套包读取失败 %s: %s" % (name, e)); kept.append(line); continue
    inner = []  # zip 内路径（mods/*.jar|*.zip + plugins/*.jar 递归）
    for n in names:
        nj = n.replace("\\", "/").lower()
        if nj.endswith((".jar", ".zip")) and ("/mods/" in nj or nj.startswith("mods/")):
            inner.append(n)
        elif nj.endswith(".jar") and ("/plugins/" in nj or nj.startswith("plugins/")):
            inner.append(n)
    if not inner:
        kept.append(line); continue          # 无内层 mods/plugins 文件 → 整包保持 1 槽位
    dest = os.path.join(nested_root, os.path.splitext(name)[0])
    try:
        os.makedirs(dest, exist_ok=True)
        with zipfile.ZipFile(path) as z:
            z.extractall(dest)
    except Exception as e:
        print("[WARN] 嵌套包解包失败 %s: %s" % (name, e)); kept.append(line); continue
    n_exp += 1
    n_pack, n_skip_core = 0, 0
    for j in sorted(inner):
        b = os.path.basename(j)
        if b.lower().startswith(SKIP_PAT):
            continue
        full = os.path.join(dest, j)
        if is_server_core(full):
            n_skip_core += 1
            print("[INFO] server-core 排除（不占槽位）: %s" % b)
            continue
        try:
            k = "zip" if j.lower().endswith(".zip") else "jar"
            appended.append("%s,%d,%s,modpack.7z,%s,%s"
                            % (b, os.path.getsize(full), sha8(full), k, full))
            n_pack += 1
        except OSError:
            pass
    print("[INFO] 嵌套整合包展开: %s → %d 个内层 mod 文件入清单（mods jar/zip + plugins jar；server-core 排除 %d）"
          % (name, n_pack, n_skip_core))

with open(tmp, "w", encoding="utf-8") as f:
    f.write("\n".join(kept + appended) + "\n")
print("[INFO] 嵌套展开完成: %d 个整合包, %d 个内层 mod 文件入清单" % (n_exp, len(appended)))
PY
}

# depscan 前置分析（R4-6，R3-14 REQUESTS#1 落地）：清单落盘后、plan_slots 前跑
# scripts/depscan.py（查找顺序：仓库 scripts/ → tools/ → /tmp/depscan.py）——依赖三清单
# + beta 服 Mod 类引用闭环；缺失依赖标注「预期 FAILED：缺依赖」。纯静态扫描（0 JVM），
# 恒不改变既有退出码（depscan 执行失败仅告警）；summary 注入两行计数（DEPSCAN_LINE1/2）。
depscan_manifest() {
  local py sc root
  py="$(command -v python3)" || { warn "--depscan 跳过（无 python3）"; return 0; }
  root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  sc="$root/scripts/depscan.py"
  [ -f "$sc" ] || sc="$root/tools/depscan.py"
  [ -f "$sc" ] || sc="/tmp/depscan.py"
  [ -f "$sc" ] || { warn "--depscan 跳过（depscan.py 不存在）"; return 0; }
  log "depscan（依赖三清单 + beta 类引用闭环）: $sc --extra-root $STAMPDIR/extracted/__nested__"
  if "$py" "$sc" --manifest "$MANIFEST_CSV" --top 20 \
        --extra-root "$STAMPDIR/extracted/__nested__" \
        --json "$STAMPDIR/depscan.json" > "$STAMPDIR/depscan.txt" 2>&1; then
    log "depscan 报告 → $STAMPDIR/depscan.txt + depscan.json"
  else
    err "depscan 执行失败（仅告警，不中断测试）"
    return 0
  fi
  # summary 计数行（depscan.json 缺失/损坏 → 留空不注入，恒不失败）
  # R5-12：第 3 行 bf_total（strict 门禁判据）+ exp:<file> 行（B/F 清单文件名 →
  # 真跑「预期FAILED:缺依赖」标注集合；仅 --depscan 时收集，未跑 depscan 则空集）
  local line
  line="$("$py" - "$STAMPDIR/depscan.json" 2>/dev/null <<'PY2' || true
import json, sys
try:
    r = json.load(open(sys.argv[1]))
    print("missing_deps=%d beta_class_refs_missing=%d expected_failed_missing_dep=%d"
          % (r.get("missing_deps_total", 0), r.get("beta_class_refs_missing_total", 0),
             r.get("expected_failed_missing_dep_total", 0)))
    print("duplicate_modids=%d version_conflicts=%d class_conflicts=%d"
          % (r.get("duplicate_modids_total", 0), r.get("version_conflicts_total", 0),
             r.get("class_conflicts_total", 0)))
    print("bf_total=%d" % (r.get("missing_deps_total", 0)
                           + r.get("beta_class_refs_missing_total", 0)))
    for x in sorted({(e.get("file") or "") for k in ("missing_deps", "beta_class_refs_missing")
                     for e in r.get(k, [])}):
        if x:
            print("exp:" + x)
except Exception:
    pass
PY2
)"
  [ -n "$line" ] || return 0
  DEPSCAN_LINE1="$(printf '%s\n' "$line" | sed -n '1p')"
  DEPSCAN_LINE2="$(printf '%s\n' "$line" | sed -n '2p')"
  DEPSCAN_BF_TOTAL="$(printf '%s\n' "$line" | sed -n '3p' | cut -d= -f2)"
  [[ "$DEPSCAN_BF_TOTAL" =~ ^[0-9]+$ ]] || DEPSCAN_BF_TOTAL=0
  EXPECTED_FAILED_FILES="$(printf '%s\n' "$line" | sed -n 's/^exp://p')"
}

human_size() { numfmt --to=iec --suffix=B "$1" 2>/dev/null || echo "${1}B"; }

# ---------------------------------------------------------------- 验证入口（--verify-cmd）
# 占位符（template 内逐字替换后经 shell 执行）
#   {JAR} / {MODDIR}   槽位模组 jar 绝对路径 / 其所在目录（路径可含空格 → template 须自带引号，
#                      缺省 template 已用单引号包裹）
#   {HOST} / {IDX}     宿主版本（位置参数 hostVersion，缺省 1.20.1）/ 槽位序号（1 起始）
#   {SLOT}             槽位 ID（SLOT-0001 形态）
#   {JAVA}             JDK java 二进制（JDK env → /home/z/my-project/tools/jdk21 → /home/z/my-project/jdk21）
#   {NEXUS_HOME}       仓库根（dist/nexus-loader.jar + dist/lib/ 所在）
#   {LOADER}           $NEXUS_HOME/dist/nexus-loader.jar
#   {LOADER_CP}        $LOADER + dist/lib/*.jar 显式枚举（master_v8 [8/8] Round 1 教训：
#                      引号内 glob 不展开 → gson NCDFE，必须逐个枚举）
# 退出码契约：0=FUNCTIONAL，非 0=FAILED（超时统一记 124，timeout(1) 惯例）。
# R1-14 旧接口兼容：template 不含任何占位符 → jar 以 %q 引用追加为最后一个参数。
# F7 客户端模板完整示例（R3-4；逐字提取自 scripts/dual_end_test_runner.sh——行号指该文件——
# 不臆造参数）：
#   [A] 客户端 per-mod 完整形态 = dual_end [2] 客户端端 L370-372 逐字：
#         "$JAVABIN" -Dnexus.side=client -Dnexus.home="$STAGE" -cp "$HARNESS_CP" \
#           nexus.load.ClientHarness "$MOD_ABS" "$CLIENT_JAR_ABS"
#       映射："$JAVABIN"→{JAVA}；"$HARNESS_CP"→{LOADER_CP}（loader+dist/lib 枚举，dual_end
#       L172-173 同构）；-Dnexus.home 在 dual_end 指向其 stage 目录，本 runner 槽位取
#       {NEXUS_HOME}=仓库根（master_v8 [8/8] L366 -Dnexus.home="$ROOT" 同形态）；
#       "$MOD_ABS"→{JAR}、"$CLIENT_JAR_ABS"→真实宿主 client.jar；dual_end 的
#       timeout "$TIMEOUT_CLIENT" 由本 runner --slot-timeout 承担。单模组版本模板字符串
#       （完整 F7 客户端验证，R2-13 REQUESTS#3）：
#     {JAVA} -Dnexus.side=client -Dnexus.home='{NEXUS_HOME}' -cp '{LOADER_CP}' \
#       nexus.load.ClientHarness '{JAR}' versions/1.20.4/client-1.20.4.jar
#       （缺省 template = 本形态去掉末尾 client.jar——无宿主类路径最小单模组探测）
#   [B] GUI 槽位形态 = dual_end [2b] GUI 段 L445-446 逐字：
#         "$JAVABIN" -Djava.awt.headless=false -Dnexus.side=client \
#           -cp "$FATJAR" nexus.load.ClientHarness --verify-gui
#       映射："$FATJAR"($ROOT/dist/nexus-loader-fat.jar)→{NEXUS_HOME}/dist/nexus-loader-fat.jar；
#       该模式 harness 不带 mod 参数（GUI 桩验证，非 per-mod），仅供参考：
#     {JAVA} -Djava.awt.headless=false -Dnexus.side=client \
#       -cp '{NEXUS_HOME}/dist/nexus-loader-fat.jar' nexus.load.ClientHarness --verify-gui
detect_java() {
  JAVABIN=""
  local cand
  for cand in "${JDK:-}" /home/z/my-project/tools/jdk21 /home/z/my-project/jdk21; do
    if [ -n "$cand" ] && [ -x "$cand/bin/java" ]; then JAVABIN="$cand/bin/java"; return 0; fi
  done
  return 1
}

build_loader_paths() {
  NEXUS_HOME="$(pwd)"
  LOADER_JAR="$NEXUS_HOME/dist/nexus-loader.jar"
  HARNESS_CP="$LOADER_JAR"
  local j
  for j in "$NEXUS_HOME"/dist/lib/*.jar; do HARNESS_CP="$HARNESS_CP:$j"; done
}

prepare_real_mode() {
  build_loader_paths
  local need_java=0 need_loader=0
  if [ -z "$VERIFY_CMD" ]; then
    need_java=1; need_loader=1
  else
    case "$VERIFY_CMD" in *'{JAVA}'*) need_java=1 ;; esac
    case "$VERIFY_CMD" in *'{LOADER}'*|*'{LOADER_CP}'*) need_loader=1 ;; esac
  fi
  if [ "$need_java" -eq 1 ]; then
    detect_java || die "真实模式需要 JDK（JDK env / /home/z/my-project/tools/jdk21 / /home/z/my-project/jdk21）"
    log "JDK: $JAVABIN"
  fi
  if [ "$need_loader" -eq 1 ]; then
    [ -f "$LOADER_JAR" ] || die "缺省验证入口依赖 $LOADER_JAR 不存在（先 build，或以 --verify-cmd 提供替代入口）"
    log "loader: $LOADER_JAR ($(stat -c%s "$LOADER_JAR") 字节) + dist/lib/*.jar ×$(find "$NEXUS_HOME/dist/lib" -maxdepth 1 -name '*.jar' | wc -l)"
  fi
}

render_verify_cmd() {  # $1=slot id  $2=idx(1 起始)  $3=jar → stdout 完整命令行
  local id="$1" idx="$2" jar="$3"
  local tpl="${VERIFY_CMD:-$DEFAULT_VERIFY_TEMPLATE}"
  local ph has_ph=0
  for ph in '{JAR}' '{MODDIR}' '{HOST}' '{IDX}' '{SLOT}' '{JAVA}' '{NEXUS_HOME}' '{LOADER}' '{LOADER_CP}'; do
    case "$tpl" in *"$ph"*) has_ph=1; break ;; esac
  done
  if [ "$has_ph" -eq 0 ]; then
    local qjar; printf -v qjar '%q' "$jar"
    printf '%s %s\n' "$tpl" "$qjar"
    return 0
  fi
  local cmd="$tpl"
  cmd="${cmd//'{JAR}'/$jar}"
  cmd="${cmd//'{MODDIR}'/$(dirname "$jar")}"
  cmd="${cmd//'{HOST}'/$HOST}"
  cmd="${cmd//'{IDX}'/$idx}"
  cmd="${cmd//'{SLOT}'/$id}"
  cmd="${cmd//'{JAVA}'/$JAVABIN}"
  cmd="${cmd//'{NEXUS_HOME}'/$NEXUS_HOME}"
  cmd="${cmd//'{LOADER}'/$LOADER_JAR}"
  cmd="${cmd//'{LOADER_CP}'/$HARNESS_CP}"
  printf '%s\n' "$cmd"
}

# 失败字面量契约（R3-4，R2-13 REQUESTS#1）：source scripts/gate_literals.sh（SA-2.11 单一来源，
# LIT_* 变量 + 组合列表）——失败归纳采用零容忍负面标记 NEGATIVE_MARKERS
# (=($LIT_VERIFY_ERROR $LIT_APPLICATION_ERROR))；契约文件缺失或 LIT_*/NEGATIVE_MARKERS 无效
# → 回退内置 grep -F 字面量（VerifyError / APPLICATION_ERROR / Exception）。
load_gate_literals() {
  GATE_LITERALS=(VerifyError APPLICATION_ERROR Exception)
  local f="scripts/gate_literals.sh"
  if [ -f "$f" ]; then
    # shellcheck disable=SC1090
    source "$f"
    if [ -n "${LIT_VERIFY_ERROR:-}" ] && [ -n "${LIT_APPLICATION_ERROR:-}" ] \
       && [ "${NEGATIVE_MARKERS[*]+x}" = "x" ]; then
      GATE_LITERALS=("${NEGATIVE_MARKERS[@]}")
      log "gate literals: source $f（SA-2.11 契约，LIT_* 负面标记 ${#GATE_LITERALS[@]} 条: ${GATE_LITERALS[*]}）"
      return 0
    fi
    warn "gate literals: $f 缺 LIT_VERIFY_ERROR/LIT_APPLICATION_ERROR/NEGATIVE_MARKERS 契约变量，回退内置"
  else
    log "gate literals: $f 未落地（SA-2.11 契约），使用内置 grep -F: ${GATE_LITERALS[*]}"
  fi
}

# ---------------------------------------------------------------- 槽位规划
# 读取 MANIFEST_ROWS → SLOTS 数组（并行结构），并写 slots.csv + 打印计划表
plan_slots() {
  SLOTS=()
  local i=0 row
  for row in "${MANIFEST_ROWS[@]}"; do
    SLOTS+=("$row")
    i=$((i + 1))
  done
  SLOT_COUNT=${#SLOTS[@]}
  local waves=$(( (SLOT_COUNT + JOBS - 1) / JOBS ))
  printf 'slot_id,wave,seat,name,sha8,size,path\n' > "$SLOTS_CSV"
  {
    printf '=== 槽位计划表 | 将测试的槽位清单 | slots=%d waves=%d (-j %d) ===\n' \
      "$SLOT_COUNT" "$waves" "$JOBS"
    local idx wave seat id name s8 sz tag
    for idx in "${!SLOTS[@]}"; do
      IFS=, read -r name _ s8 tag _ _ <<< "${SLOTS[$idx]}"
      wave=$(( idx / JOBS + 1 ))
      seat=$(( idx % JOBS + 1 ))
      id="$(printf 'SLOT-%04d' $((idx + 1)))"
      sz="$(printf '%s' "${SLOTS[$idx]}" | cut -d, -f2)"
      printf '%s  W%-3d S%-2d [%s] %10d (%s)  %s  <src:%s>\n' \
        "$id" "$wave" "$seat" "$s8" "$sz" "$(human_size "$sz")" "$name" "$tag"
      printf '%s,%d,%d,%s,%s,%d,%s\n' \
        "$id" "$wave" "$seat" "$name" "$s8" "$sz" \
        "$(printf '%s' "${SLOTS[$idx]}" | cut -d, -f6)" >> "$SLOTS_CSV"
    done
    local d
    for d in "${DUP_ROWS[@]:-}"; do
      [ -n "$d" ] || continue
      printf '  [DUP 跳过] %s → 与 %s 内容相同（sha8 一致）\n' \
        "$(printf '%s' "$d" | cut -d, -f1)" \
        "$(printf '%s' "$d" | cut -d, -f7 | sed 's/^DUP_OF://')"
    done
    printf '=====================================================\n'
  }
}

# ---------------------------------------------------------------- 槽位选择（--wave/--limit）
# 基于全量清单的原编号选择：wave=(idx/JOBS)+1 不因选择而重排（可复现可对账）
is_selected() {  # $1 = 0 起始槽位下标
  local x
  for x in ${SELECTED_IDX[@]+"${SELECTED_IDX[@]}"}; do
    [ "$x" -eq "$1" ] && return 0
  done
  return 1
}

wave_has_selected() {  # $1..$2 = 1 起始槽位号闭区间
  local s
  for (( s = $1; s <= $2; s++ )); do
    is_selected $((s - 1)) && return 0
  done
  return 1
}

slot_jar() { printf '%s' "${SLOTS[$1]}" | cut -d, -f6; }

slot_name_by_id() {  # SLOT-0001 → manifest 名（失败明细用）
  local n=$(( 10#"$(basename "$1" .rc | sed 's/^SLOT-//')" ))
  if [ "$n" -ge 1 ] && [ "$n" -le "$SLOT_COUNT" ]; then
    printf '%s' "${SLOTS[$((n - 1))]}" | cut -d, -f1
  fi
}

# R5-12（R4-6 REQUESTS#1）：depscan「预期FAILED:缺依赖」槽位集合命中判定（depscan
# B/F 清单文件名集合 vs manifest 名；未跑 --depscan 则恒不命中 → 标注自然降级关闭）
is_expected_failed() {  # $1 = manifest 名
  [ -n "$EXPECTED_FAILED_FILES" ] || return 1
  printf '%s\n' "$EXPECTED_FAILED_FILES" | grep -qxF -- "$1"
}

# R5-12：失败槽位口径分类（优先级：预期FAILED:缺依赖 > NO-ENTRYPOINT > 需修复）
slot_failure_tag() {  # $1 = SLOT-ID → stdout 标记串（空 = 需修复口径）
  local id="$1"
  if is_expected_failed "$(slot_name_by_id "$id")"; then
    printf '[预期FAILED:缺依赖]'; return 0
  fi
  if grep -qF "no entrypoint in metadata" "$SLOTS_DIR/${id}.out" 2>/dev/null; then
    printf '[NO-ENTRYPOINT]'; return 0
  fi
  printf ''
}

select_slots() {
  SELECTED_IDX=()
  local idx w n=0
  for idx in "${!SLOTS[@]}"; do
    if [ "$WAVE_ONLY" -gt 0 ]; then
      w=$(( idx / JOBS + 1 ))
      [ "$w" -eq "$WAVE_ONLY" ] || continue
    fi
    SELECTED_IDX+=("$idx")
    n=$((n + 1))
    [ "$LIMIT" -gt 0 ] && [ "$n" -ge "$LIMIT" ] && break
  done
  if [ "$WAVE_ONLY" -gt 0 ] || [ "$LIMIT" -gt 0 ]; then
    local desc=""
    [ "$WAVE_ONLY" -gt 0 ] && desc="--wave $WAVE_ONLY"
    [ "$LIMIT" -gt 0 ] && desc="${desc:+$desc }--limit $LIMIT"
    if [ "${#SELECTED_IDX[@]}" -gt 0 ]; then
      local first="${SELECTED_IDX[0]}" last="${SELECTED_IDX[${#SELECTED_IDX[@]}-1]}" range
      printf -v range 'SLOT-%04d..SLOT-%04d' "$((first + 1))" "$((last + 1))"
      log "选择过滤（$desc）: 选中 ${#SELECTED_IDX[@]}/$SLOT_COUNT 槽位（原编号 $range）"
    else
      warn "选择过滤（$desc）: 0 个槽位命中（wave 超出总波数?）"
    fi
  fi
}

# ---------------------------------------------------------------- 槽位执行
# dry-run ⇒ 占位 echo（绝不启动任何 JVM）；真实模式 ⇒ render_verify_cmd 后 shell 执行
run_slot() {
  local id="$1" jar="$2" idx="$3"
  local out="$SLOTS_DIR/${id}.out"
  if [ "$DRY_RUN" -eq 1 ]; then
    printf '[MODPACK-SLOT] %s queued\n' "$jar" > "$out"
    printf '0\n' > "$SLOTS_DIR/${id}.rc"
    return 0
  fi
  # cwd=槽位工作目录：ClientHarness 把 client-harness-report.json / nexus-loader.log
  # 写到进程 cwd（master_v8 [8/8] `cd "$RDIR/client" &&` 同构，避免污染仓库根）
  local wd="$SLOTS_DIR/${id}.wd"
  mkdir -p "$wd"
  local cmd rc=0 t0=$SECONDS
  cmd="$(render_verify_cmd "$id" "$idx" "$jar")"
  printf '%s\n' "$cmd" > "$SLOTS_DIR/${id}.cmd"
  if [ "$SLOT_TIMEOUT" -gt 0 ]; then
    # timeout 以独立子进程组整体收尸（master_v8 GUI 槽位 -k 同款语义）：挂死 JVM 由 TERM
    # →(15s)→ KILL 组杀终止；超时 rc=124（timeout(1) 惯例）。前台串行，无孤儿/锁泄漏。
    ( cd "$wd" && exec timeout -k 15 "$SLOT_TIMEOUT" bash -c "$cmd" ) > "$out" 2>&1 || rc=$?
  else
    ( cd "$wd" && exec bash -c "$cmd" ) > "$out" 2>&1 || rc=$?
  fi
  case "$rc" in 143|137|134|132) rc=124 ;; esac   # 被信号终止 → 统一记 124
  printf '%s\n' "$rc" > "$SLOTS_DIR/${id}.rc"
  local dur=$((SECONDS - t0))
  if [ "$rc" -eq 0 ]; then
    log "$id FUNCTIONAL (rc=0, ${dur}s): $(basename "$jar")"
  else
    warn "$id FAILED (rc=$rc, ${dur}s): $(basename "$jar")"
  fi
}

# ---------------------------------------------------------------- per-round 结构化结果（v10.0，SA-1.14）
# 每轮结束写 results/modpack/round_<N>.json：round/verdict(PASS|FAILED)/functional/failed/
# elapsed_s/mode/slots/stamp_dir。任一轮 FAILED → ROUND_FAILED_TOTAL>0 → 汇总后非零退出
# （dry-run 占位 .rc 恒 0 → 恒 PASS，rc=0 占位语义不变）。写失败仅告警（可从 .rc/.out 重建）。
count_slot_rcs() {  # $..=槽位 ID → stdout "<functional> <failed>"（.rc 缺失按失败计，fail-closed）
  local func=0 fail=0 id rc
  for id in "$@"; do
    rc="$(cat "$SLOTS_DIR/${id}.rc" 2>/dev/null || printf '1')"
    if [ "$rc" = "0" ]; then func=$((func + 1)); else fail=$((fail + 1)); fi
  done
  printf '%d %d' "$func" "$fail"
}

write_round_json() {  # $1=functional $2=failed $3=耗时s $4..=槽位ID → results/modpack/round_<N>.json
  local func="$1" fail="$2" dur="$3"; shift 3
  [ -n "$ROUNDS_DIR" ] || return 0
  mkdir -p "$ROUNDS_DIR" 2>/dev/null || { warn "无法创建 $ROUNDS_DIR（round json 跳过）"; return 0; }
  ROUND_SEQ=$((ROUND_SEQ + 1))
  local n="$ROUND_SEQ"
  local verdict="PASS"
  if [ "$fail" -gt 0 ]; then
    verdict="FAILED"
    ROUND_FAILED_TOTAL=$((ROUND_FAILED_TOTAL + 1))
  fi
  local arr="" s
  for s in "$@"; do arr="${arr}\"${s}\","; done
  arr="${arr%,}"
  local f="$ROUNDS_DIR/round_${n}.json"
  if ! {
    printf '{\n'
    printf '  "round": %d,\n' "$n"
    printf '  "verdict": "%s",\n' "$verdict"
    printf '  "functional": %d,\n' "$func"
    printf '  "failed": %d,\n' "$fail"
    printf '  "elapsed_s": %d,\n' "$dur"
    printf '  "mode": "%s",\n' "$( [ "$DRY_RUN" -eq 1 ] && echo dry-run || echo real )"
    printf '  "slots": [%s],\n' "$arr"
    printf '  "stamp_dir": "%s"\n' "$STAMPDIR"
    printf '}\n'
  } > "$f" 2>/dev/null; then
    warn "round_${n}.json 写入失败（$f）"
    return 0
  fi
  log "round_${n}.json → $f（verdict=$verdict functional=$func failed=$fail ${dur}s）"
}

# ---------------------------------------------------------------- 真实模式并发（R3-4，R2-13 REQUESTS#2）
# launch_batch：一块 = 至多 -j N 个选中槽位 → 后台子壳并发启动（任务表 pid→SLOT-ID
# 回显可对账）→ wait 全量收割；挂死槽位 JVM 已由 run_slot 的 timeout 组杀，wait 后无孤儿。
# N=1 即单槽位分块（与 v9.6 串行语义等价）。
launch_batch() {  # $1=批次号 $2=总批数 $3..=选中槽位下标（0 起始）
  local b="$1" total="$2"; shift 2
  local t0=$SECONDS
  local -A ptab=()      # 后台任务表：pid → SLOT-ID
  local -a ids=()       # 按启动顺序回显（关联数组遍历顺序不确定）
  local idx id
  for idx in "$@"; do
    id="$(printf 'SLOT-%04d' $((idx + 1)))"
    ( run_slot "$id" "$(slot_jar "$idx")" "$((idx + 1))" ) &
    ptab[$!]="$id"
    ids+=("$id")
  done
  log "并发批次 $b/$total (-j $JOBS): ${#ptab[@]} 槽位 [${ids[*]}]"
  local pid
  for pid in "${!ptab[@]}"; do
    wait "$pid" || true
  done
  # v10.0（SA-1.14）：批次 = 1 轮——wait 全量收割后按本批 .rc 统计并写 per-round JSON
  # （红线 3：后台子壳必须 wait 收割，禁止启动后直接返回）
  local func=0 fail=0
  read -r func fail <<< "$(count_slot_rcs "${ids[@]}")"
  write_round_json "$func" "$fail" "$((SECONDS - t0))" "${ids[@]}"
}

# merged_slot_report：并发完成后按编号顺序 per-slot rc 合并回显（输出 per-slot 重定向
# 落盘 .out/.rc，此处收拢合并——并发下完成顺序非确定，此为唯一确定性全量视图）
merged_slot_report() {
  local f id rc tag n=0
  while IFS= read -r f; do
    id="$(basename "$f" .rc)"
    rc="$(cat "$f" 2>/dev/null)"
    tag=""
    [ "$rc" = "0" ] || tag="$(slot_failure_tag "$id")"   # R5-12：失败槽口径标注
    printf '%s rc=%s%s  %s\n' "$id" "$rc" "${tag:+ $tag}" "$(slot_name_by_id "$id")"
    n=$((n + 1))
  done < <(compgen -G "$SLOTS_DIR/SLOT-*.rc" | LC_ALL=C sort)
  log "per-slot 合并回显（编号序，共 $n 槽；并发实时行可能交错，明细见各 .out/.rc）"
}

# ---------------------------------------------------------------- 并发收尾进程清理断言（R3-4）
# timeout 组杀 + wait 收割已覆盖全部槽位进程；跑后 ps 计数断言本轮 0 新增残留（写 run
# 日志与 summary）。排除本 runner 自身及其 fork（cmdline 含 modpack_test_runner——否则
# --verify-cmd 模板文本会自匹配）；与跑前基线差分，其他实例 JVM 不计入本轮。
list_harness_pids() {  # stdout: 当前存活的 nexus.load.ClientHarness 相关进程 pid（每行一个）
  ps -eo pid=,args= 2>/dev/null | awk '
    /nexus\.load\.ClientHarness/ && !/modpack_test_runner/ && !/awk/ {print $1}' || true
}

check_process_cleanup() {  # $1 = 跑前 pid 基线（每行一个）→ CLEANUP_LEFTOVER
  local base="$1" after leftover n=0
  after="$(list_harness_pids | LC_ALL=C sort -u)"
  leftover=""
  if [ -n "$after" ]; then
    leftover="$(comm -13 <(printf '%s\n' "$base" | LC_ALL=C sort -u | grep -v '^$') <(printf '%s\n' "$after"))"
  fi
  if [ -n "$leftover" ]; then
    n="$(printf '%s\n' "$leftover" | wc -l | tr -d ' ')"
    warn "进程清理断言: 本轮残留 ClientHarness 进程 $n 个（pid: $(printf '%s ' $leftover)）——timeout 组杀未覆盖，请人工核查"
  else
    log "进程清理断言: 本轮残留 ClientHarness 进程 0 个（timeout 组杀 + wait 收割，无泄漏）"
  fi
  CLEANUP_LEFTOVER=$n
}

execute_slots() {
  [ "$SLOT_COUNT" -gt 0 ] || { log "无槽位可执行"; return 0; }
  local n_sel=${#SELECTED_IDX[@]}
  [ "$n_sel" -gt 0 ] || { log "选择过滤（--wave/--limit）后无槽位可执行"; return 0; }
  local total_waves=$(( (SLOT_COUNT + JOBS - 1) / JOBS ))
  if [ "$DRY_RUN" -eq 1 ]; then
    # dry-run：占位排队（R1-14 相同 wave 结构；仅选中槽位落盘排队行）；v10.0：每个选中
    # wave = 1 轮，wait 收割后写 round_<N>.json（占位 .rc 恒 0 → 恒 PASS，rc=0 语义不变）
    local i=1 w=1 end s t0 wid
    local -a wave_ids=()
    while [ "$i" -le "$SLOT_COUNT" ]; do
      end=$(( i + JOBS - 1 ))
      [ "$end" -gt "$SLOT_COUNT" ] && end=$SLOT_COUNT
      wave_ids=()
      if wave_has_selected "$i" "$end"; then
        log "wave $w/$total_waves: 占位排队 slot#$i..#$end（dry-run, 无 JVM）"
      fi
      t0=$SECONDS
      for (( s = i; s <= end; s++ )); do
        is_selected $((s - 1)) || continue
        wid="$(printf 'SLOT-%04d' "$s")"
        ( run_slot "$wid" "$(slot_jar $((s - 1)))" "$s" ) &
        wave_ids+=("$wid")
      done
      wait
      if [ "${#wave_ids[@]}" -gt 0 ]; then
        local wf=0 wl=0
        read -r wf wl <<< "$(count_slot_rcs "${wave_ids[@]}")"
        write_round_json "$wf" "$wl" "$((SECONDS - t0))" "${wave_ids[@]}"
      fi
      i=$(( end + 1 )); w=$(( w + 1 ))
    done
  else
    # 真实模式：-j N 真并发（R3-4；N=1 退化为串行语义）。选中槽位清单（原编号序）按 N
    # 分块，一块 = 后台子壳任务表 + wait 全量收割；--limit/--wave 与并发正交（仅作用于
    # 「选择」，并发仅作用于「分块」，可任意组合）。
    # 线程安全：每槽位 .out/.rc/.cmd/.wd 均独立文件（.rc 即计数临时文件），父进程零并发
    # 写；summarize_failures 在 wait 之后串行读 .rc 统计，天然无竞态。
    local n_batches=$(( (n_sel + JOBS - 1) / JOBS ))
    log "真实模式: -j $JOBS 并发（选中 $n_sel 槽分 $n_batches 批；wave 布局见 slots.csv）"
    local -a chunk=()
    local idx b=0
    for idx in "${SELECTED_IDX[@]}"; do
      chunk+=("$idx")
      if [ "${#chunk[@]}" -ge "$JOBS" ]; then
        b=$((b + 1)); launch_batch "$b" "$n_batches" "${chunk[@]}"; chunk=()
      fi
    done
    if [ "${#chunk[@]}" -gt 0 ]; then
      b=$((b + 1)); launch_batch "$b" "$n_batches" "${chunk[@]}"
    fi
  fi
  # v10.0 红线 3 自检：全部后台批次/占位子壳 wait 收割后，不得残留后台任务
  local bg_left
  bg_left="$(jobs -p | grep -c . || true)"
  [ "$bg_left" -eq 0 ] || warn "红线 3 自检: 仍有 ${bg_left} 个后台任务未收割（应为 0，请核查）"
  # dry-run：把每槽位占位输出回显（即规定的 `echo "[MODPACK-SLOT] <jar> queued"`）；
  # 真实模式：并发完成后按编号顺序 per-slot rc 合并回显（并发完成顺序非确定，
  # 此为确定性全量视图；明细仍在各 .out/.rc）
  if [ "$DRY_RUN" -eq 1 ]; then
    cat "$SLOTS_DIR"/SLOT-*.out 2>/dev/null
  else
    merged_slot_report
  fi
}

# ---------------------------------------------------------------- FAILED 归纳
# 每槽位输出 grep gate 字面量（SA-2.11 gate_literals 契约优先；未落地 → 内置 grep -F）
summarize_failures() {
  load_gate_literals
  local out="$SUMMARY_DIR/failed_summary.txt"
  mkdir -p "$SUMMARY_DIR"
  local -a gargs=() rc_files=()
  local lit f
  for lit in "${GATE_LITERALS[@]}"; do gargs+=(-e "$lit"); done
  for f in "$SLOTS_DIR"/SLOT-*.rc; do [ -f "$f" ] && rc_files+=("$f"); done
  local failed=0 total=0 rcv id first_hit tag
  FAILED_EXPECTED=0; FAILED_NOENTRY=0; FAILED_NEEDS_FIX=0
  for f in ${rc_files[@]+"${rc_files[@]}"}; do
    total=$((total + 1))
    rcv="$(cat "$f" 2>/dev/null)"
    if [ "$rcv" != "0" ]; then
      failed=$((failed + 1))
      tag="$(slot_failure_tag "$(basename "$f" .rc)")"
      case "$tag" in
        *预期FAILED*) FAILED_EXPECTED=$((FAILED_EXPECTED + 1)) ;;
        *NO-ENTRYPOINT*) FAILED_NOENTRY=$((FAILED_NOENTRY + 1)) ;;
        *) FAILED_NEEDS_FIX=$((FAILED_NEEDS_FIX + 1)) ;;
      esac
    fi
  done
  {
    printf '=== FAILED 归纳 (top %d) | 槽位失败 %d/%d（预期FAILED:缺依赖 %d / NO-ENTRYPOINT %d / 需修复 %d） | literals: %s ===\n' \
      "$TOPN" "$failed" "$total" "$FAILED_EXPECTED" "$FAILED_NOENTRY" "$FAILED_NEEDS_FIX" "${GATE_LITERALS[*]}"
    if [ "$failed" -gt 0 ]; then
      printf -- '--- per-slot 失败明细（口径：预期FAILED:缺依赖 = depscan 预判缺依赖，不计入需修复；NO-ENTRYPOINT = nometa 服 Mod 单槽 RECOGNIZED_ISOLATED 常态，亦不计入需修复） ---\n'
      for f in ${rc_files[@]+"${rc_files[@]}"}; do
        rcv="$(cat "$f" 2>/dev/null)"
        [ "$rcv" = "0" ] && continue
        id="$(basename "$f" .rc)"
        tag="$(slot_failure_tag "$id")"
        first_hit="$(grep -hm1 -F "${gargs[@]}" "$SLOTS_DIR/${id}.out" 2>/dev/null | head -n 1 | cut -c1-160 | tr -d '\r')"
        printf '%s rc=%s%s  %s\n     first-hit: %s\n' \
          "$id" "$rcv" "${tag:+ $tag}" "$(slot_name_by_id "$id")" "${first_hit:-<无字面量命中，见 .out 全文>}"
      done
    fi
    if compgen -G "$SLOTS_DIR/SLOT-*.out" > /dev/null; then
      printf -- '--- 字面量命中 top %d（跨槽位汇总） ---\n' "$TOPN"
      grep -hF "${gargs[@]}" "$SLOTS_DIR"/SLOT-*.out 2>/dev/null \
        | sed 's/^[[:space:]]*//' | cut -c1-200 | LC_ALL=C sort | uniq -c | sort -rn | head -n "$TOPN"
      printf -- '--- 退出码统计 ---\n'
      for f in ${rc_files[@]+"${rc_files[@]}"}; do cat "$f"; done \
        | LC_ALL=C sort | uniq -c | awk '{printf "  rc=%s ×%d\n", $2, $1}'
    fi
  } > "$out"
  cat "$out"
  EXECUTED_COUNT=$total
  FAILED_COUNT=$failed
  [ "$failed" -eq 0 ] || warn "有 $failed 个槽位退出码非 0（详见 $out）"
}

# ---------------------------------------------------------------- 清理
do_clean() {
  [ -d "$WORKBASE" ] || { log "无需清理（$WORKBASE 不存在）"; exit 0; }
  local dirs=()
  mapfile -t dirs < <(find "$WORKBASE" -mindepth 1 -maxdepth 1 -type d -name '20*' | LC_ALL=C sort)
  local total=${#dirs[@]} rm=0
  if [ "$KEEP" -ge "$total" ]; then
    log "共 $total 个历史目录，--keep $KEEP 全部保留，无需清理"
  else
    local d idx
    for idx in "${!dirs[@]}"; do
      [ "$(( idx + KEEP ))" -lt "$total" ] || continue
      d="${dirs[$idx]}"
      rm -rf -- "$d" && rm=1
    done
    [ "$rm" -eq 1 ] && log "已清理 $(( total - KEEP )) 个历史目录，保留最近 $KEEP 个（$WORKBASE）"
  fi
  exit 0
}

# ---------------------------------------------------------------- 资产预检（v10.1，SA-2.13）
# 只读资产检查（0 进程 / 0 JVM / 不写仓库）：
#   [1] modpacks/manifest.json（整合包语料清单）
#   [2] 各整合包资产：status=downloaded 的包逐项检查 modpacks/<slug>/mods/*.jar 或
#       manifest file 字段所指包文件（.mrpack 等；fetch_modpack.py 产物布局为
#       modpacks/<slug>/{<file>, index.json, mods/}）；unavailable-on-modrinth 仅计数
#       不参与判据（Modrinth 无该包 ≠ 资产丢失）
#   [3] versions/<host>/server-<host>.jar（host = 位置参数，缺省 1.20.1）
#   [4] dist/nexus-loader.jar
# 每项打印 OK/MISSING，末行 PREFLIGHT-PASS / PREFLIGHT-FAIL（missing=N）；返回 0/1。
# --preflight 模式 exit 0/2；真跑模式（非 dry-run）启动前自动调用同一预检，缺失即 exit 2
# 并打印重建命令（fail-closed：防语料/宿主被环境清除后盲跑）。cwd 必须为仓库根（入口已 cd）。
preflight_line() {  # $1=OK|MISSING|INFO $2=资产名 $3=详情（可空）
  printf '[PREFLIGHT] %-7s %s%s\n' "$1" "$2" "${3:+ — $3}"
}

print_rebuild_hints() {
  cat <<'EOS'
[PREFLIGHT] 重建命令（按缺失项补齐后重跑；均幂等可反复执行）：
  python3 scripts/fetch_modpack.py --budget 3500 --count 16     # [1][2] modpacks 语料（manifest + mrpack + mods/）
  bash scripts/fetch_deps_and_assets.sh --only host,mods        # [3] 宿主 server jar（+ mods 语料）
  bash scripts/build.sh                                          # [4] dist/nexus-loader.jar
EOS
}

# pack_asset_status <slug> <manifest-file字段> → stdout 命中详情；返回 0=OK 1=MISSING
# 判定优先级：mods/*.jar ≥1 → manifest file 所指包文件 → slug 目录下任意 *.mrpack（兜底）
pack_asset_status() {
  local slug="$1" file="$2" d="modpacks/$1"
  local njar=""
  if [ -d "$d/mods" ]; then
    njar="$(find "$d/mods" -maxdepth 1 -name '*.jar' -type f 2>/dev/null | wc -l | tr -d ' ')"
    if [ "${njar:-0}" -gt 0 ]; then
      printf 'mods/ %s jars' "$njar"
      return 0
    fi
  fi
  if [ -n "$file" ] && [ -f "$d/$file" ]; then
    printf 'file %s' "$file"
    return 0
  fi
  local mr=""
  mr="$(find "$d" -maxdepth 1 -name '*.mrpack' -type f 2>/dev/null | head -n 1)"
  if [ -n "$mr" ]; then
    printf 'mrpack %s' "$(basename "$mr")"
    return 0
  fi
  return 1
}

run_preflight() {  # → PREFLIGHT_MISSING/PREFLIGHT_ITEMS；返回 0=PASS 1=FAIL
  PREFLIGHT_MISSING=0
  PREFLIGHT_ITEMS=0
  local ok=0 miss=0
  printf '=== PREFLIGHT modpack_test_runner v10.2 (host=%s) — 只读资产检查，不启动任何进程 ===\n' "$HOST"

  # ---- [1] modpacks/manifest.json
  if [ -f modpacks/manifest.json ]; then
    preflight_line OK modpacks/manifest.json
    ok=$((ok + 1))
  else
    preflight_line MISSING modpacks/manifest.json "fetch_modpack.py 未跑或语料被环境清除"
    miss=$((miss + 1))
  fi

  # ---- [2] 各整合包资产（manifest 可解析时逐包；解析失败计 1 项 MISSING）
  local -a packs=()
  local n_dl=0 n_unavail=0 mf_scan_done=0 row st slug file detail
  if [ -f modpacks/manifest.json ]; then
    if ! command -v python3 >/dev/null 2>&1; then
      preflight_line MISSING modpacks/manifest.json "无 python3，无法解析逐包资产"
      miss=$((miss + 1))
    else
      mapfile -t packs < <(python3 - modpacks/manifest.json <<'PY'
import json, sys
try:
    m = json.load(open(sys.argv[1]))
except Exception as e:
    print("ERR\t\tmanifest 不可解析: %s" % e)
    raise SystemExit
for p in m.get("packs", []):
    st = p.get("status", "")
    if st == "downloaded":
        print("DL\t%s\t%s" % (p.get("slug", ""), p.get("file", "")))
    else:
        print("NA\t%s\t%s" % (p.get("slug", ""), st))
PY
      )
      mf_scan_done=1
      for row in ${packs[@]+"${packs[@]}"}; do
        st=""; slug=""; file=""
        IFS=$'\t' read -r st slug file <<< "$row"
        case "$st" in
          NA)  n_unavail=$((n_unavail + 1)) ;;
          ERR) mf_scan_done=0
              preflight_line MISSING modpacks/manifest.json "$file"
              miss=$((miss + 1)) ;;
          DL)  n_dl=$((n_dl + 1))
              detail=""
              if detail="$(pack_asset_status "$slug" "$file")"; then
                preflight_line OK "modpacks/$slug" "$detail"
                ok=$((ok + 1))
              else
                preflight_line MISSING "modpacks/$slug" "无 mods/*.jar、无 ${file:-<file>}、无 *.mrpack"
                miss=$((miss + 1))
              fi ;;
        esac
      done
      # 语料空壳：manifest 存在但无 status=downloaded 包（unavailable 不可装载）→ 判据失败
      if [ "$mf_scan_done" -eq 1 ] && [ "$n_dl" -eq 0 ]; then
        preflight_line MISSING "modpacks/ 语料" "manifest 无 status=downloaded 包（unavailable-on-modrinth $n_unavail 个）"
        miss=$((miss + 1))
      fi
    fi
  fi
  if [ "$n_unavail" -gt 0 ]; then
    preflight_line INFO "modpacks/ 语料" "unavailable-on-modrinth $n_unavail 个（不参与判据）"
  fi

  # ---- [3] versions/<host>/server-<host>.jar
  local srv="versions/$HOST/server-$HOST.jar"
  if [ -f "$srv" ]; then
    preflight_line OK "$srv" "$(stat -c%s "$srv") 字节"
    ok=$((ok + 1))
  else
    preflight_line MISSING "$srv" "host=$HOST；现有宿主目录: $(find versions -maxdepth 1 -mindepth 1 -type d -printf '%f ' 2>/dev/null)"
    miss=$((miss + 1))
  fi

  # ---- [4] dist/nexus-loader.jar
  if [ -f dist/nexus-loader.jar ]; then
    preflight_line OK dist/nexus-loader.jar "$(stat -c%s dist/nexus-loader.jar) 字节 + dist/lib/*.jar ×$(find dist/lib -maxdepth 1 -name '*.jar' 2>/dev/null | wc -l | tr -d ' ')"
    ok=$((ok + 1))
  else
    preflight_line MISSING dist/nexus-loader.jar "先构建（bash scripts/build.sh）"
    miss=$((miss + 1))
  fi

  PREFLIGHT_MISSING=$miss
  PREFLIGHT_ITEMS=$((ok + miss))
  if [ "$miss" -eq 0 ]; then
    printf 'PREFLIGHT-PASS items=%d missing=0 host=%s\n' "$PREFLIGHT_ITEMS" "$HOST"
    return 0
  fi
  printf 'PREFLIGHT-FAIL items=%d missing=%d host=%s\n' "$PREFLIGHT_ITEMS" "$miss" "$HOST"
  print_rebuild_hints
  return 1
}

# ---------------------------------------------------------------- 旧 v8 流程（--legacy-fetch 完整保留）
legacy_fetch_flow() {
  echo "=== LEGACY v8 FETCH+BOOT FLOW (host=$HOST) — 真实测试由主代理统一调度 ==="
  local JDK_CAND
  for JDK_CAND in "${JDK:-}" /home/z/my-project/tools/jdk21 /home/z/my-project/jdk21; do
    [ -n "$JDK_CAND" ] && [ -x "$JDK_CAND/bin/java" ] && export JDK="$JDK_CAND" && break
  done
  [ -x "$JDK/bin/java" ] || die "未找到 JDK（期望 /home/z/my-project/tools/jdk21/bin/java）"
  mkdir -p modpacks results logs
  if [ ! -f modpacks/manifest.json ]; then
    python3 scripts/fetch_modpack.py --budget 3500 --count 16 || true
  fi
  python3 - "$HOST" <<'PY' > modpacks/boot_verdicts.jsonl 2>&1
import json, os, subprocess, sys, time

root = os.getcwd()
host = sys.argv[1]
manifest = json.load(open(os.path.join(root, "modpacks", "manifest.json")))
ready = [p for p in manifest["packs"] if p.get("status") == "downloaded" and p.get("mods_extracted", 0) > 0]
print("packs ready to boot: %d (of %d candidates)" % (len(ready), len(manifest["packs"])))

for pack_no, pack in enumerate(ready, 1):
    t0_pack = time.time()   # v10.0：per-round 耗时（round_<N>.json elapsed_s）
    slug = pack["slug"]
    pack_dir = os.path.join(root, "modpacks", slug)
    mods_src = os.path.join(pack_dir, "mods")
    stage = os.path.join(root, "modpacks", "_stage")
    os.makedirs(stage, exist_ok=True)
    for sub in ("mods", "plugins"):
        d = os.path.join(stage, sub)
        os.makedirs(d, exist_ok=True)
        for f in os.listdir(d):
            os.remove(os.path.join(d, f))
    n = 0
    for f in sorted(os.listdir(mods_src)):
        if f.endswith(".jar"):
            os.link(os.path.join(mods_src, f), os.path.join(stage, "mods", f))
            n += 1
    print("=== PACK %s: %d mods (from %s) host=%s ===" % (slug, n, pack["file"], host))

    server_dir = os.path.join(stage, "server")
    os.makedirs(server_dir, exist_ok=True)
    import shutil
    shutil.copyfile(os.path.join(root, "versions", host, "server-%s.jar" % host),
                    os.path.join(server_dir, "server.jar"))
    open(os.path.join(server_dir, "eula.txt"), "w").write("eula=true\n")
    open(os.path.join(server_dir, "server.properties"), "w").write(
        "online-mode=false\nserver-port=25575\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\nview-distance=3\nsimulation-distance=3\n"
        "max-players=5\nmotd=modpack %s\nmax-tick-time=180000\nsync-chunk-writes=false\n" % slug)
    open(os.path.join(server_dir, "BASE_VERSION"), "w").write(host + "\n")
    for w in ("world", "world_nether", "world_the_end", "libraries", "logs", "usercache.json"):
        p = os.path.join(server_dir, w)
        if os.path.isdir(p):
            shutil.rmtree(p)
        elif os.path.isfile(p):
            os.remove(p)

    props = [
        "-Xmx2600M", "-XX:MaxMetaspaceSize=900m",
        "-Dnexus.home=" + stage,
        "-Dnexus.side=server",
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.net=ALL-UNNAMED",
        "-javaagent:" + os.path.join(root, "dist", "nexus-loader.jar"),
    ]
    out = open(os.path.join(pack_dir, "boot.log"), "w")
    proc = subprocess.Popen([os.path.join(os.environ.get("JDK", "/home/z/my-project/tools/jdk21"), "bin", "java")]
                            + props + ["-jar", "server.jar", "nogui"],
                            cwd=server_dir, stdout=out, stderr=subprocess.STDOUT,
                            stdin=subprocess.DEVNULL)
    # 红线 3（v10.0 加固）：Popen 后必须 while+sleep(3s) 轮询至 "Done (" /
    # NEXUS-ROUND-SUMMARY / crash 标记 / 进程退出 之一（带 deadline），禁止 nohup 后直接返回。
    def crash_marked(text):
        return ('Exception in thread "main"' in text) or ("LinkageError" in text[:8000])

    done = False
    deadline = time.time() + 600
    while time.time() < deadline:
        if proc.poll() is not None:
            break
        try:
            with open(os.path.join(pack_dir, "boot.log"), errors="replace") as f:
                body = f.read()
            if "Done (" in body:
                done = True
                break
            if crash_marked(body):
                print("   crash 标记命中 boot.log → 提前终止 Done 轮询（本轮判 FAILED）")
                break
        except FileNotFoundError:
            pass
        time.sleep(3)
    probed = False
    if done:
        deadline2 = time.time() + 300
        while time.time() < deadline2:
            if proc.poll() is not None:
                break
            try:
                with open(os.path.join(stage, "nexus-loader.log"), errors="replace") as f:
                    body = f.read()
                if "NEXUS-ROUND-SUMMARY" in body:
                    probed = True
                    break
            except FileNotFoundError:
                pass
            try:
                with open(os.path.join(pack_dir, "boot.log"), errors="replace") as f:
                    if crash_marked(f.read()):
                        print("   crash 标记命中 boot.log → 提前终止 SUMMARY 轮询")
                        break
            except FileNotFoundError:
                pass
            time.sleep(3)
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(15)
        except subprocess.TimeoutExpired:
            proc.kill()
    out.close()

    boot_log = open(os.path.join(pack_dir, "boot.log"), errors="replace").read()
    loader_log = ""
    try:
        loader_log = open(os.path.join(stage, "nexus-loader.log"), errors="replace").read()
    except FileNotFoundError:
        pass
    import re
    def count(marker, text):
        return len(re.findall(marker, text))
    loaded = count(r'"verdict": "NEXUS_LOADED"', loader_log) or count(r'verdict=NEXUS_LOADED', loader_log)
    functional = count(r'"verdict": "FUNCTIONAL_VERIFIED"', loader_log)
    failed = count(r'"verdict": "FAILED_DIAGNOSED"', loader_log)
    isolated = count(r'"verdict": "RECOGNIZED_ISOLATED"', loader_log) + count(r'"verdict": "ISOLATED_PROBED"', loader_log)
    crash = "Exception in thread \"main\"" in boot_log or "LinkageError" in boot_log[:8000]
    verdict = dict(slug=slug, mods=n, done=done, probed=probed,
                    nexus_loaded=loaded, functional=functional,
                    failed_diagnosed=failed, isolated=isolated,
                    crashed_before_done=crash and not done,
                    verdict="REACHED_DONE" if done else "BOOT_FAILED")
    with open(os.path.join(pack_dir, "verdict.json"), "w") as f:
        json.dump(verdict, f, indent=1, ensure_ascii=False)
    # v10.0（SA-1.14）：每整合包 boot = 1 轮 → results/modpack/round_<N>.json
    # （verdict=PASS 当且仅当 reached Done；functional/failed 为 loader 判定计数）
    elapsed = int(time.time() - t0_pack)
    rd = os.path.join(root, "results", "modpack")
    os.makedirs(rd, exist_ok=True)
    with open(os.path.join(rd, "round_%d.json" % pack_no), "w") as f:
        json.dump(dict(round=pack_no, slug=slug,
                       verdict="PASS" if done else "FAILED",
                       functional=functional, failed=failed, elapsed_s=elapsed,
                       mode="legacy-fetch", legacy_verdict=verdict["verdict"],
                       mods=n, probed=probed,
                       crashed_before_done=bool(crash and not done)),
                  f, indent=1, ensure_ascii=False)
    print("   verdict: %s (done=%s probed=%s loaded=%d failed=%d isolated=%d, round_%d %ds)"
          % (verdict["verdict"], done, probed, loaded, failed, isolated, pack_no, elapsed))
PY

  # v10.0（SA-1.14）：汇总阶段读回 per-round JSON，打印 MODPACK-SUMMARY 行；任一轮
  # verdict=FAILED → python exit 1 → legacy 流程非零退出（传递到脚本退出码）
  local legacy_rc=0
  python3 - <<'PY' || legacy_rc=$?
import glob, json, os, re, sys

def rnum(p):
    m = re.search(r"round_(\d+)\.json$", p)
    return int(m.group(1)) if m else 0

rows = [json.load(open(f)) for f in sorted(glob.glob("modpacks/*/verdict.json"))]
manifest = json.load(open("modpacks/manifest.json"))
unavailable = [p for p in manifest["packs"] if p.get("status") not in ("downloaded",)]
summary = dict(total_candidates=len(manifest["packs"]),
               downloaded=len([p for p in manifest["packs"] if p.get("status") == "downloaded"]),
               booted=[r for r in rows if r.get("done")],
               failed=[r for r in rows if not r.get("done")],
               unavailable=[dict(slug=p["slug"], status=p.get("status")) for p in unavailable],
               rows=rows)
rounds = [json.load(open(f)) for f in sorted(glob.glob("results/modpack/round_*.json"), key=rnum)]
round_failed = [r for r in rounds if r.get("verdict") == "FAILED"]
summary["rounds"] = len(rounds)
summary["round_failed"] = len(round_failed)
with open("results/modpacks_summary.json", "w") as f:
    json.dump(summary, f, indent=1, ensure_ascii=False)
print("=== MODPACK SUMMARY: %d booted / %d downloaded / %d unavailable-or-over-budget ==="
      % (len(summary["booted"]), summary["downloaded"], len(summary["unavailable"])))
for r in rows:
    print("  %-32s %-12s mods=%-4d loaded=%-4d failed=%d"
          % (r["slug"], r["verdict"], r["mods"], r["nexus_loaded"], r["failed_diagnosed"]))
print("MODPACK-SUMMARY mode=legacy-fetch rounds=%d round_failed=%d functional=%d failed=%d"
      % (len(rounds), len(round_failed),
         sum(r.get("functional", 0) for r in rounds),
         sum(r.get("failed", 0) for r in rounds)))
sys.exit(1 if round_failed else 0)
PY
  echo "=== LEGACY MODPACK TEST RUNNER COMPLETE ==="
  if [ "$legacy_rc" -ne 0 ]; then
    warn "legacy: 存在 FAILED 轮次（round_failed>0）→ exit 1（详见 results/modpack/round_*.json）"
  fi
  return "$legacy_rc"
}

# ---------------------------------------------------------------- 主流程
main() {
  echo "=== NEXUS MODPACK TEST RUNNER v10.2 (host=$HOST mode=$( [ $DRY_RUN -eq 1 ] && echo dry-run || echo real ) slots-j=$JOBS) ==="
  log "输出目录: $STAMPDIR"
  RUN_T0=$SECONDS   # v10.0：MODPACK-SUMMARY 总耗时起点
  printf '%s\n' "$STAMPDIR" > "$WORKBASE/LATEST"

  detect_extractor
  log "解包器探测: EXTRACT_MODE=$EXTRACT_MODE"

  local tmp_manifest="$STAMPDIR/manifest.tmp"
  : > "$tmp_manifest"
  local volume_ok=0

  # ---- 输入 1: 已解包 mods 目录模式（跳过 7z 解包）
  if [ -n "$MODS_DIR" ]; then
    [ -d "$MODS_DIR" ] || die "--mods-dir 不存在: $MODS_DIR"
    log "--mods-dir 模式: 递归清点 $MODS_DIR"
    build_manifest_src "$MODS_DIR" "mods-dir" 1 "$tmp_manifest"
  else
    # ---- 输入 2: 分卷 7z 模式
    if find_volumes "$VOLUMES"; then
      log "发现分卷: $(basename "${VOL_LIST[0]}") .. $(basename "${VOL_LIST[-1]}")（共 $VOL_COUNT 卷, $(human_size "$VOL_TOTAL_BYTES")）"
      if [ "$EXTRACT_MODE" = "none" ]; then
        print_degraded_notice
        warn "分卷 $(basename "$VOL_BASE").001..$(printf '%03d' "$VOL_COUNT") 本轮未解包，未进入清单（提供 --mods-dir 或安装 py7zr/7z 后重跑）"
      else
        if merge_and_extract "$EXTRACT_DIR"; then
          volume_ok=1
          build_manifest_src "$EXTRACT_DIR" "modpack.7z" 1 "$tmp_manifest"
          expand_nested_packs "$tmp_manifest"
        else
          print_degraded_notice
          err "分卷解包失败 → 降级为仅单模组清单"
        fi
      fi
    else
      [ -n "$MODS_DIR" ] || warn "未发现 *.7z.001 分卷（探测目录: ${VOLUMES:-$UPLOAD_DEFAULT}）"
    fi
    # ---- 输入 3: upload/ 顶层单模组（分卷同目录；非递归，避免误收崩溃报告/仓库快照）
    local standalone_dir="$UPLOAD_DEFAULT"
    [ -n "$VOL_DIR" ] && standalone_dir="$VOL_DIR"
    if [ -d "$standalone_dir" ]; then
      log "单模组清点: $standalone_dir（顶层）"
      build_manifest_src "$standalone_dir" "standalone" 0 "$tmp_manifest"
    fi
  fi

  # ---- 清单定稿（排序 + sha8 去重）
  SEEN_SHA=()
  finalize_manifest "$tmp_manifest"
  {
    printf 'name,size,sha8,source,kind,path,dup\n'
    local r
    for r in "${MANIFEST_ROWS[@]:-}"; do [ -n "$r" ] && printf '%s\n' "$r"; done
    for r in "${DUP_ROWS[@]:-}"; do [ -n "$r" ] && printf '%s\n' "$r"; done
  } > "$MANIFEST_CSV"
  rm -f "$tmp_manifest"
  log "清单: ${#MANIFEST_ROWS[@]} 个模组条目, ${#DUP_ROWS[@]} 个 sha8 重复项 → $MANIFEST_CSV"

  # ---- depscan 前置分析（R4-6，R3-14 REQUESTS#1 落地）：纯静态扫描，恒不改变退出码
  if [ "$DEPSCAN" -eq 1 ]; then
    depscan_manifest
  fi

  if [ "${#MANIFEST_ROWS[@]}" -eq 0 ]; then
    err "清单为空（无可用输入）。分卷模式需 7z/py7zr；或提供 --mods-dir <已解包目录>。"
    if [ -z "$MODS_DIR" ]; then
      print_degraded_notice
      print_modpack_dir_hints   # v10.2（SA-4.16）：枚举 modpacks/<slug>/mods 给出单包冒烟命令（纯提示）
    fi
    exit 2
  fi

  # ---- 槽位规划 + 计划表 + 选择过滤
  plan_slots
  select_slots

  # ---- 模式说明 + 前置检查（dry-run ⇒ 占位命令 echo，绝不启动 JVM）
  if [ "$DRY_RUN" -eq 1 ]; then
    [ -n "$VERIFY_CMD" ] && warn "dry-run 忽略 --verify-cmd（占位命令仅打印排队行，不启动任何 JVM）"
    log "dry-run: 槽位仅占位排队（echo），不启动任何 JVM"
  else
    prepare_real_mode
    if [ -n "$VERIFY_CMD" ]; then
      log "真实模式: 每槽位执行 template: $VERIFY_CMD"
    else
      log "真实模式: 缺省验证入口（nexus 内核单模组探测 ClientHarness，参数逐字取自 master_v8 [8/8]）"
    fi
    log "单槽位超时 ${SLOT_TIMEOUT}s（--slot-timeout 可调，0=不限）"
  fi
  # 真实模式：跑前 ClientHarness 进程基线快照（收尾差分，其他实例 JVM 不计入本轮）
  local harness_base=""
  if [ "$DRY_RUN" -eq 0 ]; then
    harness_base="$(list_harness_pids)"
    if [ -n "$harness_base" ]; then
      log "进程基线快照: 外部 ClientHarness 进程 $(printf '%s\n' "$harness_base" | wc -l | tr -d ' ') 个已存在（不计入本轮残留）"
    fi
  fi
  execute_slots
  if [ "$DRY_RUN" -eq 0 ]; then
    check_process_cleanup "$harness_base"
  fi

  # ---- FAILED 归纳
  summarize_failures

  # ---- 汇总
  {
    printf '=== RUN SUMMARY ===\n'
    printf 'mode=%s host=%s extractor=%s jobs=%d\n' \
      "$( [ $DRY_RUN -eq 1 ] && echo dry-run || echo real )" "$HOST" "$EXTRACT_MODE" "$JOBS"
    printf 'volumes=%d(%s) mods-dir=%s\n' "$VOL_COUNT" \
      "$( [ $volume_ok -eq 1 ] && echo extracted || echo not-extracted )" "${MODS_DIR:-none}"
    printf 'manifest_entries=%d duplicates=%d slots=%d waves=%d\n' \
      "${#MANIFEST_ROWS[@]}" "${#DUP_ROWS[@]}" "$SLOT_COUNT" "$(( (SLOT_COUNT + JOBS - 1) / JOBS ))"
    if [ -n "$DEPSCAN_LINE1" ]; then
      printf 'depscan: %s\n' "$DEPSCAN_LINE1"
      printf 'depscan: %s\n' "$DEPSCAN_LINE2"
    fi
    if [ "$DRY_RUN" -eq 1 ]; then
      printf 'dry_run_jvm_started=0（本轮基础设施建设；真实测试由主代理统一调度）\n'
    else
      printf 'selected=%d/%d (limit=%s wave=%s) executed=%d functional=%d failed=%d (预期FAILED:缺依赖=%d NO-ENTRYPOINT=%d needs_fix=%d)\n' \
        "${#SELECTED_IDX[@]}" "$SLOT_COUNT" "$LIMIT" "$WAVE_ONLY" \
        "$EXECUTED_COUNT" "$(( EXECUTED_COUNT - FAILED_COUNT ))" "$FAILED_COUNT" \
        "$FAILED_EXPECTED" "$FAILED_NOENTRY" "$FAILED_NEEDS_FIX"
      printf 'verify=%s\n' "${VERIFY_CMD:-<default: nexus.load.ClientHarness 单模组探测>}"
      printf 'jvm_slots=%d parallel_j=%d slot_timeout=%ss\n' \
        "$EXECUTED_COUNT" "$JOBS" "$SLOT_TIMEOUT"
      printf 'process_cleanup_leftover_clientharness=%d\n' "$CLEANUP_LEFTOVER"
    fi
    printf 'stamp_dir=%s\n' "$STAMPDIR"
    # v10.0（SA-1.14）：全部轮次结束打印 MODPACK-SUMMARY 行（任一轮 FAILED → 非零退出）
    printf 'MODPACK-SUMMARY mode=%s rounds=%d round_failed=%d functional=%d failed=%d elapsed=%ds rounds_dir=%s\n' \
      "$( [ $DRY_RUN -eq 1 ] && echo dry-run || echo real )" "$ROUND_SEQ" "$ROUND_FAILED_TOTAL" \
      "$(( EXECUTED_COUNT - FAILED_COUNT ))" "$FAILED_COUNT" "$((SECONDS - RUN_T0))" "$ROUNDS_DIR"
  } | tee "$STAMPDIR/summary.txt"
  log "完成: 结果目录 $STAMPDIR（LATEST 指针已更新）"
  # V9.2 红线 5 同构：真实模式存在失败槽位 → 非零退出（dry-run 保持恒 0 占位语义）
  # R5-12（R4-6 REQUESTS#5）：--depscan-strict 门禁优先（B/F 非空 → exit 3，
  # fail-closed：strict 而无 depscan 数据亦 exit 3）；其次真跑失败槽位 exit 1。
  if [ "$DEPSCAN_STRICT" -eq 1 ]; then
    if [ ! -s "$STAMPDIR/depscan.json" ]; then
      warn "--depscan-strict：depscan 数据缺失（depscan.json 未产出）→ exit 3（fail-closed）"
      exit 3
    elif [ "$DEPSCAN_BF_TOTAL" -gt 0 ]; then
      warn "--depscan-strict 门禁：depscan B/F 清单非空（missing_deps+beta_class_refs=$DEPSCAN_BF_TOTAL）→ exit 3（详见 $STAMPDIR/depscan.txt）"
      exit 3
    fi
  fi
  if [ "$DRY_RUN" -eq 0 ] && { [ "$FAILED_COUNT" -gt 0 ] || [ "$ROUND_FAILED_TOTAL" -gt 0 ]; }; then
    warn "真实模式存在 $FAILED_COUNT 个失败槽位 / $ROUND_FAILED_TOTAL 个 FAILED 轮次（预期FAILED:缺依赖 $FAILED_EXPECTED / NO-ENTRYPOINT $FAILED_NOENTRY / 需修复 $FAILED_NEEDS_FIX）→ exit 1（详见 $SUMMARY_DIR/failed_summary.txt 与 $ROUNDS_DIR/round_*.json）"
    exit 1
  fi
}

# ---------------------------------------------------------------- 入口
parse_args "$@"

if [ "$CLEAN" -eq 1 ]; then
  do_clean
fi

# v10.0（SA-1.14）：先定位仓库根（per-round 结果/单实例锁/相对 --out 均以仓库根为基准），
# 再加单实例锁——修复旧版 --out 相对路径时 STAMPDIR 创建目录与写入目录不一致的隐患。
cd "$(dirname "$0")/.." || die "无法定位仓库根"
REPO_ROOT="$(pwd)"
ROUNDS_DIR="$REPO_ROOT/results/modpack"

# v10.1（SA-2.13）：--preflight 只读资产预检——锁前退出（不建锁、不建时间戳目录、
# 不清理 round_*.json、不启动任何进程）；exit 0=PASS / 2=FAIL。与其他运行模式互斥（优先）。
if [ "$PREFLIGHT" -eq 1 ]; then
  if run_preflight; then
    exit 0
  fi
  exit 2
fi

# 单实例锁（v10.0：flock results/modpack.lock，覆盖主流程与 --legacy-fetch；防止两个实例
# 同时解包/写 /tmp/nexus_modpack 或交叉写 results/modpack。--clean 已在锁前退出，不受影响）
if command -v flock >/dev/null 2>&1; then
  mkdir -p "$ROUNDS_DIR" || die "无法创建 $ROUNDS_DIR"
  exec 9>"$REPO_ROOT/results/modpack.lock"
  flock -n 9 || die "另一 modpack_test_runner 实例正在运行（锁: $REPO_ROOT/results/modpack.lock）"
fi

# v10.1（SA-2.13）：真跑模式（非 dry-run 主流程与 --legacy-fetch）启动前自动跑同一预检；
# 任一资产 MISSING → exit 2（重建命令随 PREFLIGHT-FAIL 输出），不启动任何 JVM/服务端。
# dry-run 不预检（0 JVM 占位、rc 恒 0 语义不变）；位于 round_*.json 清理之前，预检失败
# 不破坏上一轮 per-round 结果。
if [ "$DRY_RUN" -eq 0 ] || [ "$LEGACY_FETCH" -eq 1 ]; then
  if ! run_preflight; then
    err "真跑前置预检失败（missing=$PREFLIGHT_MISSING）→ exit 2；按上方重建命令补齐资产后重跑"
    exit 2
  fi
fi

# v10.0：per-round JSON 每次运行重写全套（单实例锁内清理上一轮 round_*.json，幂等）
mkdir -p "$ROUNDS_DIR" || die "无法创建 $ROUNDS_DIR"
rm -f -- "$ROUNDS_DIR"/round_*.json
log "per-round 结果目录: $ROUNDS_DIR（上一轮 round_*.json 已清理）"

if [ "$LEGACY_FETCH" -eq 1 ]; then
  legacy_fetch_flow
  exit $?
fi

# 时间戳目录（幂等：重复运行输出到新时间戳目录；同秒冲突追加 PID）
STAMP="$(date +%Y%m%d_%H%M%S)"
while [ -e "$WORKBASE/$STAMP" ]; do STAMP="${STAMP}_$$"; done
STAMPDIR="$WORKBASE/$STAMP"
EXTRACT_DIR="$STAMPDIR/extracted"
SLOTS_DIR="$STAMPDIR/slots"
SUMMARY_DIR="$STAMPDIR/summary"
MANIFEST_CSV="$STAMPDIR/manifest.csv"
SLOTS_CSV="$STAMPDIR/slots.csv"
mkdir -p "$STAMPDIR" "$SLOTS_DIR" "$SUMMARY_DIR" || die "无法创建 $STAMPDIR"

LOG="$STAMPDIR/run.out"
if main "$@" 2>&1 | tee -a "$LOG"; then
  rc=0
else
  rc=${PIPESTATUS[0]}
fi
sleep 0.3
exit "$rc"
