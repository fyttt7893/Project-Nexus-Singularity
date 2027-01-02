# Round 7 · SA-7.3 — @EventBusSubscriber 总线路由按事件类型修复（SA-6.11 REQUEST #2）

- 日期：2027-01-02 · 子代理：SA-7.3（Round 7）
- 拥有文件：`src/nexus/forge/ForgeKernel.java`（仅 `registerStaticSubscriber` 段：方法本体 + 同段新增的
  `EVENT_BUS_ADD_METHOD` / `subscriberBus` / `isModBusEvent` / `isStaticSubscriberHandler` /
  `registerStaticMethods` / `staticInvoker`；`usesModBus` 原样未动）
- 禁区遵守：零 git 操作、零 ASM / 零 `net/minecraft` 类改动、未启动游戏。

## STATUS

**路由修复 DONE（编译 rc=0；路由矩阵单元 12/12 PASS；端到端 `ClientRegistration#init` 真实命中 MOD 总线）；
冒烟指标 `clientSetupHandlers>=1` **未达成（=0）**——阻塞点已从"路由"推进到 `init` 执行链的桩缺口
（`RandomSource` 接口形态 / `ClientPlayerNetworkEvent$LoggingOut` / `RenderLivingEvent$Pre,$Post` /
`PlayerModel`→`HumanoidModel` 继承倒置），全部在本代理文件之外（见 REQUESTS #1）。**

对照（Mekanism 1.21.1，ClientHarness，fat jar 10:12 + SA-6.11 冒烟替身）：

| 项 | baseline（dist fat jar） | after（+ 本代理 ForgeKernel） |
|---|---|---|
| `ClientRegistration` 类级路由 | `-> GAME bus (+17 handlers)` | `-> MOD bus (+6 handlers) + GAME bus (+11 handlers) route=per-handler` |
| `handler=init event=FMLClientSetupEvent` | （无逐处理器行）整类 GAME | `[FORGE] static-subscriber route mod=mekanism handler=init event=net.neoforged.fml.event.lifecycle.FMLClientSetupEvent bus=MOD` |
| `NeoForgeEventBus[NeoForgeModContainer.MOD_BUS]: FMLClientSetupEvent posted` | `0 handlers invoked` | **`1 handlers invoked (real dispatch)`** |
| `init` 执行 | 从未被调用 | 被调用 → `handler=mekanism.client.ClientRegistration#init cause=IncompatibleClassChangeError: RandomSource.create()` |
| `clientSetupHandlers`（= 成功执行计数） | 0 | 0（处理器已命中但抛桩缺口异常；见 SMOKE ③ 替身链） |
| `staticSubscribers` | 23 | 23（无回归） |

## CHANGES

### `src/nexus/forge/ForgeKernel.java`（registerStaticSubscriber 段，723–920 行）

旧实现：`usesModBus(subClass)` 读注解 bus，省略 bus → false → **整类** `registerStatic` 到 GAME 总线
（Mekanism / Create 1.21.1 省略 bus 的处理器全是 Mod 总线事件 → CLIENT_SETUP 投递到 MOD 总线 0 handler）。

新路由规则（字节码实证：Mekanism 1.21.1 全部 9 个 `@EventBusSubscriber` 类只写 `modid` / `value=Dist.CLIENT`，
无一显式 bus，且 MOD 事件类与 GAME 事件类并存 → 真实 NeoForge 1.21.1 对该形态只能按事件类型路由）：

1. 注解**显式** `bus=MOD`（两代注解：`Mod$EventBusSubscriber.value()` 含 MOD / 顶级 `EventBusSubscriber.bus()==MOD`）
   → 整类 MOD 总线（显式声明优先，真实 Forge 语义）。
2. 否则（省略 / GAME / FORGE——注解缺省值与显式 GAME 在 class 文件中不可区分，语义同为"非 MOD"）**逐处理器**：
   `@SubscribeEvent`（两代注解）静态单参方法的事件参数类型实现两代 `IModBusEvent`
   （`net.minecraftforge.fml.event.IModBusEvent` / `net.neoforged.fml.event.IModBusEvent`）→ MOD 总线，否则 GAME 总线。
   同一类可拆到两条总线（`Create 1.21.1 ClientEvents` 混订形态）。非静态 / 多参 `@SubscribeEvent` 方法不注册
   （真实 `EventBus.register(Class)` 仅收静态方法；旧 `registerStatic` 会把非静态方法以 null target 注册、投递时 NPE）。
3. 逐处理器注册走 ForgeEventBus 的**单方法通道** `addMethod(Method, Object, String)`（private，反射解析一次，
   `EVENT_BUS_ADD_METHOD`）：产出的 Handler 记录与 `registerStatic` 完全同构（target=null / method 非 null /
   归属 modId / 归属加载器=声明类加载器），因此 SA-3.5 的 register/unregister(Class) 对称面、重复注册去重
   （`isRegistered`，按总线各自判定）、卸舱泄漏守卫、handler 异常行 `handler=Class#method` 身份全部保持。
   `addMethod` 解析失败时逐方法回退 `addListener(Consumer)`，回退 Consumer 把处理器真实异常包成
   `IllegalStateException` 上抛（避免 mod 抛出的 CCE/IAE 被 ForgeEventBus 函数式通道当作类型不匹配静默跳过）。
   非内核引擎（理论形态）退回整类 `register(Class)`。
4. 证据行：
   - 逐处理器：`[FORGE] static-subscriber route mod=<id> handler=<method> event=<type> bus=MOD|GAME`
   - 类级汇总：`ForgeKernel: @EventBusSubscriber <class> -> MOD bus (+N handlers) [+ GAME bus (+M handlers)] eco=<eco> route=per-handler|declared(MOD)`

`usesModBus`（读注解）保持原样，仅语义收窄为"是否显式声明 MOD"。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa7_3_classes && mkdir -p /tmp/sa7_3_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa7_3_classes src/nexus/forge/ForgeKernel.java
# javac rc=0（隐式编译链 1592 class）。仅存告警为既有 applyDist 的 sun.misc.Unsafe 两行（427 行，非本代理改动）。
```

- 第一次执行 rc=1：并行代理正在改 `src/net/minecraft/core/Registry.java`（10:24:31 mtime，`getId(T)` 与 `IdMap.getId(Object)`
  擦除冲突），等待 45s 对端落盘后按任务原命令复跑 rc=0（与 SA-6.11 记录的同类瞬态）。
- 门禁：`python3 tools/ast_analyzer.py src/nexus/forge` → 0 findings；`--asm-injection-gate` → `[ASM-INJECTION] PASS`。
- 冒烟 overlay 只含本代理产物 `nexus/forge/ForgeKernel*.class`（5 class）置于 dist fat jar 之前；dist 未重建。

## SMOKE

### ① 路由矩阵单元（`/home/z/sa7_3_smoke/unit/Sa73Unit.java`，测试类 `DeclaredModSub` / `OmittedSub` 不在 src）

```
java -cp "classes:overlay:dist/nexus-loader-fat.jar:dist/lib/*" Sa73Unit   → rc=0
SA-7.3 UNIT RESULT pass=12 fail=0
```

PASS 项：`isModBusEvent` 两代 IModBusEvent（NeoForge `FMLClientSetupEvent` / Forge `FMLCommonSetupEvent` /
`RegisterGuiLayersEvent` 为 true，`ServerTickEvent$Post` 为 false）；显式 `bus=MOD` 类 +2 全部落 MOD 总线
（含 GAME 事件处理器，遵循显式声明）；省略 bus 类 +4 → MOD 3 + GAME 1（含 Forge 代 IModBusEvent 与
`net.minecraftforge.eventbus.api.SubscribeEvent` 注解的方法）；同 Class 重复注册 +0（按总线去重）；
MOD 总线投递 `FMLClientSetupEvent` → 3 个 client-setup 处理器真实执行、GAME 处理器 0；
GAME 总线投递 `ServerTickEvent$Post` → 仅 GAME 组 1 次执行；`unregister(Class)` 对逐处理器通道对称
（MOD=3 GAME=1），之后可重注册 +4；2 参 / 非静态 `@SubscribeEvent` 方法不注册。

### ② 端到端 Mekanism 1.21.1（ClientHarness，`-Dnexus.side=client`，fat jar + lib/* + client-1.21.1.jar）

```
java -Dnexus.side=client -Dnexus.home=<dir> -cp "<overlay>:dist/nexus-loader-fat.jar:dist/lib/*" \
  nexus.load.ClientHarness data/component_pool/Mekanism-1.21.1-10.7.20.86.jar real_client/1.21.1/client-1.21.1.jar
```

- baseline（`run/baseline.out`）：`ClientRegistration -> GAME bus (+17 handlers)`，`stage=CLIENT_SETUP handlersExecuted=0`，
  `staticSubscribers=23 clientSetupHandlers=0`（与 SA-6.11 after_standin 逐字一致）。
- after，叠加 SA-6.11 冒烟替身（`ModelEvent$RegisterGeometryLoaders` 两代 + `VanillaGuiLayers`，非 src；`run/final_standin.out`）：
  17 条逐处理器路由行——**MOD 6**：`init(FMLClientSetupEvent)` / `registerOverlays(RegisterGuiLayersEvent)` /
  `registerRenderers` / `registerLayer` / `registerModelLoaders(ModelEvent$RegisterGeometryLoaders)` / `addLayers`；
  **GAME 11**：`registerKeybindings` / `registerClientReloadListeners` / `registerScreens` / `registerAdditionalModels` /
  `onModelBake×2` / `registerParticleFactories` / `registerBlockColorHandlers` / `registerItemColorHandlers` /
  `registerItemDecorations` / `registerClientExtensions`（走 GAME 的原因 = 对应桩未标 `IModBusEvent`，REQUESTS #2）。
  关键行（逐字）：
  - `[FORGE] static-subscriber route mod=mekanism handler=init event=net.neoforged.fml.event.lifecycle.FMLClientSetupEvent bus=MOD`
  - `ForgeKernel: @EventBusSubscriber mekanism.client.ClientRegistration -> MOD bus (+6 handlers) + GAME bus (+11 handlers) eco=neoforge route=per-handler`
  - `NeoForgeEventBus[NeoForgeModContainer.MOD_BUS]: FMLClientSetupEvent posted -> 1 handlers invoked (real dispatch)`
  - `[FORGE] bus=NeoForgeModContainer.MOD_BUS mod=mekanism stage=FMLClientSetupEvent verdict=LINKAGE_INCOMPATIBLE handler=mekanism.client.ClientRegistration#init cause=java.lang.IncompatibleClassChangeError: Method 'net.minecraft.util.RandomSource net.minecraft.util.RandomSource.create()' must be Methodref constant at mekanism.client.ClientTickHandler.<clinit>(ClientTickHandler.java:77)`
  - 其余 8 个订阅类：`MekanismShaders` / `ClientHolidayInfo` / `MultiblockManager` / `PlayerExposure` / `TransmitterNetworkRegistry(+2)`
    逐处理器全 GAME（`ServerTickEvent$Post` / `EntityTickEvent$Post` / `TextureAtlasStitchedEvent` 等），
    `MekanismRenderer` / `SoundHandler` / `MeltdownLevelData` 三侧同样的既有 NSME/CNFE，无回归；
    `staticSubscribers=23`、`verdict=NEXUS_LOADED` rc=0 与 baseline 一致。
- after，纯 src 状态（无替身，`run/after_src.out`）：`ClientRegistration` 仍在 `STATIC_SUBSCRIBE` 被
  `ClassNotFoundException: net.neoforged.neoforge.client.event.ModelEvent$RegisterGeometryLoaders` 跳过（SA-6.11 REQUEST #1，
  非本代理文件），`staticSubscribers=6`；其余 5 类路由行 `bus=GAME`。
- 断言 `clientSetupHandlers>=1`：**FAIL（=0）**。`clientSetupHandlers` 是 `executedTotal` 差值（仅成功执行计数）；
  `init` 已被正确路由并调用，但在方法体内撞桩缺口异常 → 不计成功。

### ③ `init` 执行链替身推进（smoke-only 替身，全部不在 src；`run/chain_*.out`）

| 轮 | 补的替身 | `init` 下一处失败 |
|---|---|---|
| 0 | — | ICCE `RandomSource.create()`（Mekanism 以 `invokestatic InterfaceMethodref` 调用：真实 MC `RandomSource` 是 **接口**；src 桩是 `class`） |
| 1 | `RandomSource` 改接口形态（静态方法 + default） | CNFE `net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent$LoggingOut`（`init` 内 `NeoForge.EVENT_BUS.register(new ClientTickHandler())` → `getDeclaredMethods`；src 只有平铺 `$LoggingIn` / `$Clone`） |
| 2 | `ClientPlayerNetworkEvent$LoggingOut` | CNFE `net.neoforged.neoforge.client.event.RenderLivingEvent$Pre` → 补后 `$Post` |
| 3 | `RenderLivingEvent$Pre/$Post` | `VerifyError: Type 'net/minecraft/client/model/PlayerModel' is not assignable to 'net/minecraft/client/model/HumanoidModel'`（`RenderTickHandler.renderArm`；src 桩 **`HumanoidModel extends PlayerModel`**，真实 MC 为 `PlayerModel<T> extends HumanoidModel<T>`——继承倒置，无法用替身单点补齐，止步） |

### ④ Create 1.21.1（旁证，`run/create.out`）

45 个 `@EventBusSubscriber` 类全部产出逐处理器路由行（均为 GAME，`route=per-handler`）；混订形态的
`com.simibubi.create.foundation.events.ClientEvents` / `CommonEvents` 在 `STATIC_SUBSCRIBE` 被既有
`ClassNotFoundException: net.neoforged.neoforge.ev…` 跳过（非本代理文件），故本轮未能展示 Create 的 MOD+GAME 拆分；
拆分形态已由 ②（Mekanism `ClientRegistration` 6+11）与 ① 单元覆盖。

## REQUESTS

1. **[P1] `clientSetupHandlers>=1` 的剩余阻塞——`ClientRegistration#init` 执行链桩缺口（非本代理文件，按命中顺序）**：
   (a) `src/net/minecraft/util/RandomSource.java` 须为 **interface**（真实 MC 1.21.1 形态；静态 `create()/create(long)/createNewThreadLocalInstance()/a()`，
       实例方法 default）——现为 class，mod 的 `invokestatic InterfaceMethodref` 直接 ICCE；
   (b) 缺 `net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent$LoggingOut`（以及外层 `ClientPlayerNetworkEvent`；现有平铺 `$LoggingIn` / `$Clone` 亦未 `extends Event`）；
   (c) 缺 `net.neoforged.neoforge.client.event.RenderLivingEvent$Pre` / `$Post`（外层 `RenderLivingEvent` 亦无）；
   (d) `net/minecraft/client/model/PlayerModel` / `HumanoidModel` 继承倒置：src 为 `HumanoidModel extends PlayerModel`，
       真实为 `PlayerModel<T extends LivingEntity> extends HumanoidModel<T>`（`HumanoidModel` → `AgeableListModel` → `EntityModel` → `Model`），
       字段 `attackTime/crouching/swimAmount/leftArmPose/rightArmPose` 属 `PlayerModel`，`setAllVisible/setupAnim` 保留；
   (e) SA-6.11 REQUEST #1 `ModelEvent$RegisterGeometryLoaders`（两代）仍缺，纯 src 状态下 `ClientRegistration` 仍整类跳过。
   补齐 (a)–(d) 后 `init` 可完整执行，`clientSetupHandlers` 预期 = 1（NeoForge MOD 总线 1 处理器成功执行；Forge 代总线 0）。
2. **[P2] NeoForge 客户端事件桩缺 `extends Event implements IModBusEvent` 标记**（真实 NeoForge 1.21.1 均为 Mod 总线事件）：
   `RegisterKeyMappingsEvent` / `RegisterClientReloadListenersEvent` / `RegisterMenuScreensEvent` / `ModelEvent$RegisterAdditional` /
   `RegisterParticleProvidersEvent` / `RegisterColorHandlersEvent$Block,$Item` / `RegisterItemDecorationsEvent` /
   `RegisterClientExtensionsEvent`——本内核按 API 面判定，故 Mekanism 的这 11 个处理器落 GAME。补桩后**自动**改走 MOD，
   `ForgeKernel` 路由逻辑无需改动。（`ModelEvent$BakingCompleted` / `$ModifyBakingResult` 在真实 NeoForge 为 GAME 总线事件，保持不动。）
3. **[P2] ForgeEventBus 公开单方法静态订阅入口**（如 `registerStaticMethod(Method, String)` 或 `registerStatic(Class, Predicate<Method>, String)`）：
   本代理无 ForgeEventBus 改动权，逐处理器路由经反射调用其 private `addMethod`（已做解析失败回退）。公开后请替换 `EVENT_BUS_ADD_METHOD` 反射。
4. **[P3] `CLIENT_SETUP` 阶段行的计数口径**：`handlersExecuted` 仅计成功执行；路由正确但处理器抛异常时出现
   "`1 handlers invoked (real dispatch)`" 与 "`handlersExecuted=0 verdict=NO_HANDLERS`" 并存，易被误读为路由失败。
   建议阶段行同时输出 `handlersInvoked`（attempted）与 `handlersExecuted`，`clientSetupHandlers` 维持成功口径或另增 `clientSetupHandlersInvoked`。
5. **[说明] 显式 `bus=GAME` 与省略 bus 在 class 文件中不可区分**（javac 省略等于缺省值的注解元素），本实现统一按逐处理器路由：
   仅当类显式 GAME 却含 `IModBusEvent` 处理器（mod 自身语义矛盾）时与"整类 GAME"不同，处理器的真实事件类型优先。
6. **[集成] dist/ 未重建**：本批仅源树 + `/tmp/sa7_3_classes`（冒烟 overlay = `nexus/forge/ForgeKernel*.class`）。构建时请整包重编
   （`scripts/build.sh`），本代理无其它源文件改动。
