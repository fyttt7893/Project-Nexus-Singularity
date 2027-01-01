#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
chaos_monitor.py — NexusLoader 16×64 混沌测试实时监控归纳器（R4-8 / SA-4.8）

监控对象：master_test_runner_v8.sh 的主控日志（默认 /tmp/chaos_master.log，
可 --log 指定）。只读监控：本脚本绝不写日志、绝不 pkill、绝不重跑混沌测试
（纪律红线——对运行中的主控零干扰）。

能力：
  1. 增量解析：offset 状态持久化（--state，默认 /tmp/chaos_monitor_state_<hash>.json），
     重复运行只读新内容；日志被截断/轮转（size < offset）自动全量重扫。
  2. 快照：当前轮次/阶段（fetch 拉取 vs 门禁 vs JVM 探测 vs 验收）、已完成轮-槽位
     FUNCTIONAL/FAILED 计数、FAILED 槽位（轮次,模组,生态,宿主,诊断 top3 行）清单、
     负面门禁触发记录（VerifyError / APPLICATION_ERROR / [NEGATIVE-GATE]）。
     诊断从 results/round_N/nexus-report.json → results/round_N/run.out →
     logs/round_NN_run.out 只读富集（均为主控自身归档，不触碰被测进程）。
  3. --watch N：每 N 秒轮询一次，输出一份快照（Ctrl-C 停止）。
  4. --dispatch：下一轮子代理建议任务表——FAILED 按家族聚类
     （NSME/NSFE/NCDFE/超时/其他），每族 1 行攻坚建议（引用诊断原文）；
     NSME/NSFE/ICCE 族再按亚族细分（SRG_MEMBER / INTERMEDIARY_MEMBER /
     SIGNATURE_POLLUTION / MODLIB_API / BUKKIT_API / MOJMAP_ON_OBF——
     对齐 NsmeBridgeRegistry.classify 证据强度序，R5-13）。
  5. --dual：双端 BOTH_FAIL × NSME 亚族 × 修复状态 三维矩阵派发清单
     （数据源 results/dual_end/{summary.json, dual_*.json}，只读；不依赖
     混沌日志——混沌主线停摆期间也可出 R6 派发表）。

用法：
  python3 scripts/chaos_monitor.py                       # 单次快照
  python3 scripts/chaos_monitor.py --watch 5             # 5s 轮询
  python3 scripts/chaos_monitor.py --dispatch            # 派发清单
  python3 scripts/chaos_monitor.py --dual                 # 双端 BOTH_FAIL 三维矩阵
  python3 scripts/chaos_monitor.py --log X --reset       # 换日志/忽略旧状态全量重扫
  python3 scripts/chaos_monitor.py --failed-limit 0      # FAILED 清单不限量
"""

import argparse
import hashlib
import json
import os
import re
import sys
import time

DEFAULT_LOG = "/tmp/chaos_master.log"
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STATE_VERSION = 1
EXPECTED_ROUNDS = 16  # header 含 "16x64"，RE_HEADER_SIZE 可覆盖
SLOT_STATUSES = ("FUNCTIONAL", "LOADED", "FAILED", "SANDBOXED")

# ---------------- 日志词汇表（与 master_test_runner_v8.sh / verify_round.py 同构） ----------------
RE_RUN_HEADER = re.compile(r"^===== NEXUS MASTER TEST RUNNER .*=====\s*$")
RE_SIZE = re.compile(r"(\d+)x(\d+)")
RE_ROUND = re.compile(r"^===== ROUND (\d+) \(host=([^)]+)\) =====\s*$")
RE_ROUND_FIN = re.compile(
    r"^===== ROUND (\d+) FINISHED \(host=([^)]+?)(?:\s+proto=(\S+))?\) =====\s*$")
RE_STAGE = re.compile(r"^-- \[([0-9.]+)/8\]\s*(.*)$")            # -- [0.6/8] 说明…
RE_SUBFETCH = re.compile(r"^== \[(\d)/4\]\s*(.*)$")              # == [2/4] 版本详情…
RE_SLOT = re.compile(                                            # verify_round 表行
    r"^(\d{1,3})\s+(\S+)\s+(\S+)\s+(\S+)\s+(\S+)\s+(\S+)\s+(\S+)\s*$")
RE_TALLY = re.compile(                                           # 轮末计数行
    r"^FUNCTIONAL (\d+) / LOADED (\d+) / FAILED (\d+) / TOTAL (\d+)\s*$")
RE_MS_ROUND = re.compile(                                       # MASTER SUMMARY 逐轮行
    r"^round\s*(\d+): FUNCTIONAL (\d+) / LOADED (\d+) / FAILED (\d+) / TOTAL (\d+)\s*$")
RE_MS_TOTAL = re.compile(
    r"^TOTAL: FUNCTIONAL (\d+) / LOADED (\d+) / FAILED (\d+) / ROWS (\d+)\s*$")
RE_NEXUS_RESULT = re.compile(                                   # run.out 探测结果行
    r"NEXUS-MOD (\S+) \[[^\]]*\] -> (\S+) :: (.*)$")
RE_FAILURES_LINE = re.compile(r"^(\d{2}|-{1,2})\s+(\S+)(.*)$")

# 阶段 → 粗粒度桶（快照展示用）
STAGE_BUCKET = {
    "0": "FETCH",     # 资产预取
    "0.6": "GATE",    # v8 阻塞式验收门禁
    "0.5": "GATE",    # F9 安装器验收
    "1": "FETCH",     # 槽位拉取（fetch_round_v8）
    "2": "PREP",      # 宿主 server.jar / eula
    "3": "PREP",
    "4": "JVM",       # 真实服务端 JVM 启动
    "5": "JVM",       # 等待 Done + 探测
    "6": "VERIFY",    # F8 网络验证
    "7": "VERIFY",    # RCON 验收
    "8": "VERIFY",    # 优雅停止 + 双端 harness + 归档
}
BUCKET_CN = {
    "FETCH": "fetch 拉取", "GATE": "验收门禁", "PREP": "宿主准备",
    "JVM": "JVM 探测", "VERIFY": "验收", "IDLE": "待机",
    "COMPLETE": "已完成", "ABORTED": "FATAL 中止",
}

# ---------------- 诊断家族（--dispatch 聚类） ----------------
FAMILY_ORDER = ["NSME", "NSFE", "NCDFE", "TIMEOUT", "OTHER"]
FAMILY_DESC = {
    "NSME": "NoSuchMethodError（方法签名缺口）",
    "NSFE": "NoSuchFieldError（字段签名缺口）",
    "NCDFE": "NoClassDefFoundError/ClassNotFoundException（类可见性缺口）",
    "TIMEOUT": "超时/时序（no-done、harness timeout、探测未完成）",
    "OTHER": "其他（个案）",
}
FAMILY_ADVICE = {
    "NSME": ("方法级映射/垫片攻坚：为该签名补 SRG→Mojang 桥或 Bridge 垫片方法，"
             "并把签名固化为回归断言。诊断原文：\"{q}\""),
    "NSFE": ("字段级映射攻坚：在 SRG 三段链数据源补字段重定向条目并回归。"
             "诊断原文：\"{q}\""),
    "NCDFE": ("类可见性攻坚：排查 nexus bay 归属判定 / kernel 链 / host loader "
              "可见性与类舱重定向（含 ClassFormatError 重复定义类）。诊断原文：\"{q}\""),
    "TIMEOUT": ("时序攻坚：复核等待窗口（Done 600s / 探测 900s / GUI harness 180s）"
                "与优雅停止链路，区分真卡死与慢启动。诊断原文：\"{q}\""),
    "OTHER": ("个案攻坚：单槽位复跑取全量诊断后归类。诊断原文：\"{q}\""),
    "GATE": ("主控门禁攻坚：先修阻塞式验收门禁（acceptance_v8 / F9），"
             "门禁不过主控不会进入轮次。FATAL 原文：\"{q}\""),
    "NEGGATE": ("负面门禁攻坚：VerifyError/APPLICATION_ERROR 零容忍已触发，"
                "定位崩溃槽位产物（net/client/gui）后修复，再复跑。原文：\"{q}\""),
}


# ---------------- 增量状态模型 ----------------
def new_state(path):
    return {"version": STATE_VERSION, "log": path, "offset": 0, "lines": 0,
            "runs": [], "expected_rounds": EXPECTED_ROUNDS}


def new_run(header):
    return {
        "header": header, "engine": "", "start": "", "end": "",
        "complete": False, "size": "16x64",
        "gate_blocking": None, "gate_f9": None,
        "global_stage": None, "global_stage_text": "",
        "sub_fetch": None, "sub_fetch_text": "",
        "cur_round": None, "rounds": {},
        "fatal_lines": [],            # [{"ln","text","neg"}]
        "neg_gate_tripped": False, "neg_gate_ok": None,
        "failures": [], "in_failures": False,
        "last_activity_ln": 0,
        "ms_rounds": {}, "ms_total": None,
    }


def _round(run, rn):
    r = run["rounds"].get(rn)
    if r is None:
        r = {"host": "", "stage": None, "stage_text": "", "finished": False,
             "proto": None, "tally": None, "slots": [], "last_seen_ln": 0}
        run["rounds"][rn] = r
    return r


def feed(state, line):
    """状态机：喂一行日志（已按 \\n 切分）。"""
    runs = state["runs"]
    if RE_RUN_HEADER.match(line):
        runs.append(new_run(line))
        m = RE_SIZE.search(line)
        if m:
            state["expected_rounds"] = int(m.group(1))
        return
    if not runs:
        return  # 头部之前的杂散行（正常日志不会有）
    run = runs[-1]

    if line.startswith("engine:"):
        run["engine"] = line[len("engine:"):].strip()
        return
    if line.startswith("start:"):
        run["start"] = line[len("start:"):].strip()
        run["last_activity_ln"] = state["lines"]
        return
    if line.startswith("end:"):
        run["end"] = line[len("end:"):].strip()
        return
    if line.startswith("=====") and "COMPLETE" in line:
        run["complete"] = True
        return

    # 门禁结论行（v8 阻塞门禁 / F9 安装器）
    if line.startswith("v8 blocking acceptance:"):
        run["gate_blocking"] = "PASS" if "PASS" in line else "FAILED"
        run["last_activity_ln"] = state["lines"]
        return
    if line.startswith("F9 installer verification:"):
        run["gate_f9"] = "PASS" if "PASS" in line else "FAILED"
        run["last_activity_ln"] = state["lines"]
        return

    # 负面门禁摘要行（gate_literals.sh 契约）
    if line.startswith("NEGATIVE-GATE: OK"):
        run["neg_gate_ok"] = True
        return
    if line.startswith("NEGATIVE-GATE: TRIPPED"):
        run["neg_gate_tripped"] = True
        run["fatal_lines"].append(
            {"ln": state["lines"], "text": line, "neg": True})
        return
    if line.startswith("FATAL"):
        neg = ("[NEGATIVE-GATE]" in line or "VerifyError" in line
               or "APPLICATION_ERROR" in line)
        if neg:
            run["neg_gate_tripped"] = True
        if "blocking acceptance" in line:
            run["gate_blocking"] = "FAILED"
        elif "F9 installer" in line:
            run["gate_f9"] = "FAILED"
        run["fatal_lines"].append(
            {"ln": state["lines"], "text": line, "neg": neg})
        return

    # 结尾 FAILURES: 块（failures.txt 回显）
    if line.strip() == "FAILURES:":
        run["in_failures"] = True
        return
    if run["in_failures"]:
        m = RE_FAILURES_LINE.match(line)
        if m:
            run["failures"].append(line.strip())
            if "negative-gate" in line:
                run["neg_gate_tripped"] = True
            return
        run["in_failures"] = False  # 块结束，继续正常处理

    # 轮次边界
    m = RE_ROUND.match(line)
    if m:
        rn, host = m.group(1), m.group(2)
        run["cur_round"] = rn
        r = _round(run, rn)
        r["host"] = host
        r["last_seen_ln"] = state["lines"]
        run["last_activity_ln"] = state["lines"]
        return
    m = RE_ROUND_FIN.match(line)
    if m:
        rn = m.group(1)
        run["cur_round"] = rn
        r = _round(run, rn)
        r["host"] = r["host"] or m.group(2)
        r["finished"] = True
        r["proto"] = m.group(3)
        r["last_seen_ln"] = state["lines"]
        run["last_activity_ln"] = state["lines"]
        return

    # 阶段标记
    m = RE_STAGE.match(line)
    if m:
        stage, text = m.group(1), m.group(2).strip()
        if run["cur_round"] is not None:
            r = _round(run, run["cur_round"])
            r["stage"], r["stage_text"] = stage, text
            r["last_seen_ln"] = state["lines"]
        else:
            run["global_stage"], run["global_stage_text"] = stage, text
        run["last_activity_ln"] = state["lines"]
        return
    m = RE_SUBFETCH.match(line)
    if m:
        run["sub_fetch"] = m.group(1) + "/4"
        run["sub_fetch_text"] = m.group(2).strip()
        run["last_activity_ln"] = state["lines"]
        return

    # verify_round 槽位表（表头 `# file …` 之后；宽松接受——状态值白名单过滤）
    if line.startswith("#") and "file" in line:
        return  # 表头
    m = RE_SLOT.match(line)
    if m and run["cur_round"] is not None:
        idx, fname, loader, mc, verdict, cmd, status = m.groups()
        if status in SLOT_STATUSES:
            _round(run, run["cur_round"])["slots"].append(
                {"idx": int(idx), "file": fname, "loader": loader, "mc": mc,
                 "verdict": verdict, "cmd": cmd, "status": status})
            return

    m = RE_TALLY.match(line)
    if m and run["cur_round"] is not None:
        _round(run, run["cur_round"])["tally"] = {
            "functional": int(m.group(1)), "loaded": int(m.group(2)),
            "failed": int(m.group(3)), "total": int(m.group(4))}
        return
    m = RE_MS_ROUND.match(line)
    if m:
        run["ms_rounds"][m.group(1)] = [int(x) for x in m.groups()[1:]]
        return
    m = RE_MS_TOTAL.match(line)
    if m:
        run["ms_total"] = [int(x) for x in m.groups()]
        return


def parse_new(state, path):
    """增量读取：只消费完整行，尾部半行留待下次。返回本次新行数。"""
    try:
        size = os.path.getsize(path)
    except OSError:
        return 0
    if size < state["offset"]:  # 截断/轮转 → 全量重扫
        state["offset"], state["lines"], state["runs"] = 0, 0, []
    if size == state["offset"]:
        return 0
    try:
        with open(path, "rb") as f:
            f.seek(state["offset"])
            blob = f.read()
    except OSError:
        return 0
    if b"\n" not in blob:
        return 0  # 尚无完整新行
    consumed, rest = blob.rsplit(b"\n", 1)
    n = 0
    for raw in consumed.split(b"\n"):
        state["lines"] += 1
        feed(state, raw.decode("utf-8", "replace"))
        n += 1
    state["offset"] += len(blob) - len(rest)
    return n


# ---------------- 状态持久化 ----------------
def default_state_path(log):
    h = hashlib.sha1(log.encode()).hexdigest()[:8]
    return "/tmp/chaos_monitor_state_%s.json" % h


def load_state(path, log, reset=False):
    if reset and os.path.isfile(path):
        os.remove(path)
    st = new_state(log)
    if os.path.isfile(path):
        try:
            data = json.load(open(path, encoding="utf-8"))
            if data.get("version") == STATE_VERSION and data.get("log") == log:
                st = data
        except Exception:
            pass  # 损坏状态 → 重新全量
    return st


def save_state(state, path):
    tmp = path + ".tmp"
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(state, f, ensure_ascii=False)
        os.replace(tmp, path)
    except OSError:
        pass  # /tmp 不可写时退化为无状态（每次全量重扫，功能不损）


# ---------------- 诊断富集（全部只读主控自身归档） ----------------
_report_cache = {}
_runout_cache = {}


def report_index(n):
    """results/round_N/nexus-report.json → {file: diagnostic}"""
    if n in _report_cache:
        return _report_cache[n]
    p = os.path.join(REPO_ROOT, "results", "round_%d" % n, "nexus-report.json")
    idx = None
    if os.path.isfile(p):
        try:
            data = json.load(open(p, encoding="utf-8", errors="replace"))
            idx = {a.get("file", ""): (a.get("diagnostic") or "")
                   for a in data.get("artifacts", [])}
        except Exception:
            idx = None
    if idx is not None:
        _report_cache[n] = idx
    return idx


def runout_index(n, rn):
    key = (n, rn)
    if key in _runout_cache:
        return _runout_cache[key]
    idx = {}
    sources = [
        os.path.join(REPO_ROOT, "results", "round_%d" % n, "run.out"),
        os.path.join(REPO_ROOT, "logs", "round_%s_run.out" % rn),
        os.path.join(REPO_ROOT, "results", "round_%d" % n, "nexus-loader.log"),
        os.path.join(REPO_ROOT, "results", "round_%d" % n, "latest.log"),
        os.path.join(REPO_ROOT, "nexus-loader.log"),  # 运行中当轮的 live 报告（只读）
    ]
    for p in sources:
        if not os.path.isfile(p):
            continue
        try:
            txt = open(p, encoding="utf-8", errors="replace").read()
        except OSError:
            continue
        for ln in txt.splitlines():
            m = RE_NEXUS_RESULT.search(ln)
            if m and m.group(1) not in idx:
                idx[m.group(1)] = m.group(3)
    _runout_cache[key] = idx
    return idx


def enrich_diag(rn, fname):
    """返回 (来源, 诊断串)；找不到返回 (None, "")。"""
    n = int(rn)
    idx = report_index(n)
    if idx and fname in idx:
        return "nexus-report.json", idx[fname]
    ridx = runout_index(n, rn)
    if fname in ridx:
        return "run.out", ridx[fname]
    return None, ""


def diag_top3(diag, width=110):
    """诊断 top3 行：根因（' <- ' 之后）优先，其次链头；按截断形态去重。"""
    if not diag:
        return []
    parts = [p.strip() for p in diag.split(" | ") if p.strip()]
    picked = []

    def add(s):
        s = s.strip()
        t = s[:width] + ("…" if len(s) > width else "")
        if t and t not in picked and len(picked) < 3:
            picked.append(t)

    for p in parts[:8]:  # 各链段根因（EntrypointInvoker ' <- ' 分隔）
        if " <- " in p:
            add(p.rsplit(" <- ", 1)[1])
    add(parts[0])  # 链头（异常类型 + 抛出点）
    for p in parts[:4]:
        add(p)
    return picked


def diag_headline(diag):
    """一行标题：优先根因（' <- ' 之后），否则链头。"""
    if not diag:
        return ""
    for p in diag.split(" | "):
        if " <- " in p:
            root = p.rsplit(" <- ", 1)[1].strip()
            if root:
                return root
    return diag.split(" | ")[0].strip()


def classify(diag):
    d = diag or ""
    if "NoSuchMethodError" in d:
        return "NSME"
    if "NoSuchFieldError" in d:
        return "NSFE"
    if "NoClassDefFoundError" in d or "ClassNotFoundException" in d:
        return "NCDFE"
    low = d.lower()
    if "timeout" in low or "timed out" in low or "did not reach done" in low:
        return "TIMEOUT"
    return "OTHER"


def classify_round_failure(text):
    """failures.txt 行 / 轮级 FATAL 的家族归类。"""
    t = text.lower()
    if "no-done" in t or "no-round-summary" in t or "timeout" in t:
        return "TIMEOUT"
    if "fetch-failed" in t or "fetch failed" in t:
        return "FETCH"
    if "negative-gate" in t or "verifyerror" in t or "application_error" in t:
        return "NEGGATE"
    return "OTHER"


# ---------------- NSME 亚族细分（R5-13；对齐 NsmeBridgeRegistry.classify 证据强度序） ----------------
NSME_SUBFAMILY_ORDER = [
    "SRG_MEMBER", "INTERMEDIARY_MEMBER", "SIGNATURE_POLLUTION",
    "MODLIB_API", "BUKKIT_API", "MOJMAP_ON_OBF", "UNCLASSIFIED",
]
NSME_SUBFAMILY_DESC = {
    "SRG_MEMBER": "SRG 成员（m_/func_/f_ 前缀——TSRG 链数据源/运行时消费）",
    "INTERMEDIARY_MEMBER": "Fabric intermediary 成员（field_/method_ 于 obf/class_ owner）",
    "SIGNATURE_POLLUTION": "跨命名空间签名污染（obf 视图漏进 mojmap 桩 winner 签名）",
    "MODLIB_API": "模组库/Forge-API 成员（长 FQCN owner）",
    "BUKKIT_API": "org.bukkit API 成员",
    "MOJMAP_ON_OBF": "mojmap 成员名于 obf 短 owner（双命名空间形态）",
    "UNCLASSIFIED": "不可解析（复跑单槽位取证）",
}
RE_QUOTED_SYMBOL = re.compile(r"['\"]([^'\"]{3,})['\"]")
RE_SRG_NAME = re.compile(r"(?:^|[\s(.])((?:m|func|f)_\d+_)\b")
RE_INTERMEDIARY_NAME = re.compile(r"(?:^|[\s(])((?:field|method)_\d+_)\b")
RE_OBF_ARG = re.compile(r"[(,]\s*[a-z]{1,4}\s*[,)]")


def nsme_subfamily(diag):
    """NSME/NSFE/ICCE 诊断的亚族细分（只读诊断文本，零依赖）。

    规则对齐 src/nexus/translate/nsme/NsmeBridgeRegistry.classify：
      1. m_/func_/f_ 前缀 -> SRG_MEMBER
      2. field_/method_ 前缀 -> owner net.minecraft* ? SRG_MEMBER : INTERMEDIARY_MEMBER
      3. org.bukkit -> BUKKIT_API；class_ owner -> INTERMEDIARY_MEMBER
      4. NSME owner 为 obf 短名 -> MOJMAP_ON_OBF；实参含 obf 短类型 ->
         SIGNATURE_POLLUTION（jei newEventChannel(ahg,…) 实证形态）
      5. 其余长 FQCN owner -> MODLIB_API
    """
    if not diag:
        return None
    head = diag.split("<- ", 1)[-1]  # 根因段优先
    is_nsme = "NoSuchMethodError" in head
    is_nsfe = "NoSuchFieldError" in head
    is_icce = "IncompatibleClassChangeError" in head
    if not is_nsme and not is_nsfe and not is_icce:
        return None
    m = RE_QUOTED_SYMBOL.search(head)
    sym = m.group(1) if m else head
    if RE_SRG_NAME.search(sym):
        return "SRG_MEMBER"
    if RE_INTERMEDIARY_NAME.search(sym):
        return ("SRG_MEMBER" if "net.minecraft" in sym or "net/minecraft" in sym
                else "INTERMEDIARY_MEMBER")
    if "org.bukkit" in sym or "org/bukkit" in sym:
        return "BUKKIT_API"
    if re.search(r"\bclass_\d+_", sym):
        return "INTERMEDIARY_MEMBER"
    if is_nsme or is_icce:  # ICCE 'ret owner.name(args)' 形态与 NSME 同构
        om = re.search(r"(?:^|\s)([A-Za-z0-9_.$]+)\.[A-Za-z0-9_$]+\(", sym)
        owner = om.group(1) if om else ""
        args = sym[sym.find("("):] if "(" in sym else ""
        if owner and "." not in owner and len(owner) <= 4:
            return "MOJMAP_ON_OBF"
        if RE_OBF_ARG.search(args):
            return "SIGNATURE_POLLUTION"
        return "MODLIB_API" if owner else "UNCLASSIFIED"
    # NSFE 形态：Class OWNER does not have member field 'TYPE NAME'（owner 在引号外）
    om = re.search(r"Class\s+([A-Za-z0-9_.$]+)\s+does not have member field", head)
    owner = om.group(1) if om else ""
    if owner and "." not in owner and len(owner) <= 4:
        return "MOJMAP_ON_OBF"
    return "MODLIB_API" if owner else "UNCLASSIFIED"


def subfamily_distribution(items):
    """[(…, diag)] 列表的亚族分布串（--dispatch 增强用）。"""
    counts = {}
    for it in items:
        sf = nsme_subfamily(it[-1])
        if sf:
            counts[sf] = counts.get(sf, 0) + 1
    if not counts:
        return ""
    return "、".join("%s×%d" % (sf, counts[sf])
                     for sf in NSME_SUBFAMILY_ORDER if sf in counts)


# ---------------- 快照渲染 ----------------
def run_phase(run):
    """返回 (桶, 中文说明)。"""
    if run["complete"]:
        return "COMPLETE", "主控已跑完（COMPLETE）"
    if run["fatal_lines"] and run["fatal_lines"][-1]["ln"] >= run["last_activity_ln"]:
        last = run["fatal_lines"][-1]["text"]
        return "ABORTED", "FATAL 中止：" + last[:100]
    stage, text = run["global_stage"], run["global_stage_text"]
    rn = run["cur_round"]
    if rn is not None:
        r = run["rounds"].get(rn) or {}
        if r.get("finished"):
            return "IDLE", "轮 %s 已归档，等待下一轮" % rn
        stage = r.get("stage") or stage
        text = r.get("stage_text") or text
    bucket = STAGE_BUCKET.get(stage, "IDLE")
    cn = BUCKET_CN.get(bucket, bucket)
    desc = "[%s/8] %s" % (stage, text) if stage else "尚未进入阶段"
    if bucket == "FETCH" and run["sub_fetch"]:
        desc += " · 预取子步 %s %s" % (run["sub_fetch"], run["sub_fetch_text"])
    return bucket, "%s — %s" % (cn, desc)


def slot_counts(rounds):
    c = {"FUNCTIONAL": 0, "LOADED": 0, "FAILED": 0, "SANDBOXED": 0}
    for r in rounds.values():
        for s in r.get("slots", []):
            c[s["status"]] = c.get(s["status"], 0) + 1
    return c


def failed_slots_all(state):
    """[(run_idx, run, round_no, round, slot)] 全部 FAILED 槽位。"""
    out = []
    for i, run in enumerate(state["runs"]):
        for rn in sorted(run["rounds"]):
            r = run["rounds"][rn]
            for s in r.get("slots", []):
                if s["status"] == "FAILED":
                    out.append((i, run, rn, r, s))
    return out


def neg_events(run):
    evs = [f for f in run["fatal_lines"] if f["neg"]]
    for fl in run["failures"]:
        if "negative-gate" in fl:
            evs.append({"ln": "-", "text": "[failures] " + fl, "neg": True})
    return evs


def render_snapshot(state, path, new_lines):
    L = []
    total = state["runs"]
    try:
        size = os.path.getsize(path)
        mt = time.strftime("%H:%M:%S", time.localtime(os.path.getmtime(path)))
    except OSError:
        size, mt = state["offset"], "-"
    ap = []
    L.append("──── NEXUS CHAOS MONITOR · SNAPSHOT %s ────"
             % time.strftime("%Y-%m-%d %H:%M:%S"))
    L.append("log: %s · offset %d/%s B · lines %d · mtime %s%s"
             % (path, state["offset"], size, state["lines"], mt,
                (" · +%d 新行" % new_lines) if new_lines else ""))
    if not total:
        L.append("（日志尚无主控头——等待 chaos run 启动）")
        return "\n".join(L)

    for i, run in enumerate(total):
        tag = "run#%d" % (i + 1) if len(total) > 1 else "run"
        eng = run["engine"][:60] + ("…" if len(run["engine"]) > 60 else "")
        L.append("%s: %s" % (tag, eng or run["header"][:70]))
        L.append("  start=%s end=%s · gates: blocking-acceptance=%s F9=%s"
                 % (run["start"] or "-", run["end"] or "-",
                    run["gate_blocking"] or "-", run["gate_f9"] or "-"))
        bucket, desc = run_phase(run)
        L.append("  PHASE: %s — %s" % (bucket, desc))
        fin = [rn for rn, r in run["rounds"].items() if r.get("finished")]
        cur = run["cur_round"]
        L.append("  PROGRESS: %d/%d 轮完成%s"
                 % (len(fin), state["expected_rounds"],
                    (" · 当前 R%s (host=%s)" % (cur, run["rounds"][cur]["host"])
                     if cur and cur in run["rounds"] else "")))
        # 计数（全部已见表格的轮）
        c = slot_counts(run["rounds"])
        L.append("  COUNTS(已见槽位): FUNCTIONAL %d / LOADED %d / FAILED %d / "
                 "SANDBOXED %d · 槽位 %d"
                 % (c["FUNCTIONAL"], c["LOADED"], c["FAILED"], c["SANDBOXED"],
                    sum(c.values())))
        for rn in sorted(run["rounds"]):
            r = run["rounds"][rn]
            rc = slot_counts({rn: r})
            tal = r.get("tally")
            tals = (" | verify计数 F %d/L %d/X %d/T %d"
                    % (tal["functional"], tal["loaded"], tal["failed"],
                       tal["total"])) if tal else ""
            L.append("    R%s host=%-7s [%s/8]%s F=%d L=%d X=%d S=%d%s"
                     % (rn, r.get("host") or "-", r.get("stage") or "-",
                        " ✓FIN(proto=%s)" % r["proto"] if r.get("finished") else "",
                        rc["FUNCTIONAL"], rc["LOADED"], rc["FAILED"],
                        rc["SANDBOXED"], tals))
        # 负面门禁
        evs = neg_events(run)
        L.append("  NEGATIVE-GATE: %s · 触发事件 %d 条"
                 % ("TRIPPED" if run["neg_gate_tripped"]
                    else ("OK" if run["neg_gate_ok"] else "未出结论"),
                    len(evs)))
        for e in evs[:10]:
            L.append("    [L%s] %s" % (e["ln"], e["text"][:120]))
        if len(evs) > 10:
            L.append("    …另有 %d 条" % (len(evs) - 10))
        # 其他 FATAL（非负面门禁）
        others = [f for f in run["fatal_lines"] if not f["neg"]]
        if others:
            for f in others[:10]:
                L.append("  FATAL[L%s]: %s" % (f["ln"], f["text"][:120]))
        if len(others) > 10:
            L.append("  …另有 %d 条 FATAL" % (len(others) - 10))
        if run["failures"]:
            L.append("  FAILURES(结尾回显): %s"
                     % (" ; ".join(run["failures"][:8])
                        + (" …共%d条" % len(run["failures"])
                           if len(run["failures"]) > 8 else "")))
        ap.append((i, run))

    # FAILED 清单（跨 run 汇总）
    fails = failed_slots_all(state)
    L.append("FAILED 槽位清单: %d 个" % len(fails))
    limit = state.get("failed_limit", 40)
    shown = fails if limit == 0 else fails[:limit]
    for i, run, rn, r, s in shown:
        src, diag = enrich_diag(rn, s["file"])
        fam = classify(diag) if diag else "?"
        rtag = "R%s@run%d" % (rn, i + 1) if len(state["runs"]) > 1 else "R%s" % rn
        L.append("  · %s#%02d %s [%s/%s @host %s] verdict=%s 家族=%s%s"
                 % (rtag, s["idx"], s["file"], s["loader"], s["mc"],
                    r.get("host") or "-", s["verdict"], fam,
                    (" (%s)" % src) if src else " (无归档诊断→--dispatch 时查轮目录)"))
        for k, d in enumerate(diag_top3(diag), 1):
            L.append("      %d) %s" % (k, d))
    if limit and len(fails) > len(shown):
        L.append("  …另有 %d 个未展示（--failed-limit 0 全量 / --dispatch 按家族聚类）"
                 % (len(fails) - len(shown)))
    return "\n".join(L)


# ---------------- 派发清单（--dispatch） ----------------
def render_dispatch(state, path):
    L = []
    L.append("══════ 下一轮子代理建议任务表（CHAOS DISPATCH）══════")
    L.append("生成: %s · 数据源: %s · runs=%d · offset %d B"
             % (time.strftime("%Y-%m-%d %H:%M:%S"), path, len(state["runs"]),
                state["offset"]))
    fails = failed_slots_all(state)
    if not state["runs"]:
        L.append("（无数据：日志还没有主控头）")
        return "\n".join(L)

    # 家族聚类
    clusters = {}
    for i, run, rn, r, s in fails:
        src, diag = enrich_diag(rn, s["file"])
        fam = classify(diag)
        clusters.setdefault(fam, []).append((i, run, rn, r, s, diag))

    # 轮级失败（failures.txt / 轮级 FATAL）→ 超时/门禁家族证据
    round_fail = []
    for i, run in enumerate(state["runs"]):
        for fl in run["failures"]:
            round_fail.append((i, fl))
        for f in run["fatal_lines"]:
            if any(k in f["text"] for k in
                   ("did not reach Done", "NEXUS-ROUND-SUMMARY missing",
                    "fetch failed")):
                round_fail.append((i, f["text"]))

    L.append("FAILED 槽位总数: %d · 家族分布: %s"
             % (len(fails),
                ", ".join("%s×%d" % (f, len(clusters[f]))
                          for f in FAMILY_ORDER if f in clusters) or "—"))
    L.append("─" * 68)

    task_no = 0
    # T0：主控门禁中止（未进轮次）→ 最高优先
    for i, run in enumerate(state["runs"]):
        if run["fatal_lines"] and not run["rounds"] and not run["complete"]:
            task_no += 1
            L.append("[T%d|GATE] 主控在进入轮次前 FATAL 中止 ×1（run#%d）" % (task_no, i + 1))
            L.append("   建议: %s"
                     % FAMILY_ADVICE["GATE"].format(
                         q=run["fatal_lines"][-1]["text"][:140]))
    # T：负面门禁触发（VerifyError/APPLICATION_ERROR 零容忍）
    for i, run in enumerate(state["runs"]):
        evs = neg_events(run)
        if evs:
            task_no += 1
            L.append("[T%d|NEGGATE] 负面门禁触发 %d 条（run#%d）" % (task_no, len(evs), i + 1))
            L.append("   建议: %s" % FAMILY_ADVICE["NEGGATE"].format(
                q=evs[0]["text"][:140]))
    # T：各诊断家族（按量降序）
    for fam in sorted(clusters, key=lambda f: -len(clusters[f])):
        items = clusters[fam]
        task_no += 1
        rounds_covered = sorted({rn for _, _, rn, _, _, _ in items})
        reps = items[:3]
        rep_txt = "、".join(
            "R%s %s(%s@%s)" % (rn, s["file"][:34], s["loader"], r.get("host") or "-")
            for _, _, rn, r, s, _ in reps)
        L.append("[T%d|%s] %s · %d 例（轮次 %s；代表: %s%s）"
                 % (task_no, fam, FAMILY_DESC[fam], len(items),
                    ",".join(rounds_covered), rep_txt,
                    " 等" if len(items) > 3 else ""))
        quote = next((d for _, _, _, _, _, d in items if d), "")
        if quote:
            q = diag_headline(quote)
        else:  # 无归档诊断：以表内 verdict 代引，提示复跑取证
            q = "verdict=%s（该槽位无归档诊断，先复跑单槽位取证）" % items[0][4]["verdict"]
        L.append("   建议: %s" % FAMILY_ADVICE[fam].format(q=q[:160]))
        # R5-13：NSME/NSFE/ICCE 族亚族细分（三维派发的亚族轴）
        if fam in ("NSME", "NSFE"):
            dist = subfamily_distribution(items)
            if dist:
                L.append("   亚族分布: %s" % dist)
    # T：轮级超时/fetch 失败（槽位表之外的失败面）
    if round_fail:
        task_no += 1
        to = [x for x in round_fail if classify_round_failure(x[1]) == "TIMEOUT"]
        L.append("[T%d|TIMEOUT-轮级] 轮级失败记录 %d 条（超时类 %d）"
                 % (task_no, len(round_fail), len(to)))
        for i, txt in round_fail[:6]:
            L.append("   · run#%d %s" % (i + 1, txt[:120]))
        if round_fail:
            L.append("   建议: %s" % FAMILY_ADVICE["TIMEOUT"].format(
                q=(to[0][1] if to else round_fail[0][1])[:140]))
    if task_no == 0:
        L.append("（当前无可派发任务：无 FAILED 槽位、无门禁中止/负面触发）")
    L.append("─" * 68)
    L.append("提示: FAILED 明细用 `python3 scripts/chaos_monitor.py` 快照查看；"
             "诊断 top3 行来自 nexus-report.json/run.out 归档。")
    return "\n".join(L)


# ---------------- 双端 BOTH_FAIL 三维矩阵（R5-13 --dual） ----------------
DUAL_RESULTS_DIR = os.path.join(REPO_ROOT, "results", "dual_end")
DUAL_HOSTS = ["1.16.5", "1.18.2", "1.20.4", "24w06a", "1.21.1"]

# BOTH_FAIL 修复状态快照（R5-13 于 2027-01-01 树内实证维护；复跑后需刷新）。
# 形态: mod 文件名前缀 -> (修复状态, 主亚族, 攻坚点, 预期收益槽数)。
# 依据：progress/round_4_agent_2.md（36 槽归因）+ 本轮树内 grep 复核
#   （Logger.createLogger / SOUND_EVENTS / newEventChannel Object 重载已在树；
#   Builder.configure / Lazy.of 桥已建但桩成员缺——R4-2-1/-2 未消账）。
DUAL_FIX_STATUS = [
    ("PortalGun-1.10.2", "已在树修复(V9.5)·待复跑", "MODLIB_API",
     "ichunutil Logger.createLogger 桩已入树", 4),
    ("PortalGun-1.12.2", "已在树修复(V9.5)·待复跑", "MODLIB_API",
     "同根（ichunutil Logger）", 4),
    ("Morph-1.12.2", "已在树修复(V9.5)·待复跑", "MODLIB_API",
     "同根（ichunutil Logger）", 4),
    ("Morph-1.16.5", "已在树修复(V9.5)·待复跑", "MODLIB_API",
     "ForgeRegistries.SOUND_EVENTS 字段已入树", 4),
    ("jei-1.20.1-forge", "已在树修复(V9.6 R2-5)·待复跑", "SIGNATURE_POLLUTION",
     "newEventChannel Object 容忍重载已入树（run 数据 2026-12-31 陈旧）", 4),
    ("TConstruct-1.16.5", "桥已建待消费(SA-5.3)·桩成员缺", "MODLIB_API",
     "NsmeBridgeConfigSpec 桥已建；Builder.configure 桩成员（R4-2-1）+ "
     "NsmeBridgeRegistry.dispatch 消费接线（SA-5.3 在途）", 4),
    ("create-1.20.1", "桥已建待消费+数据源/结构缺口", "MODLIB_API/SRG_MEMBER",
     "server: Lazy.of 桥已建桩缺(R4-2-2) @1.16.5/1.18.2；f_256750_ SRG 字段 "
     "@1.20.4(mcp_config 未拉)/24w06a(无快照 SRG)；client: CreateRegistrate "
     "jarjar 未入 bay", 4),
    ("Mekanism-1.20.1", "数据源已落位(R4-3)+结构缺口", "SRG_MEMBER",
     "server @1.16.5/1.18.2: m_137492_ SRG 链数据源已落位待复跑；"
     "@1.20.4/24w06a: VerifyError FullCanteenItemPredicate 跨命名空间；"
     "client: ReloadListener→PreparableReloadListener 继承链 VE", 4),
    ("waystones-forge-1.20.1", "依赖 stage 缺口", "MODLIB_API(依赖)",
     "balm-forge-1.20.1-7.3.44.jar 已在 data/components；runner stage 段"
     "同批装入（正解=依赖 stage，勿造 net/blay09 桩）", 4),
]


def dual_server_root(diag):
    """双端诊断 → 一行根因标记（家族[/亚族]）。"""
    if not diag:
        return "无诊断"
    # classify() 未覆盖的形态先就地归族（ICCE/VE），其余走主分类器
    if "IncompatibleClassChangeError" in diag:
        fam = "ICCE"
    elif "VerifyError" in diag:
        fam = "VE"
    else:
        fam = classify(diag)
    sf = nsme_subfamily(diag)
    return "%s/%s" % (fam, sf) if sf else fam


def render_dual():
    """双端 BOTH_FAIL × NSME 亚族 × 修复状态 三维矩阵（只读 results/dual_end）。"""
    L = []
    L.append("══════ 双端 BOTH_FAIL 三维矩阵派发（CHAOS DUAL DISPATCH · R5-13）══════")
    L.append("生成: %s · 数据源: %s（只读）"
             % (time.strftime("%Y-%m-%d %H:%M:%S"), DUAL_RESULTS_DIR))
    try:
        summary = json.load(open(os.path.join(DUAL_RESULTS_DIR, "summary.json"),
                                 encoding="utf-8"))
        jc = summary.get("jointCounts", {})
        L.append("联合口径: DUAL_OK %s / BOTH_FAIL %s / SERVER_ONLY %s / CLIENT_ONLY %s"
                 " · hosts=%s · dualOk=%s"
                 % (jc.get("DUAL_OK"), jc.get("BOTH_FAIL"), jc.get("SERVER_ONLY"),
                    jc.get("CLIENT_ONLY"), summary.get("hosts"), summary.get("dualOk")))
        L.append("（4 全量宿主 run=2026-12-31T17:20 陈旧快照；1.21.1 为 4 槽 partial"
                 " 全 CLIENT_ONLY——先于 V9.5/V9.6 修复，翻绿判定以复跑为准）")
    except (OSError, ValueError):
        L.append("（summary.json 不可读——检查 results/dual_end/）")
        return "\n".join(L)

    # 逐 mod × 宿主矩阵（server 根因家族/亚族）
    hosts, rows = [], {}
    for h in DUAL_HOSTS:
        p = os.path.join(DUAL_RESULTS_DIR, "dual_%s.json" % h)
        if not os.path.isfile(p):
            continue
        try:
            d = json.load(open(p, encoding="utf-8"))
        except (OSError, ValueError):
            continue
        hosts.append(h)
        sdiag = {a.get("file", ""): (a.get("diagnostic") or "")
                 for a in d.get("server", {}).get("artifacts", [])}
        for m in d.get("mods", []):
            if m.get("joint") != "BOTH_FAIL":
                continue
            f = m.get("file", "")
            cell = rows.setdefault(f, {})
            root = dual_server_root(sdiag.get(f, ""))
            # 每槽亚族取 server 根因（两端口径；client 例外见状态列说明）
            cell[h] = root
    L.append("─" * 68)
    L.append("槽位矩阵（行=mod · 列=宿主 · cell=server 根因家族/亚族）：")
    for f in sorted(rows):
        status = next((st for pre, st, _, _, _ in DUAL_FIX_STATUS
                       if f.startswith(pre)), "未归档(复跑取证)")
        cells = " | ".join("%s=%s" % (h, rows[f].get(h, "—")) for h in hosts
                          if h in rows[f] or h in hosts)
        L.append("  · %-38s %s" % (f[:38], cells or "—"))
        L.append("      状态: %s" % status)

    # 亚族 × 状态 汇总矩阵
    L.append("─" * 68)
    L.append("BOTH_FAIL 36 槽 · 亚族(server 根因) × 修复状态 汇总：")
    matrix = {}  # (subfamily, status_key) -> count
    for h in DUAL_HOSTS[:4]:  # 4 全量宿主 = 36 槽口径
        p = os.path.join(DUAL_RESULTS_DIR, "dual_%s.json" % h)
        if not os.path.isfile(p):
            continue
        try:
            d = json.load(open(p, encoding="utf-8"))
        except (OSError, ValueError):
            continue
        sdiag = {a.get("file", ""): (a.get("diagnostic") or "")
                 for a in d.get("server", {}).get("artifacts", [])}
        for m in d.get("mods", []):
            if m.get("joint") != "BOTH_FAIL":
                continue
            f = m.get("file", "")
            sf = nsme_subfamily(sdiag.get(f, ""))
            key = sf.split("/")[0] if sf else "非NSME族(VE/NCDFE)"
            st = next((st_ for pre, st_, _, _, _ in DUAL_FIX_STATUS
                       if f.startswith(pre)), "未归档")
            matrix[(key, st)] = matrix.get((key, st), 0) + 1
    statuses = []
    for _, st, _, _, _ in DUAL_FIX_STATUS:
        if st not in statuses:
            statuses.append(st)
    fams = sorted({k[0] for k in matrix})
    head_line = "  %-26s" % "亚族\\状态"
    for i in range(len(statuses)):
        head_line += " S%-3d" % (i + 1)
    L.append(head_line)
    for fam in fams:
        line = "  %-26s" % fam[:26]
        for st in statuses:
            line += " %4d" % matrix.get((fam, st), 0)
        L.append(line)
    for i, st in enumerate(statuses):
        L.append("    S%d = %s" % (i + 1, st))

    # 派发任务建议（亚族→攻坚点→预期槽数）
    L.append("─" * 68)
    L.append("Round 6 派发建议（详细 16 任务表见 results/round6_dispatch_plan.md）：")
    tno = 0
    for pre, st, sf, advice, gain in DUAL_FIX_STATUS:
        tno += 1
        L.append("[D%d|%s] %s → %s（预期 %d 槽）" % (tno, sf.split("/")[0], pre, advice, gain))
    L.append("─" * 68)
    L.append("提示: 预期修复后 DUAL_OK 推演=24+20(已在树)+6(桥/桩)+4(stage)+"
             "4(SRParasites 桩)+4(1.21.1 harness) ≈ 62-65/68；硬缺口 3 槽"
             "（create@24w06a SRG 数据源 / Mekanism VE×2 跨命名空间）。")
    return "\n".join(L)


# ---------------- main ----------------
def main():
    ap = argparse.ArgumentParser(
        description="混沌测试实时监控与下一轮派发清单生成器（只读，零干扰）")
    ap.add_argument("--log", default=DEFAULT_LOG, help="主控日志路径")
    ap.add_argument("--watch", type=float, default=0, metavar="SEC",
                    help="轮询间隔秒数（每轮输出一份快照，Ctrl-C 停止）")
    ap.add_argument("--dispatch", action="store_true",
                    help="输出下一轮子代理建议任务表（家族聚类+NSME 亚族细分）")
    ap.add_argument("--dual", action="store_true",
                    help="输出双端 BOTH_FAIL × NSME 亚族 × 修复状态三维矩阵"
                         "（读 results/dual_end，不依赖混沌日志）")
    ap.add_argument("--state", default=None, help="增量状态文件路径")
    ap.add_argument("--reset", action="store_true",
                    help="忽略并删除已存状态，全量重扫")
    ap.add_argument("--failed-limit", type=int, default=40,
                    help="快照中 FAILED 清单最多展示条数（0=不限）")
    args = ap.parse_args()

    if args.dual:  # 双端矩阵不依赖混沌日志（主线停摆期间可用）
        print(render_dual())
        return 0

    path = args.log
    state_path = args.state or default_state_path(path)
    state = load_state(state_path, path, reset=args.reset)
    state["failed_limit"] = args.failed_limit

    if not os.path.isfile(path):
        print("[chaos_monitor] 日志不存在（等待主控启动）: %s" % path)
        return 0

    if args.dispatch:
        parse_new(state, path)
        save_state(state, state_path)
        print(render_dispatch(state, path))
        return 0

    if args.watch > 0:
        poll = 0
        try:
            while True:
                n = parse_new(state, path)
                poll += 1
                print("### poll #%d (+%d 新行) %s"
                      % (poll, n, time.strftime("%H:%M:%S")))
                print(render_snapshot(state, path, n))
                save_state(state, state_path)
                time.sleep(args.watch)
        except KeyboardInterrupt:
            print("\n[chaos_monitor] watch 结束（状态已保存: %s）" % state_path)
        return 0

    n = parse_new(state, path)
    save_state(state, state_path)
    print(render_snapshot(state, path, n))
    return 0


if __name__ == "__main__":
    sys.exit(main())
