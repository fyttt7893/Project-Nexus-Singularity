#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""assets_ledger.py — 数据源台账统一 + version_details 回填 + SRG 链核验（R5-4 / SA-5.4）

模式：
  缺省（scan）   全量扫描 fetch 链数据源，产出统一 JSON 台账 data/assets_ledger.json：
                   data/mappings/、data/external/、data/component_pool/、data/components/、
                   data/heavy_pool/、data/version_details/、data/version_manifest{,_v2}.json、versions/
                 每条：path/category/bytes/sha1/lines（文本）/tsrg 内层（zip）/
                 sourceUrl（若可考）/sourceRef/provenance/slot 元数据/
                 sha1Expected+sha1Ok（对权威 sha1 源复核：version_details、round 配额
                 manifest、进度文件勘验表；mcp_config zip 可选 --live-verify 对
                 maven .sha1 端点现场复核）。
  --check        复核模式：重算全部 sha1 与台账比对（缺失/漂移/新增均报），漂移 => exit 2。
  --backfill-details
                 version_details 回填：从 data/version_manifest.json（回退 _v2）链取
                 五宿主（1.16.5/1.18.2/1.20.4/1.21.1/24w06a，--hosts 可扩）piston-meta
                 版本 json 落盘 data/version_details/<host>.json。<host>.json 保留 piston
                 原始完整 json（id/type/releaseTime/downloads{sha1} 为其子集；完整保留
                 javaVersion/libraries 等消费面字段——run_round.sh/master_test_runner*/acceptance_v8
                 均依赖）。manifest 包 URL 路径内嵌 sha1（content-addressed）=> 落盘前后
                 双重校验。消除 dual_end_plan.py 的 "data/version_details/<host>.json 缺失"
                 WARN。--force 时 sha1 失配文件按 manifest 重拉。
  --srg-verify   SRG 链数据源全量核验（存在性+行数+sha1）：
                   mod 版 1.16.5/1.18.2/1.19.2/1.20.1 × {tsrg（findTsrg 候选：
                   mcp_config_<V>.zip | forge_tsrg_<V>.tsrg | joined_<V>.tsrg）+
                   <V>_client_mappings.txt}（remapForgeSrgForHost 链）+ 五宿主 official
                   <H>_server_mappings.txt（TranslationEngine.hostMappings）。缺失/失配
                   => exit 2；报告同步写入台账 srgChainData 节（scan 模式自动附带）。

来源考据（fetch 脚本 × 进度文件交叉）：
  <ver>_{server,client}_mappings.txt   data/version_details/<ver>.json downloads.*（piston-data）
  fabric_intermediary_<ver>.tiny       maven.fabricmc.net intermediary-<ver>-v2.jar 内
                                       mappings/mappings.tiny 抽取（prepare_assets.py [3/4]）
  mcp_config_<ver>.zip                 maven.minecraftforge.net de.oceanlabs.mcp:mcp_config
                                       （prepare_assets.py MCP_CONFIG + fetch_srg_1182.sh /
                                        progress/round_4_agent_3.md 1.18.2-20220404.173914）
  version_manifest{,_v2}.json          piston-meta version_manifest_v2.json
  version_details/<id>.json            piston-meta /v1/packages/<sha1>/<id>.json（manifest 链）
  versions/<h>/{server,client}-<h>.jar data/version_details/<h>.json downloads.{server,client}
  component_pool/components/heavy_pool data/round_v[34]_*.json slots（Modrinth 项目页 +
                                       API sha1；heavy 另有 local://data/heavy_pool 源）
  external/*.jar                       maven 坐标（progress/round_4_agent_5.md §三）
"""
import argparse
import hashlib
import io
import json
import os
import re
import sys
import time
import urllib.request
import zipfile
from datetime import datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data")
LEDGER_PATH = os.path.join(DATA, "assets_ledger.json")
UA = {"User-Agent": "NexusLoader/9.6 (R5-4 assets ledger; contact: local)"}

KNOWN_HOSTS = ["1.16.5", "1.18.2", "1.20.4", "1.21.1", "24w06a"]
SRG_MOD_VERSIONS = ["1.16.5", "1.18.2", "1.19.2", "1.20.1"]
TSRG_CANDIDATES = ["mcp_config_{v}.zip", "forge_tsrg_{v}.tsrg", "joined_{v}.tsrg"]

MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
# prepare_assets.py MCP_CONFIG + scripts/fetch_srg_1182.sh（1.18.2 经 maven-metadata 现场解析）
MCP_CONFIG_COORDS = {
    "1.16.5": "1.16.5-20210115.111550",
    "1.19.2": "1.19.2-20220805.130853",
    "1.20.1": "1.20.1-20230612.114412",
    "1.18.2": "1.18.2-20220404.173914",
}
MCP_CONFIG_URL_FMT = ("https://maven.minecraftforge.net/de/oceanlabs/mcp/"
                      "mcp_config/{full}/mcp_config-{full}.zip")
# progress/round_4_agent_5.md §三（maven 坐标 + sha1；R4-5 落盘勘验表）
EXTERNAL_SOURCES = {
    "RoughlyEnoughItems-forge-1.20.1-12.1.785.jar":
        ("me.shedaniel:RoughlyEnoughItems-forge:12.1.785", "https://maven.shedaniel.me",
         "103d22e11f09551de5d91eb6da68f45c586f8792"),
    "RoughlyEnoughItems-fabric-1.20.1-12.1.785.jar":
        ("me.shedaniel:RoughlyEnoughItems-fabric:12.1.785", "https://maven.shedaniel.me",
         "86594c2985de0efddd1e4edf8abd0baaafb5e210"),
    "RoughlyEnoughItems-neoforge-1.21.1-16.0.799.jar":
        ("me.shedaniel:RoughlyEnoughItems-neoforge:16.0.799", "https://maven.shedaniel.me",
         "dbb0da2aea27ade998ca12208737525663e85683"),
    "cc-tweaked-1.20.1-forge-1.123.1.jar":
        ("cc.tweaked:cc-tweaked-1.20.1-forge:1.123.1", "https://maven.squiddev.cc",
         "53b94b0fac0c793b34d088d95e0daf7e4ba56d7d"),
    "cc-tweaked-1.21.1-forge-1.123.1.jar":
        ("cc.tweaked:cc-tweaked-1.21.1-forge:1.123.1", "https://maven.squiddev.cc",
         "2358ce85271e3eed4d31a7e16e76559a7de9e7f7"),
    "emi-1.20.1-forge-1.1.24.jar":
        ("maven.modrinth:emi:1.1.24+1.20.1+forge", "https://api.modrinth.com/maven",
         "ea320200878e4a49196760234a22da763671520a"),
    "emi-1.21.1-neoforge-1.1.24.jar":
        ("maven.modrinth:emi:1.1.24+1.21.1+neoforge", "https://api.modrinth.com/maven",
         "3fd494b37027dfbc7f78414d7cbf251c9eb6738a"),
    "zencode-JavaAnnotations-0.3.8.jar":
        ("org.openzen.zencode:JavaAnnotations:0.3.8", "https://maven.blamejared.com",
         "200411fdbc5d68b91aafd40d46e94e0c73d0ebfa"),
    # 以下为 R5-6（SA-5.6，R4-5 REQUESTS 落地）拉取：坐标自 R4-5 REQUESTS 原文或按
    # 文件名+已记仓律重建（sha1 未落账 -> sha1Ok 置空，不臆造权威值）。
    "CraftTweaker-forge-1.20.1-14.0.9.jar":
        ("com.blamejared.crafttweaker:CraftTweaker-forge:14.0.9", "https://maven.blamejared.com",
         None),
    "CraftTweaker-neoforge-1.21.1-21.0.41.jar":
        ("com.blamejared.crafttweaker:CraftTweaker-neoforge:21.0.41", "https://maven.blamejared.com",
         None),
    "cloth-config-1.20.1-forge-11.1.165.jar":
        ("me.shedaniel:cloth-config-forge:11.1.165", "https://maven.shedaniel.me",
         None),
}

SCAN_DIRS = [  # (相对 ROOT, category)
    ("data/mappings", "mappings"),
    ("data/external", "external"),
    ("data/component_pool", "component_pool"),
    ("data/components", "components"),
    ("data/heavy_pool", "heavy_pool"),
    ("data/version_details", "version_details"),
    ("versions", "versions"),
]
SCAN_FILES = [  # (相对 ROOT, category)
    ("data/version_manifest.json", "version_manifest"),
    ("data/version_manifest_v2.json", "version_manifest"),
]
POOL_CATEGORIES = {"component_pool", "components", "heavy_pool"}
TEXT_EXT = (".txt", ".tiny", ".tsrg", ".json", ".csv", ".xml")


# ---------------------------------------------------------------- 基础工具
def sha1_bytes(data):
    return hashlib.sha1(data).hexdigest()


def sha1_file(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def count_lines(path):
    try:
        with open(path, "rb") as f:
            return sum(1 for _ in f)
    except OSError:
        return None


def http_get(url, timeout=120):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def load_version_manifest():
    for rel in ("data/version_manifest.json", "data/version_manifest_v2.json"):
        p = os.path.join(ROOT, rel)
        if os.path.isfile(p):
            with open(p, encoding="utf-8") as f:
                return rel, json.load(f)
    return None, None


def manifest_by_id(man):
    return {v["id"]: v for v in (man or {}).get("versions", []) if "id" in v and "url" in v}


def package_sha1_from_url(url):
    m = re.search(r"/([0-9a-f]{40})/[^/]+\.json$", url)
    return m.group(1) if m else None


# ---------------------------------------------------------------- 配额 manifest 交叉（池 jar 元数据）
def load_round_slots():
    """data/round_v[34]_*.json slots → {file: {sha1,url,slug,eco,mc,version,source,manifest}}"""
    idx = {}
    for rel in sorted(os.listdir(DATA)):
        if not re.match(r"round_v\d+_\d+\.json$", rel):
            continue
        try:
            with open(os.path.join(DATA, rel), encoding="utf-8") as f:
                d = json.load(f)
        except (OSError, ValueError):
            continue
        for s in d.get("slots", []):
            idx.setdefault(s.get("file"), dict(
                sha1=s.get("sha1"), url=s.get("url"), slug=s.get("slug"),
                eco=s.get("eco"), loader=s.get("loader"), mc=s.get("mc"),
                version=s.get("version"), source=s.get("source"), manifest=rel))
    return idx


# ---------------------------------------------------------------- 单文件条目
def inspect_zip(path):
    """zip 内层清单（mcp_config_<V>.zip 的 config/joined.tsrg 行数/sha1 等）。"""
    out = {}
    try:
        with zipfile.ZipFile(path) as z:
            for n in z.namelist():
                if n.endswith(".tsrg"):
                    data = z.read(n)
                    lines = data.decode("utf-8", "replace").splitlines()
                    m_lines = f_lines = fa_lines = 0
                    for line in lines[1:]:
                        if not line or not line[0].isspace():
                            continue  # 成员行：tab/空格缩进（TSRG2 实测 tab）
                        parts = line.split()
                        if not parts:
                            continue
                        # TSRG2：obf desc srg id（srg 在 parts[2]）；TSRG1：obf srg desc
                        srg2 = parts[2] if len(parts) >= 3 else None
                        srg1 = parts[1] if len(parts) >= 2 else None
                        if srg2 and srg2.startswith(("m_", "func_")):
                            m_lines += 1
                        elif srg2 and srg2.startswith(("f_", "field_")):
                            fa_lines += 1  # record-accessor 方法行（R4-3）
                        elif srg1 and srg1.startswith(("m_", "func_")):
                            m_lines += 1   # TSRG1 方法行（SRG 名 func_）
                        elif srg1 and srg1.startswith(("f_", "field_")):
                            f_lines += 1   # 字段行
                    out[n] = dict(bytes=len(data), sha1=sha1_bytes(data),
                                  lines=len(lines),
                                  header=lines[0] if lines else "",
                                  mMethodLines=m_lines, fFieldLines=f_lines,
                                  fAccessorMethodLines=fa_lines)
    except (zipfile.BadZipFile, OSError):
        out["_error"] = "bad zip"
    return out


def make_entry(rel, category, extra=None):
    """构建台账条目（sha1/bytes/lines/tsrg 内层；provenance 由 extra 补齐）。"""
    p = os.path.join(ROOT, rel)
    e = dict(path=rel, category=category, bytes=os.path.getsize(p), sha1=sha1_file(p))
    if rel.endswith(TEXT_EXT):
        e["lines"] = count_lines(p)
    if rel.endswith(".zip"):
        inner = inspect_zip(p)
        if inner:
            e["tsrgInner"] = inner
    if extra:
        e.update(extra)
    return e


# ---------------------------------------------------------------- 台账构建（scan）
def build_ledger(live_verify=False):
    man_rel, man = load_version_manifest()
    by_id = manifest_by_id(man)
    slots = load_round_slots()
    slot_by_sha1 = {v["sha1"]: v for v in slots.values() if v.get("sha1")}

    def mappings_extra(name):
        m = re.match(r"^(.*)_(server|client)_mappings\.txt$", name)
        if m:
            ver, kind = m.group(1), m.group(2)
            det = os.path.join(DATA, "version_details", ver + ".json")
            if os.path.isfile(det):
                try:
                    with open(det, encoding="utf-8") as f:
                        dl = json.load(f)["downloads"].get(kind + "_mappings")
                except (OSError, ValueError, KeyError):
                    dl = None
                if dl:
                    return dict(sourceUrl=dl.get("url"),
                                sourceRef="data/version_details/%s.json#downloads.%s_mappings"
                                         % (ver, kind),
                                provenance="piston-data.mojang.com",
                                sha1Expected=dl.get("sha1"))
        m = re.match(r"^fabric_intermediary_(.+)\.tiny$", name)
        if m:
            ver = m.group(1)
            return dict(sourceUrl="https://maven.fabricmc.net/net/fabricmc/intermediary/%s/"
                                 "intermediary-%s-v2.jar" % (ver, ver),
                        sourceRef="scripts/prepare_assets.py [3/4]（jar 内 mappings/mappings.tiny 抽取）",
                        provenance="maven.fabricmc.net")
        m = re.match(r"^mcp_config_(.+)\.zip$", name)
        if m:
            ver = m.group(1)
            full = MCP_CONFIG_COORDS.get(ver)
            if full:
                url = MCP_CONFIG_URL_FMT.format(full=full)
                extra = dict(sourceUrl=url,
                             sourceRef=("scripts/prepare_assets.py MCP_CONFIG" if ver != "1.18.2"
                                        else "scripts/fetch_srg_1182.sh + progress/round_4_agent_3.md"),
                             provenance="maven.minecraftforge.net", mcpConfigCoord=full)
                if live_verify:
                    want = None
                    for attempt in (1, 2, 3):  # 边缘缓存偶发 404/超时——短退避重试
                        try:
                            want = http_get(url + ".sha1", timeout=60).decode().strip().split()[0]
                            break
                        except Exception as exc:  # noqa: BLE001 —— 失败不影响台账
                            if attempt == 3:
                                extra["liveVerifyError"] = str(exc)
                            time.sleep(2 * attempt)
                    if want and re.fullmatch(r"[0-9a-f]{40}", want):
                        extra["sha1Expected"] = want
                        extra["sha1Basis"] = "maven .sha1 端点（现场复核）"
                return extra
        return None

    def version_details_extra(rel):
        vid = os.path.basename(rel)[:-5]
        ent = by_id.get(vid)
        if not ent:
            return None
        pkg = package_sha1_from_url(ent["url"])
        return dict(sourceUrl=ent["url"],
                    sourceRef="%s#versions[%s]" % (man_rel, vid),
                    provenance="piston-meta.mojang.com",
                    sha1Expected=pkg, sha1Basis="manifest 包 URL 内嵌 sha1")

    def versions_extra(rel):
        m = re.match(r"^versions/([^/]+)/(server|client)-.+\.jar$", rel)
        if not m:
            return None
        host, kind = m.group(1), m.group(2)
        det = os.path.join(DATA, "version_details", host + ".json")
        if not os.path.isfile(det):
            return None
        try:
            with open(det, encoding="utf-8") as f:
                dl = json.load(f)["downloads"].get(kind)
        except (OSError, ValueError, KeyError):
            return None
        if not dl:
            return None
        return dict(sourceUrl=dl.get("url"),
                    sourceRef="data/version_details/%s.json#downloads.%s" % (host, kind),
                    provenance="piston-data.mojang.com", host=host, side=kind,
                    sha1Expected=dl.get("sha1"))

    def pool_extra(rel, name):
        s = slots.get(name)
        if s is None:
            by_hash = slot_by_sha1.get(sha1_file(os.path.join(ROOT, rel)))
            if by_hash is not None:
                s = dict(by_hash, matchedBy="sha1（同名槽位缺失，池内同 sha1 交叉命中）")
        if s is None:
            if rel.startswith("data/heavy_pool/"):
                return dict(sourceUrl=None, provenance="local（heavy_pool 本地真实文件，"
                                                       "fetch_round_v8.py local:// 源）",
                            sourceRef="scripts/fetch_round_v8.py HEAVY")
            return dict(sourceUrl=None, provenance="unattributed（round 配额 manifest 无同名/同 sha1 槽）",
                        sourceRef=None)
        slot_url = str(s.get("url") or "")
        if slot_url.startswith("local://"):
            # heavy_pool 本地源：自描述槽（url basename == 文件名，raw 文件本体或其
            # 字节副本）的 sha1 为落账权威值；dropin 抽取派生（jar 名 ≠ zip 源名）
            # 的 sha1 随重打包变化——仅作历史快照，不作完整性契约。
            if slot_url.split("/")[-1] == name:
                return dict(sourceUrl=s.get("url"), provenance="local heavy_pool（raw 落账 sha1）",
                            sourceRef="%s slot（local:// 自描述）" % s.get("manifest"),
                            slot=dict(slug=s.get("slug"), fetchSource=s.get("source")),
                            sha1Expected=s.get("sha1"),
                            sha1Basis="round 配额 manifest local:// 自描述槽（heavy_pool raw）")
            return dict(sourceUrl=s.get("url"), provenance="local heavy_pool 派生（dropin 抽取）",
                        sourceRef="%s slot（heavy-pool+extracted，见 data/fetch_assets.log [HEAVY]）"
                                 % s.get("manifest"),
                        historicalSha1=s.get("sha1"),
                        slot=dict(slug=s.get("slug"), fetchSource=s.get("source")))
        extra = dict(sourceUrl=s.get("url"), provenance="modrinth.com",
                     sourceRef="%s slot（%s）" % (s.get("manifest"), s.get("matchedBy", "文件名")),
                     slot=dict(slug=s.get("slug"), eco=s.get("eco"), loader=s.get("loader"),
                               mc=s.get("mc"), version=s.get("version"),
                               fetchSource=s.get("source")))
        if s.get("sha1"):
            extra["sha1Expected"] = s["sha1"]
            extra["sha1Basis"] = "Modrinth API sha1（round 配额 manifest 槽位）"
        return extra

    def external_extra(name):
        if name == "index.json":
            return dict(sourceUrl=None,
                        provenance="derived（data/external 挂载链索引，R5-6 ModScanner 生成）",
                        sourceRef="data/external/index.json generator 字段")
        t = EXTERNAL_SOURCES.get(name)
        if not t:
            return dict(sourceUrl=None,
                        provenance="unattributed（round_4_agent_5.md 勘验表外；"
                                   "生态元数据见 data/external/index.json）")
        coord, repo, sha = t
        g, a, ver = (coord.split(":") + ["", ""])[:3]  # group:artifact:version
        extra = dict(sourceUrl="%s/%s/%s/%s" % (repo, g.replace(".", "/"), a, ver),
                     sourceRef="progress/round_4_agent_5.md §三/REQUESTS（maven 坐标）",
                     provenance=repo.split("//")[1], mavenCoord=coord,
                     sha1Basis="progress/round_4_agent_5.md 勘验表" if sha
                               else "无（R5-6 拉取，sha1 待其进度文件落账）")
        if sha:
            extra["sha1Expected"] = sha
        return extra

    files = []
    for rel, cat in SCAN_FILES:
        if os.path.isfile(os.path.join(ROOT, rel)):
            extra = dict(sourceUrl=MANIFEST_URL, sourceRef="scripts/prepare_assets.py [1/4]"
                         + ("（T2-K 布局重命名副本）" if rel.endswith("version_manifest.json") else ""),
                         provenance="piston-meta.mojang.com")
            files.append(make_entry(rel, cat, extra))
    for d, cat in SCAN_DIRS:
        dp = os.path.join(ROOT, d)
        if not os.path.isdir(dp):
            continue
        for name in sorted(os.listdir(dp)):
            if not os.path.isfile(os.path.join(dp, name)):
                continue  # 只记文件（versions/ 等含宿主子目录）
            rel = d + "/" + name
            if cat == "mappings":
                extra = mappings_extra(name)
            elif cat == "version_details":
                extra = version_details_extra(rel)
            elif cat == "versions":
                extra = versions_extra(rel)
            elif cat == "external":
                extra = external_extra(name)
            else:
                extra = pool_extra(rel, name)
            files.append(make_entry(rel, cat, extra))

    # 权威 sha1 复核标记（historicalSha1 仅为派生产物历史快照，不参与复核）
    ok = mismatch = unverified = 0
    for e in files:
        if e.get("sha1Expected"):
            e["sha1Ok"] = (e["sha1"] == e["sha1Expected"])
            ok, mismatch = (ok + 1, mismatch) if e["sha1Ok"] else (ok, mismatch + 1)
        else:
            e["sha1Ok"] = None
            unverified += 1

    by_cat = {}
    for e in files:
        c = by_cat.setdefault(e["category"], dict(files=0, bytes=0))
        c["files"] += 1
        c["bytes"] += e["bytes"]

    ledger = dict(
        generatedAt=datetime.now().astimezone().isoformat(timespec="seconds"),
        tool="scripts/assets_ledger.py", toolMode="scan",
        scanScope=[d for d, _ in SCAN_DIRS] + [f for f, _ in SCAN_FILES],
        summary=dict(
            totalFiles=len(files), totalBytes=sum(e["bytes"] for e in files),
            byCategory=by_cat,
            sha1Verified=dict(ok=ok, mismatch=mismatch, noAuthoritativeSource=unverified),
            sourceUrlKnown=sum(1 for e in files if e.get("sourceUrl")),
        ),
        versionChain=dict(manifest=man_rel, manifestSha1=sha1_file(os.path.join(ROOT, man_rel))
                          if man_rel else None),
        srgChainData=srg_chain_data(mcp_sha1={
            e["path"].split("mcp_config_")[1][:-4]: e["sha1Expected"]
            for e in files if "mcp_config_" in e["path"] and e.get("sha1Expected")}),
        files=files,
    )
    with open(LEDGER_PATH, "w", encoding="utf-8") as f:
        json.dump(ledger, f, indent=1, ensure_ascii=False, sort_keys=False)
    return ledger


# ---------------------------------------------------------------- SRG 链数据源核验（任务 3）
def srg_chain_data(mcp_sha1=None):
    """SRG 链数据面：mod 版 {tsrg, client_mappings} + 五宿主 official server_mappings。
    mcp_sha1：scan --live-verify 现场取得的 maven .sha1（tsrg zip 权威复核）。"""
    mcp_sha1 = mcp_sha1 or {}
    def file_report(rel, expect=None):
        p = os.path.join(ROOT, rel)
        if not os.path.isfile(p):
            return dict(path=rel, present=False, status="MISSING")
        e = make_entry(rel, "mappings")
        rep = dict(path=rel, present=True, bytes=e["bytes"], sha1=e["sha1"], lines=e.get("lines"))
        if expect:
            rep["sha1Expected"] = expect
            rep["sha1Ok"] = (e["sha1"] == expect)
            rep["status"] = "OK" if rep["sha1Ok"] else "SHA1-MISMATCH"
        else:
            rep["status"] = "OK(no-authoritative-sha1)"
        if "tsrgInner" in e:
            rep["tsrgInner"] = e["tsrgInner"]
        return rep

    def expected_sha1(ver, kind):
        det = os.path.join(DATA, "version_details", ver + ".json")
        if not os.path.isfile(det):
            return None
        try:
            with open(det, encoding="utf-8") as f:
                dl = json.load(f)["downloads"].get(kind)
            return dl and dl.get("sha1")
        except (OSError, ValueError, KeyError):
            return None

    data = dict(modVersions={}, hostOfficial={})
    for v in SRG_MOD_VERSIONS:
        tsrg = None
        for cand in TSRG_CANDIDATES:
            rel = "data/mappings/" + cand.format(v=v)
            if os.path.isfile(os.path.join(ROOT, rel)):
                if "mcp_config_" in cand and mcp_sha1.get(v):
                    tsrg = file_report(rel, mcp_sha1[v])
                    tsrg["sha1Basis"] = "maven .sha1 端点（scan --live-verify 现场复核）"
                else:
                    tsrg = file_report(rel)
                break
        if tsrg is None:
            tsrg = dict(path="data/mappings/{%s}" % "|".join(c.format(v=v) for c in TSRG_CANDIDATES),
                        present=False, status="MISSING")
        cm = file_report("data/mappings/%s_client_mappings.txt" % v,
                         expected_sha1(v, "client_mappings"))
        data["modVersions"][v] = dict(tsrg=tsrg, clientMappings=cm,
                                       chainReady=(tsrg.get("present") and cm.get("present")
                                                   and cm.get("status") != "SHA1-MISMATCH"))
    for h in KNOWN_HOSTS:
        sm = file_report("data/mappings/%s_server_mappings.txt" % h,
                         expected_sha1(h, "server_mappings"))
        data["hostOfficial"][h] = sm
    data["missing"] = [k for k, v in data["modVersions"].items() if not v["chainReady"]] + \
                      ["host-official:" + h for h, v in data["hostOfficial"].items()
                       if v.get("status") in ("MISSING", "SHA1-MISMATCH")]
    return data


# ---------------------------------------------------------------- 复核（--check）
def check_ledger():
    if not os.path.isfile(LEDGER_PATH):
        print("FATAL: 台账不存在 %s（先跑 scan）" % LEDGER_PATH, file=sys.stderr)
        return 2
    with open(LEDGER_PATH, encoding="utf-8") as f:
        ledger = json.load(f)
    recorded = {e["path"]: e for e in ledger.get("files", [])}
    problems = []
    # 当前扫描面重算
    current = {}
    for rel, cat in SCAN_FILES:
        if os.path.isfile(os.path.join(ROOT, rel)):
            current[rel] = cat
    for d, cat in SCAN_DIRS:
        dp = os.path.join(ROOT, d)
        if not os.path.isdir(dp):
            continue
        for name in sorted(os.listdir(dp)):
            if os.path.isfile(os.path.join(dp, name)):
                current[d + "/" + name] = cat
    for rel in sorted(current):
        p = os.path.join(ROOT, rel)
        if rel not in recorded:
            problems.append("NEW      %s（台账外新增文件）" % rel)
            continue
        e = recorded[rel]
        if os.path.getsize(p) != e["bytes"]:
            problems.append("DRIFT    %s（大小 %d -> %d）" % (rel, e["bytes"], os.path.getsize(p)))
            continue
        got = sha1_file(p)
        if got != e["sha1"]:
            problems.append("DRIFT    %s（sha1 %s -> %s）" % (rel, e["sha1"][:12], got[:12]))
    for rel in sorted(recorded):
        if rel not in current:
            problems.append("MISSING  %s（台账有、磁盘无）" % rel)
    print("台账复核：%d 文件（%s 生成）" % (len(recorded), ledger.get("generatedAt")))
    if problems:
        print("发现 %d 处漂移：" % len(problems))
        for x in problems:
            print("  " + x)
        return 2
    print("全部一致（sha1/大小/文件集零漂移）")
    return 0


# ---------------------------------------------------------------- version_details 回填（任务 2）
def backfill_details(hosts, force=False):
    man_rel, man = load_version_manifest()
    if not man:
        print("FATAL: 版本清单缺失（data/version_manifest.json / _v2.json）", file=sys.stderr)
        return 2
    by_id = manifest_by_id(man)
    results, bad = {}, 0
    for h in hosts:
        ent = by_id.get(h)
        if not ent:
            print("  %-8s FATAL: %s 不在 %s" % (h, h, man_rel))
            bad += 1
            continue
        url = ent["url"]
        pkg = package_sha1_from_url(url)
        dest = os.path.join(DATA, "version_details", h + ".json")
        if os.path.isfile(dest):
            got = sha1_file(dest)
            if pkg and got == pkg:
                status = "ok-verified（与 manifest 包 sha1 一致，未改动）"
            elif force:
                status = _fetch_details(url, pkg, dest)
            else:
                status = "SHA1-MISMATCH（got=%s want=%s；--force 重拉）" % (got, pkg)
                bad += 1
        else:
            status = _fetch_details(url, pkg, dest)
        rec = dict(path="data/version_details/%s.json" % h, packageSha1=pkg, status=status)
        try:
            with open(dest, encoding="utf-8") as f:
                d = json.load(f)
            rec.update(id=d.get("id"), type=d.get("type"), releaseTime=d.get("releaseTime"),
                       javaVersion=(d.get("javaVersion") or {}).get("majorVersion"),
                       downloads={k: dict(sha1=(d["downloads"].get(k) or {}).get("sha1"),
                                          size=(d["downloads"].get(k) or {}).get("size"))
                                  for k in ("client", "server", "client_mappings", "server_mappings")})
            if pkg:
                rec["sha1Ok"] = (sha1_file(dest) == pkg)
        except (OSError, ValueError) as exc:
            rec["parseError"] = str(exc)
            bad += 1
        if "MISMATCH" in status or "FATAL" in status:
            bad += 1
        results[h] = rec
        print("  %-8s %s | %s | %s | downloads.sha1: client=%s server=%s cm=%s sm=%s"
              % (h, rec.get("id"), rec.get("type"), rec.get("releaseTime"),
                 (rec.get("downloads") or {}).get("client", {}).get("sha1"),
                 (rec.get("downloads") or {}).get("server", {}).get("sha1"),
                 (rec.get("downloads") or {}).get("client_mappings", {}).get("sha1"),
                 (rec.get("downloads") or {}).get("server_mappings", {}).get("sha1")))
        print("          %s" % status)
    return 0 if bad == 0 else 2


def _fetch_details(url, pkg, dest):
    try:
        data = http_get(url, timeout=300)
    except Exception as exc:  # noqa: BLE001 —— 网络失败如实上报
        return "FATAL: 拉取失败 %s（%s）" % (url, exc)
    got = sha1_bytes(data)
    if pkg and got != pkg:
        return "FATAL: 包 sha1 失配（got=%s want=%s）" % (got, pkg)
    tmp = dest + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, dest)
    return "fetched（%d bytes，包 sha1 校验通过）" % len(data)


# ---------------------------------------------------------------- SRG 报告打印（--srg-verify）
def print_srg_report(data):
    print("===== SRG 链数据源全量核验（mod 版 tsrg + client_mappings + 五宿主 official） =====")
    for v in SRG_MOD_VERSIONS:
        mv = data["modVersions"][v]
        t, cm = mv["tsrg"], mv["clientMappings"]
        inner = (t.get("tsrgInner") or {}).get("config/joined.tsrg") or \
                next(iter((t.get("tsrgInner") or {}).values()), {})
        print("  mod %s:" % v)
        print("    tsrg            : %-34s %s" % (
            t.get("path", "?"), t["status"] + ("" if t.get("present") else "")))
        if t.get("present"):
            print("                      bytes=%s sha1=%s lines=%s header=%r m_=%s f_=%s f_-accessor=%s"
                  % (t.get("bytes"), t.get("sha1"), inner.get("lines"),
                     (inner.get("header") or "")[:24], inner.get("mMethodLines"),
                     inner.get("fFieldLines"), inner.get("fAccessorMethodLines")))
        print("    client_mappings : %-34s %s（sha1Ok=%s）"
              % (cm.get("path", "?"), cm["status"], cm.get("sha1Ok")))
        print("    chainReady=%s" % mv["chainReady"])
    for h in KNOWN_HOSTS:
        sm = data["hostOfficial"][h]
        print("  host %-7s official: %-42s %s%s"
              % (h, sm.get("path", "?"), sm["status"],
                 "（sha1Ok=%s lines=%s）" % (sm.get("sha1Ok"), sm.get("lines"))
                 if sm.get("present") else ""))
    if data["missing"]:
        print("  缺失/失配：%s" % ", ".join(data["missing"]))
    else:
        print("  缺失：无（SRG 链数据面全量在位且 sha1 复核通过）")


# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser(description="数据源台账统一（R5-4）")
    ap.add_argument("--check", action="store_true", help="复核：重算 sha1 与台账比对")
    ap.add_argument("--backfill-details", action="store_true",
                    help="version_details 五宿主回填/校验（version_manifest.json 链）")
    ap.add_argument("--srg-verify", action="store_true", help="SRG 链数据源核验报告")
    ap.add_argument("--hosts", default=",".join(KNOWN_HOSTS),
                    help="--backfill-details 的宿主集（缺省五宿主）")
    ap.add_argument("--force", action="store_true", help="回填时对 sha1 失配文件重拉")
    ap.add_argument("--live-verify", action="store_true",
                    help="scan 时对 mcp_config zip 现场访问 maven .sha1 端点复核")
    args = ap.parse_args()

    if args.check:
        return check_ledger()
    if args.backfill_details:
        hosts = [h.strip() for h in args.hosts.split(",") if h.strip()]
        print("== version_details 回填（来源链 data/version_manifest.json；宿主：%s）" % ",".join(hosts))
        return backfill_details(hosts, force=args.force)
    if args.srg_verify:
        data = srg_chain_data()
        print_srg_report(data)
        return 2 if data["missing"] else 0

    ledger = build_ledger(live_verify=args.live_verify)
    s = ledger["summary"]
    print("== 数据源台账落盘 %s" % LEDGER_PATH)
    print("  文件 %d 个 / %d bytes / 来源 URL 可考 %d"
          % (s["totalFiles"], s["totalBytes"], s["sourceUrlKnown"]))
    for cat, c in sorted(s["byCategory"].items()):
        print("    %-16s %3d 文件 %12d bytes" % (cat, c["files"], c["bytes"]))
    v = s["sha1Verified"]
    print("  sha1 复核：OK=%d / MISMATCH=%d / 无权威源=%d" % (v["ok"], v["mismatch"], v["noAuthoritativeSource"]))
    print_srg_report(ledger["srgChainData"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
