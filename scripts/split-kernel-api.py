#!/usr/bin/env python3
"""split-kernel-api.py —— v5 架构：内核 API 面 MC 类型分离（常量池精确解析版）。

规则（VerifyError 根治——MC 类型跨内核边界的类型同一性问题）：
  1. 可动域（API 包 + MC 桥接域）内编译类的常量池 CLASS 项（非字符串）含
     net/minecraft 引用 → 下沉 build/api-classes（打包 dist/lib/nexus-api.jar，
     bay 本地重映射装载：与 mod 同命名空间）。
  2. 闭包：agent 侧可动域类若真实引用已下沉类 → 一并下沉（迭代至不动点）。
  3. 硬冲突审计：内核（nexus/** 等）真实引用下沉类 → 打印 + 退出 4
     （FORCE_KEEP 白名单可豁免：内核扫描器按字符串消费的注解/枚举）。

用法: python3 split-kernel-api.py <build_dir>
"""
import os
import struct
import shutil
import sys

BUILD = sys.argv[1] if len(sys.argv) > 1 else "build"
CLASSES = os.path.join(BUILD, "classes")
API_OUT = os.path.join(BUILD, "api-classes")

MOVABLE_PREFIXES = (
    "net/minecraftforge/",
    "net/neoforged/",
    "org/bukkit/",
    "org/quiltmc/",
    "com/destroystokyo/paper/",
    "io/papermc/paper/",
    "net/minecraft/",
    "com/mojang/blaze3d/",
    "com/mojang/math/",
    "com/mojang/bridge/",
    "cpw/mods/",
    # v9.1 修复（RECOVERY_V9 坑 4）：行为化后 src/me/ichun/ 为 StubGenerator 生成域
    # （313 文件全含生成头），未列可动域时其类留 agent jar，且第 5 步硬冲突审计
    # 将其视作内核域——真实引用下沉类即 kernel/api 面硬冲突 exit 4。加入后生成域
    # 类（初始集+闭包）随 api 面下沉 bay 本地重命名空间，内核域（nexus/**、
    # com/mojang/logging 等）排除生成域（第 1/116 行收集、第 5/162 行审计均生效）。
    "me/ichun/",
    # v9.1 续（同坑 4 语义）：语料重拉后新增的生成域——fabric-api（mod 生态公共
    # API 面，class_1087 等桥接签名引用）、bungee 聊天 API（Bukkit 生态）、
    # Render Pearl（Mojang 新渲染库，blaze3d 同级桥接）。未列可动域则留 agent jar
    # 被硬冲突审计判 kernel 域（8 冲突全在 fabric/api 的真实案例）。
    "net/fabricmc/fabric/",
    "net/md_5/bungee/",
    "com/mojang/renderpearl/",
    # V9.7 R4（SA-4.4）：Botania API 桩域（26 类，interface/class 形态照抄真实字节码）。
    # 未列可动域时留 agent jar 被硬冲突审计判 kernel 域（9 冲突：BotaniaAPI$2 ->
    # Ingredient 等 MC 引用面）——与 me/ichun、fabric-api 同坑同修。
    "vazkii/botania/",
)

# 内核按字符串/真实类消费、且 MC-free 的注解/枚举：强制留在 agent jar
FORCE_KEEP = (
    # V9.5：ForgeKernel 直接投递（内核域引用面）；getServer() 返回 MinecraftServer
    "net/minecraftforge/event/server/ServerAboutToStartEvent",
    "net/minecraftforge/api/distmarker/OnlyIn",
    "net/minecraftforge/api/distmarker/Dist",
    "net/neoforged/api/distmarker/OnlyIn",
    "net/neoforged/api/distmarker/Dist",
    "net/minecraftforge/fml/common/Mod",
    # 事件总线持有者（内核直接引用 + 跨 bay 类型同一）
    "net/minecraftforge/common/MinecraftForge",
    "net/neoforged/neoforge/common/NeoForge",
    # V9.7 Round 3（SA-3.5）：ForgeKernel 批次级 LOAD_REGISTRIES 直接投递 RegisterEvent
    # + 触达 ForgeRegistries——两者常量池均无 net/minecraft 引用（javap 实证），
    # 仅为闭包下沉；内核域直接消费面与 ServerAboutToStartEvent 同构，强制留 agent jar
    "net/minecraftforge/registries/RegisterEvent",
    "net/minecraftforge/registries/ForgeRegistries",
)


def parse_class_refs(path):
    """解析 .class 常量池，返回 (class_refs, has_net_minecraft_ref)。
    精确区分 CONSTANT_Class 与 UTF8 字符串。"""
    with open(path, "rb") as fh:
        data = fh.read()
    if data[:4] != b"\xca\xfe\xba\xbe":
        return set(), False
    cp_count = struct.unpack(">H", data[8:10])[0]
    classes = set()
    idx = 10
    utf8s = {}
    i = 1
    while i < cp_count:
        tag = data[idx]
        if tag == 1:  # Utf8
            length = struct.unpack(">H", data[idx + 1:idx + 3])[0]
            utf8s[i] = data[idx + 3:idx + 3 + length]
            idx += 3 + length
        elif tag in (7, 8, 16, 19, 20):  # Class / String / Module / Package
            name_idx = struct.unpack(">H", data[idx + 1:idx + 3])[0]
            if tag == 7:
                classes.add(name_idx)
            idx += 3
        elif tag in (15,):  # MethodHandle
            idx += 4
        elif tag in (3, 4):  # Integer/Float
            idx += 5
        elif tag in (5, 6):  # Long/Double（占两位）
            idx += 9
            i += 1
        elif tag in (9, 10, 11, 12, 17, 18):  # Field/Method/InterfaceMethod/NameType/Dynamic/InvokeDynamic
            idx += 5
        else:
            break
        i += 1
    out = set()
    for ci in classes:
        raw = utf8s.get(ci, b"")
        if raw:
            out.add(raw.decode("utf-8", "replace"))
    has_mc = any(r.startswith("net/minecraft/") for r in out)
    # v6 修复：方法/字段描述符中的 MC 类型（Lnet/minecraft/...;）此前不计入下沉判定
    # —— BlockCapability/ForgeConfigSpec 家族等方法签名含 MC 类型但常量池无 MC 类项，
    # 留在 agent jar（内核共享、不重映射）-> mod 侧重映射后的调用描述符失配
    # （balm-neoforge createSided NSME / supplementaries Keys NoSuchFieldError 真实根因）。
    if not has_mc:
        for v in utf8s.values():
            if b"Lnet/minecraft/" in v:
                has_mc = True
                break
    return out, has_mc


# 0. 清理上一轮产物（防陈旧副本污染判定与打包）
import shutil as _sh
_sh.rmtree(API_OUT, ignore_errors=True)
os.makedirs(API_OUT, exist_ok=True)

# 1. 收集可动域
movable = {}
for root, _, files in os.walk(CLASSES):
    for f in files:
        if not f.endswith(".class"):
            continue
        full = os.path.join(root, f)
        rel = os.path.relpath(full, CLASSES)[:-len(".class")]
        if rel.startswith(MOVABLE_PREFIXES):
            movable[rel] = full

# 2. 初始下沉集（真实 MC 引用；FORCE_KEEP 豁免）
refs_cache = {}
moved = set()
for rel, full in movable.items():
    if rel.startswith(FORCE_KEEP):
        continue
    refs, has_mc = parse_class_refs(full)
    refs_cache[rel] = refs
    if has_mc:
        moved.add(rel)

print("initial moved (real net/minecraft class refs): %d / %d movable"
      % (len(moved), len(movable)))

# 3. 不动点闭包
changed = True
while changed:
    changed = False
    for rel in movable:
        if rel in moved or rel.startswith(FORCE_KEEP):
            continue
        if rel not in refs_cache:
            refs_cache[rel] = parse_class_refs(movable[rel])[0]
        for m in moved:
            if m in refs_cache[rel]:
                moved.add(rel)
                changed = True
                break

# 4. 执行移动
for rel in sorted(moved):
    dest = os.path.join(API_OUT, rel + ".class")
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    shutil.move(movable[rel], dest)

# 5. 硬冲突审计（内核真实引用下沉类）
kernel_conflicts = []
for root, _, files in os.walk(CLASSES):
    for f in files:
        if not f.endswith(".class"):
            continue
        full = os.path.join(root, f)
        rel = os.path.relpath(full, CLASSES)[:-len(".class")]
        if rel.startswith(MOVABLE_PREFIXES):
            continue
        refs, _ = parse_class_refs(full)
        for m in moved:
            if m in refs:
                kernel_conflicts.append((rel, m))
                break

kept = sum(1 for r in movable if r not in moved)
print("SPLIT: moved %d -> build/api-classes (closure); kept %d in agent jar"
      % (len(moved), kept))
if kernel_conflicts:
    print("KERNEL-CONFLICTS: %d" % len(kernel_conflicts))
    for rel, m in kernel_conflicts[:12]:
        print("  CONFLICT %s -> %s" % (rel, m))
    sys.exit(4)
