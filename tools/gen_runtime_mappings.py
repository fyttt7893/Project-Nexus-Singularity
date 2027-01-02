#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_runtime_mappings.py — NexusIRemapper 内置 tiny 映射表生成器（SA-1.1）.

把 Mojang 官方 ProGuard 客户端映射（data/mappings/1.21.1_client_mappings.txt，
格式：`net.minecraft.X -> abc:` 类行 + 缩进成员行）转换为 NexusIRemapper
（src/nexus/translate/NexusIRemapper.java）可解析的 tiny v1 方言块，并幂等地
写入 resources/nexus/obf/runtime_mappings.tiny 的 `# version 1.21.1` 标记处
（原地替换该版本旧块，其它版本块 1.16.5/1.18.2/1.20.4/24w06a 原样保留）。

tiny v1 方言（与 runtime_mappings.tiny 现有格式逐字段一致，真 TAB 分隔）：
    c\t<obf>\t<mojmap>                    类行（official=obf 短名，named=mojmap 全名）
    m\t<obfName>\t<mojmapName>\t<desc>    方法行（desc = mojmap 空间 JVM 描述符）
    f\t<obfName>\t<mojmapName>\t<desc>    字段行（同构）
    成员行归属其上方最近的类行（owner 作用域）。

desc 转换（to_jvm_desc）：ProGuard 成员签名里的类型是 Java 源码形态
（`int`、`net.minecraft.X[]`），需转成 JVM 描述符（`I`、`[Lnet/minecraft/X;`）。
Mojang 官方映射的成员签名本身写在 mojmap（original/named）空间——左值即开发名；
但为防御其它来源的 ProGuard 表（成员类型以 obf 短名引用），类型名若命中
obf→mojmap 类映射则替换为 mojmap 全名，保证输出 desc 恒为 mojmap 空间
（NexusIRemapper.mapMethodName 以 mojmap desc 与行内 desc 比对消歧重载）。

用法：
    python3 tools/gen_runtime_mappings.py                # 生成并写回内置表
    python3 tools/gen_runtime_mappings.py --check        # 只校验不写入（CI 用）
    python3 tools/gen_runtime_mappings.py --input <proguard.txt> --output <tiny>
退出码：0 = 成功；1 = 输入缺失/解析失败/校验失败。幂等：重复运行输出字节不变。
"""

import argparse
import hashlib
import os
import re
import sys

VERSION = "1.21.1"
MARKER = "# version " + VERSION

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_INPUT = os.path.join(REPO_ROOT, "data", "mappings",
                             VERSION + "_client_mappings.txt")
DEFAULT_OUTPUT = os.path.join(REPO_ROOT, "resources", "nexus", "obf",
                              "runtime_mappings.tiny")

CLASS_RE = re.compile(r"^(\S+) -> (\S+):$")
METHOD_RE = re.compile(r"^(\S+)\s+([^\s()]+)\((.*)\)$")
FIELD_RE = re.compile(r"^(\S+)\s+(\S+)$")
LINE_NO_RE = re.compile(r"^\d+:\d+:")

PRIMITIVES = {
    "void": "V", "boolean": "Z", "byte": "B", "short": "S", "int": "I",
    "long": "J", "float": "F", "double": "D", "char": "C",
}


def to_jvm_desc(java_type, obf_to_named):
    """Java 类型名 → JVM 描述符（含 desc 内 obf→mojmap 防御转换）。"""
    dims = 0
    t = java_type
    while t.endswith("[]"):
        dims += 1
        t = t[:-2]
    if t in PRIMITIVES:
        base = PRIMITIVES[t]
    else:
        # 防御：成员签名类型若为 obf 短名（非 Mojang 官方表形态），转回 mojmap
        t = obf_to_named.get(t, t)
        base = "L" + t.replace(".", "/") + ";"
    return "[" * dims + base


def parse_proguard(path):
    """解析 ProGuard 映射 → (class_rows, member_rows, obf_to_named)。

    class_rows:  [(obf, named), ...]（文件序）
    member_rows: [(owner_idx, kind, obf_name, mojmap_name, desc), ...]（文件序，
                 owner_idx 指向 class_rows 下标，即成员归属其上方最近类行）
    """
    class_rows = []
    member_rows = []
    obf_to_named = {}
    owner_idx = -1
    with open(path, "r", encoding="utf-8") as f:
        for lineno, raw in enumerate(f, 1):
            line = raw.rstrip("\n").rstrip("\r")
            if not line or line.startswith("#"):
                continue
            if not line.startswith(" ") and line.endswith(":"):
                m = CLASS_RE.match(line)
                if not m:
                    raise SystemExit(
                        "gen_runtime_mappings: bad class line %d: %r" % (lineno, line))
                named, obf = m.group(1), m.group(2)
                if obf in obf_to_named and obf_to_named[obf] != named:
                    raise SystemExit(
                        "gen_runtime_mappings: duplicate obf %r at line %d" % (obf, lineno))
                obf_to_named[obf] = named
                owner_idx = len(class_rows)
                class_rows.append((obf, named))
                continue
            s = line.strip()
            if "->" not in s:
                continue
            s = LINE_NO_RE.sub("", s)
            left, obf_name = s.rsplit("->", 1)
            obf_name = obf_name.strip()
            left = left.strip()
            if "(" in left:
                m = METHOD_RE.match(left)
                if not m or owner_idx < 0:
                    raise SystemExit(
                        "gen_runtime_mappings: bad method line %d: %r" % (lineno, line))
                ret, name, args = m.group(1), m.group(2), m.group(3)
                parts = [a.strip() for a in args.split(",") if a.strip()]
                desc = "(" + "".join(
                    to_jvm_desc(a, obf_to_named) for a in parts) + ")" \
                    + to_jvm_desc(ret, obf_to_named)
                member_rows.append((owner_idx, "m", obf_name, name, desc))
            else:
                m = FIELD_RE.match(left)
                if not m or owner_idx < 0:
                    raise SystemExit(
                        "gen_runtime_mappings: bad field line %d: %r" % (lineno, line))
                ftype, name = m.group(1), m.group(2)
                member_rows.append((owner_idx, "f", obf_name, name,
                                    to_jvm_desc(ftype, obf_to_named)))
    if not class_rows:
        raise SystemExit("gen_runtime_mappings: no class lines parsed from " + path)
    return class_rows, member_rows, obf_to_named


def build_block(class_rows, member_rows, input_path):
    """生成 `# version 1.21.1` 块：类行后紧跟该类成员行（owner 作用域）。"""
    out = [MARKER]
    try:
        with open(input_path, "rb") as f:
            sha1 = hashlib.sha1(f.read()).hexdigest()
    except OSError:
        sha1 = "unknown"
    out.append("# generated by tools/gen_runtime_mappings.py from %s "
               "(official Mojang client mappings, sha1 %s); do not edit by hand"
               % (os.path.relpath(input_path, REPO_ROOT).replace(os.sep, "/"), sha1))
    buckets = [[] for _ in class_rows]
    for owner_idx, kind, obf_name, mojmap_name, desc in member_rows:
        buckets[owner_idx].append((kind, obf_name, mojmap_name, desc))
    for i, (obf, named) in enumerate(class_rows):
        out.append("c\t%s\t%s" % (obf, named))
        for kind, obf_name, mojmap_name, desc in buckets[i]:
            out.append("%s\t%s\t%s\t%s" % (kind, obf_name, mojmap_name, desc))
    return out


def replace_version_block(tiny_lines, block_lines):
    """把 block_lines 写入 `# version 1.21.1` 标记处（幂等替换该版本旧块）。"""
    start = -1
    for i, ln in enumerate(tiny_lines):
        if ln.rstrip("\r") == MARKER:
            start = i
            break
    if start < 0:
        # 无既有标记：插到下一个版本标记（如 24w06a）之前，否则追加到末尾
        insert_at = len(tiny_lines)
        for i, ln in enumerate(tiny_lines):
            if ln.startswith("# version ") and ln.strip() != MARKER:
                insert_at = i
                break
        return tiny_lines[:insert_at] + block_lines + tiny_lines[insert_at:]
    end = len(tiny_lines)
    for i in range(start + 1, len(tiny_lines)):
        if tiny_lines[i].startswith("# version "):
            end = i
            break
    return tiny_lines[:start] + block_lines + tiny_lines[end:]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--input", default=DEFAULT_INPUT,
                    help="ProGuard client mappings (default: %s)" % DEFAULT_INPUT)
    ap.add_argument("--output", default=DEFAULT_OUTPUT,
                    help="tiny v1 table to update (default: %s)" % DEFAULT_OUTPUT)
    ap.add_argument("--check", action="store_true",
                    help="verify only: regenerate in memory and diff against output")
    args = ap.parse_args(argv)

    if not os.path.isfile(args.input):
        print("gen_runtime_mappings: input not found: %s" % args.input, file=sys.stderr)
        print("  download the official Mojang %s client mappings first, e.g. from"
              % VERSION, file=sys.stderr)
        print("  https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
              file=sys.stderr)
        return 1

    class_rows, member_rows, _ = parse_proguard(args.input)
    block = build_block(class_rows, member_rows, args.input)

    with open(args.output, "r", encoding="utf-8") as f:
        existing = f.read()
    tiny_lines = existing.split("\n")
    new_lines = replace_version_block(tiny_lines, block)
    new_text = "\n".join(new_lines)
    if not new_text.endswith("\n"):
        new_text += "\n"

    print("gen_runtime_mappings: %s: %d classes + %d members = %d entries"
          % (VERSION, len(class_rows), len(member_rows), len(class_rows) + len(member_rows)))
    if args.check:
        if new_text == existing:
            print("gen_runtime_mappings: --check OK (output up to date)")
            return 0
        print("gen_runtime_mappings: --check FAILED (output stale; rerun without --check)",
              file=sys.stderr)
        return 1
    if new_text == existing:
        print("gen_runtime_mappings: %s already up to date (idempotent no-op)"
              % os.path.relpath(args.output, REPO_ROOT))
        return 0
    with open(args.output, "w", encoding="utf-8", newline="\n") as f:
        f.write(new_text)
    print("gen_runtime_mappings: wrote %s (%d lines, %.1f MB)"
          % (os.path.relpath(args.output, REPO_ROOT), len(new_lines),
             len(new_text.encode("utf-8")) / (1024.0 * 1024.0)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
