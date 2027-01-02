#!/usr/bin/env bash
# gate_literals.sh — NexusLoader 验收特征日志字面量契约（R2-11 单一来源）
#
# 用法（bash 消费方）:
#   source "$(cd "$(dirname "$0")" && pwd)/gate_literals.sh"
#   grep -qF "$LIT_GUI_PROOF" <日志>        # 固定字符串匹配（-F，防正则误匹配）
#
# 自检（直接执行、不启动游戏；R3-14 SA-3.14 新增——此前该命令静默 exit 0 假绿）:
#   bash scripts/gate_literals.sh --check   # 委托同目录 gate_literals.py --check 后退出
#   （source 进消费方时 BASH_SOURCE[0] != $0，永不触发委托/exit，语义不变）
#
# 纪律（R1-4 REQUESTS 落地）:
#   1. 所有验收/判定脚本的特征断言一律引用本文件变量 + 固定字符串匹配
#      （bash: grep -qF；python: 字面量 in / re.escape，见 gate_literals.py）。
#   2. 方括号是正则元字符：[NEXUS-GUI-PROOF] / [NEGATIVE-GATE] 等必须 -F，
#      否则 ERE 会当字符类误匹配（单字符假阳性）。
#   3. 本文件行格式严格限定为 LIT_<NAME>='<value>'（单引号、行尾可附 # 注释）；
#      值内单引号按 bash 标准惯用法 '"'"' 内嵌（R8-9 起允许，python 侧
#      gate_literals._parse_sh 解析还原为 '）——保持 bash/python 双侧单一来源；
#      修改值请同步核对契约清单（初版 progress/archive_v96/round_2_agent_11.md；
#      R3-1 扩 35；R3-14 真实客户端断言链扩 43：progress/round_3_agent_14.md；
#      R8-9 RCON/dispatch 契约扩 49：progress/round_8_agent_9.md）。
#   4. 特征串必须与 src/ 实际输出逐字一致（勿凭记忆改）；各值旁注有 src 锚点。
#   5. R3-14 双向锚点：gate_literals.py ANCHORS 登记了真实客户端断言链各字面量的
#      产出方（打印该串的 Java/脚本）与断言方（grep -qF / assertIn 消费）文件，
#      --check 要求两侧逐字命中——改值或改消费方任一侧而不同步即 FAIL。

# ---------- V9.6 核心正向契约（R1-4 定锚的最小集） ----------
# GUI 注入行为级证据（TitleScreenHook.GUI_PROOF_PREFIX，src/nexus/gui/TitleScreenHook.java:37）
LIT_GUI_PROOF='[NEXUS-GUI-PROOF]' # 方括号=正则元字符，必须 grep -F
# Mixin 真实织入证据（日志前缀 "[NEXUS] Mixin applied to <类名>"，src/nexus/mixin/MixinSupport.java:404）
LIT_MIXIN_APPLIED='Mixin applied to' # 大小写敏感，断言固定子串
# GUI 槽位客户端环境证据（--verify-gui 运行输出；SA-1.2 REQUESTS 落地项）
LIT_ENV_CLIENT='Env=CLIENT'
# F3 GUI 桩宿主 TitleScreen 注入成功行（TitleScreenHook.java:34 的固定子串）
LIT_F3_GUI_INJECTED='F3 GUI: TitleScreen init() injected successfully'
# 宿主版本行前缀（"BASE-VERSION: <版本> (from <通道>)"，NexusKernel.java:896；
# 断言语义=提取后与宿主版本精确相等，禁止 4.5.13 之类库版本蒙混）
LIT_BASE_VERSION_PREFIX='BASE-VERSION: ' # 注意保留尾随空格
# 负面门禁摘要行族（master_v8 / acceptance_v8 / dual_end_judge 同构）
LIT_NEGATIVE_GATE='NEGATIVE-GATE'
LIT_NEGATIVE_GATE_LINE_PREFIX='NEGATIVE-GATE: ' # 注意保留尾随空格
LIT_NEGATIVE_GATE_OK='NEGATIVE-GATE: OK'
LIT_NEGATIVE_GATE_TRIPPED_PREFIX='NEGATIVE-GATE: TRIPPED'
# master_v8 neg_trip 的 FATAL 行标记（aggregate_v8 计 negativeGateEvents 用）
LIT_NEGATIVE_GATE_FATAL='[NEGATIVE-GATE]' # 方括号=正则元字符，必须 grep -F

# ---------- V9.6 核心负面契约（零容忍：出现即 FAILED） ----------
LIT_VERIFY_ERROR='VerifyError' # JVM 验证器失败（客户端/GUI/net 槽位输出零容忍）
LIT_APPLICATION_ERROR='APPLICATION_ERROR' # 客户端 harness 崩溃标记

# ---------- acceptance_v8.sh（服务端阻塞式验收）特征串 ----------
# vanilla 服务端就绪行（"Done (12.345s)! For help..."）
LIT_SERVER_DONE='Done (' # 注意保留尾随 '('
# 侧别确认行（SideDetector.java:249，label=server-dedicated）
LIT_SIDE_DETECTION='SIDE-DETECTION-CONFIRMED: env=server-dedicated'
# 启动参数通道证据（SideDetector.java:188 固定子串；"." 必须 -F 才是字面点）
LIT_LAUNCH_ARG_EVIDENCE='launch-arg evidence in sun.java.command'
# 版本检测双通道证据（NexusKernel.java:103 "… baseGameVersion=<ver> …"）
LIT_BASE_GAME_VERSION_PREFIX='baseGameVersion='
# 反向断言：standalone 出现即 FAIL（SideDetector.java:217 "SIDE-DETECTION: env=standalone …"）
LIT_ENV_STANDALONE='env=standalone'
# F11/F12 启动证据（NexusKernel.java:84 / OpenGLRendererBridge.java:58）
LIT_F11_TRANSPILER='F11-TRANSPILER'
LIT_F12_OPENGL_BRIDGE='F12-OPENGL-BRIDGE'
# F12 GL 矩阵/列表族自检证据行（acceptanceLine() + main 自检双处打印，
# OpenGLRendererBridge.java:112/261；R3-1 acceptance_v8.sh F12 段断言目标）
LIT_F12_GL_MATRIX='[F12-GL-MATRIX]' # 方括号=正则元字符，必须 grep -F
# 存在性 Mixin 安装证据（MixinSupport.java:183）
LIT_PRESENCE_MIXINS='presence mixins INSTALLED'
# BASE-VERSION 逐条证据行（NexusKernel.java:900）
LIT_BASE_VERSION_EVIDENCE='BASE-VERSION-EVIDENCE'
# F10 网关端到端探针成功行（logs/f10_e2e.out，aggregate_v8 聚合断言）
LIT_SPOOF_NAME_OK='SPOOF-NAME True'

# ---------- verify_round.py（三源交叉判定）特征串 ----------
# RCON 会话回显前缀（scripts/rcon_client.py:62 ">>> <cmd>"）
LIT_RCON_ECHO_PREFIX='>>> ' # 注意保留尾随空格
# vanilla RCON 未知命令文案（多行响应里的真实文案）
LIT_RCON_UNKNOWN_INCOMPLETE='Unknown or incomplete'
# 旧版未知命令文案（防御性保留判定）
LIT_RCON_UNKNOWN_COMMAND='Unknown command'
# per-mod 成功装载日志前缀（NexusKernel.java:421/464 "Loaded successfully: <file>"）
LIT_LOADED_SUCCESSFULLY_PREFIX='Loaded successfully: ' # 注意保留尾随空格

# ---------- R8-9（SA-8.9）RCON/dispatch 契约（SA-6.14 REQUEST #1 / SA-7.14 REQUEST #2 落地） ----------
# RCON 会话汇总行前缀（rcon_client.py:136/171 末行 "RCON-SUMMARY sent=N received=M"；
# verify_round.py:259 RCON_SUMMARY_RE / dual_end_judge.py:178 RCON_SUMMARY_LINE 消费）
LIT_RCON_SUMMARY_PREFIX='RCON-SUMMARY sent='
# 逐命令失败诊断行前缀（rcon_client.py:167 "!!! NO RESPONSE: %r" / :157 "!!! SEND FAILED: %r"；
# verify_round.py:260/261 失败标记 / dual_end_judge.py:179 RCON_NO_RESPONSE 正则消费）
LIT_RCON_NO_RESPONSE_MARK='!!! NO RESPONSE: ' # 注意保留尾随空格
LIT_RCON_SEND_FAILED_MARK='!!! SEND FAILED: ' # 注意保留尾随空格
# 内核命令分发行前缀（BukkitKernel.java:1122 "BukkitKernel dispatch: '<label>' -> <Plugin>
# .onCommand = <result>"；verify_round.py:249 RCON_DISPATCH_PREFIX 断言 label 引号内精确匹配）。
# 值尾随单引号 = label 左引号，按 bash 惯用法 '"'"' 内嵌（python 侧解析还原为 '）。
LIT_RCON_DISPATCH_PREFIX='BukkitKernel dispatch: '"'"''
# dispatch 行结果段（BukkitKernel.java:1123 ".onCommand = " + 运行时布尔拼接）：
# 基础前缀供产出方锚定（整串源码不可逐字含），=true 整串为旁证判定目标
# （verify_round.py:250 RCON_DISPATCH_TRUE_RE / _dispatch_evidence）。
LIT_RCON_DISPATCH_RESULT_PREFIX='.onCommand = ' # 注意保留尾随空格
LIT_RCON_DISPATCH_TRUE='.onCommand = true'

# ---------- master_test_runner_v8.sh / dual_end_judge.py 特征串（R3-1 接入） ----------
# 探测完成汇总行（NexusKernel.java:524 "NEXUS-ROUND-SUMMARY: total=…"）
LIT_ROUND_SUMMARY='NEXUS-ROUND-SUMMARY'
# F8 网络探针证据行前缀（HeadlessClient.java:229/230/239/244）
LIT_NET_STATUS_JSON='STATUS_JSON='
LIT_NET_EVIDENCE='NET_EVIDENCE' # 仅展示面 grep（无 -q 断言）
LIT_NET_LOGIN_EVIDENCE='LOGIN_EVIDENCE='
LIT_NET_NEXUS_HANDSHAKE='NEXUS_HANDSHAKE='
# 客户端 harness 判定/环境行（ClientHarness.java:109/74）
LIT_CLIENT_VERDICT_PREFIX='CLIENT-HARNESS verdict='
LIT_CLIENT_ENV_LINE='CLIENT-HARNESS env=client'
# 客户端侧别确认行（SideDetector.java:249 "SIDE-DETECTION-CONFIRMED: env=client …"）
LIT_SIDE_DETECTION_CLIENT='SIDE-DETECTION-CONFIRMED: env=client'

# ---------- R9-14（SA-9.11）no-done 分级记账侧 ----------
# R8-11 宿主资源看门狗结果行前缀（NexusKernel.java:844/897 [RESULT] 通道；
# DIAG-THREAD/DIAG-FRAME 均含 DIAG 前缀子串）。master no-done 段与
# verify_round.py 分级消费：NEXUS-RESOURCE-* 行在场 + 宿主 JVM 提前死亡
# （kill -0 失败）→ HOST_OOM_KILL_ABORT；满 600s 进程仍活 → HOST_HANG_ABORT
# （真卡死）。R8-11 定案：R04 形态 = oom-killer SIGKILL 宿主 JVM。
LIT_RESOURCE_WARN='NEXUS-RESOURCE-WARN'
LIT_RESOURCE_DIAG='NEXUS-RESOURCE-DIAG'

# ---------- V9.7 真实客户端断言链（R3-14 SA-3.14 接入；Round 2 新增字面量） ----------
# 真实客户端 GUI 判定行前缀（real_client_gui_test.sh:49/178 行首 "REAL-CLIENT-GUI: <判定> ..."；
# dual_end_test_runner.sh:785 以 grep -q '^REAL-CLIENT-GUI:' 判定子脚本是否产出终态行）
LIT_REAL_CLIENT_GUI_LINE_PREFIX='REAL-CLIENT-GUI:'
# 真实客户端 GUI 通过终态行（real_client_gui_test.sh:178 "REAL-CLIENT-GUI: PASS (proof+screenshot+
# mixin-applied-to-fof, no crash)"；dual_end_judge.py:554 同前缀复验行；test_dual_judge.py:289 assertIn）
LIT_REAL_CLIENT_GUI_PASS='REAL-CLIENT-GUI: PASS'
# 真实客户端 GUI 失败终态行（real_client_gui_test.sh:49 fail() "REAL-CLIENT-GUI: FAIL (<原因>)"；
# dual_end_test_runner.sh:787 合成行；dual_end_judge.py:559；test_dual_judge.py:296 assertIn）
LIT_REAL_CLIENT_GUI_FAIL='REAL-CLIENT-GUI: FAIL'
# 版本化 TitleScreen 处理器运行时旁证行（SA-1.2；MixinTitleScreen_V1_16_5/V1_18_2/V1_20_4/
# V1_21_1/V24W06A.java:29 "[NEXUS-TITLE-MIXIN] <类名> init TAIL reached (mixin=...)"；
# 当前无脚本硬断言——V9.7 主路径为 mojmap mixin + IRemapper，版本化处理器被门控 skip）
LIT_NEXUS_TITLE_MIXIN='[NEXUS-TITLE-MIXIN]' # 方括号=正则元字符，必须 grep -F
# 混淆 TitleScreen(fof) 织入证据整串 = LIT_MIXIN_APPLIED 的 fof 特化（MixinSupport.java:600
# "[NEXUS] Mixin applied to " + 运行时类名 fof；real_client_gui_test.sh:155/175 grep -c 断言 ≥1；
# code_review.sh [8/8] G2 静态核验）
LIT_MIXIN_APPLIED_FOF='Mixin applied to fof'
# 版本化 refmap 选中证据行（TitleScreenConfigPlugin.java:54 "TitleScreenConfigPlugin: versioned refmap
# for <版本> -> <refmap> (init()V -> <混淆名> ()V)"；docs/real_client_gui_proof.md §8.6 人工证据面，
# 当前无脚本硬断言）
LIT_VERSIONED_REFMAP='versioned refmap'

# ---------- 组合列表（数组；与 gate_literals.py 的同名元组保持一致） ----------
# GUI 槽位 4 标记（master_test_runner_v8.sh / dual_end_judge.py 断言顺序同构）
GUI_PROOF_MARKERS=("$LIT_ENV_CLIENT" "$LIT_F3_GUI_INJECTED" "$LIT_GUI_PROOF" "$LIT_MIXIN_APPLIED")
# 负面门禁标记（任一出现即零容忍 FAILED）
NEGATIVE_MARKERS=("$LIT_VERIFY_ERROR" "$LIT_APPLICATION_ERROR")
# 真实客户端 GUI 终态判定行族（互斥：同现即矛盾；均以 LIT_REAL_CLIENT_GUI_LINE_PREFIX 为行首）
REAL_CLIENT_GUI_VERDICTS=("$LIT_REAL_CLIENT_GUI_PASS" "$LIT_REAL_CLIENT_GUI_FAIL")

# ---------- 直接执行自检委托（source 场景不触发；见文件头） ----------
if [[ "${BASH_SOURCE[0]}" == "$0" && "${1:-}" == "--check" ]]; then
  python3 "$(cd "$(dirname "$0")" && pwd)/gate_literals.py" --check
  exit $?
fi
