#!/usr/bin/env bash
# fetch_srg_1204.sh — R6-5（SA-6.5）：mcp_config 1.20.4 补拉
# （dispatch_plan R6-6：create @1.20.4 NSFE `clf.f_256750_` SRG_MEMBER 解锁的数据源）
#
# 背景：results/round6_dispatch_plan.md R6-6——create @1.20.4 槽 SRG_MEMBER 亚族
# 数据源缺口：data/mappings/ 缺 mcp_config_1.20.4.zip（SRG 链 findTsrg 候选 1）。
# prepare_assets.py MCP_CONFIG dict 曾按"1.20.4 为 mojmap 运行时（无 SRG 需要）"
# 排除该版——dispatch R6-6 推翻该判定（create-1.20.4 jar 内 61+ 条 f_/m_ SRG 形
# 引用为 NSFE/NSME 实证面，跨版残留 + 桥消费均需 1.20.4 tsrg）。
#
# 数据源（同 R4-3 fetch_srg_1182.sh 模式，URL 结构现场解析不硬编码时间戳）：
#   [1] MCPConfig 官方（Forge maven）
#       https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/<full>/mcp_config-<full>.zip
#       <full> 全量版本号自 maven-metadata.xml 现场解析：
#       1.20.4 唯一 timestamped build = 1.20.4-20231207.112700
#       zip 内 config/joined.tsrg = TSRG2 格式（头行 "tsrg2 obf srg id"）
#   [2] Mojang 官方 1.20.4 client ProGuard 映射（链必需项，勘验已在位 sha1 一致——
#       本脚本复核不重拉）
#       URL + sha1 自 data/version_details/1.20.4.json 的 downloads.client_mappings
#
# 落位（ForgeSrgRemapper/TinyRemapperIntegration/SrgGapReport.findTsrg 命名约定）：
#   data/mappings/mcp_config_1.20.4.zip        （findTsrg 候选 1：mcp_config_<ver>.zip）
#   data/mappings/1.20.4_client_mappings.txt   （remapForgeSrgForHost modProguard）
#
# 幂等：目标已存在且 sha1 匹配则跳过；sha1 失配报错退出（不静默覆盖）。
# 静态断言：f_256750_（create @1.20.4 NSFE 实证 SRG id）必须在新 tsrg 可解析。
# 独立脚本（不并入 fetch_deps_and_assets.sh——REQUESTS 建议主代理并入 assets_ledger）。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAPDIR="$ROOT/data/mappings"
VER="1.20.4"
M2="https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/maven-metadata.xml"

sha1_of() { sha1sum "$1" | awk '{print $1}'; }

# 2027-01-01 实测 Forge maven 偶发瞬断（同一 URL 先 404 后 200）——三次退避重试。
curl_retry() { # curl_retry <url> <dest>
  local i
  for i in 1 2 3; do
    if curl -sS --max-time 90 -f -o "$2" "$1"; then return 0; fi
    echo "  (transient fetch failure, retry $i/3: $1)" >&2
    sleep 3
  done
  return 1
}

fetch() { # fetch <url> <dest> <expect_sha1>
  local url="$1" dest="$2" expect="$3"
  if [[ -f "$dest" ]]; then
    local got; got="$(sha1_of "$dest")"
    if [[ "$got" == "$expect" ]]; then
      echo "  cached OK: $(basename "$dest") (sha1=$got)"
      return 0
    fi
    echo "  FATAL: $dest sha1 mismatch (got=$got want=$expect) — remove it and rerun" >&2
    exit 2
  fi
  echo "  fetching $(basename "$dest") ..."
  curl_retry "$url" "$dest.tmp"
  local got; got="$(sha1_of "$dest.tmp")"
  if [[ "$got" != "$expect" ]]; then
    echo "  FATAL: download sha1 mismatch for $url (got=$got want=$expect)" >&2
    rm -f "$dest.tmp"
    exit 2
  fi
  mv "$dest.tmp" "$dest"
  echo "  fetched $(basename "$dest") ($(stat -c%s "$dest") bytes, sha1=$got)"
}

echo "== [1/4] MCPConfig $VER full version（maven-metadata.xml 现场解析）"
curl_retry "$M2" "$MAPDIR/.mcp_config_meta.xml"
FULL="$(grep -o "<version>${VER//./\\.}-[0-9.]*</version>" "$MAPDIR/.mcp_config_meta.xml" \
  | head -1 | sed -e 's/<[^>]*>//g')"
if [[ -z "$FULL" ]]; then
  echo "  FATAL: no timestamped $VER build in maven-metadata.xml" >&2
  exit 2
fi
rm -f "$MAPDIR/.mcp_config_meta.xml"
echo "  full version = $FULL"
ZURL="https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/$FULL/mcp_config-$FULL.zip"
ZSHA1="$(curl -sS --max-time 90 "$ZURL.sha1" | awk '{print $1}')"
if [[ ! "$ZSHA1" =~ ^[0-9a-f]{40}$ ]]; then
  echo "  FATAL: bad .sha1 for $ZURL" >&2
  exit 2
fi

echo "== [2/4] MCPConfig $VER zip（joined.tsrg，SRG 链）"
fetch "$ZURL" "$MAPDIR/mcp_config_${VER}.zip" "$ZSHA1"

echo "== [3/4] Mojang $VER client mappings（mod 版 ProGuard 链，复核）"
python3 - "$ROOT" "$VER" <<'PYEOF'
import hashlib, json, os, sys, time, urllib.request
root, ver = sys.argv[1], sys.argv[2]
dest = os.path.join(root, "data", "mappings", ver + "_client_mappings.txt")
with open(os.path.join(root, "data", "version_details", ver + ".json")) as f:
    cm = json.load(f)["downloads"]["client_mappings"]
if os.path.isfile(dest):
    h = hashlib.sha1(open(dest, "rb").read()).hexdigest()
    if h == cm["sha1"]:
        print("  cached OK: %s_client_mappings.txt (sha1=%s)" % (ver, h))
        sys.exit(0)
    print("  FATAL: %s sha1 mismatch (got=%s want=%s)" % (dest, h, cm["sha1"]))
    sys.exit(2)
req = urllib.request.Request(cm["url"], headers={"User-Agent": "NexusLoader/9.6 (R6-5)"})
data = None
for i in range(3):
    try:
        data = urllib.request.urlopen(req, timeout=300).read()
        break
    except Exception as e:
        print("  (transient fetch failure, retry %d/3: %s)" % (i + 1, e), file=sys.stderr)
        time.sleep(3)
if data is None or hashlib.sha1(data).hexdigest() != cm["sha1"]:
    print("  FATAL: client mappings fetch/sha1 mismatch")
    sys.exit(2)
with open(dest, "wb") as f:
    f.write(data)
print("  fetched %s_client_mappings.txt (%d bytes, sha1=%s)"
      % (ver, len(data), cm["sha1"]))
PYEOF

echo "== [4/4] 静态断言：joined.tsrg TSRG2 + f_256750_ 可解析 + 计数"
python3 - "$ROOT" "$VER" <<'PYEOF'
import os, sys, zipfile
root, ver = sys.argv[1], sys.argv[2]
zpath = os.path.join(root, "data", "mappings", "mcp_config_%s.zip" % ver)
with zipfile.ZipFile(zpath) as z:
    inner = next(n for n in z.namelist() if n.endswith("joined.tsrg"))
    print("  inner entry: %s (%d bytes)" % (inner, z.getinfo(inner).file_size))
    blob = z.read(inner)
lines = blob.decode("utf-8").splitlines()
assert lines[0].startswith("tsrg2 "), "head line not TSRG2: %r" % lines[0]
print("  head line OK: %r" % lines[0])
# TSRG2 成员行 = 单跳 \t（"\t\t" 起头为 static/lvt 元行）：
#   字段行: obfName srgName id；方法行: obfName obfDesc srgName id（desc 含 "("）
m_lines = f_field = f_method = 0
hits = []
owner = None
for i, ln in enumerate(lines, 1):
    if not ln.startswith("\t"):
        if not ln.startswith("tsrg2 "):
            owner = ln  # 类行: obfInternal srgFqcn id（tsrg2 头行除外）
        continue
    if ln.startswith("\t\t"):
        continue  # static / lvt 元行
    cols = ln.strip().split()
    if len(cols) < 2:
        continue
    if len(cols) >= 3 and "(" in cols[1]:
        srg = cols[2]
        is_method = True
    else:
        srg = cols[1]
        is_method = False
    if "f_256750_" in cols:
        hits.append((i, owner, ln))
    if srg.startswith("m_"):
        m_lines += 1
    elif srg.startswith("f_"):
        if is_method:
            f_method += 1
        else:
            f_field += 1
print("  lines=%d  m_ method lines=%d  f_ field lines=%d  f_ record-accessor method lines=%d"
      % (len(lines), m_lines, f_field, f_method))
assert hits, "FATAL: f_256750_ NOT resolvable in 1.20.4 joined.tsrg"
print("  f_256750_ resolvable: %d member line(s)" % len(hits))
for i, owner, ln in hits:
    print("    line %d owner[%s] member:%s" % (i, owner.split()[1] if owner else "?", ln))
PYEOF

echo "-- 产物记账 --"
for f in "$MAPDIR/mcp_config_${VER}.zip" "$MAPDIR/${VER}_client_mappings.txt"; do
  echo "  $(basename "$f")  $(stat -c%s "$f") bytes  sha1=$(sha1_of "$f")  lines=$(wc -l < "$f")"
done
echo "SRG ${VER} DATA SOURCES READY"
