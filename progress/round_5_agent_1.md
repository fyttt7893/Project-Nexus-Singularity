# Round 5 · SA-5.1 — NSME Top-1/Top-3 桩缺口根修（ModList / DeferredHolder / DeferredRegister）

- 日期：2027-01-02 · 子代理：SA-5.1（Round 5）
- 拥有文件（仅改这三份）：`src/net/neoforged/neoforge/registries/DeferredHolder.java`、
  `src/net/neoforged/neoforge/registries/DeferredRegister.java`、`src/net/neoforged/fml/ModList.java`
- 对象：混沌 NSME 报告（`results/round_1` + `results/round_6` 的 `nexus-loader.log` `[NSME-RESOLVE]` 行）84 个未解析缺口 Top-2：
  ×24 `DeferredHolder.create(Lakq;Lakr;)`（12/轮 × 2 轮）、×12 `net/neoforged.fml.ModList.get()`（6/轮 × 2 轮；
  另有 ×12 `net.minecraftforge.fml.ModList.get()`——Forge 孪生，非本代理文件，见 REQUESTS #5）。

## STATUS

**DONE（三文件补齐 + javac rc=0 + 纯 JVM 双冒烟 PASS；dist/ 未重建，待主代理集成构建）**

- 冒烟 A（反射行为 + NSME 解析梯 api-face）：**34/34 PASS**——混沌报告原文诊断在 overlay 下
  `outcome=RESOLVED path=api-face-present`（baseline 同 JVM 复跑仍 MISS，对照成立）。
- 冒烟 B（生产同构舱：TranslationEngine LEGACY_MOJMAP 会话 + NexusClassLoader 重映射管线 + nexus-api.jar 舱内副本 +
  真实 client-1.21.1.jar 宿主 + Mekanism-1.21.1 真实类）：baseline 逐字复现两条 NSME；after 全部清除
  （`mekanism.common.Mekanism` CLASS-INIT-OK、`MekanismHooks` 实例化、`BasicWashingRecipe.<clinit>` 经
  `create(akq,akr)` 取到 Holder、`ForgeKernel.loadMod` busSubscribers 5→6）。

## ROOT-CAUSE（证据链）

1. **Top-1 参数类型纠偏**：`akq`/`akr` 不是 Holder/Object，而是 1.21.1 官方 client mappings
   `net.minecraft.resources.ResourceKey -> akq:`（`data/mappings/1.21.1_client_mappings.txt:53760`）/
   `net.minecraft.resources.ResourceLocation -> akr:`（:53791）；Holder=`jm`、Registry=`jz`。
   真实签名 = `create(ResourceKey, ResourceLocation)`，组件池 146 jar 常量池 Memberref 聚合同证：
   Mekanism-1.21.1 ×29 / create-1.21.1 ×3 引用
   `create(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;)DeferredHolder`；
   字节码语义：`BasicWashingRecipe.<clinit>` → `CHEMICAL_WASHER = create(Registries.X, id)`（存 `Holder`）；
   `FluidDeferredRegister` → `create(Registries.FLUID, id)` 作 `BaseFlowingFluid$Properties.block/bucket(Supplier)`；
   Create `AllSoundEvents$CustomSoundEntry.prepare` → `event = create(Registries.SOUND_EVENT, id)`。
   任务给出的 `create(Object,Object)` 形参**不能**命中该描述符：解析梯 `descCandidates` 精确匹配，Object 形态仍是
   `API_GAP arity/desc-widening`，且 JVM 链接期照样 NSME——故按真实签名落地（与任务"真实签名按 1.21.1 mojmap"一致，
   仅参数类型以映射实证纠偏）。
2. **Top-2**：`ModList` 桩（StubGenerator 生成面）只有 4 个实例方法，无 `static get()`；Mekanism `MekanismHooks.<init>:79` /
   `MethodData` / `MekAnnotationScanner` / `ModVersionLoadedCondition` 四类引用 `get()`（javap 实证），common @Mod 类
   `mekanism.common.Mekanism.<clinit>` 因此 CLASS_LOAD 失败（SA-4.8 REQUESTS #1 同因）。
3. **报告 hint 失真（非本代理文件）**：混沌日志对 `DeferredHolder.create` 给的是 `API_GAP owner-bytes-absent`，
   原因是 `NsmeTopPatternResolver.HostContext.stubDomainLoader()` = 内核加载器，而 `DeferredHolder` 在
   `dist/lib/nexus-api.jar`（v5 架构舱内下沉面），内核链资源流看不到——应报 `arity/desc-widening`（冒烟 A 把 api jar
   挂进 stub loader 后 baseline 即给出该 hint，见 REQUESTS #9）。

## CHANGES

### `src/net/neoforged/neoforge/registries/DeferredHolder.java`

- 新增 `public static DeferredHolder create(ResourceKey registryKey, ResourceLocation id)`：真实语义
  `ResourceKey.create(registryKey, id)` 派生条目键并绑定（只调真实 1.21.1 存在的 MC 静态，舱内重映射后
  即 `create(akq, akr)`）；`p0==null` 的非真实形态不伪造键（避免调桩域独有 `ResourceKey.of`），仅持显式位置。
- 同批补齐组件池真实引用面（聚合见文件头）：`value()`（=get()，Mekanism ×36）、`getId()`（key.location() /
  `fromNamespaceAndPath(namespace, name)`，×15）、`getKey()`（显式键或按注册表键派生，×6）、`isBound()`
  （supplier 在位，×13）、`is(ResourceKey)`（同注册表+同位置，×1）。原 `get()/getName()/create(ResourceKey)/两构造器`
  逐字保留；仍 `implements Holder, Supplier`（泛型保持原桩形态）。
- 新增包私有登记构造 `DeferredHolder(ResourceKey registryKey, String namespace, String name, Supplier)`
  （旧 `(String, Supplier)` 构造保留并委托）。

### `src/net/neoforged/neoforge/registries/DeferredRegister.java`

- 新增 `addAlias(ResourceLocation, ResourceLocation)` + `getAliases()`（MekanismItems / MekanismDataComponents /
  FarmersDelight RegistryAliases / balm NeoForgeBalmRegistrar ×3 引用 4 jar——Mekanism `ModList.get()` 修后的下一道 NSME）。
- 新增 `create(ResourceLocation registryName, String modid)`（sophisticatedcore / sophisticatedbackpacks / waystones ×3）；
  不伪造 ResourceKey（真实 `createRegistryKey` 为桩域缺口），改持注册表名。
- `create(Registry, String)` 原返回无参注册器（`getNamespace()` 恒 ""）→ 保留 modid 作命名空间。
- `register(String, Function|Supplier)` 返回的 DeferredHolder 携带注册表键 + 命名空间（`getKey/getId` 派生面）。
  `register(IEventBus)` / `createDataComponents` / `getEntries` 语义不变。

### `src/net/neoforged/fml/ModList.java`

- 新增 `public static ModList get()`：单例（真实 FML 语义：恒返回同一实例），**持有已加载 mod 容器表**
  （modId→ModContainer）。登记源：① 内核当前 mod 上下文惰性登记（`ForgeKernel.currentModId()`，mod 在自身
  `<clinit>`/构造期首次触达 `ModList.get()` 即登记为已加载；无内核上下文时静默跳过）；② 显式
  `public static void register(ModContainer)`（供 ForgeKernel 注入容器时调用，保证容器同一性，REQUESTS #8）。
- `isLoaded(String)` / `getModContainerById(String):Optional` / `forEachModContainer(BiConsumer)` 改为按容器表
  真实作答（原恒 false / null / 空转）；`getModContainerById` 未知 id → `Optional.empty()`
  （Mekanism `ModVersionLoadedCondition` 的 `isEmpty()` 分支安全）。
- 新增 `getAllScanData():List`（空表——存根域无语言加载器注解扫描，MekAnnotationScanner/Jade/JEI/AE2 迭代零次）、
  `getMods():List`（空表——无 IModInfo 数据，spark/balm 迭代零次）、`loadedModIds()`（诊断面）。
- `getModFileById(String)`：原恒 null（balm/IE/collective 直接 `.getFile().findResource` → NPE）→ 已加载 mod 返回
  `IModFileInfo` 文件视图，`findResource` 指向不存在路径（`Files.exists=false`，调用方走"未找到"分支）；未知 id → null（真实语义）。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa5_1_classes && mkdir -p /tmp/sa5_1_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa5_1_classes \
  src/net/neoforged/neoforge/registries/DeferredHolder.java \
  src/net/neoforged/neoforge/registries/DeferredRegister.java \
  src/net/neoforged/fml/ModList.java
# javac rc=0（-sourcepath 隐式闭包 1573 class 落 /tmp，仓库零落盘）
```

- javap 复核产物：`DeferredHolder.create(ResourceKey, ResourceLocation)` static、`value()/isBound()/getKey()/getId()/is(ResourceKey)` 在位；
  `ModList.get()` static、`ModList$1/$1$1` 为 IModFileInfo/IModFile 匿名视图。
- `python3 tools/ast_analyzer.py src --asm-injection-gate` → `[ASM-INJECTION] PASS`；本代理三文件零命中。
  零 ASM、零 net/minecraft 类改写、零 git 操作。

## SMOKE（纯 JVM，不启动游戏；JDK 21；产物 /tmp/sa5_1/）

overlay：`/tmp/sa5_1/overlay_kernel`（仅 ModList 4 个 class，内核域）、`/tmp/sa5_1/api_patched/nexus-api.jar`
（= `dist/lib/nexus-api.jar` + `jar uf` 本代理 DeferredHolder/DeferredRegister class）。dist/ 未动。

### A. 反射行为 + NSME 解析梯（`/tmp/sa5_1/smoke/SmokeA.java` → `SmokeA.out`，34/34 PASS）

```
java -Dnexus.home=/home/z/my-project/nexus-main -cp "/tmp/sa5_1/smoke_classes:dist/nexus-loader.jar:dist/lib/*" SmokeA
```

NSME api-face（`NsmeTopPatternResolver.resolveDiagnostic`，HostContext 带 `1.21.1_client_mappings.txt`，stubLoader=隔离 URLClassLoader）：

| 诊断（混沌报告原文） | baseline（dist） | after（overlay + patched api jar） |
|---|---|---|
| `DeferredHolder.create(akq, akr)` | MISS `API_GAP arity/desc-widening candidates=[create(ResourceKey)]` | **RESOLVED** `api-face-present:host:asm host=…DeferredHolder/create(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;)…` |
| `net.neoforged.fml.ModList.get()` | MISS `no same-name member` | **RESOLVED** `host=net/neoforged/fml/ModList/get()Lnet/neoforged/fml/ModList;` |
| `net.minecraftforge.fml.ModList.get()` | MISS | MISS（Forge 孪生非本代理文件，REQUESTS #5） |

行为断言：`get()` 非 null 且两次同一实例、static、返回 ModList；`isLoaded(mekanism)` 无上下文 false → `register(ModContainer)` 后 true；
`getModContainerById(mekanism)` 同一容器、未知 id `Optional.empty`；`forEachModContainer` 访问 1 个容器；`getModFileById(mekanism)` 为
`IModFileInfo`，`getFile().findResource(...)` 路径不存在、未知 id null；`getAllScanData()/getMods()` 空表；
`create(registryKey,id)` static 返回 DeferredHolder、`getId()==id`、`getKey().location()==id`、未绑定 `value()==null/isBound()==false`、
`is(同位置键)` true、旧 `create(ResourceKey)` 在位、仍 Holder+Supplier；
`DeferredRegister.create(ResourceLocation,String).getNamespace()==mekanism`、`create(Registry,String)` 命名空间由 "" → mekanism、
`register(name,supplier).get()/value()==supplier 值`、`isBound()` true、`getId()==mekanism:osmium`、`getKey()` 非空、`addAlias` 登记 1 条。

### B. 生产同构舱真实链接（`/tmp/sa5_1/smoke/SmokeB.java` → `SmokeB_baseline.full` / `SmokeB_after.full`）

```
# classpath：/tmp/sa5_1/smoke_classes[:/tmp/sa5_1/overlay_kernel](after) : dist/nexus-loader.jar : dist/lib/*（去 nexus-api.jar）
java -Xmx2g -Dnexus.home=/home/z/my-project/nexus-main -cp "<cp>" SmokeB baseline|after
# 舱：TranslationEngine.boot(1.21.1_server_mappings.txt,"1.21.1",host=真实 client classpath.txt 56 项) → newLegacySession →
#     NexusClassLoader(name, Mekanism jar, session, false, nexus-api.jar) → attachLoader + NxAdapters/Material 预定义；
#     宿主 SharedConstants.tryDetectVersion + Bootstrap.bootStrap（EngineSelfTest 同款）→ 逐类 Class.forName + ForgeKernel.get().loadMod
```

| 项 | baseline | after |
|---|---|---|
| 舱内 `DeferredHolder` 重映射方法面 | `create(akq)` | **`create(akq,akr)`, `create(akq)`** |
| 舱内 `DeferredRegister` | 5 方法，无 addAlias | **7 方法，addAlias 在位** |
| `ModList` static get | `[]` | **`[get()]`** |
| `mekanism.common.Mekanism` `<clinit>`（P0 链） | `NoSuchMethodError: ModList.get()` | **CLASS-INIT-OK** |
| `MekanismHooks.<init>:79` | `NoSuchMethodError: ModList.get()` | **INSTANTIATED** |
| `BasicWashingRecipe.<clinit>` → `create(akq,akr)` | `NoSuchMethodError: DeferredHolder.create(akq, akr)` | **CLASS-INIT-OK，`CHEMICAL_WASHER=DeferredHolder@… loader=舱`** |
| `ForgeKernel.loadMod` | constructed=true busSubscribers=5 | constructed=true **busSubscribers=6**（ClientHolidayInfo 由 ModList 跟随失败转为成功订阅） |
| 全日志 `NoSuchMethodError` 家族 | ModList.get / DeferredHolder.create(akq,akr) | **0 条**（仅余 CNFE/NPE/ICCE，见 REQUESTS） |

after 残余（均为既有、非本代理文件）：`ObfuscationReflectionHelper$UnableToFindFieldException` 嵌套类缺失（SA-4.8 #2）、
`RegistryBuilder.defaultKey(akq)` 返回 null → `sync` NPE、`LevelTickEvent$Post` 缺失、`Font has interface aya as super class` ICCE（宿主/舱命名空间面）。

## REQUESTS

1. **[P0·非本代理] `src/net/minecraftforge/fml/ModList.java`（Forge 孪生）**：同样缺 `static get()`（混沌 ×12，waystones-forge-1.20.1
   `ForgeBalmConfig.registerConfig:211` CONSTRUCT 阻塞；组件池 12 jar 引用）。建议照抄本代理 NeoForge 版（容器表 + 惰性登记 + getAllScanData/getMods）。
2. **[P0·Mekanism 下一道] `src/net/neoforged/neoforge/registries/RegistryBuilder.java`**：`defaultKey(ResourceKey)` 返回 null →
   `IRadiationManager.<clinit>:60` `sync(boolean)` NPE（SoundHandler STATIC_INIT_FAILED）。行为级：`defaultKey` 返回 `this`。
3. **[P0·Mekanism 下一道] `src/net/neoforged/fml/util/ObfuscationReflectionHelper.java`**：补嵌套 `UnableToFindFieldException` /
   `UnableToFindMethodException extends RuntimeException`（SA-4.8 REQUESTS #2 原样，`ClientRegistration.<clinit>:229` catch 类型）。
4. **[P1] `src/net/neoforged/neoforge/event/tick/LevelTickEvent.java`**：补 `LevelTickEvent$Post`（MeltdownLevelData 静态订阅 CNFE）。
5. **[P1] `src/net/neoforged/fml/ModContainer.java`**：补 `getModInfo():IModInfo`（Mekanism `ModVersionLoadedCondition` 对**已加载** mod 的
   非 empty 分支会 `getModInfo().getVersion()`；本代理 `getModContainerById` 现对已加载 mod 返回容器，该分支变为可达）。
6. **[P1] 新文件（非本代理）**：`DeferredRegister$Items` / `DeferredRegister$Blocks` 嵌套桩（AE2 / ironchest `createItems/createBlocks` ×4 引用），
   以及 `DeferredRegister.createItems(String)/createBlocks(String)`（本代理文件，待嵌套类落地后一行补齐）。
7. **[P1] 宿主/舱命名空间**：`MekanismRenderer` → `IncompatibleClassChangeError: class net.minecraft.client.gui.Font has interface aya as super class`
   （Mekanism 侧 `net.minecraft.client.gui.Font` mojmap 引用 vs 宿主 obf 接口），需翻译层 owner 判定。
8. **[P2·集成] ForgeKernel 容器同一性**：`modContainerProxy` 构造 `new ModContainer(modId)` 后调一行 `net.neoforged.fml.ModList.register(container)`，
   使 `getModContainerById` 返回注入给 mod 的同一实例（缺省时惰性登记已可用，仅同一性差异）。
9. **[P2·诊断精度] `NsmeTopPatternResolver.HostContext.stubDomainLoader()`**：内核加载器看不到 `dist/lib/nexus-api.jar` 的资源流，
   所有 MC 类型 API 桩（DeferredHolder/DeferredRegister/RegistryBuilder…）的 api-face 核验恒报 `owner-bytes-absent` 而非可行动的
   `arity/desc-widening candidates=[…]`。建议 stub loader 增加只读资源源 `dist/lib/nexus-api.jar`（冒烟 A 实证：挂入后 baseline 即给出正确 hint）。
10. **[决策] `DeferredHolder.create(ResourceKey, ResourceLocation)` 的 `get()`**：键绑定 Holder 在存根域无注册表取值面，`get()` 为 null
    （真实 NeoForge 惰性注册表取值）。当前组件池调用方均只存引用/作 Supplier 传递，未在探测期取值；若后续出现探测期 `get()` NPE，
    可在 DeferredRegister↔DeferredHolder（均本代理文件）间加舱内按键索引（需评估舱卸载泄漏面）。
11. **[集成] dist/ 重建**：本代理未重建 `dist/`（并行代理互斥）；`scripts/build.sh` 的 `split-kernel-api.py` 会自动把 DeferredHolder/
    DeferredRegister 分到 `nexus-api.jar`、ModList 留 `nexus-loader.jar`（本代理冒烟 overlay 同构）。集成后请用
    `scripts/dual_end_test_runner.sh` 复跑 Mekanism-1.21.1 与 create-1.21.1 双端，确认 NSME 报告 Top-1/Top-2 消账。
