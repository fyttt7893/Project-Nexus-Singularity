#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""dual_end_plan.py — 双端联合测试：计划构建 + dry-run 资产就位校验（T2-L）。

职责（被 dual_end_test_runner.sh 调用，也可独立执行）：
  1. 解析 --hosts / --slots / --modset，构建双端测试计划（每宿主同一模组集）；
  2. 模组集解析：
     - 显式 --modset csv：文件名或相对 ROOT 路径，依次在模组候选池目录中定位；
     - 缺省：配额 manifest（data/round_v4_01.json，回退 data/round_v3_01.json）
       的前 N 个槽位（N = --slots）；
  3. 资产就位校验（红线 11：五宿主双端必须真实资产，缺失列出而不崩溃）：
     - 硬性：版本清单（T2-K 布局 data/version_manifest.json，回退 v2 旧名）、
       每宿主 server jar、dist/nexus-loader.jar、客户端 harness 真实 client.jar、
       模组集全部文件；
     - 告警级（不改变退出码）：每宿主官方映射 data/mappings/<h>_server_mappings.txt、
       data/version_details/<host>.json（仅影响 sha1 复核精度）；
  3b. R6-11 依赖解析（SA-3.8 加固）：模组集逐 jar 解析 META-INF/mods.toml /
      neoforge.mods.toml 的 [[dependencies.<modId>]] 声明 -> 依赖池按 modId
      （大小写不敏感 + 别名/displayName 索引）+ 生态双实证定位依赖 jar（waystones->balm）
      -> 传递依赖递归（深度上限 DEP_MAX_DEPTH + 环检测）-> 写 stage_deps.json；
      强制依赖（mandatory=true）缺失记 missingDependencies、可选依赖（mandatory=false）
      未命中记 optionalUnresolved，均不改变退出码（与内核 "not present in batch" 同态），
      但进 plan.json 的 dependencies 段与 warnings 供 judge 呈现；
  4. 机器可读计划写 results/dual_end/plan.json；人类可读计划打印到 stdout；
  5. 退出码：0 = 资产齐 / 2 = 有缺失（明细见 stdout 与 plan.json 的 missing）。
"""
import argparse
import glob
import hashlib
import json
import os
import re
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# ---- 资产路径（全部变量化：与 dual_end_test_runner.sh 顶部保持一致；T2-K 布局） ----
KNOWN_HOSTS = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]
VERSION_MANIFEST_CANDIDATES = [
    "data/version_manifest.json",        # T2-K 新布局（主）
    "data/version_manifest_v2.json",     # master_test_runner_v8.sh 旧名（回退）
]
VERSION_DETAILS_DIR = "data/version_details"          # <host>.json（sha1 来源）
SERVER_JAR_FMT = "versions/{h}/server-{h}.jar"        # 与 master_v8 / T2-K 一致
LOADER_JAR = "dist/nexus-loader.jar"                  # javaagent 本体
CLIENT_HOST_DEFAULT = "1.20.4"                        # 客户端 harness 真实 client.jar 宿主
CLIENT_JAR_FMT = "versions/{h}/client-{h}.jar"        # launcher mainClass 不可混淆
QUOTA_MANIFEST_CANDIDATES = [                         # 配额 manifest（缺省 modset 来源）
    "data/round_v4_01.json",
    "data/round_v3_01.json",
]
MAPPINGS_FMT = "data/mappings/{h}_server_mappings.txt"  # 告警级（TranslationEngine）
# 模组候选池目录（依 fetch_round_v8.py / run_round_v2.sh 的放置惯例）
MOD_POOL_DIRS = [
    "mods", "plugins", "data/components",
    "data/component_pool", "data/heavy_pool", "dist/fixtures",
]
PLAN_OUT = "results/dual_end/plan.json"

# 服务端放置规则（镜像 fetch_round_v8.py：bukkit 家族进 plugins/，其余进 mods/）
BUKKIT_FAMILY = {"paper", "bukkit", "spigot", "purpur", "folia", "bukkit_like"}


def sha1_of(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def find_mod(rel_or_name):
    """在候选池目录中定位模组文件。返回绝对路径或 None。"""
    if "/" in rel_or_name or os.sep in rel_or_name:
        p = os.path.join(ROOT, rel_or_name)
        return p if os.path.isfile(p) else None
    for d in MOD_POOL_DIRS:
        p = os.path.join(ROOT, d, rel_or_name)
        if os.path.isfile(p):
            return p
    return None


def resolve_modset(args):
    """构建模组集条目列表 [{idx,file,path,eco,mc,sha1,stage_dir,origin}]。"""
    entries = []
    if args.modset:
        for i, name in enumerate([m.strip() for m in args.modset.split(",") if m.strip()], 1):
            entries.append(dict(idx=i, file=os.path.basename(name), query=name,
                                eco="unknown", mc="*", sha1=None,
                                stage_dir="mods", origin="explicit"))
    else:
        quota_path = next((p for p in QUOTA_MANIFEST_CANDIDATES
                           if os.path.isfile(os.path.join(ROOT, p))), None)
        if quota_path is None:
            return entries, None
        with open(os.path.join(ROOT, quota_path), encoding="utf-8") as f:
            slots = json.load(f).get("slots", [])
        for i, s in enumerate(slots[: max(1, args.slots)], 1):
            eco = s.get("eco") or s.get("loader") or "unknown"
            entries.append(dict(idx=i, file=s["file"], query=s["file"], eco=eco,
                                mc=s.get("mc", "*"), sha1=s.get("sha1"),
                                stage_dir="plugins" if eco in BUKKIT_FAMILY else "mods",
                                origin="quota:" + os.path.basename(quota_path)))
    # 定位 + 服务端放置目录
    for e in entries:
        e["path"] = find_mod(e["query"])
        if e.get("stage_dir") is None or e["origin"] == "explicit":
            e["stage_dir"] = "plugins" if e["eco"] in BUKKIT_FAMILY else "mods"
    return entries, (entries[0]["origin"].split(":", 1)[1]
                     if entries and entries[0]["origin"].startswith("quota:") else None)


def check_assets(hosts, modset, client_host):
    """返回 (assets, missing[], warnings[])；missing 非空 = 退出码 2。"""
    missing, warnings, assets = [], [], {}

    # [A] 版本清单（T2-K 主布局 + 旧名回退）
    manifest = None
    for cand in VERSION_MANIFEST_CANDIDATES:
        p = os.path.join(ROOT, cand)
        if os.path.isfile(p):
            manifest = cand
            break
    if manifest is None:
        missing.append("VERSION-MANIFEST: " + " 或 ".join(VERSION_MANIFEST_CANDIDATES))
        assets["versionManifest"] = None
    else:
        assets["versionManifest"] = manifest

    # [B] 每宿主 server jar（+ sha1 复核，version_details 可用时）
    assets["serverJars"] = {}
    for h in hosts:
        jar = SERVER_JAR_FMT.format(h=h)
        det = os.path.join(ROOT, VERSION_DETAILS_DIR, h + ".json")
        entry = dict(path=jar, present=os.path.isfile(os.path.join(ROOT, jar)),
                     sha1=None, sha1Ok=None)
        if not entry["present"]:
            missing.append("SERVER-JAR: %s" % jar)
        elif os.path.isfile(det):
            try:
                with open(det, encoding="utf-8") as f:
                    want = json.load(f)["downloads"]["server"]["sha1"]
                entry["sha1"] = want
                entry["sha1Ok"] = (sha1_of(os.path.join(ROOT, jar)) == want)
                if not entry["sha1Ok"]:
                    missing.append("SERVER-JAR-SHA1: %s (sha1 mismatch)" % jar)
            except Exception as exc:
                warnings.append("version_details %s 解析失败: %s" % (h, exc))
        else:
            warnings.append("data/version_details/%s.json 缺失：server jar 存在但 sha1 未复核" % h)
        assets["serverJars"][h] = entry

    # [C] nexus-loader.jar（双端共用 javaagent / harness 主类来源）
    loader = os.path.join(ROOT, LOADER_JAR)
    if os.path.isfile(loader):
        assets["loaderJar"] = dict(path=LOADER_JAR, bytes=os.path.getsize(loader))
    else:
        missing.append("LOADER-JAR: %s" % LOADER_JAR)
        assets["loaderJar"] = None

    # [D] 客户端 harness 真实 client.jar
    cjar = CLIENT_JAR_FMT.format(h=client_host)
    if os.path.isfile(os.path.join(ROOT, cjar)):
        assets["clientJar"] = dict(path=cjar, host=client_host,
                                   bytes=os.path.getsize(os.path.join(ROOT, cjar)))
    else:
        missing.append("CLIENT-JAR: %s" % cjar)
        assets["clientJar"] = None

    # [E] 模组集文件
    assets["modset"] = {}
    for e in modset:
        if e["path"]:
            rec = dict(path=os.path.relpath(e["path"], ROOT),
                       bytes=os.path.getsize(e["path"]), sha1Ok=None)
            if e.get("sha1"):
                rec["sha1Ok"] = (sha1_of(e["path"]) == e["sha1"])
                if not rec["sha1Ok"]:
                    missing.append("MOD-SHA1: %s (sha1 mismatch)" % e["file"])
        else:
            rec = None
            missing.append("MOD: %s（候选池 %s 均未命中）"
                           % (e["file"], "/".join(MOD_POOL_DIRS)))
        assets["modset"][e["file"]] = rec

    # [F] 告警级：官方映射（TranslationEngine 数据源；缺失仅降级跨版本转译）
    assets["mappings"] = {}
    for h in hosts:
        m = MAPPINGS_FMT.format(h=h)
        ok = os.path.isfile(os.path.join(ROOT, m))
        assets["mappings"][h] = dict(path=m, present=ok)
        if not ok:
            warnings.append("MAPPINGS: %s 缺失（跨版本转译降级，非阻塞）" % m)
    return assets, missing, warnings


# ============================================================================
# R6-11 依赖解析（SA-3.8 加固）：mods.toml / neoforge.mods.toml 声明 -> 依赖池
# modId+生态双实证定位 -> 传递递归（深度上限 + 环检测）-> stage_deps.json
# ----------------------------------------------------------------------------
# 根因（R6-11，t3c_forge_failures.json 实证）：dual_end 模组集 = 配额 manifest 前 N 槽，
# 声明依赖 jar（waystones->balm，槽 65/66）常落在窗口外 -> balm 从未进入
# stage/{mods,plugins} -> 内核 BY_MODID 同批挂载链无候选 -> waystones ×4
# NCDFE net.blay09.mods.balm.api.Balm。内核挂载链完好，缺的是 stage 段的依赖组装。
# 加固面（相对 runner 内嵌 [0b] heredoc 版）：
#   a. modId 匹配大小写不敏感 + 分隔符归一（_/-/. 剔除）+ 别名表 + displayName 索引；
#   b. mandatory=false 可选依赖不计缺失（optionalUnresolved 单列，命中仍并入）；
#   c. versionRange 区间匹配（[a,b]/[a,b)/[a,)/精确/逗号并集；不可解析 fail-open），
#      多候选优先满足区间者，仅剩不满足候选时仍并入但 versionOk=false 标记；
#   d. 传递依赖递归（深度上限 DEP_MAX_DEPTH=3，环检测 + 已解析记忆化 + 深度截断记账）；
#   e. 强制依赖缺失记 missingDependencies（reason + 诊断候选），供 judge 呈现；
#   f. 依赖已在模组集内 -> inModset 标记（内核 BY_MODID 同批挂载，不重复并入）。
# 退出码语义不变：依赖缺失仅 WARN（内核 "not present in batch" 同态），不阻断 dry-run。
# ============================================================================
DEPS_OUT_DEFAULT = "results/dual_end/stage_deps.json"
DEP_POOL_DIRS = [                        # 依赖池（data 池优先；data/components 为历史布局）
    "data/components", "data/component_pool", "data/heavy_pool",
    "mods", "plugins", "dist/fixtures",
]
PLATFORM_DEPS = {"minecraft", "forge", "neoforge", "java"}   # ModScanner 剔除面同构
TOML_ENTRIES = (("META-INF/mods.toml", "forge"),
                ("META-INF/neoforge.mods.toml", "neoforge"))
DEP_MAX_DEPTH = 3                        # 传递依赖递归深度上限（modset=0，直接依赖=1）
_SCAN_CACHE = {}                         # jar 绝对路径 -> scan_forge 结果（池索引+递归复用）

# modId 别名表：声明 modId 规范化形式 -> 池内可能的等价 modId/displayName 规范化形式。
# 仅收录"真实不同名"的常见缩写/改名（大小写与 _/- 分隔差异已由 _norm_id 归一，无需罗列）；
# 别名仅在精确 modId/displayName 未命中时作为兜底启用（避免同名家族 jar 误挂）。
MODID_ALIASES = {
    "jei": ("justenoughitems",),
    "justenoughitems": ("jei",),
    "rei": ("roughlyenoughitems",),
    "roughlyenoughitems": ("rei",),
    "tconstruct": ("tinkersconstruct",),
    "tinkersconstruct": ("tconstruct",),
    "yacl": ("yetanotherconfiglib",),
    "yetanotherconfiglib": ("yacl",),
    "clothconfig": ("clothconfiglib",),
    "ccl": ("codechickenlib",),
    "codechickenlib": ("ccl",),
    "cofhcore": ("cofh",),
    "cofh": ("cofhcore",),
    "immersiveengineering": ("ie",),
    "ie": ("immersiveengineering",),
    "farmersdelight": ("farmingdelight",),
}

_KV_STR = re.compile(r'^([A-Za-z0-9_.\-]+)\s*=\s*"([^"]*)"')          # modId="balm"
_KV_BARE = re.compile(r'^([A-Za-z0-9_.\-]+)\s*=\s*([^#]+?)\s*(?:#.*)?$')  # mandatory=true #optional
_RANGE_RE = re.compile(r"^([\[\(])\s*([^\,\]\)]*)\s*,\s*([^\]\)]*)\s*([\]\)])$")


def _norm_id(s):
    """modId/文件名归一：小写 + 剔除 _ - . 等分隔符（大小写与分隔符差异全部抹平）。"""
    return re.sub(r"[^a-z0-9]", "", (s or "").lower())


def _now_iso():
    return __import__("datetime").datetime.now().astimezone().isoformat(timespec="seconds")


def _dep_mandatory(dep_tbl):
    """mandatory 判定：mods.toml 的 mandatory 布尔优先；neoforge.mods.toml 用 type=required/optional。"""
    t = (dep_tbl.get("type") or "").strip().lower()
    m = dep_tbl.get("mandatory")
    if m is not None and str(m).strip() != "":
        return str(m).strip().lower() not in ("false", "no", "0")
    return t != "optional"


def parse_mini_toml(txt):
    """MiniToml 最小同构（ModScanner 口径）：表头 -> 标量 kv；'''/\"\"\" 多行块按奇偶翻页。

    容错面：表头行尾注释（jei 实测 `[[mods]] #mandatory`，旧正则因尾注释整表丢失）；
    真损坏的 `[[mods]]` 表头（缺左括号等）由调用方做 tolerant 回退。
    """
    tables, ml = [], {"'''": False, '"""': False}
    for line in txt.splitlines():
        s = line.strip()
        if not s:
            continue
        toggled = False
        for q in ("'''", '"""'):
            if s.count(q) % 2 == 1:          # 奇数次 = 块开/关行（关闭行不泄漏）
                ml[q] = not ml[q]
                toggled = True
        if toggled or any(ml.values()):
            continue
        m = (re.match(r"^\[\[(.*?)\]\]\s*(?:#.*)?$", s)
             or re.match(r"^\[(.*?)\]\]\s*(?:#.*)?$", s))   # 表头行尾注释容忍（jei: `[[mods]] #mandatory`）
        if m:
            tables.append([m.group(1).strip(), []])
            continue
        if not tables:
            continue
        kv = _KV_STR.match(s) or _KV_BARE.match(s)
        if kv:
            tables[-1][1].append((kv.group(1), kv.group(2)))
    return tables


def scan_forge(jarpath):
    """jar -> {modId, eco, version, displayName, deps[], tolerant, entry} 或 None（非本解析面）。

    deps[] 每项：{modId, mandatory, type, versionRange, ordering, side}。
    剔除面：minecraft/forge/neoforge/java 平台项（由调用方按 PLATFORM_DEPS 过滤）。
    """
    ap = os.path.abspath(jarpath)
    if ap in _SCAN_CACHE:
        return _SCAN_CACHE[ap]
    res = None
    try:
        with zipfile.ZipFile(ap) as z:
            names = set(z.namelist())
            for entry, eco in TOML_ENTRIES:
                if entry not in names:
                    continue
                tables = parse_mini_toml(z.read(entry).decode("utf-8", "replace"))
                mods_tbl = next((kv for h, kv in tables
                                 if _norm_id(h) == "mods" and any(k == "modId" for k, _ in kv)), None)
                tolerant = mods_tbl is None
                if mods_tbl is None:    # 损坏 [[mods]] 表头：首个非 dependencies.* 且含 modId 的表
                    mods_tbl = next((kv for h, kv in tables
                                     if not h.startswith("dependencies")
                                     and any(k == "modId" for k, _ in kv)), None)
                if mods_tbl is None:
                    continue
                meta = {}
                for k, v in mods_tbl:
                    meta.setdefault(k, v)
                modid = (meta.get("modId") or "").strip()
                deps = []
                for h, kvs in tables:
                    if not h.startswith("dependencies."):
                        continue
                    # 严格模式只认本 mod 的依赖表（防异 mod 依赖表泄漏）；容忍模式全量轮询
                    if not tolerant and h.split(".", 1)[1].strip().lower() != modid.lower():
                        continue
                    dd = {}
                    for k, v in kvs:
                        dd.setdefault(k, v)
                    dm = (dd.get("modId") or "").strip()
                    if not dm:
                        continue
                    deps.append(dict(modId=dm, mandatory=_dep_mandatory(dd),
                                     type=dd.get("type"), versionRange=dd.get("versionRange"),
                                     ordering=dd.get("ordering"), side=dd.get("side")))
                res = dict(modId=modid, eco=eco, version=meta.get("version"),
                           displayName=meta.get("displayName"), entry=entry,
                           tolerant=tolerant, deps=deps)
                break
    except Exception:
        res = None
    _SCAN_CACHE[ap] = res
    return res


# ---------------- 版本区间（Forge/Maven 最小实现；不可解析 fail-open） ----------------
def _ver_key(v):
    parts = [p for p in re.split(r"[^A-Za-z0-9]+", (v or "").lower()) if p]
    return tuple((1, int(p)) if p.isdigit() else (0, p) for p in parts)


def _ver_cmp(a, b):
    ka, kb = _ver_key(a), _ver_key(b)
    n = max(len(ka), len(kb))
    ka += ((0, ""),) * (n - len(ka))
    kb += ((0, ""),) * (n - len(kb))
    return (ka > kb) - (ka < kb)


def _range_satisfies(ver, rng):
    """versionRange 判定：[a,b] [a,b) (a,b] (a,b) [a,) [a] 精确版 / 逗号并集。"""
    if not rng or not str(rng).strip():
        return True
    if ver is None or not str(ver).strip():
        return True                      # 候选版本未知：fail-open，不误杀
    if "${" in str(ver):                 # 未展开占位符（Clumps: ${file.jarVersion}）视同未知
        return True
    r = str(rng).strip()
    m = _RANGE_RE.match(r)
    if m:
        lo_inc, hi_inc = m.group(1) == "[", m.group(4) == "]"
        lo, hi = m.group(2).strip(), m.group(3).strip()
        if lo:
            c = _ver_cmp(ver, lo)
            if c < 0 or (c == 0 and not lo_inc):
                return False
        if hi:
            c = _ver_cmp(ver, hi)
            if c > 0 or (c == 0 and not hi_inc):
                return False
        return True
    return any(p.strip() and _ver_cmp(ver, p.strip()) == 0 for p in r.split(","))


# ---------------- 依赖池索引 + 定位 ----------------
def build_pool_index():
    """扫描依赖池全部 jar 的 forge/neoforge 元数据 -> 条目索引（同 basename 首见优先）。"""
    entries, seen = [], set()
    for d in DEP_POOL_DIRS:
        dd = os.path.join(ROOT, d)
        if not os.path.isdir(dd):
            continue
        for fn in sorted(os.listdir(dd)):
            if not fn.endswith(".jar") or fn in seen:
                continue
            p = os.path.join(dd, fn)
            info = scan_forge(p)
            if not info or not info["modId"]:
                continue              # 非 forge/neoforge 元数据 jar 不进索引（双实证前提）
            seen.add(fn)
            entries.append(dict(file=fn, path=os.path.relpath(p, ROOT), modId=info["modId"],
                                eco=info["eco"], version=info.get("version"),
                                displayName=info.get("displayName")))
    return dict(entries=entries, dirs=[d for d in DEP_POOL_DIRS
                                       if os.path.isdir(os.path.join(ROOT, d))])


def locate_dep(dep, eco, vrange, pool, taken_files):
    """依赖池定位：modId（大小写/分隔符不敏感 + displayName）+ 生态双实证 + 别名兜底。

    命中顺序（严 -> 松，杜绝跨 mod/跨生态误挂）：
      1) modId / displayName 归一化精确等值；
      2) 别名表兜底（仅在 1) 全池无命中时启用，避免同家族 jar 顶替）；
      3) 文件名前缀预探测（内核 findPoolDependency 同构）——仍需 1)/2) 元数据实证。
    返回 (status, entry, extra)：status = staged | in-modset | missing；
    extra 含 versionOk / reason / candidates（诊断用）。
    """
    key = _norm_id(dep)
    if not key:
        return "missing", None, dict(reason="empty-modid", candidates=[])
    entries = pool["entries"]

    def match(keys):
        return [e for e in entries
                if _norm_id(e["modId"]) in keys or _norm_id(e.get("displayName")) in keys]

    hits = match({key})
    resolved_by = "modid"
    if not hits:                                    # 2) 别名兜底（常见缩写/改名）
        aliases = {_norm_id(a) for a in MODID_ALIASES.get(key, ())}
        if aliases:
            hits = match(aliases)
            resolved_by = "alias"
    fname_only = []
    if not hits:
        # 3) 文件名前缀预探测——仍需元数据实证，杜绝跨 mod 误挂
        fname_only = [e for e in entries if _norm_id(e["file"][:-4]).startswith(key)]
        hits = [e for e in fname_only
                if _norm_id(e["modId"]) == key or _norm_id(e.get("displayName")) == key]
    same_eco = [e for e in hits if e["eco"] == eco]
    other_eco = [e for e in hits if e["eco"] != eco]
    # 已在模组集 / 已并入：内核 BY_MODID 同批挂载，不重复 staging
    for e in same_eco:
        if e["file"] in taken_files:
            return "in-modset", e, dict(versionOk=_range_satisfies(e.get("version"), vrange))
    cand = [e for e in same_eco if e["file"] not in taken_files]
    if not cand:
        reason, detail = "not-found", []
        if other_eco:
            reason = "eco-mismatch"          # 池内有该 modId 但生态不符（如 curios-neoforge vs forge）
            detail = [dict(file=e["file"], eco=e["eco"]) for e in other_eco[:5]]
        elif fname_only:
            reason = "modid-mismatch"        # 文件名像但元数据 modId 不符
            detail = [dict(file=e["file"], modId=e["modId"], eco=e["eco"]) for e in fname_only[:5]]
        return "missing", None, dict(reason=reason, candidates=detail)
    # 4) 版本区间优选（多候选：优先满足 versionRange，其次最高版本）
    ok = [e for e in cand if _range_satisfies(e.get("version"), vrange)]
    best = max(ok or cand, key=lambda e: _ver_key(e.get("version")))
    return "staged", best, dict(versionOk=bool(ok), versionRange=vrange,
                                resolvedBy=resolved_by)


def resolve_dependencies(modset, pool, max_depth=DEP_MAX_DEPTH):
    """模组集依赖解析主入口：直接 + 传递依赖（深度上限/环检测）-> 结果字典。

    max_depth 语义：允许并入的依赖层级（1=仅直接依赖，0 等价 1；默认 3）。
    """
    limit = max(1, max_depth)
    entries = pool["entries"]
    modset_files = {e["file"] for e in modset if e.get("path")}
    quota_sha1 = _quota_sha1_index()
    by_mod, stage_files = {}, []
    missing, optional, cycles, depth_limited = [], [], [], []
    staged = {}                       # file -> 并入记录（去重 + 后续 taken_files 判定）
    resolved = {}                     # (normModId, eco) -> (status, entry, extra) 记忆化
    declared = [0]

    def sha1_for(fn, path):
        if fn in quota_sha1:
            return quota_sha1[fn], "quota"
        try:
            return sha1_of(os.path.join(ROOT, path)), "computed"
        except Exception:
            return None, "unavailable"

    def record(owner, dep, eco, depth, status, entry, extra):
        base = dict(dep=dep["modId"], eco=eco, depth=depth, mandatory=dep["mandatory"],
                    versionRange=dep.get("versionRange"), ordering=dep.get("ordering"),
                    side=dep.get("side"))
        if status == "staged":
            fn = entry["file"]
            vok = _range_satisfies(entry.get("version"), dep.get("versionRange"))
            if fn in staged:      # 跨 mod 共享依赖（记忆化命中）：仅补归属，不重复并入
                by_mod.setdefault(owner, []).append(
                    dict(base, file=fn, path=entry["path"], sha1=staged[fn].get("sha1"),
                         versionOk=vok, shared=True))
                return
            sh, sh_src = sha1_for(fn, entry["path"])
            rec = dict(base, file=fn, path=entry["path"], sha1=sh, sha1Source=sh_src,
                       versionOk=vok, resolvedBy=extra.get("resolvedBy", "modid"))
            by_mod.setdefault(owner, []).append(rec)
            stage_files.append(dict(file=fn, path=entry["path"], eco=eco, dep=dep["modId"],
                                    sha1=sh, depth=depth, mandatory=dep["mandatory"],
                                    versionRange=dep.get("versionRange"),
                                    versionOk=vok, **{"for": owner}))
            staged[fn] = rec
        elif status == "in-modset":
            by_mod.setdefault(owner, []).append(
                dict(base, file=entry["file"], path=entry["path"], inModset=True,
                     versionOk=extra.get("versionOk")))
        else:
            item = dict(base, mod=owner, reason=extra.get("reason", "not-found"),
                        candidates=extra.get("candidates", []))
            (missing if dep["mandatory"] else optional).append(item)

    def visit(jar_path, owner_file, depth, stack):
        """递归：depth = 声明 jar 自身深度（modset=0）；其依赖记 depth+1。"""
        if depth > limit:                          # 防御：超出上限的层级不再扫描
            return
        info = scan_forge(jar_path)
        if not info:
            return
        eco = info["eco"]
        stack = stack | {(_norm_id(info["modId"]), eco)}
        for dep in info["deps"]:
            nk = _norm_id(dep["modId"])
            if not nk or nk in PLATFORM_DEPS:
                continue
            key = (nk, eco)
            declared[0] += 1
            if key in stack:                       # 环检测（含自环）
                cycles.append(dict(mod=owner_file, dep=dep["modId"], eco=eco,
                                   depth=depth + 1, mandatory=dep["mandatory"]))
                continue
            if key in resolved:                    # 记忆化：跨 mod 共享依赖不重复定位/并入
                st, ent, ex = resolved[key]
                record(owner_file, dep, eco, depth + 1, st, ent, ex)
                continue
            if depth + 1 > limit:                  # 传递深度上限：记账不递归
                depth_limited.append(dict(mod=owner_file, dep=dep["modId"], eco=eco,
                                          depth=depth + 1, mandatory=dep["mandatory"]))
                continue
            status, entry, extra = locate_dep(dep["modId"], eco, dep.get("versionRange"),
                                              pool, modset_files | set(staged))
            resolved[key] = (status, entry, extra)
            record(owner_file, dep, eco, depth + 1, status, entry, extra)
            if status == "staged":                 # 传递依赖：递归进依赖 jar 的声明
                visit(os.path.join(ROOT, entry["path"]), entry["file"], depth + 1, stack)

    scanned = 0
    for e in modset:
        if not e.get("path") or not scan_forge(e["path"]):
            continue                               # bukkit/fabric/远古 jar 不在本解析面
        scanned += 1
        visit(e["path"], e["file"], 0, frozenset())

    in_modset = sum(1 for recs in by_mod.values() for r in recs if r.get("inModset"))
    stats = dict(modsetScanned=scanned, modsetTotal=len(modset),
                 poolJars=len(entries), poolDirs=pool["dirs"],
                 declaredDeps=declared[0], staged=len(stage_files), inModset=in_modset,
                 missing=len(missing), optionalUnresolved=len(optional),
                 cycles=len(cycles), depthLimited=len(depth_limited), maxDepth=limit)
    return dict(generatedAt=_now_iso(), modsetCount=len(modset), byMod=by_mod,
                stageFiles=stage_files, missingDependencies=missing,
                optionalUnresolved=optional, cycles=cycles, depthLimited=depth_limited,
                stats=stats)


def _quota_sha1_index():
    """配额 manifest 的 file -> sha1 记账面（依赖 jar sha1 来源；缺 manifest 时为空）。"""
    idx = {}
    for cand in QUOTA_MANIFEST_CANDIDATES:
        p = os.path.join(ROOT, cand)
        if not os.path.isfile(p):
            continue
        try:
            with open(p, encoding="utf-8") as f:
                for s in json.load(f).get("slots", []):
                    if s.get("file") and s.get("sha1"):
                        idx[s["file"]] = s["sha1"]
        except Exception:
            pass
        break
    return idx


def write_stage_deps(result, out_rel):
    out = os.path.join(ROOT, out_rel)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        json.dump(result, f, indent=1, ensure_ascii=False)
    return out


def main():
    global_parser = argparse.ArgumentParser(description="双端联合测试计划构建 + 资产校验")
    global_parser.add_argument("--hosts", default=",".join(KNOWN_HOSTS))
    global_parser.add_argument("--slots", type=int, default=16)
    global_parser.add_argument("--modset", default=None)
    global_parser.add_argument("--client-host", default=CLIENT_HOST_DEFAULT)
    global_parser.add_argument("--plan-out", default=PLAN_OUT)
    # ---- R6-11 依赖解析（SA-3.8 加固）----
    global_parser.add_argument("--deps-out", default=DEPS_OUT_DEFAULT,
                               help="stage_deps.json 输出路径（空串 = 不写文件，仅进 plan.json）")
    global_parser.add_argument("--no-deps", action="store_true",
                               help="跳过 R6-11 依赖解析（仅资产校验）")
    global_parser.add_argument("--dep-max-depth", type=int, default=DEP_MAX_DEPTH,
                               help="传递依赖并入层级上限（1=仅直接依赖，默认 %d）" % DEP_MAX_DEPTH)
    global_parser.add_argument("--dry-run", action="store_true",
                               help="兼容参数：计划构建本身即 dry-run（不启动任何游戏进程），恒为真")
    args = global_parser.parse_args()

    # 宿主合法性（未知宿主直接拒绝——红线：不做单宿主退化，也不猜版本）
    hosts = [h.strip() for h in args.hosts.split(",") if h.strip()]
    bad = [h for h in hosts if h not in KNOWN_HOSTS]
    if bad or not hosts:
        print("FATAL: 未知宿主版本 %s（合法集合: %s）" % (bad or "空", ",".join(KNOWN_HOSTS)),
              file=sys.stderr)
        return 64
    if len(set(hosts)) != len(hosts):
        print("FATAL: --hosts 存在重复项", file=sys.stderr)
        return 64
    if args.slots < 1:
        print("FATAL: --slots 必须 >= 1", file=sys.stderr)
        return 64
    if args.dep_max_depth < 0 or args.dep_max_depth > 8:
        print("FATAL: --dep-max-depth 取值范围 0..8", file=sys.stderr)
        return 64

    modset, quota_src = resolve_modset(args)
    if not modset:
        print("FATAL: 模组集为空（配额 manifest 缺失：%s；或 --modset 未给出）"
              % " / ".join(QUOTA_MANIFEST_CANDIDATES), file=sys.stderr)
        return 64

    assets, missing, warnings = check_assets(hosts, modset, args.client_host)

    # ---------- R6-11 依赖解析（SA-3.8 加固；缺失不阻断，仅 WARN + 记账） ----------
    deps = None
    deps_out = None
    if not args.no_deps:
        try:
            pool = build_pool_index()
            deps = resolve_dependencies(modset, pool, args.dep_max_depth)
            if args.deps_out:
                deps_out = write_stage_deps(deps, args.deps_out)
        except Exception as exc:                     # 依赖解析失败不改变资产门禁语义
            warnings.append("DEPS-RESOLVE: 依赖解析异常（降级为空集）: %s" % exc)
            deps = None
        else:
            for it in deps["missingDependencies"]:
                warnings.append(
                    "DEP-MISSING: %s -> %s (%s, mandatory, range=%s, reason=%s)"
                    % (it["mod"], it["dep"], it["eco"], it.get("versionRange") or "*",
                       it["reason"]))
            for it in deps["cycles"]:
                warnings.append("DEP-CYCLE: %s -> %s (%s, depth=%d) 环检测跳过"
                                % (it["mod"], it["dep"], it["eco"], it["depth"]))
            for it in deps["depthLimited"]:
                warnings.append("DEP-DEPTH-LIMIT: %s -> %s (%s, depth=%d > max %d) 未展开"
                                % (it["mod"], it["dep"], it["eco"], it["depth"],
                                   deps["stats"]["maxDepth"]))

    plan = dict(
        generatedAt=_now_iso(),
        hosts=hosts, slotsPerHost=len(modset),
        modsetSource=args.modset and ("explicit:%d files" % len(modset))
                     or ("quota:%s (前 %d 槽)" % (quota_src, len(modset))),
        clientHost=args.client_host,
        modset=[dict(idx=e["idx"], file=e["file"], eco=e["eco"], mc=e["mc"],
                     sha1=e.get("sha1"), stageDir=e["stage_dir"],
                     path=e["path"] and os.path.relpath(e["path"], ROOT))
                for e in modset],
        assets=assets, missing=missing, warnings=warnings,
        dependencies=(None if deps is None else dict(
            depsOut=(args.deps_out and deps_out), stats=deps["stats"], byMod=deps["byMod"],
            stageFiles=deps["stageFiles"],
            missingDependencies=deps["missingDependencies"],
            optionalUnresolved=deps["optionalUnresolved"], cycles=deps["cycles"],
            depthLimited=deps["depthLimited"])),
    )
    os.makedirs(os.path.dirname(os.path.join(ROOT, args.plan_out)), exist_ok=True)
    with open(os.path.join(ROOT, args.plan_out), "w", encoding="utf-8") as f:
        json.dump(plan, f, indent=1, ensure_ascii=False)

    # ---------- 人类可读计划 ----------
    print("===== NEXUS 双端联合测试计划（T2-L dual_end） =====")
    print("root: %s" % ROOT)
    print("hosts(%d): %s" % (len(hosts), ",".join(hosts)))
    print("slots/host: %d | modset source: %s | mods: %d"
          % (plan["slotsPerHost"], plan["modsetSource"], len(modset)))
    print("client harness host: %s（真实 client.jar，launcher mainClass 不可混淆）"
          % args.client_host)
    print("")
    print("-- 资产就位（硬性）")
    a = assets
    print("  version-manifest : %s" % (a["versionManifest"] or "MISSING"))
    for h in hosts:
        s = a["serverJars"][h]
        tail = "sha1-OK" if s["sha1Ok"] else ("sha1-mismatch" if s["sha1Ok"] is False
                                               else "sha1-unverified")
        print("  server jar %-7s: %s [%s]" % (h, s["path"], "OK " + tail if s["present"]
                                              else "MISSING"))
    print("  loader jar       : %s" % (a["loaderJar"] and a["loaderJar"]["path"] or "MISSING"))
    print("  client jar       : %s" % (a["clientJar"] and a["clientJar"]["path"] or "MISSING"))
    print("-- 模组集（%d 项，双端同集）" % len(modset))
    for e in modset:
        rec = assets["modset"].get(e["file"])
        st = "OK" if rec else "MISSING"
        sha = ""
        if rec:
            sha = ("sha1-OK" if rec["sha1Ok"]
                   else ("sha1-MISMATCH" if rec["sha1Ok"] is False else ""))
        print("  [%02d] %-46s %-8s %-8s -> stage/%-7s %s %s"
              % (e["idx"], e["file"], e["eco"], e["mc"], e["stage_dir"], st, sha))
    # ---------- R6-11 依赖解析结果 ----------
    if deps is not None:
        st = deps["stats"]
        print("-- R6-11 依赖解析（mods.toml/neoforge.mods.toml -> 依赖池 modId+生态双实证）")
        for s in deps["stageFiles"]:
            print("   dep-resolve: %-46s -> %-46s (dep=%s, %s, depth=%d, sha1=%s, %s)"
                  % (s["for"], s["file"], s["dep"], s["eco"], s["depth"],
                     (s.get("sha1") or "unverified")[:12],
                     "range-OK" if s["versionOk"] else "range-UNSATISFIED"))
        for owner in sorted(deps["byMod"]):
            for r in deps["byMod"][owner]:
                if r.get("inModset"):
                    print("   dep-in-modset: %-46s -> %-46s (dep=%s, %s, 内核同批挂载)"
                          % (owner, r["file"], r["dep"], r["eco"]))
        for it in deps["missingDependencies"]:
            print("   WARN dep-missing: %s -> %s (%s, mandatory, range=%s, reason=%s)"
                  % (it["mod"], it["dep"], it["eco"], it.get("versionRange") or "*",
                     it["reason"]))
        for it in deps["optionalUnresolved"]:
            print("   dep-optional: %s -> %s (%s, optional, range=%s) 未命中（不计缺失）"
                  % (it["mod"], it["dep"], it["eco"], it.get("versionRange") or "*"))
        print("   依赖解析: %d/%d jar 扫描, 池 %d jar 索引, 声明 %d, 并入 %d, "
              "模组集内 %d, 缺失 %d（强制）/%d（可选）, 环 %d, 深度截断 %d -> %s"
              % (st["modsetScanned"], st["modsetTotal"], st["poolJars"],
                 st["declaredDeps"], st["staged"], st["inModset"], st["missing"],
                 st["optionalUnresolved"], st["cycles"], st["depthLimited"],
                 (args.deps_out and deps_out) or "(仅 plan.json)"))
    print("-- 每宿主槽位计划")
    for h in hosts:
        mp = a["mappings"][h]["present"]
        print("  host %-7s: server=%s 双端判定（server 端 javaagent 启动 + "
              "ClientHarness 客户端端 %d mods）mappings=%s"
              % (h, a["serverJars"][h]["path"], len(modset), "yes" if mp else "warn-missing"))
    if warnings:
        print("-- 告警（不阻塞）")
        for w in warnings:
            print("  WARN %s" % w)

    if missing:
        print("")
        print("缺失清单（%d 项，T2-K 对账单；明细已写入 %s）：" % (len(missing), args.plan_out))
        for m in missing:
            print("  MISSING %s" % m)
        return 2
    print("")
    print("资产齐备：dry-run PASS（未启动任何游戏进程）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
