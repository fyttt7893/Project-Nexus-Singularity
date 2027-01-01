# Round 2 Agent SA-2.11 (Task R2-11): 验收脚本特征日志字面量契约统一

STATUS: DONE

## 目标（R1-4 REQUESTS 落地）
scripts/ 下 verify_round*.py / acceptance_v8.sh / aggregate_v8.py / extract_verify*.py 的旧形态 grep
（`-q` 不带 `-F`、`-qE` 交替、`-o` 正则提取）统一为固定字符串字面量契约；单一来源
`scripts/gate_literals.sh`（bash 可 source）+ `scripts/gate_literals.py`（python 解析同一文件，
非独立拷贝）。禁改文件（dual_end_test_runner.sh / code_review.sh / modpack_test_runner.sh /
master_test_runner_v8.sh / dual_end_judge.py）未触碰。

## 改动清单（全部 bash -n / py_compile / 干跑通过，未启动任何游戏）
1. **新建 scripts/gate_literals.sh**：26 个 `LIT_NAME='value'` 纯赋值 + GUI_PROOF_MARKERS /
   NEGATIVE_MARKERS 数组；每个值注有 src/ 输出锚点行号；行格式严格（单引号、行尾可附 # 注释）
   供 python 侧解析。
2. **新建 scripts/gate_literals.py**：import 时解析 gate_literals.sh（单一来源，无第二份拷贝）；
   暴露 26 个常量 + GUI_PROOF_MARKERS/NEGATIVE_MARKERS 元组 + contains_any/first_hit/
   missing_markers 助手（固定字符串语义）；`--check` 自检（最小契约集、非空、组合一致性）；
   默认 dump。
3. **scripts/acceptance_v8.sh**：头部 source 契约；`check()` 改 `grep -qF`；BASE-VERSION 提取改
   `grep -hF -m1` 前缀 + 参数展开字面剥离（替换 `grep -o 'BASE-VERSION: [^ ]*'` 正则形态）；
   负面门禁 `grep -qE "VerifyError|APPLICATION_ERROR"` 改 NEGATIVE_MARKERS 逐字面量 `grep -qF`
   循环（命中串指名道姓）；摘要行由契约字面量拼出（与 R1-4 原文逐字一致，已断言比对）。
4. **scripts/verify_round.py**：RCON/装载 4 个字面量（`>>> `/Unknown or incomplete/Unknown
   command/Loaded successfully 前缀）改从 gate_literals import；行为零变化（A/B 见下）。
5. **scripts/aggregate_v8.py**：acceptance 维度 4 字面量 + NEGATIVE-GATE 行族改契约常量；
   `re.search(r"NEGATIVE-GATE: (OK|TRIPPED...)")` 改 `re.escape(NEGATIVE_GATE_LINE_PREFIX)`
   拼接（仅状态 token 保留正则交替）；`[NEGATIVE-GATE]` 事件计数走 NEGATIVE_GATE_FATAL。
   baseGameVersion=1.21.1 拆为 BASE_GAME_VERSION_PREFIX + DEFAULT_V8_HOST。
6. **scripts/extract_verify_constraints.py**：RE_VE_FORM 改 `re.escape(VERIFY_ERROR)` 拼接；
   FAMILY_MAP 键 / extract_pairs 前置检查 / verify_in_chain / 兜底 form 全部走契约常量；
   约束对提取正则（Type 'W' ... assignable 等）属数据解析面、非门禁字面量，保持原样。

## 契约清单（文件 → 字面量 → 用途）
单一来源：scripts/gate_literals.sh（bash 消费方 source；python 消费方经 gate_literals.py）
### V9.6 核心正向（R1-4 定锚最小集）
| 字面量 | 变量 | 用途 |
|---|---|---|
| `[NEXUS-GUI-PROOF]` | LIT_GUI_PROOF | GUI 注入行为级证据（TitleScreenHook.java:37；方括号必须 -F） |
| `Mixin applied to` | LIT_MIXIN_APPLIED | Mixin 真实织入证据（MixinSupport.java:404 `[NEXUS] Mixin applied to <类>`） |
| `Env=CLIENT` | LIT_ENV_CLIENT | GUI 槽位客户端环境证据 |
| `F3 GUI: TitleScreen init() injected successfully` | LIT_F3_GUI_INJECTED | GUI 4 标记之一（TitleScreenHook.java:34） |
| `BASE-VERSION: `（尾随空格） | LIT_BASE_VERSION_PREFIX | 宿主版本行前缀（NexusKernel.java:896；提取后须与宿主精确相等） |
| `NEGATIVE-GATE` / `NEGATIVE-GATE: ` / `NEGATIVE-GATE: OK` / `NEGATIVE-GATE: TRIPPED` / `[NEGATIVE-GATE]` | LIT_NEGATIVE_GATE 族 | 摘要行族 + FATAL 事件标记（aggregate 计 negativeGateEvents） |
### V9.6 核心负面（零容忍）
| 字面量 | 变量 | 用途 |
|---|---|---|
| `VerifyError` | LIT_VERIFY_ERROR | 槽位输出出现即 FAILED/exit（also：extract 的家族分类键、RE_VE_FORM 字面量） |
| `APPLICATION_ERROR` | LIT_APPLICATION_ERROR | 同上 |
### acceptance_v8.sh 消费（+ 核心负面/NEG 行族）
| 字面量 | 用途 |
|---|---|
| `Done (` | vanilla 服务端就绪探测（grep -qF） |
| `SIDE-DETECTION-CONFIRMED: env=server-dedicated` | F7 侧别正向断言 |
| `launch-arg evidence in sun.java.command` | F7 启动参数通道（"." 必须 -F 才是字面点） |
| `baseGameVersion=` | F7 双通道版本证据前缀（+宿主版本拼串） |
| `env=standalone` | 反向断言（出现即 FAIL） |
| `F11-TRANSPILER` / `F12-OPENGL-BRIDGE` / `presence mixins INSTALLED` | 启动证据正向断言 |
| `BASE-VERSION-EVIDENCE` | mismatch 时诊断行打印（grep -hF） |
### aggregate_v8.py 消费
SIDE_DETECTION / BASE_GAME_VERSION_PREFIX(+DEFAULT_V8_HOST=1.21.1) / ENV_STANDALONE（反向）/
SPOOF_NAME_OK（`SPOOF-NAME True`）/ NEGATIVE_GATE_LINE_PREFIX（re.escape）/ NEGATIVE_GATE_FATAL
### verify_round.py 消费
`>>> `（RCON 回显前缀）/ `Unknown or incomplete` / `Unknown command`（未知命令文案，反向）/
`Loaded successfully: `（日志回退判定前缀）
### extract_verify_constraints.py 消费
VERIFY_ERROR（见负面表）

## 验证证据（全部离线，无游戏启动）
- `bash -n`：acceptance_v8.sh / gate_literals.sh 通过；`py_compile`：gate_literals.py /
  verify_round.py / aggregate_v8.py / extract_verify_constraints.py 全过。
- `gate_literals.py --check`：OK（26 literals，GUI_PROOF_MARKERS=4，NEGATIVE_MARKERS=2）；
  source 侧 `set -uo pipefail` 下全变量非空、数组正确、尾随空格保留。
- verify_round A/B（/tmp 合成 manifest+日志+报告，原版 vs 新版）：stdout/summary.txt/summary.csv
  逐字节一致。
- aggregate A/B（冻结快照 + 注入 `NEGATIVE-GATE: OK`/`TRIPPED` + `FATAL [NEGATIVE-GATE]` 行）：
  控制台与 master_v8_summary.json 逐字节一致（TRIPPED 与 OK 两路径）。
- extract A/B（合成双端 VerifyError/NCNFE 报告）：TSV/family_counts 一致，JSON 仅时间戳/沙箱
  路径差；`--help` 正常。
- acceptance [4]+[4b] 离线段提取冒烟（sed 从真实脚本抽段，零手抄）：all-pass→A=10/B=0；
  VerifyError→NEG_TRIPPED=1 且指名命中串；BASE-VERSION 4.5.13→精确断言拒绝并打印证据行；
  crash-reports 非空→NEG_TRIPPED=1；`sun/javaXcommand` 诱饵→旧 `grep -q`（点当通配）本会
  假通过、新 `-qF` 正确 FAIL；`grep -q '[NEXUS-GUI-PROOF]'` 旧形态实测 "Invalid range end"
  （静默失效），`-qF` 正确匹配真实特征行、拒绝诱饵行。

## REQUESTS
1. **master_test_runner_v8.sh / dual_end_judge.py 的属主**：两文件 GUI_PROOF_MARKERS /
   NEG_PATTERNS 仍内联（R1-4 已是 -qF/`in` 固定字符串语义，仅未接共享契约）。建议下轮改为
   `source scripts/gate_literals.sh` / `import gate_literals`，消除最后一份拷贝（本任务禁改，未动）。
2. **主代理**：验证期间 results/ 正被并行测试周期重写（summary.csv 一度截断至 round_1、
   master_v8.log 删除后重建）；aggregate 回归已改用冻结快照 A/B 证明零变化，仓库内
   master_v8_summary.json 为周期中再生成产物，下轮 aggregate 会自然刷新，无需干预。
3. **契约维护纪律**：改 gate_literals.sh 值前须核对 src/ 输出锚点（每值注有行号）；改后跑
   `python3 scripts/gate_literals.py --check`；python 消费方一律 `in`/re.escape，bash 消费方一律
   grep -qF（新增断言不得再写裸 grep -q / -qE）。
