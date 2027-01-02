# Round 4 Agent 2 (SA-4.2) — BOTH_FAIL 家族攻坚

Task ID: R4-2
STATUS: DONE（收工 2027-01-01 12:50 UTC）
时间: 2027-01-01 12:37 UTC

## Goal
BOTH_FAIL=36（9 mod × 4 宿主：1.16.5/1.18.2/1.20.4/24w06a）分类→ top3 家族修复方案 →
实现低垂果实（src/nexus/translate/nsme/ 新建 + src/net/minecraftforge|neoforged 新建桩）→ 编译验证。

## 数据源
- results/dual_end/summary.json（2027-01-01T11:59:52Z 聚合；dual_1.16.5/1.18.2/1.20.4/24w06a.json
  为上一会话全量 run 2026-12-31T17:20:27Z；dual_1.21.1.json 为本轮 4 槽 partial：全 CLIENT_ONLY）
- family_counts.json（server 45 失败 = 9 mod × 5 宿主口径，含旧 1.21.1 全量；ite_root_causes：
  CNFE=10〔Balm×5 + mezzdev Configs×5 已根修〕、NSFE=5、NSME=7）

## BOTH_FAIL 36 槽明细（server 诊断 + client 诊断；跨宿主同根——桩面版本无关）

| mod（各 ×4 宿主） | 生态 | server 根因 | client 根因 | 家族 | 树内现状 |
|---|---|---|---|---|---|
| PortalGun-1.10.2 / 1.12.2、Morph-1.12.2 | forge | NSME `ichunutil Logger.createLogger(String)` | 同（两端逐字一致） | NSME-MODLIB | ✅ 已修（V9.5 Logger 桩）——run 数据陈旧 |
| Morph-1.16.5 | forge | NSFE `ForgeRegistries.SOUND_EVENTS`(IForgeRegistry) | 同 | NSFE | ✅ 已修（V9.5 字段） |
| TConstruct-1.16.5 | forge | NSME `ForgeConfigSpec$Builder.configure(Function)→Pair` @Config.<clinit>:386 | 同 | NSME-内核桩缺员 | ❌ 缺员（既有文件）→ 本轮桥+规格 |
| jei-1.20.1-forge | forge | NSME `NetworkRegistry.newEventChannel(obf RL,Supplier,Pred,Pred)` | 同 | NSME-签名污染 | ✅ 已修（V9.6 R2-5 Object 容忍重载） |
| waystones-forge-1.20.1 | forge | NCDFE `net.blay09.mods.balm.api.Balm`（bay 拒载） | 同（CNFE） | NCDFE-依赖缺失 | ❌ 正解=依赖 stage（MAIN.md F6 #2，非造桩） |
| create-1.20.1 | forge | 1.16.5/1.18.2: ICCE `Lazy.of(Supplier)` must be Methodref；1.20.4/24w06a: NSFE `clf.f_256750_`(SRG) | CNFE `com.tterrag.registrate.AbstractRegistrate`（jarjar 未进 bay） | ICCE/NSFE-SRG/CNFE | ❌ Lazy.of 缺员（既有文件）→ 本轮桥+规格；SRG 字段→SrgMember/R4-3；registrate→JarJar 链 |
| Mekanism-1.20.1 | forge | 1.16.5/1.18.2: NSME `x.m_137492_(String,vk)`（SRG）；1.20.4/24w06a: VerifyError bad-return | VerifyError：`ReloadListener` not assignable `PreparableReloadListener` | NSME-SRG + VERIFY-继承链 | ❌ SRG 数据源=R4-3 在途；继承链=StubGenerator extends/implements（MAIN #1 主攻） |

## 家族频次表（BOTH_FAIL 36 槽，server 口径主分类）
| 家族 | 槽 | % | 明细 |
|---|---|---|---|
| NSME | 20 | 55.6% | ichunutil 12（已修）/ Builder.configure 4（本轮）/ newEventChannel 4（已修） |
| NSFE+ICCE | 8 | 22.2% | SOUND_EVENTS 4（已修）/ create：Lazy.of ICCE 2 + f_256750_ NSFE 2 |
| NCDFE/CNFE | 4 | 11.1% | Balm 4（waystones） |
| VerifyError | 4 | 11.1% | Mekanism 桩继承链 4 |
（旁系：SERVER_ONLY 4 = SRParasites client NCNFE `FMLPostInitializationEvent`——forge 桩缺，
neoforge 侧已有；见 REQUESTS #3）

## Top3 修复方案
1. **NSME**：①ichunutil 已修待复跑确认；②`ForgeConfigSpec$Builder` 补
   `<T> Pair<T,ForgeConfigSpec> configure(Function<Builder,T>)`（既有文件→本轮交规格+桥，REQUESTS #1）；
   ③newEventChannel 已修（R2-5 Object 重载）。残量：36 中 16 槽等 dist 重建复跑即可翻绿。
2. **NSFE/ICCE**：①`Lazy.of(Supplier)` 静态工厂缺（本轮交规格+桥，REQUESTS #2）；
   ②`f_256750_` SRG 字段走 NsmeBridgeSrgMember/ForgeSrgRemapper（mcp_config 数据源 R4-3 在途）；
   ③create client registrate：查 jarjar 提取链（JarJarExtractor）为何 AbstractRegistrate 未入 bay。
3. **NCDFE-Balm**：正解=依赖 stage——dual_end runner stage 段装 balm-forge jar 同批（MAIN.md 计划 #2）；
   勿造 net/blay09 桩（balm 是语料 mod）。

## 本轮实现（名下新文件）
1. `src/nexus/translate/nsme/NsmeBridgeConfigSpec.java`：Builder.configure 缺员桥——
   isConfigureGap 检测器（TConstruct 真实 NSME 逐字样例）+ configureBridge（Object 容忍：
   apply→build()→commons-lang3 Pair.of 经 TCCL 反射）+ stubSignatureSpec + selfTest。
2. `src/nexus/translate/nsme/NsmeBridgeForgeLazy.java`：Lazy.of 缺员桥——
   lazyGapSymbol 检测器（create 真实 ICCE/NSME 双形态）+ ofBridge（TCCL 反射构造 Lazy 实例）
   + stubSignatureSpec + selfTest。
（均照 NsmeBridgeForgeNetwork 模式：内核域零字节码引用可下沉类；既有桩一律未动。）

## 编译/自测
- `tools/jdk21/bin/javac -d /tmp/r42_out -cp "dist/lib/*" -sourcepath src <两新文件>` → EXIT=0（闭包含 NsmeBridgeRegistry/SrgMember/FabricMember/ForgeSrgRemapper 全绿）。
- 自测（真桩+commons-lang3 在 classpath）：
  - `NsmeBridgeConfigSpec self-test: PASS (spec=true detector=true behavior=true; exercised (real Builder + commons-lang3 Pair))`
  - `NsmeBridgeForgeLazy self-test: PASS (spec=true detector=true behavior=true; exercised (real Lazy stub))`
  - `NsmeBridgeRegistry self-test: PASS (bridges=2)`（无回归）

## 混沌主线快照（不干预，只记录）
- /tmp/chaos_master.log（17 行，mtime 2027-01-01 12:35:34Z，12:44:54Z 时无活跃进程）：
  16×64 chaos 12:35:33Z 启动 → [0/8]资产 OK（五宿主 server sha1-OK + client 1.20.4 OK）
  → [0.6/8] v8 阻塞式验收 **FATAL**: "server did not reach Done" +
  `acceptance_v8.sh: line 71: /home/z/my-project/jdk21/bin/java: No such file or directory`
  （脚本硬编码 jdk21 路径缺失；实际 JDK 在 /home/z/my-project/tools/jdk21）。主线在验收门禁前止步。

## REQUESTS
1. **#R4-2-1（主代理/桩 owner——既有文件）**：ForgeConfigSpec$Builder 补
   `<T> org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec> configure(
   java.util.function.Function<Builder, T> consumer)`——可直接委托
   `NsmeBridgeConfigSpec.configureBridge`（规格=stubSignatureSpec()；TConstruct BOTH_FAIL×4 消化）。
2. **#R4-2-2**：Lazy.java 补 `public static Lazy of(java.util.function.Supplier<?> supplier)`
   （规格=`NsmeBridgeForgeLazy.stubSignatureSpec()`，注意 static 访问形态；create 1.16.5/1.18.2
   server 端 ICCE 消化）。
3. **#R4-2-3**：新桩 net/minecraftforge/fml/common/event/FMLPostInitializationEvent.java
   （forge 侧缺、neoforge 侧已有同类；SRParasites SERVER_ONLY×4 的 client NCNFE 根修——下轮低垂果实）。
4. **#R4-2-4**：dist 重建 + 双端复跑——ichunutil×12 / SOUND_EVENTS×4 / newEventChannel×4
   共 16 个 BOTH_FAIL 槽已修于树，现有 run 数据（2026-12-31T17:20 dist）为陈旧快照。
5. **#R4-2-5**：scripts/acceptance_v8.sh:71 硬编码 /home/z/my-project/jdk21/bin/java
   （实际在 tools/jdk21）→ 16×64 混沌主线 12:35 阻塞于 v8 阻塞式验收 FATAL（chaos_master.log
   尾 17 行实录；本代理未干预）。

## 家族表（收工定稿，见上"家族频次表"）
NSME 20（55.6%）｜NSFE+ICCE 8（22.2%）｜NCDFE/CNFE 4（11.1%）｜VerifyError 4（11.1%）。
其中 16 槽已修于树待复跑，8 槽本轮交桥+规格（TConstruct 4 / create-Lazy 2+SRG 2），
12 槽归主线/他代理（balm stage 4 / Mekanism 继承链+SRG 4 / registrate jarjar 4 端）。
