# Round 8 派发清单报表 — 修复后混沌 R01-R03 家族聚类（R7-8 / SA-7.8）

> 生成：2027-01-01 15:01 UTC · 数据源：/tmp/chaos_master.log（修复引擎 14:43:01Z
> 重启，R01 14:44 / R02 14:46 / R03 14:49 / R05 14:59 FIN，R04 1.18.2 FATAL 中止，
> R06 1.21.1 进行中）+ results/round_{1,2,3,5}/ 归档（verify.txt /
> nexus-loader.log / nexus-report.json，逐槽 NEXUS-MOD 诊断行）+
> logs/round_04_run.out（R04 探测相）+ results/master_v95_full.log（基线）。
> 工具：/tmp/r78_analyze.py（只读解析）。全程只读盯梢——未 pkill / 未重跑 / 未动归档。
> 前置：R7-1 白名单修复生效——三签名（ichunutil Logger.createLogger /
> ForgeRegistries.SOUND_EVENTS / NetworkRegistry.newEventChannel）在新 FAILED
> 诊断中 **零命中**（三家族消失验证 PASS，详见 round7_dispatch_plan.md §0 回填）。

## 0. 修复后完成态（每轮 F/L/X/S + FAILED 家族分布）

| 轮 | host | FIN 时间 | 主控 F/L/X/T | 槽级 F/L/X/S | FAILED 家族（逐槽诊断归类） |
|---|---|---|---|---|---|
| R01 | 1.21.1 | 14:44:04Z | 8/35/30/73 | 5/35/30/3 | NSME×1 · NCDFE×7 · NO_ENTRYPOINT×11 · OTHER×11（+jei host 相关） |
| R02 | 24w06a | 14:46:xx | 8/29/36/73 | 5/29/36/3 | NSME×3 · NCDFE×12 · NO_ENTRYPOINT×11 · OTHER×10（+Clumps×4/worldedit×2 host 相关） |
| R03 | 1.16.5 | 14:49:xx | 8/35/30/73 | 5/35/30/3 | NSME×3 · NCDFE×8 · NO_ENTRYPOINT×11 · OTHER×8（+fixture-autocontent host 相关） |
| R04 | 1.18.2 | **ABORTED**（FATAL） | 无 verdict 表（主控记账 R04=0） | 探测相已完成（run.out 14:51:45）：total=71 loaded=40 probed=17 recognized=14 | `FATAL: server did not reach Done in 600s`——服务端卡死在 `Preparing spawn area: 0%`（worker 日志 14:53:04-18 连续 0%），主控奔 R05；非 harness 自灭（探测链健康） |
| R05 | 1.20.4 | 14:59:xx | 8/36/29/73 | 5/36/29/3 | 恰为 §1 恒定核心 29 槽（jei 在 1.20.4 LOADED） |
| R06 | 1.21.1 | 盯梢窗口外（15:00 时 [5/8]） | — | — | — |

口径注：主控行 FUNCTIONAL=8 系 FUNCTIONAL_VERIFIED 5 + SANDBOXED 3 并计
（v95 同口径 F39=36+3）；v9.6 起 NEXUS_LOADED 槽计 LOADED（v95 计 FUNCTIONAL）。
三轮恒定核心 FAILED 29 槽（R05 1.20.4 精确复现）+ host 相关 7 槽波动（jei@1.21.1、Clumps×4+worldedit×2@24w06a、fixture-autocontent@1.16.5）+ R04 整轮中止（1.18.2 服务端 spawn 卡死，非模组记账面失败）。R03 RCON `nexus-verify` 空响应（1.16.5 独有，观测项）。

**深因补强（R04 run.out 14:51:45 逐槽诊断，比 R01-R03 ITE(null) 截断更完整）**：balm-forge=`NSME yt.m_135827_()`（SRG_MEMBER 桩缺口）；waystones-forge=`NSME ad.m_214686_(List)`（同 SRG_MEMBER 面）；balm-neoforge=`VerifyError BlockCapability→BaseCapability`；waystones-neoforge=`VerifyError NeoForgeBalmNetworking rf→ICommonPacketListener`；create-1.20.1=`IncompatibleClassChangeError Lazy.of must be Methodref`（触发 NSME-BRIDGE-GAP-LEARNED forge-lazy-of 预定义自学习）。

## 1. FAILED 家族聚类（恒定核心 29 槽，R01/R02/R03/R05 四轮在案）

| 簇 | 槽位（数） | 根因签名（NEXUS-MOD 诊断） |
|---|---|---|
| A 无 entrypoint | starlight / ferritecore×2 / lazydfu / entityculling / dynamic-fps / sodium×2 / qfapi / fixture-sharedlib×2（11） | `no entrypoint in metadata (recognized, isolated)` → RECOGNIZED_ISOLATED 记 FAILED |
| B VerifyError/ITE | TConstruct-1.16.5 / Mekanism-1.20.1 / Mekanism-1.21.1 / balm-neoforge-1.21.1（4） | `VerifyError: Bad return type`（slimeknights/mekanism lambda）/ `Bad type on operand stack`（net/blay capabilities 面）/ Mekanism-1.21.1 ITE |
| C create 族 | create-1.20.1 / create-1.21.1 / create-aeronautics（3） | 1.20.1=`IncompatibleClassChangeError Lazy.of must be Methodref`+`IllegalAccessError AbstractRegistrate→private ctb.i`（registrate 跨 loader + Lazy.of 桩面，R6 记忆化桩已触发 GAP-LEARNED）；1.21.1=`VerifyError ModelBuilder→ModelFile`；aero=`no @Mod annotated class` |
| D waystones+balm 耦合 | waystones-forge / balm-forge / waystones-neoforge（3） | R04 实栈：forge 侧=`NSME yt.m_135827_()`/`ad.m_214686_`（SRG_MEMBER 桩缺口）；neoforge 侧=balm `VerifyError BlockCapability→BaseCapability`+waystones `VerifyError NeoForgeBalmNetworking`（R6-13 stage 修复后仍存构造链缺口） |
| E LuckPerms | LuckPerms×3（1.18.2/1.20.4/1.21.1）（3） | `NoClassDefFoundError: net/kyori/adventure/text/Component`（库依赖缺失） |
| F fabric-carpet | carpet-1.16.5 / carpet-1.20（2） | `ClassFormatError: Duplicate method name "T"`（MinecraftServer 类定义管线） |
| G iChun 残余 | Morph-1.16.5（1） | `ClassNotFoundException: me.ichun.mods.morph.common.Morph$1`（匿名内部类 bay 内不可见） |
| H 单点 | supplementaries（platform 内部类 NCDFE）/ slimefun（BukkitKernel ITE）（2） | 各异 |

host 相关：jei@R01（ITE，v95 期 newEventChannel NSME 已消失）；Clumps×4@R02
（24w06a obf `NCDFE: bow`）；worldedit-bukkit×2@R02（IllegalStateException）；
fixture-autocontent@R03（`missing content: minecraft:cherry_log`——1.16.5 无 1.20+ 内容，版本门控缺失）。

## 2. Round 8 派发清单（16 子代理任务建议表，主代理可直接采用）

| # | 任务 | 目标槽位族 | 攻坚点 | 预期收益槽数 |
|---|---|---|---|---|
| R8-1 | Fabric 无 entrypoint 族复活 | A 簇 11 槽 | fabric.mod.json `entrypoints` 解析面（main/client/server 键 + mixin-only 模组装载路径）：RECOGNIZED_ISOLATED→隔离探测而非直判 FAILED；sodium/starlight 等 mixin 型模组的无入口装载语义 | **11 槽/轮** |
| R8-2 | carpet ClassFormatError 根修 | F 簇 2 槽 | 1.16.5 `net/minecraft/server/MinecraftServer` 经 NexusClassLoader.defineThroughPipeline 产出 `Duplicate method name "T"`——桥接类生成去重（对 v95 双段 SRG 链勘验） | 2 槽 |
| R8-3 | LuckPerms adventure 库注入 | E 簇 3 槽 | `net.kyori.adventure.*` 三方库 jar 检测/注入（LuckPerms bundled 或宿主 paper 侧提供；R6-14 BUKKIT_API 30 项清单承接） | 3 槽 |
| R8-4 | create-1.20.1 registrate 跨 loader 访问桥 | C 簇 1.20.1 | `IllegalAccessError`：unnamed module 间 private 字段 `ctb.i` 访问——桥接 setAccessible / 同 loader 归并策略 | 1 槽 |
| R8-5 | create-1.21.1/aeronautics neoforge 面 | C 簇 2 槽 | 1.21.1 VerifyError（com/simibubi 段）+ aeronautics `no @Mod annotated class`（bundled 结构 entry 类定位） | 2 槽 |
| R8-6 | VerifyError/ITE 翻译桥 | B 簇 4 槽 | lambda 返回类型跨版本适配（FullCanteenItemPredicate→cs 等）+ capabilities 继承链（BlockCapability/ModelBuilder）：javap 定形 + 桥方法生成 | 4 槽 |
| R8-7 | waystones+balm 构造链深挖 | D 簇 3 槽 | R04 实栈已定位 SRG_MEMBER 缺口（`yt.m_135827_`/`ad.m_214686_`）+ balm neoforge VE——桩缺口补齐 + 耦合同批复验（R6-13 承接） | 3 槽 |
| R8-8 | supplementaries platform 内部类 | H 簇 1 槽 | `NCDFE platform/ReplaceRopeByConfigModifier`——@Mod 平台类字节缺失（jar 内条目 vs 重映射丢失面） | 1 槽 |
| R8-9 | Morph$1 匿名内部类 bay 可见性 | G 簇 1 槽 | `Morph$1` 合成类未入 bay 索引（`not in own jars, kernel chain, or host loader`）——合成类名提取/合成关系桥 | 1 槽 |
| R8-10 | slimefun BukkitKernel ITE | H 簇 1 槽 | `BukkitKernel.loadPlugin` 反射构造失败根因（MODLIB_API 面） | 1 槽 |
| R8-11 | R04 宿主 1.18.2 spawn 卡死排查 | 整轮 73 槽（R04 记账面） | 服务端 `Preparing spawn area: 0%` 卡死 → `FATAL did not reach Done in 600s`：64 槽混装下 1.18.2 世界生成阻塞主线程定位（Chunky-1.3.146@1.18.2 等嫌疑）；探测相健康（loaded=40）——非 harness 自灭，需区分记账（R7-8 分级承接） | R04 整轮 73 槽记账 |
| R8-12 | jei@1.21.1 残余 ITE | host 相关 1 槽 | newEventChannel NSME 已消失但 1.21.1 构造仍 ITE；1.16.5/24w06a 均 LOADED——1.21.1 个体差异面 | 1 槽 |
| R8-13 | Clumps@24w06a obf 缺类 | host 相关 4 槽 | `NCDFE: bow`——24w06a snapshot 官方 obf 命名漂移（v95 期已两段 SRG 链，需补 snapshot 段映射） | 4 槽 |
| R8-14 | worldedit-bukkit@R02 IllegalState | host 相关 2 槽 | 24w06a 上 `IllegalStateException`（R01 LOADED）——host 版本分支面 | 2 槽 |
| R8-15 | fixture-autocontent 版本门控 + R03 nexus-verify 空响应 | host 相关 1 槽 + 验证面 | cherry_log 为 1.20+ 内容：fixture 探针按 host 版本门控预期；1.16.5 RCON `nexus-verify` 空响应勘验（R01/R02 均 11/11） | 1 槽 + 观测面 |
| R8-16 | R04-R16 持续盯梢 + 家族台账 + 口径统一 | 记账面 | 每轮 F/L/X/S + 家族分布台账（沿用本表 §0 格式）；F/L 计数口径在汇总报表统一标注（v95 NEXUS_LOADED→FUNCTIONAL vs v9.6→LOADED，防止同比误读） | 记账面 |

## 3. REQUESTS（转主代理）

1. **三家族消失已定案**（R01-R03 FAILED 诊断零命中三签名）——V9.5/V9.6 修复证据
   闭环，R7-11/R7-12/R7-15/R7-16 相应核销建议通过。
2. A 簇（无 entrypoint 11 槽/轮）是最大稳定收益面（16 轮×11≈176 槽次记账），建议
   R8-1 为下轮首派。
3. ITE(null) 诊断截断仍影响 R01-R03/R05 归档（waystones/balm/jei/Morph/slimefun）——R7-6 栈可见化落地后以 R04 run.out 实栈为准回填家族台账。
4. **R04（1.18.2）整轮中止是新失败模式**：服务端 spawn 卡死（非 harness 自灭、非模组面）；建议主控在总记账中单列 "HOST_HANG_ABORT"，勿与 HARNESS-WIPEOUT/FAILED 混计。
5. R02 的 Clumps×4/worldedit×2 与 R03 的 fixture-autocontent/nexus-verify 空响应均为 host 版本相关——R8-13/14/15 可与 R8-16 台账合并派发。
6. 本轮盯梢窗口（14:50-15:00，10 拍）内 R05 FIN（F8/L36/X29，恰=恒定核心 29）、R06（1.21.1）[5/8] 在跑；后续代理沿用 /tmp/chaos_master.log 只读盯梢即可。
