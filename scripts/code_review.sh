#!/usr/bin/env bash
# scripts/code_review.sh — NexusLoader 审查门禁（红线 8 = 8 道门禁 + 3 道附加门禁）。
#
# 用法：bash scripts/code_review.sh              （build.sh [0/8] 前置调用；主代理管线第 5 步）
#       bash scripts/code_review.sh --selftest   （Round 2 SA-2.14：[4/8] 豁免负样本自检——
#                                                 在 /tmp 构造隔离样本根复用门 4 双引擎判定，
#                                                 打印 SELFCHECK PASS/FAIL；不走默认门禁路径，
#                                                 不触碰仓库源码；详见 run_review_selftest）
#
# 红线 8 —— 每次提交前必须全绿的 8 道门禁（任一 FAIL → 退出码 1；全 PASS →
# "CODE REVIEW: PASS 8/8"）：
#   [1/8] 空壳检测          python3 tools/ast_analyzer.py src —— 六类空壳发现全 0
#                            （EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR）
#   [2/8] TODO 检测         注释感知扫描 src/ 代码级 TODO|FIXME|XXX|STUB|placeholder
#                            命中数必须 0（真实 UOE 抛出由 [1/8] AST 把守）
#   [3/8] AST 空方法体检测  复用 [1/8] 同一输出，方法体三类（EMPTY_BODY/LITERAL_BODY/
#                            EMPTY_CTOR）逐类断言 = 0，并与 tools/ast_report.json
#                            JSON 契约交叉验证（summary 计数 + files_scanned 一致）
#   [4/8] ASM 手写注入检测  双引擎（任一 FAIL 即本门 FAIL，MC 类字节只允许 Mixin；红线 1）：
#                            ① 内联引擎（v9.6/R1-15）：src/nexus/** 与 src/org/** 下
#                              ClassWriter.visitMethod/visitFieldInsn/visitMethodInsn
#                              直接改写 net.minecraft.* 或混淆表类字节 → FAIL（R1∧R2∧R3
#                              判定 + 豁免/WARN 复核归档，详见 gate4_asm 注释）；
#                            ② ast_analyzer 引擎（Round 1 SA-1.15）：
#                              python3 tools/ast_analyzer.py src --asm-injection-gate ——
#                              扫描 src/**/*.java 的 ClassWriter/MethodVisitor/ClassVisitor
#                              用法：cw.visit 的 name 实参（字面量或 String 常量）以
#                              net/minecraft 开头、或对 net/minecraft 类做 ClassWriter
#                              重写 → FAIL。白名单：nexus/gui/TitleScreenHook.java（生成
#                              nexus/gui/NexusOnPressImpl*）、JavaVersionTranspiler（只读
#                              校验 mod 类）；LegacySurface（R2-15 复核的隔离舱旧版桩）
#                              仅豁免"生成 MC 名"判定，详见 ASM_GATE_WHITELIST 注释。
#   [5/8] Mixin 目标可见性  @Mixin 目标三命名空间可解析（mojmap / 混淆表 / src 类）+
#                            resources/*.mixins.json 注册完备（双向无死项）+ 混淆/
#                            mojmap 目标必须由带可见性门控插件的配置承载（详见
#                            gate5_mixin_targets 注释）
#   [6/8] 文档一致性验证    python3 tools/verify_docs.py —— missing=0
#   [7/8] 覆盖率检查        python3 tools/coverage_checker.py src —— 退出码 0（100%、empty=0）
#   [8/8] GUI 证据链静态检查 Round 1 SA-1.15 新增（真实 GUI 证据链三要素的静态存在性
#                            确认，不跑游戏；动态面由 scripts/real_client_gui_test.sh
#                            在真实客户端执行）：① src/nexus/hooks/NexusHooks.java 含
#                            "[NEXUS-GUI-PROOF]" 字符串字面量（真实日志特征行发射点）；
#                            ② scripts/real_client_gui_test.sh 含 "Mixin applied to fof"
#                            与 "crash-reports" 断言；③ resources/nexus-title-mojmap
#                            .mixins.json 的 refmap 配置存在（显式 refmap 键或 Mixin
#                            默认约定文件 resources/nexus-title-mojmap.refmap.json）。
#
# 附加门禁（红线 8 之外的既有加固项；FAIL 同样阻断，SKIP 不阻断）：
#   [9]   终清检查          python3 tools/stub_eraser.py --check —— 无未终清发现
#   [10]  继承图自洽        python3 tools/inheritance_checker.py --no-stats —— 条件门禁：
#                            继承 map 存在才启用（build/ 优先，回退 docs/inheritance/）；
#                            未落地时 SKIP 不阻断，终态行保持 "PASS 8/8"，附加门禁
#                            状态在括注中给出。检查：extends 链无环（≤1000 步终止）、
#                            extends 目标可解析、implements 目标非 enum 形态。
#   [11]  bootstrap 白名单    python3 tools/bootstrap_whitelist_check.py —— 条件门禁（R7-1，
#       闭包自检            R6-13 防再犯）：dist/nexus-loader.jar 存在才启用，未构建
#                            SKIP 不阻断。keep 正则从 NexusAgent.appendBootstrapHooks
#                            源码逐字提取；白名单类的解析期可达引用闭包
#                            （super/接口 + <clinit> + <init>，未受 NCDFE 可捕获
#                            try-catch 守护）必须 ⊆ 白名单 ∪ JDK，违例 FAIL；
#                            方法体/签名级惰性引用（如 SideDetector.filterForEnv →
#                            ModArtifact）输出 WARN 供人工核对（不阻断）。
#
# 语义边界（R7-15，SA-7.14 落注）：本脚本门禁面（AST/TODO/ASM/Mixin/docs/coverage/
#   GUI 证据链静态面/终清/继承）与 acceptance_v8 验收面（F3-GUI / F8 / RCON 等）全
#   PASS 只证明"源码静态面 + 宿主进程本体健康"，【不证明 kernel 扫描路径健康】——
#   R6-13 归因的 R01 73 槽 HARNESS-WIPEOUT 事故中，F3-GUI 4/4、proto=767、RCON
#   会话 OK 与 0/0/73 全灭并存（premain 白名单 NCDFE → NexusKernel.boot 后半段整链
#   未执行，验收全绿 + 混沌全灭系统性盲区）。kernel 扫描端到端健康须由 R7-3 第 13
#   验收门（dummy mod 入 mods/ → NEXUS-MOD 行 + nexus-report.json 断言）与 SA-7.1 的
#   [11] bootstrap 白名单闭包门禁共同证明（[11] 已由 R7-1 落地；R7-3 验收门
#   落地前"全绿"仍不得外推为 kernel 健康）。[8/8] 同理：它只证明 GUI 证据链的
#   静态要素在仓库内齐备，真实客户端上的 PROOF/截图/mixin 生效仍以
#   real_client_gui_test.sh 的运行为准。
#
# 说明：ast_analyzer / coverage_checker / stub_eraser / inheritance_checker 由 T2-G
# 并行创建；本脚本直接调用，工具尚不存在时对应门禁即 FAIL（留待重试），不跳过。
# v9.6（R1-15）：[4/8] 按红线 1 重写为 MC 目标感知检测；新增 [5/8]；原
# [1/5]-[7/8] 混用编号统一重排为 [1/8]-[7/8] + 附加 [9]/[10]。
# Round 1（SA-1.15）：升级为红线 8 = 8/8 门禁——[4/8] 增配 ast_analyzer
# --asm-injection-gate 双引擎；新增 [8/8] GUI 证据链静态检查；附加门禁顺延为
# [9]/[10]/[11]（原 [8]/[9]/[10]，判定逻辑不变）。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

FAILED=0
AST_OUT=""

note_fail() {
  FAILED=1
}

GATE10_SKIPPED=0
GATE11_SKIPPED=0

# ---------------------------------------------------------------------------
# [1/8] 空壳检测：ast_analyzer 六类发现全 0（输出缓存供 [3/8] 复用）
# ---------------------------------------------------------------------------
# 解析 ast_analyzer 输出中六类发现的计数（兼容 'EMPTY_BODY': 0 / "EMPTY_BODY": 0 /
# EMPTY_BODY: 0 / EMPTY_BODY=0 四种形态）。六类计数任何一个 > 0 → FAIL；
# 六类名在输出中一个都找不到 → 无法证明"全 0" → FAIL。
gate1_shell_scan() {
  echo "== [1/8] 空壳检测（tools/ast_analyzer.py src，六类发现全 0） =="
  if [ ! -f tools/ast_analyzer.py ]; then
    echo "[1/8] FAIL — tools/ast_analyzer.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/ast_analyzer.py src 2>&1)" || rc=$?
  AST_OUT="$out"
  if [ "$rc" -ne 0 ]; then
    echo "[1/8] FAIL — ast_analyzer 退出码 $rc"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  local cat n found_all=1 nonzero="" absent=""
  for cat in EMPTY_BODY LITERAL_BODY UOE NOT_IMPL MARKER EMPTY_CTOR; do
    n="$(printf '%s\n' "$out" \
      | rg -o -N -r '$1' "${cat}['\"[:space:]]*[:=][[:space:]]*([0-9]+)" 2>/dev/null \
      | head -n 1 || true)"
    if [ -z "${n:-}" ]; then
      absent="$absent $cat"
      found_all=0
    elif [ "$n" -gt 0 ]; then
      nonzero="$nonzero $cat=$n"
    fi
  done
  if [ "$found_all" -eq 0 ]; then
    echo "[1/8] FAIL — 输出缺少六类汇总计数，无法证明全 0（缺:$absent）"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  if [ -n "$nonzero" ]; then
    echo "[1/8] FAIL — 六类发现非全 0（$nonzero）"
    printf '%s\n' "$out" | head -n 30
    note_fail
    return 0
  fi
  echo "[1/8] PASS — 六类发现全 0（EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR 均 0）"
}

# ---------------------------------------------------------------------------
# [2/8] TODO 检测：src/ 代码级空壳标记命中数必须为 0
# ---------------------------------------------------------------------------
# v9.1 修正（主代理根因修复）：初版裸正则 TODO|FIXME|XXX\b|placeholder|
# UnsupportedOperationException 连注释/字符串一起扫，误伤三类合法内容——
#   ① javadoc 里"历史抛过 UOE 已修复"的真实记述（src/nexus/load/EntrypointInvoker
#      等 3 处）；② DateTimeFormatter 的 ISO-8601 时区指令 SSSXXX；③ SRG/intermediary
#   映射名 func_XXXX/class_XXXX/method_XXXX（真实 MC 技术名词，见
#   nexus/translate/ForgeSrgRemapper）。
# 改为：注释感知（剥离 // 与 /* */ 后只扫代码与字符串字面量）+ 严格词边界
#   （\bXXX\b 不匹配 SSSXXX/XXXX——连续 X 无边界）。真实 UOE 抛出由 [1/8]
#   AST 扫描把守（UOE=0），本门禁只补代码级文本残留。
gate2_markers() {
  echo "== [2/8] TODO 检测（src/，注释感知，TODO|FIXME|XXX|STUB|placeholder 代码级命中数 = 0） =="
  local hits=""
  hits="$(python3 - "$ROOT" <<'PYGATE2'
import re, sys
from pathlib import Path

root = Path(sys.argv[1])
# V9.7 R2：UOE 只查【抛出点】（throw new UnsupportedOperationException）——
# 测试断言 catch/assertThrows 与 Class 字面引用是合法行为契约面，
# 真实 UOE 桩体由 [1/8] AST 扫描（UOE=0）把守，此处不再误伤。
MARK = re.compile(r"\b(TODO|FIXME|XXX|STUB|placeholder)\b")
UOE_THROW = re.compile(r"throw\s+new\s+(?:java\.lang\.)?UnsupportedOperationException\b")
# 注释剥离（保持行号：把注释内容替换为空格）。字符串字面量保留——代码级残留要扫。
def strip_comments(text):
    out = []
    i, n = 0, len(text)
    in_line = in_block = in_str = in_chr = False
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line:
            if c == "\n":
                out.append(c); in_line = False
            else:
                out.append(" ")
            i += 1; continue
        if in_block:
            if c == "*" and nxt == "/":
                out.append("  "); i += 2; in_block = False; continue
            out.append("\n" if c == "\n" else " "); i += 1; continue
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == '"':
                in_str = False
            i += 1; continue
        if in_chr:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == "'":
                in_chr = False
            i += 1; continue
        if c == "/" and nxt == "/":
            in_line = True; out.append("  "); i += 2; continue
        if c == "/" and nxt == "*":
            in_block = True; out.append("  "); i += 2; continue
        if c == '"':
            in_str = True; out.append(c); i += 1; continue
        if c == "'":
            in_chr = True; out.append(c); i += 1; continue
        out.append(c); i += 1
    return "".join(out)

for p in sorted(root.joinpath("src").rglob("*.java")):
    try:
        stripped = strip_comments(p.read_text(encoding="utf-8", errors="replace"))
    except OSError:
        continue
    for ln, line in enumerate(stripped.splitlines(), 1):
        if MARK.search(line) or UOE_THROW.search(line):
            print(f"{p.relative_to(root)}:{ln}:{line.strip()[:120]}")
PYGATE2
)" || true
  if [ -n "$hits" ]; then
    local count
    count="$(printf '%s\n' "$hits" | wc -l | tr -d ' ')"
    echo "[2/8] FAIL — src/ 空壳标记命中 ${count} 行（要求 0）："
    printf '%s\n' "$hits" | head -n 20
    note_fail
    return 0
  fi
  echo "[2/8] PASS — src/ 空壳标记命中 0（注释感知）"
}

# ---------------------------------------------------------------------------
# [3/8] AST 空方法体检测：方法体三类逐类 = 0 + ast_report.json 契约交叉验证
# ---------------------------------------------------------------------------
# 与 [1/8] 的分工：[1/8] 把守六类空壳全集；本门禁单独断言"方法体空"三类
# （EMPTY_BODY 空方法体 / LITERAL_BODY 字面量体 / EMPTY_CTOR 空构造器）并为
# 每类给出独立失败信息，同时交叉验证 tools/ast_report.json（verify_docs 的
# 同源数据契约）：summary 三类计数须与 stdout 一致、files_scanned 须与 stdout
# 的 scanned N files 一致——报告缺失/过期/不一致均 FAIL。
gate3_ast_body() {
  echo "== [3/8] AST 空方法体检测（EMPTY_BODY/LITERAL_BODY/EMPTY_CTOR 逐类 = 0；ast_report.json 契约交叉验证） =="
  if [ -z "$AST_OUT" ]; then
    echo "[3/8] FAIL — [1/8] 未产出 ast_analyzer 输出，无法断言方法体三类"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(AST_OUT="$AST_OUT" python3 - "$ROOT" <<'PYGATE3'
import json, os, re, sys

root = sys.argv[1]
ast_out = os.environ.get('AST_OUT', '')
BODY = ('EMPTY_BODY', 'LITERAL_BODY', 'EMPTY_CTOR')

def take(text, cat):
    m = re.search(r"['\"]?%s['\"]?\s*[:=]\s*([0-9,]+)" % cat, text)
    return int(m.group(1).replace(',', '')) if m else None

stdout_counts = {}
for cat in BODY:
    v = take(ast_out, cat)
    if v is None:
        print("[3/8] FAIL — ast_analyzer stdout 缺少方法体计数（%s）" % cat)
        sys.exit(1)
    stdout_counts[cat] = v

m = re.search(r"scanned\s+([\d,]+)\s+files", ast_out)
stdout_files = int(m.group(1).replace(',', '')) if m else None

try:
    with open(os.path.join(root, 'tools', 'ast_report.json'), encoding='utf-8') as f:
        rep = json.load(f)
except (OSError, ValueError) as e:
    print("[3/8] FAIL — tools/ast_report.json 契约不可读: %s" % e)
    sys.exit(1)
summary = rep.get('summary') or {}
rep_files = rep.get('files_scanned')

bad = [c for c in BODY if summary.get(c, -1) != 0]
if bad:
    print("[3/8] FAIL — ast_report.json 方法体三类非全 0: %s" % bad)
    sys.exit(1)
for c in BODY:
    if summary.get(c, -1) != stdout_counts[c]:
        print("[3/8] FAIL — %s 计数 stdout(%s) 与 JSON 报告(%s) 不一致"
              % (c, stdout_counts[c], summary.get(c)))
        sys.exit(1)
if stdout_files is not None and rep_files is not None and stdout_files != rep_files:
    print("[3/8] FAIL — files_scanned stdout(%s) 与 JSON 报告(%s) 不一致（报告过期）"
          % (stdout_files, rep_files))
    sys.exit(1)

body_nonzero = [c for c in BODY if stdout_counts[c] > 0]
if body_nonzero:
    print("[3/8] FAIL — 方法体三类非全 0: %s" % body_nonzero)
    sys.exit(1)
print("[3/8] PASS — 方法体三类全 0（EMPTY_BODY/LITERAL_BODY/EMPTY_CTOR），"
      "ast_report.json 契约一致（files=%s）" % rep_files)
PYGATE3
)" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    note_fail
  fi
}

# ---------------------------------------------------------------------------
# [4/8] ASM 手写注入检测（红线 1：MC 类只允许 Mixin）—— 双引擎
# ---------------------------------------------------------------------------
# 引擎 A（内联，v9.6/R1-15 重写）：下方 R1∧R2∧R3 规则 + 豁免/WARN 复核归档。
# 引擎 B（Round 1 SA-1.15）：python3 tools/ast_analyzer.py src --asm-injection-gate
#   —— 扫描 src/**/*.java 的 ClassWriter/MethodVisitor/ClassVisitor 用法：
#   cw.visit 的 name 实参（字面量或 String 常量）以 net/minecraft 开头、或对
#   net/minecraft 类做 ClassWriter 重写 → FAIL（白名单 TitleScreenHook /
#   JavaVersionTranspiler；LegacySurface 仅豁免 MC 名生成判定——R2-15 复核）。
#   两引擎互补：A 把守"visitXxx 字节发射 + 改写管线 + MC/混淆目标"的组合形态与
#   WARN 人工复核流；B 把守"生成类名点名 net/minecraft"与"MC 字节进改写管线"的
#   直证形态。任一引擎 FAIL → 本门 FAIL。
#
# 引擎 A 检测范围：src/nexus/** 与 src/org/** 下全部 .java（注释剥离后只看代码与
# 字符串字面量；javadoc 中提及 ASM/COMPUTE_FRAMES 不算代码证据）。
#
# 检测规则（R1 ∧ R2 ∧ R3 同时成立 → FAIL，逐条列出文件行号）：
#   R1. 字节发射证据：代码含 .visitMethod( / .visitFieldInsn( / .visitMethodInsn(
#       调用点（手写 visitXxx 才是在定义/发射字节码；asm-commons ClassRemapper
#       等封装管线无直接调用，不触发）。
#   R2. 改写管线证据：代码同时含 ClassReader( 与 ClassWriter（含
#       LoaderAwareClassWriter）——读入既有字节再写出 = 改写器。纯 ClassWriter
#       无 ClassReader = 类生成器，不是改写。
#   R3. MC 宿主目标证据（任一）：
#     a. JVM instrument 改写器 + MC/混淆字面：ClassFileTransformer /
#        addTransformer( / classBeingRedefined（JVM 级类拦截）且文件含 MC/混淆
#        类字面量（v6 HostWeaver 形态：transformer 按 obfInternal 解析的 MC 类名
#        过滤并改写宿主字节）；
#     b. MC 类点名字面量："net.minecraft.xxx.Yyy"（整串点分类名的字符串字面量，
#        点名 = 类身份而非描述符片段）；
#     c. 混淆表类字面量：与混淆名表（三源合并，见 load_obf_classes）相同的
#        字符串字面量——titlescreen.properties 的 fof/doy/eeb/fdg/fhk 与
#        DedicatedServerMappings.java 读取面 dedicatedserver.properties 的
#        zg/acx/ama/apn/aoc 并列在表（方法名短条目如 b/p/q/a 不入表防误报）——
#        或描述符内嵌形态 "L<obf>;" 字面量；且不在 @Mixin 注解行——@Mixin
#        targets 引用混淆类是 Mixin 的合法用法，归 [5/8] 管。
#
# 豁免规则（不判 FAIL）：
#   E1. 生成自有新类：纯 ClassWriter（无 ClassReader）发射字节且输出类名非 MC
#       类——如 TitleScreenHook 生成 nexus/gui/NexusOnPressImpl（跨包实现宿主
#       签名接口的合法生成，宿主字节零接触）。
#   E2. 第三方/mod 字节重映射：R1+R2 成立但 R3 全不成立（无 MC/混淆目标证据）
#       ——改写管线的输入是 mod/第三方 jar 类字节：ExitGuardTransformer（退出
#       防护）、CastShim（VerifyError 降级）、FinalSuperclassBreaker（final 超类
#       降级）、TranslationEngine（mod 调用点翻译）。SRG/tiny-remapper 场景
#       （ForgeSrgRemapper/TinyRemapperIntegration）走 asm-commons 封装，无直接
#       visitXxx 调用，天然不触发 R1。
#   WARN 级（不阻断，输出供人工复核；R2-15 起已复核条目在输出行注入 "W?-OK"
#         标记，证据归档 progress/round_2_agent_15.md；文件若偏离复核形态，
#         标记自动失效回归普通 WARN 待人工判定）：
#     W1. 改写器含 MC 类斜杠整串字面但 R3 不成立（如 TranslationEngine 的
#         LEGACY_PROVIDED 旧版 API 面清单 / 配方匹配模式；ForgePatchMemberBridge 的
#         补丁成员 mojmap owner 匹配键兼 bay 桩 owner）——按 E2 放行，提示确认改写
#         目标非 MC 字节；
#     W2. 生成器输出 MC 名类（如 LegacySurface 在 mod 隔离加载器内生成旧版
#         Material 桩面）——生成 ≠ 改写宿主字节，不判 FAIL，提示复核。
# 已知边界（残留风险，注释如实声明）：以斜杠整串字面 + 手动 getResource 读宿主
# MC 字节再改写的形态仅落到 WARN——当前代码库无此形态，若出现请人工升级判定。
#
# R2-14 结构说明：引擎 A 的内联 Python 提取为 gate4_inline_engine（$1=扫描根，默认
# $ROOT），引擎 B 提取为 gate4_engine_b（$1=src 根，默认 src）；gate4_asm 以仓库根
# 调用二者（默认门禁路径判定逻辑不变），--selftest 以 /tmp 隔离样本根复用同一实现
# 做负样本判定——保证自检测的就是门禁实际跑的代码，而非复刻副本。
# 引擎 A 的 FAIL_REVIEWED 豁免表带「形态锁」（见该表注释）：豁免按 路径 + 证据种类
# 双键生效，同名文件出现复核形态外的证据（如 JVM instrument 改写器特征）即 [DRIFT]
# 回归 FAIL——豁免不得过匹配放行形态漂移。
gate4_inline_engine() {
  local scan_root="${1:-$ROOT}"
  python3 - "$scan_root" <<'PYGATE4'
import os, re, sys

root = sys.argv[1]

# ---------- 混淆类名表（R2-15 加固：三源合并）----------
# S1. resources/nexus/obf/*.properties 的 *.target 值（类名条目）——titlescreen
#     的 fof/doy/eeb/fdg/fhk 与 dedicatedserver 的 zg/acx/ama/apn/aoc 并列在表；
#     init/add/literal/narrationField 等是方法名（b/p/q/a/aN_），不入表防误报。
# S2. 映射读取面回读：src/nexus/mixin/**/*Mappings.java 经 getResourceAsStream
#     声明的 "/nexus/obf/*.properties"（DedicatedServerMappings.java /
#     TitleScreenMappings.java）——即使 obf 目录改名/文件搬迁，仍按读取面声明
#     回读目标表，DedicatedServer 混淆名不缺位。
# S3. 兜底硬编码十目标（S1/S2 全缺时）：五个 TitleScreen + 五个 DedicatedServer。
def load_obf_classes():
    obf = set()
    def read_props(path):
        try:
            with open(path, encoding='utf-8', errors='replace') as f:
                for line in f:
                    line = line.strip()
                    if not line or line.startswith('#') or '=' not in line:
                        continue
                    k, _, v = line.partition('=')
                    if k.strip().endswith('.target') and len(v.strip()) >= 2:
                        obf.add(v.strip())
        except OSError:
            pass
    d = os.path.join(root, 'resources', 'nexus', 'obf')
    if os.path.isdir(d):
        for fn in sorted(os.listdir(d)):
            if fn.endswith('.properties'):
                read_props(os.path.join(d, fn))
    mixin_dir = os.path.join(root, 'src', 'nexus', 'mixin')
    if os.path.isdir(mixin_dir):
        for dirpath, _, files in os.walk(mixin_dir):
            for fn in sorted(files):
                if not fn.endswith('Mappings.java'):
                    continue
                try:
                    src = open(os.path.join(dirpath, fn),
                               encoding='utf-8', errors='replace').read()
                except OSError:
                    continue
                for res in re.findall(r'"/(nexus/obf/[A-Za-z0-9_.]+\.properties)"', src):
                    read_props(os.path.join(root, 'resources', res))
    if not obf:
        obf = {'fof', 'doy', 'eeb', 'fdg', 'fhk', 'zg', 'acx', 'ama', 'apn', 'aoc'}
    return obf

OBF_CLASSES = load_obf_classes()
# 描述符内嵌形态 "L<obf>;"（如 "(Lfof;)V"）：按表编译，捕获组即命中的 obf 名
# （当前 src 无此形态——防未来改写器钻描述符点名的缝；@Mixin 行同样豁免）。
OBF_DESC = (re.compile(r'L(%s);' % '|'.join(sorted(re.escape(n) for n in OBF_CLASSES)))
            if OBF_CLASSES else None)

# 注释剥离（保持行号；与 [2/8] 同一算法）
def strip_comments(text):
    out = []
    i, n = 0, len(text)
    in_line = in_block = in_str = in_chr = False
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line:
            out.append(c if c == "\n" else " "); in_line = (c != "\n"); i += 1; continue
        if in_block:
            if c == "*" and nxt == "/":
                out.append("  "); i += 2; in_block = False; continue
            out.append("\n" if c == "\n" else " "); i += 1; continue
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == '"':
                in_str = False
            i += 1; continue
        if in_chr:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == "'":
                in_chr = False
            i += 1; continue
        if c == "/" and nxt == "/":
            in_line = True; out.append("  "); i += 2; continue
        if c == "/" and nxt == "*":
            in_block = True; out.append("  "); i += 2; continue
        if c == '"':
            in_str = True; out.append(c); i += 1; continue
        if c == "'":
            in_chr = True; out.append(c); i += 1; continue
        out.append(c); i += 1
    return "".join(out)

EMIT   = re.compile(r'\.(visitMethod|visitFieldInsn|visitMethodInsn)\s*\(')
READER = re.compile(r'\bClassReader\s*\(')
WRITER = re.compile(r'\b(?:LoaderAware)?ClassWriter\b')
INSTR  = re.compile(r'\bClassFileTransformer\b|\bclassBeingRedefined\b|\baddTransformer\s*\(')
DOT_MC = re.compile(r'"(net\.minecraft\.[A-Za-z0-9_.$]+)"')
SLASH_MC = re.compile(r'"(net/minecraft/[A-Za-z0-9_/$]+)"')
# obf 类字面量（首字符字母/数字形态，如 fof/doy/eeb/fdg/fhk/zg/acx）：整串
# 精确等值匹配（集合成员判定）——"fof$1"/"path/to/fof" 等更长/含分隔符字面量
# 结构上不会单独命中捕获组，杜绝前缀/子串误报。
OBF_LIT = re.compile(r'"([A-Za-z0-9][A-Za-z0-9_$]{0,19})"')

# ---------- V9.7 已复核改写器豁免（FAIL_REVIEWED） ----------
# 自测合成面：ClassReader 仅用于 trace() 只读断言，ClassWriter 仅生成合成 fixture
# 类（synth/*），engine.rewrite 改写对象 = 合成 mod 字节（豁免 E2 同义），宿主 MC
# 字节零接触。MC 点名字面 = fixture 构造引用（NEW/INVOKESPECIAL owner）。
#
# R2-14 形态锁（SA-2.14 负样本自检 --selftest 把守）：豁免按「路径 + 证据种类」双键
# 生效。条目第 4 元 = 复核形态允许的 R3 证据种类集合（与下方 why 分类同词：
# INSTR=JVM instrument 改写器特征 / MC=MC 类点名字面 / OBF=混淆表类字面 /
# OBF_DESC=混淆表描述符字面）。同名文件的实际证据种类一旦超出允许集（如新增
# ClassFileTransformer/addTransformer/classBeingRedefined 改写器特征）= 形态漂移
# → 豁免失效，打 [DRIFT] 标记按普通违例 FAIL；路径不在表内的新文件天然不豁免。
# 正控：真实自测文件的证据种类 = {MC}（R9-16 复核形态）。
EVID_INSTR, EVID_MC, EVID_OBF, EVID_OBF_DESC = 'INSTR', 'MC', 'OBF', 'OBF_DESC'
FAIL_REVIEWED = {
    # V9.7 R4：NsmeBridgeConsumption——R3-15 已复核 E2 改写器（generateShadow 输入 =
    # 内核 jar 自身桩字节 readStub，输出经 bay.defineGenerated 仅注入舱内）；新增 MC
    # 点名字面为 Class.forName 桩域反射目标（DataComponentType$Builder），非字节改写目标
    # V9.7 R6：TranslationEngine——R2-15/R3-15 已复核 E2 改写器；R6 新增 MC 点名字面为
    # 值转换桥的反射查找键（BuiltInRegistries.SOUND_EVENT 等），非字节改写目标
    'src/nexus/translate/TranslationEngine.java': (
        'R2-15+R3-15+R6', 'W1-OK 改写面复核',
        'E2 改写器：rewriteCalls/remapNamespace 改写对象 = 舱内 mod 字节；MC 点名字面'
        '为 ArmorMaterial 值转换桥的反射查找键（BuiltInRegistries），非改写目标',
        (EVID_MC,)),
    'src/nexus/translate/nsme/NsmeBridgeConsumption.java': (
        'R3-15+R4', 'W1-OK 改写面复核',
        'E2 改写器：ClassReader 仅读内核桩字节/舱内 mod 字节，ClassWriter 产物经 '
        'bay.defineGenerated 注入舱内；MC 点名字面为 stubDomainLoader 反射目标',
        (EVID_MC,)),
    'src/nexus/selftest/ResourceLocationBridgeSelfTest.java': (
        'R9-16', 'W1-OK 改写面复核',
        '自测合成面：ClassReader 仅 trace() 只读断言；ClassWriter 仅生成 synth/* '
        'fixture（模拟 mod 侧 new ResourceLocation(...)）；rewrite 对象=合成 mod 字节',
        (EVID_MC,)),
}

fails, warns, gen_exempt, remap_exempt, drifts = [], [], [], [], []
for base in ('src/nexus', 'src/org'):
    base_dir = os.path.join(root, base)
    if not os.path.isdir(base_dir):
        continue
    for dirpath, _, files in os.walk(base_dir):
        for fn in sorted(files):
            if not fn.endswith('.java'):
                continue
            path = os.path.join(dirpath, fn)
            rel = os.path.relpath(path, root)
            try:
                code = strip_comments(open(path, encoding='utf-8', errors='replace').read())
            except OSError:
                continue
            lines = code.splitlines()
            emit = [(i + 1, m.group(1)) for i, l in enumerate(lines)
                    for m in EMIT.finditer(l)]
            if not emit:
                continue  # 无手写字节发射（只读解析 / asm-commons 封装）——放行
            has_reader = bool(READER.search(code))
            has_writer = bool(WRITER.search(code))
            if has_reader and has_writer:
                # ---- 改写器：判定 MC 宿主目标证据（R3）----
                # why = [(证据种类, 证据行)]；种类供 FAIL_REVIEWED 形态锁比对。
                why = []
                if INSTR.search(code) and (DOT_MC.search(code) or SLASH_MC.search(code)
                                           or any(m.group(1) in OBF_CLASSES
                                                  for l in lines for m in OBF_LIT.finditer(l))
                                           or (OBF_DESC and any(OBF_DESC.search(l)
                                                                for l in lines))):
                    ln = next((i + 1 for i, l in enumerate(lines)
                               if INSTR.search(l) and not l.lstrip().startswith('import ')), 0)
                    why.append((EVID_INSTR,
                                '行%d: JVM instrument 改写器（ClassFileTransformer/'
                                'addTransformer/classBeingRedefined）+ MC/混淆类字面'
                                % ln))
                for i, l in enumerate(lines):
                    for m in DOT_MC.finditer(l):
                        why.append((EVID_MC, '行%d: MC 类点名字面 "%s"' % (i + 1, m.group(1))))
                for i, l in enumerate(lines):
                    if '@' in l and 'Mixin' in l:
                        continue  # @Mixin targets 引用混淆类是合法用法（归 [5/8]）
                    for m in OBF_LIT.finditer(l):
                        if m.group(1) in OBF_CLASSES:
                            why.append((EVID_OBF, '行%d: 混淆表类字面 "%s"' % (i + 1, m.group(1))))
                    if OBF_DESC:
                        dm = OBF_DESC.search(l)
                        if dm:
                            why.append((EVID_OBF_DESC,
                                        '行%d: 混淆表类描述符字面 "L%s;"' % (i + 1, dm.group(1))))
                if why and rel in FAIL_REVIEWED:
                    rev = FAIL_REVIEWED[rel]
                    # R2-14 形态锁：证据种类必须 ⊆ 复核形态允许集，否则 = 形态漂移，
                    # 豁免失效（不得静默放行同名文件的形态漂移）。
                    kinds = {k for k, _ in why}
                    drift_kinds = kinds.difference(rev[3])
                    if drift_kinds:
                        drifts.append((rel, rev[0], sorted(drift_kinds), sorted(rev[3])))
                        fails.append((rel, why, emit))
                    else:
                        # V9.7：已人工复核的改写器（自测合成面）——豁免 FAIL，保留 WARN 可见性
                        warns.append((rel, 'W3 已复核改写器（%s）' % rev[2]))
                        remap_exempt.append(rel)
                elif why:
                    fails.append((rel, why, emit))
                else:
                    remap_exempt.append(rel)
                    mc_slash = sorted({m.group(1) for l in lines
                                       for m in SLASH_MC.finditer(l)})
                    if mc_slash:
                        warns.append((rel, 'W1 改写器含 MC 类斜杠字面（%s…）——按豁免 E2'
                                      '（第三方/mod 字节改写）放行，请复核改写目标非 MC 字节'
                                      % ', '.join(mc_slash[:3])))
            else:
                # ---- 生成面（纯 ClassWriter / 树构建，无 ClassReader）----
                out_mc = sorted({m.group(1) for l in lines for m in DOT_MC.finditer(l)}
                                 | {m.group(1) for l in lines for m in SLASH_MC.finditer(l)})
                if out_mc:
                    warns.append((rel, 'W2 生成面（纯 ClassWriter）含 MC 类字面（%s…）'
                                  '——生成自有新类合法（如 NexusOnPressImpl），MC 字面'
                                  '疑为反射目标/旧版桩面清单；生成 ≠ 改写宿主字节，'
                                  '不判 FAIL，请复核' % ', '.join(out_mc[:3])))
                else:
                    gen_exempt.append(rel)

# ---------- WARN 复核归档：每条 WARN 均已按源码逐条复核为豁免形态 ----------
# 每条 = (期望 WARN 形态, 复核标记, 复核代理, 复核证据)。输出行注入 "W?-OK" 标记；
# 文件若偏离复核形态（如生成面变改写器），标记自动失效回归普通 WARN。
# 证据归档：R2-15 四条见 progress/round_2_agent_15.md 归档表；R9-16 一条见
# progress/round_9_agent_16.md（[4/8] 复核段）；R3-15 新增 ForgePatchMemberBridge 一条 +
# TranslationEngine（SA-2.10 改动后形态）再复核见 progress/round_3_agent_15.md（REVIEW 段）。
# 同轮复核 NsmeBridgeConsumption（改写对象 = 内核桩字节，零 MC 字面）当前不产生 WARN，
# 属 E2 直通豁免明细，不预归档（避免对未来新形态 W1 的无人工过目自动 OK）。
WARN_REVIEWED = {
    'src/nexus/translate/LegacySurface.java': (
        'W2', 'W2-OK 生成面复核', 'R2-15',
        '纯 ClassWriter(0) 无 ClassReader；生成 1.16.5 Material 旧版桩（44 官方'
        '枚举常量），经 NexusClassLoader.defineGenerated 注入 mod 隔离舱'
        '（NexusKernel.java:732），宿主 MC 字节零接触'),
    'src/nexus/translate/TranslationEngine.java': (
        'W1', 'W1-OK 改写面复核', 'R2-15+R3-15',
        'ClassReader+LoaderAwareClassWriter 改写对象 = 隔离舱 mod jar 字节'
        '（rewriteCalls :376-379 / remapNamespace :489-492；调用点 '
        'NexusClassLoader.defineThroughPipeline :351，舱内 defineClass 前置——宿主 MC '
        '字节不经此管线，宿主类经 hostFallback/父链原样返回）；MC 斜杠字面为配方匹配'
        '模式（:140-149）、RL_OWNER/适配器 checkcast（:168/:249/:253/:1009/:1019）与'
        'LEGACY_PROVIDED 清单（:48，舱内提供的旧版面，不参与重映射），非宿主字节改写'
        '目标；R3-15 再复核（SA-2.10 改动后）：NamespaceRemapper 的 obf-owner+'
        'mojmap-name 放行链（:560-830）只改舱内字节内的引用名，obf 名仅见于 javadoc，'
        '代码零新增 obf/MC 字面'),
    'src/nexus/gui/TitleScreenHook.java': (
        'W2', 'W2-OK 生成面复核', 'R2-15',
        '纯 ClassWriter(0)；生成自有新类 nexus/gui/NexusOnPressImpl$<hash>'
        '（MethodHandles.defineClass，跨包实现签名接口）；MC 点名字面为 mojmap'
        '反射兜底目标（Class.forName），非字节改写目标'),
    'src/nexus/load/LegacyRedirectTable.java': (
        'W2', 'W2-OK 生成面复核', 'R2-15',
        '纯 ClassWriter 桩生成（stubBytes 家族）；net.minecraft.src.* 字面仅为'
        '识别记账条目——installInto 对 net/minecraft/ 前缀显式 skip（:629，'
        'net.minecraft.* 永不生成），实际输出目标 = cpw/mods/fml.*、BaseMod 等'
        '旧 mod API 桩'),
    # R9-16 复核归档（SA-8.12 R8-12 新增自测文件，新形态 W1）：自测合成面。
    'src/nexus/selftest/ResourceLocationBridgeSelfTest.java': (
        'W1', 'W1-OK 改写面复核', 'R9-16',
        '自测合成面：ClassWriter 生成合成 mod 形态 fixture 类（synth/RlPair、'
        'synth/RlArray，模拟 mod 侧 new ResourceLocation(...) 调用字节），'
        'engine.rewrite 改写对象 = 该合成 mod 字节（豁免 E2 语义，同 '
        'TranslationEngine 改写面）；ClassReader（trace()）只读自测改写产物做'
        '指令断言不发射字节；MC 斜杠字面 = fixture 构造引用（NEW/INVOKESPECIAL '
        'owner），非宿主 MC 字节改写目标'),
    # R3-15 复核归档（SA-9.3 R9-3 新增 Forge 补丁成员桥，新形态 W1）：舱内调用点重定向。
    'src/nexus/translate/nsme/ForgePatchMemberBridge.java': (
        'W1', 'W1-OK 改写面复核', 'R3-15',
        'ClassReader(bytes)+ClassWriter(0) 改写对象 = 舱内 define 管线中的 mod 字节'
        '（调用点 NexusClassLoader.defineThroughPipeline :359-360，紧随 engine.rewrite；'
        '输入 = 舱内 jar 资源字节 readResourceWithRetry :282/:232，宿主 MC 字节零接触）；'
        'MC 斜杠字面 = 补丁成员表 mojmapOwner（:87，调用点 owner 匹配键兼 bay 桩 '
        'owner——重定向目标为 nexus-api.jar 桩的 Object 容忍重载，非宿主 '
        'ItemPredicate 字节）与 selfTest 匹配样例（:275/:286）；手写 visitMethodInsn'
        '（:229/:244）只改写 mod 类调用点的 owner/desc，不读不写任何 MC 类字节'),
}

reviewed = 0
for rel, msg in warns:
    tag = WARN_REVIEWED.get(rel)
    if rel in FAIL_REVIEWED and msg.startswith('W3 '):
        rev = FAIL_REVIEWED[rel]
        reviewed += 1  # 已复核豁免（FAIL_REVIEWED 归档）计入复核 OK，待复核计数不失真
        print('  [4/8][EXEMPT-REVIEWED] %s: %s → 【%s：%s】' % (rel, msg, rev[0], rev[2]))
        continue
    if tag and msg.startswith(tag[0] + ' '):
        reviewed += 1
        print('  [4/8][WARN] %s: %s → 【%s｜%s：%s】' % (rel, msg, tag[1], tag[2], tag[3]))
    elif tag:
        print('  [4/8][WARN] %s: %s（偏离 %s 复核形态 %s——回归待人工判定）'
              % (rel, msg, tag[2], tag[0]))
    else:
        print('  [4/8][WARN] %s: %s（未复核——新形态，请人工判定）' % (rel, msg))
for rel, rev_id, bad_kinds, allowed in drifts:
    print('[4/8][DRIFT] %s 偏离 FAIL_REVIEWED 复核形态（%s）：出现复核形态外的证据种类 %s'
          '（复核允许 %s）——豁免失效，按普通违例判定'
          % (rel, rev_id, '+'.join(bad_kinds), '+'.join(allowed)))
# 豁免明细在 PASS/FAIL 两分支均输出（--selftest 据此核对"自有生成放行"样本）。
print('[4/8] 豁免明细: 生成自有新类 %d 个（%s）' % (
    len(gen_exempt), ', '.join(os.path.basename(p) for p in gen_exempt) or '-'))
print('[4/8] 豁免明细: 第三方/mod 字节改写器 %d 个（%s）' % (
    len(remap_exempt), ', '.join(os.path.basename(p) for p in remap_exempt) or '-'))
if fails:
    print('[4/8] FAIL — 内联引擎：手写 ASM 改写 net.minecraft.*/混淆表类字节（MC 类只允许 Mixin；红线 1）：')
    for rel, why, emit in fails:
        print('  %s' % rel)
        print('    字节发射点: 行 %s' % ', '.join('%d(%s)' % e for e in emit[:10]))
        for _, w in why[:8]:
            print('    证据: %s' % w)
    sys.exit(1)
print('[4/8] PASS — 内联引擎：无手写 ASM 改写 MC/混淆类字节（豁免：生成自有新类 %d 个 / 第三方-mod '
      '改写器 %d 个；WARN %d 条（%d 条复核 OK 归档（R2-15/R9-16/R3-15），%d 条待复核））'
      % (len(gen_exempt), len(remap_exempt), len(warns), reviewed, len(warns) - reviewed))
sys.exit(0)
PYGATE4
}

# 引擎 B：tools/ast_analyzer.py --asm-injection-gate（Round 1 SA-1.15）——$1 = src 根
# （默认 src；--selftest 以临时样本根调用）。只读门模式（不写 ast_report.json），
# 退出码 0=PASS / 1=FAIL，输出由调用方透传。
gate4_engine_b() {
  python3 tools/ast_analyzer.py "${1:-src}" --asm-injection-gate
}

gate4_asm() {
  echo "== [4/8] ASM 手写注入检测（双引擎：内联 R1∧R2∧R3 + ast_analyzer --asm-injection-gate；MC/混淆类字节只允许 Mixin；红线 1） =="
  local out rc=0
  out="$(gate4_inline_engine "$ROOT")" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    note_fail
  fi
  # ---- 引擎 B：tools/ast_analyzer.py --asm-injection-gate（Round 1 SA-1.15）----
  if [ ! -f tools/ast_analyzer.py ]; then
    echo "[4/8] FAIL — tools/ast_analyzer.py 不存在（引擎 B --asm-injection-gate 不可用）"
    note_fail
    return 0
  fi
  local outb rcb=0
  outb="$(gate4_engine_b src 2>&1)" || rcb=$?
  printf '%s\n' "$outb"
  if [ "$rcb" -ne 0 ]; then
    echo "[4/8] FAIL — ast_analyzer 引擎 B（--asm-injection-gate）退出码 $rcb（生成 net/minecraft 类名或重写 MC 类字节，见上证据）"
    note_fail
    return 0
  fi
  if [ "$rc" -eq 0 ]; then
    echo "[4/8] PASS — 双引擎零违例（内联引擎 A + ast_analyzer --asm-injection-gate 引擎 B；豁免/WARN 明细见上）"
  fi
}

# ---------------------------------------------------------------------------
# [5/8] Mixin 目标可见性检测 —— v9.6（R1-15）新增
# ---------------------------------------------------------------------------
# 静态可见性契约（红线 1 的 Mixin 侧）：MC 类注入只允许 Mixin，且 Mixin 目标必须
# "对 mixin 服务可见"——本门禁以四条静态规则近似该契约（全部可机检）：
#   V1. 目标可解析：每个 @Mixin 目标必须落在三命名空间之一——
#       a. mojmap：net.minecraft.* 点分名（依赖配置插件做运行时可见性门控）；
#       b. 混淆表：resources/nexus/obf/*.properties 的 *.target 值（fof/doy/…；
#          混淆短名必须在表内，表外短名 = 未知目标，PREPARE 期必然失败）；
#       c. src 类：仓库内自有类（如 nexus.core.Sentinel，按 import/同包解析）。
#   V2. 注册完备（双向）：每个 @Mixin 类必须注册进某个 resources/*.mixins.json
#       （未注册 = 对 mixin 服务不可见的死代码）；每个注册条目必须有对应源文件
#       （死注册同样 FAIL）；重复注册 FAIL。
#   V3. 可见性门控插件：承载 mojmap/混淆表目标 mixin 的配置必须声明 plugin，且
#       plugin 类存在于 src/、实现 shouldApplyMixin 并含资源可见性探测
#       （getResource / Class.forName / hostResourceVisible）——否则在目标不可见
#       的宿主上（混淆宿主 vs mojmap 名）PREPARE 抛 InvalidMixinException，粘性
#       毒化整个 transformer 会话（真实堆栈驱动的历史教训，见 PresenceConfigPlugin）。
#   V4. 只扫 src/**（@Mixin 注解全量收集），src/nexus/** 为主战场。
gate5_mixin_targets() {
  echo "== [5/8] Mixin 目标可见性检测（@Mixin 目标可解析 + mixins.json 注册完备 + 可见性门控插件） =="
  local out rc=0
  out="$(python3 - "$ROOT" <<'PYGATE5'
import json, os, re, sys

root = sys.argv[1]

def load_obf_classes():
    obf = set()
    d = os.path.join(root, 'resources', 'nexus', 'obf')
    if os.path.isdir(d):
        for fn in sorted(os.listdir(d)):
            if not fn.endswith('.properties'):
                continue
            try:
                with open(os.path.join(d, fn), encoding='utf-8', errors='replace') as f:
                    for line in f:
                        line = line.strip()
                        if not line or line.startswith('#') or '=' not in line:
                            continue
                        k, _, v = line.partition('=')
                        if k.strip().endswith('.target') and len(v.strip()) >= 2:
                            obf.add(v.strip())
            except OSError:
                pass
    if not obf:
        obf = {'fof', 'doy', 'eeb', 'fdg', 'fhk', 'zg', 'acx', 'ama', 'apn', 'aoc'}
    return obf

OBF = load_obf_classes()

def strip_comments(text):
    out = []
    i, n = 0, len(text)
    in_line = in_block = in_str = in_chr = False
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line:
            out.append(c if c == "\n" else " "); in_line = (c != "\n"); i += 1; continue
        if in_block:
            if c == "*" and nxt == "/":
                out.append("  "); i += 2; in_block = False; continue
            out.append("\n" if c == "\n" else " "); i += 1; continue
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == '"':
                in_str = False
            i += 1; continue
        if in_chr:
            out.append(c)
            if c == "\\":
                out.append(nxt); i += 2; continue
            if c == "'":
                in_chr = False
            i += 1; continue
        if c == "/" and nxt == "/":
            in_line = True; out.append("  "); i += 2; continue
        if c == "/" and nxt == "*":
            in_block = True; out.append("  "); i += 2; continue
        if c == '"':
            in_str = True; out.append(c); i += 1; continue
        if c == "'":
            in_chr = True; out.append(c); i += 1; continue
        out.append(c); i += 1
    return "".join(out)

# ---------- V1 前置：收集 src/** 全部 @Mixin 声明 ----------
mixins = []   # {file, fqcn, path, targets: [(raw, line)]}
src_dir = os.path.join(root, 'src')
if not os.path.isdir(src_dir):
    print('[5/8] FAIL — src/ 不存在')
    sys.exit(1)
for dirpath, _, files in os.walk(src_dir):
    for fn in sorted(files):
        if not fn.endswith('.java'):
            continue
        path = os.path.join(dirpath, fn)
        try:
            raw = open(path, encoding='utf-8', errors='replace').read()
        except OSError:
            continue
        if '@Mixin' not in raw:
            continue
        code = strip_comments(raw)
        pm = re.search(r'package\s+([\w.]+)\s*;', code)
        pkg = pm.group(1) if pm else ''
        fqcn = (pkg + '.' if pkg else '') + fn[:-5]
        targets = []
        for i, l in enumerate(code.splitlines()):
            for am in re.finditer(r'@\s*Mixin\s*\(([^)]*)\)', l):
                args = am.group(1)
                for tm in re.finditer(r'targets\s*=\s*"([^"]+)"', args):
                    targets.append((tm.group(1), i + 1))
                tb = re.search(r'targets\s*=\s*\{([^}]*)\}', args)
                if tb:
                    for s in re.findall(r'"([^"]+)"', tb.group(1)):
                        targets.append((s, i + 1))
                for tm in re.finditer(r'targets\s*=\s*([\w.]+)\.class\b', args):
                    targets.append((tm.group(1), i + 1))
                for tm in re.finditer(r'value\s*=\s*"([^"]+)"', args):
                    targets.append((tm.group(1), i + 1))
                for tm in re.finditer(r'value\s*=\s*([\w.]+)\.class\b', args):
                    targets.append((tm.group(1), i + 1))
                pm2 = re.match(r'\s*(?:[\w.]+\s*\.\s*)?([\w.]+)\.class\b', args)
                if pm2:
                    targets.append((pm2.group(1), i + 1))
                pm3 = re.match(r'\s*"([^"]+)"', args)
                if pm3:
                    targets.append((pm3.group(1), i + 1))
        if targets:
            mixins.append({'file': os.path.relpath(path, root), 'fqcn': fqcn,
                           'path': path, 'targets': targets})

# ---------- V2：解析 resources/*.mixins.json 注册表 ----------
# R3-15 加固：os.listdir → os.walk 递归收集（当前 5 分片全在根层，行为不变；
# 未来分片若落子目录不再漏扫——原实现漏扫时其 @Mixin 会误报"未注册"）。
problems = []
registered = {}   # fqcn -> config file
configs = []
res_dir = os.path.join(root, 'resources')
cfg_files = []
if os.path.isdir(res_dir):
    for dirpath, _, files in os.walk(res_dir):
        for fn in sorted(files):
            if fn.endswith('.mixins.json'):
                cfg_files.append(os.path.relpath(os.path.join(dirpath, fn), res_dir))
for fn in cfg_files:
    try:
        with open(os.path.join(res_dir, fn), encoding='utf-8') as f:
            cfg = json.load(f)
    except (OSError, ValueError) as e:
        problems.append('%s: mixins.json 解析失败: %s' % (fn, e))
        continue
    pkg = cfg.get('package') or ''
    entries = []
    for key in ('mixins', 'client', 'server'):
        for e in (cfg.get(key) or []):
            entries.append((pkg + '.' + e) if pkg else e)
    configs.append({'name': fn, 'cfg': cfg, 'entries': entries})
    for fq in entries:
        if fq in registered:
            if registered[fq] == fn:
                problems.append('%s: %s 同文件内重复注册' % (fn, fq))
            else:
                problems.append('%s: %s 重复注册（%s 与 %s）' % (fn, fq, registered[fq], fn))
        else:
            registered[fq] = fn
if not configs:
    problems.append('resources/ 下无任何 *.mixins.json（Mixin 子系统无注册表）')

# 类字面量（bare 名）解析：import 优先，回退同包
def resolve_bare(mixin_path, bare):
    try:
        src = strip_comments(open(mixin_path, encoding='utf-8', errors='replace').read())
    except OSError:
        return bare
    m = re.search(r'import\s+(?:static\s+)?([\w.]+\.' + re.escape(bare) + r')\s*;', src)
    if m:
        return m.group(1)
    pm = re.search(r'package\s+([\w.]+)\s*;', src)
    if pm:
        return pm.group(1) + '.' + bare
    return bare

# ---------- V1 + V3：目标解析 + 插件门控 ----------
kind_count = {'mojmap': 0, 'obf': 0, 'src': 0}
for mx in mixins:
    cfg_name = registered.get(mx['fqcn'])
    cfg = next((c for c in configs if c['name'] == cfg_name), None)
    for raw, ln in mx['targets']:
        if raw.startswith('net.minecraft.'):
            kind = 'mojmap'
            resolved = raw
        elif raw in OBF:
            kind = 'obf'
            resolved = raw
        elif '.' in raw:
            kind = 'src'
            resolved = raw
        else:
            resolved = resolve_bare(mx['path'], raw)
            kind = 'src'
        if kind == 'src':
            p = os.path.join(root, 'src', *resolved.split('.')) + '.java'
            if not os.path.isfile(p):
                problems.append('%s:%d: @Mixin 目标类 %s 在 src/ 不存在（目标不可见）'
                                % (mx['file'], ln, resolved))
                continue
            kind_count['src'] += 1
        elif kind == 'mojmap':
            if not cfg or not cfg['cfg'].get('plugin'):
                problems.append('%s:%d: mojmap 目标 %s 的配置 %s 缺 plugin（无可见性门控，'
                                '混淆宿主上 PREPARE 失败会毒化 transformer 会话）'
                                % (mx['file'], ln, raw, cfg_name))
                continue
            kind_count['mojmap'] += 1
        else:  # obf
            if not cfg or not cfg['cfg'].get('plugin'):
                problems.append('%s:%d: 混淆表目标 %s 的配置 %s 缺 plugin（无可见性门控）'
                                % (mx['file'], ln, raw, cfg_name))
                continue
            kind_count['obf'] += 1
        if kind in ('mojmap', 'obf'):
            plugin = cfg['cfg']['plugin']
            pp = os.path.join(root, 'src', *plugin.split('.')) + '.java'
            if not os.path.isfile(pp):
                problems.append('%s: plugin %s 源文件不存在' % (cfg_name, plugin))
                continue
            try:
                psrc = open(pp, encoding='utf-8', errors='replace').read()
            except OSError:
                psrc = ''
            gated = 'shouldApplyMixin' in psrc
            probed = ('getResource' in psrc or 'Class.forName' in psrc
                      or 'ResourceVisible' in psrc)
            if not (gated and probed):
                problems.append('%s: plugin %s 未实现可见性门控（缺 shouldApplyMixin '
                                '或资源可见性探测 getResource/Class.forName）'
                                % (cfg_name, plugin))

# ---------- V2：双向注册完备 ----------
for mx in mixins:
    if mx['fqcn'] not in registered:
        problems.append('%s: @Mixin 类未注册到任何 resources/*.mixins.json'
                        '（对 mixin 服务不可见）' % mx['file'])
for c in configs:
    for fq in c['entries']:
        p = os.path.join(root, 'src', *fq.split('.')) + '.java'
        if not os.path.isfile(p):
            problems.append('%s: 注册条目 %s 无对应源文件（死注册）' % (c['name'], fq))

if problems:
    print('[5/8] FAIL — Mixin 目标可见性问题：')
    for p in problems:
        print('  ' + p)
    sys.exit(1)
print('[5/8] PASS — %d 个 @Mixin 目标全部可解析（mojmap=%d / 混淆表=%d / src=%d），'
      '%d 个 mixins.json 注册双向完备，可见性门控插件齐备'
      % (sum(kind_count.values()), kind_count['mojmap'], kind_count['obf'],
         kind_count['src'], len(configs)))
sys.exit(0)
PYGATE5
)" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    note_fail
  fi
}

# ---------------------------------------------------------------------------
# [6/8] 文档一致性验证：verify_docs missing=0
# ---------------------------------------------------------------------------
gate6_docs() {
  echo "== [6/8] 文档一致性验证（tools/verify_docs.py，missing=0） =="
  local out rc=0
  out="$(python3 tools/verify_docs.py 2>&1)" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    echo "[6/8] FAIL — verify_docs 退出码 $rc（missing>0）"
    note_fail
    return 0
  fi
  echo "[6/8] PASS — verify_docs missing=0"
}

# ---------------------------------------------------------------------------
# [7/8] 覆盖率检查：coverage_checker 退出码 0（100%、empty=0）
# ---------------------------------------------------------------------------
gate7_coverage() {
  echo "== [7/8] 覆盖率检查（tools/coverage_checker.py src，100%、empty=0） =="
  if [ ! -f tools/coverage_checker.py ]; then
    echo "[7/8] FAIL — tools/coverage_checker.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/coverage_checker.py src 2>&1)" || rc=$?
  printf '%s\n' "$out" | tail -n 6
  if [ "$rc" -ne 0 ]; then
    echo "[7/8] FAIL — coverage_checker 退出码 $rc（要求 0：100% 覆盖、empty=0）"
    note_fail
    return 0
  fi
  echo "[7/8] PASS — coverage_checker 退出码 0"
}

# ---------------------------------------------------------------------------
# [8/8] 真实 GUI 证据链静态检查 —— Round 1 SA-1.15 新增（红线 8）
# ---------------------------------------------------------------------------
# 对"真实客户端 GUI 证据链"做静态存在性检查（只查仓库内容，不跑游戏；动态证据由
# scripts/real_client_gui_test.sh 在真实客户端上执行并断言）：
#   G1. src/nexus/hooks/NexusHooks.java 含 "[NEXUS-GUI-PROOF]" 字符串字面量
#       —— 真实客户端日志特征行的发射点（纯反射 children 计数，bootstrap 安全）；
#       仅注释提及不算，必须是代码级字符串。
#   G2. scripts/real_client_gui_test.sh 含 "Mixin applied to fof" 与 "crash-reports"
#       断言 —— 真实 GUI 测试对 mixin 生效（obf TitleScreen=fof）与零崩溃的
#       强制断言（缺一即该测试 FAILED，见其"红线 1 强制断言"段）。
#   G3. resources/nexus-title-mojmap.mixins.json 的 refmap 配置存在 —— 显式
#       "refmap" 键指向的文件存在于 resources/，或按 Mixin 默认命名约定落地的
#       resources/nexus-title-mojmap.refmap.json 存在（mojmap 目标 mixin 的运行时
#       重映射表；缺失则混淆宿主上 refmap 解析为空、注入静默失效）。refmap 文件
#       由主代理创建（SA-1.15 REQUESTS）；缺失即 FAIL，不 SKIP（证据链红线项）。
gate8_gui_proof() {
  echo "== [8/8] 真实 GUI 证据链静态检查（GUI-PROOF 特征行 + real_client_gui_test 断言 + mojmap refmap） =="
  local ok=1
  # ---- G1：GUI-PROOF 特征行字符串字面量 ----
  if [ ! -f src/nexus/hooks/NexusHooks.java ]; then
    echo "  [8/8] G1 FAIL — src/nexus/hooks/NexusHooks.java 不存在"
    ok=0
  else
    local g1_hits=""
    g1_hits="$(rg -n -F '"[NEXUS-GUI-PROOF]' src/nexus/hooks/NexusHooks.java 2>/dev/null || true)"
    if [ -z "$g1_hits" ]; then
      echo "  [8/8] G1 FAIL — NexusHooks.java 缺 \"[NEXUS-GUI-PROOF]\" 字符串字面量（真实日志特征行发射点缺失）"
      ok=0
    elif printf '%s\n' "$g1_hits" | rg -q -v '^[0-9]+:[[:space:]]*(//|\*|/\*)'; then
      echo "  [8/8] G1 PASS — NexusHooks.java 含 \"[NEXUS-GUI-PROOF]\" 代码级字符串字面量（非注释）"
    else
      echo "  [8/8] G1 FAIL — \"[NEXUS-GUI-PROOF]\" 仅出现在注释中（须为代码级字符串字面量）"
      ok=0
    fi
  fi
  # ---- G2：real_client_gui_test.sh 双断言 ----
  if [ ! -f scripts/real_client_gui_test.sh ]; then
    echo "  [8/8] G2 FAIL — scripts/real_client_gui_test.sh 不存在"
    ok=0
  else
    local c_fof=0 c_crash=0
    c_fof="$(rg -c -F 'Mixin applied to fof' scripts/real_client_gui_test.sh 2>/dev/null || true)"
    c_crash="$(rg -c -F 'crash-reports' scripts/real_client_gui_test.sh 2>/dev/null || true)"
    if [ "${c_fof:-0}" -ge 1 ] && [ "${c_crash:-0}" -ge 1 ]; then
      echo "  [8/8] G2 PASS — real_client_gui_test.sh 含 \"Mixin applied to fof\"（${c_fof} 处）与 \"crash-reports\"（${c_crash} 处）断言"
    else
      echo "  [8/8] G2 FAIL — real_client_gui_test.sh 断言缺失：\"Mixin applied to fof\" 命中 ${c_fof:-0}（须≥1）、\"crash-reports\" 命中 ${c_crash:-0}（须≥1）"
      ok=0
    fi
  fi
  # ---- G3：mojmap mixin 配置的 refmap ----
  python3 - "$ROOT" <<'PYGATE8R' || ok=0
import json, os, sys

root = sys.argv[1]
res = os.path.join(root, 'resources')
cfg_name = 'nexus-title-mojmap.mixins.json'
cfg_path = os.path.join(res, cfg_name)
if not os.path.isfile(cfg_path):
    print('  [8/8] G3 FAIL — resources/%s 不存在（mojmap TitleScreen mixin 配置缺失）' % cfg_name)
    sys.exit(1)
try:
    with open(cfg_path, encoding='utf-8') as f:
        cfg = json.load(f)
except (OSError, ValueError) as e:
    print('  [8/8] G3 FAIL — resources/%s 解析失败: %s' % (cfg_name, e))
    sys.exit(1)
refmap = cfg.get('refmap')
if isinstance(refmap, str) and refmap.strip():
    want = refmap.strip()
    if not want.endswith('.json'):
        want += '.json'
    p = os.path.join(res, want)
    if os.path.isfile(p):
        print('  [8/8] G3 PASS — refmap 配置存在：resources/%s（mixins.json 显式 refmap 键）' % want)
        sys.exit(0)
    print('  [8/8] G3 FAIL — mixins.json 声明 refmap="%s" 但 resources/%s 不存在' % (refmap, want))
    sys.exit(1)
# 无显式 refmap 键：按 Mixin 默认命名约定 <config>.mixins.json -> <config>.refmap.json
default = 'nexus-title-mojmap.refmap.json'
p = os.path.join(res, default)
if os.path.isfile(p):
    print('  [8/8] G3 PASS — refmap 配置存在：resources/%s（Mixin 默认命名约定）' % default)
    sys.exit(0)
print('  [8/8] G3 FAIL — refmap 配置缺失：resources/%s 无 "refmap" 键，且默认约定文件 '
      'resources/%s 不存在（待主代理创建）' % (cfg_name, default))
sys.exit(1)
PYGATE8R
  if [ "$ok" -eq 1 ]; then
    echo "[8/8] PASS — GUI 证据链静态三要素齐备（G1 GUI-PROOF 特征行 / G2 真实测试断言 / G3 mojmap refmap）"
  else
    echo "[8/8] FAIL — GUI 证据链静态检查未通过（见上 G1/G2/G3 明细）"
    note_fail
  fi
}

# ---------------------------------------------------------------------------
# [9] 附加门禁：终清检查（stub_eraser --check 无未终清发现）
# ---------------------------------------------------------------------------
gate9_stub_eraser() {
  echo "== [9] 附加-终清检查（tools/stub_eraser.py --check，无未终清发现） =="
  if [ ! -f tools/stub_eraser.py ]; then
    echo "[9] FAIL — tools/stub_eraser.py 不存在（T2-G 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local out rc=0
  out="$(python3 tools/stub_eraser.py --check 2>&1)" || rc=$?
  printf '%s\n' "$out" | head -n 20
  if [ "$rc" -ne 0 ]; then
    echo "[9] FAIL — stub_eraser --check 退出码 $rc（存在未终清发现）"
    note_fail
    return 0
  fi
  echo "[9] PASS — 无未终清发现"
}

# ---------------------------------------------------------------------------
# [10] 附加门禁：继承图自洽（条件门禁）—— map 存在才启用
# ---------------------------------------------------------------------------
# build/inheritance-map.properties 由 T3-A 继承链生成面在全量重生成时产出
# （主代理执行）；未落地时本门禁 SKIP 不阻断，落地后自动变为硬门禁。检查：
# extends 链无环（≤1000 步终止）、extends 目标可解析（map/src/JDK）、implements
# 目标非 enum 形态；gap 文件只统计不判失败。
# T3-A 产物双写：build/（沙箱异步清理风险）+ docs/inheritance/（入库持久）——
# 门禁优先读 build/，缺失回退 docs/ 副本。
gate10_inheritance() {
  echo "== [10] 附加-继承图自洽（tools/inheritance_checker.py --no-stats，条件门禁） =="
  if [ ! -f tools/inheritance_checker.py ]; then
    echo "[10] FAIL — tools/inheritance_checker.py 不存在（T3-I 并行创建中，留待重试）"
    note_fail
    return 0
  fi
  local MAP=build/inheritance-map.properties
  if [ ! -f "$MAP" ] && [ -f docs/inheritance/inheritance-map.properties ]; then
    MAP=docs/inheritance/inheritance-map.properties
    # 同步 gaps/stats 路径（checker 默认 build/——传参）
    if [ ! -f build/inheritance-gaps.txt ] && [ -f docs/inheritance/inheritance-gaps.txt ]; then
      mkdir -p build
      cp docs/inheritance/inheritance-gaps.txt docs/inheritance/inheritance-stats.txt build/ 2>/dev/null
    fi
    cp "$MAP" build/inheritance-map.properties
  fi
  if [ ! -f "$MAP" ]; then
    GATE10_SKIPPED=1
    echo "[10] SKIP — 继承 map 不存在（build/ 与 docs/inheritance/ 均无；T3-A 继承链未重生成）"
    return 0
  fi
  local out rc=0
  out="$(python3 tools/inheritance_checker.py --no-stats 2>&1)" || rc=$?
  printf '%s\n' "$out" | tail -n 20
  if [ "$rc" -ne 0 ]; then
    echo "[10] FAIL — inheritance_checker 退出码 $rc（继承图不自洽：CYCLE/STEP_LIMIT/MISSING_EXTENDS/ENUM_IMPLEMENTS，见上）"
    note_fail
    return 0
  fi
  echo "[10] PASS — 继承图自洽（无环；extends 目标可解析；implements 目标非 enum 形态）"
}

# ---------------------------------------------------------------------------
# [11] 附加门禁：bootstrap 白名单闭包自检（R7-1，R6-13 防再犯）—— dist 存在才启用
# ---------------------------------------------------------------------------
# NexusAgent.appendBootstrapHooks 提取上 bootstrap 的白名单类（keep 正则由工具
# 从 NexusAgent.java 源码逐字提取，与运行时语义同源，防双源漂移），其「解析期
# 可达引用闭包」必须 ⊆ 白名单 ∪ JDK——否则 bootstrap 副本解析时 NCDFE 击穿
# premain（R6-13：v1 白名单含 ModArtifact → Builder <init> 引用 Ecosystem →
# 混沌 73 mod 全灭）。方法体/签名级惰性引用输出 WARN 供人工核对（不阻断，如
# SideDetector.filterForEnv → ModArtifact，源码注释已论证懒解析永不触发）。
# dist/nexus-loader.jar 未构建时 SKIP 不阻断（终态行保持 "PASS 8/8"）；
# 工具缺失 / jar 不可读 / 解析失败 → FAIL（无法证明闭包干净）。
gate11_bootstrap_whitelist() {
  echo "== [11] 附加-bootstrap 白名单闭包自检（tools/bootstrap_whitelist_check.py，条件门禁） =="
  if [ ! -f tools/bootstrap_whitelist_check.py ]; then
    echo "[11] FAIL — tools/bootstrap_whitelist_check.py 不存在（R7-1 创建）"
    note_fail
    return 0
  fi
  if [ ! -f dist/nexus-loader.jar ]; then
    GATE11_SKIPPED=1
    echo "[11] SKIP — dist/nexus-loader.jar 不存在（未构建；构建后自动变为硬门禁）"
    return 0
  fi
  local out rc=0
  out="$(python3 tools/bootstrap_whitelist_check.py --jar dist/nexus-loader.jar 2>&1)" || rc=$?
  printf '%s\n' "$out"
  if [ "$rc" -ne 0 ]; then
    echo "[11] FAIL — bootstrap 白名单闭包自检退出码 $rc（解析期可达违例/白名单不可解析，见上）"
    note_fail
    return 0
  fi
  echo "[11] PASS — 白名单解析期可达引用闭包 ⊆ 白名单 ∪ JDK（WARN 供人工核，不阻断）"
}

# ---------------------------------------------------------------------------
# --selftest：[4/8] 豁免负样本自检（Round 2 SA-2.14）
# ---------------------------------------------------------------------------
# 背景：Round 1 集成的 FAIL_REVIEWED 豁免表（引擎 A）与 ASM_GATE_WHITELIST（引擎 B）
# 都是"按路径放行"的静态豁免——豁免必须防止过匹配：新文件 / 同名文件形态漂移不得被
# 静默放行。本模式在 /tmp/review_selftest_<ts>/ 下为每个样本构造独立 src 树（独立
# 扫描根 → 退出码即该样本的门 4 判定，样本之间互不遮蔽），复用门 4 的两个引擎函数
# （gate4_inline_engine / gate4_engine_b——与默认门禁路径同一实现，不是复刻副本）
# 逐样本判定并核对期望，终态行 SELFCHECK PASS/FAIL（退出码 0/1）。
#
# 样本（门 4 综合 = 引擎 A rc ∨ 引擎 B rc；括号内为该样本专门证明的引擎）：
#   ⓪ 正控     真实 src：ResourceLocationBridgeSelfTest.java 仍按复核形态豁免
#               期望 引擎A 输出含 [EXEMPT-REVIEWED] 且无 [DRIFT]（形态锁不误伤真实文件）
#   ① 新文件   src/nexus/inject/NewHostWeaver.java：ClassReader+ClassWriter+MC 点名字面
#               期望 门4=FAIL（引擎A=FAIL：路径不在豁免表，不得放行）
#   ② 同名漂移 src/nexus/selftest/ResourceLocationBridgeSelfTest.java：保留复核形态
#               （synth/* fixture + MC 点名字面）并新增 ClassFileTransformer/addTransformer
#               期望 门4=FAIL（引擎A=FAIL 且含 [DRIFT] 偏离标记：形态锁生效，不得静默豁免）
#   ③ 自有生成 src/nexus/gen/OwnClassGen.java：纯 ClassWriter 生成自有类，无 MC 字面
#               期望 门4=PASS（引擎A/B 均 0；豁免明细"生成自有新类"含 OwnClassGen.java）
#   ④ 干净文件 src/nexus/clean/PlainService.java：无任何 ASM 用法
#               期望 门4=PASS（引擎A/B 均 0）
#   ⑤ 白名单同名新文件（引擎 B 负样本）src/nexus/evil/TitleScreenHook.java：与白名单
#               nexus/gui/TitleScreenHook.java 同名但位于另一包，new ClassReader("net/minecraft/…")
#               期望 门4=FAIL（引擎B=FAIL：白名单按精确路径匹配，不得按文件名过匹配）
#
# 隔离性：只写 /tmp 临时目录（trap EXIT 清理）；引擎 A 纯读、引擎 B 门模式不写
# ast_report.json；不调用 note_fail、不触碰 FAILED；无参数的默认门禁路径不受影响。
st_run_gate4() {
  # $1 = 样本根（其下含 src/）。设置 ST_A/ST_B = 引擎 A/B 退出码，ST_G = 门 4 综合，
  # ST_A_OUT/ST_B_OUT = 两引擎输出（供标记核对与证据透传）。
  ST_A=0; ST_B=0; ST_G=0
  ST_A_OUT="$(gate4_inline_engine "$1" 2>&1)" || ST_A=$?
  ST_B_OUT="$(gate4_engine_b "$1/src" 2>&1)" || ST_B=$?
  if [ "$ST_A" -ne 0 ] || [ "$ST_B" -ne 0 ]; then
    ST_G=1
  fi
}

st_expect() {
  # $1 = 标签，$2 = 实际，$3 = 期望（字符串等值）
  ST_TOTAL=$((ST_TOTAL + 1))
  if [ "$2" = "$3" ]; then
    echo "    [OK]  $1 = $2（期望 $3）"
  else
    echo "    [BAD] $1 = $2（期望 $3）"
    ST_BAD=$((ST_BAD + 1))
  fi
}

st_expect_has() {
  # $1 = 标签，$2 = 固定子串，$3 = 被检文本
  ST_TOTAL=$((ST_TOTAL + 1))
  if printf '%s\n' "$3" | grep -qF -- "$2"; then
    echo "    [OK]  $1 含「$2」"
  else
    echo "    [BAD] $1 缺「$2」"
    ST_BAD=$((ST_BAD + 1))
  fi
}

st_expect_lacks() {
  # $1 = 标签，$2 = 固定子串，$3 = 被检文本（不得包含）
  ST_TOTAL=$((ST_TOTAL + 1))
  if printf '%s\n' "$3" | grep -qF -- "$2"; then
    echo "    [BAD] $1 不应含「$2」"
    ST_BAD=$((ST_BAD + 1))
  else
    echo "    [OK]  $1 不含「$2」"
  fi
}

st_dump() {
  # 引擎输出缩进透传（自检证据可读）
  printf '%s\n' "$1" | sed 's/^/      | /'
}

run_review_selftest() {
  local dir
  dir="/tmp/review_selftest_$(date +%s)_$$"
  mkdir -p "$dir/c1/src/nexus/inject" "$dir/c2/src/nexus/selftest" \
           "$dir/c3/src/nexus/gen" "$dir/c4/src/nexus/clean" "$dir/c5/src/nexus/evil"
  # dir 已是展开后的定值，须在注册 trap 时固化
  # shellcheck disable=SC2064
  trap "rm -rf '$dir'" EXIT
  ST_BAD=0
  ST_TOTAL=0
  echo "== [SELFCHECK] code_review.sh --selftest：[4/8] 豁免负样本自检（SA-2.14；双引擎 = 默认门禁同一实现） =="
  echo "样本根: $dir（每样本独立 src 树，退出时清理）"

  # ---- 样本①：新文件（不在任何豁免表），改写器点名 MC 类 ----
  cat > "$dir/c1/src/nexus/inject/NewHostWeaver.java" <<'JAVA'
package nexus.inject;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** SA-2.14 负样本①：新文件，ClassReader+ClassWriter 改写器 + MC 类点名字面。 */
public final class NewHostWeaver {
    private static final String PLAYER = "net.minecraft.server.level.ServerPlayer";

    public byte[] weave(byte[] in) {
        ClassReader cr = new ClassReader(in);
        ClassWriter cw = new ClassWriter(cr, 0);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "hook", "()V", null, null);
        mv.visitFieldInsn(Opcodes.GETSTATIC, PLAYER.replace('.', '/'), "DATA", "I");
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, PLAYER.replace('.', '/'), "tick", "()V", false);
        cr.accept(cw);
        return cw.toByteArray();
    }
}
JAVA

  # ---- 样本②：与 FAIL_REVIEWED 同路径，复核形态 + 形态漂移（JVM instrument 改写器） ----
  cat > "$dir/c2/src/nexus/selftest/ResourceLocationBridgeSelfTest.java" <<'JAVA'
package nexus.selftest;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * SA-2.14 负样本②：与 FAIL_REVIEWED 同路径。保留复核形态（ClassWriter 生成 synth/*
 * fixture、MC 点名字面作构造引用），但形态漂移——新增 JVM instrument 改写器特征。
 */
public final class ResourceLocationBridgeSelfTest implements ClassFileTransformer {
    private static final String RL = "net/minecraft/resources/ResourceLocation";

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain pd, byte[] bytes) {
        if (className == null || !className.startsWith(RL)) {
            return null;
        }
        ClassReader cr = new ClassReader(bytes);
        ClassWriter cw = new ClassWriter(cr, 0);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "drift", "()V", null, null);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/selftest/DriftHook", "go", "()V", false);
        cr.accept(cw);
        return cw.toByteArray();
    }

    static void register(Instrumentation inst) {
        inst.addTransformer(new ResourceLocationBridgeSelfTest());
    }

    private static byte[] synthPair() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                "synth/RlPair", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "pair", "()Lnet/minecraft/resources/ResourceLocation;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, RL);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("jei:thing");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, RL, "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(3, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
JAVA

  # ---- 样本③：纯 ClassWriter 生成自有新类（无 ClassReader、无 MC 字面） ----
  cat > "$dir/c3/src/nexus/gen/OwnClassGen.java" <<'JAVA'
package nexus.gen;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** SA-2.14 样本③：纯生成器——生成自有新类 nexus/gen/GeneratedHook。 */
public final class OwnClassGen {
    public static byte[] generate() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                "nexus/gen/GeneratedHook", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/gen/OwnClassGen", "callback", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    public static void callback() {
        System.out.println("generated hook ran");
    }
}
JAVA

  # ---- 样本④：干净文件（无任何 ASM 用法） ----
  cat > "$dir/c4/src/nexus/clean/PlainService.java" <<'JAVA'
package nexus.clean;

/** SA-2.14 样本④：干净文件，无任何 ASM 用法。 */
public final class PlainService {
    private int count;

    public int increment() {
        count += 1;
        return count;
    }
}
JAVA

  # ---- 样本⑤：与引擎 B 白名单 nexus/gui/TitleScreenHook.java 同名的新文件（另一包） ----
  cat > "$dir/c5/src/nexus/evil/TitleScreenHook.java" <<'JAVA'
package nexus.evil;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** SA-2.14 负样本⑤：与白名单条目同名的另一包新文件，直读 MC 类字节进改写管线。 */
public final class TitleScreenHook {
    public static byte[] build() {
        ClassReader cr = new ClassReader("net/minecraft/client/gui/screens/TitleScreen");
        ClassWriter cw = new ClassWriter(cr, 0);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "hooked", "()V", null, null);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                "net/minecraft/client/gui/screens/TitleScreen", "tick", "()V", false);
        cr.accept(cw);
        return cw.toByteArray();
    }
}
JAVA

  # ---- ⓪ 正控：真实 src 的复核豁免仍生效（形态锁不误伤真实自测文件） ----
  echo "-- 样本⓪ 正控：真实 src/nexus/selftest/ResourceLocationBridgeSelfTest.java 保持复核豁免（引擎A 整体 rc 不作断言，仅核对豁免/漂移标记）"
  ST_A=0
  ST_A_OUT="$(gate4_inline_engine "$ROOT" 2>&1)" || ST_A=$?
  echo "    引擎A rc=$ST_A"
  st_expect_has "⓪ 豁免行存在" "[EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java" "$ST_A_OUT"
  st_expect_lacks "⓪ 无漂移标记" "[DRIFT] src/nexus/selftest/ResourceLocationBridgeSelfTest.java" "$ST_A_OUT"

  # ---- ① 新文件 → 门 4 FAIL（引擎 A：路径不在豁免表） ----
  echo "-- 样本① 新文件 c1/src/nexus/inject/NewHostWeaver.java（ClassReader+ClassWriter+MC 点名字面）→ 期望 门4=FAIL / 引擎A=FAIL"
  st_run_gate4 "$dir/c1"
  echo "    引擎A rc=$ST_A  引擎B rc=$ST_B  → 门4 rc=$ST_G"
  st_dump "$ST_A_OUT"
  st_dump "$ST_B_OUT"
  st_expect "① 门4 综合" "$ST_G" 1
  st_expect "① 引擎A（新文件不在豁免表）" "$ST_A" 1
  st_expect_has "① 引擎A FAIL 点名样本" "src/nexus/inject/NewHostWeaver.java" "$ST_A_OUT"

  # ---- ② 同名漂移 → 门 4 FAIL（引擎 A：形态锁 [DRIFT]，不得静默豁免） ----
  echo "-- 样本② 同名漂移 c2/src/nexus/selftest/ResourceLocationBridgeSelfTest.java（复核形态 + instrument 改写器特征）→ 期望 门4=FAIL / 引擎A=FAIL+[DRIFT]"
  st_run_gate4 "$dir/c2"
  echo "    引擎A rc=$ST_A  引擎B rc=$ST_B  → 门4 rc=$ST_G"
  st_dump "$ST_A_OUT"
  st_dump "$ST_B_OUT"
  st_expect "② 门4 综合" "$ST_G" 1
  st_expect "② 引擎A（形态锁：漂移不豁免）" "$ST_A" 1
  st_expect_has "② 引擎A [DRIFT] 偏离标记" "[DRIFT] src/nexus/selftest/ResourceLocationBridgeSelfTest.java" "$ST_A_OUT"
  st_expect_lacks "② 引擎A 不得打 EXEMPT-REVIEWED" "[EXEMPT-REVIEWED] src/nexus/selftest/ResourceLocationBridgeSelfTest.java" "$ST_A_OUT"

  # ---- ③ 自有生成 → 门 4 PASS（豁免明细列出自有生成） ----
  echo "-- 样本③ 自有生成 c3/src/nexus/gen/OwnClassGen.java（纯 ClassWriter，无 MC 字面）→ 期望 门4=PASS / 豁免明细含样本"
  st_run_gate4 "$dir/c3"
  echo "    引擎A rc=$ST_A  引擎B rc=$ST_B  → 门4 rc=$ST_G"
  st_dump "$ST_A_OUT"
  st_dump "$ST_B_OUT"
  st_expect "③ 门4 综合" "$ST_G" 0
  st_expect "③ 引擎A（生成自有新类放行）" "$ST_A" 0
  st_expect "③ 引擎B" "$ST_B" 0
  st_expect_has "③ 引擎A 豁免明细列出自有生成" "生成自有新类 1 个（OwnClassGen.java）" "$ST_A_OUT"

  # ---- ④ 干净文件 → 门 4 PASS ----
  echo "-- 样本④ 干净文件 c4/src/nexus/clean/PlainService.java（无 ASM 用法）→ 期望 门4=PASS"
  st_run_gate4 "$dir/c4"
  echo "    引擎A rc=$ST_A  引擎B rc=$ST_B  → 门4 rc=$ST_G"
  st_dump "$ST_A_OUT"
  st_dump "$ST_B_OUT"
  st_expect "④ 门4 综合" "$ST_G" 0
  st_expect "④ 引擎A" "$ST_A" 0
  st_expect "④ 引擎B" "$ST_B" 0

  # ---- ⑤ 白名单同名新文件 → 门 4 FAIL（引擎 B：白名单精确路径，不得按文件名过匹配） ----
  echo "-- 样本⑤ 白名单同名新文件 c5/src/nexus/evil/TitleScreenHook.java（new ClassReader(\"net/minecraft/…\")）→ 期望 门4=FAIL / 引擎B=FAIL"
  st_run_gate4 "$dir/c5"
  echo "    引擎A rc=$ST_A  引擎B rc=$ST_B  → 门4 rc=$ST_G"
  st_dump "$ST_A_OUT"
  st_dump "$ST_B_OUT"
  st_expect "⑤ 门4 综合" "$ST_G" 1
  st_expect "⑤ 引擎B（同名新文件不得按文件名白名单放行）" "$ST_B" 1
  st_expect_has "⑤ 引擎B FAIL 判定" "[ASM-INJECTION] FAIL" "$ST_B_OUT"
  st_expect_has "⑤ 引擎B FAIL 点名样本" "nexus/evil/TitleScreenHook.java" "$ST_B_OUT"
  st_expect_has "⑤ 引擎B b1 证据（直读 MC 字节）" "new ClassReader(" "$ST_B_OUT"
  st_expect_lacks "⑤ 引擎B 不得列白名单" "[WHITELIST] nexus/evil/TitleScreenHook.java" "$ST_B_OUT"

  echo
  if [ "$ST_BAD" -eq 0 ]; then
    echo "SELFCHECK PASS — $ST_TOTAL/$ST_TOTAL 项期望符合（豁免无过匹配：新文件 / 同名形态漂移 / 白名单同名新文件均不放行；自有生成 / 干净文件放行；真实复核豁免保持）"
    return 0
  fi
  echo "SELFCHECK FAIL — $ST_BAD/$ST_TOTAL 项期望不符（见上 [BAD]：豁免存在过匹配或形态锁误伤，门 4 须修复后重跑）"
  return 1
}

# ---- 模式分派：--selftest 走豁免负样本自检后退出；无参数 = 默认门禁路径（不变） ----
if [ "${1:-}" = "--selftest" ]; then
  if run_review_selftest; then
    exit 0
  fi
  exit 1
fi

gate1_shell_scan
gate2_markers
gate3_ast_body
gate4_asm
gate5_mixin_targets
gate6_docs
gate7_coverage
gate8_gui_proof
gate9_stub_eraser
gate10_inheritance
gate11_bootstrap_whitelist

if [ "$FAILED" -ne 0 ]; then
  echo "CODE REVIEW: FAIL（存在未通过门禁，见上）"
  exit 1
fi
EXTRA10="[10] PASS"
if [ "$GATE10_SKIPPED" -ne 0 ]; then
  EXTRA10="[10] SKIP-继承 map 未生成"
fi
EXTRA11="[11] PASS"
if [ "$GATE11_SKIPPED" -ne 0 ]; then
  EXTRA11="[11] SKIP-dist 未构建"
fi
echo "CODE REVIEW: PASS 8/8（红线八门禁全绿；附加门禁 [9] PASS / $EXTRA10 / $EXTRA11）"
