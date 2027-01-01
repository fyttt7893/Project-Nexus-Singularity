#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gate_literals.py — python 侧验收特征日志字面量契约（R2-11 单一来源）。

单一来源说明：所有特征字面量只定义在 scripts/gate_literals.sh（LIT_NAME='value'
纯赋值行）；本模块在 import 时解析该文件，bash/python 双侧共享同一份契约，
不存在第二份拷贝（防漂移）。消费方一律固定字符串匹配：
  - python：``literal in text`` / 正则必须 ``re.escape(literal)`` 后再拼接元语法；
  - bash：``grep -qF "$LIT_X"``（方括号等元字符不得走 ERE）。

用法（同目录脚本直接 import）:
    import gate_literals as gates
    if gates.VERIFY_ERROR in text: ...
    if not all(m in text for m in gates.GUI_PROOF_MARKERS): ...

自检（干跑，不启动游戏）:
    python3 scripts/gate_literals.py --check
"""

import os
import re
import sys

_SH_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gate_literals.sh")

# 行格式严格限定：LIT_<NAME>='<value>'（值内无单引号；行尾可附 # 注释）。
# 注意 ([^']*) 会原样保留尾随空格（BASE-VERSION:  / >>>  等契约依赖它）。
_LINE_RE = re.compile(r"^LIT_([A-Z0-9_]+)='([^']*)'[ \t]*(?:#.*)?$")


def _parse_sh(path):
    literals = {}
    malformed = []
    with open(path, encoding="utf-8") as f:
        for ln, raw in enumerate(f, 1):
            line = raw.rstrip("\n")
            if not line.startswith("LIT_"):
                continue
            m = _LINE_RE.match(line)
            if not m:
                malformed.append((ln, line))
                continue
            if m.group(1) in literals:
                malformed.append((ln, "duplicate LIT_%s" % m.group(1)))
                continue
            literals[m.group(1)] = m.group(2)
    if malformed:
        raise RuntimeError(
            "gate_literals.sh 存在无法解析/重复的 LIT_ 行: %r（契约文件损坏）" % malformed)
    return literals


try:
    LITERALS = _parse_sh(_SH_PATH)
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
LOADED_SUCCESSFULLY_PREFIX = _lit("LOADED_SUCCESSFULLY_PREFIX")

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

# ---------- 组合列表（与 gate_literals.sh 同名数组一致） ----------
# GUI 槽位 4 标记（顺序与 master_test_runner_v8.sh / dual_end_judge.py 同构）
GUI_PROOF_MARKERS = (ENV_CLIENT, F3_GUI_INJECTED, GUI_PROOF, MIXIN_APPLIED)
# 负面门禁标记（任一出现即零容忍 FAILED）
NEGATIVE_MARKERS = (VERIFY_ERROR, APPLICATION_ERROR)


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


def _selfcheck():
    """契约自检：最小集齐全、非空、无空值/重复、组合列表一致。"""
    problems = []
    for name in CORE_CONTRACT:
        if name not in LITERALS:
            problems.append("缺少核心契约 LIT_%s" % name)
        elif not LITERALS[name]:
            problems.append("LIT_%s 为空串" % name)
    for name, val in LITERALS.items():
        if not val:
            problems.append("LIT_%s 为空串" % name)
    if len(GUI_PROOF_MARKERS) != 4:
        problems.append("GUI_PROOF_MARKERS 应为 4 标记，实际 %d" % len(GUI_PROOF_MARKERS))
    if len(NEGATIVE_MARKERS) != 2:
        problems.append("NEGATIVE_MARKERS 应为 2 标记，实际 %d" % len(NEGATIVE_MARKERS))
    if GUI_PROOF_MARKERS != (ENV_CLIENT, F3_GUI_INJECTED, GUI_PROOF, MIXIN_APPLIED):
        problems.append("GUI_PROOF_MARKERS 组成与核心字面量不一致")
    if NEGATIVE_MARKERS != (VERIFY_ERROR, APPLICATION_ERROR):
        problems.append("NEGATIVE_MARKERS 组成与核心字面量不一致")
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
              "NEGATIVE_MARKERS=%d)" % (len(LITERALS), len(GUI_PROOF_MARKERS),
                                        len(NEGATIVE_MARKERS)))
        return 0
    # 默认 dump：按 LIT_NAME=value 打印（供人工比对/下游调试）
    for name in sorted(LITERALS):
        print("LIT_%s=%s" % (name, LITERALS[name]))
    return 0


if __name__ == "__main__":
    sys.exit(_main(sys.argv[1:]))
