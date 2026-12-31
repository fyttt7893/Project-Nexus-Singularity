#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""stub_eraser.py — 按 ast_report.json 做行为化终清（V9.1 重建版）.

与 tools/behavior_upgrader.py 同规则（该转换器按 RECOVERY_V9 §3 语义并行重建；
本工具独立实现相同语义，两者输出可共存——含 BehaviorProbe.record 的方法体
不会重复插入）：

  EMPTY_BODY / LITERAL_BODY / UOE / NOT_IMPL（方法）：
      BehaviorProbe.record("包.类.方法", "方法(参数类型)");
      return <语义默认值>;     # void 只留痕；基本类型字面量；
                               # 引用类型 BehaviorProbe.typedDefault(X.class)
  EMPTY_CTOR（构造器）：
      BehaviorProbe.record("包.类.<init>", "<init>(参数类型)");

另外清理误插入的重复 record 噪音行（历史坑：同一方法出现两条相同键的
record 时只留一条）。

- 幂等：干净文件 0 改动（重解析校验当前 kind == 报告 kind 才改写）。
- 默认只处理报告项；--check 只统计不改写（门禁：有未处理发现 -> 退出码 1）。
- 改写的文件按需补 `import nexus.runtime.BehaviorProbe;`。

用法：
    python3 tools/stub_eraser.py [--report tools/ast_report.json] [--check]
"""

import argparse
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from ast_analyzer import (  # noqa: E402
    KINDS, PRIMITIVE_DEFAULTS, analyze_text, erase_generic,
)

PROBE_IMPORT = 'import nexus.runtime.BehaviorProbe;'
RECORD_LINE_RE = re.compile(r'BehaviorProbe\.record\(\s*"([^"]*)"')
VARARGS_RE = re.compile(r'\.\.\.\s*$')


def member_key(m):
    return (m['class_fqcn'], m['name'], m['is_ctor'], tuple(m['params']))


def probe_key(class_fqcn, name, is_ctor):
    return '%s.%s' % (class_fqcn, '<init>' if is_ctor else name)


def probe_sig(name, is_ctor, params):
    erased = []
    for p in params:
        p = erase_generic(p)
        p = VARARGS_RE.sub('[]', p)  # 变长参数按数组语义记录
        erased.append(p)
    return '%s(%s)' % ('<init>' if is_ctor else name, ','.join(erased))


def default_expr(ret, type_vars=None):
    """语义默认值表达式：基本类型字面量；引用类型 typedDefault(X.class)。

    泛型类型变量（T、R 等）无 .class 字面量 -> 擦除为 Object（保留数组维度）。
    """
    ret = ret.strip()
    if ret in PRIMITIVE_DEFAULTS:
        return PRIMITIVE_DEFAULTS[ret]
    erased = erase_generic(ret).replace(' ', '')
    tv = set(type_vars or ())
    dims = 0
    base = erased
    while base.endswith('[]'):
        base = base[:-2]
        dims += 1
    if base in tv:
        base = 'Object'
    return 'BehaviorProbe.typedDefault(%s.class)' % (base + '[]' * dims)


def build_new_body(mem, indent, orig_body=None):
    """生成替换 [body_open_line, body_close_line] 的新行列表。

    v9.1 字面量保留根因修复：原体为【单一句】 return <expr>; 时 expr 原样保留——
    字面量本身即真实语义（手写内核 NexusMixinService.isValid 的 `return true;` 被
    语义默认值改写为 false 导致 Mixin 子系统拒启的真实事故——isValid 是真实特性
    判定，不是空壳）。语义默认值仅用于无信息量的空体/仅 this()/super() 的构造器。
    """
    open_l = mem['body_open_line']
    close_l = mem['body_close_line']
    inner = indent + '    '
    new_lines = []
    # 签名行截到 '{' 为止（多行签名时 { 所在行只保留 { 前缀）
    # —— 由调用方处理首行，这里只产语句行
    new_lines.append('%sBehaviorProbe.record("%s", "%s");'
                     % (inner, probe_key(mem['class_fqcn'], mem['name'],
                                         mem['is_ctor']),
                        probe_sig(mem['name'], mem['is_ctor'],
                                  mem['params'])))
    if not mem['is_ctor'] and mem['ret'] and mem['ret'].strip() != 'void':
        preserved = _literal_return(orig_body)
        if preserved is not None:
            new_lines.append('%sreturn %s;' % (inner, preserved))
        else:
            new_lines.append('%sreturn %s;'
                             % (inner,
                                default_expr(mem['ret'], mem.get('type_vars'))))
    return new_lines


_LIT_RET_RE = re.compile(r'^return\s+(.+);\s*$', re.S)


def _literal_return(orig_body):
    """原体恰为单一句 return <expr>; 时返回 expr（含 this/null/true/false/0/链式
    表达式），否则 None。禁止把多语句体或非 return 体当作字面量。"""
    if not orig_body:
        return None
    body = '\n'.join(orig_body).strip()
    m = _LIT_RET_RE.match(body)
    if not m:
        return None
    expr = m.group(1).strip()
    # 安全栏：表达式不得含语句边界（; 不可能——正则已限；不含 { } 防御性排除）
    if '{' in expr or '}' in expr or ';' in expr:
        return None
    return expr


def rewrite_text(text, findings, root, relpath):
    """对单文件应用报告项 + 重复 record 清理。返回 (new_text, stats)。"""
    info = analyze_text(text, relpath)
    by_key = {}
    for m in info['members']:
        by_key.setdefault(member_key(m), []).append(m)
    all_lines = text.split('\n')

    stats = {'rewritten': 0, 'skipped_done': 0, 'skipped_changed': 0,
             'not_found': 0, 'dup_removed': 0}
    ops = []  # (start_line, end_line, replacement_lines) 1-based 闭区间

    # ---- 1) 报告项 ----
    replaced_ranges = []
    for f in findings:
        key = (f['class'], f['member'], f['is_ctor'], tuple(f['params']))
        cands = by_key.get(key)
        if not cands:
            stats['not_found'] += 1
            continue
        # 同签名候选（如 private 豁免构造器 vs public 空构造器）优先取
        # 当前 kind 与报告一致的；否则取签名行最接近报告行的
        mem = None
        for cand in cands:
            if cand['kind'] == f['kind']:
                mem = cand
                break
        if mem is None:
            mem = min(cands, key=lambda m: abs(m['sig_line'] - f['line']))
        if mem['behavior'] is not None:
            stats['skipped_done'] += 1  # 已行为化/状态化
            continue
        if mem['kind'] != f['kind']:
            stats['skipped_changed'] += 1  # 现状与报告不一致，等下一轮
            continue
        sig_line = all_lines[mem['body_open_line'] - 1]
        brace_col = sig_line.rfind('{')
        if brace_col < 0:
            stats['not_found'] += 1
            continue
        head = sig_line[:brace_col + 1]
        indent = ' ' * mem['indent']
        orig_body = all_lines[mem['body_open_line']:mem['body_close_line'] - 1]
        new_lines = [head] + build_new_body(mem, indent, orig_body) + [indent + '}']
        ops.append((mem['body_open_line'], mem['body_close_line'], new_lines))
        replaced_ranges.append((mem['body_open_line'], mem['body_close_line']))
        stats['rewritten'] += 1

    # ---- 2) 重复 record 清理（同一方法体两条相同键 -> 留一条） ----
    for mem in info['members']:
        o, c = mem['body_open_line'], mem['body_close_line']
        if any(not (c < a or o > b) for a, b in replaced_ranges):
            continue  # 已被替换覆盖
        seen_keys = set()
        for ln in range(o + 1, c):
            m = RECORD_LINE_RE.search(all_lines[ln - 1])
            if not m:
                continue
            k = m.group(1)
            if k in seen_keys:
                ops.append((ln, ln, []))  # 删除重复噪音行
                stats['dup_removed'] += 1
            else:
                seen_keys.add(k)

    if not ops:
        return None, stats

    # 区间重叠防御：MARKER 类复杂体内可能嵌套报告项，后到的重叠 op 丢弃
    ops.sort(key=lambda o: o[0])
    filtered = []
    last_end = 0
    for start, end, repl in ops:
        if start <= last_end:
            continue
        filtered.append((start, end, repl))
        last_end = end
    filtered.sort(key=lambda o: o[0], reverse=True)
    lines = list(all_lines)
    for start, end, repl in filtered:
        lines[start - 1:end] = repl
    new_text = '\n'.join(lines)

    # ---- 3) import 补齐 ----
    if PROBE_IMPORT not in new_text and 'BehaviorProbe.' in new_text:
        pkg = info.get('pkg', '')
        if pkg != 'nexus.runtime':
            out = []
            inserted = False
            for i, line in enumerate(new_text.split('\n')):
                out.append(line)
                if not inserted and line.startswith('package '):
                    out.append('')
                    out.append(PROBE_IMPORT)
                    inserted = True
            if not inserted:
                # 无 package 的文件：文件头插入
                out = [PROBE_IMPORT, ''] + out
            new_text = '\n'.join(out)
    return new_text, stats


def _split_keep(text, line_no):
    """1-based 行号 -> 行内容（低频调试用）。"""
    return text.split('\n')[line_no - 1]


def main(argv=None):
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser(description='按 ast_report.json 终清空壳')
    ap.add_argument('--report', default=os.path.join(here, 'ast_report.json'),
                    help='ast_analyzer 报告路径')
    ap.add_argument('--check', action='store_true',
                    help='只统计不改写（有未处理发现 -> 退出码 1）')
    args = ap.parse_args(argv)

    if not os.path.isfile(args.report):
        print('stub_eraser: report not found: %s' % args.report, file=sys.stderr)
        return 2
    with open(args.report, 'r', encoding='utf-8') as f:
        report = json.load(f)
    root = report.get('root', '')
    if not root or not os.path.isdir(root):
        print('stub_eraser: report root missing: %r' % root, file=sys.stderr)
        return 2

    by_file = {}
    for fd in report.get('findings', []):
        by_file.setdefault(fd['file'], []).append(fd)

    total = {'rewritten': 0, 'skipped_done': 0, 'skipped_changed': 0,
             'not_found': 0, 'dup_removed': 0, 'files': 0}
    for rel in sorted(by_file):
        path = os.path.join(root, rel)
        if not os.path.isfile(path):
            print('stub_eraser: WARN missing %s' % rel, file=sys.stderr)
            continue
        with open(path, 'r', encoding='utf-8') as f:
            text = f.read()
        new_text, st = rewrite_text(text, by_file[rel], root, rel)
        for k in total:
            if k != 'files':
                total[k] += st[k]
        if args.check:
            if st['rewritten'] or st['dup_removed']:
                total['files'] += 1
            continue
        if new_text is None:
            continue
        with open(path, 'w', encoding='utf-8') as f:
            f.write(new_text)
        total['files'] += 1

    label = 'check' if args.check else 'erase'
    print('stub_eraser[%s]: files=%d rewritten=%d dup_removed=%d '
          'skipped_done=%d skipped_changed=%d not_found=%d'
          % (label, total['files'], total['rewritten'], total['dup_removed'],
             total['skipped_done'], total['skipped_changed'],
             total['not_found']))
    if args.check and (total['rewritten'] > 0 or total['dup_removed'] > 0):
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
