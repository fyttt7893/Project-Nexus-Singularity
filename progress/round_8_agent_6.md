# Round 8 · SA-8.6 — NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS 缺口补齐（SA-7.5 / SA-8.2 REQUEST #1 承接）

## STATUS
DONE（NeoForgeRegistries 按 1.21.1 真实形态补齐：外层 9 个 `Registry` 实例字段 + Keys 14 个真实键（含 FD 同一 `<clinit>`
紧随引用的 `Keys.BIOME_MODIFIERS`）；ForgeRegistries 对称补齐：外层 12 个被真实引用的 `IForgeRegistry` 字段 + Keys 6 个真实键；
编译 0 error；FD-1.21.1 PLAIN 构造链复跑：`NoSuchFieldError BIOME_MODIFIER_SERIALIZERS` 消失，`ModBiomeModifiers.<clinit>`
整段通过，FarmersDelight.<init> 推进 :51 → :53，下一缺口 = `ClassNotFoundException net.neoforged.neoforge.common.loot.AddTableLootModifier`）。
改动文件（仅领地内两处）：
- `src/net/neoforged/neoforge/registries/NeoForgeRegistries.java`（Keys 18 字段 → 外层 9 Registry + Keys 30 键）
- `src/net/minecraftforge/registries/ForgeRegistries.java`（外层 16 → 28 字段；Keys 11 → 21 键）

纪律：未改其它 net/minecraft、net/neoforged、nexus 文件；无手写 ASM；未 git 操作；未启动游戏；
编译/冒烟全部在 /tmp/sa8_6_classes、/tmp/sa8_6_orig、/tmp/sa8_6_reg、/home/z/sa8_6_scratch 隔离目录完成，未写共享 build/。
注：`dist/nexus-loader-fat.jar`（10:49）内 NeoForgeRegistries/ForgeRegistries 仍为旧桩，冒烟以 `/tmp/sa8_6_classes` 前置验证；共享产物需重建后生效。
无真实 NeoForge jar（仓库与 /home/z 全域搜索 `*neoforge*.jar` / `*fml*.jar` / `*neoform*` 均无）；审计源 = 真实 mod 字节码引用面 + mojmap 知识（见 CHANGES）。

## CHANGES
### 0. 审计（ASM 扫描，工具 `/home/z/sa8_6_scratch/RegRefScan.java`，输出 `scan_pool.txt` / `scan_modpacks.txt`）
- 范围：data/component_pool + data/components + data/external（199 jar）+ modpacks/fabulously-optimized、the-pixelmon-modpack 的 mods（57 jar）= **256 jar**，
  逐类扫描 GETSTATIC/PUTSTATIC/GETFIELD/INVOKE* 中 owner 为 `NeoForgeRegistries[*]` / `ForgeRegistries[*]` 的指令，记录名+描述符+调用点。
- **无任何 jar 内嵌这两个类**（无 NeoForge/FML jar 可 javap）；**无方法调用**（INVOKE*）——两类的引用面纯为静态字段读取。
- 1.21.1 链（NeoForge）实证引用面：
  | owner | 描述符 | 字段（引用 jar） |
  |---|---|---|
  | `NeoForgeRegistries` | `Lnet/minecraft/core/Registry;` | ATTACHMENT_TYPES(CraftTweaker/ae2wtlib/AE2/balm/create) BIOME_MODIFIER_SERIALIZERS(FD) CONDITION_SERIALIZERS(FD/Zeta/balm) FLUID_INGREDIENT_TYPES(create) FLUID_TYPES(BOP/sophisticatedcore) GLOBAL_LOOT_MODIFIER_SERIALIZERS(FD/balm/sophisticatedbackpacks) INGREDIENT_TYPES(FD/create/moonlight) ENTITY_DATA_SERIALIZERS(Pixelmon-1.21.1，整合包) |
  | `NeoForgeRegistries$Keys` | `Lnet/minecraft/resources/ResourceKey;` | ATTACHMENT_TYPES BIOME_MODIFIERS BIOME_MODIFIER_SERIALIZERS CONDITION_CODECS ENTITY_DATA_SERIALIZERS FLUID_TYPES GLOBAL_LOOT_MODIFIER_SERIALIZERS INGREDIENT_TYPES STRUCTURE_MODIFIERS STRUCTURE_MODIFIER_SERIALIZERS |
- 1.20.1 / 1.18.2 / 1.16.5 链（Forge reobf）实证引用面：
  | owner | 描述符 | 原桩缺席字段（引用 jar） |
  |---|---|---|
  | `ForgeRegistries` | `Lnet/minecraftforge/registries/IForgeRegistry;` | **BLOCK_ENTITY_TYPES**(FD/IE/Mekanism/AE2，20 处) **TILE_ENTITIES**(TConstruct-1.16.5) BLOCK_ENTITIES(create-1.18.2) BLOCK_STATE_PROVIDER_TYPES(TConstruct-1.16.5) FEATURES(FD/IE/Mekanism/TConstruct/balm/create) LOOT_MODIFIER_SERIALIZERS(TConstruct-1.16.5) MENU_TYPES(FD/IE/Mekanism/AE2/balm) MOB_EFFECTS(FD/IE/Mekanism/cofh) POI_TYPES(IE/AE2/balm) RECIPE_TYPES(FD/Mekanism/AE2/balm/create) STRUCTURE_FEATURES(TConstruct-1.16.5) VILLAGER_PROFESSIONS(FD/IE/Jade/AE2) |
  | `ForgeRegistries$Keys` | `Lnet/minecraft/resources/ResourceKey;` | BIOME_MODIFIERS(FD/Mekanism/create/thermal) BIOME_MODIFIER_SERIALIZERS(FD/Mekanism/balm) ENTITY_DATA_SERIALIZERS(IE/Mekanism/cofh/create) FLUID_TYPES(IE/Mekanism/cofh) STRUCTURE_MODIFIERS / STRUCTURE_MODIFIER_SERIALIZERS(Mekanism) |
- FD-1.21.1 `ModBiomeModifiers.<clinit>` 逐指令（javap -c）：`getstatic NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS:Lnet/minecraft/core/Registry;`
  → `DeferredRegister.create(Registry,String)` → `register("add_features_by_filter", Supplier)` → **`getstatic NeoForgeRegistries$Keys.BIOME_MODIFIERS:Lnet/minecraft/resources/ResourceKey;` ×9**
  （WILD_CABBAGES…RED_MUSHROOM_COLONIES，各接 `ResourceLocation.fromNamespaceAndPath` + `ResourceKey.create(ResourceKey,ResourceLocation)`）。
  故仅补外层字段会在同一 `<clinit>` 后半段再炸 `Keys.BIOME_MODIFIERS` NSFE——两者必须同时在场。
- FD-1.20.1 `ModBiomeModifiers.<clinit>`（SRG）首条：`getstatic ForgeRegistries$Keys.BIOME_MODIFIER_SERIALIZERS` → `DeferredRegister.create(ResourceKey,String)`（Forge 侧 NSME = SA-8.2 REQUEST #2）→ `register(String,Supplier):RegistryObject` → `Keys.BIOME_MODIFIERS` → `ResourceKey.m_135785_`。

### 1. NeoForgeRegistries.java —— 形态与真实 1.21.1 同构
- **外层 9 个 `Registry` 实例字段**（`public static net.minecraft.core.Registry X = registry(Keys.X)`，描述符 `Lnet/minecraft/core/Registry;`）：
  BIOME_MODIFIER_SERIALIZERS / GLOBAL_LOOT_MODIFIER_SERIALIZERS / FLUID_TYPES / ATTACHMENT_TYPES / INGREDIENT_TYPES /
  FLUID_INGREDIENT_TYPES / CONDITION_SERIALIZERS / ENTITY_DATA_SERIALIZERS（池内 8 个实证）+ STRUCTURE_MODIFIER_SERIALIZERS（[src] 真实源码面）。
  实例 = `new MappedRegistry(key, Lifecycle.stable())`（真实为 `NeoForgeRegistry extends MappedRegistry`，存根域无该类，MappedRegistry 已承载值面——SA-7.5/8.2 验证 `key()`/`get`/`containsKey` 由 ctor 注入值派生）；
  外层 `<clinit>` 经 `Keys.<clinit>` 取键，无循环初始化（MappedRegistry 无静态字段）。
- **Keys 14 个真实键**（`neoforge:<path>`，值 = 真实 ResourceKey，`keyOf` 改为 `ResourceKey.of(name,name)` = 真实 `createRegistryKey` 同义）：
  游戏注册表 12：FLUID_TYPES / GLOBAL_LOOT_MODIFIER_SERIALIZERS / BIOME_MODIFIER_SERIALIZERS / STRUCTURE_MODIFIER_SERIALIZERS /
  ENTITY_DATA_SERIALIZERS / ATTACHMENT_TYPES / INGREDIENT_TYPES / FLUID_INGREDIENT_TYPES / CONDITION_CODECS / CONDITION_SERIALIZERS / STATS / COMMAND_ARGUMENT_TYPES；
  数据驱动注册表 2：BIOME_MODIFIERS / STRUCTURE_MODIFIERS。
  其中 [src]（池内暂无引用、按真实源码补）4 个：CONDITION_SERIALIZERS、STATS、COMMAND_ARGUMENT_TYPES、FLUID_INGREDIENT_TYPES；
  CONDITION_CODECS 与 CONDITION_SERIALIZERS 并存（池内 4 个 1.21.1 mod 仍引用前者，FD/Zeta/balm 引用外层 CONDITION_SERIALIZERS）。
- **[legacy] 保留原 v5 生成面 16 键**（BLOCKS/ITEMS/ENTITY_TYPES/FLUIDS/SOUND_EVENTS/DATA_COMPONENT_TYPES/RECIPE_SERIALIZERS/RECIPE_TYPES/
  DATA_SERIALIZERS/GAME_EVENTS/ATTRIBUTES/PAINTING_VARIANTS/VILLAGER_PROFESSIONS/DIMENSION_TYPES/DAMAGE_TYPES/COMMAND_ARGUMENTS）——
  真实 NeoForgeRegistries.Keys 无这些键（原版键在 `net.minecraft.core.registries.Registries`），零外部引用（src 全树仅本文件引用 NeoForgeRegistries），
  为避免破坏存根域既有调用方原样保留并标注；原 GLOBAL_LOOT_MODIFIER_SERIALIZERS 路径 `global_loot_modifiers` 修正为真实 `global_loot_modifier_serializers`。
- 字段口径：全部 `public static`（非 final，原 Keys 为 final）——链接只看名+描述符；HostFieldBridge.putStatic 反射写路径对 final static 不可写（SA-6.6 BuiltInRegistries 口径），宿主可镜像真实键/注册表实例。
- 任务描述中「DeferredHolder 形态」假设不成立：FD 的 getstatic 描述符为 `Lnet/minecraft/core/Registry;`（NSFE 消息 + javap 双重实证），非 DeferredHolder。

### 2. ForgeRegistries.java —— 对称补齐（1.20.1 / 1.18.2 / 1.16.5 reobf 链）
- **外层 +12 个 `IForgeRegistry<Object>` 字段**（与既有字段同构 `create(name)`）：BLOCK_ENTITY_TYPES / TILE_ENTITIES / BLOCK_ENTITIES（三者别名共享 TILE_ENTITY_TYPES 同一实例，
  真实 Forge 为同一注册表的新旧名）、BLOCK_STATE_PROVIDER_TYPES、FEATURES、LOOT_MODIFIER_SERIALIZERS、MENU_TYPES（= CONTAINER_TYPES）、
  MOB_EFFECTS（= EFFECTS）、POI_TYPES、RECIPE_TYPES、STRUCTURE_FEATURES、VILLAGER_PROFESSIONS。
- **Keys +10**：池内实证 6 个（BIOME_MODIFIER_SERIALIZERS / BIOME_MODIFIERS / ENTITY_DATA_SERIALIZERS / FLUID_TYPES / STRUCTURE_MODIFIERS / STRUCTURE_MODIFIER_SERIALIZERS）
  + [src] 3 个（CONDITION_CODECS / COMMAND_ARGUMENT_TYPES / STATS），Forge 专有键命名空间 `forge:`，原版键 `minecraft:`；
  原 `keyOf(String)` 改为返回真实 ResourceKey（原为 BehaviorProbe 反射兜底实例，registry/location 均 null），保留为 `forge()` 的兼容入口。
  GLOBAL_LOOT_MODIFIER_SERIALIZERS 路径修正为真实 `global_loot_modifier_serializers`（原 `global_loot_modifiers`）。
- 字段口径同上（`public static` 非 final）。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa8_6_classes \
  src/net/neoforged/neoforge/registries/NeoForgeRegistries.java src/net/neoforged/neoforge/registries/DeferredRegister.java \
  src/net/neoforged/neoforge/registries/DeferredHolder.java src/net/minecraftforge/registries/ForgeRegistries.java \
  src/net/minecraftforge/registries/IForgeRegistry.java src/net/minecraft/core/registries/BuiltInRegistries.java
```
→ **exit 0**（51 个 class，含 sourcepath 带入的 Registry/MappedRegistry/ResourceKey/ResourceLocation/BehaviorProbe 等）。
javap 复核：`NeoForgeRegistries` 9 个 `public static Registry`；`NeoForgeRegistries$Keys` 30 个 `public static ResourceKey`；
`ForgeRegistries` 28 个 `public static IForgeRegistry`；`ForgeRegistries$Keys` 21 个 `public static ResourceKey`（无同名重复）。
**描述符闭包校验**（`/home/z/sa8_6_scratch/desc_check.py`：javap -s 描述符 × ASM 扫描的全部 GETSTATIC/PUTSTATIC 引用）：
修前（原桩，/tmp/sa8_6_orig/cls）50 字段 / 58 引用 / **35 缺失** → 修后 88 字段 / 58 引用 / **0 缺失**。
回归面：两 registries 包全部 .java（GameData/NewRegistryEvent/RegisterEvent/RegistryManager/DeferredRegister…）+ `nexus/forge/ForgeKernel.java`
+ `net/minecraft/util/ResourceLocationMarker.java`（src 内仅有的三处 ForgeRegistries 引用方）同口径编译 → 全部 exit 0。

## SMOKE（SA-8.2 冒烟复刻：`NexusClassLoader(FD.jar)` → `predefineInto` → 反射 `(IEventBus, ModContainer)` 构造；
类路径 `/home/z/sa8_6_scratch : /tmp/sa8_6_classes : /tmp/sa8_2/fatx : lib/*`（fatx = SA-8.2 解包的 10:49 fat，不含影子 log4j）；harness `Sa86Smoke.java`）

**自检**（PLAIN JVM，`Sa86KeysCheck.java`）：30 个 Keys 全部非 null 且 `registry()==location()==neoforge:<path>`（legacy 为 minecraft:）；
9 个 Registry 字段均为 MappedRegistry、`key()` 与对应 Keys 字段 **同一实例**（`==`）、`registryLifecycle()==Stable`；
`ResourceKey.create(Keys.BIOME_MODIFIERS, farmersdelight:wild_cabbages)` → `neoforge:biome_modifiers/farmersdelight:wild_cabbages`；
`DeferredRegister.create(BIOME_MODIFIER_SERIALIZERS, "farmersdelight").register(...)` → holder id `farmersdelight:add_features_by_filter`。`SANITY OK`。

**FD-1.21.1（FarmersDelight-1.21.1-1.3.4.jar）PLAIN（无注入）**（/home/z/sa8_6_scratch/smoke_1211.txt）
- 修前（SA-8.2 冒烟）：`ROOT-CAUSE NoSuchFieldError: NeoForgeRegistries does not have member field 'net.minecraft.core.Registry BIOME_MODIFIER_SERIALIZERS'`
  @ ModBiomeModifiers.<clinit>:33 ← FarmersDelight.<init>:51（本轮以原桩类前置复跑：harness 自身 `getField` 即抛 NoSuchFieldException，字段确系缺席）。
- 修后：`NoSuchFieldError` 计数 = 0；ModBiomeModifiers.<clinit>（BIOME_MODIFIER_SERIALIZERS → create → register → Keys.BIOME_MODIFIERS ×9）**整段通过**，
  FarmersDelight.<init> 推进 :51 → **:53**（ModLootModifiers.<clinit>:21，`NeoForgeRegistries.GLOBAL_LOOT_MODIFIER_SERIALIZERS` 亦解析成功），下一缺口：
  ```
  ROOT-CAUSE java.lang.ClassNotFoundException: net.neoforged.neoforge.common.loot.AddTableLootModifier
      (nexus bay nexus-isolated: not in own jars, kernel chain, or host loader)
      at nexus.load.NexusClassLoader.loadClass(NexusClassLoader.java:306)
      ...
      at nexus-isolated//vectorwing.farmersdelight.common.registry.ModLootModifiers.<clinit>(ModLootModifiers.java:21)
      at nexus-isolated//vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:53)
  ```
  （字节码：line 21 = offset 39，`DeferredRegister.register("add_loot_table", () -> FDAddTableLootModifier 的 Serializer…)` 的 Supplier 引导加载
  `FDAddTableLootModifier extends net.neoforged.neoforge.common.loot.AddTableLootModifier`，超类缺席 → defineClass 失败。）

**FD-1.20.1（FarmersDelight-1.20.1-1.3.4.jar，reobf SRG）`ModBiomeModifiers.<clinit>` 直载**（smoke_1201.txt）
- 修后：首条 `getstatic ForgeRegistries$Keys.BIOME_MODIFIER_SERIALIZERS` 解析通过（修前该处即 NSFE），→ 与 SA-8.2 REQUEST #2 相同的下一缺口：
  `NoSuchMethodError: DeferredRegister net.minecraftforge.registries.DeferredRegister.create(net.minecraft.resources.ResourceKey, java.lang.String)`
  @ ModBiomeModifiers.<clinit>:32（Forge 侧 DeferredRegister 缺 ResourceKey 重载；`Keys.BIOME_MODIFIERS` 位于其后，本轮已就绪）。

冒烟原始输出：/home/z/sa8_6_scratch/smoke_1211.txt（1775 行，含 BehaviorProbe 留痕）、smoke_1201.txt、scan_pool.txt、scan_modpacks.txt、desc_before.txt。

## REQUESTS
1. **【NeoForge loot API 领地 · FD-1.21.1 下一缺口】** `net.neoforged.neoforge.common.loot.AddTableLootModifier` 类缺席
   （ClassNotFoundException @ ModLootModifiers.<clinit>:21 ← FarmersDelight.<init>:53）。真实形态：`public abstract class AddTableLootModifier extends LootModifier`
   （ctor `(LootItemCondition[], ResourceKey<LootTable>)`，字段 `lootTable`，`doApply` 向 LootContext 关联表追加掉落）。
   FD loot 包对 NeoForge 的全部类引用仅 3 个：`LootModifier`（已有）、`IGlobalLootModifier`（已有）、`AddTableLootModifier`（缺）；
   同包后续可能需要 `LootTableIdCondition`、`CanItemPerformAbility`（FD 其它类引用，见第 4 条）。
2. **【Forge DeferredRegister 领地 · FD-1.20.1 下一缺口（= SA-7.5 REQUEST #3 / SA-8.2 REQUEST #2，仍未动）】**
   `net.minecraftforge.registries.DeferredRegister` 缺 `create(ResourceKey, String)` 重载（NSME @ ModBiomeModifiers.<clinit>:32）；
   本轮已把 `ForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS / BIOME_MODIFIERS` 置为真实 ResourceKey（`forge:` 命名空间），该重载落地后链可继续。
3. **【DeferredRegister 领地 · 观察】** NeoForge 侧 `DeferredRegister.create(Registry, String)` 存根**丢弃**传入 Registry
   （`return new DeferredRegister(p1)`，registryKey 置 null），真实实现为 `new DeferredRegister<T>(reg.key(), modid)`。
   后果：`register(...)` 返回的 DeferredHolder `getId()` 正确（命名空间来自 modid），但 `getKey()` 因 registryKey 为 null 走兜底分支
   （真实返回 `ResourceKey.create(registryKey, id)`）；FD 后续 `ModBiomeModifiers.<clinit>` 未用 holder.getKey，故当前链不触达，
   但 Mekanism 式 `DeferredHolder.getKey()`/`get key()` 调用方会拿到 null。现在注册表实例已可用，建议改为 `create(reg.key(), modid)`。
4. **【FD-1.21.1 后续缺口预览（javap -v 全部 235 类，`fd_neoforge_refs.txt`）】** 引用而 src 缺席的 NeoForge 类（按类名）：
   `common/loot/AddTableLootModifier`、`common/loot/LootTableIdCondition`、`common/loot/CanItemPerformAbility`、`common/crafting/DifferenceIngredient`、
   `common/util/RecipeMatcher`、`common/BasicItemListing`、`common/IShearable`、`common/FarmlandWaterManager`、`common/extensions/IItemStackExtension`、
   `common/world/BiomeModifiers`、`common/world/ModifiableBiomeInfo`、`common/data/{AdvancementProvider,BlockTagsProvider,GlobalLootModifierProvider,SoundDefinition,SoundDefinitionsProvider}`、
   `event/entity/living/LivingEntityUseItemEvent`、`client/event/{ClientTickEvent,RegisterRecipeBookCategoriesEvent}`、`fml/common/asm/enumextension/EnumProxy`
   （构造链当前只触达第 1 条；其余为事件期 / datagen 期）。
5. **【构建】** `dist/nexus-loader-fat.jar`（10:49）内 `NeoForgeRegistries` 仍为 18 键/无 Registry 字段的旧桩、`ForgeRegistries` 缺 12 外层字段——需重建后本轮修复才进入共享产物。
6. **【StubGenerator】** 生成面按「样本引用」取字段导致 `NeoForgeRegistries` 丢失 FD 引用的 Registry 字段与 `Keys.BIOME_MODIFIERS`；
   两文件头已写明审计面与保留段，重跑生成器须保留；真实键名全集可从本文件 javadoc 的审计表取得。
