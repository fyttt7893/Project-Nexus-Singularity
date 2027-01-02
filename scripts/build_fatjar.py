#!/usr/bin/env python3
"""build_fatjar.py — v9 目标5：构建自包含 nexus-loader-fat.jar。

将 dist/nexus-loader.jar（agent 本体）与 dist/lib/*.jar（全部运行时依赖）解包
合并为单一可执行 jar：
  - 排除签名文件（META-INF/*.SF *.RSA *.DSA）与各依赖的 MANIFEST.MF
    （未排除会导致 SecurityException：签名对不上合并后的内容）
  - 排除 module-info.class 与 META-INF/versions/**（非模块 jar 中的碎片）
  - 排除影子 log4j（org/apache/logging/log4j/** 及其 ServiceLoader 描述符，
    SA-7.10 / SA-6.6 REQUEST #3：dist/lib 仅含 log4j-api 无 core，fat 根部那份
    log4j-api 副本会遮蔽宿主 log4j；log4j 一律由宿主/冒烟类路径提供）
  - META-INF/services/** 逐文件「追加 + 去重」合并（ServiceLoader 正确性）
  - 保留 agent 清单（Premain-Class / Agent-Class / Main-Class=SelfTest），
    使 fat jar 同时可作 -javaagent 注入与 java -jar 自测运行

用法: python3 scripts/build_fatjar.py <repo_root>
输出: <root>/dist/nexus-loader-fat.jar
"""
import os
import sys
import zipfile


def merge(repo_root: str, universal: bool = False) -> str:
    dist = os.path.join(repo_root, "dist")
    loader_jar = os.path.join(dist, "nexus-loader.jar")
    lib_dir = os.path.join(dist, "lib")
    out_jar = os.path.join(dist, "nexus-loader-universal.jar" if universal
                           else "nexus-loader-fat.jar")
    if not os.path.isfile(loader_jar):
        raise SystemExit("FATAL: dist/nexus-loader.jar missing (run build.sh first)")

    def is_excluded(name: str) -> bool:
        if name.endswith("/"):
            return True
        # V9.3 universal：剔除宿主 MC 类（net/minecraft、com/mojang）。
        # universal jar 会出现在启动器 classpath 首位，若含 MC 桩类会遮蔽真实
        # 客户端/服务端类（用户实测 ClassNotFound TitleScreen 的另一诱因）。
        if universal and (name.startswith("net/minecraft/")
                          or name.startswith("com/mojang/")):
            return True
        # SA-7.10 / SA-6.6 REQUEST #3：排除影子 log4j。已核实依赖树：dist/lib 中
        # 只有 log4j-api-2.22.1.jar 携带 org/apache/logging/log4j（217 项，无
        # log4j-core），fat jar 根部吸收的这份 log4j-api 即「影子」——fat jar 作为
        # 自测/ClientHarness 类路径（或 universal 前置启动器类路径）时遮蔽宿主自带
        # log4j，SA-6.6 冒烟中隔离类加载器触发 LogManager.callerClass 栈回溯失败
        # （UnsupportedOperationException: No class provided）。log4j 改由宿主/
        # 冒烟类路径的 dist/lib/log4j-api.jar 提供；slf4j-api 接口保留在 fat 内。
        if name.startswith("org/apache/logging/log4j/") \
                or name.startswith("META-INF/services/org.apache.logging.log4j."):
            return True
        if name in ("META-INF/MANIFEST.MF", "module-info.class"):
            return True
        top, _, rest = name.partition("/")
        if top != "META-INF":
            return False
        rest = rest.upper()
        if rest.endswith((".SF", ".RSA", ".DSA")):
            return True
        return rest.startswith("VERSIONS/")

    services = {}   # service file name -> set(lines)
    entries = {}    # entry name -> bytes (first writer wins, agent jar 优先)
    class_count = 0

    def absorb(path: str) -> None:
        nonlocal class_count
        with zipfile.ZipFile(path) as z:
            for info in z.infolist():
                name = info.filename
                if is_excluded(name):
                    continue
                data = z.read(info)
                if name.startswith("META-INF/services/") and not name.endswith("/"):
                    lines = {ln for ln in data.decode("utf-8", "replace").splitlines()
                             if ln.strip() and not ln.startswith("#")}
                    merged = services.setdefault(name, set())
                    before = len(merged)
                    merged.update(lines)
                    if len(merged) != before:
                        print(f"   services-merge: {name} (+{len(merged) - before} providers)")
                    continue
                if name in entries:
                    continue  # 重复资源以 agent jar 为准（首个吸收者）
                entries[name] = data
                if name.endswith(".class"):
                    class_count += 1

    print(f"   absorbing: {os.path.basename(loader_jar)} (agent classes)")
    absorb(loader_jar)
    libs = sorted(f for f in os.listdir(lib_dir) if f.endswith(".jar"))
    for lib in libs:
        print(f"   absorbing: lib/{lib}")
        absorb(os.path.join(lib_dir, lib))

    # agent 清单直接复用（Premain/Agent/Main-Class 已在 build.sh [5/6] 写入）
    with zipfile.ZipFile(loader_jar) as z:
        manifest = z.read("META-INF/MANIFEST.MF")

    with zipfile.ZipFile(out_jar, "w", zipfile.ZIP_DEFLATED) as out:
        out.writestr("META-INF/MANIFEST.MF", manifest)
        for name in sorted(entries):
            out.writestr(name, entries[name])
        for name, lines in sorted(services.items()):
            out.writestr(name, "\n".join(sorted(lines)) + "\n")

    size = os.path.getsize(out_jar)
    print(f"   fat jar: {out_jar}")
    print(f"   classes merged: {class_count}, service files: {len(services)}, "
          f"size: {size / 1048576:.1f} MB")
    minimum = 1000 if universal else 8000
    if class_count < minimum:
        raise SystemExit(f"FATAL: jar suspiciously small ({class_count} classes) - aborting")
    return out_jar


if __name__ == "__main__":
    universal = "--universal" in sys.argv[2:]
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(args) != 1:
        raise SystemExit("usage: build_fatjar.py <repo_root> [--universal]")
    merge(args[0], universal)
    print("UNIVERSAL JAR OK" if universal else "FAT JAR OK")
