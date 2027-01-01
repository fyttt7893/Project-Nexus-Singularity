#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""tools/bootstrap_whitelist_check.py — bootstrap 白名单闭包自检工具（R7-1 / round7_plan R7-2）。

背景（R6-13 事故防再犯）：
  NexusAgent.appendBootstrapHooks 把 agent jar 中 keep 正则匹配的条目提取为临时
  hooks-boot jar 追加到 bootstrap 类加载器搜索路径（bundler 宿主捕获通道）。
  铁律：白名单类的「解析期可达引用闭包」必须 ⊆ 白名单 ∪ JDK——否则 bootstrap
  副本在解析（链接/类初始化/实例化）时 NoClassDefFoundError → 混沌全灭
  （v1 白名单含 ModArtifact，其 Builder <init> 引用 nexus/core/Ecosystem，
  混沌 73 mod 场景 ModScanner 触发 ModArtifact 装载时 NCDFE 中断 boot）。

判定策略（对白名单类常量池引用保守分四级，纯 Python 只读解析，不起 JVM）：
  OK-whitelist  引用类 ∈ 白名单（keep 正则匹配的 .class 条目，含嵌套类）
  OK-jdk        引用类 ∈ JDK（java./javax./jdk./sun./com.sun. 前缀）
  FAIL          解析期可达违例——引用出现在以下三种 JVM 规范强制解析/必然执行
                的上下文，且不被「可捕获 NoClassDefFoundError 的 try-catch」守护：
                  a. super_class / interfaces（链接期解析，无条件）
                  b. <clinit> 代码（类初始化即执行）
                  c. <init> 代码（实例化即执行——R6-13 Builder 形态）
  WARN          其余非白名单非 JDK 引用（静态分析不可靠，输出供人工核对源码注释）：
                  - try-catch 守护的方法体引用（如 SideDetector.detect →
                    nexus.translate.TranslationEngine，catch(Throwable) 吞 NCDFE）
                  - 普通方法体/签名级惰性引用（如 SideDetector.filterForEnv →
                    nexus.core.ModArtifact——非注入路径，懒解析永不触发，见
                    NexusAgent.appendBootstrapHooks 注释）
                  - 常量池残留（StackMapTable/Signature 属性等，无指令上下文）

keep 正则来源：默认从 src/nexus/agent/NexusAgent.java 的
Pattern.compile(...) 调用逐字提取（与运行时语义同源，防双源漂移）；源不可读
或提取失败时回退内置 v2 默认值并显式提示。--keep-regex 可覆盖（v1 复现测试用）。

用法：
  python3 tools/bootstrap_whitelist_check.py [--jar dist/nexus-loader.jar]
      [--agent-src src/nexus/agent/NexusAgent.java] [--keep-regex REGEX] [--json]

退出码：0 = PASS（允许含 WARN，WARN 不阻断）；1 = FAIL（解析期可达违例 / 白名单
不可解析）；2 = 致命错误（jar 缺失或不可读等，无法证明闭包干净）。
"""

import argparse
import codecs
import json
import os
import re
import struct
import sys
import zipfile

# JDK 类前缀（任务口径 java./javax./jdk./sun. + JDK 内部 com.sun.）
JDK_PREFIXES = ("java/", "javax/", "jdk/", "sun/", "com/sun/")

# 内置回退 keep 正则（v2，与 NexusAgent.appendBootstrapHooks 逐字同步；仅当源提取失败时使用）
DEFAULT_KEEP_REGEX = (r"nexus/hooks/.+\.class"
                      r"|nexus/load/SideDetector(\$.+)?\.class"
                      r"|nexus/core/NexusLogger(\$.+)?\.class"
                      r"|nexus/obf/dedicatedserver\.properties")

# 能捕获 NoClassDefFoundError 的 catch 类型（NCDFE extends LinkageError extends
# Error；catch(Exception) 不算守护）。0 = any（finally/try-with-resources 合成）。
NCDFE_CATCHERS = {0, "java/lang/Throwable", "java/lang/Error",
                  "java/lang/LinkageError", "java/lang/NoClassDefFoundError"}

# 常量池 tag
CP_UTF8, CP_INT, CP_FLOAT, CP_LONG, CP_DOUBLE = 1, 3, 4, 5, 6
CP_CLASS, CP_STRING, CP_FIELDREF, CP_METHODREF, CP_IMETHODREF = 7, 8, 9, 10, 11
CP_NAT, CP_MHANDLE, CP_MTYPE, CP_DYNAMIC, CP_INDY = 12, 15, 16, 17, 18


# ===========================================================================
# class 文件只读解析（魔数/常量池/方法表/Code 异常表/BootstrapMethods）
# ===========================================================================

class Reader(object):
    __slots__ = ("data", "pos")

    def __init__(self, data, pos=0):
        self.data = data
        self.pos = pos

    def u1(self):
        v = self.data[self.pos]
        self.pos += 1
        return v

    def u2(self):
        v = struct.unpack_from(">H", self.data, self.pos)[0]
        self.pos += 2
        return v

    def u4(self):
        v = struct.unpack_from(">I", self.data, self.pos)[0]
        self.pos += 4
        return v

    def take(self, n):
        v = self.data[self.pos:self.pos + n]
        if len(v) != n:
            raise ValueError("class 数据越界")
        self.pos += n
        return v


def parse_constant_pool(r):
    count = r.u2()
    cp = {}
    i = 1
    while i < count:
        tag = r.u1()
        if tag == CP_UTF8:
            cp[i] = (tag, r.take(r.u2()).decode("utf-8", "replace"))
        elif tag in (CP_INT, CP_FLOAT):
            r.take(4)
        elif tag in (CP_LONG, CP_DOUBLE):
            r.take(8)
            i += 1  # 8 字节常量占两个槽位
        elif tag in (CP_CLASS, CP_STRING, CP_MTYPE):
            cp[i] = (tag, r.u2())
        elif tag in (CP_FIELDREF, CP_METHODREF, CP_IMETHODREF, CP_NAT,
                     CP_DYNAMIC, CP_INDY):
            cp[i] = (tag, r.u2(), r.u2())
        elif tag == CP_MHANDLE:
            cp[i] = (tag, r.u1(), r.u2())
        else:
            raise ValueError("未知常量池 tag=%d（i=%d）" % (tag, i))
        i += 1
    return cp


def utf8(cp, idx):
    ent = cp.get(idx)
    return ent[1] if ent and ent[0] == CP_UTF8 else None


def const_class_name(cp, idx):
    """CONSTANT_Class 索引 -> 类名（内部形式，可能是数组描述符）。"""
    ent = cp.get(idx)
    if not ent or ent[0] != CP_CLASS:
        return None
    return utf8(cp, ent[1])


def elem_type(name):
    """类名规范化：数组描述符/对象描述符 -> 内部类名；基本类型返回 None。"""
    if name is None:
        return None
    name = name.lstrip("[")
    if name.startswith("L") and name.endswith(";"):
        name = name[1:-1]
    if not name or "/" not in name:
        return None  # 基本类型 / 非类形态
    return name


def descriptor_classes(desc):
    """字段/方法描述符中的全部类类型（L...; 形式）。"""
    if not desc:
        return []
    return re.findall(r"L([^;]+);", desc)


def parse_attributes(r, cp):
    """属性表 -> [(name, Reader(payload起始)), ...]（payload 由调用方按需解析）。"""
    out = []
    for _ in range(r.u2()):
        name = utf8(cp, r.u2()) or "?"
        length = r.u4()
        out.append((name, Reader(r.data, r.pos)))
        r.pos += length
    return out


def parse_member_list(r, cp):
    members = []
    for _ in range(r.u2()):
        access = r.u2()
        name = utf8(cp, r.u2()) or "?"
        desc = utf8(cp, r.u2()) or ""
        attrs = parse_attributes(r, cp)
        members.append({"name": name, "desc": desc, "access": access, "attrs": attrs})
    return members


def parse_code_attr(r):
    """Code 属性 payload -> (code bytes, 异常表[(start,end,handler,catch_idx)])。"""
    r.u2()  # max_stack
    r.u2()  # max_locals
    clen = r.u4()
    code = r.take(clen)
    ex = []
    for _ in range(r.u2()):
        s, e, h, c = r.u2(), r.u2(), r.u2(), r.u2()
        ex.append((s, e, h, c))
    return code, ex


def parse_bootstrap_methods_attr(r):
    """BootstrapMethods 属性 -> [(method_handle_idx, [arg_idx...]), ...]。"""
    out = []
    for _ in range(r.u2()):
        mh = r.u2()
        args = [r.u2() for _ in range(r.u2())]
        out.append((mh, args))
    return out


def mhandle_target_class(cp, mh_idx):
    """MethodHandle -> 其目标 Fieldref/Methodref 的类名。"""
    ent = cp.get(mh_idx)
    if not ent or ent[0] != CP_MHANDLE:
        return None
    ref = cp.get(ent[2])
    if not ref or ref[0] not in (CP_FIELDREF, CP_METHODREF, CP_IMETHODREF):
        return None
    return const_class_name(cp, ref[1])


# --------------------------- 字节码指令解码 ---------------------------

# 操作数长度表（cp 引用类操作码在 decode 中单独处理）
_OPND = {}
for _op in list(range(0x15, 0x1A)) + list(range(0x36, 0x3B)):  # load/store 局部变量
    _OPND[_op] = 1
for _op in range(0x99, 0xA9):  # 分支族 ifeq..jsr
    _OPND[_op] = 2
for _op in range(0xB2, 0xB9):  # getstatic..invokestatic
    _OPND[_op] = 2
_OPND.update({
    0x10: 1, 0x11: 2, 0x12: 1, 0x13: 2, 0x14: 2,  # bipush/sipush/ldc/ldc_w/ldc2_w
    0x84: 2, 0xB9: 4, 0xBA: 4, 0xBB: 2, 0xBC: 1, 0xBD: 2,  # iinc/invokeinterface/indy/new/newarray/anewarray
    0xC0: 2, 0xC1: 2, 0xC5: 3, 0xC6: 2, 0xC7: 2, 0xC8: 4, 0xC9: 4,  # checkcast/instanceof/multianewarray/ifnull/ifnonnull/goto_w/jsr_w
})

# 指令助记符（报告用）
_MNEM = {0xB2: "getstatic", 0xB3: "putstatic", 0xB4: "getfield", 0xB5: "putfield",
         0xB6: "invokevirtual", 0xB7: "invokespecial", 0xB8: "invokestatic",
         0xB9: "invokeinterface", 0xBA: "invokedynamic", 0xBB: "new",
         0xBD: "anewarray", 0xC0: "checkcast", 0xC1: "instanceof",
         0xC5: "multianewarray", 0x12: "ldc", 0x13: "ldc_w"}


def _switch_len(code, off, is_table):
    """tableswitch/lookupswitch 总长（4 字节对齐相对 code 起始）。"""
    p = off + 1
    p += (4 - (p % 4)) % 4
    p += 4  # default
    if is_table:  # tableswitch: low, high, (high-low+1) 个 offset
        low = struct.unpack_from(">i", code, p)[0]
        high = struct.unpack_from(">i", code, p + 4)[0]
        p += 8 + 4 * max(high - low + 1, 0)
    else:  # lookupswitch: npairs, npairs 个 (match, offset)
        npairs = struct.unpack_from(">i", code, p)[0]
        p += 4 + 8 * max(npairs, 0)
    return p - off


def ncdf_guarded(ex_table, cp, offset):
    """指令偏移是否落在能捕获 NoClassDefFoundError 的 try 范围内。"""
    for start, end, _handler, catch_idx in ex_table:
        if not (start <= offset < end):
            continue
        if catch_idx == 0:
            return True  # any（finally / try-with-resources 合成项）
        if const_class_name(cp, catch_idx) in NCDFE_CATCHERS:
            return True
    return False


def walk_code(code, cp, ex_table, bsm_table, emit):
    """解码指令流；对每个类引用调用 emit(elem, offset, reason)。

    emit 收到的 elem 是内部类名（已数组规范化）。reason 为助记符或
    indy-bootstrap（其 class 引用来自 BootstrapMethods 属性）。
    """
    off, n = 0, len(code)
    while off < n:
        op = code[off]
        if op == 0xAA or op == 0xAB:  # tableswitch / lookupswitch
            off += _switch_len(code, off, op == 0xAA)
            continue
        if op == 0xC4:  # wide
            nxt = code[off + 1] if off + 1 < n else 0
            off += 6 if nxt == 0x84 else 4
            continue
        length = _OPND.get(op, 0)
        if op in (0xBB, 0xBD, 0xC0, 0xC1, 0xC5, 0x12, 0x13):
            idx = code[off + 1] if op == 0x12 else struct.unpack_from(">H", code, off + 1)[0]
            if op == 0x12:
                if cp.get(idx, (None,))[0] == CP_CLASS:  # ldc 只有 Class 常量才是类引用
                    name = const_class_name(cp, idx)
                    elem = elem_type(name)
                    if elem:
                        emit(elem, off, "ldc")
            else:
                elem = elem_type(const_class_name(cp, idx))
                if elem:
                    emit(elem, off, _MNEM.get(op, "op"))
        elif 0xB2 <= op <= 0xB8:  # 字段/方法访问（含引用描述符类型——解析经定义加载器）
            idx = struct.unpack_from(">H", code, off + 1)[0]
            ref = cp.get(idx)
            if ref and ref[0] in (CP_FIELDREF, CP_METHODREF):
                elem = elem_type(const_class_name(cp, ref[1]))
                if elem:
                    emit(elem, off, _MNEM.get(op, "op"))
                nat = cp.get(ref[2])
                if nat and nat[0] == CP_NAT:
                    for d_elem in descriptor_classes(utf8(cp, nat[2]) or ""):
                        emit(d_elem, off, _MNEM.get(op, "op") + " 描述符")
        elif op == 0xB9:  # invokeinterface
            idx = struct.unpack_from(">H", code, off + 1)[0]
            ref = cp.get(idx)
            if ref and ref[0] == CP_IMETHODREF:
                elem = elem_type(const_class_name(cp, ref[1]))
                if elem:
                    emit(elem, off, "invokeinterface")
                nat = cp.get(ref[2])
                if nat and nat[0] == CP_NAT:
                    for d_elem in descriptor_classes(utf8(cp, nat[2]) or ""):
                        emit(d_elem, off, "invokeinterface 描述符")
        elif op == 0xBA:  # invokedynamic：解析 BootstrapMethods 的类引用
            idx = struct.unpack_from(">H", code, off + 1)[0]
            ent = cp.get(idx)
            if ent and ent[0] == CP_INDY and ent[1] < len(bsm_table):
                mh, args = bsm_table[ent[1]]
                for name in ([mhandle_target_class(cp, mh)] if mh else []) + \
                            [const_class_name(cp, a) for a in args
                             if cp.get(a, (None,))[0] == CP_CLASS]:
                    elem = elem_type(name)
                    if elem:
                        emit(elem, off, "indy-bootstrap")
        off += 1 + length


# ===========================================================================
# keep 正则提取（与 NexusAgent 源码逐字同步）
# ===========================================================================

def extract_keep_regex(agent_src):
    """从 NexusAgent.java 的 Pattern.compile(...) 提取 keep 正则；失败返回 None。"""
    try:
        with open(agent_src, encoding="utf-8") as f:
            text = f.read()
    except OSError:
        return None
    m = re.search(r"Pattern\s*\.\s*compile\s*\(", text)
    if not m:
        return None
    i, lits = m.end(), []
    while i < len(text):
        c = text[i]
        if c == '"':  # 收集一个 Java 字符串字面量（保留转义原样）
            j = i + 1
            while j < len(text) and text[j] != '"':
                j += 2 if text[j] == "\\" else 1
            if j >= len(text):
                return None
            lits.append(text[i + 1:j])
            i = j + 1
        elif c == ")":
            break
        else:
            i += 1
    if not lits:
        return None
    try:
        raw = "".join(lits)
        # Java 反转义（\\ -> \，\" -> "；内容为 ASCII 正则，unicode_escape 足够）
        unescaped = codecs.decode(raw, "unicode_escape")
        re.compile(unescaped)
        if not re.fullmatch(unescaped, "nexus/hooks/NexusHooks.class"):
            return None  # 提取结果不含已知 hooks 条目 -> 视为提取失败
        return unescaped
    except (ValueError, re.error):
        return None


# ===========================================================================
# 白名单类闭包分析
# ===========================================================================

def analyze_class(data, whitelist_set):
    """解析单个白名单类 -> {
        this, ok_wl:set, ok_jdk:set,
        findings: {elem: [ctx...]}  ctx=(bucket, guarded, where, reason)
    }；解析失败抛异常（由调用方转 FAIL——无法证明闭包干净）。
    """
    r = Reader(data)
    if r.u4() != 0xCAFEBABE:
        raise ValueError("非 class 文件（魔数错误）")
    r.u2(), r.u2()  # minor, major
    cp = parse_constant_pool(r)
    r.u2()  # access_flags
    this_name = const_class_name(cp, r.u2()) or "?"
    super_idx = r.u2()
    interfaces = [r.u2() for _ in range(r.u2())]
    _fields = parse_member_list(r, cp)
    methods = parse_member_list(r, cp)
    class_attrs = parse_attributes(r, cp)

    bsm_table = []
    for name, pr in class_attrs:
        if name == "BootstrapMethods":
            bsm_table = parse_bootstrap_methods_attr(pr)

    ok_wl, ok_jdk, findings = set(), set(), {}
    seen = set()

    def classify(elem):
        if elem == this_name or elem in whitelist_set:
            return "wl"
        if elem.startswith(JDK_PREFIXES):
            return "jdk"
        return None

    def record(elem, bucket, guarded, where, reason):
        verdict = classify(elem)
        if verdict == "wl":
            ok_wl.add(elem)
        elif verdict == "jdk":
            ok_jdk.add(elem)
        else:
            findings.setdefault(elem, set()).add((bucket, guarded, where, reason))

    # ---- 链接期：super / interfaces ----
    if super_idx:
        elem = elem_type(const_class_name(cp, super_idx))
        if elem:
            seen.add(elem)
            record(elem, "LINK", False, "super_class", "extends 解析")
    for k, ifc in enumerate(interfaces):
        elem = elem_type(const_class_name(cp, ifc))
        if elem:
            seen.add(elem)
            record(elem, "LINK", False, "interfaces[%d]" % k, "implements 解析")

    def emit_for(bucket, mname):
        def emit(elem, offset, reason):
            seen.add(elem)
            record(elem, bucket, ncdf_guarded(ex_table, cp, offset),
                   "%s @+%d" % (mname, offset), reason)
        return emit

    # ---- 方法：签名（描述符/throws）+ Code 指令 + 异常表 catch_type ----
    for m in methods:
        bucket = "CLINIT" if m["name"] == "<clinit>" else \
                 "INIT" if m["name"] == "<init>" else "BODY"
        code, ex_table, throws = None, [], []
        for aname, pr in m["attrs"]:
            if aname == "Code":
                code, ex_table = parse_code_attr(pr)
            elif aname == "Exceptions":
                for _ in range(pr.u2()):
                    throws.append(const_class_name(cp, pr.u2()))
        # 方法签名描述符：方法解析时经定义加载器装载（<init> 实例化即触发，保守 FAIL）
        for elem in descriptor_classes(m["desc"]):
            record(elem, bucket, bucket == "BODY", "%s 签名" % m["name"], "descriptor")
            seen.add(elem)
        for name in throws:  # throws 子句：异常分派期惰性解析
            elem = elem_type(name)
            if elem:
                record(elem, bucket, bucket == "BODY",
                       "%s throws" % m["name"], "异常表声明")
                seen.add(elem)
        for _start, _e, _h, catch_idx in ex_table:  # catch_type：异常分派期惰性
            if catch_idx:
                elem = elem_type(const_class_name(cp, catch_idx))
                if elem:
                    record(elem, bucket, True, "%s catch" % m["name"], "catch_type")
                    seen.add(elem)
        if code is not None:
            walk_code(code, cp, ex_table, bsm_table, emit_for(bucket, m["name"]))

    # ---- 字段签名（访问期惰性解析）----
    for f in _fields:
        for elem in descriptor_classes(f["desc"]):
            record(elem, "BODY", True, "字段 %s 签名" % f["name"], "field-descriptor")
            seen.add(elem)

    # ---- 常量池残留（StackMapTable/Signature 等属性引用，无指令上下文）----
    for idx, ent in cp.items():
        if ent[0] != CP_CLASS:
            continue
        elem = elem_type(const_class_name(cp, idx))
        if not elem or elem in seen or elem == this_name:
            continue
        verdict = classify(elem)
        if verdict == "wl":
            ok_wl.add(elem)
        elif verdict == "jdk":
            ok_jdk.add(elem)
        else:
            findings.setdefault(elem, set()).add(
                ("POOL", True, "常量池", "StackMapTable/Signature 残留"))

    return {"this": this_name, "ok_wl": ok_wl, "ok_jdk": ok_jdk, "findings": findings}


def verdict_of(contexts):
    """contexts -> 'FAIL' | 'WARN'。FAIL=解析期可达且未受 NCDFE 守护。"""
    for bucket, guarded, _where, _reason in contexts:
        if bucket in ("LINK", "CLINIT", "INIT") and not guarded:
            return "FAIL"
    return "WARN"


def fmt_ctx(bucket, guarded, where, reason):
    """单条引用上下文的人类可读描述（四级分类语义见模块头）。"""
    if bucket == "LINK":
        return "链接期解析 %s（%s）——JVM 规范强制" % (where, reason)
    if bucket == "CLINIT":
        return "<clinit> 类初始化 %s（%s）%s" % (
            where, reason, "【try-catch 守护】" if guarded else "【未守护】")
    if bucket == "INIT":
        return "<init> 实例化初始化 %s（%s）%s" % (
            where, reason, "【try-catch 守护】" if guarded else "【未守护】")
    if bucket == "BODY":
        return "方法体/签名 %s（%s）%s" % (
            where, reason,
            "【try-catch 守护·惰性】" if guarded
            else "【未守护·非解析期路径——人工核对源码注释】")
    return "常量池残留 %s（%s）——无指令上下文" % (where, reason)


def main():
    ap = argparse.ArgumentParser(description="bootstrap 白名单闭包自检（R7-1）")
    ap.add_argument("--jar", default="dist/nexus-loader.jar", help="agent jar（默认 dist/nexus-loader.jar）")
    ap.add_argument("--agent-src", default="src/nexus/agent/NexusAgent.java",
                    help="NexusAgent.java 源（提取 keep 正则）")
    ap.add_argument("--keep-regex", default=None, help="覆盖 keep 正则（测试用，如 v1 复现）")
    ap.add_argument("--json", action="store_true", help="JSON 输出")
    args = ap.parse_args()

    if not os.path.isfile(args.jar):
        print("[bootstrap-whitelist] FATAL — jar 不存在: %s" % args.jar)
        return 2

    keep, keep_src = args.keep_regex, "命令行参数"
    if keep is None:
        keep = extract_keep_regex(args.agent_src)
        keep_src = ("源码提取: %s（appendBootstrapHooks 同步）" % args.agent_src) if keep else None
        if keep is None:
            keep = DEFAULT_KEEP_REGEX
            keep_src = "内置回退 v2 默认值（源提取失败: %s）" % args.agent_src
    try:
        re.compile(keep)
    except re.error as e:
        print("[bootstrap-whitelist] FATAL — keep 正则非法: %s（%s）" % (keep, e))
        return 2

    try:
        with zipfile.ZipFile(args.jar) as zf:
            entries = [i.filename for i in zf.infolist() if not i.is_dir()]
            matched = [n for n in entries if re.fullmatch(keep, n)]
            class_entries = sorted(n for n in matched if n.endswith(".class"))
            resources = sorted(n for n in matched if not n.endswith(".class"))
            blobs = {n: zf.read(n) for n in class_entries}
    except (OSError, zipfile.BadZipFile, ValueError) as e:
        print("[bootstrap-whitelist] FATAL — jar 读取失败: %s" % e)
        return 2

    whitelist_set = {n[:-len(".class")] for n in class_entries}

    errors, warns, fails = [], [], []
    ok_wl_all, ok_jdk_all = set(), set()
    per_class = []
    for entry in class_entries:
        try:
            info = analyze_class(blobs[entry], whitelist_set)
        except (ValueError, struct.error, IndexError, KeyError) as e:
            errors.append("%s: 解析失败（无法证明闭包干净）: %s" % (entry, e))
            continue
        ok_wl_all |= info["ok_wl"]
        ok_jdk_all |= info["ok_jdk"]
        cls_warns, cls_fails = [], []
        for elem in sorted(info["findings"]):
            contexts = sorted(info["findings"][elem])
            verdict = verdict_of(contexts)
            detail = "; ".join(fmt_ctx(b, g, w, r) for b, g, w, r in contexts)
            item = {"ref": elem, "class": info["this"], "contexts": [
                {"bucket": b, "guarded": g, "where": w, "reason": r} for b, g, w, r in contexts]}
            if verdict == "FAIL":
                cls_fails.append((elem, detail))
                fails.append(item)
            else:
                cls_warns.append((elem, detail))
                warns.append(item)
        per_class.append((entry, cls_warns, cls_fails))

    result = "FAIL" if (fails or errors or not class_entries) else "PASS"

    if args.json:
        print(json.dumps({
            "result": result, "keep_regex": keep, "keep_regex_source": keep_src,
            "jar": args.jar,
            "whitelist_classes": class_entries, "whitelist_resources": resources,
            "ok_whitelist_refs": sorted(ok_wl_all), "ok_jdk_refs": sorted(ok_jdk_all),
            "warns": warns, "violations": fails, "errors": errors,
        }, ensure_ascii=False, indent=1))
        return 1 if result == "FAIL" else 0

    # ---------------- 人类可读报告 ----------------
    print("== bootstrap 白名单闭包自检（tools/bootstrap_whitelist_check.py） ==")
    print("jar: %s" % args.jar)
    print("keep 正则: %s" % keep_src)
    print("keep 正则内容: %s" % keep)
    if not class_entries:
        print("[bootstrap-whitelist] FAIL — keep 正则命中 0 个 .class 条目（正则失效或 jar 布局变更）")
        return 1
    print("白名单条目 %d（%d class + %d resource）：" % (
        len(class_entries) + len(resources), len(class_entries), len(resources)))
    for n in class_entries:
        print("  [class]    %s" % n)
    for n in resources:
        print("  [resource] %s" % n)
    for entry, cls_warns, cls_fails in per_class:
        if cls_warns or cls_fails:
            print("  ── %s ──" % entry)
            for elem, detail in cls_warns:
                print("    WARN %s ← %s" % (elem, detail))
            for elem, detail in cls_fails:
                print("    FAIL %s ← %s" % (elem, detail))
    for msg in errors:
        print("[bootstrap-whitelist] FAIL — %s" % msg)
    if fails:
        print("[bootstrap-whitelist] FAIL — 解析期可达违例 %d 条（闭包 ⊄ 白名单 ∪ JDK，"
              "bootstrap 副本将 NCDFE——R6-13 形态）：" % len(fails))
        for item in fails:
            print("  违例: %s 引用者 %s" % (item["ref"], item["class"]))
            for c in item["contexts"]:
                print("    - %s" % fmt_ctx(c["bucket"], c["guarded"],
                                         c["where"], c["reason"]))
    if fails or errors:
        return 1
    print("[bootstrap-whitelist] PASS — %d 个白名单类解析期可达引用闭包 ⊆ 白名单 ∪ JDK"
          "（whitelist 引用 %d / JDK 引用 %d / WARN %d 条供人工核）"
          % (len(class_entries), len(ok_wl_all), len(ok_jdk_all), len(warns)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
