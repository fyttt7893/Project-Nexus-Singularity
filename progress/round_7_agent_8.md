# Round 7 Agent 8 — R7-8 混沌盯梢 + v95 同比回填（R7-11/R7-16 承接）

- Task ID: R7-8（执行 round7_plan R7-11 修复后复跑盯梢 + R7-16 对照回填）
- Agent: SA-7.8
- Started: 2027-01-01 14:50 UTC / Finished: 15:01 UTC
- STATUS: DONE
- 纪律：全程只读盯梢（未 pkill / 未重跑 / 未动归档 / 无 git / 无真实游戏启动）。

## TASK
1. 盯梢 8-10 拍（60s 间隔）：每轮完成态（F/L/X/S + FAILED 家族分布）。
2. v95 同比表：R01 新旧逐格（F/L/X/S）+ 三家族消失验证。
3. 回填 results/round7_dispatch_plan.md §0（实测值 + 时间戳）。
4. Round 8 派发清单 16 任务表 → results/round8_dispatch_plan.md。

## 盯梢台账（10 拍，14:50:41-14:59:42Z，/tmp/chaos_master.log）

| 拍 | 时刻 | 日志行数 | 观测 |
|---|---|---|---|
| 1-3 | 14:50-14:52 | 359 | R01/R02/R03 已 FIN；R04(1.18.2) [5/8] |
| 4 | 14:53:41 | 393 | **R04 FATAL：server did not reach Done（spawn area 0% 卡死）→ 整轮中止无 verdict 表**；R05(1.20.4) 启动 |
| 5-9 | 14:54-14:58 | 397→424 | R05 [5/8]→[6/8] 探测推进 |
| 10 | 14:59:42 | 509 | **R05 FIN：F8/L36/X29/T73**（恰=恒定核心 29 槽）；R06(1.21.1) [5/8] 在跑 |

完成态（主控行 F/L/X/T；槽级 F/L/X/S）：R01(1.21.1,14:44) 8/35/30/73（5/35/30/3）；
R02(24w06a,14:46) 8/29/36/73（5/29/36/3）；R03(1.16.5,14:49) 8/35/30/73（5/35/30/3）；
R04(1.18.2) **ABORTED**（探测相健康 loaded=40/total=71，服务端 spawn 卡死非
harness 面）；R05(1.20.4,14:59) 8/36/29/73（5/36/29/3）。FAILED 家族分布逐轮见
results/round8_dispatch_plan.md §0（NO_ENTRYPOINT×11 恒定；NCDFE 7-12 波动）。

## v95 同比（R01 host=1.21.1，逐格）

| 维度 | v95 基线 | 修复后实测（14:44:04Z 归档） |
|---|---|---|
| F（主控口径，含 S 并计） | 39 | 8（槽级 FUNCTIONAL_VERIFIED 5 + SANDBOXED 3） |
| L | 0（31 NEXUS_LOADED 计入 F39） | 35（31 存量 + 4 新修复） |
| X | 34 | 30 |
| S | 3 | 3 |
| 装载成功面 | 36（+S=39） | 40（+S=43） |
| probes / NEXUS-MOD 行 / report | 1 / 73 / 有 | 1（~26s）/ 73 / 有（133KB） |

口径注：v95 NEXUS_LOADED 计 FUNCTIONAL，v9.6 计 LOADED——F+L 合并同比 39→43。
34→30 的 4 槽 = PortalGun×2 + Morph-1.12.2 + fixture-autocontent（前 3 = iChun 家族）。

## 三家族消失验证（PASS，零命中）

- 新 R01/R02/R03 FAILED 逐槽 NEXUS-MOD 诊断 grep `Logger.createLogger` /
  `ForgeRegistries.SOUND_EVENTS` / `NetworkRegistry.newEventChannel`：**零命中**。
- 全归档仅 3 处 `Logger.createLogger` = BehaviorProbe INFO 成功调用证据
  （Morph-1.12.2/PortalGun-1.10.2/PortalGun-1.12.2——即复活槽位的正向证明）。
- SOUND_EVENTS / newEventChannel 全树零出现。

## 产出文件

1. results/round7_dispatch_plan.md §0 对照表回填（三列：v95 基线 / 自灭轮 / 修复后实测 + 时间戳）✅
2. results/round8_dispatch_plan.md 新建（完成态表 + 恒定核心 29 槽 8 簇聚类 + R8-1..R8-16 16 任务表 + REQUESTS）✅
3. 本进度文件 ✅

## REQUESTS

1. 三家族消失已定案（R01-R03 FAILED 零命中）——建议核销 round7_plan R7-11/R7-12/R7-15/R7-16 的验证面。
2. **R04（host=1.18.2）整轮中止为新失败模式**（服务端 spawn 卡死，探测相健康）——建议总记账单列 HOST_HANG_ABORT，勿与 FAILED/HARNESS-WIPEOUT 混计（round8 R8-11）。
3. R8-1（无 entrypoint A 簇 11 槽/轮）为下轮最大稳定收益面，建议首派。
4. F/L 计数口径（v95 NEXUS_LOADED→FUNCTIONAL vs v9.6→LOADED）在一切汇总报表需统一标注，防同比误读。
5. R06+ 后续轮次沿用 /tmp/chaos_master.log 只读盯梢；R06 host=1.21.1 预计复现 R01 形态（jei 或再失败）。
