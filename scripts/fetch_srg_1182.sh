#!/usr/bin/env bash
# fetch_srg_1182.sh — R4-3（SA-4.3）：SRG 缺口数据源落地（R3-5 REQUESTS #1）
#
# 背景：R3-5 全池扫描 NO_TSRG_FOR_MOD_VERSION 8256 条，其中 create-1.18.2-0.5.1.i.jar
# 占 8059（1.18.2 宿主语料）——SRG 链数据源缺 mcp_config 1.18.2 joined.tsrg；
# 勘验另发现 data/mappings/1.18.2_client_mappings.txt 亦缺（remapForgeSrgForHost
# 的 mod 版 ProGuard 必需项，R3-5 记为"已有"系笔误——只有 server_mappings 在位）。
#
# 数据源（URL 结构均实测确证，非臆造）：
#   [1] MCPConfig 官方（Forge maven）
#       https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/<full>/mcp_config-<full>.zip
#       <full> 全量版本号自 maven-metadata.xml 检索（本脚本 curl 现场解析，
#       不硬编码时间戳）：1.18.2 最新 build = 1.18.2-20220404.173914
#       （备选历史 build 1.18.2-20220228.144236）
#       zip 内 config/joined.tsrg = TSRG2 格式（头行 "tsrg2 obf srg id" 实测；
#       180,995 行；m_ 方法行 42,102 / f_ 字段行 27,073 / f_ record-accessor 方法行 425）
#   [2] Mojang 官方 1.18.2 client ProGuard 映射（mod 版 ProGuard 链必需）
#       URL + sha1 自 data/version_details/1.18.2.json 的 downloads.client_mappings
#       （piston-data.mojang.com，sha1 a661c6a55a0600bd391bdbbd6827654c05b2109c）
#
# 落位（ForgeSrgRemapper/TinyRemapperIntegration.findTsrg 现有目录约定）：
#   data/mappings/mcp_config_1.18.2.zip        （findTsrg 候选 1：mcp_config_<ver>.zip）
#   data/mappings/1.18.2_client_mappings.txt   （remapForgeSrgForHost modProguard）
#
# 幂等：目标已存在且 sha1 匹配则跳过；sha1 失配报错退出（不静默覆盖）。
# 独立脚本（不并入 fetch_deps_and_assets.sh——REQUESTS 建议主代理评估后并入）。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAPDIR="$ROOT/data/mappings"
M2="https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/maven-metadata.xml"

sha1_of() { sha1sum "$1" | awk '{print $1}'; }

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
  curl -sS --max-time 300 -o "$dest.tmp" "$url"
  local got; got="$(sha1_of "$dest.tmp")"
  if [[ "$got" != "$expect" ]]; then
    echo "  FATAL: download sha1 mismatch for $url (got=$got want=$expect)" >&2
    rm -f "$dest.tmp"
    exit 2
  fi
  mv "$dest.tmp" "$dest"
  echo "  fetched $(basename "$dest") ($(stat -c%s "$dest") bytes, sha1=$got)"
}

echo "== [1/3] MCPConfig 1.18.2 full version（maven-metadata.xml 现场解析）"
curl -sS --max-time 60 -o "$MAPDIR/.mcp_config_meta.xml" "$M2"
FULL="$(grep -o '<version>1\.18\.2-[0-9.]*</version>' "$MAPDIR/.mcp_config_meta.xml" \
  | head -1 | sed -e 's/<[^>]*>//g')"
if [[ -z "$FULL" ]]; then
  echo "  FATAL: no timestamped 1.18.2 build in maven-metadata.xml" >&2
  exit 2
fi
rm -f "$MAPDIR/.mcp_config_meta.xml"
echo "  full version = $FULL"
ZURL="https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/$FULL/mcp_config-$FULL.zip"
ZSHA1="$(curl -sS --max-time 60 "$ZURL.sha1" | awk '{print $1}')"
if [[ ! "$ZSHA1" =~ ^[0-9a-f]{40}$ ]]; then
  echo "  FATAL: bad .sha1 for $ZURL" >&2
  exit 2
fi

echo "== [2/3] MCPConfig 1.18.2 zip（joined.tsrg，SRG 链）"
fetch "$ZURL" "$MAPDIR/mcp_config_1.18.2.zip" "$ZSHA1"

echo "== [3/3] Mojang 1.18.2 client mappings（mod 版 ProGuard 链）"
python3 - "$ROOT" <<'PYEOF'
import hashlib, json, os, sys, urllib.request
root = sys.argv[1]
dest = os.path.join(root, "data", "mappings", "1.18.2_client_mappings.txt")
with open(os.path.join(root, "data", "version_details", "1.18.2.json")) as f:
    cm = json.load(f)["downloads"]["client_mappings"]
if os.path.isfile(dest):
    h = hashlib.sha1(open(dest, "rb").read()).hexdigest()
    if h == cm["sha1"]:
        print("  cached OK: 1.18.2_client_mappings.txt (sha1=%s)" % h)
        sys.exit(0)
    print("  FATAL: %s sha1 mismatch (got=%s want=%s)" % (dest, h, cm["sha1"]))
    sys.exit(2)
req = urllib.request.Request(cm["url"], headers={"User-Agent": "NexusLoader/9.6 (R4-3)"})
data = urllib.request.urlopen(req, timeout=300).read()
if hashlib.sha1(data).hexdigest() != cm["sha1"]:
    print("  FATAL: client mappings sha1 mismatch")
    sys.exit(2)
with open(dest, "wb") as f:
    f.write(data)
print("  fetched 1.18.2_client_mappings.txt (%d bytes, sha1=%s)"
      % (len(data), cm["sha1"]))
PYEOF

echo "-- 产物记账 --"
for f in "$MAPDIR/mcp_config_1.18.2.zip" "$MAPDIR/1.18.2_client_mappings.txt"; do
  echo "  $(basename "$f")  $(stat -c%s "$f") bytes  sha1=$(sha1_of "$f")  lines=$(wc -l < "$f")"
done
echo "SRG 1.18.2 DATA SOURCES READY"
