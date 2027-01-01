#!/usr/bin/env bash
# modpack_test_runner.sh v9 — 极限整合包测试 Runner（分卷 7z / 已解包 mods / 并发槽位）。
#
# v9 变更（R1-14，SA-1.14）：
#   * 新增 --dry-run：只做清单准备与槽位规划，绝不启动任何 JVM。
#   * 分卷合并解包：mods.7z.001..NNN → cat 合并（或 7z x 原生分卷）→ 解包到
#     /tmp/nexus_modpack/<stamp>/extracted/（绝不解到仓库内）。
#   * 解包器自动探测：7z > 7za > 7zr > p7zip > python3 py7zr > 无（降级模式）。
#     无任何解包器时打印清晰降级说明，要求 --mods-dir <已解包目录> 或安装 py7zr/p7zip。
#   * --mods-dir <path>：已解包 mods 目录模式（跳过 7z 分卷解包）。
#   * 槽位规划：-j <N> 并发（默认 4）；每槽位 = 1 个模组 jar 加载验证单元。
#     验证入口由主代理后续提供（--verify-cmd）；本轮默认占位命令
#     `echo "[MODPACK-SLOT] <jar> queued"`（不启动 JVM）。
#   * FAILED 归纳：收集槽位输出，grep VerifyError/APPLICATION_ERROR/Exception，top-N 摘要。
#   * 幂等与清理：每次运行输出到新时间戳目录 /tmp/nexus_modpack/<stamp>/；
#     --clean 清理历史目录（--keep N 保留最近 N 个，默认 5，0=全清）。
#   * 兼容旧接口：`bash scripts/modpack_test_runner.sh [hostVersion]` 位置参数继续有效；
#     旧的 Modrinth fetch + 真实服务端 boot 流程完整保留于 --legacy-fetch（真实测试由主代理统一调度）。
#
# 用法：
#   bash scripts/modpack_test_runner.sh --dry-run                       # 分卷探测 + 解包 + 清单 + 槽位计划（无 JVM）
#   bash scripts/modpack_test_runner.sh --dry-run --mods-dir <dir>      # 已解包 mods 目录模式
#   bash scripts/modpack_test_runner.sh --dry-run -j 8 --top 20          # 并发/摘要参数
#   bash scripts/modpack_test_runner.sh --verify-cmd '<验证入口> <args>' # 真实模式（主代理调度时使用）
#   bash scripts/modpack_test_runner.sh --clean --keep 2                 # 清理 /tmp/nexus_modpack 历史目录
#   bash scripts/modpack_test_runner.sh --legacy-fetch 1.20.1            # 旧 v8 fetch+boot 流程（真实测试）
#
# 测试钩子（仅用于验证降级路径）：MODPACK_RUNNER_NO_PY7ZR=1 视为 py7zr 不存在。
set -uo pipefail

# ---------------------------------------------------------------- 常量与全局
UPLOAD_DEFAULT="/home/z/my-project/upload"
WORKBASE_DEFAULT="/tmp/nexus_modpack"
DRY_RUN=0
MODS_DIR=""
VOLUMES=""
JOBS=4
TOPN=10
CLEAN=0
KEEP=5
NESTED_PACKS=1          # 1=展开 7z 内嵌套整合包 zip（mods/*.jar → 槽位）；--no-nested 关闭
WORKBASE="$WORKBASE_DEFAULT"
VERIFY_CMD=""
LEGACY_FETCH=0
KEEP_MERGED=0
HOST="1.20.1"          # 旧接口：位置参数 hostVersion
VOL_COUNT=0            # --mods-dir 模式下 find_volumes 不执行，保持 0
VOL_DIR=""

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
  sed -n '2,28p' "$0" | sed 's/^# \{0,1\}//'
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
      --keep-merged)  KEEP_MERGED=1 ;;
      --no-nested)   NESTED_PACKS=0 ;;
      --legacy-fetch) LEGACY_FETCH=1 ;;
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

# 嵌套整合包展开：7z 解包出的顶层 zip（如 Beta 1.7.4 整合包）内含 mods/*.jar，
# 展开到 <stamp>/extracted/__nested__/<包名>/ 并把内层 mods jar 记入清单（原 zip 不再作为槽位）。
# 仅展开 source=modpack.7z 的 zip；无内层 mods jar 的 zip（如 MITE/BTW 松散类分布）保持整体 1 槽位。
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
    mods_jars = []
    for n in names:
        nj = n.replace("\\", "/").lower()
        if nj.endswith(".jar") and ("/mods/" in nj or nj.startswith("mods/")):
            mods_jars.append(n)
    if not mods_jars:
        kept.append(line); continue          # 无内层 mods jar → 整包保持 1 槽位
    dest = os.path.join(nested_root, os.path.splitext(name)[0])
    try:
        os.makedirs(dest, exist_ok=True)
        with zipfile.ZipFile(path) as z:
            z.extractall(dest)
    except Exception as e:
        print("[WARN] 嵌套包解包失败 %s: %s" % (name, e)); kept.append(line); continue
    n_exp += 1
    print("[INFO] 嵌套整合包展开: %s → %d 个内层 mods jar" % (name, len(mods_jars)))
    for j in sorted(mods_jars):
        b = os.path.basename(j)
        if b.lower().startswith(SKIP_PAT):
            continue
        full = os.path.join(dest, j)
        try:
            appended.append("%s,%d,%s,modpack.7z,jar,%s" % (b, os.path.getsize(full), sha8(full), full))
        except OSError:
            pass

with open(tmp, "w", encoding="utf-8") as f:
    f.write("\n".join(kept + appended) + "\n")
print("[INFO] 嵌套展开完成: %d 个整合包, %d 个内层 mods jar 入清单" % (n_exp, len(appended)))
PY
}

human_size() { numfmt --to=iec --suffix=B "$1" 2>/dev/null || echo "${1}B"; }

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

# ---------------------------------------------------------------- 槽位执行
# dry-run 或未提供 --verify-cmd：仅占位命令（echo 排队行，不启动任何 JVM）
run_slot() {
  local id="$1" jar="$2"
  local out="$SLOTS_DIR/${id}.out"
  if [ "$DRY_RUN" -eq 1 ] || [ -z "$VERIFY_CMD" ]; then
    printf '[MODPACK-SLOT] %s queued\n' "$jar" > "$out"
  else
    # shellcheck disable=SC2086
    $VERIFY_CMD "$jar" > "$out" 2>&1
  fi
  printf '%s\n' "$?" > "$SLOTS_DIR/${id}.rc"
}

execute_slots() {
  [ "$SLOT_COUNT" -gt 0 ] || { log "无槽位可执行"; return 0; }
  local i=1 w=1 end s total_waves
  total_waves=$(( (SLOT_COUNT + JOBS - 1) / JOBS ))
  while [ "$i" -le "$SLOT_COUNT" ]; do
    end=$(( i + JOBS - 1 ))
    [ "$end" -gt "$SLOT_COUNT" ] && end=$SLOT_COUNT
    if [ "$DRY_RUN" -eq 1 ]; then
      log "wave $w/$total_waves: 占位排队 slot#$i..#$end（dry-run, 无 JVM）"
    else
      log "wave $w/$total_waves: 执行 slot#$i..#$end（verify-cmd: ${VERIFY_CMD:-<placeholder>}）"
    fi
    for (( s = i; s <= end; s++ )); do
      ( run_slot "$(printf 'SLOT-%04d' "$s")" "$(printf '%s' "${SLOTS[$((s-1))]}" | cut -d, -f6)" ) &
    done
    wait
    i=$(( end + 1 )); w=$(( w + 1 ))
  done
  # dry-run：把每槽位占位输出回显（即规定的 `echo "[MODPACK-SLOT] <jar> queued"`）
  if [ "$DRY_RUN" -eq 1 ]; then
    cat "$SLOTS_DIR"/SLOT-*.out 2>/dev/null
  fi
}

# ---------------------------------------------------------------- FAILED 归纳
summarize_failures() {
  local out="$SUMMARY_DIR/failed_summary.txt"
  mkdir -p "$SUMMARY_DIR"
  local failed=0
  if compgen -G "$SLOTS_DIR/SLOT-*.rc" > /dev/null; then
    failed=$(( $(cat "$SLOTS_DIR"/SLOT-*.rc | awk '$1!=0{n++} END{print n+0}') ))
  fi
  {
    printf '=== FAILED 归纳 (top %d) | 槽位失败 %d/%d ===\n' "$TOPN" "$failed" "$SLOT_COUNT"
    if compgen -G "$SLOTS_DIR/SLOT-*.out" > /dev/null; then
      grep -hE 'VerifyError|APPLICATION_ERROR|Exception' "$SLOTS_DIR"/SLOT-*.out 2>/dev/null \
        | sed 's/^[[:space:]]*//' | cut -c1-200 | LC_ALL=C sort | uniq -c | sort -rn | head -n "$TOPN"
    fi
  } > "$out"
  cat "$out"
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

for pack in ready:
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
    print("   verdict: %s (done=%s probed=%s loaded=%d failed=%d isolated=%d)"
          % (verdict["verdict"], done, probed, loaded, failed, isolated))
PY

  python3 - <<'PY'
import glob, json, os
rows = [json.load(open(f)) for f in sorted(glob.glob("modpacks/*/verdict.json"))]
manifest = json.load(open("modpacks/manifest.json"))
unavailable = [p for p in manifest["packs"] if p.get("status") not in ("downloaded",)]
summary = dict(total_candidates=len(manifest["packs"]),
               downloaded=len([p for p in manifest["packs"] if p.get("status") == "downloaded"]),
               booted=[r for r in rows if r.get("done")],
               failed=[r for r in rows if not r.get("done")],
               unavailable=[dict(slug=p["slug"], status=p.get("status")) for p in unavailable],
               rows=rows)
with open("results/modpacks_summary.json", "w") as f:
    json.dump(summary, f, indent=1, ensure_ascii=False)
print("=== MODPACK SUMMARY: %d booted / %d downloaded / %d unavailable-or-over-budget ==="
      % (len(summary["booted"]), summary["downloaded"], len(summary["unavailable"])))
for r in rows:
    print("  %-32s %-12s mods=%-4d loaded=%-4d failed=%d"
          % (r["slug"], r["verdict"], r["mods"], r["nexus_loaded"], r["failed_diagnosed"]))
PY
  echo "=== LEGACY MODPACK TEST RUNNER COMPLETE ==="
}

# ---------------------------------------------------------------- 主流程
main() {
  echo "=== NEXUS MODPACK TEST RUNNER v9 (host=$HOST mode=$( [ $DRY_RUN -eq 1 ] && echo dry-run || echo real ) slots-j=$JOBS) ==="
  log "输出目录: $STAMPDIR"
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

  if [ "${#MANIFEST_ROWS[@]}" -eq 0 ]; then
    err "清单为空（无可用输入）。分卷模式需 7z/py7zr；或提供 --mods-dir <已解包目录>。"
    [ -n "$MODS_DIR" ] || print_degraded_notice
    exit 2
  fi

  # ---- 槽位规划 + 计划表
  plan_slots

  # ---- 槽位执行（dry-run ⇒ 占位命令 echo，绝不启动 JVM）
  if [ "$DRY_RUN" -eq 1 ]; then
    [ -n "$VERIFY_CMD" ] && warn "dry-run 忽略 --verify-cmd（占位命令仅打印排队行，不启动任何 JVM）"
    log "dry-run: 槽位仅占位排队（echo），不启动任何 JVM"
  else
    if [ -z "$VERIFY_CMD" ]; then
      warn "未提供 --verify-cmd（主代理验证入口）：槽位以占位命令排队，不启动任何 JVM"
    else
      log "真实模式: 每槽位调用验证入口: $VERIFY_CMD <jar>"
    fi
  fi
  execute_slots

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
    printf 'stamp_dir=%s\n' "$STAMPDIR"
    printf 'dry_run_jvm_started=0（本轮基础设施建设；真实测试由主代理统一调度）\n'
  } | tee "$STAMPDIR/summary.txt"
  log "完成: 结果目录 $STAMPDIR（LATEST 指针已更新）"
}

# ---------------------------------------------------------------- 入口
parse_args "$@"

if [ "$CLEAN" -eq 1 ]; then
  do_clean
fi

if [ "$LEGACY_FETCH" -eq 1 ]; then
  cd "$(dirname "$0")/.." || die "无法定位仓库根"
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

# 并发互斥锁（防止两个实例同时解包/写 /tmp/nexus_modpack）
if command -v flock >/dev/null 2>&1; then
  exec 9>"$WORKBASE/runner.lock"
  flock -n 9 || die "另一 modpack_test_runner 实例正在运行（$WORKBASE/runner.lock）"
fi

cd "$(dirname "$0")/.." || die "无法定位仓库根"

LOG="$STAMPDIR/run.out"
if main "$@" 2>&1 | tee -a "$LOG"; then
  rc=0
else
  rc=${PIPESTATUS[0]}
fi
sleep 0.3
exit "$rc"
