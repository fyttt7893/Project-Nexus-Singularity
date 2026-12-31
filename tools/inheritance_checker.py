#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""inheritance_checker.py — v9.1 继承链注入产物自洽性校验（T3-I 审查门禁位）.

输入（StubGenerator 继承链生成面，T3-A；全量重生成由主代理执行）：
  build/inheritance-map.properties  每行一条：FQCN=extends 目标[,目标...][;]
                                    [implements 目标[,目标...]]
                                    —— 与桩源码头注释
                                    `// v9.1 inheritance: extends X1 (evidence=N)
                                      implements I1 (evidence=M)` 同口径。
  build/inheritance-gaps.txt       未解继承 gap 清单（**只统计，不判失败**）。

map 行格式（宽松解析，等价形态均接受）：
    a.b.C=extends a.b.B
    a.b.C=extends a.b.B implements a.b.I1, a.b.I2
    a.b.C=super=a.b.B;ifaces=a.b.I1,a.b.I2        （k=v 形态）
    a.b.C=enum extends java.lang.Enum implements a.b.I   （首裸词 class/
                                    interface/enum/record 视为 kind 标记）
    a.b.C=a.b.B                                   （无关键字裸值 -> extends）
    括注（如 `(evidence=3)`）在解析前整体剔除；# / ! 前缀为注释行；
    重复键合并（extends/implements 求并集，kind 后者覆盖）——按重复统计不判失败。

检查项（任一命中 → 问题，exit 1）：
  CYCLE            extends 图有环。沿 extends 链做 3 色 DFS：灰节点重访即环；
                   单链深度上限 --max-steps（默认 1000）——"沿 extends 链走
                   ≤1000 步必须 terminate"，超限按不可终止报告。
  MISSING_EXTENDS  extends 目标不可解析：既不是 map 键、也不在 src/ 下有对应
                   源文件（含 $ 嵌套类逐段回退）、也不是 JDK 根类/前缀
                   （java./javax./jakarta./sun./com.sun.）。
  ENUM_IMPLEMENTS  implements 目标为 enum 形态：目标在 map 中且其条目 kind=enum、
                   或其 extends 直接指向 java.lang.Enum —— enum 不可被 implements。
                   implements 目标不在 map（外部接口/JDK 接口）→ 放行并计数
                   external_impl；在 map 且自身有 implements（接口证据，任务契约
                   的合法样例形态）→ 放行并计数 iface_evidence。

对 build/inheritance-gaps.txt：只统计非空非注释行数（gaps=N），绝不判失败；
文件缺失按 gaps=0 计并打 WARN（不判失败）。

exit code：0 = 自洽；1 = 自洽性问题（CYCLE / MISSING_EXTENDS / ENUM_IMPLEMENTS）；
2 = IO/用法错误（map 缺失/不可读等）。gap 统计永远不影响 exit code。

统计输出（stdout；末行 stats: {...} 供 verify_docs 复算解析）：
    inheritance_checker: map=... entries=7 extends_edges=8 implements_edges=5
    inheritance: classes=7, extends=8, implements=5, gaps=0
    inheritance_checker: OK / FAIL ...
--stats-out（默认 build/inheritance-stats.txt）写 JSON 统计（幂等）；
--no-stats 禁写（门禁/复算纯校验用）。

用法：
    python3 tools/inheritance_checker.py                       # 全默认（repo 根锚定）
    python3 tools/inheritance_checker.py --no-stats            # 纯校验
    python3 tools/inheritance_checker.py --map X --gaps Y --src-dir src --max-steps 1000
"""

import argparse
import json
import os
import re
import sys
import time
from datetime import datetime

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

JDK_ROOTS = {"java.lang.Object", "java.lang.Enum", "java.lang.Record"}
JDK_PREFIXES = ("java.", "javax.", "jakarta.", "sun.", "com.sun.")

KIND_WORDS = {"class", "interface", "enum", "record", "annotation"}
KEYWORDS_EXTENDS = {"extends", "super", "superclass"}
KEYWORDS_IMPL = {"implements", "ifaces", "interfaces"}
PAREN_RE = re.compile(r"\([^()]*\)")
FQCN_RE = re.compile(r"^[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*$")

WHITE, GRAY, BLACK = 0, 1, 2


class Entry(object):
    __slots__ = ("fqcn", "lineno", "kind", "extends", "implements")

    def __init__(self, fqcn, lineno):
        self.fqcn = fqcn
        self.lineno = lineno
        self.kind = None
        self.extends = []
        self.implements = []


def parse_value(value):
    """value -> (kind, extends_list, implements_list)。宽松多形态，见模块 docstring。"""
    kind = None
    v = PAREN_RE.sub(" ", value)          # 剔除括注 (evidence=N) 等
    v = re.sub(r"[;|]", " ", v)           # 分隔符归一
    extends, impl = [], []
    mode = None
    for tok in re.split(r"[\s,]+", v):
        if not tok:
            continue
        t = tok.strip()
        if not t:
            continue
        low = t.lower()
        # kind=<word> 显式标记
        m = re.match(r"^(?:kind|type)[=:](\w+)$", low)
        if m:
            kind = m.group(1)
            continue
        # super=Foo / ifaces=A,B 粘连形态（正则作用于原文，保留目标大小写）
        m = re.match(r"^(?:super|superclass|extends)[=:](.+)$", t, re.I)
        if m:
            mode = "extends"
            for x in re.split(r"[,\s]+", m.group(1)):
                if x:
                    extends.append(x)
            continue
        m = re.match(r"^(?:implements|ifaces|interfaces)[=:](.+)$", t, re.I)
        if m:
            mode = "impl"
            for x in re.split(r"[,\s]+", m.group(1)):
                if x:
                    impl.append(x)
            continue
        if low in KEYWORDS_EXTENDS:
            mode = "extends"
            continue
        if low in KEYWORDS_IMPL:
            mode = "impl"
            continue
        if low in KIND_WORDS:
            if kind is None:
                kind = low
            continue
        if not FQCN_RE.match(t):
            continue  # 非法 token 丢弃（统计口径见 parse 警告）
        if mode is None:
            mode = "extends"  # 无关键字裸值：按 properties 惯例视为超类
        (extends if mode == "extends" else impl).append(t)
    return kind, extends, impl


def load_map(path):
    """解析 properties -> (entries{fqcn:Entry}, duplicates, warns)。"""
    entries = {}
    duplicates = 0
    warns = []
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        for lineno, raw in enumerate(f, 1):
            line = raw.strip()
            if not line or line[0] in "#!":
                continue
            if "=" in line:
                key, value = line.split("=", 1)
            elif ":" in line:
                key, value = line.split(":", 1)
            else:
                warns.append("map:%d 无法解析（无 = / : 分隔）: %.80s" % (lineno, line))
                continue
            fqcn = key.strip()
            if not FQCN_RE.match(fqcn):
                warns.append("map:%d 键非 FQCN 形态: %r" % (lineno, fqcn))
                continue
            kind, extends, impl = parse_value(value)
            e = entries.get(fqcn)
            if e is None:
                e = Entry(fqcn, lineno)
                entries[fqcn] = e
            else:
                duplicates += 1
                warns.append("map:%d 重复键 %s（合并：extends/implements 并集）"
                             % (lineno, fqcn))
            if kind:
                e.kind = kind
            for t in extends:
                if t not in e.extends:
                    e.extends.append(t)
            for t in impl:
                if t not in e.implements:
                    e.implements.append(t)
    return entries, duplicates, warns


def src_candidates(fqcn, src_root):
    """FQCN -> src 下候选源文件路径（$ 嵌套逐段回退）。"""
    rel = fqcn.replace(".", "/")
    cands = [rel + ".java"]
    # Foo$Bar -> Foo.java（嵌套类也可能声明在外围文件内）
    while "$" in rel:
        rel = rel.rsplit("$", 1)[0]
        cands.append(rel + ".java")
    return [os.path.join(src_root, c) for c in cands]


def resolve_extends_target(target, entries, src_root):
    """返回 (状态, 描述)。状态：in_map/src_file/jdk_root/jdk_prefix/missing。"""
    if target in entries:
        return "in_map", "map 键"
    if target in JDK_ROOTS:
        return "jdk_root", "JDK 根类"
    if target.startswith(JDK_PREFIXES):
        return "jdk_prefix", "JDK 前缀（%s.*）" % target.split(".")[0] + "."
    for cand in src_candidates(target, src_root):
        if os.path.isfile(cand):
            return "src_file", "src/%s" % os.path.relpath(cand, src_root).replace(os.sep, "/")
    return "missing", "不在 map / src / JDK"


def is_enum_entry(e):
    """enum 形态判定：kind=enum 或 extends 直接指向 java.lang.Enum。"""
    if e.kind == "enum":
        return True
    for t in e.extends:
        if t == "java.lang.Enum" or t.startswith("java.lang.Enum"):
            return True
    return False


def analyze_extends_graph(entries, max_steps):
    """extends 图分析：3 色 DFS 查环 + 备忘录最长链深。

    返回 (problems, n_cycles, n_step_limit)。问题码：
      CYCLE       灰节点重访——环（沿环打印链）
      STEP_LIMIT  自某类沿 extends 链最长走行步数（边数）> max_steps——
                  "沿 extends 链走 ≤max_steps 步必须终止"被违反
    """
    problems = []
    n_cycles = 0
    n_step_limit = 0
    color = {}
    memo = {}  # node -> 从该类沿 extends 链的最长走行步数（边数）
    for start in sorted(entries):
        if color.get(start, WHITE) != WHITE:
            continue
        color[start] = GRAY
        path = [start]
        stack = [(start, 0)]
        while stack:
            u, i = stack[-1]
            outs = entries[u].extends
            if i < len(outs):
                stack[-1] = (u, i + 1)
                w = outs[i]
                c = color.get(w, WHITE)
                if c == GRAY:
                    # 环：path 中从 w 起的段
                    if w in path:
                        idx = path.index(w)
                        chain = " -> ".join(path[idx:] + [w])
                        problems.append(("CYCLE", chain))
                        n_cycles += 1
                elif c == WHITE and w in entries:
                    # 目标不在 map（外部/缺失）：链在此终止，
                    # 存在性由 MISSING_EXTENDS 检查把守
                    color[w] = GRAY
                    path.append(w)
                    stack.append((w, 0))
            else:
                color[u] = BLACK
                d = 0
                for w in outs:
                    if w in memo:
                        d = max(d, memo[w] + 1)
                    # 环边（对端尚无 memo）/缺失目标：不计入深度（环已单列报告）
                memo[u] = d
                path.pop()
                stack.pop()
    # 深度上限：自任一类沿链走行超 max_steps 步即违反"必须终止"
    deep = [u for u in sorted(memo) if memo[u] > max_steps]
    if deep:
        n_step_limit = len(deep)
        worst = max(deep, key=lambda u: memo[u])
        for u in deep[:5]:
            problems.append(("STEP_LIMIT",
                             "%s（自此类沿 extends 链最长 %d 步 > 上限 %d）示例：%s"
                             % (u, memo[u], max_steps,
                                _example_chain(worst, entries, memo, max_steps))))
    return problems, n_cycles, n_step_limit


def _example_chain(u, entries, memo, max_steps):
    """自 u 沿最长链贪心走 max_steps+1 步以内，打印示例链。"""
    chain = [u]
    cur = u
    for _ in range(max_steps + 1):
        best, best_d = None, -1
        for w in entries[cur].extends:
            if w in memo and memo[w] > best_d:
                best, best_d = w, memo[w]
        if best is None or best in chain:
            break
        chain.append(best)
        cur = best
    return " -> ".join(chain[:8]) + (" ...（%d 步）" % (len(chain) - 1)
                                     if len(chain) > 8 else "")


def count_gaps(path):
    """gap 文件：非空非注释行数。缺失 -> (0, warn)。绝不判失败。"""
    if not os.path.isfile(path):
        return 0, "gap 文件缺失（按 0 计）: %s" % path
    n = 0
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        for line in f:
            s = line.strip()
            if s and s[0] not in "#!":
                n += 1
    return n, None


def main(argv=None):
    here = os.path.dirname(os.path.abspath(__file__))
    repo = os.path.dirname(here)
    ap = argparse.ArgumentParser(
        description="v9.1 继承链 map 自洽性校验（T3-I）")
    ap.add_argument("--map", default=os.path.join(repo, "build",
                                                  "inheritance-map.properties"),
                    help="继承 map（默认 <repo>/build/inheritance-map.properties）")
    ap.add_argument("--gaps", default=os.path.join(repo, "build",
                                                   "inheritance-gaps.txt"),
                    help="gap 清单（默认 <repo>/build/inheritance-gaps.txt，只统计）")
    ap.add_argument("--src-dir", default=os.path.join(repo, "src"),
                    help="extends 目标 src 源文件解析根（默认 <repo>/src）")
    ap.add_argument("--max-steps", type=int, default=1000,
                    help="extends 链单链深度上限（默认 1000）")
    ap.add_argument("--stats-out", default=os.path.join(repo, "build",
                                                         "inheritance-stats.txt"),
                    help="JSON 统计输出路径")
    ap.add_argument("--no-stats", action="store_true",
                    help="不写统计文件（纯校验）")
    ap.add_argument("--allow-missing-extends", action="store_true",
                    help="extends 目标不可解析降级为 WARN（逃生舱：map 含语料"
                         "外部目标时用；默认严格判失败）")
    args = ap.parse_args(argv)

    t0 = time.time()
    if not os.path.isfile(args.map):
        print("inheritance_checker: FATAL map 不存在: %s" % args.map, file=sys.stderr)
        return 2
    entries, duplicates, warns = load_map(args.map)

    problems = []      # (code, message)
    for w in warns:
        print("inheritance_checker: WARN %s" % w, file=sys.stderr)

    # ---- [CYCLE / STEP_LIMIT] extends 图无环 + 链长上限 ----
    cyc_problems, n_cycles, n_step_limit = analyze_extends_graph(
        entries, args.max_steps)
    problems.extend(cyc_problems)

    # ---- [MISSING_EXTENDS] extends 目标存在 ----
    tgt_stat = {"in_map": 0, "src_file": 0, "jdk_root": 0, "jdk_prefix": 0}
    n_missing_extends = 0
    for fqcn in sorted(entries):
        e = entries[fqcn]
        for t in e.extends:
            status, desc = resolve_extends_target(t, entries, args.src_dir)
            if status == "missing":
                if args.allow_missing_extends:
                    print("inheritance_checker: WARN MISSING_EXTENDS %s -> %s"
                          "（--allow-missing-extends 降级）" % (fqcn, t), file=sys.stderr)
                else:
                    problems.append(("MISSING_EXTENDS",
                                     "%s -> %s（%s）" % (fqcn, t, desc)))
                    n_missing_extends += 1
            else:
                tgt_stat[status] += 1

    # ---- [ENUM_IMPLEMENTS] implements 目标非 enum 形态 ----
    impl_stat = {"external": 0, "iface_evidence": 0, "in_map_plain": 0}
    n_enum_impl = 0
    for fqcn in sorted(entries):
        e = entries[fqcn]
        for t in e.implements:
            te = entries.get(t)
            if te is None:
                impl_stat["external"] += 1  # 外部（JDK/语料）接口：map 不可证伪，放行
                continue
            if is_enum_entry(te):
                why = "kind=enum" if te.kind == "enum" \
                    else "extends %s" % next(
                        (x for x in te.extends
                         if x == "java.lang.Enum" or x.startswith("java.lang.Enum")),
                        "java.lang.Enum")
                problems.append(("ENUM_IMPLEMENTS",
                                 "%s implements %s（enum 形态：%s）" % (fqcn, t, why)))
                n_enum_impl += 1
            elif te.implements:
                impl_stat["iface_evidence"] += 1  # 任务契约合法样例：在 map 且自身有 implements
            else:
                impl_stat["in_map_plain"] += 1

    # ---- gaps：只统计 ----
    gaps, gap_warn = count_gaps(args.gaps)
    if gap_warn:
        print("inheritance_checker: WARN %s" % gap_warn, file=sys.stderr)

    n_extends = sum(len(e.extends) for e in entries.values())
    n_impl = sum(len(e.implements) for e in entries.values())
    consistent = not problems
    stats = {
        "map": os.path.relpath(args.map, repo) if args.map.startswith(repo)
        else args.map,
        "gaps_file": os.path.relpath(args.gaps, repo) if args.gaps.startswith(repo)
        else args.gaps,
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "classes": len(entries),
        "extends": n_extends,
        "implements": n_impl,
        "gaps": gaps,
        "targets": tgt_stat,
        "impl_targets": impl_stat,
        "problems": {"cycles": n_cycles, "step_limit": n_step_limit,
                     "missing_extends": n_missing_extends,
                     "enum_implements": n_enum_impl,
                     "duplicate_keys": duplicates},
        "consistent": consistent,
    }

    # ---- 输出 ----
    print("inheritance_checker: map=%s entries=%d extends_edges=%d implements_edges=%d"
          % (stats["map"], len(entries), n_extends, n_impl))
    print("inheritance: classes=%d, extends=%d, implements=%d, gaps=%d"
          % (len(entries), n_extends, n_impl, gaps))
    print("inheritance: extends 目标 in_map=%d src=%d jdk_root=%d jdk_prefix=%d"
          % (tgt_stat["in_map"], tgt_stat["src_file"],
             tgt_stat["jdk_root"], tgt_stat["jdk_prefix"]))
    print("inheritance: implements 目标 external=%d iface_evidence=%d in_map_plain=%d"
          % (impl_stat["external"], impl_stat["iface_evidence"],
             impl_stat["in_map_plain"]))
    print("inheritance: 问题 cycles=%d step_limit=%d missing_extends=%d "
          "enum_implements=%d duplicate_keys=%d"
          % (n_cycles, n_step_limit, n_missing_extends, n_enum_impl, duplicates))
    for code, msg in problems:
        print("%s %s" % (code, msg))
    if consistent:
        print("inheritance_checker: OK — 继承图自洽（无环；extends 目标可解析；"
              "implements 目标非 enum 形态）")
    else:
        print("inheritance_checker: FAIL — 继承图不自洽（%d 个问题，见上）"
              % len(problems))
    print("stats: %s" % json.dumps(stats, ensure_ascii=False))

    if not args.no_stats:
        try:
            os.makedirs(os.path.dirname(args.stats_out), exist_ok=True)
            with open(args.stats_out, "w", encoding="utf-8") as f:
                json.dump(stats, f, ensure_ascii=False, indent=1)
            print("inheritance_checker: stats -> %s" % args.stats_out)
        except OSError as e:
            print("inheritance_checker: WARN stats 写入失败: %s" % e, file=sys.stderr)

    dt = time.time() - t0
    print("inheritance_checker: done in %.1fs" % dt)
    return 0 if consistent else 1


if __name__ == "__main__":
    sys.exit(main())
