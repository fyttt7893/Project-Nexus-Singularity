# Round 7 · SA-7.14 — verify_round 否定文案通用化 + RCON-SUMMARY 消费（SA-6.12 REQUEST #2 落地）

- 代理：SA-7.14（Round 7）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（openjdk 21.0.13.1；本任务纯 Python，未起 JVM）
- 拥有文件（仅改这些）：`scripts/verify_round.py` + 本进度文件
- 约束遵守：**未改 src、零 git 操作、未启动游戏**；对 results/ 仅 `--dir` 只读复跑（`results/round_16/summary.txt` mtime 仍为归档时点 01-02 08:24，`--dir` 模式不写 summary.txt/summary.csv）

## STATUS

**DONE** — ① (a) 类 RCON 否定判定由「英文 vanilla 文案白名单」升级为 **字面量 → 结构化正则族 → 结构化正例 → 未知文案默认拒绝（UNCLASSIFIED）** 四层，多语言/变体否定文案不再假阳性 FUNCTIONAL；② 消费 rcon_client 的 `RCON-SUMMARY` 行与逐命令失败标记：`received<sent` 时该轮 RCON 证据标记 incomplete（summary 增 `RCON-SESSION incomplete` 信息行），探针失败命令 code=`INCOMPLETE` 与未探针 `NONE` 区分，**FUNCTIONAL 判定不因缺响应降级**（dispatch 旁证对 INCOMPLETE 照常启用）。
`--selftest` **35/35 全绿**（原 22 + 新增 13，覆盖任务要求的 6 项）；归档只读复跑 round_1..16 + dual_end/1.21.1：FUNCTIONAL/LOADED/FAILED 与 BEHAVIOR-EVIDENCE **逐轮零变化**（全部归档 `rcon=0`，无槽位依赖 RCON OK）。`gate_literals.sh --check` OK。

### 判定语义（R7-14）

**(a) 类响应体分类 `_rcon_code(text, plugin_id)` → 单 token：`OK / UNCLASSIFIED / EMPTY / UNKNOWN / DENIED / SYNTAX / ERROR`**

| 层 | 内容 | 命中结果 |
|---|---|---|
| ① 字面量 `RCON_NEGATIVE_BODIES`（保留） | 契约两条 Unknown 族 + `(empty response)` 占位 + vanilla 英文权限/语法/异常文案 | UNKNOWN / EMPTY / DENIED / SYNTAX / ERROR |
| ② 正则族 `RCON_NEGATIVE_RES`（新增，大小写不敏感） | **UNKNOWN**：unknown/incomplete/unbekannt/desconocid/未知… 与 command/befehl/comando/команд/命令… 40 字符窗口相邻（双向语序）+ "Command not found"；**DENIED**：do not/no/without/lack/keine/pas/没有… 邻接 permission/Berechtigung/permiso/权限…，"permission denied/insufficient" 族，"not allowed/permitted" 族；**SYNTAX**：Brigadier `<--[HERE]` 结构标记（**不随服务端 locale 变化，跨语言主锚点**）+ Incorrect/Unexpected/Unknown argument 族（多语言、双向语序）+ could not parse + syntax error；**ERROR**：internal/unexpected error、error whilst executing、Caused by:、Java 栈帧、`…Exception` | 对应 code |
| ③ 结构化正例 `_rcon_positive` | 响应体含**插件自身 id**（SCAN 行 `id=`，插件自证身份）；行首/空白后 `[Plugin]` 控制台前缀（nexus-verify 实证形态）；版本串（`X version 1.2.3` / `v5.5.95`） | **OK** |
| ④ 默认 | 以上皆未命中 | **UNCLASSIFIED**——不计 FUNCTIONAL（保守） |

要点：正则族只提升 code 列的诊断精度；**默认拒绝才是防多语言否定文案假阳性的安全网**（漏网文案最多造成假阴性 LOADED，不再假阳性 FUNCTIONAL）。UNCLASSIFIED 与显式否定文案一样否决 dispatch 旁证（响应面有内容即不走旁证）。

**RCON-SUMMARY 消费**

| 信号 | 来源 | 处理 |
|---|---|---|
| `RCON-SUMMARY sent=N received=M` | rcon_client.py:171（rcon.log 末行，已拼入 log_all；取最后一处匹配） | `received<sent` 或 `sent==0`（连接/认证失败）→ 该轮 `incomplete=True`，`_evidence_lines` 输出 `RCON-SESSION incomplete: sent=N received=M — …`（行首非数字/非 FUNCTIONAL，不命中 chaos_monitor RE_SLOT/RE_TALLY）；完整会话与无汇总行的旧归档均静默（输出逐字节稳定） |
| `!!! NO RESPONSE: '<cmd>'` / `!!! SEND FAILED: '<cmd>'` | rcon_client.py:157/167（`%r` 单引号） | `_rcon_cmd_code` 对无回显命令返回 **`INCOMPLETE`**（探针失败：已发无响应）而非 None；无标记仍为 None → 行 code 列 `NONE`（未探针） |
| dispatch 旁证 | `DISPATCH_TRIGGER_CODES = ("EMPTY","NONE","INCOMPLETE")` | INCOMPLETE 命令的内核 `BukkitKernel dispatch: '<cmd>' -> X.onCommand = true` 在场 → **FUNCTIONAL[EVIDENCE:dispatch]**（探针失败 ≠ 插件行为失败）；无 dispatch 行 → LOADED[NO-BEHAVIOR]（非 FAILED）；已收到的 OK 响应照常入账（不因会话不完整整体作废） |

顺带修正 R6-14 一处潜在失配：旧 `_rcon_cmd_code` 对回显缺失返回 `None`（Python 对象），而 `DISPATCH_TRIGGER_CODES` 含 `"NONE"`（字符串），`None not in 触发码` → 回显缺失命令从未真正启用 dispatch 旁证（文档语义与实现不符）。现 None/INCOMPLETE 均按「响应面无信息」启用；归档复核零变化（未探针命令无 dispatch 行）。

## CHANGES（`scripts/verify_round.py`，978 → 1255 行）

1. 模块 docstring：新增 R7-14 段（三层判定 / 正例 / RCON-SUMMARY 消费 / R6-14 失配修正）；`--selftest` 说明更新为 9 组。
2. 常量区（R4-9 LOCAL 字面量段之后）新增：`_UNK_ADJ/_UNK_NOUN/_PERM_NOUN/_DENY_WORD_EN/_SYN_ADJ/_SYN_NOUN` 词族、`RCON_NEGATIVE_RES`（17 条编译正则）、`RCON_POSITIVE_RES`（3 条）、`RCON_SUMMARY_RE`、`RCON_SEND_FAILED_MARK`、`RCON_NO_RESPONSE_MARK`；`DISPATCH_TRIGGER_CODES` 增 `"INCOMPLETE"`。`RCON_NEGATIVE_BODIES` 与 gate_literals 契约导入不变。
3. 新函数：`_rcon_positive(text, plugin_id)`、`_rcon_session(log_all)`、`_rcon_cmd_failed(log_all, cmd)`。
4. `_rcon_code(text, plugin_id=None)`：三层 + 默认 UNCLASSIFIED（原「非否定即 OK」）。
5. `_rcon_cmd_code(log_all, cmd, plugin_id=None)`：回显缺失时按失败标记返回 INCOMPLETE / None。
6. `_rcon_evidence` / `_dispatch_evidence` 增 `plugin_id` 参数穿透（供插件自身 id 正例）；`_dispatch_evidence` 的触发判定改为 `code is not None and code not in DISPATCH_TRIGGER_CODES → skip`（None 视为无信息）。
7. `_behavior_evidence` / `judge()`：每槽先取 `pid = _plugin_id(fname, log_all)` 并下传（`_data_evidence` 复用同一 pid）；`counters["rcon_session"] = _rcon_session(log_all)`。
8. `_evidence_lines`：incomplete 会话输出 `RCON-SESSION incomplete: …` 信息行。
9. `--selftest` 新增 t8（7 槽：de DENIED / es UNKNOWN / es+`<--[HERE]` SYNTAX / Exception ERROR / 未知文案 UNCLASSIFIED / `[Plugin]` 前缀 OK / 插件 id+版本串 OK + rcon=2 计数行）与 t9（INCOMPLETE+dispatch=true → FUNCTIONAL[dispatch]；INCOMPLETE 无 dispatch → LOADED:INCOMPLETE；未探针 → LOADED:NONE；`RCON-SESSION incomplete: sent=4 received=1` 行）与 t9b（完整会话 FUNCTIONAL[rcon] 且无 RCON-SESSION 行）。新用例 rcon.log 以 utf-8 写入（含非 ASCII 文案），`LC_ALL=C` 下亦全绿。

未改：轮目录模式（`verify_round.py <n>`）输出契约、`RE_TALLY` 行、`RE_SLOT` 7 token 布局（新 code 均为无空格单 token，chaos_monitor 以 `\S+` 透传）、summary.csv 列、退出码语义、(b)/(c) 判定、R7-8/R9-1/R9-14 分级。

## TEST

```
$ python3 -m py_compile scripts/verify_round.py && echo OK
OK

$ python3 scripts/verify_round.py --selftest | rg '^FAIL|t8|t9|SELFTEST'        # 13 新例全 PASS，0 FAIL
PASS  t8 fake-s.jar rcon=DENIED (de permission) -> LOADED (not FUNCTIONAL)  | 1  fake-s.jar ... FUNCTIONAL_VERIFIED[NO-BEHAVIOR] s:DENIED LOADED
PASS  t8 fake-t.jar rcon=UNKNOWN (es unknown command) -> LOADED (not FUNCTIONAL)  | ... t:UNKNOWN LOADED
PASS  t8 fake-u.jar rcon=SYNTAX (es message + Brigadier <--[HERE] marker) -> LOADED (not FUNCTIONAL)  | ... u:SYNTAX LOADED
PASS  t8 fake-v.jar rcon=ERROR (executor exception class) -> LOADED (not FUNCTIONAL)  | ... v:ERROR LOADED
PASS  t8 fake-w.jar rcon=UNCLASSIFIED (unclassified text, default-deny) -> LOADED (not FUNCTIONAL)  | ... w:UNCLASSIFIED LOADED
PASS  t8 fake-y.jar structured positive ('[Plugin]' console prefix) -> FUNCTIONAL[rcon]  | ... [EVIDENCE:rcon] y:OK FUNCTIONAL
PASS  t8 fake-z.jar structured positive (plugin-id echo + version string) -> FUNCTIONAL[rcon]  | ... [EVIDENCE:rcon] z:OK FUNCTIONAL
PASS  t8 BEHAVIOR-EVIDENCE rcon=2 counter line  | BEHAVIOR-EVIDENCE rcon=2 / dispatch=0 / event=0 / data=0 (...)
PASS  t9 probe-failed cmd (INCOMPLETE) + dispatch=true -> FUNCTIONAL[dispatch] (not downgraded)  | 1  fake-ab.jar ... [EVIDENCE:dispatch] ab:INCOMPLETE FUNCTIONAL
PASS  t9 probe-failed cmd (INCOMPLETE) w/o dispatch -> LOADED, code=INCOMPLETE (not NONE)  | 2  fake-ac.jar ... ac:INCOMPLETE LOADED
PASS  t9 not-probed cmd (no echo, no marker) -> LOADED, code=NONE (distinguished from INCOMPLETE)  | 3  fake-ad.jar ... ad:NONE LOADED
PASS  t9 RCON-SESSION incomplete annotation (sent=4 received=1)  | RCON-SESSION incomplete: sent=4 received=1 — 会话不完整（R7-14）：…
PASS  t9b complete session (sent=1 received=1) -> FUNCTIONAL[rcon], no RCON-SESSION annotation  | 1  fake-ae.jar ... [EVIDENCE:rcon] ae:OK FUNCTIONAL
SELFTEST PASS: 35 checks, 0 failed (R4-9 fake-FUNCTIONAL rejection + R6-14 dispatch side-channel + R7-14 negative-text generalization / RCON-SUMMARY consumption)

$ LC_ALL=C LANG=C python3 scripts/verify_round.py --selftest | tail -1                      # C locale 亦全绿
SELFTEST PASS: 35 checks, 0 failed (…)

$ bash scripts/gate_literals.sh --check
gate_literals CHECK: OK (43 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=6)

# 分类器抽检（python3 -c 直接调用 _rcon_code）：vanilla en/de/es/fr/zh 权限拒绝 → DENIED；
# en/de/es/fr/ru/zh 未知命令 → UNKNOWN；"Argumento incorrecto para el comando" → SYNTAX；
# "<--[HERE]" 任意语言 → SYNTAX；"Permission denied" / "You lack the required permissions" → DENIED；
# "java.lang.IllegalStateException" / "Caused by:" / "at net.minecraft.…(" → ERROR；
# "[NexusVerify] host=…" / "Chunky version 1.3.146" / "LuckPerms v5.5.95" → OK；
# "hello world 123" / "There are 0 of a max of 5 players online:" / "Usage: /chunky <radius>" → UNCLASSIFIED。

# 归档只读回归（改前/改后逐轮对照）：round_1..16 + dual_end/1.21.1 的 FUNCTIONAL/LOADED/FAILED、
# ABSENT/HOST_HANG/LIBRARY、BEHAVIOR-EVIDENCE（rcon=0 / dispatch=1|4 / event=1 / data=0|2）、
# DOWNGRADED 全部同值；round_16 逐槽 code 列不变（chunky:DENIED / luckperms:EMPTY[dispatch] /
# serverredirect:DENIED / co:NONE / slimefun:NONE）；无 RCON-SESSION 行（旧客户端无汇总行）。
#   results/dual_end/work/1.21.1: FUNCTIONAL 2 / LOADED 6 / FAILED 6 / TOTAL 14（同改前）
#   results/round_16:               FUNCTIONAL 5 / LOADED 54 / FAILED 12 / TOTAL 71（同改前）

# 真实数据端到端（round_16 临时副本追加 "!!! NO RESPONSE: 'lp info'" + "RCON-SUMMARY sent=9 received=8"）：
#   39  LuckPerms-Bukkit-5.5.95.jar … FUNCTIONAL_VERIFIED[EVIDENCE:dispatch] luckperms:EMPTY FUNCTIONAL   # 不因会话不完整降级
#   FUNCTIONAL 5 / LOADED 54 / FAILED 12 / TOTAL 71
#   RCON-SESSION incomplete: sent=9 received=8 — 会话不完整（R7-14）：…
```

注：`results/` 下尚无任何归档含 `RCON-SUMMARY` 行（SA-6.12 客户端尚未在真实轮次产出），RCON-SUMMARY 消费路径目前仅由合成用例覆盖；下一真实轮次（master_test_runner_v8.sh [7/8] 以新客户端 `> rcon.log`）即自然接入。

## REQUESTS

1. **scripts/master_test_runner_v8.sh [7/8]**（非本代理领地，重申 SA-6.12 REQUEST #1）：`head -8 "$RDIR/rcon.log"` 看不到末行 `RCON-SUMMARY`；建议改 `head -8; tail -1`，并在 `received<sent` 时把 `rcon-session-failed sent=N received=M` 写入 failures.txt——verify_round 现已消费该行并输出 `RCON-SESSION incomplete`，runner 侧可见化后两面闭环。
2. **scripts/gate_literals.sh/.py**（非本代理文件）：`RCON_SUMMARY_RE` 的 `RCON-SUMMARY sent=` / `!!! NO RESPONSE: ` / `!!! SEND FAILED: `（产出方 rcon_client.py:171/167/157）与 `BukkitKernel dispatch: '`（SA-6.14 REQUEST #1 已提）建议升格为契约字面量并在 ANCHORS 登记 rcon_client.py 为产出方、verify_round 为断言方，防止客户端输出格式漂移导致 INCOMPLETE 标记静默失效。
3. **正例族边界（设计取舍，供复核）**：`[Plugin]` 前缀正例对「中括号包裹的未知否定文案」（如 `[Foo] something went wrong`）仍会判 OK——否定层未命中时才看正例，此类文案不在任何否定族内。若后续真实轮次出现该形态，应补对应否定族而非收紧正例；更稳的长期方案是 SA-6.14 REQUEST #2（内核 dispatch 行区分 testPermission 与 executor 返回值），届时 (a) 类可完全摆脱对响应文案的依赖。
4. **`Usage: /<cmd> …` 响应**目前落 UNCLASSIFIED（executor 实际已运行并回显用法，理论上是行为证据）；因无法与 vanilla 用法文案区分，按保守口径不计 FUNCTIONAL。若需放行，建议以「响应体含命令名 + 以 `Usage` 开头」做结构化正例并在 selftest 加反例守卫。
