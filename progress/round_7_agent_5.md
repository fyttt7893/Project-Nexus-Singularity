# Round 7 · SA-7.5 — Registry 桩接口补面（FarmersDelight 下一缺口，SA-6.6 REQUEST #1/#2 承接）

## STATUS
DONE（Registry 0 方法标记接口 → 1.21.1 mojmap 全方法面 + 1.20.1 SRG 别名；MappedRegistry 行为化；
编译 0 error；FD 1.21.1/1.20.1 两条链复跑，`Registry.key()` / `Registry.m_123023_()` NSME 均消失）。
改动文件（仅领地内两处）：
- `src/net/minecraft/core/Registry.java`（9 行标记接口 → 全方法面接口）
- `src/net/minecraft/core/MappedRegistry.java`（3 方法空壳 → 真实 ctor + 值面行为实现）

纪律：未改其它 net/minecraft、net/neoforged 文件；无手写 ASM；未 git 操作；未启动游戏；
编译/冒烟全部在 /tmp/sa7_5_classes、/tmp/sa7_5/fatx、/home/z/sa7_5_scratch 隔离目录完成。
注：`dist/nexus-loader-fat.jar`（10:21）已含 SA-6.6 的 BuiltInRegistries/PlacementModifierType 修复，
但 Registry 仍是旧标记接口——冒烟以「/tmp/sa7_5_classes 前置 + fat 解包」验证；共享产物需重建后生效。

## CHANGES
### 1. Registry.java —— 审计源：mappings `Registry -> jz` + `javap -p client-1.21.1.jar jz` 逐成员核对
- **继承面按真实 jz**：`extends com.mojang.serialization.Keyable（DFU 真实类）, net.minecraft.core.IdMap（存根接口, raw）`；
  1.21.1 Registry 不继承 HolderGetter（getHolder×3 自有声明），与 javap 一致；RegistryLoaderMarker（内核桥接标记，全仓零外部引用）保留。
- **1.21.1 实例方法面（39 个 default）**：key / byNameCodec / holderByNameCodec / keys(DynamicOps) /
  getKey / getResourceKey / get(ResourceKey) / get(ResourceLocation) / registrationInfo / registryLifecycle /
  getOptional×2 / getAny / getOrThrow / keySet / entrySet / registryKeySet / getRandom(RandomSource) / stream /
  containsKey×2 / freeze / createIntrusiveHolder / getHolder×3 / wrapAsHolder / getHolderOrThrow / holders /
  getTag / getTagOrEmpty / getRandomElementOf / getOrCreateTag / getTags / getTagNames / resetTags / bindTags /
  asHolderIdMap / holderOwner / asLookup / asTagAddingLookup。
- **1.21.1 静态注册辅助（5 个 static）**：register(Registry,String,T) / register(Registry,ResourceLocation,T) /
  register(Registry,ResourceKey,T) / registerForHolder×2。
- **IdMap 继承面补充**：getIdOrThrow(T)（真实 jr 声明、存根 IdMap 缺席，兜底保链接）。
- **设计口径（为何全 default 而非真实 abstract/default 混合）**：JVM invokeinterface 解析只要求方法存在于接口，
  abstract/default 链接等价（NSME 同消）；若按真实拆分声明 abstract，`-sourcepath` 隐式编译会把
  WritableRegistry/DefaultedRegistry 等既有实现类拉进来报「未实现抽象方法」，破坏并行领地编译面。
  每个 default 带 BehaviorProbe 记账（与 v9.1 生成器家族一致），空语义取值按真实可空性
  （get→null、getOptional/getHolder→Optional.empty()、keySet/entrySet→emptySet、containsKey→false、
  getOrThrow/getHolderOrThrow→IllegalStateException（真实 missing 行为）、registryLifecycle→stable()、freeze→this）。
- **getId 特例**：真实 jz 声明 abstract int getId(T)，但存根 IdMap 为非泛型接口（已有 default int getId(Object)），
  重复声明会 name-clash（javac 实测）→ 不重复声明；链接等价：invokeinterface Registry.getId(Object)
  沿 superinterface 解析到 IdMap.getId，描述符与真实 getId(T) 擦除一致（JVM 接口方法解析含超接口查找，
  同 List.toArray 模式）。
- **1.20.1 Forge SRG 别名（36 个 default/static，委托同语义 mojmap 方法）**：逐描述符核对源
  `mcp_config_1.20.1.zip!config/joined.tsrg` 类 `hr`（=Registry）× `1.20.1_client_mappings`（obf→mojmap）。
  关键别名：key=m_123023_、getKey=m_7981_、getResourceKey=m_7854_、getId=m_7447_、get(RK)=m_6246_、
  get(RL)=m_7745_、registryLifecycle=m_203658_、getOptional(RL)=m_6612_、getOptional(RK)=m_123009_、
  getOrThrow=m_123013_、keySet=m_6566_、entrySet=m_6579_、registryKeySet=m_214010_、stream=m_123024_、
  containsKey(RL)=m_7804_、containsKey(RK)=m_142003_、byNameCodec=m_194605_、holderByNameCodec=m_206110_、
  freeze=m_203521_、createIntrusiveHolder=m_203693_、getHolder(int)=m_203300_、getHolder(RK)=m_203636_、
  wrapAsHolder=m_263177_、getHolderOrThrow=m_246971_、holders=m_203611_、getTag=m_203431_、
  getTagOrEmpty=m_206058_、getOrCreateTag=m_203561_、getTags=m_203612_、getTagNames=m_203613_、
  resetTags=m_203635_、asHolderIdMap=m_206115_、holderOwner=m_255331_、asLookup=m_255303_、
  asTagAddingLookup=m_255014_、getRandom=m_213642_、lifecycle(Object)=m_6228_（1.20.1 专有）+
  静态 register m_122961_/m_194579_/m_122965_、registerForHolder m_263175_/m_263174_。
  obf 类型核对：acq=ResourceLocation、acp=ResourceKey、anl=TagKey、apf=RandomSource、he=Holder、hi$c=HolderSet$Named。

### 2. MappedRegistry.java —— 审计源：mappings `MappedRegistry -> ju` + `javap -p client-1.21.1.jar ju`
- 真实 ctor 双形态落地：`MappedRegistry(ResourceKey<? extends Registry<T>>, Lifecycle)` /
  `(ResourceKey, Lifecycle, boolean intrusiveHolders)`（intrusiveHolders 在 Holder 空语义下无行为差异）。
- **值面真实承载**（IdentityHashMap + LinkedHashMap）：key()/registryLifecycle() 返回 ctor 注入值；
  register(ResourceKey,T,RegistrationInfo) 登记 → get(ResourceKey)/get(ResourceLocation)/getOptional×2/
  containsKey×2/getKey/getResourceKey/registryKeySet/keySet/entrySet/size/getId/byId/byIdOrThrow/
  iterator/stream/registrationInfo 全部由真实存储派生。
- Holder 返回面保持空语义（getHolder×3/getAny/createIntrusiveHolder/wrapAsHolder/holders/getOrCreateTag/
  register 返回的 Holder$Reference→null）：Holder$Reference 存根无可构造路径（createStandAlone 恒 null，
  Holder 领地缺口），不在本领地伪造；Optional.empty() 而非 null（防 mod 立即 NPE）。
- 编译约束注：superclass WritableRegistry 已 implements raw Registry，泛型+raw 双重继承被 javac 拒绝 →
  不重复 implements Registry<T>；raw 继承下覆写按擦除等价书写（ResourceKey 参数 raw 化、返回类型可带泛型），
  invokeinterface 描述符与真实 ju 完全一致。
- 保留 v9.1 生成器原收录的 `m_203521_()`（=freeze SRG）覆写。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa7_5_classes src/net/minecraft/core/Registry.java src/net/minecraft/core/MappedRegistry.java
```
→ exit 0。javap 复核：Registry = 39 default + 5 static + 1 default(getIdOrThrow) + 36 SRG 别名；
MappedRegistry = 2 ctor + 32 覆写（值面真实）。
回归面：DefaultedRegistry / WritableRegistry / RegistryBlocks / IRegistry / IRegistryWritable /
BuiltInRegistries / ResourceKey / RegistryAccess 用同命令口径单独编译 → 全部 exit 0
（Registry 新增方法全 default，既有实现类零破坏）。
描述符核对：stub Registry 的 public 描述符集覆盖 jz 全部可外部链接成员（缺省仅 private/lambda，不可链接）；
SRG 别名描述符与 joined.tsrg hr 逐条一致。

## SMOKE（SA-6.6 冒烟复刻：NexusClassLoader(FD.jar) → predefineInto → 反射 (IEventBus, ModContainer) 构造；
类路径 `/home/z/sa7_5_scratch : /tmp/sa7_5_classes : /tmp/sa7_5/fatx : lib/*`，fatx = 当前 fat 解包 + 删影子 log4j）

**1.21.1（FarmersDelight-1.21.1-1.3.4.jar）**
- Phase PLAIN（字段保持 null）：
  `ROOT-CAUSE java.lang.NullPointerException: Cannot invoke "net.minecraft.core.Registry.key()" because
  "net.minecraft.core.registries.BuiltInRegistries.PLACEMENT_MODIFIER_TYPE" is null`
  ← ModPlacementModifiers.<clinit> ← FarmersDelight.<init>(:50)
  **断言通过：`NoSuchMethodError Registry.key()` 消失**（SA-6.6 修后冒烟的同位置 NSME → 现 NPE，
  纯字段 null 问题 = SA-6.6 REQUEST #2，BuiltInRegistries 领地）。
- Phase INJECT-MAPPED（harness 反射注入 `new MappedRegistry(ResourceKey.of(...), Lifecycle.stable())`
  → PLACEMENT_MODIFIER_TYPE，验证 REQUEST #2 路径）：
  探针序证实 `MappedRegistry.<init>` → `MappedRegistry.key()` → `DeferredRegister.create(ResourceKey,String)`
  → ModPlacementModifiers 全部 placement 登记（register/DeferredHolder 探针）→ **ModPlacementModifiers.<clinit> 通过**，
  FarmersDelight.<init> 推进 :50 → :51 → 下一缺口：
  ```
  ROOT-CAUSE java.lang.NoSuchFieldError: Class net.neoforged.neoforge.registries.NeoForgeRegistries
      does not have member field 'net.minecraft.core.Registry BIOME_MODIFIER_SERIALIZERS'
      at nexus-isolated//vectorwing.farmersdelight.common.registry.ModBiomeModifiers.<clinit>(ModBiomeModifiers.java:33)
      at nexus-isolated//vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:51)
  ```
**1.20.1（FarmersDelight-1.20.1-1.3.4.jar，reobf SRG；ModPlacementModifiers.<clinit> 直载）**
- PLAIN：`ROOT-CAUSE NullPointerException ... Registry.m_123023_() ... BuiltInRegistries.f_256986_ is null`
  @ ModPlacementModifiers.<clinit>(:14)——**`Registry.m_123023_()` NSME 消失**（SRG 别名生效），同 REQUEST #2。
- INJECT（注入 → f_256986_ SRG 槽位）：m_123023_ 返回真实 ResourceKey → 下一缺口：
  `NoSuchMethodError: 'net.minecraftforge.registries.DeferredRegister net.minecraftforge.registries.DeferredRegister.create(net.minecraft.resources.ResourceKey, java.lang.String)'`
  @ ModPlacementModifiers.<clinit>(:14)（Forge 侧 DeferredRegister 存根缺 ResourceKey 重载）。

冒烟原始输出：/home/z/sa7_5_scratch/smoke_1211.txt、smoke_1201.txt、smoke_1201_inject.txt。

## REQUESTS
1. **【BuiltInRegistries 领地 · SA-6.6 REQUEST #2 已解锁】** Registry 方法面 + MappedRegistry 双 ctor 已就绪：
   `BuiltInRegistries` 静态初始化可用 `new MappedRegistry<>(ResourceKey.of(registryName, registryName), Lifecycle.stable())`
   逐字段实例化（PLAIN 冒烟证实字段 null 是当前 1.21.1/1.20.1 两条链的共同次缺口）。
   注意：mojmap 名与 SRG 名是**两个独立 static 字段**（如 PLACEMENT_MODIFIER_TYPE 与 f_256986_），
   需初始化为**同一实例**，否则 1.20.1 reobf 链仍 NPE；DefaultedRegistry 型字段（BLOCK/ITEM 等 9 个）按真实类型实例化。
2. **【NeoForgeRegistries 领地 · FD-1.21.1 下一缺口】** `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS`
   字段缺席（NSFE，描述符 `Lnet/minecraft/core/Registry;`）@ ModBiomeModifiers.<clinit>:33 ← FarmersDelight.<init>:51。
   建议按 1.21.1 mojmap 补 NeoForgeRegistries 全字段面（同 SA-6.6 BuiltInRegistries 口径）。
3. **【Forge DeferredRegister 领地 · FD-1.20.1 下一缺口】** `net.minecraftforge.registries.DeferredRegister`
   存根缺 `create(ResourceKey, String)` 重载（NSME @ ModPlacementModifiers.<clinit>:14）；
   NeoForge 侧 DeferredRegister 已有该重载（R5-1），Forge 侧需对齐。
4. **【Holder 领地（后续）】** MappedRegistry 的 Holder 返回面（getHolder×3/getAny/createIntrusiveHolder/
   wrapAsHolder/holders/getOrCreateTag）与 Registry default 同为空语义：`Holder$Reference` 存根无可构造路径
   （createStandAlone 恒 null）。FD 构造链当前不触达，但注册事件期（DeferredRegister.register(IEventBus) 投递）会需要。
5. **【构建】** 共享 fat 需重建以纳入本轮 Registry/MappedRegistry（当前 fat 内 Registry 仍为 0 方法标记接口）。
