#!/usr/bin/env bash
# =============================================================================
# fetch_deps_and_assets.sh — NexusLoader V9.1 测试资产重拉编排器
#
# 沙箱回收清空了 gitignored 的可重建测试资产。本脚本按数据布局重拉全部资产：
#   [host]     Mojang piston-meta 版本清单 + 5 宿主（1.16.5/1.18.2/1.20.4/1.21.1/24w06a）
#              server jar + 客户端 version json + 1.20.4 客户端 jar（F7 双端 harness）
#   [mods]     模组语料：fetch_round_v8.py 内嵌 64 槽位池（Modrinth）+ heavy_pool 提取
#              + balm 依赖槽 -> data/components/（fetch_round_v8.py 既有缓存目的地）
#   [plugins]  Bukkit 插件语料：recon_plugins.py / recon_small_plugins.py -> data/plugin_recon/
#   [modpacks] 整合包 16 目标（点名包 + Modrinth 检索补位）-> modpacks/
#   [mappings] ProGuard 官方映射 + Fabric intermediary + MCPConfig -> data/mappings/
#              （prepare_assets.py + fetch_mappings.py）
#
# 设计：
#   - 幂等：已存在且校验通过（SHA1/非空）即跳过；可安全反复重跑。
#   - 分阶段：--only host|mods|plugins|modpacks|mappings（可逗号分隔多段）；
#     curl 下载带 -C - 断点续传；中断后重跑自动续。
#   - 每段结束输出该段目的地落盘文件数与字节数。
#   - 单飞守卫：flock（data/fetch.lock）防双实例并发拉取。
#
# 用法：
#   bash scripts/fetch_deps_and_assets.sh [--only host|mods|plugins|modpacks|mappings]
#                                         [--budget MB] [--force]
# =============================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

UA="NexusLoader/9.1 (asset recovery)"
HOSTS="1.16.5 1.18.2 1.20.4 1.21.1 24w06a"
STAGE_ORDER="host mods plugins modpacks mappings"
ONLY=""
BUDGET_MB=1200        # modpacks 磁盘预算（磁盘余量 ~3.5G，其余阶段约需 ~1G）
FORCE=0
FAILED=()

while [ $# -gt 0 ]; do
  case "$1" in
    --only)    ONLY="${2:?--only 需要值}"; shift ;;
    --budget)  BUDGET_MB="${2:?--budget 需要值}"; shift ;;
    --force)   FORCE=1 ;;
    -h|--help) sed -n '3,22p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) echo "未知参数: $1（支持 --only host|mods|plugins|modpacks|mappings / --budget MB / --force）" >&2; exit 2 ;;
  esac
  shift
done

# --only 合法性校验（防拼写错导致空跑）
if [ -n "$ONLY" ]; then
  OLDIFS="$IFS"; IFS=','
  for s in $ONLY; do
    case " $STAGE_ORDER " in *" $s "*) ;; *) echo "FATAL: 未知阶段 '$s'（合法: $STAGE_ORDER）" >&2; exit 2 ;; esac
  done
  IFS="$OLDIFS"
fi

want() {  # want <stage>：该阶段是否要跑
  [ -z "$ONLY" ] && return 0
  case ",$ONLY," in *",$1,"*) return 0 ;; *) return 1 ;; esac
}

log() { printf '[%s] FETCH %s\n' "$(date -u +%FT%TZ)" "$*"; }

stage_report() {  # stage_report <name> <dir...>：目的地落盘文件数与字节数
  local name="$1"; shift
  local files bytes
  read -r files bytes <<< "$(find "$@" -type f -printf '%s\n' 2>/dev/null | awk '{n++; s+=$1} END{printf "%d %d", n+0, s+0}')"
  log "阶段 [$name] 落盘小计：$files 个文件，$bytes 字节（$(numfmt --to=iec --suffix=B "$bytes" 2>/dev/null || echo "${bytes}B")）"
}

trap 'log "被中断——幂等设计：重跑本脚本将跳过已存在且校验通过的资产（断点续传）"' INT TERM

# ---------------------------------------------------------------- 单飞守卫
mkdir -p data
if command -v flock >/dev/null 2>&1; then
  exec 9>>data/fetch.lock
  if ! flock -n 9; then
    log "FATAL: 已有另一 fetch 实例在跑（data/fetch.lock 被占用）——资产幂等，无需并发"
    exit 3
  fi
else
  log "WARN: flock 不可用，跳过单飞守卫"
fi

log "====== NexusLoader V9.1 资产重拉（ROOT=$ROOT）======"
log "参数：only=${ONLY:-全部（$STAGE_ORDER）}  budget=${BUDGET_MB}MB  force=$FORCE"

# 磁盘余量预警（<512MB 时大文件阶段可能失败）
avail_kb="$(df -k --output=avail "$ROOT" 2>/dev/null | tail -1 | tr -d ' ')"
if [ -n "$avail_kb" ] && [ "$avail_kb" -lt 524288 ] 2>/dev/null; then
  log "WARN: 磁盘剩余 $((avail_kb / 1024))MB < 512MB —— 大文件阶段可能失败"
fi

# 网络预检（仅提示；阶段内各自重试）
curl -fsS --max-time 10 -o /dev/null "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json" \
  && log "网络预检：piston-meta 可达" || log "WARN: piston-meta 预检失败（阶段内会重试）"
curl -fsS --max-time 10 -A "$UA" -o /dev/null "https://api.modrinth.com/v2/project/lithium" \
  && log "网络预检：Modrinth 可达" || log "WARN: Modrinth 预检失败（阶段内会重试）"

# =============================================================================
# 阶段 [host] —— 宿主版本资产（Mojang piston-meta 官方源）
#   落地：data/version_manifest_v2.json（master_test_runner_v8.sh 既定引用路径）
#         + data/version_manifest.json（任务规范路径别名，同内容副本）
#         data/version_details/<ver>.json ×5（客户端 version json）
#         versions/<ver>/server-<ver>.jar ×5（宿主池）
#         versions/1.20.4/client-1.20.4.jar（F7 双端 harness 真实类路径）
# =============================================================================
stage_host() {
  log "====== 阶段 [host] 宿主版本资产（清单 + 5×server jar + 客户端 version json + 1.20.4 client jar）======"
  mkdir -p data/version_details versions mods plugins server logs
  rm -f data/.host_plan.tsv
  local MANIFEST_URL="https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

  # 1) 版本清单（幂等：非空即跳过；--force 重拉）
  if [ -s data/version_manifest_v2.json ] && [ "$FORCE" -eq 0 ]; then
    log "跳过 data/version_manifest_v2.json（已存在 $(stat -c%s data/version_manifest_v2.json)B）"
  else
    log "拉取版本清单 -> data/version_manifest_v2.json"
    if curl -fL --retry 3 --retry-delay 2 --connect-timeout 15 -A "$UA" \
         "$MANIFEST_URL" -o data/version_manifest_v2.json.part; then
      mv -f data/version_manifest_v2.json.part data/version_manifest_v2.json
    else
      rm -f data/version_manifest_v2.json.part
      log "FATAL: 版本清单拉取失败"; FAILED+=(host); return 1
    fi
  fi
  [ -s data/version_manifest.json ] || cp data/version_manifest_v2.json data/version_manifest.json

  # 2) 版本详情（客户端 version json）+ 下载计划（SHA1 来自官方清单）
  python3 - <<'PY'
import hashlib, json, os, urllib.request
UA = {"User-Agent": "NexusLoader/9.1 (asset recovery)"}
HOSTS = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]

def get(url, timeout=120):
    req = urllib.request.Request(url, headers=UA)
    return urllib.request.urlopen(req, timeout=timeout).read()

man = json.load(open("data/version_manifest_v2.json"))
by_id = {v["id"]: v["url"] for v in man["versions"]}
os.makedirs("data/version_details", exist_ok=True)
plan = []
for ver in HOSTS:
    if ver not in by_id:
        raise SystemExit("FATAL: %s 不在 Mojang 官方清单中" % ver)
    det = "data/version_details/%s.json" % ver
    if not (os.path.isfile(det) and os.path.getsize(det) > 0):
        data = get(by_id[ver])
        open(det + ".part", "wb").write(data)
        os.replace(det + ".part", det)
        print("VERSION-JSON %s -> %s (%dB)" % (ver, det, len(data)))
    d = json.load(open(det))
    srv = d["downloads"]["server"]
    plan.append((ver, "server", srv["url"], srv["sha1"],
                 "versions/%s/server-%s.jar" % (ver, ver)))
cli = json.load(open("data/version_details/1.20.4.json"))["downloads"]["client"]
plan.append(("1.20.4", "client", cli["url"], cli["sha1"], "versions/1.20.4/client-1.20.4.jar"))
with open("data/.host_plan.tsv", "w") as f:
    for row in plan:
        f.write("\t".join(row) + "\n")
print("HOST-PLAN %d entries (5 server + 1 client)" % len(plan))
PY
  if [ $? -ne 0 ]; then
    log "FATAL: 版本详情解析失败"; FAILED+=(host); return 1
  fi

  # 3) 逐条下载（curl 断点续传 -C - ；已存在且 SHA1 匹配即跳过）
  local n_ok=0 n_skip=0 n_fail=0
  while IFS=$'\t' read -r ver kind url sha1 dest; do
    [ -n "$ver" ] || continue
    if [ -s "$dest" ] && [ "$(sha1sum "$dest" | cut -d' ' -f1)" = "$sha1" ]; then
      log "跳过 $kind $ver（SHA1 已匹配）"; n_skip=$((n_skip+1)); continue
    fi
    mkdir -p "$(dirname "$dest")"
    log "下载 $kind $ver -> $dest"
    if curl -fL --retry 3 --retry-delay 2 --connect-timeout 15 -C - -A "$UA" "$url" -o "$dest.part"; then
      if [ "$(sha1sum "$dest.part" | cut -d' ' -f1)" = "$sha1" ]; then
        mv -f "$dest.part" "$dest"
        log "OK $kind $ver（$(stat -c%s "$dest")B，SHA1 校验通过）"
        n_ok=$((n_ok+1))
      else
        rm -f "$dest.part"; log "FAIL $kind $ver SHA1 不匹配（.part 已丢弃）"; n_fail=$((n_fail+1))
      fi
    else
      rm -f "$dest.part"; log "FAIL $kind $ver curl 传输错误"; n_fail=$((n_fail+1))
    fi
  done < data/.host_plan.tsv
  rm -f data/.host_plan.tsv
  log "阶段 [host] 下载统计：成功 $n_ok / 跳过 $n_skip / 失败 $n_fail"
  [ "$n_fail" -eq 0 ] || FAILED+=(host)
  stage_report host data/version_manifest_v2.json data/version_manifest.json data/version_details versions
}

# =============================================================================
# 阶段 [mods] —— 模组语料（fetch_round_v8.py 内嵌 64 槽位池为权威清单）
#   以模块方式加载 fetch_round_v8（只取常量与函数，不执行 main()，
#   不触碰 mods/ plugins/ 运行目录与轮次清单 evidence）。
#   落地：data/components/（fetch_round_v8.py 的 CACHE 既有目的地）
# =============================================================================
stage_mods() {
  log "====== 阶段 [mods] 模组语料（64 槽位池 + heavy_pool 提取 + balm 依赖 -> data/components/）======"
  mkdir -p data/components
  python3 - <<'PY'
import importlib.util, os, sys
spec = importlib.util.spec_from_file_location("f8", os.path.join("scripts", "fetch_round_v8.py"))
f8 = importlib.util.module_from_spec(spec)
sys.modules["f8"] = f8
spec.loader.exec_module(f8)   # 顶层仅常量/函数定义，不执行 main()

ok = none = err = 0
seen = set()
for slot in f8.POOL:
    if "heavy" in slot:
        continue
    for slug in slot["slugs"]:      # 全候选拉取（语料完备优先；轮次执行器自会按序择优）
        key = (slug, slot["loader"], slot["mc"])
        if key in seen:
            continue
        seen.add(key)
        try:
            got = f8.ensure_component(slug, slot["loader"], slot["mc"])
            if got:
                print("[MOD]   ok  %-26s %-9s %-7s -> %s" % (slug, slot["loader"], slot["mc"], got[0]))
                ok += 1
            else:
                print("[MOD] none %-26s %-9s %-7s（Modrinth 无该组合版本——轮次执行器另有回退槽）"
                      % (slug, slot["loader"], slot["mc"]))
                none += 1
        except Exception as e:
            print("[MOD] FAIL %-26s %s" % (slug, e))
            err += 1
for slot in f8.POOL:
    if "heavy" not in slot:
        continue
    try:
        dest, sha1, ver, source = f8.ensure_heavy(slot["heavy"])
        print("[HEAVY]  ok  %-42s -> %s (%s)" % (slot["heavy"]["src"], dest, source))
        ok += 1
    except Exception as e:
        print("[HEAVY] FAIL %s: %s" % (slot["heavy"]["src"], e))
        err += 1
# 运行时依赖槽（fetch_round_v8.main() 内嵌 DEPENDENCIES 的两槽：balm）
for slug, loader, mc in [("balm", "forge", "1.20.1"), ("balm", "neoforge", "1.21.1")]:
    if (slug, loader, mc) in seen:
        continue
    try:
        got = f8.ensure_component(slug, loader, mc)
        print("[DEP]   %s %-9s %-7s -> %s" % (slug, loader, mc, got[0] if got else "none"))
    except Exception as e:
        print("[DEP] FAIL %s: %s" % (slug, e))
print("MODS-STAGE ok=%d none=%d fail=%d（唯一拉取目标 %d）" % (ok, none, err, len(seen)))
PY
  local rc=$?
  log "阶段 [mods] fetch_round_v8 语料拉取退出码 $rc"
  [ "$rc" -eq 0 ] || FAILED+=(mods)
  # 场景 fixture 完备性提示（build 产物，非下载物；缺失时需跑 build.sh——本脚本禁跑）
  local fx=0
  for f in dist/fixtures/fixture-*.jar; do [ -f "$f" ] && fx=$((fx+1)); done
  log "阶段 [mods] 场景 fixture 在位：dist/fixtures/fixture-*.jar ×$fx（预期 7；缺失需跑 build.sh 重建）"
  stage_report mods data/components
}

# =============================================================================
# 阶段 [plugins] —— Bukkit 插件语料
#   recon_plugins.py：Modrinth bukkit/spigot/paper 类目 60 候选（main() 不依赖 javap）
#   recon_small_plugins.py：小体积命令型插件定向检索——scan_refs 依赖 javap，
#   本机无 javap 时跳过（其空扫描会自删全部下载物，宁缺毋假）。
#   落地：data/plugin_recon/（jar + candidates.json [+ small_candidates.json]）
# =============================================================================
stage_plugins() {
  log "====== 阶段 [plugins] Bukkit 插件语料（recon_plugins.py / recon_small_plugins.py -> data/plugin_recon/）======"
  mkdir -p data/plugin_recon
  if python3 scripts/recon_plugins.py; then
    log "recon_plugins.py 完成"
  else
    log "WARN: recon_plugins.py 退出码 $?"; FAILED+=(plugins)
  fi
  # javap 探测：二进制存在且 -version 可运行（防"半装 JDK"假阳性——
  # 实测沙箱中并行代理装入的 javap 存在但缺 lib/server/libjvm.so，空扫描会自删下载物）
  local javap_bin="" cand
  for cand in "$(command -v javap 2>/dev/null)" /home/z/my-project/jdk21/bin/javap /home/z/jdks/jdk21/bin/javap; do
    if [ -n "$cand" ] && [ -x "$cand" ] && "$cand" -version >/dev/null 2>&1; then
      javap_bin="$cand"; break
    fi
  done
  if [ -n "$javap_bin" ]; then
    log "运行 recon_small_plugins.py（javap=$javap_bin，模块级 monkeypatch 注入路径，不改源文件）"
    if JAVAP_BIN="$javap_bin" python3 - <<'PY'
import importlib.util, os, sys
spec = importlib.util.spec_from_file_location("rsp", os.path.join("scripts", "recon_small_plugins.py"))
rsp = importlib.util.module_from_spec(spec)
sys.modules["rsp"] = rsp
spec.loader.exec_module(rsp)          # 顶层仅常量赋值，不执行 main()
rsp.JAVAP = os.environ["JAVAP_BIN"]   # 源文件硬编码 /home/z/jdks/jdk21/bin/javap（沙箱无此路径）
rsp.main()
PY
    then
      log "recon_small_plugins.py 完成"
    else
      log "WARN: recon_small_plugins.py 退出码 $?"; FAILED+=(plugins)
    fi
  else
    log "SKIP: recon_small_plugins.py 需 javap（本机无 javap——空扫描会自删下载物）；gap 见 progress/assets_inventory.json"
  fi
  stage_report plugins data/plugin_recon
}

# =============================================================================
# 阶段 [modpacks] —— 整合包（fetch_modpack.py：点名包 + Modrinth 检索补位至 16 目标）
#   落地：modpacks/<slug>/{pack 文件, mods/, index.json} + modpacks/manifest.json
#   磁盘预算 --budget MB（缺省 1200；单包硬上限 600MB 由脚本自身约束）
# =============================================================================
stage_modpacks() {
  log "====== 阶段 [modpacks] 整合包 16 目标（fetch_modpack.py -> modpacks/）======"
  mkdir -p modpacks
  if python3 scripts/fetch_modpack.py --budget "$BUDGET_MB" --count 16; then
    log "fetch_modpack.py 完成"
  else
    log "WARN: fetch_modpack.py 退出码 $?"; FAILED+=(modpacks)
  fi
  stage_report modpacks modpacks
}

# =============================================================================
# 阶段 [mappings] —— 映射（prepare_assets.py + fetch_mappings.py）
#   落地：data/mappings/{<ver>_server_mappings.txt, <ver>_client_mappings.txt,
#                       fabric_intermediary_<ver>.tiny, mcp_config_<ver>.zip}
#   prepare_assets.py 额外补齐 1.19.2/1.20.1 模组目标版详情（内建幂等 fetch_cached）
# =============================================================================
stage_mappings() {
  log "====== 阶段 [mappings] 映射（prepare_assets.py + fetch_mappings.py -> data/mappings/）======"
  mkdir -p data/mappings data/version_details
  if python3 scripts/prepare_assets.py; then
    log "prepare_assets.py 完成"
  else
    log "WARN: prepare_assets.py 退出码 $?"; FAILED+=(mappings)
  fi
  # fetch_mappings.py：1.16.5 / 1.20.4 / 1.21.6 目标版（缺省清单）+ 引擎真实事实提取
  if python3 scripts/fetch_mappings.py 1.16.5 1.20.4 1.21.6; then
    log "fetch_mappings.py 完成"
  else
    log "WARN: fetch_mappings.py 退出码 $?"; FAILED+=(mappings)
  fi
  stage_report mappings data/mappings
}

# ---------------------------------------------------------------- 主流程
t0=$SECONDS
for stg in $STAGE_ORDER; do
  if want "$stg"; then
    "stage_$stg" || true
  else
    log "跳过阶段 [$stg]（--only 未选）"
  fi
done

log "====== 资产重拉总耗时 $((SECONDS - t0))s；失败阶段：${FAILED[*]:-无} ======"
stage_report TOTAL data/version_manifest_v2.json data/version_manifest.json \
                     data/version_details versions data/components \
                     data/plugin_recon modpacks data/mappings
if [ ${#FAILED[@]} -eq 0 ]; then
  log "全部所选阶段完成（ASSETS READY）"
  exit 0
fi
log "存在失败阶段：${FAILED[*]}（幂等重跑可续传补齐）"
exit 1
