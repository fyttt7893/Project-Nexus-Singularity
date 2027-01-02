# SA-8.12 Registries / ResourceKey 常量初始化（Round 8）

## STATUS
**DONE**（Registries 131 个 `ResourceKey` 常量全部由 null 桩改为真实语义初始化；`ResourceKey.createRegistryKey` 补齐；
任务指定编译 rc=0；冒烟 17 PASS / 0 FAIL / 3 下一缺口（非本代理文件）；真实 Mekanism 1.21.1 字节码 + 端到端 ClientHarness
before/after 闭环：SoundHandler `createRegistryKey` NSME 消失，`registerRenderers` 链由 `createHolder` NPE 推进到
`EntityRobit.registerGoals` VerifyError。零 ASM、零 git、零游戏启动、dist/ 未重建。）

## CHANGES（仅本代理两个文件）

### 1. `src/net/minecraft/resources/ResourceKey.java`
- **新增** `public static <T> ResourceKey<Registry<T>> createRegistryKey(ResourceLocation location)`。
  javap 核对（1.21.1 真实类 `akq`，`javap -p -v`）：`a(akr)` descriptor `(Lakr;)Lakq;`，Signature
  `<T:Ljava/lang/Object;(Lakr;)Lakq<Ljz<TT;>;>;` → mojmap `<T> ResourceKey<Registry<T>> createRegistryKey(ResourceLocation)`；
  字节码 = `getstatic lu.a; aload_0; invokestatic a(akr,akr)`，`lu.a = new ResourceLocation("root")`（`lu.<clinit>` ldc "root"）。
  行为级：`new ResourceKey(ROOT_REGISTRY_NAME, location)`（新增私有常量 `ROOT_REGISTRY_NAME = new ResourceLocation("root")`，
  故 `registry()` == `minecraft:root`、`location()` == 入参，与真实一致；不做内部缓存、不覆写 equals——真实 `akq` 方法面亦无
  equals/hashCode 覆写（靠 Interner 保同一性），本桩保持 new 实例）。
- **泛型同步收紧** `create`：原 `create(ResourceKey<? extends T>, ResourceLocation)` → 真实形
  `create(ResourceKey<? extends Registry<T>>, ResourceLocation) -> ResourceKey<T>`（Signature `akq.a(akq,akr)`：
  `<T:Ljava/lang/Object;>(Lakq<+Ljz<TT;>;>;Lakr;)Lakq<TT;>;`）。擦除面不变
  `(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/resources/ResourceKey;`，
  mod 字节码零影响；内核 109 个引用 ResourceKey 的源文件全部编译通过（见 COMPILE）。
- `of(ResourceLocation, ResourceLocation)`、`location()`、`registry()`、`toString()` 保持不变。

### 2. `src/net/minecraft/core/registries/Registries.java`
- 131 个 `public static ResourceKey X = null;` → `= createRegistryKey("<path>")`，`createRegistryKey(String)` 为新增**私有**静态助手
  （真实 `lu.a(String)`：`private static <T> ResourceKey<Registry<T>> createRegistryKey(String)` = `ResourceKey.createRegistryKey(new ResourceLocation(name))`；
  本桩用 `new ResourceLocation("minecraft", name)` 等价形态，与任务要求一致）。字段保持 `public static` 非 final、裸 `ResourceKey`
  （内核桥接可反射写入；mod 字节码只看擦除）。StubGenerator 再生成时按 `existsInSrc` 跳过本文件，不会回退。
- 注册表路径来源（全部为真实 1.21.1 `Registries.<clinit>` 字面值，`javap -c lu` 解析 111 个 putstatic）：
  - **mojmap 名字段**（ENTITY_TYPE、BIOME、CONFIGURED_FEATURE…）：mojmap 名 → 真实路径（含 `worldgen/` 前缀：BIOME=`worldgen/biome`、
    CONFIGURED_CARVER/FEATURE、PLACED_FEATURE、STRUCTURE、DENSITY_FUNCTION、NOISE、TEMPLATE_POOL 为非前缀 `template_pool` 等；
    特例 DIMENSION/LEVEL_STEM 均为 `dimension`）。CHICKEN_VARIANT/COW_VARIANT/PIG_VARIANT 为 1.21.5+ 名（1.21.1 无），按同名小写派生。
  - **混淆短名字段**（B、aC、z、bj…56 个）：按 `data/mappings/1.21.1_client_mappings.txt`（obf→mojmap）解析；1.21.1 无该名时回退
    1.21.6（bj=STRUCTURE、bm=TEST_INSTANCE、bp=TRIM_MATERIAL、bs=WOLF_SOUND_VARIANT）。每行注释标明 `混淆名 <版本> obf X = NAME → minecraft:<path>`。
  - **SRG 字段**（f_256747_…32 个）：`data/mappings/mcp_config_1.20.1.zip!/config/joined.tsrg`（`jc` = Registries，`f_xxx → 1.20.1 obf`）
    + `1.20.1_client_mappings.txt` → mojmap 名（例：`f_256939_` = obf `s` = ENTITY_TYPE；`f_256747_` = obf `e` = BLOCK）。
  - 结果：131 字段 / 77 个互异路径（跨版本别名共享路径，如 `z` 与 `f_256939_` 同为 `entity_type`）。
  - 注意：短名字段跨版本歧义（`B` 在 1.20.4 obf 为 GAME_EVENT，在 1.21.1 为 FEATURE_SIZE_TYPE），按任务要求以 1.21.1 为准。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa8_12_classes src/net/minecraft/core/registries/Registries.java src/net/minecraft/resources/ResourceKey.java
# rc=0（仅 Registry.java unchecked 提示）
```
- 依赖面回归：`rg -l ResourceKey src` → 109 个内核源文件（DeferredHolder/DeferredRegister/Registry/BuiltInRegistries/ForgeKernel…）
  `javac -sourcepath src -d /tmp/sa8_12_dep_classes` → **rc=0**。
- 全树编译（`scripts/build.sh` 同参）当前 rc=1，但错误全在其它代理并发修改中的文件（`NeoForgeRegistries.java` javadoc 转义损坏、
  `LegacyRandomSource/WorldgenRandom/XoroshiroRandomSource extends RandomSource`、`RenderLivingEvent` EntityModel 泛型、
  bukkit `Player` Audience 默认方法冲突）——与本代理两文件无关（排除后本代理相关闭包 rc=0）。

## SMOKE
冒烟程序 `/home/z/sa8_12_work/Sa812Smoke.java`（输出 `/home/z/sa8_12_work/smoke_{baseline,after,after_tree}.out`）；classpath
= 叠加层 → `dist/nexus-loader-fat.jar` → `dist/lib/*` → `data/component_pool/Mekanism-1.21.1-10.7.20.86.jar`。叠加层两种：
① `/tmp/sa8_12_two`（仅本代理 2 个 class）；② `/tmp/sa8_12_dep_classes`（当前源树 109 文件 + 依赖闭包）。两者结果一致。
```
baseline（fat jar，无叠加）: SA-8.12 SMOKE RESULT pass=2  fail=11 known_gap=0
after   ①/②              : SA-8.12 SMOKE RESULT pass=17 fail=0  known_gap(next, not this agent)=3
```
- A Registries（9 PASS）：`ENTITY_TYPE` 非 null（`minecraft:root/minecraft:entity_type`）；`location()==minecraft:entity_type`、
  `registry()==minecraft:root`；类 == ResourceKey；131 个 public static ResourceKey 字段全部非 null 且 namespace=minecraft；
  77 个互异路径；15 项抽查（BLOCK/ITEM/FLUID/BIOME/CONFIGURED_FEATURE/DIMENSION/bb/z/f_256939_/f_256747_/bj/aF/bm/f_256858_/CHICKEN_VARIANT）全中；
  类内仅声明私有 `createRegistryKey(String)` 助手（真实 `lu.a` 形态）。
- B `ResourceKey.createRegistryKey`（6 PASS）：`getDeclaredMethod("createRegistryKey", ResourceLocation.class)` 解析（baseline
  `NoSuchMethodException`，即端到端日志中的 NSME 形态）；泛型返回类型字符串 == `ResourceKey<Registry<T>>`；调用产物
  `location()` 同一、`registry()==minecraft:root`；`create(ENTITY_TYPE, mekanism:flame)` → `registry=minecraft:entity_type location=mekanism:flame`
  （baseline 此点 NPE：`ResourceKey.create(null, id)`）。
- C 内核 DeferredRegister 链（2 PASS）：`DeferredRegister.create(Registries.ENTITY_TYPE,"mekanism").register("flame",…)` → holder id
  `mekanism:flame`，`getKey()` = `minecraft:entity_type/mekanism:flame`（baseline `getKey()` null）。
- D 真实 `mekanism.common.registries.MekanismEntityTypes.<clinit>`（`new EntityTypeDeferredRegister("mekanism")` →
  `getstatic Registries.ENTITY_TYPE` → `MekanismDeferredRegister(ResourceKey,String)` → `register` → `createHolder` → `DeferredHolder.<init>(ResourceKey)`，
  BehaviorProbe 可见）：baseline **NPE @ ResourceKey.create（null 常量）** → after **本缺口消失**，下一缺口
  `VerifyError: Bad type on operand stack @ mekanism.common.entity.EntityRobit.registerGoals()`（`EntityRobit` 不可赋给 `net/minecraft/world/entity/Mob`：
  桩 `PathfinderMob extends Entity` 跳过了 `Mob`/`LivingEntity`，非本代理文件）。
- E 真实 `mekanism.api.MekanismAPI.<clinit>`（`registryKey` → `ResourceKey.createRegistryKey`，SoundHandler 同根）：baseline
  **NSME createRegistryKey @ MekanismAPI.registryKey(MekanismAPI.java:52)** → after 缺口消失，下一缺口
  `NullPointerException: Cannot invoke RegistryBuilder.sync(boolean) because the return value of RegistryBuilder.defaultKey(ResourceKey) is null`
  （`net/neoforged/neoforge/registries/RegistryBuilder` 流式方法桩全部 `return null`，非本代理文件）。
- F 真实 `mekanism.client.ClientRegistration.registerRenderers(RegisterRenderers)`：baseline NPE/NoClassDefFound（MekanismEntityTypes 初始化失败）
  → after 推进至 D 的 `EntityRobit` VerifyError（`NoClassDefFoundError: Could not initialize class MekanismEntityTypes`）。

端到端（真实 `nexus.load.ClientHarness`，`-Dnexus.side=client`，fat jar + lib/* + client-1.21.1.jar + libraries/*，Mekanism jar；
输出 `/home/z/sa8_12_work/run/{baseline,after}.out`，rc 均 0，`CLIENT-HARNESS verdict=NEXUS_LOADED` 无回归）：
- baseline L107：`[FORGE] mod=mekanism stage=STATIC_SUBSCRIBE verdict=LINKAGE_MEMBER_MISSING class=mekanism.client.sound.SoundHandler
  cause=NoSuchMethodError ResourceKey.createRegistryKey(ResourceLocation) at mekanism.api.MekanismAPI.registryKey(MekanismAPI.java:52)`
- after L107-109：上述 NSME 行**消失**，变为 `BehaviorProbe RegistryBuilder.<init>(ResourceKey)` → `RegistryBuilder.defaultKey(ResourceKey)` →
  `verdict=STATIC_INIT_FAILED class=SoundHandler cause=NullPointerException … RegistryBuilder.defaultKey(...) is null`。
- LINKAGE_MEMBER_MISSING 计数 5 → 4；其余诊断行逐字一致。

## REQUESTS
1. **[P1] `net.neoforged.neoforge/registries/RegistryBuilder` 流式桩返回 null**（`defaultKey/sync/onBake/create/withIntrusiveHolders` 均 `return null`）：
   现为 `MekanismAPI.<clinit>`（SoundHandler STATIC_SUBSCRIBE 阶段）首缺口。真实调用链（Mekanism 1.21.1 字节码实证，MekanismAPI.<clinit> ×4）：
   `new RegistryBuilder(ResourceKey)` → `.defaultKey(ResourceKey) -> RegistryBuilder`（返回 this 并记录键）→ `.sync(boolean) -> RegistryBuilder` /
   `.withIntrusiveHolders() -> RegistryBuilder`（返回 this）→ `.create() -> net.minecraft.core.Registry`（桩返回类型已正确，仅返回 null；
   真实应返回按键/默认键构造的注册表实例；Mekanism 紧接 `checkcast DefaultedRegistry` 存入 `CHEMICAL_REGISTRY`，null 会在 checkcast 处 NPE）。
2. **[P1] 桩 `net.minecraft.world.entity.PathfinderMob extends Entity`**（跳过 `Mob`/`LivingEntity`）：`EntityRobit extends PathfinderMob`
   在 `registerGoals()` 的 `invokespecial`/`Mob` 形参处 VerifyError，现为 `MekanismEntityTypes.<clinit>` / `registerRenderers` 链首缺口。
   需 Mob 属主补 `PathfinderMob extends Mob`、`Mob extends LivingEntity` 继承边（真实 1.21.1）。
3. **[P3] `BuiltInRegistries` 用 `ResourceKey.of(name, name)` 等效 createRegistryKey**（`BuiltInRegistries.java:367-370`，非本代理文件）：
   真实为 `ResourceKey.createRegistryKey(...)`，`registry()` 应为 `minecraft:root` 而非自身名；现 `ResourceKey.createRegistryKey` 已可用，
   建议 BuiltInRegistries 属主切换以与真实一致（`DeferredRegister.create(BuiltInRegistries.X, modid)` 派生键的 registry 随之变化）。
4. **[说明·短名字段歧义]** `Registries` 的混淆短名字段（B、C、D…aY、bb、e、f、i、s、u、v、z）在生成语料中跨目标版本复用
   （1.20.4 / 1.21.1 / 1.21.6 各自 obf 名），本文件按任务要求以 1.21.1 为准；若加载器对 1.20.4 目标的 mod 走 `ForgeSrgRemapper`
   翻译链（obf→宿主名），这些短名字段不会被直接命中，无影响；若直接命中，1.20.4 目标 mod 会拿到 1.21.1 语义的键
   （如 `Registries.B` → feature_size_type 而非 game_event）。
5. **[集成] dist/ 未重建**：本批仅源树 + `/tmp/sa8_12_classes`（叠加验证）。集成时 `Registries`/`ResourceKey` 需随 fat jar 发布，
   否则 Mekanism SoundHandler 仍报 `createRegistryKey` NSME、`MekanismEntityTypes` 仍在 `createHolder` NPE。
6. **[P3·扫描顺带] `ResourceKey` 真实方法面尚缺** `isFor(ResourceKey<? extends Registry<?>>)`（`akq.c`）、
   `cast(ResourceKey<? extends Registry<E>>)`（`akq.d` → Optional）、静态 `codec`/`streamCodec`（`akq.a/akq.b`）；当前语料无直接引用（StubGenerator 未生成），
   仅作备忘。
