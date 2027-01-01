# Round 9 派发清单报表 — 混沌 v9.6 十六轮终局台账 + 残余 FAILED 家族聚类（R8-15 / SA-8.15）

> 生成：2027-01-01 15:45 UTC · 数据源：/tmp/chaos_master.log（引擎 14:43:01Z 重启，
> 16 轮 14:44-15:27 跑完，R04 1.18.2 no-done 中止，终局 15:27:13Z COMPLETE）+
> results/round_{1..16}/ 归档（verify.txt / nexus-loader.log / nexus-report.json /
> gui/gui.out）+ dist/ mtime 勘验 + results/master_v95_full.log（v95 基线）。
> 工具：/tmp/r815_agg.py（只读聚合）。全程只读盯梢——未 pkill / 未重跑 / 未 git。

## 0. 终局完成态（16 轮全量台账：每轮 F/L/X/S + FAILED 家族分布）

| 轮 | host | FIN 时间 | 主控行 F/L/X/T | 槽级 F/L/X/S | FAILED 家族分布（逐槽诊断归类） |
|---|---|---|---|---|---|
| R01 | 1.21.1 | 14:44:28Z | 8/35/30/73 | 5/35/30/3 | A×11 · D×4 · C×3 · B×3 · E×3 · H×2 · F×2 · G×1 · jei×1 |
| R02 | 24w06a | 14:45:54Z | 8/29/36/73 | 5/29/36/3 | 恒定核 29 + Clumps×5 + worldedit×2（24w06a obf 面，详见 §1 host 注） |
| R03 | 1.16.5 | 14:48:35Z | 8/35/30/73 | 5/35/30/3 | 恒定核 29 + fixture-autocontent×1（1.16.5 无 1.20+ 内容） |
| R04 | 1.18.2 | **ABORTED** | 无 verdict 表 | 无（主控记 0 行） | `FATAL: server did not reach Done in 600s`——spawn area 0% 卡死（14:50-14:53）；探测相此前健康；非 harness 自灭 |
| R05 | 1.20.4 | 14:58:15Z | 8/36/29/73 | 5/36/29/3 | 恰为恒定核 29（host 相关零失败） |
| R06 | 1.21.1 | 15:02:21Z | 8/35/30/73 | 5/35/30/3 | 同 R01 形态 |
| R07 | 24w06a | 15:03:45Z | 8/34/31/73 | 5/34/31/3 | 恒定核 29 + worldedit×2；**Clumps×5 自学复活**（GAP-LEARNED，见 §1） |
| R08 | 1.16.5 | 15:10:07Z | 8/35/30/73 | 5/35/30/3 | 同 R03 形态 |
| R09 | 1.18.2 | 15:12:13Z | 8/35/30/73 | 5/35/30/3 | 恒定核 29 + fixture-autocontent×1（R04 同 host 却 FIN——R04 卡死系 transient） |
| R10 | 1.20.4 | 15:15:59Z | 8/36/29/73 | 5/36/29/3 | 同 R05 形态 |
| R11 | 1.21.1 | 15:17:18Z | 8/35/30/73 | 5/35/30/3 | 同 R01 形态 |
| R12 | 24w06a | 15:18:43Z | 8/34/31/73 | 5/34/31/3 | 同 R07 形态（Clumps 保持 LOADED） |
| R13 | 1.16.5 | 15:20:36Z | 8/35/30/73 | 5/35/30/3 | 同 R03 形态 |
| R14 | 1.18.2 | 15:22:25Z | 8/35/30/73 | 5/35/30/3 | 同 R09 形态 |
| R15 | 1.20.4 | 15:25:39Z | 8/36/29/73 | 5/36/29/3 | 恒定核 29；**GUI 探针 6 记失败**（gui-harness-rc=1 + 4 marker 缺失——dist 重建竞态，见 §1） |
| R16 | 1.21.1 | 15:27:03Z | 11/35/27/73 | **8**/35/27/3 | 恒定核 29 − LuckPerms×3（**E 簇翻绿**，15:25 dist 重建后引擎）+ jei×1 |

**终局计数**：TOTAL FUNCTIONAL 123 / LOADED 598 / FAILED 452 / ROWS 1095（R04 无行）。
口径注记（防同比误读）：① v9.6 起 NEXUS_LOADED 槽计 LOADED，v95 计 FUNCTIONAL——主控
LOADED 598 系 NEXUS_LOADED 520 + FV 78 双计口径；真值 FV78+S45+LOADED520+FAILED452=1095。
② 主控行 FUNCTIONAL=FUNCTIONAL_VERIFIED+SANDBOXED（v95 同口径 F39=FV+S+NL）。
③ **v95 同比**：v95 口径 v9.6 等效 FUNCTIONAL = 123+520 = **643**/1095（58.7%）vs 基线
610/1168（52.2%）→ **+6.5pp、按轮均 +4 槽**（1.21.1 头对头：F43 vs F39 / X30 vs X34）；
FAILED 452 vs 558 → **-106（-19%）**；归一化后 -6.5pp。④ R16 已在 LuckPerms 修复后的
引擎上（预期后续轮 F+3/X-3，待净跑确认）。

**三家族消失验证复核（PASS）**：ichunutil Logger.createLogger /
ForgeRegistries.SOUND_EVENTS / NetworkRegistry.newEventChannel 三签名在全 16 轮
FAILED 诊断行 **零命中**（loader 日志中仅 BehaviorProbe/DependencyMount 探测面出现，
即"桩未挂载"的缺席确认语义）。V9.5/V9.6 修复证据闭环，R8 期定案维持。

## 1. 残余 FAILED 家族聚类（15 轮 ×~29-31 槽 = 452 槽次）

| 簇 | 槽位（数/轮） | 15 轮槽次 | 根因签名（NEXUS-MOD 诊断） | 状态 |
|---|---|---|---|---|
| A 无 entrypoint | starlight / ferritecore×2 / lazydfu / entityculling / dynamic-fps / sodium×2 / qfapi / fixture-sharedlib×2（11） | **165** | `no entrypoint in metadata (recognized, isolated)` → RECOGNIZED_ISOLATED 直判 FAILED | 恒定，最大收益面 |
| D balm+waystones 耦合 | balm-forge / balm-neoforge / waystones-forge / waystones-neoforge（4） | 60 | SRG_MEMBER 桩缺口 `yt.m_135827_`/`ad.m_214686_` + balm-neo `VerifyError BlockCapability`（R8-7 承接中） | 恒定 |
| B VerifyError/ITE | TConstruct / Mekanism×2（3） | 45 | lambda 返回类型 `Bad return type` + BootstrapMethodError | 恒定 |
| C create 族 | create-1.20.1 / create-1.21.1 / create-aeronautics（3） | 45 | registrate IllegalAccess / ModelBuilder VerifyError / `no @Mod annotated class` | 恒定 |
| E LuckPerms | LuckPerms×3（3） | 42 | `NCDFE net/kyori/adventure/text/Component` | **R16 翻绿**（dist 15:25 重建后 FUNCTIONAL_VERIFIED onEnable executed） |
| H 单点 | supplementaries / slimefun（2） | 30 | platform 内部类 NCDFE / BukkitKernel ITE | 恒定 |
| F carpet | carpet×2（2） | 30 | `ClassFormatError: Duplicate method name "T"` | 恒定 |
| G Morph | Morph-1.16.5（1） | 15 | `CNFE me.ichun.mods.morph.common.Morph$1`（bay 合成类不可见；非 v95 三签名面） | 恒定 |
| HOST jei@1.21.1 | jei（1×4 轮） | 4 | 1.21.1 构造 ITE（1.16.5/24w06a/1.20.4 均 LOADED） | host 相关 |
| HOST worldedit@24w06a | worldedit-bukkit×2×3 轮 | 6 | IllegalStateException（snapshot obf 面） | host 相关 |
| HOST fixture-autocontent | 1×5 轮 | 5 | `missing content: minecraft:cherry_log`——1.16.5/1.18.2 均无 1.20+ 内容，版本门控缺失 | host 相关 |
| HOST Clumps@24w06a | ×5 仅 R02 | 5 | `NCDFE: bow`——**R07 起自学复活**（GAP-LEARNED 桥记忆化跨轮持久），v95 期两段 SRG 链已闭环 | 已自愈 |
| 记账 R04 | 整轮 73 | — | 1.18.2 spawn 卡死（transient：R09/R14 同 host FIN） | host-face |
| 记账 R15 GUI | gui 探针 | — | `CNFE nexus.load.ClientHarness`（gui.out）——**dist 15:24:42-15:25:29 重建撞 R15 [8/8] GUI 相**，R16 同探针全绿 → 非代码回归，构建竞态 | 工程面 |

## 2. Round 9 派发清单（16 子代理任务建议表，主代理可直接采用）

| # | 任务 | 目标槽位族 | 攻坚点 | 预期收益 |
|---|---|---|---|---|
| R9-1 | Fabric 无 entrypoint 族复活 | A 簇 11 槽 | R8-1 承接：fabric.mod.json entrypoints 解析面 + mixin-only 装载语义（RECOGNIZED_ISOLATED→隔离探测） | **11 槽/轮** |
| R9-2 | balm+waystones 构造链 | D 簇 4 槽 | R8-7 承接：SRG_MEMBER 缺口补齐 + balm-neo BlockCapability 桥 | 4 槽/轮 |
| R9-3 | VerifyError/ITE 翻译桥 | B 簇 3 槽 | R8-6 承接：lambda 返回类型 + BootstrapMethod 桥方法生成 | 3 槽/轮 |
| R9-4 | create 族跨 loader 面 | C 簇 3 槽 | R8-4/5 承接：registrate 访问桥 + aeronautics bundled entry 定位 | 3 槽/轮 |
| R9-5 | LuckPerms 修复净跑复验 | E 簇 3 槽 | **仅 R16 单轮证据**（dist 15:25 重建后翻绿）——Round 9 混沌净跑全 host 复验 + adventure 注入面归档 | 3 槽/轮（确认后） |
| R9-6 | supplementaries platform 内部类 | H 簇 1 槽 | R8-8 承接：jar 条目 vs 重映射丢失面 | 1 槽/轮 |
| R9-7 | slimefun BukkitKernel ITE | H 簇 1 槽 | R8-10 承接：loadPlugin 反射构造根因 | 1 槽/轮 |
| R9-8 | carpet ClassFormatError 根修 | F 簇 2 槽 | R8-2 承接：defineThroughPipeline 桥接类去重 | 2 槽/轮 |
| R9-9 | Morph$1 匿名内部类 bay 可见性 | G 簇 1 槽 | R8-9 承接：合成类名提取/合成关系桥 | 1 槽/轮 |
| R9-10 | jei@1.21.1 个体差异 | HOST 1 槽 | R8-12 承接：newEventChannel 已消失但 1.21.1 构造仍 ITE | 1 槽/轮（1.21.1） |
| R9-11 | worldedit-bukkit@24w06a | HOST 2 槽 | R8-14 承接：snapshot obf IllegalStateException | 2 槽/轮（24w06a） |
| R9-12 | fixture-autocontent 版本门控 | HOST 1 槽 | R8-15 承接：探针按 host 版本门控（1.16.5+1.18.2 双 host 在案） | 1 槽/轮（<1.20 host） |
| R9-13 | Clumps GAP-LEARNED 自愈机制归档 | HOST 5 槽（R02） | 自学桥跨轮持久化机制勘验（persistedDecisions）——固化 v95→v9.6 自愈证据 + 移植到 worldedit@24w06a | 2 槽/轮潜在 |
| R9-14 | R04 1.18.2 spawn 卡死排查 | 记账面 | transient（R09/R14 同 host FIN）：加 600s 分级记账 HOST_HANG_ABORT + 复现条件（冷世界生成/资源竞争） | R04 整轮记账 |
| R9-15 | dist 重建与混沌互斥锁 | 工程面 | R15 GUI CNFE 根因=构建竞态：构建期 dist 只读快照/文件锁，杜绝 mid-run 引擎漂移（R16 数据有效性也系于此） | 数据有效性 |
| R9-16 | R9 持续盯梢 + 台账 + 口径统一 | 记账面 | 沿用本表 §0 格式；F/L 口径注记（v95 NEXUS_LOADED→FUNCTIONAL vs v9.6→LOADED）；v95 610/558 同比回填 | 记账面 |

## 3. REQUESTS（转主代理）

1. **混沌 16 轮终局达成**：主控 COMPLETE（15:27:13Z），mod 面 15 轮高度稳定（恒定核
   29±host 波动）；6 条 FAILURES 全为 host/工程面（R04 no-done + R15 GUI 竞态），建议
   与 mod 面 FAILED 分列记账。
2. **E 簇（LuckPerms×3）疑似已修**：dist 15:25 重建后 R16 首轮即翻绿（FUNCTIONAL_VERIFIED）；
   请 R9-5 净跑确认后核销 R8-3，并把"重建撞车"事件写进 R9-15 工程面任务。
3. A 簇仍是最大稳定收益面（165 槽次/15 轮），R9-1 首派建议不变。
4. **三家族消失终局定案**：16/16 轮 FAILED 诊断零命中，R7-11/12/15/16 核销建议维持；
   G 簇 Morph$1 CNFE 与 v95 ichunutil 签名不同源（合成类可见性），勿混淆。
5. v95 同比（口径统一后）：等效 FUNCTIONAL +6.5pp / FAILED -19%——建议写入
   CHANGELOG 作为 V9.6 终局量化证据；R16 引擎（LuckPerms 修复版）数据需在 R9
   净跑中复现后方可并入基线。
