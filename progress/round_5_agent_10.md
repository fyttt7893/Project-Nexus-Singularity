# Round 5 · SA-5.10 · 轮归档保留 plugins/<id>/ 数据文件（SA-4.9 REQUEST #3）

- 代理：SA-5.10（Round 5）
- 拥有文件：`scripts/master_test_runner_v8.sh`（仅第 8 步归档段 + 文件头归档注释）+ 本进度文件
- 约束遵守：**零 git 写操作、主脚本未运行（仅 `bash -n` + 抽取归档块在 /tmp 隔离执行）、未启动游戏**
- 入档时点：2027-01-02 09:1xZ

## STATUS

**DONE** — 轮归档新增 `results/round_N/plugins/`（非 jar 数据文件，mtime 保留）+ `plugins_manifest.txt`（非 jar 清单），并修正归档锚点文件 mtime（`-p`）。隔离验证：verify_round `--dir` 只读模式下 Chunky ×2 / LuckPerms 由 `[NO-BEHAVIOR] LOADED` 翻为 `[EVIDENCE:data] FUNCTIONAL`（data=0 → 3）；对照组证明缺 `-p` 时 (c) 恒不成立。

### 根因（比任务描述多发现一层）

`verify_round.py` 轮模式 (c) 候选根 = `rdir/plugins` → `rdir/server/plugins`（verify_round.py:533-538）；旧归档无该目录 → `server_root=None` → (c) 永不评估 → 每轮 Chunky/LuckPerms 行 `[NO-BEHAVIOR]` 降级 LOADED（results/round_16/verify.txt 行 53/57/58/60 可见）。

**但仅加 `cp -r plugins` 不够**：(c) 以 "文件 mtime ≥ 启动锚点" 判定运行期写出，锚点 = `ANCHOR_FILES=(eula.txt,.pid,server.properties,host.txt)` 最早 mtime（verify_round.py:124-125, 206-219）。旧归档 `cp server/server.properties`（无 -p）+ `echo > host.txt` 使 rdir 内锚点全部 = 归档时刻。R16 实测：归档锚点 08:24:42，而 H2 库 08:24:13 / Chunky config 08:23:46 → 全部 `< anchor-1s` → 即使归档了 plugins，(c) 跨轮复核仍恒不成立。故必须对 server.properties/eula.txt 用 `cp -p`（JVM 启动前落盘的真实锚点）。

### 磁盘

`server/plugins/` 实测 31MB = **24.2MB jar + 4.44MB 非 jar（326 文件）**。.jar 为依赖下载（`DATA_EXTS_EXCLUDED` 明确不计 (c)），排除后 ≈4.4MB/轮（du 块占用 6.6MB）→ 16 轮 ≈70-105MB，可控。非 jar 负载 >50MB 时退化为清单 + 前 10 个文件（任务要求的兜底）。

## CHANGES（`scripts/master_test_runner_v8.sh`，+39/-2 行）

| 行号 | 改动 |
|---|---|
| 20-24 | 文件头第 8 步归档清单注释：加入 `plugins/`（非 jar 数据文件）、`plugins_manifest.txt`，并说明 R5-10 mtime 保留与 >50MB 退化规则 |
| 687-692 | `cp server/server.properties` → **`cp -p`**；新增 `cp -p server/eula.txt "$RDIR/"`（锚点文件 mtime 保留，含 R16 实测根因注释） |
| 693 | `host.txt` 原行不动（归档时刻；min() 不会取到它） |
| 695-722 | 新增 plugins 归档块：`PLG_SRC=server/plugins` 存在时 ① 非 jar 字节数统计；② 写 `plugins_manifest.txt`（`size<TAB>mtime_epoch<TAB>path`，任何路径都写）；③ ≤50MB → `cp -rp` 全量 + 删除归档副本内 `*.jar`；④ >50MB → master_v8.log 记 `WARN:` 行 + 仅复制排序后前 10 个非 jar 文件（保留相对路径、`cp -p`）。全部 `|| true`，不影响轮流程 |

未改：`server/plugins/` 源目录、轮前清理段、verify_round.py、早停路径（见 REQUESTS）。

## COMPILE / VERIFY

| 检查 | 结果 |
|---|---|
| `bash -n scripts/master_test_runner_v8.sh` | **SYNTAX OK** |
| 隔离执行归档块（sed 抽取 687-722 行到 /tmp，`set -uo pipefail`，RDIR 指向临时目录）— 正常路径 | 326/326 非 jar 文件归档，**0 jar**，src/dst mtime 逐字节一致（H2 1798878253 / Chunky 1798878226），锚点 server.properties=1798878207 / eula.txt=1798878194（启动前）、host.txt=归档时刻；manifest 326 行 |
| 同上 — 兜底路径（阈值临时改为 1 字节） | 恰好 10 文件、0 jar、manifest 仍 326 行、`WARN: plugins non-jar payload ... > 50MB` 行写入日志 |
| `verify_round.py --dir <stage>`（只读模式，stage = round_16 报告/日志 + 新归档布局） | Chunky / Chunky-Bukkit / LuckPerms → `FUNCTIONAL_VERIFIED[EVIDENCE:data] FUNCTIONAL`；`FUNCTIONAL 4 → 7`，BEHAVIOR-EVIDENCE data=3 |
| 对照 A：plugins/ 在场但 server.properties 用旧 `cp`（无 -p） | `[NO-BEHAVIOR] LOADED`，data=0 — **证明 -p 为必要条件** |
| 对照 B：无 plugins/（= 现有 round_16 归档） | `[NO-BEHAVIOR] LOADED`，data=0 — 与现有 results/round_16/verify.txt 一致 |
| 副作用检查 | `results/summary.csv` / `round_16/summary.txt` mtime 未变（--dir 只读）；临时目录已删除 |

### ⚠ 行为变化提示（预期内）

本轮改动后，**轮内实时** `python3 scripts/verify_round.py "$ROUND"`（归档后立即执行）也会首次看到 `rdir/plugins` → (c) 生效 → Chunky/Chunky-Bukkit/LuckPerms 等写出数据文件的 Bukkit 插件由 LOADED 升为 FUNCTIONAL[data]（每轮约 +3 FUNCTIONAL）。计数行格式不变（chaos_monitor RE_TALLY/RE_MS_* 契约不受影响）；但 Round 5+ 的 FUNCTIONAL 数与历史轮不可直接横向比较。

## REQUESTS

1. **docs（非本代理名下）**：`REPORT_v4.md:106`、`REPORT_v5.md:138` 的每轮归档清单描述需追加 `plugins/`（非 jar 数据文件）与 `plugins_manifest.txt`，并注明 server.properties/eula.txt 以 `-p` 归档（启动锚点）；若 DOCUMENTATION.md 有归档布局段同步更新。历史报告可按惯例不改，仅更新"活"文档。
2. **SA-4.9（verify_round.py 属主）**：(c) 锚点语义建议在 docstring 明示"归档须 `-p` 保留锚点文件 mtime，否则 rdir 内锚点退化为归档时刻"；可考虑在轮模式下锚点缺位时输出一行诊断（当前静默跳过）。
3. **主控早停路径**（no-done / WIPEOUT / crash `continue` 分支，行 ~405、~524-526、~203-211）未归档 plugins/——Bukkit 插件在 Done 前已 enable，若需对这些轮做 (c) 复核，可把 695-722 行块抽成 `archive_plugins_slot` 函数并在这三处调用（超出本任务"仅归档段"授权，未改）。
4. **`server/plugins/` 跨轮不重置**（轮前清理段 364-366 未含）：(c) 靠 mtime 过滤旧轮文件，对"仅首轮写、后续轮不重写"的文件（如 LuckPerms/config.yml 07:39 旧轮 mtime）天然不计——语义正确但依赖插件每轮真实写出；若希望每轮证据独立，可在轮前清理 `server/plugins/*/` 数据文件或改为每轮快照（由主控/SA-4.9 决策）。
