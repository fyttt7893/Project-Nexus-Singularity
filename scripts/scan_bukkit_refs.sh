#!/usr/bin/env bash
# 全量扫描插件 jar 内所有类的 org.bukkit API 引用面（字节码级，javap）
set -uo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)/data/plugin_recon"
JAVAP=/home/z/jdks/jdk21/bin/javap
for jar in "$DIR"/*.jar; do
  echo "########## $(basename "$jar")"
  classes=$(unzip -Z1 "$jar" 2>/dev/null | grep '\.class$' | grep -v '\$' | sed 's/\.class$//; s#/#.#g')
  # 逐类扫描（一次传全部会超 argv 限制）
  for c in $classes; do
    "$JAVAP" -c -p -cp "$jar" "$c" 2>/dev/null
  done | grep -oE "// (Method|InterfaceMethod|Field|class) org/bukkit/[^ ]+" | sort | uniq -c | sort -rn
done
