#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gate_literals.py — python 侧验收特征日志字面量契约（R2-11 单一来源）。

单一来源说明：所有特征字面量只定义在 scripts/gate_literals.sh（LIT_NAME='value'
纯赋值行；值内单引号用 bash 惯用法 '"'"' 内嵌，本模块解析还原）；本模块在
import 时解析该文件，bash/python 双侧共享同一份契约，
不存在第二份拷贝（防漂移）。消费方一律固定字符串匹配：
  - python：``literal in text`` / 正则必须 ``re.escape(literal)`` 后再拼接元语法；
  - bash：``grep -qF "$LIT_X"``（方括号等元字符不得走 ERE）。

用法（同目录脚本直接 import）:
    import gate_literals as gates
    if gates.VERIFY_ERROR in text: ...
    if not all(m in text for m in gates.GUI_PROOF_MARKERS): ...

自检（干跑，不启动游戏）:
    python3 scripts/gate_literals.py --check
    bash scripts/gate_literals.sh --check   # R3-14：委托本模块（此前静默 exit 0 假绿）

--check 语义（R3-14 SA-3.14 扩展，三面一致，任一失败即 exit 1）:
  1. 契约内部：最小集齐全/非空/无重复；组合列表 bash 数组 <-> python 元组同构。
  2. 双向锚点（脚本断言 <-> 代码输出）：ANCHORS 登记的字面量必须在产出方
     （打印该串的 Java/脚本）与断言方（grep -qF / assertIn 消费）文件中逐字出现；
     Java 侧按运行时类名拼接的整串（如 "Mixin applied to fof"）以 base 前缀锚定。
  3. 派生关系：REAL_CLIENT_GUI_PASS/FAIL 必须以 REAL_CLIENT_GUI_LINE_PREFIX 开头
     （runner 以 grep -q '^REAL-CLIENT-GUI:' 判定终态行是否产出）。
"""

import os
import re
import sys

_SH_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gate_literals.sh")

# 行格式严格限定：LIT_<NAME>='<value>'（行尾可附 # 注释）。
# 注意 ([^']*) 会原样保留尾随空格（BASE-VERSION:  / >>>  等契约依赖它）。
# R8-9：值内单引号允许以 bash 标准惯用法 '"'"' 内嵌（如 RCON dispatch 行的 label
# 左引号）；解析时还原为单个 '，bash source 语义与 python 侧一致。
_SH_SQ_ESCAPE = "'\"'\"'"      # 源文件字面形态：' " ' " '（5 字符）
_LINE_RE = re.compile(
    r"^LIT_([A-Z0-9_]+)='((?:[^']|'\"'\"')*)'[ \t]*(?:#.*)?$")
# 组合列表行格式：NAME=("$LIT_A" "$LIT_B" ...)（元素必须全部是 $LIT_ 引用，禁止裸字面量
# 第二份拷贝；python 侧同名元组须同序同构，--check 校验）。
_ARRAY_RE = re.compile(r'^([A-Z][A-Z0-9_]*)=\((.*)\)[ \t]*(?:#.*)?$')
_ARRAY_ITEM_RE = re.compile(r'"\$LIT_([A-Z0-9_]+)"')
_ARRAY_QUOTED_RE = re.compile(r'"[^"]*"')


def _parse_sh(path):
    literals = {}
    arrays = {}
    malformed = []
    with open(path, encoding="utf-8") as f:
        for ln, raw in enumerate(f, 1):
            line = raw.rstrip("\n")
            if line.startswith("LIT_"):
                m = _LINE_RE.match(line)
                if not m:
                    malformed.append((ln, line))
                    continue
                if m.group(1) in literals:
                    malformed.append((ln, "duplicate LIT_%s" % m.group(1)))
                    continue
                literals[m.group(1)] = m.group(2).replace(_SH_SQ_ESCAPE, "'")
                continue
            m = _ARRAY_RE.match(line)
            if m:
                items = _ARRAY_ITEM_RE.findall(m.group(2))
                if not items or len(items) != len(_ARRAY_QUOTED_RE.findall(m.group(2))):
                    malformed.append((ln, "array %s 含非 $LIT_ 元素" % m.group(1)))
                    continue
                if m.group(1) in arrays:
                    malformed.append((ln, "duplicate array %s" % m.group(1)))
                    continue
                arrays[m.group(1)] = tuple(items)
    if malformed:
        raise RuntimeError(
            "gate_literals.sh 存在无法解析/重复的 LIT_ 行: %r（契约文件损坏）" % malformed)
    return literals, arrays


try:
    LITERALS, ARRAYS = _parse_sh(_SH_PATH)
except OSError as e:
    raise RuntimeError(
        "缺少契约文件 %s（gate_literals.py 必须与 gate_literals.sh 同目录分发）: %s"
        % (_SH_PATH, e))


def _lit(name):
    """取契约字面量；缺失即尽早失败（宁可 loudly fail 也不静默用旧串）。"""
    try:
        return LITERALS[name]
    except KeyError:
        raise RuntimeError(
            "gate_literals.sh 缺少 LIT_%s 定义（契约文件被改动/不完整）" % name)


# ---------- V9.6 核心契约 ----------
GUI_PROOF = _lit("GUI_PROOF")                      # [NEXUS-GUI-PROOF]
MIXIN_APPLIED = _lit("MIXIN_APPLIED")              # Mixin applied to
ENV_CLIENT = _lit("ENV_CLIENT")                    # Env=CLIENT
F3_GUI_INJECTED = _lit("F3_GUI_INJECTED")           # F3 GUI: TitleScreen init() injected successfully
BASE_VERSION_PREFIX = _lit("BASE_VERSION_PREFIX")  # BASE-VERSION:  （值须与宿主精确相等）
NEGATIVE_GATE = _lit("NEGATIVE_GATE")              # NEGATIVE-GATE
NEGATIVE_GATE_LINE_PREFIX = _lit("NEGATIVE_GATE_LINE_PREFIX")   # NEGATIVE-GATE:
NEGATIVE_GATE_OK = _lit("NEGATIVE_GATE_OK")                    # NEGATIVE-GATE: OK
NEGATIVE_GATE_TRIPPED_PREFIX = _lit("NEGATIVE_GATE_TRIPPED_PREFIX")  # NEGATIVE-GATE: TRIPPED
NEGATIVE_GATE_FATAL = _lit("NEGATIVE_GATE_FATAL")  # [NEGATIVE-GATE]

VERIFY_ERROR = _lit("VERIFY_ERROR")                # 负面：零容忍
APPLICATION_ERROR = _lit("APPLICATION_ERROR")     # 负面：零容忍

# ---------- acceptance_v8.sh 侧 ----------
SERVER_DONE = _lit("SERVER_DONE")
SIDE_DETECTION = _lit("SIDE_DETECTION")
LAUNCH_ARG_EVIDENCE = _lit("LAUNCH_ARG_EVIDENCE")
BASE_GAME_VERSION_PREFIX = _lit("BASE_GAME_VERSION_PREFIX")
ENV_STANDALONE = _lit("ENV_STANDALONE")
F11_TRANSPILER = _lit("F11_TRANSPILER")
F12_OPENGL_BRIDGE = _lit("F12_OPENGL_BRIDGE")
F12_GL_MATRIX = _lit("F12_GL_MATRIX")          # [F12-GL-MATRIX]（自检 main 证据行，R3-1）
PRESENCE_MIXINS = _lit("PRESENCE_MIXINS")
BASE_VERSION_EVIDENCE = _lit("BASE_VERSION_EVIDENCE")
SPOOF_NAME_OK = _lit("SPOOF_NAME_OK")

# ---------- verify_round.py 侧 ----------
RCON_ECHO_PREFIX = _lit("RCON_ECHO_PREFIX")
RCON_UNKNOWN_INCOMPLETE = _lit("RCON_UNKNOWN_INCOMPLETE")
RCON_UNKNOWN_COMMAND = _lit("RCON_UNKNOWN_COMMAND")
# per-mod 成功装载日志前缀（NexusKernel.java:421/464 "Loaded successfully: <file>"）
LOADED_SUCCESSFULLY_PREFIX = _lit("LOADED_SUCCESSFULLY_PREFIX")

# ---------- R8-9（SA-8.9）RCON/dispatch 契约（SA-6.14/7.14 REQUEST 落地） ----------
RCON_SUMMARY_PREFIX = _lit("RCON_SUMMARY_PREFIX")            # RCON-SUMMARY sent=（会话汇总行前缀）
RCON_NO_RESPONSE_MARK = _lit("RCON_NO_RESPONSE_MARK")        # !!! NO RESPONSE: （逐命令失败诊断）
RCON_SEND_FAILED_MARK = _lit("RCON_SEND_FAILED_MARK")        # !!! SEND FAILED: （逐命令失败诊断）
RCON_DISPATCH_PREFIX = _lit("RCON_DISPATCH_PREFIX")          # BukkitKernel dispatch: '（内核分发行前缀）
RCON_DISPATCH_RESULT_PREFIX = _lit("RCON_DISPATCH_RESULT_PREFIX")  # .onCommand = （结果段基础前缀）
RCON_DISPATCH_TRUE = _lit("RCON_DISPATCH_TRUE")              # .onCommand = true（dispatch 旁证整串）

# ---------- master_test_runner_v8.sh / dual_end_judge.py 侧（R3-1 接入） ----------
ROUND_SUMMARY = _lit("ROUND_SUMMARY")              # NEXUS-ROUND-SUMMARY
NET_STATUS_JSON = _lit("NET_STATUS_JSON")          # STATUS_JSON=
NET_EVIDENCE = _lit("NET_EVIDENCE")                # NET_EVIDENCE（仅展示面）
NET_LOGIN_EVIDENCE = _lit("NET_LOGIN_EVIDENCE")    # LOGIN_EVIDENCE=
NET_NEXUS_HANDSHAKE = _lit("NET_NEXUS_HANDSHAKE")  # NEXUS_HANDSHAKE=
CLIENT_VERDICT_PREFIX = _lit("CLIENT_VERDICT_PREFIX")  # CLIENT-HARNESS verdict=
CLIENT_ENV_LINE = _lit("CLIENT_ENV_LINE")          # CLIENT-HARNESS env=client
SIDE_DETECTION_CLIENT = _lit("SIDE_DETECTION_CLIENT")  # SIDE-DETECTION-CONFIRMED: env=client

# ---------- R9-14（SA-9.11）no-done 分级记账侧（master no-done 段 / verify_round.py） ----------
RESOURCE_WARN = _lit("RESOURCE_WARN")              # NEXUS-RESOURCE-WARN（R8-11 看门狗）
RESOURCE_DIAG = _lit("RESOURCE_DIAG")              # NEXUS-RESOURCE-DIAG（R8-11 全线程栈 dump）

# ---------- V9.7 真实客户端断言链（R3-14 SA-3.14 接入；Round 2 新增字面量） ----------
REAL_CLIENT_GUI_LINE_PREFIX = _lit("REAL_CLIENT_GUI_LINE_PREFIX")  # REAL-CLIENT-GUI:（终态行行首；runner grep 锚）
REAL_CLIENT_GUI_PASS = _lit("REAL_CLIENT_GUI_PASS")    # REAL-CLIENT-GUI: PASS（real_client_gui_test.sh / dual_end_judge.py 输出）
REAL_CLIENT_GUI_FAIL = _lit("REAL_CLIENT_GUI_FAIL")    # REAL-CLIENT-GUI: FAIL（同上 + runner 合成行）
NEXUS_TITLE_MIXIN = _lit("NEXUS_TITLE_MIXIN")          # [NEXUS-TITLE-MIXIN]（SA-1.2 版本化处理器旁证行）
MIXIN_APPLIED_FOF = _lit("MIXIN_APPLIED_FOF")          # Mixin applied to fof（MixinSupport 输出整串；MIXIN_APPLIED 的 fof 特化）
VERSIONED_REFMAP = _lit("VERSIONED_REFMAP")            # versioned refmap（TitleScreenConfigPlugin 输出）

# ---------- 组合列表（与 gate_literals.sh 同名数组一致；--check 校验同构） ----------
# GUI 槽位 4 标记（顺序与 master_test_runner_v8.sh / dual_end_judge.py 同构）
GUI_PROOF_MARKERS = (ENV_CLIENT, F3_GUI_INJECTED, GUI_PROOF, MIXIN_APPLIED)
# 负面门禁标记（任一出现即零容忍 FAILED）
NEGATIVE_MARKERS = (VERIFY_ERROR, APPLICATION_ERROR)
# 真实客户端 GUI 终态判定行族（互斥：同现即矛盾；均以 REAL_CLIENT_GUI_LINE_PREFIX 为行首）
REAL_CLIENT_GUI_VERDICTS = (REAL_CLIENT_GUI_PASS, REAL_CLIENT_GUI_FAIL)

# ---------- R3-14 双向锚点（脚本断言 <-> 代码输出；--check 逐字核验） ----------
# 路径相对仓库根（scripts/..）。语义：
#   producers = 实际打印该字面量的代码/脚本；asserters = 对该字面量做 grep -qF / assertIn
#   消费的脚本。--check 要求字面量在两侧每个文件中逐字出现（任一侧漂移即 FAIL）。
#   base     = 派生项的基础契约名：Java 侧按运行时类名拼接（"[NEXUS] Mixin applied to " + fof），
#              源码不可能逐字含整串 -> 产出方改核基础前缀，并要求本字面量 startswith 基础值。
#   asserters 允许为空（旁证/人工证据行），但须在注释写明消费面。
_TITLE_MIXIN_SOURCES = tuple(
    "src/nexus/mixin/client/titlescreen/MixinTitleScreen_%s.java" % v
    for v in ("V1_16_5", "V1_18_2", "V1_20_4", "V1_21_1", "V24W06A"))
ANCHORS = {
    # 终态行行首：real_client_gui_test.sh echo <-> dual_end_test_runner.sh grep -q '^REAL-CLIENT-GUI:'
    "REAL_CLIENT_GUI_LINE_PREFIX": dict(
        producers=("scripts/real_client_gui_test.sh",),
        asserters=("scripts/dual_end_test_runner.sh",)),
    # 通过终态行：real_client_gui_test.sh:178 / dual_end_judge.py:554 <-> test_dual_judge.py:289 assertIn
    "REAL_CLIENT_GUI_PASS": dict(
        producers=("scripts/real_client_gui_test.sh", "scripts/dual_end_judge.py"),
        asserters=("scripts/test_dual_judge.py",)),
    # 失败终态行：real_client_gui_test.sh:49 / dual_end_judge.py:559 / runner:787 合成 <-> test_dual_judge.py:296
    "REAL_CLIENT_GUI_FAIL": dict(
        producers=("scripts/real_client_gui_test.sh", "scripts/dual_end_judge.py",
                   "scripts/dual_end_test_runner.sh"),
        asserters=("scripts/test_dual_judge.py",)),
    # SA-1.2 旁证行：5 个版本化处理器 println；无脚本硬断言（主路径 mojmap mixin + IRemapper，
    # 版本化处理器门控 skip，R2 PASS 日志 0 命中）——见 progress/round_3_agent_14.md REQUESTS
    "NEXUS_TITLE_MIXIN": dict(
        producers=_TITLE_MIXIN_SOURCES,
        asserters=()),
    # fof 织入证据整串：MixinSupport.java:600 "[NEXUS] Mixin applied to " + 运行时类名
    # <-> real_client_gui_test.sh:155/175 grep -c 断言 + code_review.sh [8/8] G2 静态核验
    "MIXIN_APPLIED_FOF": dict(
        base="MIXIN_APPLIED",
        producers=("src/nexus/mixin/MixinSupport.java",),
        asserters=("scripts/real_client_gui_test.sh", "scripts/code_review.sh")),
    # 版本化 refmap 选中行：TitleScreenConfigPlugin.java:54；人工证据面（docs/real_client_gui_proof.md
    # §8.6），无脚本硬断言
    "VERSIONED_REFMAP": dict(
        producers=("src/nexus/mixin/TitleScreenConfigPlugin.java",),
        asserters=()),
    # ---- R8-9（SA-8.9）RCON/dispatch 契约（SA-6.14/7.14 REQUEST）双向锚点 ----
    # 会话汇总行前缀：rcon_client.py:136/171 print <-> verify_round.py:259 RCON_SUMMARY_RE /
    # dual_end_judge.py:178 RCON_SUMMARY_LINE（received<sent → 会话不完整）
    "RCON_SUMMARY_PREFIX": dict(
        producers=("scripts/rcon_client.py",),
        asserters=("scripts/verify_round.py", "scripts/dual_end_judge.py")),
    # 逐命令失败诊断行：rcon_client.py:167 print <-> verify_round.py:261 失败标记（%r 单引号）/
    # dual_end_judge.py:179 RCON_NO_RESPONSE（与 SEND FAILED 共用正则交替分支）
    "RCON_NO_RESPONSE_MARK": dict(
        producers=("scripts/rcon_client.py",),
        asserters=("scripts/verify_round.py", "scripts/dual_end_judge.py")),
    "RCON_SEND_FAILED_MARK": dict(
        producers=("scripts/rcon_client.py",),
        asserters=("scripts/verify_round.py", "scripts/dual_end_judge.py")),
    # 内核分发行前缀（含 label 左引号）：BukkitKernel.java:1122 NexusLogger.info <->
    # verify_round.py:249 RCON_DISPATCH_PREFIX（re.escape(prefix + cmd) 精确匹配）
    "RCON_DISPATCH_PREFIX": dict(
        producers=("src/nexus/bukkit/BukkitKernel.java",),
        asserters=("scripts/verify_round.py",)),
    # dispatch 成功整串：BukkitKernel.java:1123 ".onCommand = " + 运行时布尔拼接（源码不可逐字
    # 含整串）-> 产出方按基础前缀 RCON_DISPATCH_RESULT_PREFIX 锚定；断言方
    # verify_round.py:250 RCON_DISPATCH_TRUE_RE（仅 = true 计数）
    "RCON_DISPATCH_TRUE": dict(
        base="RCON_DISPATCH_RESULT_PREFIX",
        producers=("src/nexus/bukkit/BukkitKernel.java",),
        asserters=("scripts/verify_round.py",)),
}


# ---------- 固定字符串匹配助手（替代 grep -q / grep -qE） ----------
def contains_any(text, markers=NEGATIVE_MARKERS):
    """固定字符串匹配：text 含任一 marker 即 True（等价 grep -qE 'a|b' 且无正则歧义）。"""
    return any(m in text for m in markers)


def first_hit(text, markers=NEGATIVE_MARKERS):
    """返回命中的第一个 marker（无命中返回 None），便于失败信息指名道姓。"""
    for m in markers:
        if m in text:
            return m
    return None


def missing_markers(text, markers=GUI_PROOF_MARKERS):
    """返回 text 中缺失的 marker 列表（GUI 证明扫描等正向断言用）。"""
    return [m for m in markers if m not in text]


# 契约最小集（R1-4 定锚；--check 据此校验完整性）
CORE_CONTRACT = (
    "GUI_PROOF", "MIXIN_APPLIED", "ENV_CLIENT", "BASE_VERSION_PREFIX",
    "NEGATIVE_GATE", "VERIFY_ERROR", "APPLICATION_ERROR",
)
# R3-14 真实客户端断言链最小集（--check 校验完整性 + 双向锚点）
REAL_CLIENT_CONTRACT = (
    "REAL_CLIENT_GUI_LINE_PREFIX", "REAL_CLIENT_GUI_PASS", "REAL_CLIENT_GUI_FAIL",
    "NEXUS_TITLE_MIXIN", "MIXIN_APPLIED_FOF", "VERSIONED_REFMAP",
)
# R8-9 RCON/dispatch 契约最小集（SA-6.14/7.14 REQUEST；--check 校验完整性 + 双向锚点）
RCON_DISPATCH_CONTRACT = (
    "RCON_SUMMARY_PREFIX", "RCON_NO_RESPONSE_MARK", "RCON_SEND_FAILED_MARK",
    "RCON_DISPATCH_PREFIX", "RCON_DISPATCH_RESULT_PREFIX", "RCON_DISPATCH_TRUE",
)
_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def _read_text(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return None


def _anchor_problems():
    """双向锚点核验：产出方/断言方文件逐字含契约字面量（base 派生项产出方核基础前缀）。"""
    problems = []
    for name, spec in ANCHORS.items():
        if name not in LITERALS:
            problems.append("ANCHORS 引用了不存在的契约 LIT_%s" % name)
            continue
        value = LITERALS[name]
        producer_needle = value
        base = spec.get("base")
        if base:
            if base not in LITERALS:
                problems.append("ANCHORS[%s] 的 base LIT_%s 不存在" % (name, base))
                continue
            if not value.startswith(LITERALS[base]):
                problems.append("LIT_%s=%r 不以基础前缀 LIT_%s=%r 开头（派生关系断裂）"
                                % (name, value, base, LITERALS[base]))
            producer_needle = LITERALS[base]
        if not spec["producers"]:
            problems.append("ANCHORS[%s] 未登记产出方锚点" % name)
        for role, files, needle in (("产出方", spec["producers"], producer_needle),
                                    ("断言方", spec["asserters"], value)):
            for rel in files:
                text = _read_text(os.path.join(_ROOT, rel))
                if text is None:
                    problems.append("LIT_%s 的%s锚点文件缺失: %s" % (name, role, rel))
                elif needle not in text:
                    problems.append("LIT_%s=%r 未在%s逐字出现（契约漂移）: %s"
                                    % (name, needle, role, rel))
    return problems


def _selfcheck():
    """契约自检：最小集齐全、非空、无空值/重复、组合列表 bash<->python 同构、双向锚点一致。"""
    problems = []
    for name in CORE_CONTRACT + REAL_CLIENT_CONTRACT + RCON_DISPATCH_CONTRACT:
        if name not in LITERALS:
            problems.append("缺少核心契约 LIT_%s" % name)
        elif not LITERALS[name]:
            problems.append("LIT_%s 为空串" % name)
    for name, val in LITERALS.items():
        if not val:
            problems.append("LIT_%s 为空串" % name)
    # 组合列表：bash 数组（$LIT_ 引用序列）与 python 元组同序同构（R3-14 泛化，原两段硬编码比对）
    for name, py_tuple in (("GUI_PROOF_MARKERS", GUI_PROOF_MARKERS),
                           ("NEGATIVE_MARKERS", NEGATIVE_MARKERS),
                           ("REAL_CLIENT_GUI_VERDICTS", REAL_CLIENT_GUI_VERDICTS)):
        sh_items = ARRAYS.get(name)
        if sh_items is None:
            problems.append("gate_literals.sh 缺少数组 %s" % name)
            continue
        try:
            sh_values = tuple(_lit(n) for n in sh_items)
        except RuntimeError as e:
            problems.append("数组 %s: %s" % (name, e))
            continue
        if sh_values != py_tuple:
            problems.append("%s bash 数组与 python 元组不同构: %r vs %r" % (name, sh_values, py_tuple))
    if len(GUI_PROOF_MARKERS) != 4:
        problems.append("GUI_PROOF_MARKERS 应为 4 标记，实际 %d" % len(GUI_PROOF_MARKERS))
    if len(NEGATIVE_MARKERS) != 2:
        problems.append("NEGATIVE_MARKERS 应为 2 标记，实际 %d" % len(NEGATIVE_MARKERS))
    if GUI_PROOF_MARKERS != (ENV_CLIENT, F3_GUI_INJECTED, GUI_PROOF, MIXIN_APPLIED):
        problems.append("GUI_PROOF_MARKERS 组成与核心字面量不一致")
    if NEGATIVE_MARKERS != (VERIFY_ERROR, APPLICATION_ERROR):
        problems.append("NEGATIVE_MARKERS 组成与核心字面量不一致")
    # 派生关系：终态判定行必须以行首前缀开头（runner grep -q '^REAL-CLIENT-GUI:' 的命中前提）
    for v in REAL_CLIENT_GUI_VERDICTS:
        if not v.startswith(REAL_CLIENT_GUI_LINE_PREFIX):
            problems.append("终态行 %r 不以行首前缀 %r 开头" % (v, REAL_CLIENT_GUI_LINE_PREFIX))
    problems.extend(_anchor_problems())
    return problems


def _main(argv):
    if "--check" in argv:
        problems = _selfcheck()
        if problems:
            print("gate_literals CHECK: FAIL")
            for p in problems:
                print("  - %s" % p)
            return 1
        print("gate_literals CHECK: OK (%d literals, GUI_PROOF_MARKERS=%d, "
              "NEGATIVE_MARKERS=%d, REAL_CLIENT_GUI_VERDICTS=%d, anchors=%d)"
              % (len(LITERALS), len(GUI_PROOF_MARKERS), len(NEGATIVE_MARKERS),
                 len(REAL_CLIENT_GUI_VERDICTS), len(ANCHORS)))
        return 0
    # 默认 dump：按 LIT_NAME=value 打印（供人工比对/下游调试），组合列表附后
    for name in sorted(LITERALS):
        print("LIT_%s=%s" % (name, LITERALS[name]))
    for name in sorted(ARRAYS):
        print("%s=(%s)" % (name, " ".join("$LIT_%s" % n for n in ARRAYS[name])))
    return 0


if __name__ == "__main__":
    sys.exit(_main(sys.argv[1:]))
