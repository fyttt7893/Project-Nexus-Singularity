# R9-16 门禁巡检 + 文档 Round 8 完成态收尾（SA-9.16 | 2027-01-01）

- STATUS: DONE（16:12Z 定稿）
- 名下文件：scripts/code_review.sh（[4/7] WARN 复核归档机制扩展）、CHANGELOG.md
  （任务书写 docs/CHANGELOG.md——实体在仓库根，docs/ 仅含 inheritance/，沿 R8-16
  先例按实体路径落档）、progress/INDEX.md、本文件。tools/verify_docs.py 未动
  （漂移记录交主代理 R9 集成时同步）。
- 纪律：首步建进度文件；未 git / 未真实游戏 / 未 pkill / 未 build.sh / 未干扰混沌。

## ① 门禁巡检（bash scripts/code_review.sh，三拍全量记录）

**拍 1（16:01-16:03Z）：7/7 + [8][9][10] 全绿，exit 0**
- [1/7] 六类空壳 0；[2/7] TODO 0；[3/7] 方法体三类 0（files=7782，契约一致）
- [4/7] PASS——WARN 5 条（4 条 R2-15 复核在档 + 1 条新形态待复核：
  src/nexus/selftest/ResourceLocationBridgeSelfTest.java W1）
- [5/7] 14 @Mixin 目标可解析（mojmap=3/混淆表=10/src=1），5 mixins.json 双向完备
- [6/7] verify_docs checked=215 missing=0（= R8 集成值 30397/1584/25459/3354/7782）
- [7/7] coverage 100.000%（total=30397 = state 1584 + traced 25459 + handwritten
  3354，empty=0）
- [8] stub_eraser files=0；[9] 继承图自洽（classes=2199/extends=1387/implements=672/
  gaps=2584，cycles=0）；[10] 白名单闭包 ⊆ 白名单∪JDK（6 条目，WARN 3 条人工核
  不阻断）
- R8-16 遗留 REQUESTS #1（TranslationEngine RL 点名字面）已由 R8 集成修为
  RL_OWNER.replace——本拍 [4/7] TranslationEngine W1-OK 复核通过，闭环确认。

**拍 2（16:04Z，[4/7] WARN 复核归档后复跑）：7/7 + [8][9][10] 全绿，exit 0**
- 本代理名下改动：code_review.sh WARN_REVIEWED 表扩展（复核标记四元组化：
  期望形态/标记/复核代理/证据），新增第五条归档——
  **src/nexus/selftest/ResourceLocationBridgeSelfTest.java（W1，R9-16 复核）**：
  自测合成面——ClassWriter 生成合成 mod 形态 fixture 类（synth/RlPair、
  synth/RlArray，模拟 mod 侧 new ResourceLocation(...) 调用字节），
  engine.rewrite 改写对象 = 该合成 mod 字节（豁免 E2 语义，同 TranslationEngine
  改写面）；ClassReader（trace()）只读自测改写产物做指令断言不发射字节；MC
  斜杠字面 = fixture 构造引用（NEW/INVOKESPECIAL owner），非宿主 MC 字节改写
  目标。PASS 行改"5 条复核 OK 归档（R2-15/R9-16），0 条待复核"。
- 归属说明：该文件为 SA-8.12（R8-12）交付自测，R8 集成入树；本轮首次被巡检
  命中新形态 WARN，按门禁维护职责由本代理复核归档（无源码改动，仅门禁脚本
  复核表扩展——门禁面名下）。

**拍 3（16:11Z，R9 在途漂移态捕获）：[6/7] FAIL，exit 1**
- [1/7][2/7][3/7]（files=7784）[4/7][5/7][7/7] + [8][9][10] 全 PASS；
  仅 [6/7] FAIL——verify_docs checked=225 missing=8（全部为指标锚点漂移）。

### FAIL 处置
1. **[6/7] FAIL — 指标锚点在途漂移（记录不预改，主代理 R9 集成时回填）**：
   漂移值 30412/1584/25464/3364/7784（vs 集成值 30397/1584/25459/3354/7782；
   stateful 1584 未动）。成因 = R9 在途落码（16:05-16:11Z 树内实测 +2 新文件：
   SA-9.6 src/net/neoforged/neoforge/registries/DeferredRegister.java +
   DeferredHolder.java 行为化、SA-9.8
   src/net/minecraftforge/fml/common/event/FMLServerStoppedEvent.java 桩；另
   NsmeBridgeConsumption/TranslationEngine/ForgeEventBus/NexusKernel/
   NexusClassLoader 在途编辑）。非门禁 bug、非本任务名下可修违例——按沿例纪律
   （R8-16 同形态处置）：锚点维持 R8 集成值不预改，成员计数 Round 9 集成时
   重算回填。归属：SA-9.6/SA-9.8（在途域，非违例）。
2. **无 bukkit 域违例**：SA-9.7 名下 src/nexus/bukkit/BukkitKernel.java 在途
   编辑未触发任一门禁违例（拍 3 [1/7][2/7][3/7] 全 0）。
3. **无门禁 bug / 无 <6 行小违例需修**：三拍门禁自身行为全部正确。

## ② CHANGELOG.md v9.6 Round 8 完成态 + Round 9 进行中
- 头行：Round 1/2/3/4/5/6/7/8 完成，Round 9 进行中；调度行补 R8 集成
  （commit 71069b1a，**16/16 满编全绿零超时——v9.6 首个无接管/无回滚完整轮**）。
- 追加"状态：Round 8 完成（本段由 SA-9.16 入档）"条目：16 代理修复清单全量
  （SA-8.1 mixin-only 装载复活 / SA-8.2 BridgeMemberDedup / SA-8.3 adventure
  六件+P0#11 / SA-8.4 HostFieldBridge / SA-8.5 bundled @Mod 下钻+ModelBuilder
  归位 / SA-8.6 lambda areturn checkcast 桥 / SA-8.7 balm SRG 链+sidecar 实锤 /
  SA-8.8 neoforge LootModifier 桩 / SA-8.9 SYNTHETIC-PRELOAD / SA-8.10
  getClassLoader / SA-8.11 R04=HOST_OOM_KILL+看门狗 / SA-8.12 jei RL 工厂桥 /
  SA-8.13 hostLoader 遮蔽根修 / SA-8.14/15 worldedit+RCON+fixture 门控 /
  SA-8.15 终局台账+R9 派发表 / SA-8.16 巡检+R7 收尾）；
  **混沌终局量化**：等效 FUNCTIONAL 643/1095（58.7%）vs v95 610/1168（52.2%）
  = +6.5pp、FAILED -106（-19%）、三家族 16 轮零命中终局定案；门禁
  7/7+[8][9][10] 全绿 + 指标 30397/1584/25459/3354/7782（checked=215
  missing=0）；Round 9 进行中——混沌二轮（引擎 71069b1a，15:59:59Z）R01
  实测 F12/L45/X16/T73（vs 一轮 R01 F8/L35/X30，R8 修复兑现）。

## ③ progress/INDEX.md R8 终态 + R9 快照
- 头部横幅：R8 集成 commit 71069b1a 段（16/16 满编零超时 + 八簇清单 + 混沌
  终局 +6.5pp/-19%/三家族零命中）+ 混沌二轮快照（R01 F12/L45/X16）+ 消账
  基准树改 71069b1a（R7/R8 以 R9-16 复扫为准）。
- R8 表：16 行全部 IN_PROGRESS→DONE（各代理消账结论 + 残余开放项转 R9 承接方
  标注）；节标题改"终态，集成 commit 71069b1a"；终态注记（零超时零接管零回滚）。
- 新增 R9 节：快照 16 行（15 文件 IN_PROGRESS + SA-9.12 未建档标注 NOT_ON_FILE
  + SA-9.16 DONE）+ 快照注记（SA-9.7 BukkitKernel 独占域巡检口径）。
- REQUESTS 台账：新增"Round 8（已集成，commit 71069b1a）"节——R7 遗留消账
  （P0/adventure + [4/7] 点名字面）+ 本轮关键交付 + 仍开放项转 R9/主代理
  （R9-1..R9-9 承接面 + SA-8.3 越界新发现 JavaPlugin.getCommand 建议）。

## ④ tools/verify_docs.py 漂移记录（不改工具，记录交主代理）
- **集成值锚点（R8，commit 71069b1a）**：30397 / 1584 / 25459 / 3354 / 7782。
- 拍 1（16:03Z）：checked=215，missing=0——与集成值完全一致（零漂移）。
- 拍 2'（16:10Z 独立复跑）：checked=225，missing=8——指标锚点漂移
  30412/1584/25464/3364/7784（R9 在途落码：+2 文件 = SA-9.6
  DeferredRegister/DeferredHolder + SA-9.8 FMLServerStoppedEvent；见 ①拍3）。
- 处置沿例：锚点维持集成值，Round 9 集成时重算回填（主代理同步）；INDEX
  备注 1 已同步双拍记录。

## REQUESTS（转主代理）
1. R9 集成时：重算回填四文档指标锚点（ANALYSIS_REPORT.md:193 /
   DOCUMENTATION.md:342-348）+ code_review.sh 全量复跑（预期 [6/7] 回绿）。
2. SA-9.12 未建档（快照时无 progress 文件）——集成阶段复扫补录或确认并档。
3. 沿 R8-3 建议：JavaPlugin.getCommand(String) 缺口（LP registerCommands 9 处
   调用不在 try-catch 覆盖段）建议下轮派发（bukkit 域）。
4. 混沌二轮（chaos2）收尾后：acceptance 13 门全验收复跑（沿 SA-7.2 REQ#1 遗留）
   + R9 净跑数据并入基线（沿 R8-15 REQ#5）。
