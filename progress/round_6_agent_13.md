# Round 6 — Agent 13 (SA-6.13) 混沌主线首轮盯梢（Task ID R6-13）

- Task ID: R6-13（dispatch_plan R6-14 后续）
- STATUS: DONE（收工 2027-01-01 14:31 UTC；全程只读盯梢——未 pkill / 未重跑 / 未动既有归档 / 禁 git / 禁真实游戏）
- 产出：results/round7_dispatch_plan.md（Round 7 派发清单 16 任务 + R01 全灭根因链定案）

## 任务
监控 /tmp/chaos_master.log（pid 17081，引擎 a59cd6b6 v9.6-round5b，2027-01-01T13:58:31Z
启动）：60s 间隔快照 ×10，记录 R01 64 槽完整结果，R01 完成即出 Round 7 派发清单，
对比 v95 基线（R01 F39/L0/X34/T73；家族 NSME×36/NSFE×6/NCDFE×15/OTHER×153）。

## 快照时间线（10 拍）
| # | 时刻(UTC) | 状态 | 要点 |
|---|---|---|---|
| 1 | 14:07:20 | R01 [5/8] 探测中 | server Done ~14s（0.929s）；F3-GUI 4/4 证据 PASS |
| 2 | 14:08:25 | R01 [5/8] | run.out 自 13:59:25 起零新行（RCON 起停写） |
| 3 | 14:09:30 | R01 [5/8] | nexus-loader.log 冻结于 13:59:24（HostCommandBridge 后） |
| 4 | 14:11:05 | R01 [5/8] | JVM 6.5% CPU 存活但零 NEXUS-MOD 行（异常） |
| 5 | 14:13:00 | R01 [5/8] | 同上；900s 窗（~14:14:26 到期）临近 |
| 6 | 14:14:30 | R01 [5/8] | 窗口到期瞬间 |
| 7 | 14:14:54 | **R01 FIN** | probes summary: 0（等满 900s）→ **F=0/L=0/X=73/T73 全灭**（全 ABSENT_FROM_REPORT）；F8/RCON 正常后归档，R02 (host=24w06a) 启动 |
| 8 | 14:16:14 | R02 [5/8] | **jcmd Thread.print（只读）：R02 JVM 无 nexus-probes 线程**；R02 run.out:110 同栈 NCDFE（R01 归档 run.out:110 同位同文）→ 根因定案 |
| 9 | 14:19:12 | R02 [5/8] | R01 计入监控：X=73 ✓ |
| 10 | 14:21:06 | R02 [5/8] | 同灭形态复现中（预计 ~14:30 FIN 同栈全灭） |
| 11 | 14:31:00 | **R02 FIN** | **R02 同灭定案：F=0/L=0/X=73/T73**（probes summary: 0，等满 900s；run.out:110 同栈 NCDFE Ecosystem）→ 双轮同栈证据闭环；R03 (host=1.16.5) 已进入 [1/8] fetch，注定同样全灭 |

## R01 结果（host=1.21.1，v95 对照 F39/L0/X34/T73）
- **FUNCTIONAL 0 / LOADED 0 / FAILED 73 / SANDBOXED 0**（verify：F0/L0/X73/T73）
- FAILED 诊断 top3（全槽同根因，73 槽唯一家族=HARNESS_BOOT）：
  1. `premain failed … Caused by: java.lang.NoClassDefFoundError: nexus/core/Ecosystem`
  2. `at nexus.core.ModArtifact$Builder.<init>(ModArtifact.java:210)` ← `Ecosystem.UNKNOWN` 字段初始化
  3. `at nexus-kernel//nexus.scan.ModScanner.scanDeep` → NexusKernel.boot 中断 → 无 nexus-probes 线程 / 无 NEXUS-MOD / 无 report
- 根因：V9.6 R5-1 bootstrap 白名单（NexusAgent.java:108）含 ModArtifact **不含 Ecosystem**；
  parent-first 命中 bootstrap 副本 → Ecosystem 在 bootstrap 不可见 → NCDFE。
  dist 内 Ecosystem.class 存在（4033B）——纯白名单可见性缺口，一行修复。
- 修复证据面（ichunutil/SOUND_EVENTS/newEventChannel 三家族消失与否）**本轮不可观测**——
  探测链未启动；R03-R16 同 dist 注定同样全灭。

## REQUESTS
1. **R7-1（最高优先）**：NexusAgent 白名单加 `|nexus/core/Ecosystem(\$?.+)?\.class`
   + dist 重建 + acceptance 复验 + 混沌重启（详见 results/round7_dispatch_plan.md §2）。
2. 当前 doomed 运行处置权在主代理：R02 双轮同栈证据闭环后建议止损（每轮 ~20min×14 余量）。
3. R01 的 73×ABSENT 建议记 "HARNESS-WIPEOUT" 不入模组家族统计；R6-14/R6-15（需混沌面
   证据）建议顺延至修复后复跑。
4. acceptance_v8 12/12 与全灭并存=验收盲区（kernel 扫描路径无覆盖）→ R7-3 补第 13 门。
