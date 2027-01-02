# Round 6 · SA-6.14 · verify_round kernel-dispatch 旁证（(a) 类 FUNCTIONAL 升级）

- 代理：SA-6.14（Round 6）
- 拥有文件：`scripts/verify_round.py` + 本进度文件
- 约束遵守：**零 git 操作、未改 src、未启动游戏**；对 results/ 仅 `--dir` 只读复跑（已用 mtime/size 快照证明零写入）
- 入档时点：2027-01-02

## STATUS

**DONE** — verify_round (a) 类证据新增 kernel-dispatch 旁证通道；`--selftest` 22/22 全绿（原 16 + 新增 6）；dual_end 1.21.1 只读复跑 FUNCTIONAL **2 → 2（无变化，符合预期）**；round_16 只读复跑 FUNCTIONAL **4 → 5**（LuckPerms `luckperms:EMPTY` LOADED → `FUNCTIONAL_VERIFIED[EVIDENCE:dispatch]`）。

### 旁证语义（R6-14）

动机（SA-5.12）：LuckPerms 经 adventure `Component` 输出，不走 `sendMessage(String)` 桥——RCON 响应面是 `(empty response)` 占位，但内核日志 `BukkitKernel dispatch: 'luckperms' -> LuckPerms.onCommand = true` 证明命令真实到达插件 executor。**响应面没捕获 ≠ 命令未执行**，故 dispatch 行可作为 (a) 类「命令分发」证据的旁证。

判定规则（`_dispatch_evidence`，位于 `_behavior_evidence` 的 RCON 判定之后、(b)/(c) 之前）：

| 条件 | 要求 |
|---|---|
| 启用前提 | 该候选命令的 RCON 响应分类 ∈ {`EMPTY`（空体 / `(empty response)` 占位）, `NONE`（rcon.log 无 `>>> <cmd>` 回显）}——即响应面没有提供任何信息 |
| 分发行 | 日志（nexus-loader.log / latest.log / run.out / rcon.log 拼接的 log_all）有 `BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true`（`src/nexus/bukkit/BukkitKernel.java:921` 行格式） |
| 命令名精确匹配 | 引号内 `re.escape(cmd)` 精确相等：`'co'` 不命中 `'core'`，`'chunky'` 不命中 `'chunky version'`，`'lp'` 不命中 `'luckperms'`（别名未分发即不计） |
| 返回值 | 仅 `= true` 计数；`= false` 不计；异常（executor 抛异常时内核不打印 dispatch 行）= 行缺失，不计 |
| 否决权 | 显式 RCON 文案在场（含否定文案 DENIED/UNKNOWN/SYNTAX/ERROR）即不启用旁证。原因：Bukkit `Command.execute` 在 `testPermission` 失败路径**同样返回 true**（executor 未运行），round_16 实证 `chunky`/`serverredirect` 响应 DENIED 而 dispatch=true——该 true 不是插件 executor 的 true |
| 命中结果 | status=FUNCTIONAL，verdict 附单 token `[EVIDENCE:dispatch]`（RE_SLOT 7 token 契约：无空格）；cmd 列保留真实 RCON 分类（如 `luckperms:EMPTY`），便于看出响应面为空、证据来自 dispatch |
| 计数 | `evid_count["dispatch"]`，信息行 `BEHAVIOR-EVIDENCE rcon=N / dispatch=N / event=N / data=N`（非 RE_TALLY 契约面） |

同口径扩展：`judge()` 中 V9.5 (1) 的 `NEXUS_LOADED and rcon_ok` 门改为 `NEXUS_LOADED and (rcon_ok or dispatch)`——(a) 族语义统一为「命令真实到达 executor」，不拘响应面是否捕获。

## CHANGES（`scripts/verify_round.py`，881 → 978 行）

1. 模块 docstring：新增 R6-14 段（语义 / 严格条件 / DENIED 否决根因）；`--selftest` 说明更新为 7 组 22 例。
2. 常量（R4-9 LOCAL 字面量区）：`RCON_DISPATCH_PREFIX = "BukkitKernel dispatch: '"`、`RCON_DISPATCH_TRUE_RE = r"' -> [^\n]+?\.onCommand = true(?=\s|$)"`、`DISPATCH_TRIGGER_CODES = ("EMPTY", "NONE")`。
3. 重构：`_rcon_evidence` 的单命令体分类抽出为 `_rcon_cmd_code(log_all, cmd)`（回显缺失返回 None；`_rcon_evidence` 返回值/行为逐字节不变），供 dispatch 通道按命令精确判定启用前提。
4. 新增 `_dispatch_evidence(log_all, cmds)` → `'dispatch'` 或 `''`。
5. `_behavior_evidence`：RCON 未通过后插入 dispatch 旁证（返回 `("dispatch", False, rcon_code, None, False)`）。
6. `judge()`：`evid_count` 增 `dispatch` 键；NEXUS_LOADED 门扩为 `rcon_ok or _dispatch_evidence(...)`。
7. `_evidence_lines`：`BEHAVIOR-EVIDENCE` 行增 `dispatch=N`，尾注 `R4-9/R6-14`。
8. `--selftest` 新增 t7 组（nexus-loader.log 真实行格式 + rcon.log）：
   - `t7 dispatch true (rcon EMPTY)` → FUNCTIONAL `[EVIDENCE:dispatch]`、cmd 列 `:EMPTY`
   - `t7 dispatch = false (rcon missing)` → LOADED（不计）
   - `t7 no dispatch line (rcon missing)` → LOADED（不计）
   - `t7 dispatch cmd-name mismatch ('co' vs 'core')` → LOADED（精确匹配）
   - `t7 dispatch true but rcon DENIED` → LOADED（显式否定文案否决旁证；额外守卫用例）
   - `t7 BEHAVIOR-EVIDENCE dispatch=1 counter line`

未改：RCON 否定文案集、(b)/(c) 判定、轮目录模式（`verify_round.py <n>`）输出契约、`RE_TALLY` 行、`RE_SLOT` 7 token 布局、退出码语义。

## RUN

JDK：`/home/z/my-project/tools/jdk21`（openjdk 21.0.13.1；本任务纯 Python，未起 JVM）。Python3。

```
$ python3 -m py_compile scripts/verify_round.py && echo OK
OK

$ python3 scripts/verify_round.py --selftest | tail -8
PASS  t7 dispatch true (rcon EMPTY) -> FUNCTIONAL[dispatch]  | 1  fake-n.jar  bukkit 1.13 FUNCTIONAL_VERIFIED[EVIDENCE:dispatch] n:EMPTY FUNCTIONAL
PASS  t7 dispatch = false (rcon missing) -> LOADED (not FUNCTIONAL)  | 2  fake-o.jar  ... FUNCTIONAL_VERIFIED[NO-BEHAVIOR] o:NONE LOADED
PASS  t7 no dispatch line (rcon missing) -> LOADED (not FUNCTIONAL)  | 3  fake-p.jar  ... FUNCTIONAL_VERIFIED[NO-BEHAVIOR] p:NONE LOADED
PASS  t7 dispatch cmd-name mismatch ('co' vs 'core') -> LOADED (exact match required)  | 4  fake-q.jar  ... co:NONE LOADED
PASS  t7 dispatch true but rcon DENIED -> LOADED (explicit negative body vetoes side-channel)  | 5  fake-r.jar  ... r:DENIED LOADED
PASS  t7 BEHAVIOR-EVIDENCE dispatch=1 counter line  | BEHAVIOR-EVIDENCE rcon=0 / dispatch=1 / event=0 / data=0 (...)
SELFTEST PASS: 22 checks, 0 failed (R4-9 fake-FUNCTIONAL rejection + R6-14 dispatch side-channel)   # 原 16 例全部保持 PASS

$ python3 scripts/verify_round.py --dir results/dual_end/work/1.21.1 | tail -9      # 只读复跑（目标目录）
FUNCTIONAL 2 / LOADED 6 / FAILED 6 / TOTAL 14        # 改前同值：FUNCTIONAL 2 → 2（无变化）
ABSENT 0 / 14 total (0.0%)
HOST_HANG 0 / 14 total (0.0%)
BEHAVIOR-EVIDENCE rcon=0 / dispatch=0 / event=0 / data=2 (FUNCTIONAL 行为级证据分布；R4-9/R6-14)
DOWNGRADED 1 — ...                                                    # CoreProtect co:NONE → LOADED（无 rcon.log、无 dispatch 行）
  DATA-FILE #1 .../server/plugins/Chunky/config.yml (78 bytes, write-probe=yes)
  DATA-FILE #7 .../server/plugins/LuckPerms/luckperms-h2-v2.mv.db (24576 bytes, write-probe=no)
rc=1                                                                    # 既有语义：FAILED>0 → exit 1（改前相同）

$ python3 scripts/verify_round.py --dir results/round_16 | rg 'LuckPerms|^FUNCTIONAL|^BEHAVIOR'   # 真实 dispatch 行在场的归档
39  LuckPerms-Bukkit-5.5.95.jar  bukkit 1.13 FUNCTIONAL_VERIFIED[EVIDENCE:dispatch] luckperms:EMPTY FUNCTIONAL
FUNCTIONAL 5 / LOADED 54 / FAILED 12 / TOTAL 71                        # 改前 FUNCTIONAL 4 / LOADED 55
BEHAVIOR-EVIDENCE rcon=0 / dispatch=1 / event=1 / data=0 (...)
```

A/B（新脚本 vs 旁证置空的旧行为仿真，全部 `--dir` 只读）：

| 目录 | OLD F/L/X | NEW F/L/X | 变化行 |
|---|---|---|---|
| results/dual_end/work/1.21.1 | 2/6/6 | 2/6/6 | 0（无 rcon.log、无 dispatch 行） |
| results/round_16（= round_2/6/7 同批次） | 4/55/12 | **5/54/12** | #39 LuckPerms LOADED → FUNCTIONAL[dispatch] |
| results_v4_16rounds/round_2 | 4/26/38 | 4/26/38 | 0（唯一 dispatch 行为 `serverredirect … = false`，正确不计；LuckPerms 该轮 FAILED_DIAGNOSED） |
| results_v4_16rounds/round_3 | 3/27/38 | 3/27/38 | 0 |

round_16 中 `chunky`×2 / `serverredirect` 虽有 dispatch=true 行，但 RCON 响应为显式 DENIED → 否决旁证，保持 LOADED（SA-5.4 桥接修复后新轮控制台不再 DENIED，届时走 (a) RCON 正证）。

只读证明：`results/summary.csv`、`results/round_16/summary.txt`、`results/round_16/verify.txt` 的 size/mtime 改前后一致；`results/dual_end/work/1.21.1/` 顶层文件清单（name/size/mtime）改前后 diff 为空。

## REQUESTS

1. **gate_literals.sh/.py**（非本代理文件）：`BukkitKernel dispatch: '` / `.onCommand = true` 与 `DISPATCH_TRIGGER_CODES` 目前为 verify_round.py LOCAL 字面量（同 SA-4.9 的 RCON_NEGATIVE_BODIES 口径），建议升格进契约并在 ANCHORS 登记 `BukkitKernel.java:921` 为产出方、`verify_round._dispatch_evidence` 为断言方，防止内核日志格式漂移导致旁证静默失效。
2. **src/BukkitKernel.java:921**（建议，非必须）：当前 dispatch 行把 `PluginCommand.execute()` 的返回值记作 `onCommand = <result>`，而该返回值在 testPermission 失败路径亦为 true（executor 未运行）。若能把 `testPermission` 结果与 executor 返回值分行打印（如 `permission=true executor-returned=true`），旁证可去掉对 DENIED 文案的依赖，语义更精确。
3. **harness/runner**：dual_end 1.21.1 的 runner 未调用 rcon_client.py（无 rcon.log），CoreProtect `co:NONE` 永远无法经 (a)/(a') 通过；下一轮若 runner 补发 RCON 探针，本旁证与 (a) 正证同时生效。
