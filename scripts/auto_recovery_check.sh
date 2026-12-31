#!/usr/bin/env bash
# =============================================================================
# auto_recovery_check.sh — NexusLoader V9.1 Step 0：沙箱回收后环境自愈自检
#
# 检测 /home/z/my-project/nexus-baseline 的 .git 与 src/ 完整性：
#   - 完整                 -> 输出「环境完整」
#   - .git 尚存但源码受损   -> origin 已配置时 git fetch origin + git reset --hard
#                             （只重置已跟踪文件，绝不 git clean——保护未跟踪资产
#                              data/component_pool、data/heavy_pool 与新脚本）
#   - .git 缺失/损坏        -> git clone 全量恢复（目标目录非空时克隆到临时目录再合并）
#
# PAT（GitHub Personal Access Token）读取顺序：$1（首位参数）> 环境变量 NEXUS_GIT_PAT。
# 红线：PAT 绝不硬编码、绝不写入任何文件 ——
#   - 认证经 GIT_CONFIG_COUNT/GIT_CONFIG_KEY_*/GIT_CONFIG_VALUE_* 环境变量注入
#     （git >= 2.31 的一次性配置；不会像 git clone -c 那样持久化进 .git/config，
#      也不进 origin URL）
#   - 全部 git 输出经 redact() 过滤 PAT 明文与其 base64 形态后才回显
#   - 恢复后扫描 .git/config，检出 PAT 立即剥离并告警（防历史遗留泄漏）
#
# 自检/恢复完成后调用 scripts/fetch_deps_and_assets.sh 重拉测试资产
# （资产缺失与 git 状态相互独立——沙箱回收只清 gitignored 的可重建资产，
#   因此「环境完整」时同样需要资产重拉；--no-fetch 可只做自检）。
#
# 用法：
#   bash scripts/auto_recovery_check.sh [PAT] [--no-fetch]
#        [--only host|mods|plugins|modpacks|mappings] [--budget MB]   # 透传给 fetch 脚本
# =============================================================================
set -uo pipefail

TARGET_DIR="${NEXUS_TARGET_DIR:-/home/z/my-project/nexus-baseline}"
REPO_HTTPS="https://github.com/fyttt7893/Project-Nexus-Singularity.git"

PAT="${NEXUS_GIT_PAT:-}"
FETCH=1
FETCH_ARGS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --no-fetch) FETCH=0 ;;
    --only|--budget)
      [ $# -ge 2 ] || { echo "FATAL: $1 需要值" >&2; exit 2; }
      FETCH_ARGS+=("$1" "$2"); shift ;;
    --force) FETCH_ARGS+=("$1") ;;
    -h|--help) sed -n '3,26p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) if [ -z "$PAT" ]; then PAT="$1"; else echo "FATAL: 无法识别的参数: $1" >&2; exit 2; fi ;;
  esac
  shift
done

log() { printf '[%s] RECOVERY %s\n' "$(date -u +%FT%TZ)" "$*"; }

redact() {  # 输出脱敏：PAT 明文与其 base64 形态一律替换后才输出
  local raw="${PAT:-}" b64="" args=()
  if [ -n "$raw" ]; then
    b64="$(printf 'x-access-token:%s' "$raw" | base64 -w0)"
    args=(-e "s|$raw|***PAT***|g")
    [ -n "$b64" ] && args+=(-e "s|$b64|***PAT-B64***|g")
  fi
  if [ ${#args[@]} -gt 0 ]; then sed "${args[@]}"; else cat; fi
}

git_auth() {  # git_auth <git args...>：临时凭据经 GIT_CONFIG_* 环境变量注入后执行 git
  if [ -n "$PAT" ]; then
    local b64; b64="$(printf 'x-access-token:%s' "$PAT" | base64 -w0)"
    GIT_CONFIG_COUNT=1 \
    GIT_CONFIG_KEY_0="http.https://github.com/.extraheader" \
    GIT_CONFIG_VALUE_0="Authorization: Basic $b64" \
      "$@" 2>&1 | redact
    return "${PIPESTATUS[0]}"
  fi
  "$@" 2>&1 | redact
  return "${PIPESTATUS[0]}"
}

# ---- 完整性判定：.git（HEAD/objects/refs）+ src/（非空且含 nexus 包根） ----
env_ok() {
  local bad=0
  if [ ! -f "$TARGET_DIR/.git/HEAD" ] || [ ! -d "$TARGET_DIR/.git/objects" ] \
     || [ ! -d "$TARGET_DIR/.git/refs" ]; then
    log "检测：.git 缺失或损坏（HEAD/objects/refs 不完整）"; bad=1
  fi
  if [ ! -d "$TARGET_DIR/src" ] || [ ! -d "$TARGET_DIR/src/nexus" ] \
     || [ -z "$(ls -A "$TARGET_DIR/src" 2>/dev/null)" ]; then
    log "检测：src/ 缺失或损坏（缺 nexus 包根或为空）"; bad=1
  fi
  [ "$bad" -eq 0 ]
}

# ---- 恢复：优先 in-place fetch/reset；.git 不可用时全量克隆 ----
recover() {
  if [ -f "$TARGET_DIR/.git/HEAD" ] && [ -d "$TARGET_DIR/.git/objects" ] && [ -d "$TARGET_DIR/.git/refs" ]; then
    # .git 结构尚存 -> in-place 恢复（重置已跟踪文件；不 clean，未跟踪资产原样保留）
    if ! git_auth git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" remote get-url origin >/dev/null; then
      log "FATAL: .git 存在但未配置 origin 远端——无法 in-place 恢复"; return 1
    fi
    log "恢复：origin 已配置 -> git fetch + git reset --hard（重置已跟踪文件，不触碰未跟踪资产）"
    git_auth git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" fetch --prune origin || { log "FATAL: git fetch 失败"; return 1; }
    local ref=""
    ref="$(git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" symbolic-ref --short refs/remotes/origin/HEAD 2>/dev/null || true)"
    [ -n "$ref" ] || ref="origin/main"
    if ! git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" cat-file -e "$ref^{commit}" 2>/dev/null; then
      ref="origin/master"
    fi
    log "恢复：重置到 $ref（若工作区有未提交改动将被覆盖——源码已损坏时这是预期行为）"
    git_auth git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" reset --hard "$ref" || { log "FATAL: git reset 失败"; return 1; }
  else
    # .git 缺失/损坏 -> 全量克隆（PAT 经环境变量注入；origin URL 保持无凭据）
    if [ -z "$PAT" ]; then
      log "FATAL: 需要克隆恢复但未提供 PAT（设 NEXUS_GIT_PAT 环境变量，或以首位参数传入）"
      return 1
    fi
    local parent; parent="$(dirname "$TARGET_DIR")"
    mkdir -p "$parent"
    # 残留的损坏 .git 先改名备份（不删除任何数据）
    if [ -e "$TARGET_DIR/.git" ] && [ ! -f "$TARGET_DIR/.git/HEAD" ]; then
      mv "$TARGET_DIR/.git" "$TARGET_DIR/.git.corrupt-backup-$$" \
        && log "已备份损坏的 .git -> .git.corrupt-backup-$$"
    fi
    if [ -d "$TARGET_DIR" ] && [ -n "$(ls -A "$TARGET_DIR" 2>/dev/null)" ]; then
      # 目标目录非空（可能有未跟踪资产残留）：克隆到临时目录再合并（保留残留文件）
      local tmp="$parent/.nexus-recovery-$$"
      log "恢复：克隆到临时目录 $tmp（目标非空，保护残留资产）"
      git_auth git clone "$REPO_HTTPS" "$tmp" || { log "FATAL: 克隆失败"; rm -rf "$tmp"; return 1; }
      cp -a "$tmp/." "$TARGET_DIR"/
      rm -rf "$tmp"
    else
      log "恢复：git clone $REPO_HTTPS -> $TARGET_DIR"
      git_auth git clone "$REPO_HTTPS" "$TARGET_DIR" || { log "FATAL: 克隆失败"; return 1; }
    fi
  fi
  # 防泄漏兜底：万一 .git/config 检出 PAT（历史遗留/异常路径），立即剥离
  if [ -n "$PAT" ] && grep -qF "$PAT" "$TARGET_DIR/.git/config" 2>/dev/null; then
    log "WARN: .git/config 检出 PAT —— 立即剥离 origin URL 中的凭据"
    git_auth git -c safe.directory="$TARGET_DIR" -C "$TARGET_DIR" remote set-url origin "$REPO_HTTPS"
  fi
}

# ---------------------------------------------------------------- 主流程
log "V9.1 Step 0 环境自检：$TARGET_DIR"

if env_ok; then
  log "环境完整"
else
  log "环境不完整，启动恢复（PAT 来源：\${NEXUS_GIT_PAT:-} 或 \$1）……"
  recover || exit 1
  if env_ok; then
    log "恢复成功：.git 与 src/ 自检通过"
  else
    log "FATAL: 恢复后自检仍不完整——需人工介入"
    exit 1
  fi
fi

FETCH_SH="$TARGET_DIR/scripts/fetch_deps_and_assets.sh"
if [ "$FETCH" -eq 1 ]; then
  if [ -f "$FETCH_SH" ]; then
    log "调用资产重拉：bash scripts/fetch_deps_and_assets.sh ${FETCH_ARGS[*]:-}"
    bash "$FETCH_SH" "${FETCH_ARGS[@]}"
    exit $?
  else
    log "FATAL: scripts/fetch_deps_and_assets.sh 不存在（V9.1 新脚本，未随仓库分发/被回收）——请从重建波次补齐"
    exit 1
  fi
fi
log "自检完成（--no-fetch：本次未拉取资产）"
