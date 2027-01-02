# Round 6 · SA-6.13 · 早停路径 plugins/ 归档补全（SA-5.10 REQUEST #3）

- 代理：SA-6.13（Round 6）
- 拥有文件：`scripts/master_test_runner_v8.sh`（仅早停分支归档 + 归档块抽函数）+ 本进度文件
- 约束遵守：**零 git 写操作、主脚本未运行（仅 `bash -n` + sed 抽取函数在隔离目录执行）、未启动游戏（0-JVM）**
- 入档时点：2027-01-02（UTC）

## STATUS

**DONE** — SA-5.10 的 plugins/ 归档块抽为 `archive_plugins_slot <rdir>`（块体逐行原样保留，仅 `RDIR` → 参数），正常路径改为调用该函数（行为不变）；并在全部早停出口前新增同款归档：`neg_trip`（exit 1）、Done 等待期 crash、no-done、BASE-VERSION 不符、探测期 crash（四处 `continue`）、HARNESS-WIPEOUT（`continue` 与连续自毁 `exit 6` 两路）。`bash -n` 通过；隔离桩目录冒烟 23/23 PASS。

背景：SA-5.10 只给正常轮（第 8 步归档段）加了 `results/round_N/plugins/`，早停轮不归档——而这些轮（宿主崩溃 / 探测链未启动 / 负面门禁触发）恰是最需要 Bukkit 插件数据文件证据的轮。本改动后，早停轮的 `round_N/` 同样含 `plugins/`（非 jar，`-p` 保留 mtime）+ `plugins_manifest.txt`。

### 范围决策（与任务字面略有出入处，均已标注）

| 分支 | 处理 | 理由 |
|---|---|---|
| fetch 失败 `continue`（行 385-389） | **不归档** | 本轮 JVM 未启动，`server/plugins/` 内容为上一轮残留 / 半成品下载，归档会冒充"本轮证据"；fetch 日志已在 master_v8.log |
| BASE-VERSION 不符 `continue`（行 472-479） | **归档** | 任务括号未列，但属"所有早停 continue"：JVM 已跑、Done 已达、插件已 enable 写出数据，证据真实 |
| 优雅停止期 crash（行 693） | **不另加调用** | 既有逻辑"记 FAILED 后照常归档"，流经正常路径第 8 步 → 函数已被调用 |
| `exit 4/5`（验收/安装器失败） | 不适用 | 在任何轮开始之前，无 RDIR |

## CHANGES（`scripts/master_test_runner_v8.sh`，+60/-28 行，816 → 848 行）

| 行号 | 改动 |
|---|---|
| 25-26 | 文件头第 8 步注释：新增 R6-13 两行（归档抽函数 + 早停路径列表） |
| 165-167 | `neg_trip`：`pkill` 之后、`exit 1` 之前新增 `archive_plugins_slot "${RDIR:-}"`（RDIR 未设时函数自守卫） |
| 223-241 | 新增函数头注释（根因 / 调用约定 / 早停轮锚点提示，见 REQUESTS #1） |
| 242-267 | 新增 `archive_plugins_slot()`：**行 247-265 = SA-5.10 原块逐行原样**（`PLG_SRC`→`__src`、`PLG_BYTES`→`__bytes`、`$RDIR`→`$__rdir`，已做行集合比对：原块 16 条可执行行全部逐字在场）；新增守卫 244-246（空参数 / 源目录缺失 → `return 0`；`mkdir -p`）、253 & 258（复制前 `rm -rf <rdir>/plugins`——轮末 `neg_trip`（行 771）在正常归档之后再次调用，无此守卫会 `cp -r` 出 `plugins/plugins/` 嵌套）、266（恒 `return 0`） |
| 452 | Done 等待期 crash 分支：`pkill -9` 后、`continue` 前调用 |
| 461 | no-done 分支：`cp run.out` 后、`continue` 前调用（Bukkit 插件在 Done 前已 enable） |
| 477 | BASE-VERSION 不符分支：`pkill -9` 后、`continue` 前调用 |
| 561 | 探测期 crash 分支：`pkill -9` 后、`continue` 前调用 |
| 585 | HARNESS-WIPEOUT 分支：三份证据 `cp` 之后、连续自毁判定之前调用（`continue` 与 `exit 6` 两路均覆盖） |
| 751-754 | 正常路径：原 28 行归档块 → 3 行注释 + `archive_plugins_slot "$RDIR"` |

所有新调用点均在服务端进程已停（`pkill` 之后）执行，避免拷贝写入中的数据文件；函数内全部 `|| true`，不碰退出码面、不写 `failures.txt`、不新增 master_v8.log 行（正常路径静默，`chaos_monitor.py` 契约面不受影响；>50MB 时 WARN 行文案与 R5-10 逐字相同）。

## SMOKE

| 检查 | 结果 |
|---|---|
| `bash -n scripts/master_test_runner_v8.sh` | **SYNTAX OK** |
| 行集合比对：旧块（改前 703-722）变量重命名后 vs 函数体（247-265） | 原块 **16/16** 可执行行逐字在场；函数仅多出 `local` 声明、2 个参数守卫、`mkdir -p`、2× `rm -rf <rdir>/plugins`、`return 0` |
| 隔离冒烟（`/home/z/my-project/sa6_13_smoke.sh`：`sed` 抽取真实脚本中的函数到 `/home/z/my-project/sa6_13_smoke/`，`set -uo pipefail`，0-JVM） | **PASS=23 / FAIL=0** |
| [A] 正常路径桩（2 数据文件 + 1 jar + 1 空文件，mtime 各异） | rc=0；归档 3 非 jar / **0 jar**；两文件 mtime 与源逐秒一致（`-p`）；manifest 头 `bytes=24 source=server/plugins`（与 R5-10 模板逐字同）+ 3 行、按路径排序、3 个 TAB 字段；无 jar 行；无 WARN |
| [B] 幂等（模拟轮末 `neg_trip` 在正常归档后二次调用） | 仍 3 文件，**无 `plugins/plugins/` 嵌套** |
| [C] >50MB 退化（51MB 稀疏文件 + 15 小文件） | WARN 行逐字写入 master_v8.log（`52428840B > 50MB`）；恰归档 **10** 文件 = 独立计算的 `LC_ALL=C sort | head -10` 集合（`cmp` 一致）；manifest 仍 **19** 行完整；退化路径副本 mtime 保留 |
| [D] 守卫 | 空参数 → rc 0 静默不写；`set -u` 下 `${RDIR:-}` 未设 → rc 0；`server/plugins` 缺失 → rc 0 且不创建 rdir |
| [F] 0-JVM | 全程无 `java -javaagent` 进程 |
| 副作用 | 真实仓库 `results/summary.csv` / `results/master_v8.log` mtime 不变（1798878282 / 1798878283），`server/plugins/` 未触碰；桩目录（含 50MB 拷贝）已删除，冒烟脚本保留可复跑 |
| 调用点静态核对 | `grep -n archive_plugins_slot` = 1 定义 + **7 调用**（167 neg_trip / 452 / 461 / 477 / 561 / 585 / 754 正常），每处位于对应 `continue`/`exit` 之前 |

> 首次冒烟 4 项 FAIL 均为**测试期望值的算术/排序笔误**（字节数 26→24、`big.bin` 按 `LC_ALL=C` 排在 `config.yml` 之前属 SA-5.10 既有语义），函数行为正确；修正期望后 23/23。

## REQUESTS

1. **早停轮锚点文件未归档（建议下轮补 2 行）**：`verify_round.py` (c) 的锚点只在 `server_root`（= rdir）下找 `ANCHOR_FILES`，早停分支不拷 `server.properties/eula.txt`（仅正常路径 747-748 `cp -p`）→ `anchor=None` → `_data_evidence` **跳过 mtime 过滤**（verify_round.py:249）。叠加 `server/plugins/` 跨轮不重置（SA-5.10 REQUEST #4），对早停轮跑 `verify_round --dir` 时旧轮残留数据文件会被计为 (c) 证据。若需精确复核，可在早停分支追加 `cp -p server/server.properties server/eula.txt "$RDIR/"`（或并入 `archive_plugins_slot`，正常路径为幂等重拷）。本代理为保持"抽函数保持既有行为"未改，交主控/SA-4.9 决策。
2. **fetch 失败分支不归档**为有意为之（见范围决策）；若主控希望"任何 continue 都留 plugins/ 快照"，在行 389 `continue` 前加一行即可，但请接受其内容非本轮产生。
3. **SA-5.10 退化分支小瑕疵（既有，未改）**：>50MB 时"按路径排序取前 10 文件"可能恰好包含造成超限的大文件本身（冒烟 [C] 中 `big.bin` 排首位被拷贝）。可考虑退化路径按大小升序选取或跳过 >N MB 文件；低优先级。
4. **生效时点**：改动仅在主控下次启动时生效（当前无主控运行：`results/master.pid` 5275 已失效、无 `server.jar` 进程；`results/round_*/plugins_manifest.txt` 数量 0，说明 SA-5.10 正常路径也尚未产出过归档，下次启动将是首次验证）。提示：bash 按偏移增量读取正在运行的脚本，**对运行中的主控脚本做原地编辑有风险**，本次编辑时已确认无运行实例。
5. **docs（非本代理名下）**：若 DOCUMENTATION.md / REPORT 有"每轮归档布局"段，可补一句"早停轮同样归档 plugins/ + plugins_manifest.txt（R6-13）"。
