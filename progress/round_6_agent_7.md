# Round 6 Agent 7 (Task ID R6-7 / dispatch_plan R6-8: Mekanism client 继承链 VE)

## STATUS: DONE（桩修复 8 文件 + 全量编译 0 错 + VE 复现断言全过）

## VE 现场（stale run：results/dual_end/dual_*.json + verify_constraints_union.tsv，5 宿主同型）
```
mekanism/common/Mekanism.addReloadListenersLowest(AddReloadListenerEvent;)V @5: invokevirtual
  AddReloadListenerEvent.addListener:(Lnet/minecraft/server/packs/resources/PreparableReloadListener;)V
  arg 'mekanism/common/ReloadListener' is not assignable to 'net/minecraft/server/packs/resources/PreparableReloadListener'
```

## 形态证据（R4-4 定形方法论：真实 jar javap + mcp_config tsrg + mod 常量池）
1. **真实 MC 五宿主**（data/mappings/*_server_mappings.txt 定位 obf → 真实 server/client.jar javap）：
   - PRL obf acc/afv/aqc/asi/aty（1.16.5/1.18.2/1.20.4/24w06a/1.21.1）→ **public interface**
   - RMRL obf aci/agb/aqj/asp/auf → **interface extends PRL**（default m_5540_ + abstract m_6213_）
   - SPRL obf ack/age/aqn/ast/auj → **abstract class implements PRL**
   - PreparationBarrier obf acc$a/aqc$a… → interface，m_6769_ complete
   - TextureAtlasHolder（1.20.4 client gfp javap）→ abstract class implements PRL + AutoCloseable，
     <init>(TextureManager,RL,RL)、final m_5540_、m_118901_
2. **mcp_config_1.20.1 joined.tsrg**（SRG 定名）：akr(PRL)=m_5540_/m_7812_；akr$a=m_6769_；
   aky(RMRL)=m_6213_+default m_5540_；alc(SPRL)=<init>/m_5540_/m_5787_/m_10786_/m_5944_；
   alb(SJRRL)=<init>(Gson,String)/static m_278771_/m_5944_
3. **mod 常量池**（data/component_pool）：Mekanism `mekanism.common.ReloadListener`
   implements RMRL 仅 m_6213_；create CommonEvents invokevirtual addListener(PRL)×3；
   Botania 覆写 m_5540_(…$PreparationBarrier,…)+调 SJRRL 静态 m_278771_；Quark extends
   SPRL 覆写 m_5787_/m_5944_；Mekanism/jei extends TextureAtlasHolder（super 3 参 ctor +
   m_118901_）；forge AddReloadListenerEvent 被 Mekanism/create/Botania/AE2/balm-forge
   引用而 src/dist 链缺失（仅 neoforged 有且缺 addListener）→ 会先 NCDFE；neoforge 侧
   addListener(PRL) 由 Mekanism-1.21.1/balm-neoforge/sophisticatedbackpacks 引用。

## 域分叉勘验
- MCP 族（net.minecraft.resources.IFutureReloadListener/IResourceManagerReloadListener/
  client.resources.ReloadListener/JsonReloadListener）：零 pool 引用、族内自洽（interface 链）→ 不动。
- 冲突仅在 mojmap 族（server.packs.resources.*）：PRL 误判 class、RMRL 无 extends、
  SPRL/SJRRL/TextureAtlasHolder 误 extends PRL。

## 修改文件（8，全在名下）
1. server/packs/resources/PreparableReloadListener.java：class→**interface**（m_5540_/m_7812_）
2. server/packs/resources/PreparableReloadListener$PreparationBarrier.java：**新增** interface（m_6769_）
3. server/packs/resources/ResourceManagerReloadListener.java：**extends PRL** + m_6213_ + default m_5540_
4. server/packs/resources/SimplePreparableReloadListener.java：extends→**abstract implements PRL**
   （m_5540_/m_5787_/m_10786_/m_5944_ 全留 concrete 桩体——不引入新抽象方法约束面）
5. server/packs/resources/SimpleJsonResourceReloadListener.java：extends PRL→**extends SPRL**
6. client/resources/TextureAtlasHolder.java：extends PRL→**abstract implements PRL+AutoCloseable**
   （3 参 ctor/m_5540_/m_118901_/close）
7. net/minecraftforge/event/AddReloadListenerEvent.java：**新增**（extends Event +
   addListener(PRL) + getServerResources）
8. net/neoforged/neoforge/event/AddReloadListenerEvent.java：**补 addListener(PRL)**

## 验证（静态+javac+运行期，未动真实游戏）
- 全量 src javac（build.sh 同 CP，7775 文件）：**exit 0，0 error**
  （过程中撞见 org/bukkit OfflinePlayer `new` 3 错——R6-12 并行代理在途态，未干预，
  复测时已被其自行修复，全树现 0 错）
- /home/z/r68test/VEChainTest.java：四形态复刻（Mekanism/Quark/Botania/RobitSpriteUploader）：
  - FakeMekanismReloadListener implements RMRL 仅 m_6213_ → `PRL.isAssignableFrom = true`（原 VE 形态）
  - `event.addListener(mekanismForm)` 反射+直调均 OK；PRL/RMRL/PreparationBarrier 方法面全解析
  - 四形态 Class.forName 全部装载+JVM 校验通过 → "R6-8 VE-CHAIN TEST: ALL ASSERTIONS PASSED"

## R6-10 预研（FullCanteenItemPredicate 跨命名空间，移交 R6-10 代理）
- VE（server @1.20.4/24w06a/1.21.1）：
  `Mekanism.lambda$commonSetup$4(JsonObject)Lca;/Lcc;/Lcs; @3 areturn`
  `FullCanteenItemPredicate not assignable to ca/cc/cs`；字节码 b2(getstatic INSTANCE)+b0(areturn)
- 继承链：FullCanteenItemPredicate（concrete）→ mekanism CustomItemPredicate（abstract）
  → **mojmap net.minecraft.advancements.critereon.ItemPredicate**（1.20.1 obf bz 非终）
- 宿主真实形态：**ItemPredicate 1.20.2 起 = final record**（ca @1.20.4 / cc @24w06a 均
  `public final class … extends java.lang.Record`；cs @1.21.1 final+Predicate）；
  1.16.5 bq / 1.20.1 bz 为普通非终 class
- 根因图景：lambda 描述符已被 remap 到宿主 obf（ca/cc/cs），但 mod 侧 super 链要么未被
  remap 到同名（mojmap stub ItemPredicate=普通 class，bay 内两命名空间不相交），要么被
  remap 到 obf 后撞 final → FinalSuperclassBreaker 降级 super=Object → areturn 断言失效（观察到的 VE）
- 修复方向（参照 MAIN T3-Q#5 class_5819/RandomSource 桥接统一）：final-hostile 家族的
  双命名空间汇合点二选一——(a) 描述符与 super 同路由到 bay mojmap 名（宿主 final 墙绕行）；
  (b) bay 内合成 obf 名桥类（ca extends bay-ItemPredicate）。关键数据源：
  data/mappings/{1.20.4,24w06a,1.21.1}_server_mappings.txt + verify_constraints_union.tsv 已就位。

## REQUESTS
- 无阻塞请求（修复自包含）。R6-1 复跑预期：Mekanism ×4 client VE 应消失（翻绿或露出下一形态）。
- 通报：R6-12（bukkit）一度存在 OfflinePlayer interface 化后 Server.java:67/Bukkit.java:346/354
  仍 `new` 的 3 错（其注释自称已同步改 null），复测已自愈——若回退需其自查。
