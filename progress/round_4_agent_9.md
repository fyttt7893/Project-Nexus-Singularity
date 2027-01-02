# Round 4 · SA-4.9 — FUNCTIONAL_VERIFIED 判定深度强化（verify_round 行为级断言审计）

## STATUS
DONE（判定收紧已落地 + 16 例自检通过 + dual_end 1.21.1 真实报告只读复核）。
改动文件：`scripts/verify_round.py`（唯一；`scripts/verify_round.sh` 不存在，未新建）。
未触碰 src / 未 git 操作 / 未启动游戏；对 results/ 仅只读（`--dir` 模式不写 summary.txt / summary.csv）。

## AUDIT — FUNCTIONAL_VERIFIED 判定条件表

### 审计前（R9-14 版 verify_round.py:174）
| 触发条件 | 行为级断言 | 结论 |
|---|---|---|
| 报告 `verdict == "FUNCTIONAL_VERIFIED"` | **无**（标签直接兑换 FUNCTIONAL） | 过松 |
| `verdict == "NEXUS_LOADED"` 且 cmd_ok | `">>> <cmd>"` 回显在场 + 1600 字符窗口无 "Unknown command"/"Unknown or incomplete" + 体非空 | 过松（见反例） |

报告标签的产出条件（src/nexus/core/NexusKernel.java，只读核对）：
- Bukkit 路径 :430-433：`onEnable 执行 && commandLabels 非空` → FUNCTIONAL_VERIFIED，诊断原文 "(round harness dispatches them via console)" —— 分发留给 harness，probe 相未执行任何命令。**标签 = 加载 + 命令注册，不是行为证据。**
- Forge 批次 :563-567：`constructed && handlersExecutedBy(modId) > 0` → "lifecycle handlers real-executed Nx"（这是行为级，但 verify 侧仍只凭标签）。
- verifier :455-460：跨版本 getMaterial() 逐项 "[ OK]"（行为级，同上）。

实测反例（`results/round_16/rcon.log`，旧逻辑均判 `:OK` → FUNCTIONAL）：
| RCON 命令 | 实际响应 | 旧判定 | 事实 |
|---|---|---|---|
| `chunky` / `serverredirect` | `I'm sorry, but you do not have permission to perform this command.` | OK → FUNCTIONAL | vanilla 权限谓词拒绝，插件 executor 未运行 |
| `luckperms` | `(empty response)` | OK → FUNCTIONAL | 这是 rcon_client.py:63 的空响应占位，非服务端输出 |
| CoreProtect | 无任何回显 | FUNCTIONAL（纯标签） | 无分发证据 |

### 审计后（R4-9 收紧，FUNCTIONAL 必须至少一项行为级证据）
| 证据 | 判定条件（verify 侧独立核验，不信任标签） | 产出方 / 来源 |
|---|---|---|
| (a) RCON 分发 | `'>>> <cmd>\n'` 精确回显行 + 响应体（至 60 个 `-` 分隔线）非空 且 不含否定文案：Unknown command / Unknown or incomplete / `(empty response)` / `you do not have permission to perform this command` / `Incorrect argument for command` / `An internal error occurred whilst executing this command` / `An unexpected error occurred` | rcon.log（rcon_client.py 输出） |
| (b) 事件真实触发 | Forge：诊断 `lifecycle handlers real-executed N x`（N>0）**且** 日志有 `posted -> N handlers invoked (real dispatch)`（N>0）双源交叉；verifier：诊断 `translation verified` + `[ OK]` | nexus-report.json 诊断 × run.out（EventBus.post） |
| (c) 可验证数据文件 | `<server_root>/plugins/<pluginId>/`（pluginId 取 loader `SCAN <file>: … id=` 行）下存在 非空、非 .jar、mtime ≥ 启动锚点（eula.txt/.pid/server.properties/host.txt 最早 mtime，时区无关）的文件；预置文件（锚点前）/0 字节/仅依赖 jar 不计 | 文件系统 + run.out |
| 三者皆无 | 报告 FUNCTIONAL_VERIFIED → **降级 LOADED**（有 "Loaded successfully" 行或非空诊断 = 仅 onLoad/onEnable 的 NEXUS_LOADED 语义）；连加载证据都无 → FAILED（`[NO-BEHAVIOR:no-load-evidence]`） | — |

verdict 列单 token 标注（RE_SLOT 7 token 契约不破）：`[EVIDENCE:rcon|event|data]` / `[NO-BEHAVIOR]`；cmd 列 code：`OK/DENIED/EMPTY/UNKNOWN/SYNTAX/ERROR/NONE`。
边界：Bukkit 系 probe 路径不产出任何 (b) 标记（`@EventHandler registered` 是注册非触发），故 Bukkit 插件 FUNCTIONAL 只能经 (a) 或 (c) 成立。SANDBOXED（drop-in 舱）/LIBRARY 分级不变。

## CHANGES（scripts/verify_round.py）
1. 判定核心抽为 `judge()`（轮目录模式与 `--dir` 共用）；原 `main(round_no)` 的 wipeout / host-hang / expected-skip / library / sandboxed / 计数行 / CSV / 退出码语义逐项保留。
2. 新增 `_rcon_evidence/_rcon_code`（精确回显行 + 否定文案集）、`_event_evidence`（双源交叉）、`_data_evidence`（pluginId 归属 + 锚点 + 非空）、`_launch_anchor`、`_plugin_id`、`_behavior_evidence`、`_warn_count`（探测段 SEVERE/[ERROR] 可见化，非门控；段界 = "attached to <file>" → 下一舱/判定行，Forge 批次尾部判定行不误并入）。
3. FUNCTIONAL 分支：标签必须叠加 (a)/(b)/(c)；否则降级并在 verdict 列标 `[NO-BEHAVIOR]`。新信息行：`BEHAVIOR-EVIDENCE rcon=… / event=… / data=…`、`DOWNGRADED n`、`  DATA-FILE #i <path> (bytes, write-probe=)`、`  WARN #i SEVERE/ERROR xn`（行首缩进，不命中 chaos_monitor RE_SLOT/RE_FAILURES_LINE；RE_TALLY 行格式不变）。
4. 新模式：`--dir <stage>`（只读：任意证据目录，槽位取报告 artifacts + NEXUS-MOD 回填 + unprobedArtifacts，命令候选取诊断 `commands [/a,b]`；不写任何文件）；`--selftest`（临时目录合成证据，16 断言）。
5. 新字面量为模块 LOCAL 常量（文件权限仅 verify_round.py），注释标注产出方行号，REQUEST 升格 gate_literals.sh。`python3 scripts/gate_literals.py --check` 仍 OK。

## RUN
### 自检（假 FUNCTIONAL 必须被拒）
`python3 -W error scripts/verify_round.py --selftest` → `SELFTEST PASS: 16 checks, 0 failed`
反例：t1 纯标签 → LOADED[NO-BEHAVIOR]；t2 RCON 空响应占位 / 权限拒绝 / 未知命令 / NEXUS_LOADED+空响应 → 全部 LOADED（cmd 列 EMPTY/DENIED/UNKNOWN）；t3 0 字节文件 / 预置文件（锚点前 mtime）/ 仅依赖 .jar → 不计 (c)；t4 `real-executed 0x`、`2x 但无 post>0 日志` → 不计 (b)；t5 纯标签无加载证据 → FAILED。
正例：运行期写出的非空数据文件 → FUNCTIONAL[data]；`2x + posted -> 2 handlers` → FUNCTIONAL[event]；RCON 真实非空响应 → FUNCTIONAL[rcon]；verifier 诊断 → FUNCTIONAL[event]。

### 真实报告只读复核：`python3 scripts/verify_round.py --dir results/dual_end/work/1.21.1`（exit 1，因 FAILED>0）
```
DIR …/results/dual_end/work/1.21.1 (read-only; server_root=…/1.21.1/server; base=1.21.1)
1   Chunky-1.3.146.jar            bukkit   FUNCTIONAL_VERIFIED[EVIDENCE:data] chunky:NONE    FUNCTIONAL
2   CoreProtect-CE-25.0.jar       bukkit   FUNCTIONAL_VERIFIED[NO-BEHAVIOR]   co:NONE       LOADED
3   Dynmap-3.7-beta-8-spigot.jar  bukkit   FAILED_DIAGNOSED                     FAILED
4   EssentialsX-2.20.1.jar        bukkit   FAILED_DIAGNOSED                     FAILED
5   GriefPrevention.jar           bukkit   FAILED_DIAGNOSED                     FAILED
6   Literally-Nothing.jar         bukkit   NEXUS_LOADED                         LOADED
7   LuckPerms-Bukkit-5.5.95.jar   bukkit   FUNCTIONAL_VERIFIED[EVIDENCE:data] luckperms:NONE FUNCTIONAL
8   Botania-1.20.1-457-FORGE.jar  forge    FAILED_DIAGNOSED                     FAILED
9   Clumps-forge-1.20.1-12.0.0.4.jar        forge    NEXUS_LOADED            LOADED
10  Clumps-neoforge-1.21.1-19.0.0.1.jar     neoforge NEXUS_LOADED            LOADED
11  FarmersDelight-1.21.1-1.3.4.jar         neoforge FAILED_DIAGNOSED        FAILED
12  ImmersiveEngineering-1.21.1-12.4.2-19.jar neoforge FAILED_DIAGNOSED      FAILED
13  Jade-1.21.1-NeoForge-15.11.0.jar        neoforge NEXUS_LOADED           LOADED
14  Mekanism-1.21.1-10.7.20.86.jar          neoforge NEXUS_LOADED           LOADED

FUNCTIONAL 2 / LOADED 6 / FAILED 6 / TOTAL 14
ABSENT 0 / 14 total (0.0%)
HOST_HANG 0 / 14 total (0.0%)
BEHAVIOR-EVIDENCE rcon=0 / event=0 / data=2 (FUNCTIONAL 行为级证据分布；R4-9)
DOWNGRADED 1 — 报告 FUNCTIONAL_VERIFIED 无行为级证据 …
  DATA-FILE #1 …/server/plugins/Chunky/config.yml (78 bytes, write-probe=yes)
  DATA-FILE #7 …/server/plugins/LuckPerms/luckperms-h2-v2.mv.db (24576 bytes, write-probe=no)
  WARN #7 SEVERE/ERROR x6 in probe section — 探测段有异常日志（功能保留意见）
```
判定分布：报告 FUNCTIONAL_VERIFIED ×3 → **FUNCTIONAL 2（Chunky、LuckPerms，均经 (c) 数据文件）/ LOADED 1（CoreProtect 降级）**；NEXUS_LOADED ×5 → LOADED；FAILED_DIAGNOSED ×6 → FAILED。
关键事实：(a) 全员 0 —— dual_end_test_runner.sh 配置了 RCON_PORT/RCON_PASS 但从未调用 rcon_client.py（无 `>>> ` 回显）；CoreProtect 的 `plugins/CoreProtect/` 为空目录（无数据文件）；LuckPerms 探测段 6 条 SEVERE（Permission/Subscription map 注入失败）——功能保留意见已可见化。

### 回归（只读）：`--dir results/round_16`（逐文件）FUNCTIONAL 11 → 4（3 SANDBOXED + verifier[event]）；8 个 Bukkit FUNCTIONAL_VERIFIED 全部降级（chunky=DENIED、luckperms=EMPTY、serverredirect=DENIED、CoreProtect=NONE）。
轮目录模式 `main(16)` 以写拦截干跑验证（results/summary.csv、round_16/summary.txt 哈希不变）：FUNCTIONAL 3 / LOADED 43 / FAILED 27 / TOTAL 73，DOWNGRADED 8；RE_TALLY 行格式与退出码语义不变。

## REQUESTS
1. **dual_end_test_runner.sh 接入 RCON 行为验收**：服务端 Done 后调用 `python3 scripts/rcon_client.py 127.0.0.1 $RCON_PORT $RCON_PASS "chunky version" "lp info" "co version" …` 落 `server/rcon.log`（verify_round 已能消费），否则 Bukkit 插件永远拿不到 (a) 证据。
2. **RCON 权限拒绝是兼容性缺陷**：控制台经 HostCommandBridge 分发被 vanilla 权限谓词拒绝（round_16 chunky/serverredirect 实证），应让 RCON 控制台（权限级 4）通过插件命令权限门；修复后以 `chunky version` 等有输出的子命令验收（`/chunky` 裸命令为空响应不可判）。
3. **轮归档保留 plugins/ 数据文件**：results/round_N 仅归档日志，(c) 证据在归档中不可复核；建议归档 `plugins/<id>/**`（排除 .jar）。
4. **gate_literals.sh 升格 LOCAL 字面量**：`(empty response)`、`you do not have permission to perform this command`、`Incorrect argument for command`、`An internal error occurred whilst executing this command`、`An unexpected error occurred`、`lifecycle handlers real-executed`、` posted -> N handlers invoked (real dispatch)`、`translation verified`（本代理无该文件写权限）。
5. **probe 侧诚实边界**：NexusKernel.java:430 Bukkit 路径的 FUNCTIONAL_VERIFIED 标签建议改为 NEXUS_LOADED + "commands registered" 诊断（或新增 COMMANDS_REGISTERED），避免上游标签语义膨胀； LuckPerms Permission map 注入 SEVERE 建议计入诊断（现为 FUNCTIONAL_VERIFIED 但权限注入失败）。
6. **并行注意**：verify_round.py 为 master_test_runner_v8.sh 每轮调用的共享脚本，收紧即刻生效于后续轮次——历史 FUNCTIONAL 计数与新一轮不可直接比较，aggregate_v8.py 读 verify.txt 文本的 RE_TALLY 格式未变。
7. dual_end_judge.py 的 DUAL_OK 仅按 verdict rank ≥ RECOGNIZED 判定，不区分 FUNCTIONAL；若对外宣称 FUNCTIONAL，应消费 verify_round `--dir` 的 status（可加 `--json` 输出）。
