#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""dual_end_judge.py — 双端联合判定引擎（T2-L，V9.6 红线 3 强化）。

输入（每宿主一次调用，由 dual_end_test_runner.sh 驱动）：
  --host <ver>            宿主版本（BASE-VERSION 断言期望值）
  --stage <dir>           该宿主的工作目录（stage/nexus-report.json、
                          stage/nexus-loader.log、stage/server/run.out、
                          stage/client/NN/{mod.txt,harness.out,
                          client-harness-report.json}、stage/gui/gui.out）
  --plan <plan.json>      dual_end_plan.py 产出的计划（模组集契约）
  --out <dir>             结果目录（写 dual_<host>.json；并全量重建 summary.json）
  --server-done 0|1       服务端是否到达 "Done ("
  --round-summary 0|1     是否出现 NEXUS-ROUND-SUMMARY
  --stopped-clean 0|1     是否优雅退出（非 kill -9）
  --gui-ok 0|1            F3 GUI 注入行为级证据（runner 通道；judge 另独立断言
                          stage/gui/gui.out 特征日志，双通道都不信任单一来源）
  --real-client-gui-json <path>
                          V9.7 红线 1：真实混淆客户端 GUI 验证判定 JSON
                          （real_client_gui_test.sh --work 产出；缺省
                          <stage>/gui_real/real_client_gui.json）
  --real-client-gui-rc N  runner 通道：real_client_gui_test.sh 退出码（0=PASS；
                          1=FAILED；2=资产缺失）。与 JSON 双通道复验
  --rcon-log <path>       Round 7 SA-7.8：RCON 子命令验收日志（runner [1-RCON] 段经
                          rcon_client.py 产出；缺省 <stage>/rcon.log）
  --rcon-probe-rc N       runner 通道：rcon_client.py 退出码（0=全部命令收到响应；
                          1=会话不完整；2=认证失败）。缺省不提供（仅按日志判定）

Round 7 SA-7.8（RCON 子命令验收，(a) 类 FUNCTIONAL 旁证；SA-4.9 REQUEST#1 / SA-6.14
REQUEST#3 落地）：dual_end_test_runner.sh 此前从不调用 rcon_client.py，双端测试中 Bukkit
插件永远拿不到 (a) 类行为证据。现 runner 在服务端 Done 后发动态命令集（固定 list /
nexus-verify + stage 内 Bukkit 插件 plugin.yml commands: 首键 c 的 c / "c version" /
"c info" 三形态）落 <stage>/rcon.log，judge 独立读取复验：
  - rcon.log 按 rcon_client.py 格式分段：'>>> <cmd>' 回显行起段，60 个 '-' 分隔线 / 下一
    回显 / EOF 止段；'!!! NO RESPONSE: <cmd>' / '!!! SEND FAILED: <cmd>'（客户端诊断行）
    记 code=NONE（回显缺失，与 verify_round --dir 同词汇）。
  - 响应体分类（SA-4.9 RCON_NEGATIVE_BODIES 同集、SA-6.14 否决权同口径）：空体或
    "(empty response)" 占位 -> EMPTY；Unknown command / Unknown or incomplete -> UNKNOWN；
    权限拒绝 -> DENIED；Incorrect argument for command -> SYNTAX；executor 异常包装 ->
    ERROR；其余非空 -> OK。仅 OK 计 [EVIDENCE:rcon]。
  - 命令归属：<stage>/{mods,plugins}/*.jar 的 plugin.yml commands: 键 -> jar 文件名（与
    runner rcon_probe_cmds 同口径；内核 HostCommandBridge 只注册 commands: 键，别名不注册）；
    list -> vanilla（无归属）、nexus-verify -> nexus-loader（内核）。
  - 与 server verdict 联合（FUNCTIONAL_VERIFIED 判定引用，mods[i].functionalEvidence）：
      FUNCTIONAL_VERIFIED + 该 mod 任一命令 OK -> "[EVIDENCE:rcon]"
      FUNCTIONAL_VERIFIED 且无 OK                  -> "[UNVERIFIED:rcon]"（标签无 RCON 旁证；
                                                    (b)/(c) 证据面归 verify_round --dir，不在此判）
      其他 verdict                                -> None（rconEvidence 仍记录）
  - 宿主证据面 rconProbe{present,runnerExitCode,sent,received,sessionOk,commands[],
    evidenceCount}；证据缺席/会话失败只记账（rconProbe.sessionOk=false），不改判定链——
    RCON 是旁证不是门禁（非 Bukkit 模组集无命令可发；空响应是插件行为，不是宿主缺陷）。

判定（红线 11：两端都真实跑过才算数）：
  判定值等级（CompatVerdict label 真实集合）：
    FUNCTIONAL_VERIFIED(6) > NEXUS_LOADED(5) > HOST_LOADED(4) >
    RECOGNIZED_ISOLATED(3) > ISOLATED_PROBED(2) > ISOLATED_TIMEOUT(1) >
    FAILED_DIAGNOSED(0) = UNREADABLE(0)
  “≥RECOGNIZED” = 等级 >= RECOGNIZED_ISOLATED(3)。
  per-mod 联合判定（joint_verdict，先到先得）：
    负面门禁命中       -> HOST_NEGATIVE_GATE（最高优先级，零容忍）
    服务端崩 & 客户端崩     -> BOTH_FAIL
    服务端崩（未到 Done）   -> SERVER_FAIL（整宿主全部 mod）
    客户端崩（无 verdict /
      env != client / 进程异常退出 /
      槽位输出含 VerifyError / APPLICATION_ERROR） -> CLIENT_FAIL
    两端均 >= RECOGNIZED    -> DUAL_OK
    仅服务端 >= RECOGNIZED  -> SERVER_ONLY
    仅客户端 >= RECOGNIZED  -> CLIENT_ONLY
    两端均 < RECOGNIZED     -> BOTH_FAIL
  宿主判定链（先到先得）：
    负面门禁命中             -> HOST_NEGATIVE_GATE
    服务端崩                 -> HOST_SERVER_CRASH
    BASE-VERSION 断言失败     -> HOST_BASE_VERSION_MISMATCH
    探测未完成（roundSummary=false 或
      ABSENT_FROM_REPORT >50%）-> HOST_PROBE_INCOMPLETE（SA-5.9，见下）
    真实客户端 GUI 无 PASS 证据 -> HOST_REAL_CLIENT_GUI_FAILED（V9.7 红线 1，见下）
    GUI 特征日志缺失 / --gui-ok=0 -> HOST_GUI_INJECTION_MISSING
    客户端任一模组 CLIENT_FAIL/BOTH_FAIL -> HOST_CLIENT_FAILURES
    其余                     -> HOST_OK

BASE-VERSION 断言（红线：版本检测准确）：
  从 stage/nexus-loader.log + stage/server/run.out grep `BASE-VERSION: <v> (from <src>)`；
  检测值不得为 unknown/unresolved/空，且必须 == 宿主真实版本；缺行同样判失败。

SA-5.9 探测完成度（SA-3.4 REQUEST #2 落地；区别于模组失败）：
  服务端探测"未完成"与"模组失败"是两回事。以下任一成立即宿主判
  HOST_PROBE_INCOMPLETE（退出码 1），不得判 HOST_OK：
    (1) --round-summary 0：服务端输出未出现 NEXUS-ROUND-SUMMARY（runProbes 未在
        harness 窗口内收尾，nexus-report.json 可能整份缺失或只含部分槽位）；
    (2) 计划模组集中 ABSENT_FROM_REPORT 占比 > 50%（严格大于；报告未落盘或仅
        写出少数工件）。
  实证（SA-3.4）：4 个 forge 槽位因 180s×4+240s > 900s 探测窗口被杀 -> 空报告
  -> ABSENT_FROM_REPORT ×4，旧实现把 rank(-1) 静默折叠成 CLIENT_ONLY 并判
  HOST_OK。本判定位于 BASE-VERSION 之后、全部下游证据判定（真实客户端 GUI /
  GUI 注入 / 客户端模组失败）之前：探测未完成 = 本轮没有产出可判定的服务端
  证据，下游证据不能证明宿主 OK；各证据面仍照常记账（realClientGui / guiProof /
  jointCounts），只是不决定 verdict。占比恰为 50% 不触发（留给 per-mod 判定面）。

V9.6 红线 1（GUI 特征日志，与 master_test_runner_v8.sh 同构）：
  stage/gui/gui.out 必须含 Env=CLIENT / [NEXUS-GUI-PROOF] / "Mixin applied to"
  / 注入成功标记——任一缺失即 HOST_GUI_INJECTION_MISSING（--gui-ok=0 同判）。

V9.7 红线 1（真实客户端 GUI，SA-1.4）：桩 TitleScreen 验证不能证明真实混淆客户端
  菜单出现。runner [2b-A] 主轨 real_client_gui_test.sh 产出 real_client_gui.json，
  judge 双通道复验：runner 退出码 == 0 且 JSON verdict == PASS 且四断言独立成立
  ——(1) proof==1（[NEXUS-GUI-PROOF]）(2) screenshot==1 且 shotBytes>50000
  (3) fatalMarkers==0（VerifyError/APPLICATION_ERROR）(4) crashReports==0；
  JSON 缺失 = 无证据 = 未验证。任一不满足即 HOST_REAL_CLIENT_GUI_FAILED。
  真实客户端输出 gui_real/real_client_gui.out 与 gui_real/game/crash-reports 同时
  纳入下方负面门禁扫描面。

V9.6 红线 3（负面断言零容忍，与 master_test_runner_v8.sh 同构）：
  任何客户端/GUI 槽位输出出现 VerifyError 或 APPLICATION_ERROR，或被测实例
  crash-reports 目录非空 -> 宿主判 HOST_NEGATIVE_GATE，且退出码非 0。
  （服务端 nexus-loader.log / run.out 中的 per-mod FAILED_DIAGNOSED 诊断串
  属 per-mod 判定计数面，不在槽位级门禁 grep 面。）

退出码：0 = HOST_OK；10 = 负面门禁触发；1 = 其他非 HOST_OK 判定
（含 HOST_PROBE_INCOMPLETE）；64 = plan 缺失。
"""
import argparse
import glob
import json
import os
import re
import sys
import zipfile
from datetime import datetime

# R3-1（R2-11 REQUEST 落地）：特征日志字面量契约单一来源
# （scripts/gate_literals.sh，经同目录 gate_literals.py 解析；旧内联
# GUI_PROOF_MARKERS / NEG_PATTERNS 拷贝移除，固定字符串语义不变）
import gate_literals as gates

VERDICT_RANK = {
    "FUNCTIONAL_VERIFIED": 6,
    "NEXUS_LOADED": 5,
    "HOST_LOADED": 4,           # HOST_DELEGATED 的日志 label
    "HOST_DELEGATED": 4,
    "RECOGNIZED_ISOLATED": 3,
    "ISOLATED_PROBED": 2,
    "ISOLATED_TIMEOUT": 1,
    "TIMEOUT": 1,
    "FAILED_DIAGNOSED": 0,
    "UNREADABLE": 0,
    "ABSENT_FROM_REPORT": -1,
}
RECOGNIZED = VERDICT_RANK["RECOGNIZED_ISOLATED"]

# BASE-VERSION 行（NexusKernel.java:958 "BASE-VERSION: <v> (from <src>)"）：
# R3-1 改契约字面前缀 re.escape 拼接（仅捕获组保留正则；同构 aggregate_v8.py）
BASE_LINE = re.compile(re.escape(gates.BASE_VERSION_PREFIX)
                       + r"([^\s(]+)\s*\(from\s+([^)]*)\)")
# BASE-VERSION 逐条证据行（NexusKernel.java:962）
BASE_EVIDENCE = re.compile(re.escape(gates.BASE_VERSION_EVIDENCE) + r":\s*(.+)")
# 客户端 harness 判定行（ClientHarness.java:109 "CLIENT-HARNESS verdict=<label>"）
CLIENT_VERDICT_LINE = re.compile(re.escape(gates.CLIENT_VERDICT_PREFIX) + r"([A-Z_]+)")

# V9.6 红线 3：负面门禁模式（槽位输出出现即零容忍 FAILED）→ 契约 NEGATIVE_MARKERS
NEG_PATTERNS = gates.NEGATIVE_MARKERS
# V9.6 红线 1：GUI 特征日志（与 master_test_runner_v8.sh 同构；任一缺失即
# HOST_GUI_INJECTION_MISSING）→ 契约 GUI_PROOF_MARKERS
GUI_PROOF_MARKERS = gates.GUI_PROOF_MARKERS

# V9.7 红线 1（SA-1.4）：真实混淆客户端 GUI 验证产物（real_client_gui_test.sh --work）
REAL_GUI_JSON = "real_client_gui.json"       # 结构化判定（verdict/proof/screenshot/...）
REAL_GUI_OUT = "real_client_gui.out"         # 真实客户端全量 stdout/stderr（负面扫描面）
REAL_GUI_DIR = "gui_real"                    # runner [2b-A] 工作目录（stage 相对）
REAL_GUI_MIN_SHOT_BYTES = 50000              # 截图下限（与 real_client_gui_test.sh 同值）

# SA-5.9（SA-3.4 REQUEST #2）：ABSENT_FROM_REPORT 占比阈值——严格大于即探测未完成
# （恰好 50% 不触发，交给 per-mod 判定面；> 50% 说明报告大半未产出，不是模组失败）
ABSENT_INCOMPLETE_RATIO = 0.5

# ---- Round 7 SA-7.8：RCON 子命令验收（(a) 类 FUNCTIONAL 旁证；SA-4.9 / SA-6.14 同口径）----
RCON_LOG = "rcon.log"                             # runner [1-RCON] 产出（stage 相对；verify_round --dir 同读）
RCON_SEPARATOR = "-" * 60                         # rcon_client.py:164 命令段分隔线
RCON_SUMMARY_LINE = re.compile(r"^RCON-SUMMARY sent=(\d+) received=(\d+)\s*$", re.M)  # rcon_client.py:171
RCON_NO_RESPONSE = re.compile(r"^!!! (?:NO RESPONSE|SEND FAILED): '(.*)'\s*$")  # rcon_client.py:157/167
# 否定响应文案 -> 单 token code（verify_round.RCON_NEGATIVE_BODIES 同集；契约两条经 gate_literals，
# 其余为 rcon_client 空响应占位 / vanilla 权限拒绝 / Brigadier 语法错误 / executor 异常包装）。
# 任何否定文案在场即不是证据（SA-6.14 否决权：响应面有文案就不启用旁证）。
RCON_NEGATIVE_BODIES = (
    (gates.RCON_UNKNOWN_INCOMPLETE, "UNKNOWN"),
    (gates.RCON_UNKNOWN_COMMAND, "UNKNOWN"),
    ("(empty response)", "EMPTY"),
    ("you do not have permission to perform this command", "DENIED"),
    ("Incorrect argument for command", "SYNTAX"),
    ("An internal error occurred whilst executing this command", "ERROR"),
    ("An unexpected error occurred", "ERROR"),
)
EVIDENCE_RCON = "[EVIDENCE:rcon]"                   # mods[i].functionalEvidence（verify_round verdict 列同 token）
UNVERIFIED_RCON = "[UNVERIFIED:rcon]"               # FUNCTIONAL_VERIFIED 标签无 RCON 旁证（不降级，仅引用）
RCON_KERNEL_OWNER = "nexus-loader"                  # nexus-verify 归属（内核 HostCommandBridge.registerNexusVerify）
# runner rcon_probe_cmds 固定前缀（会话 sanity / 内核验收），不计插件证据：即使某插件 plugin.yml
# 也声明同名命令（EssentialsX-2.20.1 注册 list 覆盖 vanilla），vanilla list 响应也不是该插件的
# executor 输出——归属强制 list->None / nexus-verify->nexus-loader，不查 plugin.yml。
RCON_FIXED_CMDS = {"list": None, "nexus-verify": RCON_KERNEL_OWNER}


def rank(label):
    return VERDICT_RANK.get(label, -1)


def read_text(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except Exception:
        return ""


def load_json(path):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return None


def server_artifacts(stage):
    """服务端 per-mod 判定：nexus-report.json artifacts 以 file 名为键。"""
    report = load_json(os.path.join(stage, "nexus-report.json")) or {}
    return {a.get("file"): a for a in report.get("artifacts", [])}


def base_version_assert(stage, expected):
    """BASE-VERSION 抓取 + 断言。返回 assert 记录（写进结果 JSON）。"""
    logs = read_text(os.path.join(stage, "nexus-loader.log"))
    logs += "\n" + read_text(os.path.join(stage, "server", "run.out"))
    m = BASE_LINE.search(logs)
    evidence = BASE_EVIDENCE.findall(logs)[:16]
    if not m:
        return dict(expected=expected, detected=None, source=None, assertOk=False,
                    failure="BASE-VERSION 行缺失（VersionDetector 未输出或服务端未启动完成）",
                    evidence=evidence)
    detected, source = m.group(1).strip(), m.group(2).strip()
    ok = detected.lower() not in ("unknown", "unresolved", "") and detected == expected
    rec = dict(expected=expected, detected=detected, source=source, assertOk=ok,
               evidence=evidence)
    if not ok:
        rec["failure"] = ("检测值 %r != 宿主真实版本 %r%s"
                          % (detected, expected,
                             "（且不得为 unknown/unresolved）"
                             if detected.lower() in ("unknown", "unresolved") else ""))
    return rec


def client_results(stage):
    """客户端 per-mod 结果。stage/client/NN/{mod.txt,harness.out,
    client-harness-report.json} -> {file: record}。"""
    out = {}
    for d in sorted(glob.glob(os.path.join(stage, "client", "*"))):
        if not os.path.isdir(d):
            continue
        mod_txt = read_text(os.path.join(d, "mod.txt")).strip()
        report = load_json(os.path.join(d, "client-harness-report.json"))
        harness_out = read_text(os.path.join(d, "harness.out"))
        fname = (report or {}).get("mod") or mod_txt
        if not fname:
            continue
        verdict = (report or {}).get("verdict")
        if not verdict:
            vm = CLIENT_VERDICT_LINE.search(harness_out)
            verdict = vm.group(1) if vm else None
        env_client = ((report or {}).get("env") == "client"
                      or gates.CLIENT_ENV_LINE in harness_out
                      or gates.SIDE_DETECTION_CLIENT in harness_out)
        exit_txt = read_text(os.path.join(d, "exit.code")).strip()
        try:
            exit_code = int(exit_txt) if exit_txt != "" else None
        except ValueError:
            exit_code = None
        # V9.6 红线 3：槽位输出含 VerifyError / APPLICATION_ERROR -> 一律 crashed
        neg_hit = [p for p in NEG_PATTERNS if p in harness_out]
        crashed = (not env_client) or (verdict is None) or bool(neg_hit)
        out[fname] = dict(
            file=fname, verdict=verdict if verdict else "NO_VERDICT",
            exitCode=exit_code, envClient=env_client, crashed=crashed,
            negativeGateHit=neg_hit,
            diagnostic=(report or {}).get("diagnostic") or "",
            harnessDir=os.path.relpath(d, stage),
        )
    return out


def negative_gate_scan(stage):
    """V9.6 红线 3：负面断言零容忍扫描。

    扫描面：GUI 槽位（stage/gui/gui.out）、真实客户端 GUI 主轨（V9.7：
    stage/gui_real/real_client_gui.out，与 real_client_gui_test.sh 的 FATALS grep
    同文件同模式）、客户端槽位（stage/client/NN/harness.out）、被测实例
    crash-reports 目录（server / client / gui / gui_real/game / client/NN）。
    服务端 nexus-loader.log / run.out 中的 per-mod FAILED_DIAGNOSED 诊断串
    （含 VerifyError 字样）属判定计数面（joint_verdict / verify_round），
    不在槽位级门禁 grep 面（与 master_test_runner_v8.sh 轮末复扫同构）。

    返回 (reasons, slot_hits)：reasons 为原因列表；slot_hits 为 {槽位: [命中]}。"""
    reasons, slot_hits = [], {}

    def hit(slot, why):
        reasons.append("%s: %s" % (slot, why))
        slot_hits.setdefault(slot, []).append(why)

    gui_out = read_text(os.path.join(stage, "gui", "gui.out"))
    for bad in NEG_PATTERNS:
        if bad in gui_out:
            hit("gui", bad + " in gui.out")
    # V9.7 红线 1/3：真实客户端主轨输出同属槽位级门禁面（崩溃零容忍）
    real_out_path = os.path.join(stage, REAL_GUI_DIR, REAL_GUI_OUT)
    if os.path.isfile(real_out_path):
        real_out = read_text(real_out_path)
        for bad in NEG_PATTERNS:
            if bad in real_out:
                hit(REAL_GUI_DIR, bad + " in " + REAL_GUI_OUT)
    for d in sorted(glob.glob(os.path.join(stage, "client", "*"))):
        if not os.path.isdir(d):
            continue
        harness_out = read_text(os.path.join(d, "harness.out"))
        # V9.7 R3：per-mod 诊断面过滤（与 master_test_runner_v8 轮末复扫同构）——
        # "CLIENT-HARNESS diagnostic=<mod类> -> classload failed: [VERIFY] ..." 是
        # 该模组在隔离舱内的判定计数面（verdict 已记 FAILED），不是宿主崩溃；
        # 宿主级 VerifyError（无 per-mod 诊断前缀）仍然零容忍。
        for line in harness_out.splitlines():
            # per-mod 诊断面（verdict 已记 FAILED/CLIENT_FAIL）：五种前缀形态
            if ("CLIENT-HARNESS diagnostic=" in line or "NEXUS-MOD" in line
                    or "[FORGE] mod=" in line or "[FORGE] bus=" in line
                    or "[BUKKIT] stage=" in line
                    or "classload failed:" in line):
                continue
            for bad in NEG_PATTERNS:
                if bad in line:
                    hit(os.path.relpath(d, stage), bad + " in harness.out")
    crash_dirs = [os.path.join(stage, "server", "crash-reports"),
                  os.path.join(stage, "client", "crash-reports"),
                  os.path.join(stage, "gui", "crash-reports"),
                  # V9.7：真实客户端 --work 目录下的 game/（real_client_gui_test.sh GAME_DIR）
                  os.path.join(stage, REAL_GUI_DIR, "game", "crash-reports")]
    crash_dirs += glob.glob(os.path.join(stage, "client", "*", "crash-reports"))
    for cr in crash_dirs:
        try:
            entries = os.listdir(cr) if os.path.isdir(cr) else []
        except OSError:
            entries = []
        if entries:
            hit(os.path.relpath(cr, stage),
                "crash-reports non-empty (%d files)" % len(entries))
    return reasons, slot_hits


def gui_proof_scan(stage):
    """V9.6 红线 1：GUI 特征日志独立断言（不信任 --gui-ok 单一通道）。

    stage/gui/gui.out 缺失，或缺少任一特征标记
    （Env=CLIENT / [NEXUS-GUI-PROOF] / "Mixin applied to" / 注入成功标记），
    均视为 GUI 注入无行为级证据 -> HOST_GUI_INJECTION_MISSING。
    返回 (assertOk, missingMarkers)。"""
    gui_out = read_text(os.path.join(stage, "gui", "gui.out"))
    if not gui_out:
        return False, ["stage/gui/gui.out missing (GUI verify JVM never ran)"]
    missing = [m for m in GUI_PROOF_MARKERS if m not in gui_out]
    return (not missing), missing


def real_client_gui_assert(stage, json_path, runner_rc):
    """V9.7 红线 1（SA-1.4）：真实混淆客户端 GUI 验证判定合入联合判定。

    双通道不信任单一来源：runner 通道（real_client_gui_test.sh 退出码）+ 独立读取
    real_client_gui.json 复验红线 1 四断言——
      (1) proof == 1        [NEXUS-GUI-PROOF] 特征日志出现
      (2) screenshot == 1 且 shotBytes > 50000   真实截图（Xvfb 帧缓冲 -> PNG）
      (3) fatalMarkers == 0 客户端输出无 VerifyError / APPLICATION_ERROR
      (4) crashReports == 0 crash-reports/ 为空
    且 verdict 字段必须为 PASS。JSON 缺失/不可读 = 无证据 = 未验证（assertOk=False）。
    返回记录 dict（原样写入结果 JSON 的 realClientGui 字段；failures 列空即通过）。"""
    path = json_path or os.path.join(stage, REAL_GUI_DIR, REAL_GUI_JSON)
    try:
        rc = int(runner_rc)
    except (TypeError, ValueError):
        rc = None
    rec = dict(json=path, present=False, runnerExitCode=rc, verdict=None,
               proof=None, screenshot=None, shotBytes=None, crashReports=None,
               fatalMarkers=None, mixinAppliedFoF=None, targetMissing=None,
               elapsedSec=None, reason=None, minShotBytes=REAL_GUI_MIN_SHOT_BYTES,
               failures=[], assertOk=False)
    data = load_json(path)
    if not isinstance(data, dict):
        rec["failures"].append("%s 缺失或不可读（真实客户端 GUI 主轨未产出判定 = 未验证）"
                               % (path if json_path else REAL_GUI_DIR + "/" + REAL_GUI_JSON))
        return rec
    rec["present"] = True
    for k in ("verdict", "proof", "screenshot", "shotBytes", "crashReports",
              "fatalMarkers", "mixinAppliedFoF", "targetMissing", "elapsedSec",
              "reason"):
        rec[k] = data.get(k)
    if rc != 0:
        rec["failures"].append("runner 通道：real_client_gui_test.sh 退出码 %r != 0" % runner_rc)
    if data.get("verdict") != "PASS":
        rec["failures"].append("verdict=%r != PASS%s"
                               % (data.get("verdict"),
                                  "（%s）" % data["reason"] if data.get("reason") else ""))
    if data.get("proof") != 1:
        rec["failures"].append("红线1(1) [NEXUS-GUI-PROOF] 特征日志缺失（proof=%r）"
                               % data.get("proof"))
    shot = data.get("shotBytes")
    if data.get("screenshot") != 1 or not isinstance(shot, int) \
            or shot <= REAL_GUI_MIN_SHOT_BYTES:
        rec["failures"].append("红线1(2) 真实截图缺失或 <=%d 字节（screenshot=%r shotBytes=%r）"
                               % (REAL_GUI_MIN_SHOT_BYTES, data.get("screenshot"), shot))
    if data.get("fatalMarkers") != 0:
        rec["failures"].append("红线1(3) VerifyError/APPLICATION_ERROR 标记存在（fatalMarkers=%r）"
                               % data.get("fatalMarkers"))
    if data.get("crashReports") != 0:
        rec["failures"].append("红线1(4) crash-reports/ 非空（crashReports=%r）"
                               % data.get("crashReports"))
    rec["assertOk"] = not rec["failures"]
    return rec


def joint_verdict(server_crash, client_crash, srv_rank, cli_rank):
    if server_crash and client_crash:
        return "BOTH_FAIL"
    if server_crash:
        return "SERVER_FAIL"
    if client_crash:
        return "CLIENT_FAIL"
    if srv_rank >= RECOGNIZED and cli_rank >= RECOGNIZED:
        return "DUAL_OK"
    if srv_rank >= RECOGNIZED:
        return "SERVER_ONLY"
    if cli_rank >= RECOGNIZED:
        return "CLIENT_ONLY"
    return "BOTH_FAIL"


def count_by(seq):
    counts = {}
    for v in seq:
        counts[v] = counts.get(v, 0) + 1
    return dict(sorted(counts.items(), key=lambda kv: -kv[1]))


def probe_completeness(modset, arts, round_summary):
    """SA-5.9（SA-3.4 REQUEST #2）：服务端探测完成度判定（区别于模组失败）。

    两种"探测未完成"形态，任一命中即 incomplete=True（宿主 -> HOST_PROBE_INCOMPLETE）：
      (1) round_summary != "1"：runner 未抓到 NEXUS-ROUND-SUMMARY（服务端探测未在
          窗口内收尾；nexus-report.json 可能整份缺失或只含部分槽位）；
      (2) ABSENT_FROM_REPORT 占比 > ABSENT_INCOMPLETE_RATIO（严格大于）：计划模组
          集中过半数槽位在服务端报告无判定（报告未落盘 / 仅写出少数工件）。
          "无判定" = 报告无该 file 的 artifact，或 artifact 缺/空 verdict。
    modset 为空时占比按 0 计（plan 缺失由 main 的 64 退出码兜底）。
    返回记录 dict（原样写入结果 JSON 的 probeCompleteness 字段）。"""
    total = len(modset)
    absent = [m["file"] for m in modset
              if not (arts.get(m["file"]) or {}).get("verdict")]
    ratio = (len(absent) / total) if total else 0.0
    reasons = []
    if round_summary != "1":
        reasons.append("%s 未出现（--round-summary=%s）：服务端探测未在窗口内收尾，"
                       "nexus-report.json 可能缺失或仅含部分槽位"
                       % (gates.ROUND_SUMMARY, round_summary))
    if ratio > ABSENT_INCOMPLETE_RATIO:
        shown = ", ".join(absent[:8]) + (" …" if len(absent) > 8 else "")
        reasons.append("ABSENT_FROM_REPORT 占比 %.1f%% > %d%%（%d/%d 槽服务端无判定）：%s"
                       % (ratio * 100, int(ABSENT_INCOMPLETE_RATIO * 100),
                          len(absent), total, shown))
    return dict(roundSummary=round_summary == "1", totalMods=total,
                absentCount=len(absent), absentFiles=absent,
                absentRatio=round(ratio, 4), threshold=ABSENT_INCOMPLETE_RATIO,
                incomplete=bool(reasons), reasons=reasons)


# ---------------------------------------------------------------- Round 7 SA-7.8 RCON 旁证
def rcon_plugin_commands(jar_path):
    """jar 根 plugin.yml commands: 一级键列表（与 runner rcon_probe_cmds 同口径）。

    内核 HostCommandBridge.registerLiteral 只注册 cmd.getName()（plugin.yml commands: 键），
    aliases 不注册——'lp' 不在注册面，'luckperms' 才是。容忍 2/4 空格缩进与注释行；
    流式 {} 写法不解析（返回空）。任何读取异常 -> []。"""
    try:
        with zipfile.ZipFile(jar_path) as z:
            if "plugin.yml" not in z.namelist():
                return []
            txt = z.read("plugin.yml").decode("utf-8", "replace")
    except Exception:
        return []
    cmds, in_cmds, indent = [], False, None
    for line in txt.splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if not line[0].isspace():
            in_cmds = line.rstrip() == "commands:"
            indent = None
            continue
        if not in_cmds:
            continue
        cur = len(line) - len(line.lstrip())
        if indent is None:
            indent = cur
        if cur == indent:
            m = re.match(r"^[A-Za-z0-9_.\-]+(?=\s*:)", line.strip())
            if m:
                cmds.append(m.group(0))
    return cmds


def rcon_command_owners(stage):
    """<stage>/{mods,plugins}/*.jar plugin.yml commands: 键 -> jar 文件名（命令归属表）。
    返回 (owners, plugin_jars)：plugin_jars = 含 plugin.yml 的 jar 文件名集合（Bukkit 插件面，
    含零命令插件——RCON 通道对其适用但无命令可发）。"""
    owners, plugin_jars = {}, set()
    for d in ("mods", "plugins"):
        for jp in sorted(glob.glob(os.path.join(stage, d, "*.jar"))):
            if not rcon_has_plugin_yml(jp):
                continue
            plugin_jars.add(os.path.basename(jp))
            for c in rcon_plugin_commands(jp):
                owners.setdefault(c, os.path.basename(jp))
    return owners, plugin_jars


def rcon_has_plugin_yml(jar_path):
    try:
        with zipfile.ZipFile(jar_path) as z:
            return "plugin.yml" in z.namelist()
    except Exception:
        return False


def rcon_segments(text):
    """rcon.log -> [(cmd, body, code)]，按 rcon_client.py 输出格式分段。

    '>>> <cmd>' 回显行起段，60 个 '-' 分隔线 / 下一回显 / EOF 止段；响应体 = 段内其余行。
    '!!! NO RESPONSE: <cmd>' / '!!! SEND FAILED: <cmd>'（客户端诊断行，traceback 之后）记
    code=NONE（回显缺失，与 verify_round --dir 同词汇）。同一命令多次出现时首次为准
    （verify_round._rcon_cmd_code 同构）。"""
    segs, cmd, body = [], None, []
    for line in text.splitlines():
        if line.startswith(gates.RCON_ECHO_PREFIX):
            if cmd is not None:
                segs.append((cmd, "\n".join(body)))
            cmd, body = line[len(gates.RCON_ECHO_PREFIX):].strip(), []
        elif cmd is not None and line == RCON_SEPARATOR:
            segs.append((cmd, "\n".join(body)))
            cmd, body = None, []
        elif cmd is not None:
            body.append(line)
        else:
            m = RCON_NO_RESPONSE.match(line)
            if m:
                segs.append((m.group(1), None))
    if cmd is not None:
        segs.append((cmd, "\n".join(body)))
    return [(c, b, "NONE" if b is None else rcon_body_code(b)) for c, b in segs]


def rcon_body_code(body):
    """响应体分类：OK / UNKNOWN / EMPTY / DENIED / SYNTAX / ERROR（verify_round._rcon_code 同词汇）。"""
    if not body.strip():
        return "EMPTY"
    for lit, code in RCON_NEGATIVE_BODIES:
        if lit in body:
            return code
    return "OK"


def rcon_evidence_scan(stage, log_path, runner_rc):
    """SA-7.8：读 <stage>/rcon.log，分段分类 + 命令归属 -> 宿主证据面 rconProbe。

    sessionOk：runner 通道退出码（--rcon-probe-rc，缺省 None）与日志 RCON-SUMMARY 行
    （rcon_client.py SA-6.12 契约 sent=N received=M）双通道——任一通道明确失败即 False；
    日志缺失 -> present=False / sessionOk=None（缺席 ≠ 会话失败：runner 未发探针或会话
    未建立），证据面全空但不改判定链。"""
    path = log_path or os.path.join(stage, RCON_LOG)
    try:
        rc = int(runner_rc) if runner_rc not in (None, "") else None
    except (TypeError, ValueError):
        rc = None
    rec = dict(log=path, present=False, runnerExitCode=rc, summaryLine=False,
               sent=None, received=None, sessionOk=False, commands=[],
               evidenceCount=0, ownersWithEvidence=[], pluginJars=[], kernelVerify=None)
    text = read_text(path)
    if not text:
        rec["failure"] = "%s 缺失或为空（runner 未发 RCON 探针或会话未建立——Bukkit 插件无 (a) 类证据）" % (
            path if log_path else RCON_LOG)
        rec["sessionOk"] = None   # 缺席 ≠ 会话失败（summary 只把 False 记入 rconSessionFailedHosts）
        rec["pluginJars"] = sorted(rcon_command_owners(stage)[1])
        return rec
    rec["present"] = True
    m = RCON_SUMMARY_LINE.search(text)
    if m:
        rec["summaryLine"] = True
        rec["sent"], rec["received"] = int(m.group(1)), int(m.group(2))
    owners, plugin_jars = rcon_command_owners(stage)
    rec["pluginJars"] = sorted(plugin_jars)
    for cmd, body, code in rcon_segments(text):
        name = cmd.split()[0] if cmd.split() else cmd
        # 固定前缀只按完整命令精确匹配（裸 "list" / "nexus-verify"）；"list version" 之类
        # 子命令形态仍按 plugin.yml 归属（可能是某插件自己声明的 list 命令）
        owner = RCON_FIXED_CMDS[cmd] if cmd in RCON_FIXED_CMDS else owners.get(name)
        entry = dict(cmd=cmd, code=code, owner=owner)
        rec["commands"].append(entry)
        if name == "nexus-verify":
            rec["kernelVerify"] = code
    # 证据计数只算插件归属的 OK 命令（vanilla list / 内核 nexus-verify 不计插件证据）
    rec["evidenceCount"] = sum(1 for e in rec["commands"]
                                if e["code"] == "OK" and e["owner"] in plugin_jars)
    rec["ownersWithEvidence"] = sorted({e["owner"] for e in rec["commands"]
                                         if e["code"] == "OK" and e["owner"] in plugin_jars})
    # 会话判定：runner 退出码 / SUMMARY 行双通道（任一明确失败即 False；皆缺席亦 False）
    if rc is not None and rc != 0:
        rec["sessionOk"] = False
        rec["failure"] = "runner 通道：rcon_client.py 退出码 %d != 0" % rc
    elif rec["summaryLine"]:
        rec["sessionOk"] = rec["sent"] > 0 and rec["received"] == rec["sent"]
    else:
        rec["sessionOk"] = False
        rec["failure"] = "RCON-SUMMARY 行缺失（rcon_client.py 未正常收尾或旧版客户端）"
    return rec


def rcon_mod_reference(rec, fname, srv_verdict):
    """per-mod RCON 证据与 FUNCTIONAL_VERIFIED 判定引用。

    返回 (rconEvidence, rconCode, functionalEvidence)：
      rconEvidence {'cmd','code'} 该 jar 任一命令 OK（首个 OK）；否则 None
      rconCode      该 jar 命令的最好分类（OK > 首个非 NONE 否定 code > NONE；无命令=NONE）
      functionalEvidence  Bukkit 插件（plugin.yml 在场）且 FUNCTIONAL_VERIFIED：
                        [EVIDENCE:rcon] / [UNVERIFIED:rcon]；非 Bukkit 或其他 verdict -> None"""
    codes = [e for e in rec.get("commands", []) if e.get("owner") == fname]
    ok = next((e for e in codes if e["code"] == "OK"), None)
    ref = None
    if srv_verdict == "FUNCTIONAL_VERIFIED" and fname in (rec.get("pluginJars") or []):
        ref = EVIDENCE_RCON if ok else UNVERIFIED_RCON
    if ok:
        return dict(cmd=ok["cmd"], code="OK"), "OK", ref
    neg = next((e for e in codes if e["code"] != "NONE"), None)
    return None, (neg["code"] if neg else "NONE"), ref


def main():
    ap = argparse.ArgumentParser(description="双端联合判定 + 结果 JSON")
    ap.add_argument("--host", required=True)
    ap.add_argument("--stage", required=True)
    ap.add_argument("--plan", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--server-done", default="1", choices=["0", "1"])
    ap.add_argument("--round-summary", default="0", choices=["0", "1"])
    ap.add_argument("--stopped-clean", default="1", choices=["0", "1"])
    # V9.2：F3 GUI 注入行为级证据（0 = 未检测到强制标记）
    ap.add_argument("--gui-ok", default="1", choices=["0", "1"])
    # V9.7 红线 1（SA-1.4）：真实混淆客户端 GUI 验证（runner [2b-A] 主轨双通道）
    ap.add_argument("--real-client-gui-json", default=None,
                    help="real_client_gui_test.sh 判定 JSON（缺省 <stage>/gui_real/real_client_gui.json）")
    ap.add_argument("--real-client-gui-rc", default="0",
                    help="runner 通道：real_client_gui_test.sh 退出码（0=PASS）")
    # Round 7 SA-7.8：RCON 子命令验收（(a) 类 FUNCTIONAL 旁证；证据缺席不影响 verdict）
    ap.add_argument("--rcon-log", default=None,
                    help="runner [1-RCON] 产出的 rcon.log（缺省 <stage>/rcon.log）")
    ap.add_argument("--rcon-probe-rc", default=None,
                    help="runner 通道：rcon_client.py 退出码（0=全部响应；缺省仅按日志判定）")
    args = ap.parse_args()

    plan = load_json(args.plan) or {}
    modset = plan.get("modset", [])
    if not modset:
        print("FATAL: plan 无模组集（先运行 dual_end_plan.py）", file=sys.stderr)
        return 64

    server_crash = args.server_done != "1"
    arts = server_artifacts(args.stage)
    cli = client_results(args.stage)
    base = base_version_assert(args.stage, args.host)
    # V9.6 红线 3：负面门禁零容忍扫描（槽位输出 + crash-reports）
    neg_reasons, neg_slot_hits = negative_gate_scan(args.stage)
    # V9.6 红线 1：GUI 特征日志独立断言（与 --gui-ok 双通道）
    gui_ok, gui_missing = gui_proof_scan(args.stage)
    # V9.7 红线 1：真实客户端 GUI 判定合入（runner 退出码 + JSON 四断言双通道）
    real_gui = real_client_gui_assert(args.stage, args.real_client_gui_json,
                                      args.real_client_gui_rc)
    # SA-5.9（SA-3.4 REQUEST #2）：探测完成度（roundSummary / ABSENT_FROM_REPORT 占比）
    probe = probe_completeness(modset, arts, args.round_summary)
    # Round 7 SA-7.8：RCON 子命令验收旁证（stage/rcon.log 分段分类 + plugin.yml 命令归属；
    # 只记账不改判定链——证据缺席/会话失败不等于宿主失败）
    rcon = rcon_evidence_scan(args.stage, args.rcon_log, args.rcon_probe_rc)

    mods, joint_counts = [], {}
    func_total = func_rcon = 0
    for m in modset:
        fname = m["file"]
        srv = arts.get(fname) or {}
        srv_verdict = srv.get("verdict", "ABSENT_FROM_REPORT")
        c = cli.get(fname) or dict(file=fname, verdict="NO_VERDICT", crashed=True,
                                   envClient=False, exitCode=None, diagnostic="",
                                   harnessDir=None, negativeGateHit=[])
        cli_verdict = c["verdict"]
        j = joint_verdict(server_crash, c["crashed"],
                          rank(srv_verdict) if not server_crash else -1,
                          rank(cli_verdict))
        joint_counts[j] = joint_counts.get(j, 0) + 1
        # SA-7.8：与 server verdict 联合——FUNCTIONAL_VERIFIED 判定引用 [EVIDENCE:rcon] /
        # [UNVERIFIED:rcon]（仅 Bukkit 插件面；rconCode 为该 jar 命令的最好分类）
        rcon_ev, rcon_code, func_ref = rcon_mod_reference(rcon, fname, srv_verdict)
        if func_ref:
            func_total += 1
            func_rcon += 1 if func_ref == EVIDENCE_RCON else 0
        mods.append(dict(idx=m["idx"], file=fname, eco=m.get("eco"), mc=m.get("mc"),
                         serverVerdict=srv_verdict, clientVerdict=cli_verdict,
                         clientCrashed=c["crashed"],
                         negativeGateHit=c.get("negativeGateHit") or [],
                         rconCode=rcon_code, rconEvidence=rcon_ev,
                         functionalEvidence=func_ref,
                         joint=j))

    # 判定链（V9.6：负面门禁最高优先级，零容忍）
    if neg_reasons:
        host_verdict = "HOST_NEGATIVE_GATE"
    elif server_crash:
        host_verdict = "HOST_SERVER_CRASH"
    elif not base["assertOk"]:
        host_verdict = "HOST_BASE_VERSION_MISMATCH"
    elif probe["incomplete"]:
        # SA-5.9（SA-3.4 REQUEST #2）：探测未完成（roundSummary=false 或 ABSENT_FROM_REPORT
        # 占比 >50%）——本轮没有产出可判定的服务端证据，不是模组失败：不得把
        # ABSENT（rank -1）折叠成 CLIENT_ONLY 后判 HOST_OK，也不进入下游 GUI/客户端
        # 证据判定（探测未完成时它们不能证明宿主 OK；证据面仍照常记账）。退出码 1。
        host_verdict = "HOST_PROBE_INCOMPLETE"
    elif not real_gui["assertOk"]:
        # V9.7 红线 1：真实混淆客户端 GUI 无 PASS 证据（runner 退出码 != 0 / JSON 缺失
        # 或 verdict != PASS / 四断言任一不成立），不得判 HOST_OK（先于副轨桩判定）
        host_verdict = "HOST_REAL_CLIENT_GUI_FAILED"
    elif args.gui_ok == "0" or not gui_ok:
        # V9.2/V9.6 红线 1：F3 GUI 注入无行为级证据（--gui-ok 通道或 judge 独立
        # 特征日志断言失败），不得判 HOST_OK
        host_verdict = "HOST_GUI_INJECTION_MISSING"
    elif joint_counts.get("CLIENT_FAIL", 0) > 0 or joint_counts.get("BOTH_FAIL", 0) > 0:
        # V9.4 红线 3：客户端任一模组失败即宿主失败（旧实现仅记录，不影响 verdict）
        host_verdict = "HOST_CLIENT_FAILURES"
    else:
        host_verdict = "HOST_OK"

    result = dict(
        host=args.host,
        generatedAt=datetime.now().astimezone().isoformat(timespec="seconds"),
        slots=len(mods),
        modsetSource=plan.get("modsetSource"),
        loaderJar=plan.get("assets", {}).get("loaderJar", {}).get("path"),
        server=dict(
            reachedDone=args.server_done == "1",
            roundSummary=args.round_summary == "1",
            stoppedClean=args.stopped_clean == "1",
            baseVersion=base,
            verdictCounts=count_by((arts.get(m["file"]) or {}).get(
                "verdict", "ABSENT_FROM_REPORT") for m in modset),
            artifacts=[dict(file=m["file"],
                            verdict=(arts.get(m["file"]) or {}).get(
                                "verdict", "ABSENT_FROM_REPORT"),
                            diagnostic=(arts.get(m["file"]) or {}).get("diagnostic", ""))
                       for m in modset],
        ),
        client=dict(
            clientJar=plan.get("assets", {}).get("clientJar", {}).get("path"),
            perMod=[dict(file=m["file"],
                         **{k: v for k, v in cli.get(m["file"], dict(
                             verdict="NO_VERDICT", crashed=True, envClient=False,
                             exitCode=None, diagnostic="", harnessDir=None,
                             negativeGateHit=[])
                         ).items() if k != "file"})
                    for m in modset],
            verdictCounts=count_by((cli.get(m["file"]) or {}).get(
                "verdict", "NO_VERDICT") for m in modset),
        ),
        mods=mods,
        jointCounts=count_by(m["joint"] for m in mods),
        baseVersionAssertOk=base["assertOk"],
        # V9.6 红线 1+3：负面门禁与 GUI 特征日志断言证据面
        negativeGate=dict(tripped=bool(neg_reasons), reasons=neg_reasons,
                          slotHits=neg_slot_hits),
        guiProof=dict(runnerFlagOk=args.gui_ok == "1", assertOk=gui_ok,
                      missingMarkers=gui_missing),
        # SA-5.9：探测完成度证据面（roundSummary / ABSENT_FROM_REPORT 占比 / 阈值）
        probeCompleteness=probe,
        # V9.7 红线 1：真实混淆客户端 GUI 验证证据面（runner [2b-A] 主轨双通道）
        realClientGui=real_gui,
        # Round 7 SA-7.8：RCON 子命令验收证据面（runner [1-RCON] -> stage/rcon.log 独立复验）
        rconProbe=rcon,
        functionalVerified=dict(total=func_total, withRconEvidence=func_rcon,
                                unverified=func_total - func_rcon),
        verdict=host_verdict,
    )

    os.makedirs(args.out, exist_ok=True)
    host_file = os.path.join(args.out, "dual_%s.json" % args.host)
    with open(host_file, "w", encoding="utf-8") as f:
        json.dump(result, f, indent=1, ensure_ascii=False)

    # ---------- 全量重建 summary.json（对齐 master_v8_summary.json 风格） ----------
    per_host, base_asserts = {}, {}
    dist_srv, dist_cli, joint_all = {}, {}, {}
    for hf in sorted(glob.glob(os.path.join(args.out, "dual_*.json"))):
        r = load_json(hf)
        if not r:
            continue
        h = r["host"]
        jc = r.get("jointCounts", {})
        per_host[h] = dict(jointCounts=jc,
                          dualOkRate=round(jc.get("DUAL_OK", 0) / max(1, r["slots"]), 4),
                          hostVerdict=r["verdict"],
                          serverDone=r["server"]["reachedDone"],
                          roundSummary=r["server"]["roundSummary"],
                          baseVersion=r["server"]["baseVersion"]["detected"],
                          negativeGateTripped=bool(r.get("negativeGate", {}).get("tripped")),
                          guiProofOk=bool(r.get("guiProof", {}).get("assertOk")),
                          # V9.7：旧结果 JSON 无此字段 = 无真实客户端证据 -> False（不放行）
                          realClientGuiOk=bool((r.get("realClientGui") or {}).get("assertOk")),
                          # SA-5.9：旧结果 JSON 无此字段 = 当时未判定 -> False（仅展示面）
                          probeIncomplete=bool((r.get("probeCompleteness") or {})
                                               .get("incomplete")),
                          # SA-7.8：RCON 旁证计数（旧结果 JSON 无此字段 = 当时未发探针 -> 0/None）
                          rconEvidenceCount=(r.get("rconProbe") or {}).get("evidenceCount", 0),
                          rconSessionOk=(r.get("rconProbe") or {}).get("sessionOk"),
                          functionalVerified=r.get("functionalVerified"))
        base_asserts[h] = dict(expected=r["server"]["baseVersion"]["expected"],
                               detected=r["server"]["baseVersion"]["detected"],
                               ok=r["server"]["baseVersion"]["assertOk"])
        for k, v in r["server"]["verdictCounts"].items():
            dist_srv[k] = dist_srv.get(k, 0) + v
        for k, v in r["client"]["verdictCounts"].items():
            dist_cli[k] = dist_cli.get(k, 0) + v
        for k, v in jc.items():
            joint_all[k] = joint_all.get(k, 0) + v

    hosts_sorted = sorted(per_host)
    total_mods = sum(v.get("slots", 0)
                     for h in hosts_sorted
                     for v in [load_json(os.path.join(
                         args.out, "dual_%s.json" % h)) or {}])
    summary = dict(
        generatedAt=datetime.now().astimezone().isoformat(timespec="seconds"),
        hosts=len(hosts_sorted),
        hostList=hosts_sorted,
        slotsPerHost=plan.get("slotsPerHost"),
        totalMods=total_mods,
        dualOk=joint_all.get("DUAL_OK", 0),
        serverOnly=joint_all.get("SERVER_ONLY", 0),
        clientFail=joint_all.get("CLIENT_FAIL", 0),
        jointCounts=joint_all,
        baseVersionAsserts=base_asserts,
        negativeGateHosts=sorted(
            h for h, p in per_host.items() if p.get("negativeGateTripped")),
        guiProofMissingHosts=sorted(
            h for h, p in per_host.items() if not p.get("guiProofOk", True)),
        realClientGuiFailedHosts=sorted(
            h for h, p in per_host.items() if not p.get("realClientGuiOk")),
        probeIncompleteHosts=sorted(
            h for h, p in per_host.items() if p.get("probeIncomplete")),
        # SA-7.8：RCON 旁证汇总（有证据宿主 / 会话失败宿主；旧结果 JSON 不在集合内）
        rconEvidenceHosts=sorted(
            h for h, p in per_host.items() if (p.get("rconEvidenceCount") or 0) > 0),
        rconSessionFailedHosts=sorted(
            h for h, p in per_host.items() if p.get("rconSessionOk") is False),
        perHost=per_host,
        verdictDistribution=dict(server=dist_srv, client=dist_cli),
    )
    with open(os.path.join(args.out, "summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=1, ensure_ascii=False)

    # ---------- 控制台 ----------
    print("host %s: %s | BASE-VERSION %s (期望 %s) assert=%s"
          % (args.host, host_verdict, base["detected"], base["expected"],
             "PASS" if base["assertOk"] else "FAIL"))
    for m in mods:
        print("  [%02d] %-46s server=%-18s client=%-18s -> %s%s%s"
              % (m["idx"], m["file"], m["serverVerdict"], m["clientVerdict"], m["joint"],
                 " [NEG-GATE HIT: %s]" % ",".join(m["negativeGateHit"])
                 if m["negativeGateHit"] else "",
                 # SA-7.8：FUNCTIONAL_VERIFIED（Bukkit）判定引用 + 该 jar 命令的 RCON 分类
                 (" %s rcon=%s" % (m["functionalEvidence"], m["rconCode"]))
                 if m.get("functionalEvidence") else ""))
    print("joint: %s" % json.dumps(result["jointCounts"], ensure_ascii=False))
    if not gui_ok:
        print("GUI-PROOF: MISSING %s (runner --gui-ok=%s)"
              % (gui_missing, args.gui_ok))
    # V9.7 红线 1：真实客户端 GUI 判定行（runner [2b-A] 主轨双通道复验结果）
    if real_gui["assertOk"]:
        print("REAL-CLIENT-GUI: PASS (runnerRc=%s verdict=%s proof=%s shotBytes=%s "
              "fatalMarkers=%s crashReports=%s)"
              % (real_gui["runnerExitCode"], real_gui["verdict"], real_gui["proof"],
                 real_gui["shotBytes"], real_gui["fatalMarkers"], real_gui["crashReports"]))
    else:
        print("REAL-CLIENT-GUI: FAIL (%s)" % "; ".join(real_gui["failures"]))
    # SA-5.9：探测完成度摘要行（roundSummary / ABSENT_FROM_REPORT 占比）
    if probe["incomplete"]:
        print("PROBE-COMPLETENESS: INCOMPLETE (%s)" % "; ".join(probe["reasons"]))
    else:
        print("PROBE-COMPLETENESS: OK (roundSummary=%s absent=%d/%d)"
              % (probe["roundSummary"], probe["absentCount"], probe["totalMods"]))
    # Round 7 SA-7.8：RCON 子命令验收摘要行（与 runner 的 RCON-PROBE: 行同前缀，便于 grep；
    # 旁证只记账，不改 verdict——缺席/会话失败/全部否定文案均不零容忍）
    if not rcon["present"]:
        print("RCON-PROBE: ABSENT (%s)" % rcon.get("failure"))
    elif not rcon["sessionOk"]:
        print("RCON-PROBE: SESSION-FAILED (rc=%s sent=%s received=%s cmds=%d evidence=%d; %s)"
              % (rcon["runnerExitCode"], rcon["sent"], rcon["received"],
                 len(rcon["commands"]), rcon["evidenceCount"], rcon.get("failure")))
    elif rcon["evidenceCount"] > 0:
        print("RCON-PROBE: EVIDENCE (rc=%s sent=%s received=%s cmds=%d evidence=%d owners=%s "
              "kernelVerify=%s)"
              % (rcon["runnerExitCode"], rcon["sent"], rcon["received"],
                 len(rcon["commands"]), rcon["evidenceCount"],
                 ",".join(rcon["ownersWithEvidence"]), rcon["kernelVerify"]))
    else:
        print("RCON-PROBE: NO-EVIDENCE (rc=%s sent=%s received=%s cmds=%d 全部 EMPTY/否定文案; "
              "kernelVerify=%s plugins=%s)"
              % (rcon["runnerExitCode"], rcon["sent"], rcon["received"],
                 len(rcon["commands"]), rcon["kernelVerify"],
                 ",".join(rcon["pluginJars"]) or "-"))
    print("FUNCTIONAL-EVIDENCE rcon=%d/%d (FUNCTIONAL_VERIFIED x Bukkit 判定引用："
          "%s=%d %s=%d; SA-7.8)"
          % (result["functionalVerified"]["withRconEvidence"], result["functionalVerified"]["total"],
             EVIDENCE_RCON, result["functionalVerified"]["withRconEvidence"],
             UNVERIFIED_RCON, result["functionalVerified"]["unverified"]))
    # V9.6 红线 3：负面门禁摘要行（与 master_test_runner_v8.sh 同构；
    # R3-1 改契约字面量，输出与旧内联逐字一致）
    if neg_reasons:
        print("%s (%s)" % (gates.NEGATIVE_GATE_TRIPPED_PREFIX, "; ".join(neg_reasons)))
    else:
        print(gates.NEGATIVE_GATE_OK)
    # V9.6 红线 3/红线 5：任何 FAILED 判定非零退出（负面门禁专用退出码 10；
    # 旧实现恒 return 0，judge 层从未反馈失败——宽松分支投递修正）
    if host_verdict != "HOST_OK":
        return 10 if neg_reasons else 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
