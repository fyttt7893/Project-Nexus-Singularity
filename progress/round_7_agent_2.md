# Round 7 — Agent 2 (SA-7.2) acceptance_v8 第 13 门：kernel 扫描端到端（Task ID R7-2）

- Task ID: R7-2（round7_plan R7-3 / results/round7_dispatch_plan.md §R7-3）
- STATUS: IN_PROGRESS（建档 2027-01-01 14:55 UTC）
- 名下文件: scripts/acceptance_v8.sh（唯一改动面；禁 git / 禁真实游戏——验收 harness 复跑允许）
- 背景: R6-13 事故——premain 崩溃（NCDFE nexus/core/Ecosystem）时 acceptance_v8 12/12
  照样全过：12 门全不触 mod 扫描路径（栈埋 results/round_1/run.out:110 stderr 混排）。

## 任务
1. acceptance_v8.sh 加第 13 门 [5c] kernel-scan：mods/ 预置 1 个轻量 fixture
   （dist/fixtures/fixture-dropin.jar，历史 NEXUS-MOD 行产出稳定），断言 NEXUS-MOD
   行 ≥1 + nexus-report.json 存在且可解析；premain 崩溃场景该门必 FAIL（盲区补齐）。
2. 失败诊断：NEXUS-MOD=0 时给 premain 栈定位提示 + tail run.out（run.out:110 教训）。
3. 复跑全验收（13 门）记录结果；若与混沌嵌套冲突（端口/竞态）则只做静态改造并写明
   主代理集成后复跑。
4. bash -n + 干跑验证。

## Work Log
- [14:55] 建档。已读 acceptance_v8.sh 全文（12 门清点：F7×5 + F11 + F12×2 + presence +
  负面×2 + F10）与 gate_literals.sh 契约；确认 NEXUS-MOD 输出来源 NexusKernel.java:192/
  277/444/487，报告落点 nexus.home($ROOT)/nexus-report.json（JsonReport，artifacts 列表）。
- [14:55] 关键运行面事实：当前混沌主线在跑（master_test_runner_v8.sh pid 18224，14:43 启动，
  ROUND 05/16，服务端 JVM pid 21523 占 25565；同 -Dnexus.home=$ROOT 共享
  mods/plugins/nexus-report.json）→ 并发复跑会撞端口 + rm -rf server/world 会毁在跑轮次。
  处置：按任务纪律 3 只做静态改造 + 离线重放验证，复跑移交主代理（见 REQUESTS）。
  （另证：本轮混沌 R01 已有 NEXUS-MOD 71 行 = R7-1 Ecosystem 白名单修复已生效。）
- [14:5x] 改造落地（详见下），bash -n 通过。
- [14:5x] 离线重放验证：PASS 路（真实 round 产物 71 NEXUS-MOD + report 可解析）与
  FAIL 路（R6-13 premain 崩溃形态合成 run.out，栈位于 :110）均按预期走通。结果见下。

## 改动清单（scripts/acceptance_v8.sh）
1. 头注 + 第 13 门字面量单点定义（LIT_NEXUS_MOD_PREFIX='NEXUS-MOD ' /
   LIT_PREMAIN_FAILED='premain failed'；KERNEL_SCAN_WAIT_ITERS=30×2s 预算，可环境变量放大）。
2. [2] 段：mods/ 清场（rm -f mods/*.jar plugins/*.jar，与 run_round.sh 每轮清场同构、
   对混沌状态幂等）+ FATAL 缺 fixture 防护 + 预置 fixture-dropin.jar。
3. [5c] 段（F10 之后、[6] 停服之前——nexus-probes 为 daemon 线程，须在宿主 JVM 被
   pkill 前断言）：等待循环（NEXUS-MOD≥1 且报告出现即早退）→ 门级判定 PASS/FAIL
   （B+1 单门计数）→ FAIL 诊断：期望 vs 实际 + premain 栈定位（grep -nF 'premain
   failed' / 'Caused by:' + run.out:110 位型提示）+ tail run.out + 复制可用 diag 命令。
4. [6] 段归档：cp 名单 + nexus-report.json。

## 验证结果
- bash -n：通过。
- 干跑（离线重放，不触 25565）：PASS 路 = 第 13 门按真实产物判 PASS（NEXUS-MOD x71，
  report JSON-OK artifacts=73）；FAIL 路 = R6-13 premain 崩溃形态（合成 run.out 栈在
  :110）判 FAIL 且诊断正确指向 premain failed/Caused by 行号 + tail。
- 全验收 13 门复跑：**本轮未执行**（混沌主线 ROUND 05/16 在跑，25565 被占 + 共享
  nexus.home 运行态互斥）——按任务纪律 3 处置为静态交付，见 REQUESTS。

## REQUESTS
1. 主代理：混沌主线收尾后复跑 `bash scripts/acceptance_v8.sh 1.21.1`——预期 13/13
   （PASS=13 FAIL=0），并在 results/acceptance_v8/ 归档 nexus-report.json。
2. 主代理（可选）：LIT_NEXUS_MOD_PREFIX / LIT_PREMAIN_FAILED 晋升进
   scripts/gate_literals.sh 契约（本代理名下文件仅 acceptance_v8.sh，已按契约格式
   在文件内单点定义 + 全 grep -F 固定串匹配，晋升为纯搬移）。
3. 混沌面镜像：master_test_runner_v8.sh 侧 R7-3 早停已同向覆盖 NEXUS-MOD=0 判定；
   若两处字面量将来分叉，以 gate_literals.sh（REQUEST #2 落地后）为单一来源。
