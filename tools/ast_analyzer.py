#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ast_analyzer.py — NexusLoader 行级 Java AST 空壳扫描器（V9.1 重建版）.

注释感知：先做与 javac 语义一致的注释/字符串剥离（// 行注释、块注释到第一个
*/、字符串与字符字面量整体抹空，保留换行以维持行号）。RECOVERY_V9 §4 坑 1：
javadoc 内形如 `add*/register*` 的文本，其 `*/` 子串与编译器语义一致地提前
终止注释——剥离器绝不"多吃"或"少吃"。

六类空壳检测（扫描目录，输出 JSON 报告 + 控制台汇总 dict）：
  EMPTY_BODY   方法体为空 {}（构造器除外）
  LITERAL_BODY 方法体仅单一字面返回（return null/true/false/0/0L/0.0f/0.0d/
               (char) 0/; 等纯数字字面量）且无任何留痕/状态访问
  UOE          throw new UnsupportedOperationException
  NOT_IMPL     NotImplementedException
  MARKER       方法体内含 TODO/FIXME/STUB/placeholder 字样（含注释，大小写敏感）
  EMPTY_CTOR   空构造器体——豁免 private 构造器（坑 5：私有工具构造器合法）

关键语义（坑 2）：报告行号 = 方法/构造器 **签名行**（name 标识符所在行）。
构造器按"无返回类型且 name == 简单类名"判定，杜绝 `public Foo(...)` 被误当
方法（ret=public）的历史坑。enum 方法体用真正的括号配对解析，不做单行正则
（坑 3）。含 `BehaviorProbe.record(` 或 `__nexus_` 字段访问的方法体不算空壳
（已是行为体/状态体）。

用法：
    python3 tools/ast_analyzer.py <src_dir> [-o report.json]
    python3 tools/ast_analyzer.py <src_dir> --asm-injection-gate   # ASM 注入门模式
只读：不修改任何源文件。默认报告输出到 <脚本目录>/ast_report.json
（--asm-injection-gate 模式不写报告，只输出 PASS/FAIL 与证据，退出码 0/1）。
"""

import argparse
import bisect
import json
import os
import re
import sys
import time
from datetime import datetime

MODIFIERS = {
    'public', 'private', 'protected', 'static', 'final', 'abstract',
    'default', 'synchronized', 'native', 'strictfp', 'transient', 'volatile',
    'sealed', 'non-sealed',
}

PRIMITIVE_DEFAULTS = {
    'boolean': 'false',
    'byte': '0', 'short': '0', 'int': '0',
    'long': '0L',
    'float': '0.0f',
    'double': '0.0d',
    'char': '(char) 0',
}

KINDS = ('EMPTY_BODY', 'LITERAL_BODY', 'UOE', 'NOT_IMPL', 'MARKER', 'EMPTY_CTOR')

# 单一字面返回体（整体唯一语句，纯字面量，无任何其他留痕/访问）
LITERAL_RETURN_RE = re.compile(
    r'^return\s*;$'
    r'|^return\s+(?:null|true|false|\(char\)\s*\d+|\d[\w.]*)\s*;$'
)

UOE_RE = re.compile(r'\bthrow\s+new\s+[\w.]*UnsupportedOperationException\b')
NOT_IMPL_RE = re.compile(r'\bNotImplementedException\b')
MARKER_RE = re.compile(r'TODO|FIXME|STUB|placeholder')

# ---------------- 注释/字符串剥离（与 javac 一致；等长、保留换行） ----------------

_STRIP_RE = re.compile(
    r'//[^\n]*'
    r'|/\*.*?\*/'
    r'|"(?:\\.|[^"\\\n])*"'
    r"|'(?:\\.|[^'\\\n])*'",
    re.S,
)


def strip_comments(text):
    """注释与字符串/字符字面量抹为等长空白，输出"code 视图"。

    块注释按第一个 `*/` 终止（坑 1：与 javadoc 中 `add*/register*` 的编译
    语义一致——`*/` 子串即终止，剥离行为与编译器对齐，不引入额外假设）。
    字符串/字符字面量**保留首尾引号、内部抹空**：括号等结构性字符不泄漏，
    同时 `return "real";` 不会被误判成空 return（引号仍在）。
    等长 + 保留换行 -> 行号与原始文本一一对应。
    """
    def _blank(m):
        s = m.group(0)
        if s[0] in '"\'':
            return s[0] + ' ' * (len(s) - 2) + s[-1]
        return re.sub(r'[^\n]', ' ', s)
    return _STRIP_RE.sub(_blank, text)


# ---------------- 括号配对 ----------------

_SYMBOL_RE = re.compile(r'[{}()]')


def build_pairs(code):
    """返回 {开括号位置: 闭括号位置}。字符串已剥离，配对即结构配对。"""
    pairs = {}
    stack = []
    for m in _SYMBOL_RE.finditer(code):
        ch = m.group(0)
        pos = m.start()
        if ch in '{(':
            stack.append((ch, pos))
        elif stack:
            o_ch, o_pos = stack.pop()
            if ((o_ch == '{' and ch == '}') or (o_ch == '(' and ch == ')')):
                pairs[o_pos] = pos
            else:
                # 括号类型交错（非法源码）——放弃该对，防错位
                stack = []
    return pairs


class LineIndex(object):
    """字符位置 -> 1-based 行号。"""

    def __init__(self, code):
        self.starts = [0]
        for m in re.finditer(r'\n', code):
            self.starts.append(m.end())

    def of(self, pos):
        return bisect.bisect_right(self.starts, pos)


# ---------------- 签名/类型小工具 ----------------

TYPE_KW_RE = re.compile(r'\b(class|interface|enum|record)\s+([A-Za-z_$][\w$]*)')
AT_INTERFACE_RE = re.compile(r'\B@interface\s+([A-Za-z_$][\w$]*)')
IDENT_TAIL_RE = re.compile(r'([A-Za-z_$][\w$]*)\s*$')


def remove_annotations(sig):
    """删除签名里的注解 @X / @X(...)（配对括号），保留等长空白（含换行）。"""
    out = []
    i, n = 0, len(sig)
    while i < n:
        ch = sig[i]
        if ch == '@':
            m = re.match(r'@[A-Za-z_$][\w$.]*', sig[i:])
            if m:
                j = i + m.end()
                k = j
                while k < n and sig[k] in ' \t\r\n':
                    k += 1
                if k < n and sig[k] == '(':
                    depth = 0
                    while k < n:
                        if sig[k] == '(':
                            depth += 1
                        elif sig[k] == ')':
                            depth -= 1
                            if depth == 0:
                                break
                        k += 1
                    k += 1
                out.append(' ' * (k - i))
                i = k
                continue
        out.append(ch)
        i += 1
    return ''.join(out)


def merge_generic_tokens(tokens):
    """把跨空格的泛型段 <T extends Comparable<T>> 合并为单 token。"""
    out = []
    buf = []
    depth = 0
    for t in tokens:
        depth += t.count('<') - t.count('>')
        if depth > 0 or buf:
            buf.append(t)
            if depth <= 0:
                out.append(' '.join(buf))
                buf = []
        else:
            out.append(t)
    if buf:
        out.append(' '.join(buf))
    return out


def split_top_commas(s):
    """按顶层逗号切分（<> 深度感知：泛型参数里的逗号不切）。"""
    parts, cur = [], []
    depth = 0
    for ch in s:
        if ch == '<':
            depth += 1
        elif ch == '>':
            depth -= 1
        if ch == ',' and depth <= 0:
            parts.append(''.join(cur))
            cur = []
        else:
            cur.append(ch)
    parts.append(''.join(cur))
    return parts


def parse_params(ptext):
    """解析参数列表文本 -> [(type, name), ...]；注解已在签名级删除。"""
    ptext = ptext.strip()
    if not ptext:
        return []
    params = []
    for part in split_top_commas(ptext):
        part = part.strip()
        if not part:
            continue
        part = re.sub(r'^(?:final\s+)+', '', part).strip()
        m = IDENT_TAIL_RE.search(part)
        if m and m.start() > 0:
            ptype = part[:m.start()].strip()
            pname = m.group(1)
        else:
            ptype, pname = part, ''
        params.append((ptype, pname))
    return params


def erase_generic(t):
    """擦除类型参数：List<String> -> List；T[] 保持数组维度。"""
    depth = 0
    out = []
    for ch in t:
        if ch == '<':
            depth += 1
            if depth == 1:
                continue
        elif ch == '>':
            depth -= 1
            if depth == 0:
                continue
        if depth <= 0:
            out.append(ch)
    return ''.join(out).strip()


# ---------------- 成员扫描（类体递归） ----------------

class Ctx(object):
    __slots__ = ('pkg', 'classes', 'kind', 'type_params')

    def __init__(self, pkg, classes, kind, type_params=None):
        self.pkg = pkg
        self.classes = classes
        self.kind = kind
        self.type_params = type_params or set()

    def fqcn(self):
        if self.pkg:
            return self.pkg + '.' + '.'.join(self.classes)
        return '.'.join(self.classes)


def scan_block(raw, code, pairs, lines, start, end, ctx, members):
    """扫描一个 {..} 类体的内部 [start,end)，收集方法/构造器到 members。"""
    pos = start
    while pos < end:
        while pos < end and code[pos] in ' \t\r\n':
            pos += 1
        if pos >= end:
            break
        mstart = pos
        brace_pos = None
        semi_pos = None
        p = pos
        while p < end:
            ch = code[p]
            if ch == '(':
                q = pairs.get(p)
                if q is None:
                    return  # 未闭合——放弃该块剩余部分
                p = q + 1
            elif ch == '<':
                depth = 0
                q = p
                while q < end:
                    c = code[q]
                    if c == '<':
                        depth += 1
                    elif c == '>':
                        depth -= 1
                        if depth == 0:
                            break
                    q += 1
                p = q + 1
            elif ch == '{':
                brace_pos = p
                break
            elif ch == ';':
                semi_pos = p
                break
            elif ch == '=':
                semi = skip_initializer(raw, code, pairs, lines, p + 1, end,
                                        ctx, members)
                if semi < 0:
                    # 无结束分号（异常源码）——放弃剩余块
                    return
                semi_pos = semi
                break
            else:
                p += 1
        if semi_pos is not None:
            pos = semi_pos + 1
            continue
        if brace_pos is None:
            break
        close = pairs.get(brace_pos)
        if close is None or close >= end:
            break
        seg = code[mstart:brace_pos]
        handle_brace_member(raw, code, pairs, lines, mstart, seg,
                            brace_pos, close, end, ctx, members)
        pos = close + 1


def skip_initializer(raw, code, pairs, lines, p, end, ctx, members):
    """跳过 `=` 之后的初始化表达式；返回成员结束 `;` 的位置（找不到则 -1）。

    匿名类 `new X(...) { ... }` 体递归扫描（方法归属外围类名栈）。
    注：字段以 `;` 结束，返回 `;` 位置让 scan_block 把它作为成员边界，
    否则下一个成员的 `(`/`{` 会被拼进本成员片段（历史误报根因）。
    """
    q = p
    last_paren = -1
    last_paren_close = -1
    depth_brace = 0
    semi = -1
    while q < end:
        ch = code[q]
        if ch == '(':
            r = pairs.get(q)
            if r is None:
                return end
            last_paren = q
            last_paren_close = r
            q = r + 1
            continue
        if ch == '{':
            r = pairs.get(q)
            if r is None:
                return end
            q = r + 1
            continue
        if ch == ';':
            semi = q
            break
        q += 1
    # 匿名类：new X(...) 后紧跟 { —— last_paren 之后的第一个非空字符
    if last_paren >= 0:
        seg = code[p:last_paren]
        if re.search(r'\bnew\s+[\w.$]+\s*$', seg):
            q2 = last_paren_close + 1
            while q2 < end and code[q2] in ' \t\r\n':
                q2 += 1
            if q2 < end and code[q2] == '{':
                r = pairs.get(q2)
                if r is not None:
                    # 匿名类体按类体递归（方法归属外围类名栈）
                    scan_block(raw, code, pairs, lines, q2 + 1, r, ctx, members)
    return semi


def handle_brace_member(raw, code, pairs, lines, mstart, seg, brace_pos,
                        close, outer_end, ctx, members):
    s = remove_annotations(seg).strip()

    # 1) lambda（防御：类级不该出现，但字段初始化已被 skip 拦截）
    if '->' in s:
        return
    # 2) 类型声明：class/interface/enum/record/@interface
    tm = TYPE_KW_RE.search(s)
    am = AT_INTERFACE_RE.search(s)
    if am:
        sub = Ctx(ctx.pkg, ctx.classes + [am.group(1)], '@interface',
                  set(ctx.type_params))
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, sub, members)
        return
    if tm and tm.group(2) not in ('extends', 'implements', 'permits'):
        # 类级泛型：<T extends Foo> 名字并入子上下文（typedDefault 擦除用）
        tp = set(ctx.type_params)
        gm = re.search(re.escape(tm.group(2)) + r'\s*(<[^<>]*(?:<[^<>]*>[^<>]*)*>)', s)
        if gm:
            tp.update(_first_generic_segment(gm.group(1)).split())
        sub = Ctx(ctx.pkg, ctx.classes + [tm.group(2)], tm.group(1), tp)
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, sub, members)
        return

    # 3) 无参数列表：enum 常量带体 / init 块 / record 紧凑构造器
    if '(' not in s:
        tokens = [t for t in s.split() if t]
        if (ctx.kind == 'enum' and tokens
                and re.fullmatch(r'[A-Za-z_$][\w$]*', tokens[0])
                and len(tokens) == 1):
            # enum 常量体 = 匿名子类：方法归属外围类
            scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
            return
        if (ctx.kind == 'record' and len(tokens) == 1
                and tokens[0] == (ctx.classes[-1] if ctx.classes else '')
                and not re.match(r'^(static|final)$', tokens[0])):
            # record 紧凑构造器
            emit_member(raw, code, pairs, lines, mstart, seg, brace_pos, close,
                        ctx, members, is_ctor=True, name=tokens[0], ret='',
                        params=[], private=False, type_vars=set(ctx.type_params))
            return
        return  # init 块 / 裸块：不统计

    # 4) 有参数列表：方法 / 构造器 / enum 常量(args) {体}
    pm = re.match(r'^(.*?)\((.*)\)([^)]*)$', s, re.S)
    if pm is None:
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
        return
    head, ptext, rest = pm.group(1), pm.group(2), pm.group(3)
    rest = rest.strip()
    if rest and not rest.startswith('throws'):
        # 非法方法签名形态（如注解成员 default {1,2}）——保守递归扫体
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
        return
    if re.search(r'\bnew\s+[\w.$]+\s*$', head):
        # 防御：匿名类体（正常路径已由 skip_initializer 处理）
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
        return

    nm = IDENT_TAIL_RE.search(head)
    if nm is None:
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
        return
    name = nm.group(1)
    prefix = head[:nm.start()].strip()
    ptokens = merge_generic_tokens(prefix.split()) if prefix else []
    # 方法级泛型声明 <T, R> 的名字（typedDefault 擦除用）
    type_vars = set(ctx.type_params)
    for t in ptokens:
        if t.startswith('<') and t.endswith('>'):
            type_vars.update(re.findall(r'[A-Za-z_$][\w$]*',
                                        _first_generic_segment(t)))
    non_mod = [t for t in ptokens
               if t not in MODIFIERS and not t.startswith('<')]
    private = 'private' in ptokens

    if not non_mod:
        # 无返回类型：构造器 或 enum 常量带参体
        if ctx.classes and name == ctx.classes[-1]:
            params = parse_params(ptext)
            emit_member(raw, code, pairs, lines, mstart, seg, brace_pos, close,
                        ctx, members, True, name, '', params, private,
                        type_vars)
            return
        if ctx.kind == 'enum':
            # enum 常量(args) {体} —— 匿名子类
            scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
            return
        scan_block(raw, code, pairs, lines, brace_pos + 1, close, ctx, members)
        return

    ret = non_mod[-1]
    params = parse_params(ptext)
    emit_member(raw, code, pairs, lines, mstart, seg, brace_pos, close,
                ctx, members, False, name, ret, params, private, type_vars)


def _first_generic_segment(g):
    """泛型段 <T extends Foo<T2>, R> -> 'T R'（仅顶层名字，供类型变量识别）。"""
    depth = 0
    names = []
    cur = []
    for ch in g:
        if ch == '<':
            depth += 1
            if depth == 1:
                continue
        elif ch == '>':
            depth -= 1
        elif ch == ',' and depth == 1:
            seg = ''.join(cur).strip()
            if seg:
                names.append(seg.split()[0] if seg.split() else '')
            cur = []
            continue
        if depth >= 1:
            cur.append(ch)
    seg = ''.join(cur).strip()
    if seg:
        names.append(seg.split()[0] if seg.split() else '')
    return ' '.join(n for n in names if n)


def emit_member(raw, code, pairs, lines, mstart, seg, brace_pos, close,
                ctx, members, is_ctor, name, ret, params, private,
                type_vars=None):
    body_code = code[brace_pos + 1:close]
    stripped = re.sub(r'\s+', '', body_code)
    behavior = None
    if '__nexus_' in body_code:
        behavior = 'state'
    elif 'BehaviorProbe.record(' in body_code:
        behavior = 'traced'

    kind = None
    if behavior is None:
        if is_ctor:
            if not stripped and not private:
                kind = 'EMPTY_CTOR'  # 坑 5：private 构造器豁免
        else:
            if not stripped:
                kind = 'EMPTY_BODY'
            elif UOE_RE.search(body_code):
                kind = 'UOE'
            elif NOT_IMPL_RE.search(body_code):
                kind = 'NOT_IMPL'
            elif LITERAL_RETURN_RE.match(body_code.strip()):
                kind = 'LITERAL_BODY'
            elif MARKER_RE.search(raw[brace_pos + 1:close]):
                # MARKER 在原始文本（含注释/字符串）里找
                kind = 'MARKER'

    sig_line = lines.of(mstart)
    # name 标识符所在行 = 签名行（坑 2：构造器签名误匹配的历史语义修正）
    nm_pos = code.rfind(name, mstart, brace_pos + 1)
    if nm_pos >= 0:
        sig_line = lines.of(nm_pos)
    # 签名行缩进 = 行首到成员首字符的空白（mstart 已跳过前导空白）
    line_start = code.rfind('\n', 0, mstart) + 1
    indent = mstart - line_start

    members.append({
        'is_ctor': is_ctor,
        'name': name,
        'ret': ret,
        'params': [p[0] for p in params],
        'param_names': [p[1] for p in params],
        'class_fqcn': ctx.fqcn(),
        'class_simple': ctx.classes[-1] if ctx.classes else '',
        'sig_line': sig_line,
        'body_open_line': lines.of(brace_pos),
        'body_close_line': lines.of(close),
        'body_open': brace_pos,
        'body_close': close,
        'indent': indent,
        'kind': kind,
        'behavior': behavior,
        'type_vars': sorted(type_vars or ()),
    })


# ---------------- 文件入口 ----------------

PKG_RE = re.compile(r'^\s*package\s+([\w.]+)\s*;', re.M)


def analyze_text(text, relpath):
    """解析单个 Java 文件 -> {'relpath', 'pkg', 'members': [...]}。"""
    code = strip_comments(text)
    pm = PKG_RE.search(code)
    pkg = pm.group(1) if pm else ''
    pairs = build_pairs(code)
    lines = LineIndex(code)
    members = []
    ctx = Ctx(pkg, [], 'top')
    scan_block(text, code, pairs, lines, 0, len(code), ctx, members)
    return {'relpath': relpath, 'pkg': pkg, 'members': members}


def analyze_file(path, relpath):
    with open(path, 'r', encoding='utf-8', errors='replace') as f:
        text = f.read()
    return analyze_text(text, relpath)


def iter_java_files(root):
    out = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames.sort()
        for fn in sorted(filenames):
            if fn.endswith('.java'):
                out.append(os.path.join(dirpath, fn))
    return out


# ---------------- ASM 手写注入检测（--asm-injection-gate；code_review.sh [4/8] 子引擎 B） ----------------
# 红线 1/8：MC 类字节只允许 Mixin 注入，禁止手写 ASM 生成/改写 net/minecraft 类。
# 正则 + 上下文判定（无需完整 AST），两条判定：
#   A. 显式生成 MC 类名：ClassWriter.visit(version, access, name, ...) 的 name 实参
#      （字符串字面量，或文件内 `String <ident> = "..."` 常量/局部变量初始化式的
#      首个字面量——允许 "+" 拼接前缀）以 net/minecraft（或 net.minecraft）开头 → FAIL。
#   B. 重写 MC 类字节：同文件 ClassReader + ClassWriter 并存（读入既有字节再写出 =
#      改写器），且存在 MC 字节输入证据（任一）：
#        b1. new ClassReader("…net/minecraft…")（点名直读 MC 类字节）；
#        b2. getResource*("…net/minecraft…")（按 MC 类名取宿主类资源流）；
#        b3. JVM instrument 改写器（ClassFileTransformer/addTransformer/
#            classBeingRedefined）+ 文件含 MC 类字面（v6 HostWeaver 形态）。
# 白名单（整文件豁免判定 B；判定 A 仍受检——白名单理由是"生成自有新类 / 只读校验
# mod 类"，不是"允许生成 MC 类"）：
#   nexus/gui/TitleScreenHook.java —— 生成 nexus/gui/NexusOnPressImpl*（跨包实现宿主
#       签名接口，宿主字节零接触，合法）；
#   nexus/compat/JavaVersionTranspiler.java —— ClassReader 只读校验
#       mod 类字节、无 ClassWriter（合法）。
# 已知边界（与 code_review.sh [4/8] 内联引擎 R1∧R2∧R3 互补，不回退）：b1/b2/b3 之外
# 的"斜杠整串字面 + 手动读宿主字节再改写"形态由内联引擎把守；本引擎保持简单判定。

# 白名单条目 = (相对 src 根的精确路径, 豁免理由, 是否豁免判定 A)。
# 判定 B（MC 字节重写）对全部白名单条目豁免；判定 A（生成 MC 类名）仅对
# allow_mc_gen=True 的条目豁免（当前仅 LegacySurface——其存在意义就是生成
# MC 名旧版桩注入隔离舱）。TitleScreenHook / JavaVersionTranspiler 的白名单
# 理由是"生成自有新类 / 只读校验 mod 类"，不是"允许生成 MC 类"，判定 A 仍受检。
#
# R2-14 防过匹配（SA-2.14）：匹配只认精确相对路径，不再按纯文件名匹配——
# 原实现 `os.path.basename(rel) == os.path.basename(pat)` 会让另一包下同名的
# 新文件（如 nexus/evil/TitleScreenHook.java、nexus/load/JavaVersionTranspiler.java）
# 被静默白名单放行（后者实为 F11 mod 类改写器，含 ClassWriter，与"只读校验"
# 理由不符）。nexus/load/JavaVersionTranspiler.java 改写对象 = mod 类字节且无
# b1/b2/b3 证据，去掉白名单后按判定 B 自身通过（R2-14 实测）；同名新文件若直读
# MC 字节则 FAIL。负样本由 code_review.sh --selftest 样本⑤ 把守。
ASM_GATE_WHITELIST = (
    ('nexus/gui/TitleScreenHook.java',
     '生成自有新类 nexus/gui/NexusOnPressImpl*（跨包实现宿主签名接口，宿主字节零接触）',
     False),
    ('nexus/compat/JavaVersionTranspiler.java',
     'ClassReader 只读校验 mod 类字节（无 ClassWriter，不重写任何宿主类）',
     False),
    # R2-15 复核归档扩展（SA-1.15 实现期发现，非任务规格原始两条——见
    # progress/round_1_agent_15.md REQUESTS）：生成 1.16.5 Material 旧版桩
    # （44 官方枚举常量），经 NexusClassLoader.defineGenerated 注入 mod 隔离舱，
    # 宿主 MC 字节零接触——与 code_review.sh [4/8] 内联引擎 W2-OK 复核结论一致。
    ('nexus/translate/LegacySurface.java',
     '生成 net/minecraft Material 旧版桩注入 mod 隔离舱（R2-15 复核 W2-OK：宿主字节零接触）',
     True),
)

_ASM_MC_PREFIXES = ('net/minecraft', 'net.minecraft')

_ASM_CW_RE = re.compile(r'\b(?:LoaderAware)?ClassWriter\b')
_ASM_CR_RE = re.compile(r'\bClassReader\b')
_ASM_CV_RE = re.compile(r'\b(?:ClassVisitor|MethodVisitor|FieldVisitor)\b')
_ASM_CW_VAR_RE = re.compile(r'\bClassWriter\s+([A-Za-z_$][\w$]*)')
_ASM_CW_NEW_RE = re.compile(r'\b([A-Za-z_$][\w$]*)\s*=\s*new\s+[\w.]*ClassWriter\s*\(')
# cw.visit(version, access, name, ...)：name = 第 3 实参（字面量或标识符）
_ASM_VISIT_RE = re.compile(
    r'\b([A-Za-z_$][\w$]*)\s*\.\s*visit\s*\(\s*[^,()]+,\s*[^,()]+,\s*'
    r'(?:"([^"]*)"|([A-Za-z_$][\w$.]*))')


def strip_comments_keep_strings(text):
    """只剥注释、保留字符串/字符字面量内容（ASM 门需要字面量里的类名证据）。

    与 strip_comments（抹空字面量内容）互补：// 与 /* */ 注释替换为等长空白
    （保留换行以维持行号），字符串与字符字面量原样保留。注释里提及
    ClassWriter/net.minecraft 不算代码证据。
    """
    out = []
    i, n = 0, len(text)
    in_line = in_block = in_str = in_chr = False
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ''
        if in_line:
            out.append(c if c == '\n' else ' ')
            in_line = (c != '\n')
            i += 1
            continue
        if in_block:
            if c == '*' and nxt == '/':
                out.append('  ')
                i += 2
                in_block = False
                continue
            out.append('\n' if c == '\n' else ' ')
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == '\\':
                out.append(nxt)
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == '\\':
                out.append(nxt)
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == '/' and nxt == '/':
            in_line = True
            out.append('  ')
            i += 2
            continue
        if c == '/' and nxt == '*':
            in_block = True
            out.append('  ')
            i += 2
            continue
        if c == '"':
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "'":
            in_chr = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return ''.join(out)


def _asm_resolve_name(code, ident):
    """把 visit(...) 的 name 实参标识符解析为字符串常量首个字面量（允许 "+" 拼接）。"""
    if not ident:
        return None
    tail = ident.split('.')[-1]
    m = re.search(r'\bString\s+' + re.escape(tail) + r'\s*=\s*"([^"]*)"', code)
    return m.group(1) if m else None


def asm_injection_gate(root):
    """--asm-injection-gate 主流程：返回退出码（0=PASS / 1=FAIL）。不写 ast_report.json。"""
    files = iter_java_files(root)
    n_cw = n_cr = n_cv = 0
    gen_checked = 0
    whitelisted = []
    rewriters = []
    fails = []          # [(rel, [证据行...])]
    for path in files:
        rel = os.path.relpath(path, root).replace(os.sep, '/')
        try:
            with open(path, encoding='utf-8', errors='replace') as f:
                raw = f.read()
        except OSError:
            continue
        code = strip_comments_keep_strings(raw)
        has_cw = bool(_ASM_CW_RE.search(code))
        has_cr = bool(_ASM_CR_RE.search(code))
        has_cv = bool(_ASM_CV_RE.search(code))
        if not (has_cw or has_cr or has_cv):
            continue
        if has_cw:
            n_cw += 1
        if has_cr:
            n_cr += 1
        if has_cv:
            n_cv += 1
        wl = None
        wl_mc_gen = False
        # R2-14：精确路径匹配（禁止按 basename 过匹配——同名新文件不得被静默放行）
        for pat, reason, mc_gen_ok in ASM_GATE_WHITELIST:
            if rel == pat:
                wl = reason
                wl_mc_gen = mc_gen_ok
                break
        if wl:
            whitelisted.append((rel, wl))
        # ---- A. 显式生成 MC 类名（白名单文件同样受检，allow_mc_gen 条目除外）----
        cw_vars = set(_ASM_CW_VAR_RE.findall(code)) | set(_ASM_CW_NEW_RE.findall(code))
        if not (wl and wl_mc_gen):
            for m in _ASM_VISIT_RE.finditer(code):
                recv = m.group(1)
                if recv not in cw_vars and not re.search(r'Opcodes|ACC_', m.group(0)):
                    continue  # 非 ClassWriter 接收者且无 ASM 访问标志上下文——不判
                value = m.group(2) if m.group(2) is not None \
                    else _asm_resolve_name(code, m.group(3))
                if value is None:
                    continue  # 名称来自运行时参数（如 syntheticExitClass(internalName)）——无法静态判定
                gen_checked += 1
                if value.startswith(_ASM_MC_PREFIXES):
                    ln = code.count('\n', 0, m.start()) + 1
                    fails.append((rel, ['行%d: ClassWriter.visit 生成类名 "%s" 以 net/minecraft '
                                        '开头（MC 类只允许 Mixin 生成/注入）' % (ln, value)]))
        # ---- B. 对 net/minecraft 类做 ClassWriter 重写（白名单文件豁免本判定）----
        if wl is None and has_cw and has_cr:
            rewriters.append(rel)
            why = []
            if re.search(r'new\s+ClassReader\s*\(\s*"[^"]*net[/\\.]minecraft', code):
                why.append('new ClassReader("…net/minecraft…")：点名直读 MC 类字节进入改写管线')
            if re.search(r'\bgetResource\w*\s*\([^)]*net[/\\.]minecraft', code):
                why.append('getResource*(…net/minecraft…)：按 MC 类名读取宿主类资源')
            if (re.search(r'\bClassFileTransformer\b|\bclassBeingRedefined\b'
                          r'|\baddTransformer\s*\(', code)
                    and re.search(r'net[/\\.]minecraft', code)):
                why.append('JVM instrument 改写器（ClassFileTransformer/addTransformer/'
                           'classBeingRedefined）+ MC 类字面：按 MC 类名过滤改写宿主字节')
            if why:
                fails.append((rel, why))

    print('ast_analyzer: --asm-injection-gate scanned %d files '
          '(ClassWriter=%d, ClassReader=%d, ClassVisitor/MethodVisitor=%d)'
          % (len(files), n_cw, n_cr, n_cv))
    for rel, reason in whitelisted:
        print('  [WHITELIST] %s — %s' % (rel, reason))
    if fails:
        print('[ASM-INJECTION] FAIL — 检测到手写 ASM 注入 net/minecraft 类'
              '（MC 类字节只允许 Mixin；红线 1）：')
        for rel, why in fails:
            print('  %s' % rel)
            for w in why:
                print('    证据: %s' % w)
        return 1
    print('[ASM-INJECTION] PASS — 无 net/minecraft 类名生成（%d 处 ClassWriter.visit '
          'name 实参受检）/ 无 MC 类 ClassWriter 重写（ClassReader+ClassWriter '
          '改写管线 %d 个均无 MC 字节输入证据；白名单 %d 个）'
          % (gen_checked, len(rewriters), len(whitelisted)))
    return 0


def main(argv=None):
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser(description='NexusLoader AST 空壳扫描器')
    ap.add_argument('src', help='扫描根目录（如 src）')
    ap.add_argument('-o', '--output', default=None,
                    help='JSON 报告路径（默认 <tools>/ast_report.json）')
    ap.add_argument('--asm-injection-gate', action='store_true',
                    help='ASM 手写注入检测模式（code_review.sh [4/8] 子引擎 B）：'
                         'ClassWriter.visit 生成的类名以 net/minecraft 开头、或对 '
                         'net/minecraft 类做 ClassWriter 重写 → 退出码 1；'
                         '只读扫描，不写 ast_report.json')
    args = ap.parse_args(argv)

    root = os.path.abspath(args.src)
    if not os.path.isdir(root):
        print('ast_analyzer: no such directory: %s' % root, file=sys.stderr)
        return 2
    if args.asm_injection_gate:
        return asm_injection_gate(root)
    out_path = os.path.abspath(args.output) if args.output \
        else os.path.join(here, 'ast_report.json')

    t0 = time.time()
    files = iter_java_files(root)
    summary = {k: 0 for k in KINDS}
    findings = []
    n_members = 0
    n_files = 0
    for path in files:
        rel = os.path.relpath(path, root).replace(os.sep, '/')
        try:
            info = analyze_file(path, rel)
        except Exception as e:  # 单文件坏源不阻断全量扫描
            print('ast_analyzer: WARN parse %s: %r' % (rel, e), file=sys.stderr)
            continue
        n_files += 1
        for mem in info['members']:
            n_members += 1
            if mem['kind'] is None:
                continue
            summary[mem['kind']] += 1
            findings.append({
                'file': rel,
                'line': mem['sig_line'],
                'kind': mem['kind'],
                'class': mem['class_fqcn'],
                'member': mem['name'],
                'is_ctor': mem['is_ctor'],
                'ret': mem['ret'],
                'params': mem['params'],
                'body_open_line': mem['body_open_line'],
                'body_close_line': mem['body_close_line'],
                'indent': mem['indent'],
            })

    report = {
        'root': root,
        'generated_at': datetime.now().isoformat(timespec='seconds'),
        'files_scanned': n_files,
        'members_scanned': n_members,
        'summary': summary,
        'findings': findings,
    }
    with open(out_path, 'w', encoding='utf-8') as f:
        json.dump(report, f, ensure_ascii=False, indent=1)

    dt = time.time() - t0
    print('ast_analyzer: scanned %d files (%d members) in %.1fs'
          % (n_files, n_members, dt))
    print(summary)
    print('ast_analyzer: report -> %s (%d findings)' % (out_path, len(findings)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
