# R8-8 supplementaries platform 内部类（H 簇 1 槽）— SA-8.8 进度

## 结论（静态分析判定）
**第三态（①修正版）**：jar 内**有**该类 → 非 TinyRemapper 重映射丢失，也非 ② 类缺失。
真实丢失面 = **nexus-api.jar 缺 `net/neoforged.neoforge.common.loot.LootModifier` 存根**（v9.1 StubGenerator 146-jar 语料未覆盖 neoforge 侧；forge 侧孪生 `net/minecraftforge/common/loot/LootModifier` 已存在）。

## 证据链
1. jar 条目对照（三份拷贝）：
   - `data/components/supplementaries-1.21.1-4.1.10-neoforge.jar`、`nexus-quarantine/…`：均含 `platform/ReplaceRopeByConfigModifier.class`（5322B）✓
   - `nexus-remapped/`：**无** `supplementaries__srg__*.jar`（targets=1.21.1=宿主，不走 SRG 重映射；`nexus-remapped/jarjar/` 仅为 JarJar 提取目录 mixinsquared/sable）→ ①的 TinyRemapper 丢失面**不成立**
   - R16 日志 `defineClass FAILED [bytes=5897B]`：字节已被 bay 找到并经 NamespaceRemapper 改写（5322→5897B），失败于超类解析 `ClassNotFoundException: net.neoforged.neoforge.common.loot.LootModifier (not in own jars, kernel chain, or host loader)`
2. corpus 引用面（javap 精确提取，全仓唯一 2 处）：
   - supplementaries `ReplaceRopeByConfigModifier`：super=LootModifier + `invokespecial <init>([Lnet/minecraft/…/LootItemCondition;)V`
   - balm `NeoForgeBalmLootModifier`：同引用面
3. 修复前链路其余类全部在场（LootItemCondition/LootContext/ItemStack/DeferredHolder/DeferredRegister/Keys/IEventBus/FMLCommonSetupEvent/RegisterCapabilitiesEvent/MapCodec/RecordCodecBuilder/Products$P1 …）——唯一缺口即 LootModifier。

## 实施
- 新增 `src/net/neoforged/neoforge/common/loot/LootModifier.java`（abstract class extends IGlobalLootModifier【与 forge 孪生一致的 class 模型】；protected `<init>(LootItemCondition[])` + protected final conditions 字段 + BehaviorProbe.record；含 net/minecraft 引用 → 下次 build.sh 经 split-kernel-api.py 自动下沉 api-classes）
- 编译产物注入 `dist/lib/nexus-api.jar`（`jar uf`；备份：`/tmp/supp-8/nexus-api.jar.bak-r8-8`，修复版快照 `/tmp/supp-8/nexus-api.jar.r8-8-fixed`）

## 验证（无真实游戏；差分复刻 bay 装载）
验证器 `build/r8-8-verify/R88Verify.java`（URLClassLoader：mod jar + nexus-api.jar 自有面优先 + 内核链 + balm/guava/datafixerupper/fastutil）：
```
javac COMPILE_OK（descriptor = ([Lnet/minecraft/…/LootItemCondition;)V 与 mod invokespecial 精确匹配）
控制组（原 api jar）  → NoClassDefFoundError: net/neoforged/neoforge/common/loot/LootModifier（= R16 first-cause 精确复现）
修复组（注入后）     → STEP1_OK ReplaceRopeByConfigModifier define+init, super=class …loot.LootModifier
```
✅ R8-8 NCDFE 缺口消除，差分证明。

## 后续表面（本槽外，交接记录）
1. `SupplementariesForge.<clinit>` 行 31 新 NPE：`DeferredRegister.create` 存根返回 null → LOOT_MODIFIERS 为 null（行为存根家族，非字节缺失面；建议行为存根簇/R8-7 邻接承接：create(ResourceKey,String) 可返回 `new DeferredRegister(...)` 实例）
2. 构造链 `SupplementariesForge.<init>` → `Supplementaries.commonInit()` → `net.mehvahdjukaar.moonlight.api.platform.PlatHelper`：moonlight jar 全仓缺失（mods/、data/components/、nexus-remapped/ 均无）→ ② 类依赖结构性缺失，构造段预期 FAILED 记账
3. balm `NeoForgeBalmLootModifier` define 面同时受益（R8-7 的 balm 构造链错误族在其自身位置）

## 时间线
- 15:28Z 开工：读 dispatch R8-8 行，建本文件
- 15:30-15:33Z 三份 jar 条目对照 + remapped 清单勘验（TinyRemapper 假设排除）
- 15:33-15:35Z javap 引用面提取 + corpus 全仓扫描（2 jar 命中）
- 15:35-15:36Z 存根编写 + 编译 + 注入 nexus-api.jar
- 15:38-15:40Z 差分验证（控制组 NCDFE 复现 / 修复组 STEP1_OK）
- 状态：**完成**（未跑 git/真实游戏/build.sh；未改 nexus-loader.jar）
