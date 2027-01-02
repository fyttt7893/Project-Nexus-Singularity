# Round 7 · SA-7.8 · dual_end runner 接入 RCON 子命令验收（SA-4.9 / SA-6.14 REQUEST 落地）

- 代理：SA-7.8（Round 7）
- 拥有文件：`scripts/dual_end_test_runner.sh`（+152/-2）、`scripts/dual_end_judge.py`（+286/-4）、本进度文件
- 约束遵守：**零 git 写操作、未改 src、未启动游戏**（dry-run 两次 + stub RCON 服务端 + 合成 stage 验证；`results/dual_end/{plan.json,stage_deps.json,summary.json}` dry-run 前后 sha1 一致——dry-run 会重建 plan/deps，已从备份原样恢复）
- 入档时点：2027-01-02

## STATUS

**DONE** — runner 在服务端 Done 后、NEXUS-ROUND-SUMMARY 等待前新增 `[1-RCON]` 探针段（动态命令集 → `rcon_client.py` → `$STAGE/rcon.log`）；judge 独立读 rcon.log 复验（SA-6.14 否定文案过滤）计 `[EVIDENCE:rcon]` 并与 server verdict 联合（`FUNCTIONAL_VERIFIED` 判定引用）；dry-run 只打 `RCON-PROBE: DRYRUN`；`bash -n` / `py_compile` / `test_dual_judge.py` 60/60 / `static_selfcheck.sh` 3/3 全绿。

### 关键事实（实现前核实，影响设计）

| # | 事实 | 依据 |
|---|---|---|
| F1 | 内核 `HostCommandBridge.registerLiteral` 只注册 `cmd.getName()`（plugin.yml `commands:` 键），**别名不注册**——`'lp'` 不在注册面，`'luckperms'` 才是 | `src/nexus/bukkit/HostCommandBridge.java:128,176`；`results/dual_end/work/1.21.1/nexus-loader.log:3400` 只有 `/luckperms` |
| F2 | 桥注册的是 **bare literal 无参数节点**：带尾随输入的 bare literal 在 Brigadier 下抛 `Incorrect argument for command`，executor 不被调用（`nexus diag` round_16 同症）→ `"chunky version"` 等子命令形态在当前桥下必为 SYNTAX | brigadier 1.0.18 / 1.3.10 实测（javac/java 最小程序：`chunky version -> EXC Incorrect argument … <run not called>`）；SA-6.12 round_16 实证 |
| F3 | bare 形态（`chunky` / `luckperms` / `co`）在当前桥下才真实到达插件 executor；SA-6.14 dispatch 旁证亦只认 bare 标签 | 同上 + `verify_round._dispatch_evidence` 精确匹配 |
| F4 | EssentialsX-2.20.1 的 plugin.yml **也注册 `list`**（覆盖 vanilla）——若按 plugin.yml 归属，vanilla `list` 响应会被误记为 EssentialsX 的 (a) 证据 | stub 集成测试首轮 `EssentialsX rcon=OK`（误判）→ 修正为固定前缀强制归属 |
| F5 | 缺省 16 槽配额模组集**无任何 Bukkit 插件**（全 forge/dropin）→ 动态命令集为 `list|nexus-verify` 两条会话探针；1.21.1 模组集 6 个带命令插件 → 20 条 | dry-run 两次（下文） |

### 设计要点

- **位置**：Done 之后、SUMMARY 等待之前。Done 时插件 onEnable 已完成（命令已注册）；不依赖探测是否在窗口内收尾（R4 capture 域空等 180s 时 SUMMARY 可能缺席，RCON 证据仍落盘）。
- **命令集**（`rcon_probe_cmds`，dry-run 与真实执行同一函数）：固定 `list` / `nexus-verify`（会话 sanity + 内核翻译验收，与混沌主控 `[7/8]` 同集）+ stage 内 Bukkit 插件（`$STAGE/{mods,plugins}/*.jar` 根 `plugin.yml` `commands:` 首键，jar 文件名序，取前 N=6 个插件，`DUAL_END_RCON_PLUGINS_MAX` 覆盖）每命令 c 发 **c / "c version" / "c info"** 三形态：子命令形态是主代理指定验收面（桥注册参数节点后无需改 runner 自动生效，当前按 SYNTAX 过滤不计证据）；bare 形态在当前桥下才到达 executor（F2/F3）。否定文案/空体一律不计证据，bare 形态不可能制造假阳性。
- **会话失败语义**：`rcon_client.py` 非零 → `RCON-PROBE: FAIL` + `failures.txt` 证据账（`<host> rcon-session-failed rc=N sent=… received=…`），**不中断宿主**；judge `rconProbe.sessionOk=false`。证据缺席 ≠ 宿主失败（非 Bukkit 模组集无命令可发；空响应是插件行为）。
- **判定链不变**：RCON 是旁证不是门禁。per-mod 新增 `rconCode` / `rconEvidence` / `functionalEvidence`（`[EVIDENCE:rcon]` / `[UNVERIFIED:rcon]`，仅 Bukkit 插件 × FUNCTIONAL_VERIFIED；非 Bukkit 或其他 verdict 为 null）；宿主 `rconProbe{…}` + `functionalVerified{total,withRconEvidence,unverified}`；summary.json `perHost[h].rconEvidenceCount/rconSessionOk/functionalVerified` + `rconEvidenceHosts/rconSessionFailedHosts`（全部为新增字段，chaos_monitor 读的 jointCounts/hostVerdict 不受影响）。

## CHANGES

### `scripts/dual_end_test_runner.sh`
1. 头部流程说明新增 `[1-RCON]` 段（usage `sed -n '2,66p'` 同步 +8 行）；usage 环境变量段补 `DUAL_END_RCON_PLUGINS_MAX`。
2. 变量：`RCON_PROBE_PLUGINS_MAX`（缺省 6）、`RCON_PROBE_SUBCMDS="version info"`。
3. 新函数 `rcon_probe_cmds <max> <subcmds> <jar…>`（内嵌 Python：读 jar 根 `plugin.yml` `commands:` 一级键，容忍 2/4 空格缩进/注释；每插件取首键；输出每行一条命令）。
4. dry-run：按计划模组集 + [0b] 依赖 jar 解析命令集，打印 `RCON-PROBE: DRYRUN (port=… plugins<=N picked=k cmds=m: a|b|…; RCON 会话未启动)`（不启动会话）。
5. 真实执行 `[1-RCON]` 段（Done 判定之后、`SUMMARY=0` 之前）：扫 `$STAGE/{mods,plugins}/*.jar` → `mapfile RCON_CMDS` → `python3 scripts/rcon_client.py 127.0.0.1 $RCON_PORT $RCON_PASS "${RCON_CMDS[@]}" > $STAGE/rcon.log` → 按 rc 打 `RCON-PROBE: OK|FAIL`（含 `RCON-SUMMARY sent/received`）+ `head -8` 回显；未 Done 打 `RCON-PROBE: SKIP`。
6. judge 调用新增 `--rcon-probe-rc "$RCON_RC"`（仅在探针实际运行时传）。

### `scripts/dual_end_judge.py`
1. 模块 docstring：参数 `--rcon-log` / `--rcon-probe-rc` + SA-7.8 判定口径。
2. 常量：`RCON_LOG`、`RCON_SEPARATOR`（60 '-'）、`RCON_SUMMARY_LINE`、`RCON_NO_RESPONSE`、`RCON_NEGATIVE_BODIES`（verify_round 同集：契约两条经 `gate_literals`，其余 5 条 LOCAL 同 SA-4.9）、`EVIDENCE_RCON`/`UNVERIFIED_RCON`、`RCON_FIXED_CMDS`（`list`→None、`nexus-verify`→nexus-loader，F4）。
3. 新函数：`rcon_plugin_commands` / `rcon_has_plugin_yml` / `rcon_command_owners`（命令→jar 归属 + Bukkit 插件 jar 集）、`rcon_segments`（rcon_client.py 格式分段；`!!! NO RESPONSE|SEND FAILED` → NONE）、`rcon_body_code`（OK/UNKNOWN/EMPTY/DENIED/SYNTAX/ERROR）、`rcon_evidence_scan`（宿主证据面；sessionOk 双通道：runner rc × RCON-SUMMARY；日志缺失 → present=False/sessionOk=None）、`rcon_mod_reference`（per-mod 证据 + FUNCTIONAL_VERIFIED 引用）。
4. main：per-mod 增 `rconCode/rconEvidence/functionalEvidence`；结果 JSON 增 `rconProbe` / `functionalVerified`；summary 增 `rconEvidenceHosts` / `rconSessionFailedHosts` / perHost 三字段；控制台新增 `RCON-PROBE: ABSENT|SESSION-FAILED|EVIDENCE|NO-EVIDENCE` 与 `FUNCTIONAL-EVIDENCE rcon=k/K` 行，per-mod 行尾追加 ` [EVIDENCE:rcon] rcon=OK` 等引用。判定链与退出码语义不变。

## COMPILE / RUN

JDK：`/home/z/my-project/tools/jdk21`（仅用于 brigadier 实测小程序；本任务主体为 bash/python，未起 JVM 游戏进程）。Python3 / bash 5.2。

| 检查 | 结果 |
|---|---|
| `bash -n scripts/dual_end_test_runner.sh` | **SYNTAX OK** |
| `python3 -m py_compile scripts/dual_end_judge.py` | **OK** |
| `python3 scripts/gate_literals.py --check` | OK（43 literals, anchors=6） |
| `python3 scripts/test_dual_judge.py` | **Ran 60 tests — OK**（改前同 60/60，无回归） |
| `bash scripts/static_selfcheck.sh` | **STATIC-SELFCHECK: PASS (3/3)** |
| `bash scripts/dual_end_test_runner.sh --dry-run`（全宿主缺省模组集） | rc=0；`RCON-PROBE: DRYRUN (port=25575 plugins<=6 picked=0 cmds=2: list\|nexus-verify; RCON 会话未启动)`（F5：缺省集无 Bukkit 插件）；`===== DUAL-END DRY-RUN COMPLETE（资产齐备） =====` |
| `bash scripts/dual_end_test_runner.sh --dry-run --hosts 1.21.1 --slots 7 --modset Chunky…,CoreProtect…,LuckPerms…,GriefPrevention.jar,EssentialsX…,Dynmap…,Literally-Nothing.jar` | rc=0；`RCON-PROBE: DRYRUN (… picked=6 cmds=20: list\|nexus-verify\|chunky\|chunky version\|chunky info\|co\|co version\|co info\|dynmap\|…\|afk\|…\|abandonclaim\|…\|luckperms\|luckperms version\|luckperms info; RCON 会话未启动)` |
| 合成 stage × judge 端到端（scratch `/home/z/my-project/.sa78_scratch/sa78_e2e.py`，5 用例 34 断言） | **ALL PASS 5/5**：A 日志缺席→`ABSENT`/sessionOk=None/verdict HOST_OK；B 新格式全响应→`EVIDENCE evidence=2`、LuckPerms `[EVIDENCE:rcon]`（`luckperms info`）、Chunky `DENIED→[UNVERIFIED:rcon]`、`chunky version SYNTAX` 不计；C 截断（`!!! NO RESPONSE: 'co'`，SUMMARY 9/8，rc=1）→`SESSION-FAILED`、`co→NONE`、已落盘段证据仍计；D **真实 `results/round_16/rcon.log`**（旧格式无 SUMMARY）→ `SESSION-FAILED(SUMMARY 行缺失)`、chunky DENIED / luckperms EMPTY / serverredirect DENIED(owner None) / nexus-verify OK、evidence=0（无假阳性）；E `--rcon-log` 他处 + rc=2 → SESSION-FAILED 但分类照计 |
| **runner 原文块 × 真实 `rcon_client.py` × stub RCON 服务端**（`block_test.sh`，awk 抽取 `[1-RCON]` 块原样执行；无游戏） | ① 正常：`RCON-PROBE: OK (rc=0 RCON-SUMMARY sent=20 received=20 -> rcon.log)`，judge `EVIDENCE (… evidence=2 owners=CoreProtect-CE-25.0.jar,LuckPerms-Bukkit-5.5.95.jar kernelVerify=OK)` / `FUNCTIONAL-EVIDENCE rcon=2/6`；EssentialsX `afk EMPTY→UNVERIFIED`、Dynmap/GriefPrevention/Chunky `DENIED→UNVERIFIED`。② 丢弃 `co` 响应：`RCON-PROBE: FAIL (rc=1 … sent=20 received=19)` + `failures.txt: 1.21.1 rcon-session-failed rc=1 sent=20 received=19`，judge `SESSION-FAILED (… evidence=1)`，CoreProtect `rcon=SYNTAX→UNVERIFIED`，verdict 仍 HOST_OK |
| results/ 只读证明 | `plan.json` / `stage_deps.json` / `summary.json` sha1 改前后一致（dry-run 重建物已从备份 `cp -p` 恢复） |

## REQUESTS

1. **HostCommandBridge（src，非本代理文件）**：子命令形态验收（`chunky version` / `lp info`）在当前 bare-literal 桥下必为 SYNTAX（F2，brigadier 实测 executor 不被调用）。建议注册 `StringArgumentType.greedyString()` 子节点（或在 `CommandHandler` 用 `ctx.getInput()` 自行剥前缀后不依赖 Brigadier 子节点），桥修复后 runner/judge 无需改动即自动把子命令形态计为 (a) 证据；在此之前只有 bare 形态能到达 executor。
2. **verify_round.py `--dir $STAGE` 同读**：`$STAGE/rcon.log` 落在 stage 根（主代理指定），verify_round `--dir` 模式可直接消费；但 SA-6.14 dispatch 旁证的 `DISPATCH_TRIGGER_CODES=(EMPTY,NONE)` 下，bare 形态 `chunky` 的 DENIED 会否决旁证——这是预期语义，但意味着 **CoreProtect/Chunky 的 (a) 证据在桥修复前只能靠 bare 命令的真实输出**。
3. **gate_literals.sh/.py（非本代理文件）**：`RCON_NEGATIVE_BODIES` 后 5 条（`(empty response)` / `you do not have permission…` / `Incorrect argument for command` / `An internal error occurred…` / `An unexpected error occurred`）与 `RCON-SUMMARY sent=` / `!!! NO RESPONSE: '` 现为 verify_round.py 与 dual_end_judge.py 两处 LOCAL 同文；建议升格契约并登记 ANCHORS（产出方 rcon_client.py:157/167/171，断言方两脚本）。
4. **probe 段 SEVERE 归属**：RCON 段位于探测期内，插件 executor 若在命令中抛 SEVERE，`verify_round._warn_count` 会把它算进当时正在探测的模组段——属 verify_round 既有启发式边界，建议下一轮以 `HostCommandBridge: console dispatched '<cmd>'` 行作为段界切分。
5. **runner 默认模组集**：缺省 16 槽配额集无 Bukkit 插件（F5），RCON 段只能做会话 sanity（`list|nexus-verify`）。若要让双端持续产出 Bukkit (a) 证据，建议 `--modset` 显式含 Bukkit 插件或配额 manifest 前 N 槽轮换含 Bukkit 家族。
6. **test_dual_judge.py（非本代理文件）**：建议把 scratch 的 5 用例（尤其 F4 EssentialsX `list` 覆盖与 `!!! NO RESPONSE` 截断）并入正式回归；本代理仅在 scratch 验证（`/home/z/my-project/.sa78_scratch/{sa78_e2e.py,block_test.sh,stub_rcon.py}`）。
