# Round 8 Agent 11 (SA-8.11) — R8-11 R04 宿主 1.18.2 spawn 卡死排查

- Task ID: R8-11
- 状态: COMPLETED（2027-01-01T15:47Z；根因定案 + 看门狗修复落地 + 编译/冒烟验证 PASS）
- 输入: results/round8_dispatch_plan.md R8-11 行；logs/round_04_run.out；results/round_4/（若在）
- 嫌疑: Chunky-1.3.146@1.18.2 等世界生成阻塞（服务端 `Preparing spawn area: 0%` 卡死 → 600s FATAL）
- 约束: 只读排查 + 静态分析；修复仅限 NexusKernel 看门狗/探测隔离段；JDK21 编译验证；禁 git/真实游戏/build.sh

## 时间线
- [15:28Z] 进度文件建立；读取派发清单 R8-11 行完成
  - 要点: R04 1.18.2 FATAL——服务端卡 `Preparing spawn area: 0%`（worker 14:53:04-18 连续 0%），600s 未达 Done；探测相健康（run.out 14:51:45 total=71 loaded=40 probed=17 recognized=14）；非 harness 自灭；Chunky-1.3.146@1.18.2 为首要嫌疑

## 发现（根因链，证据齐）

R04 日志法证时间线（logs/round_04_run.out）：
- 14:49:05 内核 boot（宿主 1.18.2 混淆 vanilla，MixinDedicatedServer_V1_18_2→acx）
- 14:49:10 SCAN 71 工件 → 探测线程（单线程 nexus-probes, NORM-1）14:49:11 起顺序探测
- 14:49:50 [Server thread] "Preparing start region"（超平坦世界，worldgen 开始）→ 14:49:56 起 Worker-Main-2 连续 `Preparing spawn area: 0%` 至日志末行 14:53:18
- 14:51:45 NEXUS-ROUND-SUMMARY total=71 loaded=40 probed=17 recognized=14 timeout=0（探测面健康）——**0% 在探测相结束后仍持续 93s**
- **dmesg [15981.26] 换算 = 14:53:19Z == run.out 末行时刻**：`javac invoked oom-killer … Out of memory: Killed process 18141 (java) anon-rss:2627760kB` → JVM 被 SIGKILL（无 shutdown 行/无 hs_err，日志戛然而止即证）
- master runner（master_test_runner_v8.sh:239-250）Done-watch 600s 循环因 `kill -0` 失败提前 break → FATAL "no Done in 600s"（实为 4m15s 早死，非 600s 到点）→ HOST_HANG_ABORT
- 机器：**2 核 / 4041MB RAM / 无 swap**；JVM -Xmx2200m+Metaspace 768m；探测相 71 舱重映射（TinyRemapper/ForgeSrgRemapper 4366 类链）与宿主 worldgen 并发 → RSS 2.6GB 顶格；并行修复引擎 javac 触发全局 OOM → 最大进程（宿主 java）被杀
- **Chunky 1.3.146 排除**：bukkit 舱 14:51:09 才 onEnable（0% 已持续 73s）；同批 R09（Done 170.85s）/R14（Done 142.9s）Chunky 均 FUNCTIONAL_VERIFIED 且到达 Done——非确定性资源竞争，非 mod 世界生成阻塞；第三方 mixin 配置经 MixinConflictGuard MIXIN-SKIP/未匹配宿主混淆类名（全日志零 "Mixing ... from <thirdparty>" 宿主类织入），排除 mixin 毒化宿主 worldgen 路径

根因链：2C/4G 无 swap 沙箱 × 探测相重映射内存峰值 × 并行 javac → 全局 OOM SIGKILL 宿主 JVM（spawn 0% = GC/CPU 饥饿表象）→ harness 以进程死亡提前 FATAL → 误读为"600s spawn 卡死"。

## 修复（NexusKernel 看门狗/隔离段，R8-11）

1. HOST-RESOURCE-WATCHDOG 守护线程（nexus-hostgen-watchdog，随探测相起止）：每 15s 采样 heap 占用 + /proc/meminfo MemAvailable；越线（heap≥90% 或 OS 可用<400MB）→ `NEXUS-RESOURCE-WARN` 结果行 + 探测节流置位；连续 2 拍 → 一次性 `NEXUS-RESOURCE-DIAG` 全线程栈 dump（复发即有证据，不再静默死）
2. hostResourceGate()：runProbes 隔离舱工件循环头检查节流标志，置位时最多让出 4×750ms（健康轮次零开销）
3. 语义零改动：探测判定/verdict/报告不动；节流只影响探测相工件间调度

## 验证（完成）

- 全量编译（javac JDK21，-sourcepath src 全依赖闭包，31 jar classpath）：EXIT=0，NexusKernel.class 产出（改动前同命令基线亦 EXIT=0——无预存损伤）
- 纯 JVM 冒烟 6 断言 ALL PASS（/home/z/r811_smoke，非真实游戏）：
  1. osMemAvailableMb=2918MB（/proc/meminfo 实读）
  2. gate 快路径 0ms（健康轮次零开销）
  3. gate 节流路径 3013ms（4×750ms 有界让出，无异常）
  4. dumpAllThreadsOnce：DIAG 头行+线程行+25 帧全产出（lock/lockName 可见）
  5. 看门狗生命周期：启动存活→PROBES_LIVE 清零+interrupt→5s 内退场
  6. 健康路径 0 条 NEXUS-RESOURCE-WARN（不污染轮次日志/harness grep 面）
- 名称冲突检查：PROBES_LIVE/probeThrottleEngaged 等新符号仅 NexusKernel 内，无跨文件撞名
- 纪律遵守：未 git/未真实游戏/未 build.sh；仅动 NexusKernel 看门狗/探测隔离段 + 本进度文件

## 结论与建议（转主代理）

- R04 应归类 **HOST_OOM_KILL_ABORT**（非 mod 世界生成阻塞、非 harness 自灭）：建议台账与 HOST_HANG_ABORT 分列；Chunky/c2me/lithium 等均无嫌疑（同批 R09/R14 达 Done）
- 复发面：修复引擎 javac 与服务端 JVM 并发是常态 → 看门狗 WARN/DIAG 行 + 节流已上线，下轮若再 FATAL 可直接从 run.out NEXUS-RESOURCE-* 行定案，不必再靠 dmesg 反推
- 深修建议（下轮派发）：① 主控在 [4/8] 与 [5/8] 间通知修复引擎暂停编译（资源互斥窗口）；② server JVM -Xmx 降至 ~1.6G（2C/4G 沙箱下 2200m+768m metaspace 无裕量）；③ forge awaitLifecycle(240s) 与宿主 spawn 的交互可在 R04 形态复发时用 DIAG dump 验证
