#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
depscan.py — NexusLoader v9.6 R4-6 整合包依赖冲突静态检测器（自 /tmp/depscan.py 迁入仓库，
R3-14 交付物固化 + R4-6 扩展「预期 FAILED：缺依赖」类别）。

modpack_test_runner.sh --depscan 前置步骤自动调用（清单落盘后、plan_slots 前）；
亦可独立运行。对解包后的整合包（runner manifest.csv + 解包树）逐 jar/zip 读取 mod
元数据，判定面与 src/nexus/load/EcosystemDetector.java 的识别链对齐：
  bukkit(plugin.yml/paper-plugin.yml) → fabric(fabric.mod.json) → quilt(quilt.mod.json)
  → neoforge(META-INF/neoforge.mods.toml) → forge(META-INF/mods.toml, 容忍损坏表头
  "[ods]]"→"[[mods]]", ${file.jarVersion} 回填 MANIFEST Implementation-Version)
  → liteloader(litemod.json) → rift(riftmod.json) → 旧Forge(mcmod.info, 兼容
  "dependencies"/"dependancies" 两种真实拼写) → Beta 服 Mod 约定
  (net/minecraft/server/mod_*.class → modid=类简名) → legacy-classdump(BTW/MITE 型
  松散类分布) → server-core(整合包自带 CraftBukkit 核心, 仅作类基线不作模组)

产出清单：
  A. 重复 modid（同 modid 多文件，含版本+来源 jar）
  B. 依赖缺失（depends/requires 声明 vs 包内 modid 集合差；jar-in-jar(META-INF/jars)
     视为运行期提供；软依赖单列）—— R4-6 起标注「预期 FAILED：缺依赖」
  C. 版本冲突（同 modid 多版本共存 —— HMCL/Forge 语义典型崩溃源）
  D. 组内 class 级重叠（运行时风险预判）
  E. 无元数据 / server-core / 不可读
  F. beta 服 Mod 类引用闭环（R4-6 新增）：mod_*.class 字节码常量池引用 vs 包内
     mod 类池（含 server-core 内嵌 mod_*）；未解析引用 → 「预期 FAILED：缺依赖」
     （沙箱单槽位语义下此槽位真跑预期结果为 FAILED(loader)，非崩溃语义）。

用法：
  python3 scripts/depscan.py --manifest <manifest.csv> [--extra-root <dir>]... [--top 20]
                             [--json <out.json>]
"""
import argparse
import json
import os
import re
import sys
import tomllib
import zipfile

try:
    import yaml  # pyyaml（plugin.yml 实解析，同 EcosystemDetector MiniYaml 语义）
except ImportError:
    yaml = None

# 平台/加载器虚拟 modid —— 不计入"依赖缺失"（由宿主或加载器提供）
PLATFORM_IDS = {
    "minecraft", "forge", "neoforge", "fml", "mc", "mcp", "java",
    "fabricloader", "fabric-loader", "quilt_loader", "quilted_fabric_loader",
    "quilt_base", "liteloader", "rift", "meddle",
    "bukkit", "craftbukkit", "spigot", "paper", "papermc", "bungeecord",
    "legacy-fabric-loader", "hardcore-fabric", "hfabric",
}

# runner 清单非模组工件过滤（与 modpack_test_runner.sh is_nonmod_artifact 同源）
NONMOD_PAT = ("nexus-loader", "nexus-verifier", "nexus-installer", "fixture-",
              "minecraft-exported-crash-info", "nexus-source", "file.zip")

TOML_REPAIR = [  # 真实损坏样本容错（Morph-1.16.5 实测 "[ods]]"）
    (re.compile(r"(?m)^\[\s*ods\]\]\s*$"), "[[mods]]"),
    (re.compile(r"(?m)^\[\s*\[ods\]\]\s*$"), "[[mods]]"),
]
MOD_CLASS_RE = re.compile(r"(?:^|/)mod_([A-Za-z0-9_]+)\.class$")
# beta 服 Mod 类引用：常量池 UTF8 中以 "/"（内部名）、"."（Class.forName 字符串）、
# 长度字节/其他非标识符字符开头的 mod_* 记号（排除 "x_mod_" 类内嵌标识符形态）。
# 真实语料形态：net/minecraft/server/mod_SolarStove、net.minecraft.server.mod_SolarStove、
# mod_PortalGun_world.properties（资源名，同计入引用面——弱风险，与 R3-14 口径一致）。
MODREF_RE = re.compile(rb"(?:^|[^A-Za-z0-9_/])mod_([A-Za-z0-9_]+)")

EXPECTED_FAILED_DEP = "预期FAILED:缺依赖（单槽位真跑预期 FAILED(loader)，非崩溃语义）"


class Mod:
    __slots__ = ("modid", "name", "version", "eco", "evidence", "mc", "requires",
                 "soft", "breaks", "provides", "file", "group", "tag")

    def __init__(self, modid, name, version, eco, evidence, file, group,
                 mc=None, requires=None, soft=None, breaks=None, provides=None, tag=""):
        self.modid, self.name, self.version, self.eco, self.evidence = modid, name, version, eco, evidence
        self.file, self.group, self.tag = file, group, tag
        self.mc = mc or []
        self.requires = requires or []   # (dep_id, constraint) 硬依赖
        self.soft = soft or []           # 软依赖
        self.breaks = breaks or []
        self.provides = provides or []   # 额外提供的 modid（jar-in-jar 等）


# ---------------------------------------------------------------- 元数据读取

def read_meta_bytes(zf, name):
    try:
        return zf.read(name)
    except KeyError:
        return None


def try_yaml(data):
    if yaml is None:
        return None
    try:
        return yaml.safe_load(data.decode("utf-8", "replace"))
    except Exception:
        return None


def toml_repair_load(text):
    for pat, rep in TOML_REPAIR:
        text = pat.sub(rep, text)
    try:
        return tomllib.loads(text)
    except Exception:
        m = re.search(r'modId\s*=\s*"([^"]+)"', text)
        return {"mods": [{"modId": m.group(1)}] if m else []}


def parse_bukkit(zf, path):
    for meta in ("plugin.yml", "paper-plugin.yml"):
        raw = read_meta_bytes(zf, meta)
        if raw is None:
            continue
        doc = try_yaml(raw)
        if not isinstance(doc, dict) or not doc.get("main"):
            continue
        dep = doc.get("depends") or []
        soft = doc.get("softdepend") or []
        if isinstance(dep, str):
            dep = [dep]
        if isinstance(soft, str):
            soft = [soft]
        mc = [str(doc["api-version"])] if doc.get("api-version") else []
        return [Mod(str(doc.get("name") or os.path.basename(path)).lower().replace(" ", "_"),
                    doc.get("name"), str(doc.get("version") or "?"), "bukkit",
                    meta, path, None, mc,
                    [(str(x).lower().replace(" ", "_"), "*") for x in dep],
                    [(str(x).lower().replace(" ", "_"), "*") for x in soft])]
    return None


def parse_fabric(zf, path, group=None):
    raw = read_meta_bytes(zf, "fabric.mod.json")
    if raw is None:
        return None
    try:
        doc = json.loads(raw.decode("utf-8", "replace"))
    except Exception:
        return None
    if not isinstance(doc, dict) or not doc.get("id"):
        return None

    def dep_pairs(section):
        out = []
        if isinstance(section, dict):
            out = [(str(k).lower(), str(v)) for k, v in section.items()]
        elif isinstance(section, list):
            out = [(str(k).lower().replace(" ", "_"), "*") for k in section]
        return out

    requires = dep_pairs(doc.get("depends"))
    soft = dep_pairs(doc.get("recommends")) + dep_pairs(doc.get("suggests"))
    brks = [k for k, _ in dep_pairs(doc.get("breaks"))]
    mc = []
    if isinstance(doc.get("depends"), dict):
        mcdep = doc["depends"].get("minecraft")
        if isinstance(mcdep, str):
            mc = [mcdep]
    return [Mod(str(doc["id"]).lower(), doc.get("name"), str(doc.get("version") or "?"),
                "fabric", "fabric.mod.json", path, group, mc, requires, soft, brks,
                [str(p).lower() for p in (doc.get("provides") or [])])]


def parse_quilt(zf, path):
    raw = read_meta_bytes(zf, "quilt.mod.json")
    if raw is None:
        return None
    try:
        doc = json.loads(raw.decode("utf-8", "replace"))
    except Exception:
        return None
    ql = doc.get("quilt_loader") if isinstance(doc, dict) else None
    if not isinstance(ql, dict) or not ql.get("id"):
        return None
    dep = ql.get("depends") or {}
    req = [(str(k).lower(), str(v)) for k, v in dep.items()] if isinstance(dep, dict) else []
    return [Mod(str(ql["id"]).lower(), ql.get("group", ""), str(ql.get("version") or "?"),
                "quilt", "quilt.mod.json", path, None, [], req)]


def _toml_mods(doc, eco, toml_name, zf, path):
    if not isinstance(doc, dict):
        return None
    blocks = doc.get("mods")
    if blocks is None:
        return None
    man_ver = None
    try:
        m = re.search(rb"Implementation-Version:\s*(\S+)", zf.read("META-INF/MANIFEST.MF"))
        if m:
            man_ver = m.group(1).decode()
    except KeyError:
        pass
    idver = []
    for blk in blocks:
        modid = blk.get("modId") or blk.get("id")
        if not modid:
            continue
        ver = blk.get("version")
        if not ver or (isinstance(ver, str) and "${" in ver):
            ver = man_ver or ver or "?"  # FML 真实行为：${file.jarVersion} 回填清单版本
        idver.append((modid, ver))
    if not idver:
        return None
    req_by, soft_by = {}, {}
    for key, val in doc.items():
        m = re.match(r"^dependencies\.(.+)$", key)
        if not m or not isinstance(val, list):
            continue
        tgt = m.group(1).lower()
        for e in val:
            if not isinstance(e, dict):
                continue
            dep_id = (e.get("modId") or "").lower()
            if not dep_id:
                continue
            mandatory = e.get("mandatory", None)
            ntype = e.get("type", None)
            is_soft = (mandatory is False) or (ntype in ("optional", "discouraged"))
            (soft_by if is_soft else req_by).setdefault(tgt, []).append(
                (dep_id, str(e.get("versionRange") or e.get("version") or "*")))
    out = []
    for modid, ver in idver:
        out.append(Mod(modid.lower(), modid, ver, eco, toml_name, path, None, [],
                       req_by.get(modid.lower(), []), soft_by.get(modid.lower(), [])))
    return out


def parse_mcmodinfo(zf, path):
    raw = read_meta_bytes(zf, "mcmod.info")
    if raw is None:
        return None
    try:
        doc = json.loads(raw.decode("utf-8", "replace"))
    except Exception:
        return None
    if isinstance(doc, dict):
        doc = doc.get("modList") or doc.get("modlist") or []
    if not isinstance(doc, list) or not doc:
        return None
    out = []
    for e in doc:
        if not isinstance(e, dict) or not e.get("modid"):
            continue
        # 真实语料两种拼写：PortalGun 用 "dependencies"、Morph-1.12.2 用 "dependancies"
        deps = e.get("dependencies") or e.get("dependancies") or []
        if isinstance(deps, str):
            deps = [deps]
        mc = [e["mcversion"]] if e.get("mcversion") else []
        out.append(Mod(str(e["modid"]).lower(), e.get("name"), str(e.get("version") or "?"),
                       "forge-legacy", "mcmod.info", path, None, mc,
                       [(str(x).lower().replace(" ", "_"), "*") for x in deps]))
    return out or None


def parse_simple_json(zf, path, meta, eco, mk_id, mk_ver):
    raw = read_meta_bytes(zf, meta)
    if raw is None:
        return None
    try:
        doc = json.loads(raw.decode("utf-8", "replace"))
    except Exception:
        return None
    if not isinstance(doc, dict):
        return None
    mid = mk_id(doc)
    if not mid:
        return None
    return [Mod(str(mid).lower(), doc.get("name"), str(mk_ver(doc) or "?"), eco, meta,
                path, None, [],
                [str(doc.get("mcversion"))] if doc.get("mcversion") else [])]


def nested_jar_ids(zf):
    """fabric jar-in-jar：META-INF/jars/*.jar 内 fabric.mod.json id → 运行期提供。"""
    ids = []
    for n in zf.namelist():
        if n.startswith("META-INF/jars/") and n.endswith(".jar"):
            try:
                import io
                with zipfile.ZipFile(io.BytesIO(zf.read(n))) as nz:
                    raw = read_meta_bytes(nz, "fabric.mod.json")
                    if raw:
                        d = json.loads(raw.decode("utf-8", "replace"))
                        if isinstance(d, dict) and d.get("id"):
                            ids.append(str(d["id"]).lower())
            except Exception:
                pass
    return ids


def beta_mod_refs(zf, names):
    """beta 服 Mod 类引用集合：扫描 .class 常量池 UTF8 中的 mod_* 记号（字节级）。"""
    refs = set()
    for n in names:
        if not n.endswith(".class"):
            continue
        try:
            data = zf.read(n)
        except Exception:
            continue
        for m in MODREF_RE.finditer(data):
            refs.add("mod_" + m.group(1).decode("ascii", "replace"))
    return refs


def scan_archive(path, group, tag=""):
    """返回 (mods, evidence, classes, mod_refs)；evidence 为生态判定证据串，
    mod_refs 仅对 beta-server 生态文件计算（其余为空集）。"""
    if not zipfile.is_zipfile(path):
        return [], "unreadable:not-a-zip", set(), set()
    try:
        with zipfile.ZipFile(path) as zf:
            names = zf.namelist()
            # 整合包自带服务器核心（CraftBukkit b1.7.3 等修改版）：类基线，非模组
            if "org/bukkit/" in names and len(names) > 5000:
                embedded = sorted({m.group(1) for n in names if (m := MOD_CLASS_RE.search(n))})
                return [], ("server-core(craftbukkit;entries=%d;embedded-mods=%s)"
                            % (len(names), ",".join("mod_" + x for x in embedded) or "-")), set(), set()
            classes = {n[:-len(".class")] for n in names if n.endswith(".class")}
            chain = [
                ("bukkit", lambda: parse_bukkit(zf, path)),
                ("fabric", lambda: parse_fabric(zf, path)),
                ("quilt", lambda: parse_quilt(zf, path)),
                ("neoforge", lambda: _toml_mods(
                    toml_repair_load(zf.read("META-INF/neoforge.mods.toml").decode("utf-8", "replace")),
                    "neoforge", "META-INF/neoforge.mods.toml", zf, path)
                    if "META-INF/neoforge.mods.toml" in names else None),
                ("forge", lambda: _toml_mods(
                    toml_repair_load(zf.read("META-INF/mods.toml").decode("utf-8", "replace")),
                    "forge", "META-INF/mods.toml", zf, path)
                    if "META-INF/mods.toml" in names else None),
                ("liteloader", lambda: parse_simple_json(zf, path, "litemod.json", "liteloader",
                                                          lambda d: d.get("name"), lambda d: d.get("version"))),
                ("rift", lambda: parse_simple_json(zf, path, "riftmod.json", "rift",
                                                   lambda d: d.get("id"), lambda d: d.get("version"))),
                ("forge-legacy", lambda: parse_mcmodinfo(zf, path)),
            ]
            for eco, fn in chain:
                try:
                    r = fn()
                except Exception:
                    r = None  # 单格式解析失败不中断（不可读 jar 不抛异常语义）
                if r:
                    nj = nested_jar_ids(zf)
                    for m in r:
                        m.group, m.tag = group, tag
                        if nj:
                            m.provides = list(dict.fromkeys(m.provides + nj))
                    if nj:
                        for m in r:
                            m.evidence += "+jar-in-jar×%d" % len(nj)
                    return r, eco, classes, set()
            # Beta 服 Mod 约定：net/minecraft/server/mod_*.class → modid=类简名
            modids = []
            for n in names:
                m = MOD_CLASS_RE.search(n)
                if m:
                    mid = "mod_" + m.group(1)
                    if mid not in modids:
                        modids.append(mid)
            if modids:
                ev = "beta-server:mod_*.class×%d" % len(modids)
                return ([Mod(mid, mid, "?", "beta-server", ev, path, group, tag=tag)
                         for mid in modids], ev, classes, beta_mod_refs(zf, names))
            # 松散类分布（BTW/MITE 型）：无任何元数据 → legacy-classdump
            top = sorted({n.split("/")[0] for n in names if "/" in n})[:3]
            return [], "legacy-classdump(top:%s;entries=%d)" % (",".join(top), len(names)), classes, set()
    except Exception as e:
        return [], "unreadable:%s" % type(e).__name__, set(), set()


# ---------------------------------------------------------------- 分组与分析

def group_of(path, extra_root=None):
    p = os.path.abspath(path)
    if "__nested__" in p:
        rel = p.split("__nested__", 1)[1].lstrip("/")
        return "pack:" + rel.split(os.sep, 1)[0]
    if extra_root and p.startswith(os.path.abspath(extra_root) + os.sep):
        return "pack:extracted-toplevel"
    return "standalone"


def is_container_zip(path):
    """整合包容器 zip（.minecraft/Multiplayer 等实例结构），非单模组。"""
    try:
        with zipfile.ZipFile(path) as zf:
            inner = zf.namelist()
            tops = {n.split("/")[0] for n in inner}
            if any(x in tops for x in (".minecraft", "minecraft", "Multiplayer", "Singleplayer")):
                return True
            return any("/bin/" in n for n in inner[:80])
    except Exception:
        return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--manifest")
    ap.add_argument("--extra-root", action="append", default=[])
    ap.add_argument("--top", type=int, default=20)
    ap.add_argument("--json")
    args = ap.parse_args()

    files = []  # (path, group, tag)  tag: ""=入槽位; "runner-sha8-dedup"; "on-disk-only"
    seen = set()
    if args.manifest:
        import csv
        with open(args.manifest, newline="", encoding="utf-8") as f:
            for row in csv.DictReader(f):
                p = row.get("path")
                if not p or not os.path.isfile(p) or p in seen:
                    continue
                seen.add(p)
                files.append((p, group_of(p), "" if not (row.get("dup") or "") else "runner-sha8-dedup"))
    for root in args.extra_root:
        for dirpath, _dirs, fs in os.walk(root):
            for fn in sorted(fs):
                if not fn.lower().endswith((".jar", ".zip")):
                    continue
                if any(fn.startswith(k) for k in NONMOD_PAT):
                    continue
                p = os.path.join(dirpath, fn)
                if p in seen:
                    continue
                seen.add(p)
                if is_container_zip(p):
                    continue  # 已展开的整合包容器不作为单模组扫描
                files.append((p, group_of(p, root), "on-disk-only"))

    mods, unreads, nometa, special = [], [], [], []
    class_map = {}  # (group, class) -> [files]
    file_mod_pool = {}  # group -> set(mod_X)  包内 mod 类池（beta 引用闭环解析用）
    file_refs = {}   # basename -> set(mod_X)  beta-server 文件的 mod_* 引用
    for path, grp, tag in files:
        ms, ev, classes, refs = scan_archive(path, grp, tag)
        if ev.startswith("unreadable"):
            unreads.append((os.path.basename(path), ev))
        elif ev.startswith("server-core"):
            special.append((os.path.basename(path), ev))
        elif not ms:
            nometa.append((os.path.basename(path), ev))
        else:
            mods.extend(ms)
        if not ev.startswith("server-core"):
            for c in classes:
                class_map.setdefault((grp, c), []).append(os.path.basename(path))
        else:
            # server-core 内嵌 mod_* → 类基线（引用闭环可解析，但不作为模组身份）
            for c in classes:
                m = re.search(r"(?:^|/)mod_([A-Za-z0-9_]+)$", c)
                if m:
                    file_mod_pool.setdefault(grp, set()).add("mod_" + m.group(1))
        if ms and ms[0].eco == "beta-server":
            file_refs[os.path.basename(path)] = refs
        for c in classes:
            m = re.search(r"(?:^|/)mod_([A-Za-z0-9_]+)$", c)
            if m:
                file_mod_pool.setdefault(grp, set()).add("mod_" + m.group(1))

    groups = {}
    for m in mods:
        groups.setdefault(m.group, []).append(m)

    def analyze(scope_mods, scope_name):
        scope_mods = [m for m in scope_mods if m.tag != "runner-sha8-dedup"]
        by_id = {}
        for m in scope_mods:
            by_id.setdefault((m.modid or "?").lower(), []).append(m)
        dups, conflicts = [], []
        for mid, ms in sorted(by_id.items()):
            if len(ms) < 2:
                continue
            vers = {m.version or "?" for m in ms}
            entry = {"scope": scope_name, "modid": mid, "count": len(ms),
                     "files": [f"{os.path.basename(m.file)} v{m.version or '?'}"
                               f"({m.tag or 'slot'})" for m in ms]}
            dups.append(entry)
            if len(vers) > 1:
                entry["distinct_versions"] = sorted(vers)
                conflicts.append(entry)
        provided = set(by_id) | PLATFORM_IDS
        for m in scope_mods:
            for p in m.provides:
                provided.add(p.lower())
        missing, soft_missing = [], []
        for m in scope_mods:
            for dep, rng in m.requires:
                if dep.lower() not in provided:
                    missing.append({"scope": scope_name, "mod": m.modid,
                                    "file": os.path.basename(m.file),
                                    "missing_dep": dep, "constraint": rng,
                                    "declared_in": m.evidence,
                                    "expected": EXPECTED_FAILED_DEP})
            for dep, rng in m.soft:
                if dep.lower() not in provided:
                    soft_missing.append({"scope": scope_name, "mod": m.modid,
                                         "file": os.path.basename(m.file),
                                         "soft_dep": dep, "constraint": rng})
        return dups, conflicts, missing, soft_missing

    per_group = {}
    for gname in sorted(groups):
        d, c, mi, so = analyze(groups[gname], gname)
        per_group[gname] = {
            "mods": len(groups[gname]),
            "unique_modids": len({m.modid.lower() for m in groups[gname]}),
            "dups": len(d), "conflicts": len(c), "missing": len(mi), "soft_missing": len(so),
            "detail": {"dups": d, "conflicts": c, "missing": mi, "soft": so},
        }
    all_dups, all_conf, all_missing, all_soft = analyze(mods, "GLOBAL-UNION(全槽位合并)")

    # ---- F. beta 服 Mod 类引用闭环（R4-6）：mod_* 引用 vs 包内 mod 类池 ----
    beta_file_group = {}  # beta-server 文件 basename → 组
    for path, grp, tag in files:
        if os.path.basename(path) in file_refs:
            beta_file_group[os.path.basename(path)] = grp
    beta_refs_missing = []
    for fname, refs in sorted(file_refs.items()):
        grp = beta_file_group.get(fname, "?")
        pool = file_mod_pool.get(grp, set())
        for ref in sorted(refs - pool):
            beta_refs_missing.append({
                "group": grp, "file": fname, "missing_ref": ref,
                "expected": EXPECTED_FAILED_DEP,
            })

    class_conflicts = []
    for (grp, cls), fset in sorted(class_map.items()):
        fs = sorted(set(fset))
        if len(fs) > 1 and not cls.startswith("META-INF"):
            class_conflicts.append({"group": grp, "class": cls + ".class", "files": fs})

    def uniq(seq):
        seen_k, out = set(), []
        for e in seq:
            k = json.dumps(e, ensure_ascii=False)
            if k not in seen_k:
                seen_k.add(k)
                out.append(e)
        return out

    report = {
        "scanned_files": len(files), "mods": len(mods),
        "groups": {g: {k: v for k, v in st.items() if k != "detail"} for g, st in per_group.items()},
        "duplicate_modids": uniq(all_dups[:args.top] +
                                 [e for g, st in per_group.items() for e in st["detail"]["dups"]]),
        "duplicate_modids_total": len(all_dups),
        "version_conflicts": all_conf[:args.top],
        "version_conflicts_total": len(all_conf),
        "missing_deps": uniq(all_missing[:args.top] +
                             [e for g, st in per_group.items() for e in st["detail"]["missing"]]),
        "missing_deps_total": len(all_missing),
        "soft_missing": uniq(all_soft[:args.top] +
                             [e for g, st in per_group.items() for e in st["detail"]["soft"]]),
        "class_conflicts": class_conflicts[:args.top],
        "class_conflicts_total": len(class_conflicts),
        # R4-6：beta 服 Mod 类引用未解析（首炸候选）→ 预期 FAILED：缺依赖
        "beta_class_refs_missing": beta_refs_missing,
        "beta_class_refs_missing_total": len(beta_refs_missing),
        "expected_failed_missing_dep_total": len(all_missing) + len(beta_refs_missing),
        "nometa_files": nometa[:args.top], "unreadable": unreads[:args.top],
        "special": special,
    }
    if args.json:
        os.makedirs(os.path.dirname(os.path.abspath(args.json)), exist_ok=True)
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(report, f, ensure_ascii=False, indent=1)

    print(f"[depscan] files={len(files)} mods={len(mods)} groups={len(per_group)}")
    for g, st in per_group.items():
        print(f"  {g}: mods={st['mods']} unique_ids={st['unique_modids']} "
              f"dup={st['dups']} conflict={st['conflicts']} missing={st['missing']} soft={st['soft_missing']}")
    print(f"\n=== A. 重复 modid（GLOBAL top{args.top} / total {report['duplicate_modids_total']}；后段=组内） ===")
    for e in report["duplicate_modids"]:
        print(f"  [{e['scope']}] {e['modid']} ×{e['count']}")
        for x in e["files"]:
            print(f"      - {x}")
    print(f"\n=== B. 依赖缺失（GLOBAL top{args.top} / total {report['missing_deps_total']}；"
          f"标注=预期 FAILED：缺依赖） ===")
    for e in report["missing_deps"]:
        print(f"  [预期FAILED:缺依赖][{e['scope']}] {e['mod']} ←{e['file']} 缺 {e['missing_dep']}"
              f"({e['constraint']}) 声明于 {e['declared_in']}")
    print(f"\n=== B2. 软依赖缺失（节选 top{args.top}；行为降级不炸，不标预期 FAILED） ===")
    for e in report["soft_missing"][:args.top]:
        print(f"  [soft][{e['scope']}] {e['mod']} ←{e['file']} 软缺 {e['soft_dep']}")
    print(f"\n=== C. 版本冲突（同 modid 多版本，GLOBAL top{args.top} / total {report['version_conflicts_total']}） ===")
    for e in report["version_conflicts"]:
        print(f"  [{e['scope']}] {e['modid']}: {' vs '.join(e['distinct_versions'])}")
        for x in e["files"]:
            print(f"      - {x}")
    print(f"\n=== D. 组内 class 重叠（top{args.top} / total {report['class_conflicts_total']}） ===")
    for e in report["class_conflicts"]:
        print(f"  [{e['group']}] {e['class']}: {' ⚔ '.join(e['files'])}")
    print(f"\n=== F. beta 服 Mod 类引用闭环（total {report['beta_class_refs_missing_total']}；"
          f"未解析 → 预期 FAILED：缺依赖） ===")
    for e in report["beta_class_refs_missing"]:
        print(f"  [预期FAILED:缺依赖][{e['group']}] {e['file']} → {e['missing_ref']}"
              f"（引用 mod 类不存在于包内，首炸候选）")
    print(f"\n=== E. 无元数据 / 特殊容器 ===")
    for n_, ev in report["nometa_files"]:
        print(f"  [nometa] {n_} — {ev}")
    for n_, ev in report["special"]:
        print(f"  [server-core] {n_} — {ev}")
    for n_, ev in report["unreadable"]:
        print(f"  [unreadable] {n_} — {ev}")


if __name__ == "__main__":
    sys.exit(main())
