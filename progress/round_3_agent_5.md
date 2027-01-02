# Round 3 · SA-3.5 · Forge 服务端入口加载链加固（nexus.forge）

## STATUS

DONE（加固落地 + 编译 EXIT=0 + 纯 JVM 冒烟 33/33 PASS）。仅改动 `src/nexus/forge/**`：
`ForgeDiagnostics.java`（新增）、`ForgeEventBus.java`、`ForgeKernel.java`。未 git 操作、
未启动游戏、未手写 ASM 修改 net/minecraft 类、未触碰 `src/net/**` 桩与 `build/`。

### 对照真实 FML 构造序的审计结论（读桩面）

真实 FML：`ModLoader.load()` → 每个 mod `new FMLModContainer` → `ModContainer.constructMod()`
（无参构造 @Mod 类，Throwable 按 `ModLoadingStage=CONSTRUCT` 容器级隔离）→ `finishModLoading()`：
`LOAD_REGISTRIES`（DeferredRegister 的监听在 MOD 总线消费 Register 事件，Supplier 此刻才懒加载）
→ `COMMON_SETUP`（FMLCommonSetupEvent）→ `ENQUEUE_IMC`（InterModEnqueueEvent + IMC 分发）→ `COMPLETE`
（FMLLoadCompleteEvent）→ 之后才是服务端生命周期事件。

注：FML 桩面（ModContainer / FMLJavaModLoadingContext / DeferredRegister / IEventBus）实际位于
`src/net/minecraftforge/**`、`src/net/neoforged/**`（非名下，未改）；本轮加固全部落在 `src/nexus/forge`
（内核驱动面 + 总线引擎），桩侧缺口列 REQUESTS。

发现的 4 个服务端入口链断点（均与 BOTH_FAIL 槽位的 Forge 模组相关）：

| # | 断点 | 影响 | 处置 |
|---|---|---|---|
| 1 | **内核从未分发 `RegistryEvent.Register` / `RegisterEvent.fireAll()`**（全仓 grep 零调用；`DeferredRegister` 桩注释承诺"由 ForgeKernel 分发"） | 所有 `DeferredRegister.register(bus)` 监听永不执行，`RegistryObject.get()` 恒 null → mod 在 setup/生命周期里 NPE | 已修：批次级 `LOAD_REGISTRIES` 阶段（见 CHANGES） |
| 2 | **共享 MOD 总线逐 mod 投递 `FMLCommonSetupEvent`**（真实 FML 为每容器独立总线，每阶段一次） | N 个 Forge mod → 先加载 mod 的 setup 处理器被重复触发 N 次（enqueueWork/注册副作用翻倍） | 已修：生命周期事件每 handler 一次（`ForgeEventBus.isLifecycleOnce`） |
| 3 | **`DeferredRegister.register(bus)` 监听 lambda 归属加载器 = AppClassLoader**（声明类是内核桩 `DeferredRegister`），`unregisterAll(bay)` 清不掉 | 卸舱后泄漏监听仍被后续 Register 投递触发 → 关舱惰性装载 CNFE（R8-9 Morph 泄漏链同族） | 已修：`addListener` 归属优先取 `ForgeKernel.currentBayLoader()`（冒烟实证 purge 3→5） |
| 4 | `IEventBus.unregister(Object)` default 为 no-op、`isRegistered` 恒 false；引擎无 unregister 面 | mod 自行 bus.unregister(obj) 静默失效（register/unregister 不对称） | 引擎侧已补 `unregister/isRegistered/unregisterMod` + `ForgeKernel.unregisterEverywhere`；桩 default 接线列 REQUESTS #1 |

另：`ModContainer` 构造链异常原只拼 `diagnosticOf(t)` 一串文本，无阶段/类别判定——现按
`[FORGE] mod= stage= verdict= class= cause= at` 分类（CONSTRUCTOR_THREW / STATIC_INIT_FAILED /
STATIC_INIT_FOLLOWUP / CLASS_NOT_FOUND / LINKAGE_MEMBER_MISSING / LINKAGE_INCOMPATIBLE / LINKAGE_VERIFY /
ACCESS_DENIED / INSTANTIATION_FAILED / NO_USABLE_CONSTRUCTOR / HANDLER_THREW / EXIT_ATTEMPT_BLOCKED /
RESOURCE_EXHAUSTED）。

## CHANGES（仅 src/nexus/forge/**）

### `src/nexus/forge/ForgeDiagnostics.java`（新增，265 行）
- 异常分类器：`classify(Throwable)`（沿 cause 链找首个可归类异常，反射包装不参与）、
  `classifyConstruct`（构造器场景 HANDLER_THREW → CONSTRUCTOR_THREW）、`rootCause`、
  `unwrapInvocation`（InvocationTargetException / ExceptionInInitializerError 解包到 mod 真实异常）、
  `frameOf`（首个非 java.lang.reflect / sun.reflect / nexus 帧 = mod 代码定位）、`shortCause`。
- 证据行：`line/lineWith(stage, modId, entryClass, t[, category])` →
  `[FORGE] mod=<id> stage=<STAGE> verdict=<CATEGORY> class=<entry> cause=<root class>: <msg> at <frame>`；
  `handlerLine(bus, modId, event, handler, t)` → 总线处理器失败行。
- 阶段常量与 FML ModLoadingStage 同名：CLASS_LOAD / CONSTRUCT / STATIC_SUBSCRIBE / COMMON_SETUP /
  LOAD_REGISTRIES / LOAD_COMPLETE。

### `src/nexus/forge/ForgeEventBus.java`（251 → 434 行）
- **register/unregister 对称**：新增 `unregister(Object)`（实例按恒等；`Class` 实参滴除该类声明的静态
  处理器）、`isRegistered(Object)`、`unregisterMod(String)`、`handlersOf(String)`；`unregisterAll` 与
  `dropHandler` 统一 `pruneEmpty()`（空事件键清理）。
- **register 去重（真实 Forge `listeners.containsKey(target)` 语义）**：同一 target 重复 `register` 返回 0 并
  留痕"duplicate register ignored"；`registerStatic` 同理。`register(Object)` 实参为 `Class` 时改走静态通道
  （真实 `EventBus.register(Class)` 语义，V9.5 的"传 Class 恒 0 handler"族在引擎层兜住）。
- **生命周期事件每 handler 一次**：`isLifecycleOnce`（`*.fml.event.lifecycle.*`）+ Handler 级
  `lifecycleDelivered` 集合——共享 MOD 总线等价于真实"每容器每阶段一次"；注册表事件不在此列。
- **处理器异常 `[FORGE]` 分类行**（`NexusLogger.error(handlerLine + "(REAL exception recorded, bus continues
  with remaining handlers)", cause)`）——含 DeferredRegister Supplier 懒加载异常，逐 handler 隔离不阻断；
  R9-8 死舱守卫（pre-invoke / in-flight 滴除）原样保留。
- **泄漏面修复**：`addListener` 归属加载器优先 `ForgeKernel.currentBayLoader()`（loadMod 期间 = 正在加载
  的舱），无上下文再回退 lambda 声明类。
- `post` 返回"实际尝试调用数"（生命周期去重后不再虚高）。

### `src/nexus/forge/ForgeKernel.java`（539 → 798 行）
- `loadMod`：阶段游标（CLASS_LOAD → CONSTRUCT → STATIC_SUBSCRIBE → COMMON_SETUP），失败输出
  `[FORGE] ... (mod isolated, batch continues)` 并把类别与证据行拼进 `ModLoadResult.diagnostic`
  （`load failed at <STAGE> [<CATEGORY>]: diagnosticOf(t) | [FORGE] ...`）；成功输出
  `[FORGE] mod=<id> stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP verdict=OK class=.. staticSubscribers=.. setupHandlers=..`。
  新增 `CURRENT_BAY` ThreadLocal + `currentBayLoader()`（与 CURRENT_MOD 同生命周期）。
- `constructMod(clazz, diag, modId)`：无参构造器（真实 FML 主路径）失败按类别记录后**立即抛出真实异常**
  （不再被"尝试下一个构造器"掩盖；IllegalAccessException/InstantiationException 直接归类抛出）；注入式
  构造器逐尝试：不可注入 → `ctor#n(sig) skipped (uninjectable)`；真实抛出 → `[FORGE] ... (ctor#n(sig) failed,
  trying next injectable constructor)`；全部抛出 → 以首个真实异常为根因重抛（而非泛化 "no usable constructor"）。
- `registerStaticSubscriber` / `postSetup` 失败行改 `[FORGE]` 分类；`postSetup(bus,event,modId,warnZero)`：
  仅本生态总线零 handler 才告警（Forge mod 在 NeoForge MOD 总线无处理器是常态，噪声消除）。
- **批次级阶段**（幂等、线程安全，`runBatchStages()`）：
  - `fireRegistryStage()`（LOAD_REGISTRIES）：`ForgeRegistries.allRegistries()` 全表各投一份
    `RegistryEvent.Register` 到 Forge MOD 总线（DeferredRegister 监听按 `getRegistry()==registry` 身份匹配），
    随后 `RegisterEvent.fireAll()`（1.19.3+ 零注册表形态绑定）；每表/每 handler 异常 `[FORGE]` 记录不阻断；
    汇总行 `[FORGE] stage=LOAD_REGISTRIES mod=batch(N) registries=.. handlersExecuted=.. verdict=OK|NO_HANDLERS`。
  - `fireLoadCompleteStage()`（LOAD_COMPLETE）：Forge MOD 总线投递 `FMLLoadCompleteEvent`（NeoForge 同名类非
    Event，不可投递，见 REQUESTS #3）。
  - 触发点三处幂等：声明批次最后一个 `loadMod` 收尾（`beginBatch(expected)` 后第 expected 个）/
    `fireLifecycle` 服务端事件前（真实 FML：注册表阶段先于服务端生命周期）/ `awaitLifecycle` 入口
    （宿主 5 分钟超时仍完成加载阶段）。
- 新增 `public static int unregisterEverywhere(Object target)`：四面总线（FORGE game/MOD + NEOFORGE
  game/MOD）反注册同一 target（`IEventBus.register` 的对称内核入口）。
- 服务端 game bus 投递失败行改 `[FORGE]` 分类。公共 API（`beginBatch/loadMod/bootLifecycleWaiter/
  awaitLifecycle/commandsRegistered/handlersExecutedBy/elapsedMs/ModLoadResult`）签名不变，
  `NexusKernel`/`NexusClassLoader` 零改动可编译。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" \
      -sourcepath src -d /tmp/sa3_5_classes $(find src/nexus/forge -name '*.java')
EXIT=0   （仅 Note: deprecated/unchecked 提示；产物 ForgeDiagnostics/ForgeEventBus/ForgeKernel/*.class）

下游连带编译（验证消费者未破坏）：
$ javac ... -sourcepath src -d /tmp/sa3_5_down src/nexus/core/NexusKernel.java src/nexus/load/NexusClassLoader.java src/nexus/forge/ForgeKernel.java
EXIT=0
```

## SMOKE（纯 JVM，无游戏）

资产（仓库外，`/home/z/sa3_5_smoke/`）：3 个最小 Forge mod jar（`META-INF/mods.toml` + `@Mod` 入口，
javac 对 `/tmp/sa3_5_classes:lib/*` 编译后 `jar cfm` 打包）：

| jar | 入口 | 用途 |
|---|---|---|
| `smokemod-1.0.0.jar` | `com.example.smokemod.SmokeMod`（`@Mod("smokemod")`，构造器内 `DeferredRegister.create(ITEMS/SOUNDS).register(bus)` + `bus.register(this)` ×2；`GOOD`/`BAD`(抛)/`AFTER_BAD`/`GOOD2` 四个 RegistryObject；`@SubscribeEvent` onSetup / onLoadComplete）+ `SmokeSubscribers`（`@Mod.EventBusSubscriber(value=MOD)` 静态 onSetup） | 正常链 + Supplier 懒加载失败 + 去重 + 对称/泄漏面 |
| `brokenmod-1.0.0.jar` | `BrokenMod`（构造器抛 ISE） | CONSTRUCT / CONSTRUCTOR_THREW 分类 |
| `clinitmod-1.0.0.jar` | `ClinitMod`（`<clinit>` 抛 RuntimeException） | CLASS_LOAD / STATIC_INIT_FAILED 分类 |

驱动：`/home/z/sa3_5_smoke/SmokeForgeEntry.java`（真实链：`ModScanner.scanDeep` → `ForgeKernel.beginBatch(3)`
→ 逐 jar `new NexusClassLoader(jar)` + `loadMod` → `fireRegistryStage`/`fireLoadCompleteStage` 幂等复核 →
`awaitLifecycle` → 读 mod 静态计数 → unregister/unload 泄漏面 → 捕获 stdout 断言 `[FORGE]` 证据行）。

```
$ java -Xmx512m -cp "driver_classes:/tmp/sa3_5_classes:lib/*" SmokeForgeEntry /home/z/sa3_5_smoke
java_exit=0
SMOKE RESULT: PASS pass=33 fail=0      （日志 0 条 WARN）
```

关键证据行（节选，完整日志 `/home/z/sa3_5_smoke/smoke_final.log`）：

```
[INFO] ForgeEventBus[FMLModContainer.MOD_BUS]: 2 @SubscribeEvent methods registered by mod 'smokemod' (from com.example.smokemod.SmokeMod)
[INFO] ForgeEventBus[FMLModContainer.MOD_BUS]: target already registered, duplicate register ignored (real Forge semantics): com.example.smokemod.SmokeMod (mod 'smokemod')
[INFO] ForgeKernel: @EventBusSubscriber com.example.smokemod.SmokeSubscribers -> MOD bus (+1 handlers, eco=forge)
[INFO] ForgeEventBus[FMLModContainer.MOD_BUS]: FMLCommonSetupEvent posted -> 2 handlers invoked (real dispatch)
[INFO] [FORGE] mod=smokemod stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP verdict=OK class=com.example.smokemod.SmokeMod staticSubscribers=1 setupHandlers=1
[ERROR] [FORGE] mod=brokenmod stage=CONSTRUCT verdict=CONSTRUCTOR_THREW class=com.example.brokenmod.BrokenMod cause=java.lang.IllegalStateException: broken: ctor boom at com.example.brokenmod.BrokenMod.<init>(BrokenMod.java:9) (mod isolated, batch continues)
[ERROR] [FORGE] mod=clinitmod stage=CLASS_LOAD verdict=STATIC_INIT_FAILED class=com.example.clinitmod.ClinitMod cause=java.lang.RuntimeException: clinit: boom at java.lang.Class.forName0(Class.java:-2) (mod isolated, batch continues)
[ERROR] [FORGE] bus=FMLModContainer.MOD_BUS mod=smokemod stage=Register verdict=HANDLER_THREW handler=net.minecraftforge.registries.DeferredRegister$$Lambda/0x... cause=java.lang.IllegalStateException: smoke: supplier boom at com.example.smokemod.SmokeMod.lambda$static$1(SmokeMod.java:19) (REAL exception recorded, bus continues with remaining handlers)
[INFO] [FORGE] stage=LOAD_REGISTRIES mod=batch(3) registries=16 handlersExecuted=31 verdict=OK
[INFO] [FORGE] stage=LOAD_COMPLETE mod=batch(3) handlersExecuted=1 verdict=OK
[INFO] ForgeEventBus[FMLModContainer.MOD_BUS]: unregister com.example.smokemod.SmokeMod@7cf10a6f -> 2 handler(s) removed (register/unregister symmetric, SA-3.5)
[INFO] [FORGE] unregisterEverywhere target=com.example.smokemod.SmokeMod -> 2 handler(s) removed across 4 buses
[INFO] ForgeEventBus[FMLModContainer.MOD_BUS]: unregisterAll purged 5 leaked handler(s) of unloaded bay (R9-8)
```

断言覆盖（33 项）：
- 扫描：`scanDeep` 识别 FORGE / modId / `@Mod` 入口 / `@EventBusSubscriber`。
- 分类：brokenmod → `load failed at CONSTRUCT [CONSTRUCTOR_THREW]` + `[FORGE]` 行含 mod 类与真实原因；
  clinitmod → `CLASS_LOAD [STATIC_INIT_FAILED]`；两者失败后批次继续（smokemod 结果不受影响）。
- 阶段序：`setupCalls=1`（3 个 mod 的批次里 setup 处理器只触发 1 次——旧实现会触发 3 次）、
  `staticSetupCalls=1`、`loadCompleteCalls=1`；`GOOD=good-value`、`GOOD2=good2-value`（Supplier 在
  LOAD_REGISTRIES 真实懒加载；BAD 抛出后第二个 DeferredRegister 仍绑定 = 总线未阻断）、`BAD=null`、
  `AFTER_BAD=null`（桩缺口，REQUESTS #2）；阶段幂等（二次调用返回 0）。
- 对称/泄漏面：MOD 总线 smokemod 处理器 5（2 实例 + 2 DeferredRegister 监听 + 1 静态；重复 register 未翻倍）
  → `unregisterEverywhere(instance)` 滴 2 → `isRegistered=false` → 再 register 回 5 → `loader.unload()`
  后 `handlersOf=0`、总线总数回基线（修复前 DeferredRegister 监听因归属 AppClassLoader 残留 2 个）。

## REQUESTS

1. **`src/net/minecraftforge/eventbus/api/IEventBus.java` + `net/neoforged/bus/api/IEventBus.java`（非名下）**：
   `default void unregister(Object)` 仅 BehaviorProbe 记账、`isRegistered` 恒 false——建议 `EventBus` 包装类
   override：`unregister(o) → engine.unregister(o)`、`isRegistered(o) → engine.isRegistered(o)`（引擎面已就绪，
   各 1 行）；或 default 委托 `nexus.forge.ForgeKernel.unregisterEverywhere(target)`。
2. **`src/net/minecraftforge/registries/DeferredRegister.java`（非名下）**：`register(IEventBus)` 监听器
   `for (ro : entries) ro.bind();` 与 `bindAll()` 均无逐条目隔离——一个 Supplier 抛出即中止同表后续条目
   （冒烟实证 `AFTER_BAD=null`）。建议逐条目 `try { ro.bind(); } catch (Throwable t) { [FORGE] 记录 }`；
   `RegisterEvent.fireAll()` 注释"bindAll 内部已按条目记录"与实现不符，一并修正。
3. **ENQUEUE_IMC 阶段不可投递（非名下）**：两代 `InterModEnqueueEvent` / `InterModProcessEvent` 与 NeoForge
   `FMLLoadCompleteEvent` 均为普通类（非 `Event`），`InterModComms.sendTo` 为探针桩——若 BOTH_FAIL 语料有
   mod 依赖 IMC，需把事件类改为 `extends Event` + 真实 IMC 队列，内核侧可在 `runBatchStages` 追加
   ENQUEUE_IMC 阶段（预留位已留：`ForgeDiagnostics.STAGE_*` 命名与 FML 一致）。
4. **`net.minecraftforge.fml.ModContainer`（非名下）**：`getModId()` 返回 null、无 modId 构造——
   `ForgeKernel.contextArg` 现仅注入 `net.neoforged.fml.ModContainer`；若真实 Forge mod 构造器索取 Forge 侧
   ModContainer（少见），建议桩提供 `(String modId)` 构造 + `getModId()` 真实返回。
5. **观察（NexusKernel 侧，非名下）**：`handlersExecutedBy(modId)` 把 Register 事件的监听调用计入
   （每注册表 × 监听器，冒烟 `=34`），DeferredRegister 用户更易达 FUNCTIONAL_VERIFIED 门槛——建议按阶段
   分账或仅计生命周期/服务端事件。
6. **dist 重建**：`build/classes` 未更新（非名下），主代理统一重建后本加固方对真机批次生效。
