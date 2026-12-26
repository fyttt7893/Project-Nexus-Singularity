#!/usr/bin/env python3
"""run_round_v2/fetch_round_v2 补丁：v2 命名 + 服务端 cwd 修正。"""
import re

# ---- fetch_round_v2.py: v2 命名 ----
p = "/home/z/my-project/nexus/scripts/fetch_round_v2.py"
s = open(p, encoding="utf-8").read()
s = s.replace('os.path.join(DATA, "round_%s.json" % rnd)',
              'os.path.join(DATA, "round_v2_%s.json" % rnd)')
s = s.replace('data/round_%s.json" % (len(slots), rnd)', 'data/round_v2_%s.json" % (len(slots), rnd)')
open(p, "w", encoding="utf-8").write(s)
print("fetch_round_v2 patched:", "round_v2_" in s)

# ---- run_round_v2.sh ----
p = "/home/z/my-project/nexus/scripts/run_round_v2.sh"
r = open(p, encoding="utf-8").read()
r = r.replace('data/round_${RND}.json', 'data/round_v2_${RND}.json')
r = r.replace('d = json.load(open("data/round_%s.json" % rnd))',
              'd = json.load(open("data/round_v2_%s.json" % rnd))')
r = r.replace('slots = json.load(open("data/round_%s.json" % rnd))["slots"]',
              'slots = json.load(open("data/round_v2_%s.json" % rnd))["slots"]')
# eula/properties 写到 ROOT（java 进程 cwd = ROOT）
r = r.replace('echo "eula=true" > server/eula.txt', 'echo "eula=true" > eula.txt')
# 清场块整体替换（eula/properties/world 落 ROOT）
old_block = re.search(r'echo "-- \[4/7\].*?cd "\$ROOT"', r, re.S)
if old_block:
    new_block = '''echo "-- [4/7] eula / server.properties（服务端 cwd = ROOT）"
echo "eula=true" > eula.txt
if [ ! -f server.properties ]; then
  printf 'online-mode=false\\nlevel-type=minecraft\\\\:flat\\ngenerate-structures=false\\nspawn-protection=0\\nview-distance=4\\nsimulation-distance=4\\nmax-players=5\\nmotd=NexusLoader Chaos Round\\n' > server.properties
fi
echo "$BASE" > server/BASE_VERSION
rm -rf world world_nether world_the_end usercache.json libraries versions 2>/dev/null'''
    r = r[:old_block.start()] + new_block + r[old_block.end():]
r = r.replace('server/logs/latest.log', 'logs/latest.log')
r = r.replace('cp logs/latest.log logs/round_${RND}_latest.log',
              'cp logs/latest.log logs/round_${RND}_latest.log 2>/dev/null || true')
open(p, "w", encoding="utf-8").write(r)
print("run_round_v2 patched")
print("round_v2 present:", "round_v2_" in r)
print("eula at root:", 'echo "eula=true" > eula.txt' in r)
