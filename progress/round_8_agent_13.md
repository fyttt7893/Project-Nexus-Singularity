# Round 8 · SA-8.13 — 混沌复跑（Round 7 dist）实时监控与中期分析

- 日期：2027-01-02 · 子代理：SA-8.13（Round 8）　仓库：`/home/z/my-project/nexus-main`　JDK：`/home/z/my-project/tools/jdk21`（本任务纯只读 python3/bash 文本分析，未起 JVM）
- 拥有文件（仅新建）：`results/analysis/round8_chaos_midterm.md` + 本进度文件
- 约束遵守：**未改 src/scripts、零 git 操作、未启动游戏、未删除/移动任何文件、未重启 runner**；临时产物仅 `/tmp/delta.json`、`/tmp/delta_v80_pre_r7.json`（任务指定）

## STATUS

**DONE（分析完成）/ BLOCKED（复跑本身）** — 轮询 `/tmp/chaos_v97r7.log` 7 个周期（`sleep 60`，10:56:58Z → 11:08Z）：日志 2696 B、mtime 10:53:53Z 恒定，runner 进程为空。**复跑在 `[0.5/8] F9` 处 `FATAL` → `CHAOS_EXIT=4`，0/16 轮次启动，无任何 RE_TALLY / REAL-CLIENT-GUI 行。** 末行 `ALL ROUNDS COMPLETED` 是 `/tmp/run_chaos2.sh` 的无条件尾 echo，不是完成信号。

根因（`results/master_v8.log` L56–L91）：**rootfs 磁盘耗尽**（9.9G 用 96–97%，监控窗内可用 310–507M）→ `mktemp -d /tmp/nexus-f9-srv-XXXXXX` ENOSPC → `test_installer.sh`（`set -uo pipefail`，12 处 `mktemp` 全未守卫）带着空 `$SRV` 继续执行 → `mkdir '/versions'` / `cp /nexus-installer.jar` Permission denied → 2 条**假 FAIL**（`服务端模式含桩/thin loader 未被拒绝 RC=1`，实为 `java -jar /nexus-installer.jar` 不存在）→ `nexus-f9-fix/min` mktemp 再失败 → `FATAL: 最小夹具 class 编译失败` → F9 FAILED → exit 4。

**安装器本身未回归**：F9 前 19 条断言全部 PASS（HMCL `--installClient` 退出 0、零下载自包含、幂等重装、thin/含桩拒绝且零写盘、sidecar/install_profile 结构）；`[0.6/8]` 阻塞验收新 dist **PASS 13/13**。

## ANALYSIS（摘要，详见 `results/analysis/round8_chaos_midterm.md`）

1. **functional_delta（任务命令）** `--old results_pre_r7 --new results --rounds 1..16 --json /tmp/delta.json`：common=15（round_4 两边均无 verify.txt），F/L/X = 63/820/169 → 63/820/169，**delta 全 0，迁移 0/1095**。定性：**「零新数据」而非「零回归」** —— `results/round_*` 与 `results_pre_r7/round_*` `diff -rq` 零差异（08:24 旧跑残留）。本次失败运行还把 `results/summary.csv` 截成 58 B 表头、`master_v8.log` 覆盖为 6.6 KB、`failures.txt` 删除（快照里都完整）。
2. **口径提醒**：引擎行的「+80.6% / 365 FAILED→FUNCTIONAL」= `results_v8_0 → results_pre_r7 --fold-loaded` 的结果（fold 489→883，FAILED 606→169），**已含在基线里，不能计入 R7 dist**。
3. **基线 FUNCTIONAL 结构（pre_r7，15 轮×73 槽）**：tally F63/L820/X169；但逐槽 FUNCTIONAL 仅 18 行且**全部在 r1/r2**（旧判据残留，`luckperms:OK`/`chunky:OK`/`serverredirect:OK` + slimefun/CoreProtect FUNCTIONAL_VERIFIED）；**稳态轮 r5–r16 逐槽 FUNCTIONAL = 0**，tally 的 F=3 全是 3 个 SANDBOXED fixture。每轮 `DOWNGRADED 9`（NO-BEHAVIOR）= R7 的提升池：LuckPerms×3（`luckperms:EMPTY`）、Chunky×3（`DENIED`/`EMPTY`）、slimefun、ServerRedirect、CoreProtect（`NONE`）。全仓无任何 4 字段 `BEHAVIOR-EVIDENCE rcon/dispatch/event/data` 行 → 确认无 R7 dist verify 产物。
4. **残余 FAILED Top（12 个持久槽，14–15/15 轮，5 家族）**：
   - ① `ahg.fromNamespaceAndPath` ResourceLocation NSME（NeoForge 1.21.1）：balm-neoforge / create-1.21.1 / supplementaries-neoforge / create-aeronautics（`jw.<init>(boolean)`）— **4 槽/轮**，单桥解全家
   - ② Forge API 成员缺失：Mekanism-1.20.1（`ForgeConfigSpec$Builder.def…`）/ Morph-1.16.5（ichunutil `PacketChannel.<init>(ahg,…)`）/ waystones-forge（`ModList.get()`）— 3 槽
   - ③ VerifyError：TConstruct-1.16.5（`makeTranslation` Bad return type）/ waystones-neoforge（Bad type on operand stack）— 2 槽
   - ④ 构造 NPE：balm-forge（`ConcurrentHashMap.putVal`）/ create-1.20.1（`ForgeKernel.constructMod:299`；**跨轮诊断漂移** 10×NPE / 2×NoSuchFieldError ctb / 2×ClassNotFound → 竞态）— 2 槽
   - ⑤ Fabric intermediary 桥：fabric-carpet-1.20（`CarpetServer::onGameStarted` NSME-BRIDGE）— 1 槽
   - 轮级：r3（1.16.5）probes 未完成 ABSENT 43、r4（1.18.2）no-done —— 宿主级，非模组。
5. **复跑后预期核对点**：稳态轮逐槽 F 0→9 / tally F 3→12（若 `[1-RCON]`+dispatch/data 全命中）；+12 FAILED 修复上限 F 24/73。

## REQUESTS

1. **[主线/环境] 清盘后再重跑**：rootfs 97%，完整 16 轮仅 `results/` 写 227 MB，建议重跑前 **≥ 2 GB 可用**。可回收候选（属其他子代理，请各自确认后清理）：`/tmp/sa7_5` 182M、`/tmp/my-project` 98M、`/tmp/tectonic` 55M、`/tmp/r7chk3` 40M、`/tmp/cls_all` 34M、`/tmp/sa7_*` ≈ 60M。
2. **[主线] 重跑前清理陈旧 `results/round_*`**（与 `results_pre_r7/round_*` 字节级相同，快照已完整；直接删或 runner 启动自清），否则 functional_delta 对 `results/` 持续给出假「0 回归」。
3. **[test_installer.sh 所有者] 加固**：12 处 `mktemp -d` 统一 `|| { bad "mktemp failed (ENOSPC?)"; exit 1; }`；`master_test_runner_v8.sh` 在 `[0.5/8]` 前加 preflight（TMPDIR 可用 < 1.5G → 独立退出码如 5 `preflight-enospc`），避免环境失败被记成 F9 FAIL。
4. **[chaos_monitor / run_chaos*.sh 所有者]** `ALL ROUNDS COMPLETED` 仅在 rc==0 输出；monitor 把「exit≠0 且 0 轮」归 `ABORTED`，并把 `mktemp: failed … No space left` 登记为 `enospc` 失败族。
5. **[R8+ 修复排序]** 家族① `ahg.fromNamespaceAndPath`（4 槽，先核对 SA-7.5 Registry/SA-7.7 类名表是否已覆盖）→ 家族② 三个 Forge API 成员 → 家族⑤ carpet 桥 → 家族④ create-1.20.1 先稳定复现 → 家族③ VerifyError 最后。
6. **[下次复跑直接可用]** `python3 scripts/functional_delta.py --old results_pre_r7 --new results --fail-on-regress` + `rg -N '^BEHAVIOR-EVIDENCE' results/round_*/verify.txt`（rcon/dispatch/event/data 四路归因）。
