# Round 9 Agent 8 — R9-8 carpet 复验（R8-2 承接）+ Morph 遗留（R8-9 承接，合并）

- Task ID: R9-8
- 开始于: 2027-01-01 (R9 混沌第二轮在跑)
- 名下变更（预定）: src/net/minecraftforge/fml/common/event/ FMLServerStoppedEvent 桩 + chaos2 carpet×2 槽复验
- 纪律: 禁 git / 真实游戏 / pkill / 干扰混沌；报告 ≤120 词

## 状态

- [x] 1. 建 progress 文件（本文件）
- [x] 2. chaos2 carpet×2 槽盯梢：R01(1.21.1) carpet-1.16.5 **LOADED 翻绿**（旧 16 轮全
      ISOLATED_PROBED FAILED）；carpet-1.20 FAILED 但签名换面=NSME 字段缺口
      `dga.field_10369 NoSuchFieldError` + game provider not set——**全 round 零
      Duplicate method/ClassFormatError**（R8-2 去重修复验证 PASS）；R03(1.16.5
      关键 host)在跑，R02(24w06a) fetch FATAL（host 面记账）
- [x] 3. FMLServerStoppedEvent 桩补齐：**双包双面**（实证面
      src/net/minecraftforge/fml/event/server/——Morph chaos2 R01 NCDFE 同名 FQCN
      + javap 实锚 EventHandlerServer.onServerStopped 参数面；任务面
      src/net/minecraftforge/fml/common/event/——1.12 家族闭环）；家族形态
      getServer()+BehaviorProbe，extends Event（lifecycle 家族同构）
- [x] 4. MOD 总线 handler 泄漏面加固（R8-9 REQUEST #2 实施非转 REQUEST）：
      ForgeEventBus Handler 增 ownerLoader 归属 + unregisterAll(ClassLoader)
      （R-02 NexusEventBus 同构）+ post() 死舱守卫（pre-invoke 滴除 + 在途
      NCDFE/CNFE 竞态滴除，FORGE-BUS-LEAK-GUARD 留痕）；NexusClassLoader.unload()
      增 1b 段：四面总线（FORGE game/MOD + NEOFORGE game/MOD）反射按舱归属清订阅
- [x] 5. 编译验证（闭包 javac EXIT=0）+ 伪场景 VerifyR98 13/13 PASS + V9SelfTest
      V9-01..05 回归 PASS

## 伪场景 VerifyR98（/home/z/r98，真 NexusClassLoader 舱 + 真 mod jar）

- S0 双包桩舱内可装载 ✓ · S1 开放舱 lambda 正常投递（守卫不过度滴除）✓
- S2 unload() 反注册：MOD 总线 "purged 1 leaked handler(s)" + 投递 0 执行 ✓
- S2b 游戏总线 @SubscribeEvent(FMLServerStoppedEvent)（桩签名面=getDeclaredMethods0）
  注册成功 + 卸舱清订阅 ✓
- S3 死舱守卫（purge 钩子失灵模拟）：两总线 pre-invoke 滴除零执行自清理 ✓
- S4 在途竞态（pre-invoke 后关舱 + NCDFE）：in-flight 滴除、二次投递不重试 ✓
- S5 活舱终回归不受扰 ✓

## 日志

- 15:59Z chaos2 启动（引擎 71069b1a v9.6-round8，含 R8-2 BridgeMemberDedup）；16:01 R01 FIN。
- 建文件，读 R8-2/R8-9 报告；定位 chaos2 数据源（/tmp/chaos2.log + results/round_*）。
- R01 实证：carpet-1.16.5 LOADED、carpet-1.20 新签名 FAILED、零 Duplicate method；
  `BridgeDedup: MinecraftServer collapsed 8 duplicate bridge member(s) ... e.g. T()Z`
  ×2（即 R8-2 修复生产在火，"T" 族=原始生产错误族）。
- Morph R01 实证：NCDFE FQCN=net/minecraftforge/fml/event/server/FMLServerStoppedEvent
  （javap 实锚 EventHandlerServer 参数面）→ 桩双包双面落地。
- ForgeEventBus + NexusClassLoader 泄漏加固落地（见上 4）；编译 + VerifyR98 13/13 +
  V9SelfTest 全 PASS。
- R02(24w06a) 与 R03(1.16.5) **FATAL: fetch failed**（modrinth 抓取面连败两轮，
  host 面非 mod 面）——1.16.5 host 的 carpet 复验未获数据；R04(1.18.2) 在抓。
  R01(1.21.1) 证据已定案 F 簇去重面；后续轮（含成功重跑 1.16.5）由 R9-16 盯梢。

## REQUESTS（转主代理）

1. **dist 重建（混沌后）**：本任务 4 个 src 变更（2 桩 + ForgeEventBus + 
   NexusClassLoader）需下次 dist 重建落地（nexus-api.jar 桩面 + kernel 泄漏守卫）；
   按 R9-15 互斥纪律，重建须在 chaos2 终局后执行——在跑的 chaos2 引擎（71069b1a）
   不含本批（预期，非回归）。
2. **carpet-1.20 新失败面立项**：ClassFormatError 已消，现签名=NSME 
   INTERMEDIARY_MEMBER 字段缺口 `dga.field_10369 (Ldfy)` NoSuchFieldError
   （CarpetSettings.<clinit>:58）+ `game provider not set (yet)`
   （FabricLoaderImpl.getGameProvider，CarpetRulePrinter init）——建议归 R9-2
   SRG/intermediary 字段桥域新任务（1 槽）。
3. **chaos2 fetch 连败记账**：R02/R03 FATAL fetch failed（modrinth 抓取面），
   建议 R9-16 台账列 host 面并在网络恢复后补跑 1.16.5/24w06a 轮——
   1.16.5 host 的 carpet×2/终局复验数据缺口由此而来。
