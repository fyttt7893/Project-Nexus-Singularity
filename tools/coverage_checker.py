#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""coverage_checker.py — NexusLoader API 面覆盖率只读统计（V9.1 重建版）.

遍历 src 全部 .java，对每个**有体**方法/构造器分类：
  state       方法体访问 `__nexus_` 字段（状态化）
  traced      方法体含 BehaviorProbe.record（行为留痕）
  handwritten 非平凡体但无留痕（手写真实逻辑——合法；含 private 空构造器
              合法惯用法豁免，坑 5）
  empty       空壳（ast_analyzer 六类之一，要求 =0）

输出：
  coverage: XX.XXX% (total = state + traced + handwritten, empty=N)
  四类计数与六类明细。empty > 0 或 coverage < 100% 时退出码 1（门禁）。

用法：
    python3 tools/coverage_checker.py [src_dir]
只读：不修改任何源文件。默认扫描 <脚本目录>/../src。
"""

import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from ast_analyzer import KINDS, analyze_file, iter_java_files  # noqa: E402


def main(argv=None):
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.abspath(argv[1]) if len(argv) > 1 \
        else os.path.normpath(os.path.join(here, '..', 'src'))
    if not os.path.isdir(root):
        print('coverage_checker: no such directory: %s' % root, file=sys.stderr)
        return 2

    t0 = time.time()
    counts = {'state': 0, 'traced': 0, 'handwritten': 0, 'empty': 0}
    kinds = {k: 0 for k in KINDS}
    n_members = 0
    n_files = 0
    for path in iter_java_files(root):
        rel = os.path.relpath(path, root).replace(os.sep, '/')
        try:
            info = analyze_file(path, rel)
        except Exception as e:
            print('coverage_checker: WARN parse %s: %r' % (rel, e),
                  file=sys.stderr)
            continue
        n_files += 1
        for mem in info['members']:
            n_members += 1
            if mem['behavior'] == 'state':
                counts['state'] += 1
            elif mem['behavior'] == 'traced':
                counts['traced'] += 1
            elif mem['kind'] is not None:
                counts['empty'] += 1
                kinds[mem['kind']] += 1
            else:
                counts['handwritten'] += 1

    total = counts['state'] + counts['traced'] + counts['handwritten']
    denom = total + counts['empty']
    coverage = 100.0 if denom == 0 else (100.0 * total / denom)
    print('coverage: %.3f%% (total = state + traced + handwritten, empty=%d)'
          % (coverage, counts['empty']))
    print('total: %d members in %d files (%.1fs)'
          % (denom, n_files, time.time() - t0))
    print('state: %d, traced: %d, handwritten: %d'
          % (counts['state'], counts['traced'], counts['handwritten']))
    print('六类明细: ' + ', '.join('%s=%d' % (k, kinds[k]) for k in KINDS))

    if counts['empty'] > 0 or coverage < 100.0:
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
