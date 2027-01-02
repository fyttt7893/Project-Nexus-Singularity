# Round 8 · SA-8.2 — BuiltInRegistries 字段实例初始化（SA-7.5 REQUEST #1 / SA-6.6 REQUEST #2 承接）

## STATUS
DONE（BuiltInRegistries 全部 83 个注册表字段 + 1 个 ResourceKey 字段在 `<clinit>` 实例化；
67 个 SRG 别名 + 1 个 RL 别名与 mojmap 字段**同实例**；编译 0 error；
FD-1.21.1 PLAIN 链与 FD-1.20.1 SRG 链复跑：`PLACEMENT_MODIFIER_TYPE`/`f_256986_` 的 NPE 消失，
`Registry.key()` / `m_123023_()` 可调；两条链各推进到下一缺口，见 SMOKE / REQUESTS）。
改动文件（仅领地内两处）：
- `src/net/minecraft/core/registries/BuiltInRegistries.java`（新增第四段：静态初始化器 + 3 个私有工厂）
- `src/net/minecraft/core/MappedRegistry.java`（新增嵌套类 `DefaultedMappedRegistry<T>`；`byValue` private→protected）

纪律：未改其它 net/minecraft、net/neoforged 文件；无手写 ASM；未 git 操作；未启动游戏；
编译/冒烟全部在 /tmp/sa8_2_classes、/tmp/sa8_2/fatx（当前 fat 解包）、/tmp/sa8_2_reg、/home/z/sa8_2_scratch 隔离目录完成。
注：`dist/nexus-loader-fat.jar`（10:49）已含 SA-7.5 的 Registry/MappedRegistry，但 BuiltInRegistries 仍为字段全 null 的旧版——
冒烟以 `/tmp/sa8_2_classes` 前置验证；共享产物需重建后生效（REQUESTS #5）。

## CHANGES
### 0. 审计（真实字节码，非猜测）
- `javap -c -p real_client/1.21.1/client-1.21.1.jar lt`（= BuiltInRegistries）`<clinit>` 逐字段解析：
  `getstatic lu.X → [ldc 默认键] → invokestatic lt.a/b → putstatic lt.Y`，共 80 个 putstatic
  （aD = WRITABLE_REGISTRY 私有 + 79 个 public；aA REGISTRY = WRITABLE_REGISTRY，键 `minecraft:root`）。
- `javap -c -p ... lu`（= Registries）`<clinit>`：110 个 `ldc "<name>" → withDefaultNamespace → createRegistryKey → putstatic`，
  得到注册表名字串全集（BuiltInRegistries 内 worldgen/* 前缀的 20 个、block_type、trigger_type（单数）等与 mojmap 字段名不逐一等同）。
- 默认键字串同为 lt `<clinit>` ldc 常量：GAME_EVENT=step、FLUID=empty、BLOCK=air、ENTITY_TYPE=pig、ITEM=air、
  CHUNK_STATUS=empty、VILLAGER_TYPE=plains、VILLAGER_PROFESSION=none、MEMORY_MODULE_TYPE=dummy、SENSOR_TYPE=dummy（1.21.1 共 10 个 DefaultedRegistry）。
- 1.20.4 名（`client-1.20.4.jar kd`/`ke` 同法）：BANNER_PATTERN=banner_pattern、DECORATED_POT_PATTERNS=decorated_pot_patterns（复数）、
  ENCHANTMENT=enchantment、PAINTING_VARIANT=painting_variant（默认 kebab）、POTION 在 1.20.4/1.20.1 为 DefaultedRegistry（默认 empty）。
- 1.20.1 SRG 别名表：`mcp_config_1.20.1.zip!config/joined.tsrg` jb（obf→SRG，71 字段）× `1.20.1_client_mappings.txt` jb（mojmap→obf）
  联立 → 68 个 public SRG 字段的 mojmap 对应与 SA-6.6 写在行尾的注释**逐条一致**（脚本 diff 为空）；
  仅两处声明类型与 1.21.1 字段不同：`f_256779_`（ResourceLocation ROOT_REGISTRY_NAME）、`f_256980_`（DefaultedRegistry POTION vs 1.21.1 Registry）。
- 真实 1.21.1 `DefaultedMappedRegistry -> jg`：`extends ju<T> implements jh<T>`，ctor `(String, ResourceKey, Lifecycle, boolean)`；
  存根树**没有**该顶层类。

### 1. MappedRegistry.java —— 嵌套类 `DefaultedMappedRegistry<T>`（public static）
- `extends MappedRegistry<T> implements DefaultedRegistry`（**raw**）：WritableRegistry 已 raw 继承 Registry，
  `implements DefaultedRegistry<T>` 被 javac 拒绝（实测："Registry cannot be inherited with different arguments: <T> and <>"），与 SA-7.5 的 raw 口径一致；
  invokeinterface 描述符不受影响（字段描述符 `Lnet/minecraft/core/DefaultedRegistry;` / `Lnet/minecraft/core/Registry;` 由字段声明决定）。
- ctor 按真实 jg 形态 `(String defaultKey, ResourceKey, Lifecycle, boolean intrusiveHolders)`，委托 super 的 3 参 ctor；
  `getDefaultKey()` 返回 `withDefaultNamespace(defaultKey)`；`byId(int)` 显式委托 MappedRegistry 值面；`containsValue` = byValue.containsKey
  （避免 DefaultedRegistry 接口 default 的 null/false 语义遮蔽真实值面）。
- `byValue` 存储字段 private → protected（嵌套类 containsValue 复用；真实 ju 的 byValue 为 private，可见性不参与链接）。
- 其余 MappedRegistry 面零改动（SA-7.5 的 2 ctor + 32 覆写原样）。

### 2. BuiltInRegistries.java —— 第四段 `<clinit>`（字段声明行与 `= null` 原样保留，链接面不变）
- 三个私有工厂（私有，不进链接面）：
  - `registryKey(name)`：`ResourceKey.of(withDefaultNamespace(name), 同)`——等效真实 `ResourceKey.createRegistryKey`
    （ResourceKey 领地尚无该命名的静态工厂，仅 `of`/`create`，按任务"已有路径"口径）。
  - `simple(name)`：`new MappedRegistry(registryKey(name), Lifecycle.stable())`（真实 registerSimple）。
  - `defaulted(defaultKey, name)`：`new MappedRegistry.DefaultedMappedRegistry(defaultKey, registryKey(name), Lifecycle.stable(), false)`
    （真实 registerDefaulted(key, defaultKey)）。
  - 单字段构造 Throwable → stderr 告警 + 置 null，不阻断 `<clinit>`（其余字段照常可用）。
- 1.21.1 段 79 字段按 lt a..aA 声明序实例化，行尾注释 = obf 名；1.20.4 段 4 字段按 1.20.4 名；REGISTRY 键 `minecraft:root`。
- SRG 段 68 字段：67 个 `f_xxx_ = MOJMAP_FIELD;`（同实例），`f_256779_ = withDefaultNamespace("root")`；
  **POTION**：局部 `potion = defaulted("empty","potion")` 同时赋给 `POTION`（1.21.1 Registry 型）与 `f_256980_`（1.20.1 DefaultedRegistry 型）。
- `[legacy] e/f`（RegistryBlocks 型，v9.1 自 146 jar 引用面收录、无真实对应）保持 null（不属"注册表字段"）。
- `<clinit>` 起始记一条 BehaviorProbe（`BuiltInRegistries.<clinit>`），便于日志观测。
- 类头注释补一行：StubGenerator 重跑时须保留四段。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa8_2_classes src/net/minecraft/core/registries/BuiltInRegistries.java src/net/minecraft/core/MappedRegistry.java
```
→ **exit 0**（-sourcepath 隐式编译 Registry/DefaultedRegistry/WritableRegistry/ResourceKey/ResourceLocation 等 31 个源，全部通过）。
javap 复核：`BuiltInRegistries` 153 个 public static（无 final，链接面与 SA-6.6 完全一致）+ `static {}`；
`MappedRegistry$DefaultedMappedRegistry` = `<init>(String,ResourceKey,Lifecycle,boolean)` + `getDefaultKey()/byId(int)/containsValue(Object)`，
`implements net.minecraft.core.DefaultedRegistry`。
回归面（同命令口径显式编译 DefaultedRegistry / RegistryAccess / IRegistry / IRegistryWritable / RegistryBlocks / ResourceKey / WritableRegistry → /tmp/sa8_2_reg）：exit 0。

## SMOKE（类路径 `/home/z/sa8_2_scratch : /tmp/sa8_2_classes : /tmp/sa8_2/fatx : lib/*`；fatx = dist/nexus-loader-fat.jar（10:49）解包）

**0. 自检 Sa82SelfCheck**（反射遍历 BuiltInRegistries 全部 public static 字段；SRG→mojmap 期望表直接解析源文件行尾注释）
```
SUMMARY registries(mojmap+1.20.4)=83 defaulted=12 srgAliases=68 expectedSrg=68 failures=0   → exit 0
```
断言项：全部 Registry/DefaultedRegistry 型字段非 null 且为 MappedRegistry；`key()` 与 `m_123023_()` 返回同一 ResourceKey；
`registry() == location()`；`registryLifecycle() == Lifecycle.stable()`；DefaultedRegistry 型字段必为 defaulted 实例；
每个 SRG 字段 `==` 其 mojmap 对应（含 f_256980_ == POTION、f_257047_ == REGISTRY）；f_256779_ = minecraft:root。
名字表核对（节选）：PLACEMENT_MODIFIER_TYPE = minecraft:worldgen/placement_modifier_type（注意：SA-7.5 手工注入时用的是
minecraft:placement_modifier_type，与真实不符；本轮按真实 lu 字串常量修正）、CARVER = worldgen/carver、BLOCK_TYPE = block_type、
TRIGGER_TYPES = trigger_type、REGISTRY = root、DECORATED_POT_PATTERN(1.21.1)=decorated_pot_pattern vs DECORATED_POT_PATTERNS(1.20.4)=decorated_pot_patterns。

**1. FD-1.21.1（FarmersDelight-1.21.1-1.3.4.jar）PLAIN（无任何注入）**
```
ASSERT PLACEMENT_MODIFIER_TYPE != null : true -> Registry[minecraft:worldgen/placement_modifier_type/minecraft:worldgen/placement_modifier_type (0 entries)]
ASSERT f_256986_ == PLACEMENT_MODIFIER_TYPE : true
ASSERT Registry.key() callable : minecraft:worldgen/placement_modifier_type/...
ASSERT m_123023_() callable : minecraft:worldgen/placement_modifier_type/...
PREDEFINED=2
ROOT-CAUSE java.lang.NoSuchFieldError: Class net.neoforged.neoforge.registries.NeoForgeRegistries
    does not have member field 'net.minecraft.core.Registry BIOME_MODIFIER_SERIALIZERS'
    at nexus-isolated//vectorwing.farmersdelight.common.registry.ModBiomeModifiers.<clinit>(ModBiomeModifiers.java:33)
    at nexus-isolated//vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:51)
```
← SA-7.5 PLAIN 的 NPE（:50 `Registry.key()` on null PLACEMENT_MODIFIER_TYPE）**消失**，ModPlacementModifiers.<clinit> 通过，
FarmersDelight.<init> 推进 :50 → :51，抵达与 SA-7.5 INJECT 相同的下一缺口（无需注入）。

**2. FD-1.20.1（FarmersDelight-1.20.1-1.3.4.jar，reobf SRG）ModPlacementModifiers.<clinit>**
```
BehaviorProbe: net.minecraft.core.registries.BuiltInRegistries.<clinit> :: <clinit>()V
BehaviorProbe: net.minecraft.core.MappedRegistry.key :: key()          ← f_256986_.m_123023_()
ROOT-CAUSE java.lang.NoSuchMethodError: 'net.minecraftforge.registries.DeferredRegister
    net.minecraftforge.registries.DeferredRegister.create(net.minecraft.resources.ResourceKey, java.lang.String)'
    at nexus-isolated//vectorwing.farmersdelight.common.registry.ModPlacementModifiers.<clinit>(ModPlacementModifiers.java:14)
```
← SA-7.5 PLAIN 的 NPE（"f_256986_ is null"）**消失**，与 SA-7.5 INJECT 相同的下一缺口（Forge 侧 DeferredRegister 缺 ResourceKey 重载）。

冒烟原始输出：/home/z/sa8_2_scratch/selfcheck.txt、smoke_1211.txt、smoke_1201.txt（harness 源 Sa82SelfCheck/Sa82Smoke/Sa82SrgCheck.java 同目录）。

## REQUESTS
1. **【NeoForgeRegistries 领地 · FD-1.21.1 下一缺口（= SA-7.5 REQUEST #2，未动）】**
   `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS` 字段缺席（NSFE，描述符 `Lnet/minecraft/core/Registry;`）
   @ ModBiomeModifiers.<clinit>:33 ← FarmersDelight.<init>:51。需补 1.21.1 mojmap 全字段面并实例化（可直接复用
   `new MappedRegistry(key, Lifecycle.stable())`，ResourceKey 用 `ResourceKey.of(name,name)`）。
2. **【Forge DeferredRegister 领地 · FD-1.20.1 下一缺口（= SA-7.5 REQUEST #3，未动）】**
   `net.minecraftforge.registries.DeferredRegister` 存根缺 `create(ResourceKey, String)` 重载（NSME @ ModPlacementModifiers.<clinit>:14）。
3. **【Registries 领地 · 可预见的后续缺口】** `net.minecraft.core.registries.Registries` 的 131 个 ResourceKey 字段全为 null：
   mod 常见 `DeferredRegister.create(Registries.BLOCK, modid)` / `ResourceKey.create(Registries.X, id)` 会拿到 null。
   本轮已从 1.21.1 `lu.<clinit>` 提取全部 110 个 mojmap 名→注册表名字串（可直接用于 `ResourceKey.of(withDefaultNamespace(n),同)` 初始化）：
   ```
   ACTIVITY=activity ARMOR_MATERIAL=armor_material ATTRIBUTE=attribute BANNER_PATTERN=banner_pattern BIOME=worldgen/biome
   BIOME_SOURCE=worldgen/biome_source BLOCK=block BLOCK_ENTITY_TYPE=block_entity_type BLOCK_PREDICATE_TYPE=block_predicate_type
   BLOCK_STATE_PROVIDER_TYPE=worldgen/block_state_provider_type BLOCK_TYPE=block_type CARVER=worldgen/carver CAT_VARIANT=cat_variant
   CHAT_TYPE=chat_type CHUNK_GENERATOR=worldgen/chunk_generator CHUNK_STATUS=chunk_status COMMAND_ARGUMENT_TYPE=command_argument_type
   CONFIGURED_CARVER=worldgen/configured_carver CONFIGURED_FEATURE=worldgen/configured_feature CREATIVE_MODE_TAB=creative_mode_tab
   CUSTOM_STAT=custom_stat DAMAGE_TYPE=damage_type DATA_COMPONENT_TYPE=data_component_type DENSITY_FUNCTION=worldgen/density_function
   DENSITY_FUNCTION_TYPE=worldgen/density_function_type DECORATED_POT_PATTERN=decorated_pot_pattern DIMENSION=dimension
   DIMENSION_TYPE=dimension_type ENCHANTMENT=enchantment ENCHANTMENT_EFFECT_COMPONENT_TYPE=enchantment_effect_component_type
   ENCHANTMENT_ENTITY_EFFECT_TYPE=enchantment_entity_effect_type ENCHANTMENT_LEVEL_BASED_VALUE_TYPE=enchantment_level_based_value_type
   ENCHANTMENT_LOCATION_BASED_EFFECT_TYPE=enchantment_location_based_effect_type ENCHANTMENT_PROVIDER_TYPE=enchantment_provider_type
   ENCHANTMENT_VALUE_EFFECT_TYPE=enchantment_value_effect_type ENTITY_SUB_PREDICATE_TYPE=entity_sub_predicate_type
   ENTITY_TYPE=entity_type FEATURE=worldgen/feature FEATURE_SIZE_TYPE=worldgen/feature_size_type
   FLAT_LEVEL_GENERATOR_PRESET=worldgen/flat_level_generator_preset FLOAT_PROVIDER_TYPE=float_provider_type FLUID=fluid
   FOLIAGE_PLACER_TYPE=worldgen/foliage_placer_type FROG_VARIANT=frog_variant GAME_EVENT=game_event
   HEIGHT_PROVIDER_TYPE=height_provider_type INSTRUMENT=instrument INT_PROVIDER_TYPE=int_provider_type ITEM=item
   ITEM_MODIFIER=item_modifier ITEM_SUB_PREDICATE_TYPE=item_sub_predicate_type JUKEBOX_SONG=jukebox_song
   LEVEL_STEM=dimension LOOT_CONDITION_TYPE=loot_condition_type LOOT_FUNCTION_TYPE=loot_function_type
   LOOT_NBT_PROVIDER_TYPE=loot_nbt_provider_type LOOT_NUMBER_PROVIDER_TYPE=loot_number_provider_type
   LOOT_POOL_ENTRY_TYPE=loot_pool_entry_type LOOT_SCORE_PROVIDER_TYPE=loot_score_provider_type LOOT_TABLE=loot_table
   MAP_DECORATION_TYPE=map_decoration_type MATERIAL_CONDITION=worldgen/material_condition MATERIAL_RULE=worldgen/material_rule
   MEMORY_MODULE_TYPE=memory_module_type MENU=menu MOB_EFFECT=mob_effect MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST=worldgen/multi_noise_biome_source_parameter_list
   NOISE=worldgen/noise NOISE_SETTINGS=worldgen/noise_settings NUMBER_FORMAT_TYPE=number_format_type PAINTING_VARIANT=painting_variant
   PARTICLE_TYPE=particle_type PLACED_FEATURE=worldgen/placed_feature PLACEMENT_MODIFIER_TYPE=worldgen/placement_modifier_type
   POINT_OF_INTEREST_TYPE=point_of_interest_type POOL_ALIAS_BINDING=worldgen/pool_alias_binding POSITION_SOURCE_TYPE=position_source_type
   POS_RULE_TEST=pos_rule_test POTION=potion PREDICATE=predicate PROCESSOR_LIST=worldgen/processor_list RECIPE=recipe
   RECIPE_SERIALIZER=recipe_serializer RECIPE_TYPE=recipe_type ROOT_PLACER_TYPE=worldgen/root_placer_type
   RULE_BLOCK_ENTITY_MODIFIER=rule_block_entity_modifier RULE_TEST=rule_test SCHEDULE=schedule SENSOR_TYPE=sensor_type
   SOUND_EVENT=sound_event STAT_TYPE=stat_type STRUCTURE=worldgen/structure STRUCTURE_PIECE=worldgen/structure_piece
   STRUCTURE_PLACEMENT=worldgen/structure_placement STRUCTURE_POOL_ELEMENT=worldgen/structure_pool_element
   STRUCTURE_PROCESSOR=worldgen/structure_processor STRUCTURE_SET=worldgen/structure_set STRUCTURE_TYPE=worldgen/structure_type
   TEMPLATE_POOL=worldgen/template_pool TREE_DECORATOR_TYPE=worldgen/tree_decorator_type TRIGGER_TYPE=trigger_type
   TRIM_MATERIAL=trim_material TRIM_PATTERN=trim_pattern TRUNK_PLACER_TYPE=worldgen/trunk_placer_type
   VILLAGER_PROFESSION=villager_profession VILLAGER_TYPE=villager_type WOLF_VARIANT=wolf_variant WORLD_PRESET=worldgen/world_preset
   ADVANCEMENT=advancement
   ```
   （DIMENSION 与 LEVEL_STEM 同为 `dimension`，与真实一致。）
4. **【ResourceKey 领地（小面）】** 存根缺 `ResourceKey.createRegistryKey(ResourceLocation)` 静态工厂（真实 1.21.1 `acp` 有；
   mojmap 编译的 mod 若直接调用会 NSME）。本轮 BuiltInRegistries 用 `ResourceKey.of(name, name)` 等效绕过，未改该领地。
5. **【顶层 DefaultedMappedRegistry 缺席（低优先）】** 真实 1.21.1 顶层类 `net.minecraft.core.DefaultedMappedRegistry -> jg` 无存根；
   本轮以 `MappedRegistry.DefaultedMappedRegistry` 嵌套类满足 BuiltInRegistries 需要。仅当 mod 直接引用该顶层类型
   （如 `(DefaultedMappedRegistry) BuiltInRegistries.BLOCK`）才会 NoClassDefFoundError；若补顶层类，可考虑让它继承本嵌套类或由 BuiltInRegistries 改指顶层类。
6. **【Holder 领地（后续，= SA-7.5 REQUEST #4）】** MappedRegistry 的 Holder 返回面仍为空语义（getHolder×3/getAny/
   createIntrusiveHolder/wrapAsHolder/holders/getOrCreateTag、register 返回 null）；FD 构造链当前不触达，注册事件期会需要。
7. **【构建】** 共享 fat 需重建以纳入本轮 BuiltInRegistries/MappedRegistry（当前 fat 内 BuiltInRegistries 字段仍全 null）。
