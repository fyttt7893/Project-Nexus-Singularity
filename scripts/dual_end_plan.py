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
  4. 机器可读计划写 results/dual_end/plan.json；人类可读计划打印到 stdout；
  5. 退出码：0 = 资产齐 / 2 = 有缺失（明细见 stdout 与 plan.json 的 missing）。
"""
import argparse
import glob
import hashlib
import json
import os
import sys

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


def main():
    global_parser = argparse.ArgumentParser(description="双端联合测试计划构建 + 资产校验")
    global_parser.add_argument("--hosts", default=",".join(KNOWN_HOSTS))
    global_parser.add_argument("--slots", type=int, default=16)
    global_parser.add_argument("--modset", default=None)
    global_parser.add_argument("--client-host", default=CLIENT_HOST_DEFAULT)
    global_parser.add_argument("--plan-out", default=PLAN_OUT)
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

    modset, quota_src = resolve_modset(args)
    if not modset:
        print("FATAL: 模组集为空（配额 manifest 缺失：%s；或 --modset 未给出）"
              % " / ".join(QUOTA_MANIFEST_CANDIDATES), file=sys.stderr)
        return 64

    assets, missing, warnings = check_assets(hosts, modset, args.client_host)

    plan = dict(
        generatedAt=__import__("datetime").datetime.now().astimezone().isoformat(timespec="seconds"),
        hosts=hosts, slotsPerHost=len(modset),
        modsetSource=args.modset and ("explicit:%d files" % len(modset))
                     or ("quota:%s (前 %d 槽)" % (quota_src, len(modset))),
        clientHost=args.client_host,
        modset=[dict(idx=e["idx"], file=e["file"], eco=e["eco"], mc=e["mc"],
                     sha1=e.get("sha1"), stageDir=e["stage_dir"],
                     path=e["path"] and os.path.relpath(e["path"], ROOT))
                for e in modset],
        assets=assets, missing=missing, warnings=warnings,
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
