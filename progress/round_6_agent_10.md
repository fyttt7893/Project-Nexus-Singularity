# SA-6.10 Round 6 — Forge 侧 FML 生命周期事件 enqueueWork 家族补齐（SA-5.15 REQUEST #2）

- 日期：2027-01-02 · 子代理：SA-6.10（Round 6）
- 拥有文件（仅改此目录）：`src/net/minecraftforge/fml/event/lifecycle/**`（10 个文件：2 新建 + 8 修改）
- 对象：Forge（非 NeoForge）侧 `FMLClientSetupEvent` 等 4 个 setup 事件为 `final extends Event`、无 `enqueueWork`、
  无 `ParallelDispatchEvent`/`ModLifecycleEvent` 基类——Forge 1.17+ 生态 mod（Botania / ImmersiveEngineering 的 1.20.1 版）
  的 `invokevirtual XxxSetupEvent.enqueueWork(Runnable)` 会真 NoSuchMethodError，IE 的 `IEContent.commonSetup(ParallelDispatchEvent)`
  更是类缺失 NoClassDefFoundError。

## STATUS

**DONE（层次对齐真实 Forge 1.20.1；任务指定 javac 子集 EXIT=0；全树 7824 文件 javac EXIT=0 / error 0；
冒烟 SMOKE-RESULT PASS 71/71，负对照在改动前类上复现全部 5 处缺口）**

- 新建 Forge 侧 `ModLifecycleEvent`（abstract extends `net.minecraftforge.eventbus.api.Event implements net.minecraftforge.fml.event.IModBusEvent`，
  构造 `(ModContainer)` 真实签名 + 内核 `(String modId)` 投递形态 + `description()` / 抽象 `toString()`）与
  `ParallelDispatchEvent`（abstract extends ModLifecycleEvent，`enqueueWork(Runnable)` / `<T> enqueueWork(Supplier<T>)` 两重载
  **行为级** + `getContainer()`）。
- `FMLCommonSetupEvent` / `FMLClientSetupEvent` / `FMLDedicatedServerSetupEvent` / `FMLLoadCompleteEvent` 改为
  `extends ParallelDispatchEvent`（去 `final`，补 `(ModContainer)` 真实构造，保留 ForgeKernel 使用的 `(String modId)` 构造与
  `getModId()`——现由基类继承可见），各补真实 `toString()`（简名）。**不重复声明 enqueueWork**（与真实 Forge 类形一致，JVM 沿
  超类链解析，反射 getMethod 可见）。
- IMC 事件基类对齐：`InterModEnqueueEvent` / `InterModProcessEvent` / `GatherDataEvent` 改为 `extends ModLifecycleEvent`
  （原生成桩无父类、非 Event 不可投递）；`InterModProcessEvent.getIMCStream` 由"留痕后返回 null"升为行为级（消息列表流，
  无消息时为**空流**），补无参重载 `getIMCStream()`；`GatherDataEvent` 补真实签名构造 + `includeDev()`/`getMods()`。
- `lifecycle/IModBusEvent`（1.16 位置）改为 `extends net.minecraftforge.fml.event.IModBusEvent`（1.17+ 位置标记，内核兼容桥）。
- 未 git、未启动游戏、未手写 ASM 修改 net/minecraft 类；未动任何非授权文件。

## CHANGES

| # | 文件 | 改动 | 真实 Forge 1.20.1 依据 |
|---|---|---|---|
| 1 | `ModLifecycleEvent.java`（**新建**，74 行） | `public abstract class ModLifecycleEvent extends Event implements net.minecraftforge.fml.event.IModBusEvent`；构造：`protected ()`（无归属便利形态）、`protected (String modId)`（内核投递形态）、`public (ModContainer)`（真实签名，取 `container.getModId()`）；`getModId()`（内核扩展面，原四个事件各自声明→收敛到基类）、`protected final container()`、`description()`（行为级近似 `"类全名 (modId)"`，真实 FML 加载失败报告文案）、`abstract toString()` | `abstract class ModLifecycleEvent extends Event`，`ModLifecycleEvent(ModContainer)`，`description()`，`abstract String toString()` |
| 2 | `ParallelDispatchEvent.java`（**新建**，102 行） | `public abstract class ParallelDispatchEvent extends ModLifecycleEvent`；构造 `protected ()` / `protected (String)` / `public (ModContainer)`；`public CompletableFuture<Void> enqueueWork(Runnable)` 与 `public <T> CompletableFuture<T> enqueueWork(Supplier<T>)`；`public ModContainer getContainer()` | `abstract class ParallelDispatchEvent extends ModLifecycleEvent`，两 enqueueWork 重载，`getContainer()` |
| 3 | `FMLCommonSetupEvent.java` | `final extends Event` → `extends ParallelDispatchEvent`；构造 `(ModContainer)` + 保留 `(String)`；`toString()`="FMLCommonSetupEvent" | `class FMLCommonSetupEvent extends ParallelDispatchEvent implements IModBusEvent` |
| 4 | `FMLClientSetupEvent.java` | 同上（"FMLClientSetupEvent"） | 同上 |
| 5 | `FMLDedicatedServerSetupEvent.java` | 同上（"FMLDedicatedServerSetupEvent"） | 同上 |
| 6 | `FMLLoadCompleteEvent.java` | 同上（"FMLLoadCompleteEvent"；ForgeKernel.fireLoadCompleteStage 的 `(String batchId)` 投递不变） | 同上 |
| 7 | `InterModEnqueueEvent.java` | 无父类生成桩 → `extends ModLifecycleEvent`；构造 `(ModContainer)` / `(String)`；`toString()` | `class InterModEnqueueEvent extends ModLifecycleEvent implements IModBusEvent` |
| 8 | `InterModProcessEvent.java` | 无父类生成桩 → `extends ModLifecycleEvent`；构造 `(ModContainer)` / `(ModContainer, List<IMCMessage>)` / `(String)`；`getIMCStream(Predicate)` 改为返回消息流（空流而非 null，擦除签名不变）+ 新增无参 `getIMCStream()`；`toString()` | `class InterModProcessEvent extends ModLifecycleEvent`，`<T> Stream<IMCMessage<T>> getIMCStream(Predicate<IMCMessage<T>>)` + `Stream<IMCMessage> getIMCStream()` |
| 9 | `GatherDataEvent.java` | 无父类生成桩 → `extends ModLifecycleEvent`；补真实签名构造 `(DataGenerator, ExistingFileHelper, boolean, boolean, boolean, Set<String>)` 与 `includeDev()` / `getMods()`；原 4 个取值方法保留留痕并改为返回构造传入值（无参/桩形态仍为 ABSENT 默认）；`toString()` | 1.17–1.19.2 真实位置 `class GatherDataEvent extends ModLifecycleEvent`（1.20.1 本类位于 `net.minecraftforge.data.event`，本桩为旧位置兼容面） |
| 10 | `IModBusEvent.java` | `interface IModBusEvent extends net.minecraftforge.fml.event.IModBusEvent` | 1.16 位置标记；1.17+ 真实位置 `net.minecraftforge.fml.event.IModBusEvent` |

### enqueueWork 行为级语义（Forge 侧，与真实 FML 的对应）

| 维度 | 真实 Forge 1.20.1 | 本实现 |
|---|---|---|
| 执行线程 | `ModContainer.getEventDispatcher().enqueueWork(work)` → `CompletableFuture.runAsync/supplyAsync(work, ModWorkManager.syncExecutor())`，mod 加载线程上内联执行 | 调用线程内联（`Runnable::run` 执行器）：Runnable 直接 run / Supplier 直接 get |
| 返回值 | 已完成的 CompletableFuture（加载线程上） | 已完成的 CompletableFuture（`join()` 立即返回） |
| 异常形态 | 由 `runAsync/supplyAsync` 捕获为**异常完成的 future**，不同步抛出（SA-5.15 REQUEST #3 指出 NeoForge 侧桩为同步重抛） | 同步不抛：future 异常完成（`join()` → `CompletionException(cause)`）；额外 BehaviorProbe 留痕一行（内核无 FML 工作屏障，失败不静默） |
| null 工作项 | CompletableFuture NPE | 以 NPE 异常完成的 future |

## COMPILE

- 任务指定命令：`javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa6_10_classes $(find src/net/minecraftforge/fml/event/lifecycle -name '*.java')`
  → **EXIT=0**（仅 `InterModProcessEvent` raw 类型的 unchecked Note），产出 39 个 class（本包 10 + sourcepath 连带 29）。日志 /tmp/sa6_10_compile.log。
  - 改动前基线（同命令、旧源码）EXIT=0 → /tmp/sa6_10_base（负对照用，21 个 class）。
- **全树回归**：`find src -name '*.java'` = **7824** 文件，`javac -J-Xmx5g -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -d /tmp/sa6_10_full @sources`
  → **EXIT=0，error 0**，产出 8279 个 class（ForgeKernel / ForgeEventBus / ForgeDiagnostics 等对 `new XxxSetupEvent(modId)` 的调用零级联）。日志 /tmp/sa6_10_full.log。
- javap 终态（/tmp/sa6_10_classes）：
  - `public abstract class ModLifecycleEvent extends net.minecraftforge.eventbus.api.Event implements net.minecraftforge.fml.event.IModBusEvent`
  - `public abstract class ParallelDispatchEvent extends ModLifecycleEvent` + `getContainer()` + `CompletableFuture<Void> enqueueWork(Runnable)` + `<T> CompletableFuture<T> enqueueWork(Supplier<T>)`
  - `public class FMLCommonSetupEvent extends ParallelDispatchEvent`（Client / DedicatedServer / LoadComplete 同形），各含 `(ModContainer)` 与 `(String)` 构造
  - `public class InterModEnqueueEvent / InterModProcessEvent / GatherDataEvent extends ModLifecycleEvent`

## SMOKE

纯 JVM，不启动游戏。装置：`Run` 以 `URLClassLoader(parent=null)` 装载 [被测类目录, dist/nexus-loader.jar(仅子集模式), lib/*(32), 冒烟目录,
Botania-1.20.1-457-FORGE.jar, ImmersiveEngineering-1.20.1-10.2.0-183.jar]，反射调用 `Smoke.main`。
源码 /home/z/sa6_10_work/{Run,Smoke,OldSmoke}.java，日志 /home/z/sa6_10_work/{smoke_new_final,smoke_full,smoke_old}.log。

| 组 | 断言 | 结果 |
|---|---|---|
| 层次 | ParallelDispatchEvent→ModLifecycleEvent→eventbus.api.Event（均 abstract，含 `(ModContainer)` 真实构造）；4 个 setup 事件 `extends ParallelDispatchEvent`、非 final、Event + IModBusEvent、`(String)`+`(ModContainer)` 双构造、`getMethod("enqueueWork")` 两重载均解析到 ParallelDispatchEvent、`getModId()` 继承自 ModLifecycleEvent；IMC/GatherData 三事件 `extends ModLifecycleEvent`（可投递）；lifecycle.IModBusEvent extends 1.17+ 标记；`(String)` 构造的 getModId/toString/getContainer(null)/description | **43/43 PASS** |
| 行为 | 4 个 setup 事件 × `enqueueWork(Runnable)`（内联执行 + 已完成 future + join()==null）/ `enqueueWork(Supplier)`（值 42）/ BehaviorProbe 两重重载留痕；Runnable 异常→异常完成 future（`join()` 抛 CompletionException，cause=ISE，**不同步抛**）；Supplier 异常同形；null 工作项→NPE 异常 future；`InterModProcessEvent.getIMCStream()` 为空流非 null；GatherDataEvent 桩形态 include*=false | **17/17 PASS** |
| 引用面（ASM 扫描 + 反射解析） | **Botania 1.20.1**：`ForgeCommonInitializer.commonSetup(FMLCommonSetupEvent)` 的 3 处 `invokevirtual FMLCommonSetupEvent.enqueueWork(Runnable)CompletableFuture` + `ForgeClientInitializer.clientInit` 的 1 处 `FMLClientSetupEvent.enqueueWork` → 全部解析到 ParallelDispatchEvent（2 个引用类，0 未解析）；**IE 1.20.1**：`ClientProxy.clientSetup` 2 处 `FMLClientSetupEvent.enqueueWork` + `IEContent.commonSetup` 的 `invokevirtual ParallelDispatchEvent.enqueueWork` → 全部解析（0 未解析） | **2/2 PASS（7 条引用全部 resolved）** |
| 精确描述符链接探针（ASM 生成调用类，真实 invokevirtual 解析） | `FMLCommonSetupEvent.enqueueWork(Runnable)`（Botania commonSetup 形态）/ `FMLClientSetupEvent.enqueueWork(Runnable)`（Botania clientInit、IE ClientProxy）/ 以 `ParallelDispatchEvent` 为接收者类型、运行期 FMLCommonSetupEvent 实例（IE IEContent 形态）/ `FMLLoadCompleteEvent` / `FMLDedicatedServerSetupEvent` → 均返回已完成 future 且工作项执行；对照组：不存在的 `enqueueWork(Function)` 描述符仍 NoSuchMethodError（证明探针是真实解析） | **5/5 PASS** |
| 真实内核 MOD 总线分发（`FMLJavaModLoadingContext.get().getModEventBus()` → ForgeEventBus） | `addListener(Consumer<FMLCommonSetupEvent>)`（Botania 构造器 `addListener(this::commonSetup)` 形态）+ `@SubscribeEvent commonSetup(ParallelDispatchEvent)`（IE 形态）注册后 `post(FMLCommonSetupEvent)` → 两者各触发 1 次（引擎日志 "2 handlers invoked"）；二次投递不重复（lifecycle-once 语义经新层次保持）；`post(FMLClientSetupEvent)` 到达 ParallelDispatchEvent 类型处理器（超类型分发）而不触发 FMLCommonSetupEvent lambda | **4/4 PASS** |
| **汇总** | 子集类目录（/tmp/sa6_10_classes）与全树类目录（/tmp/sa6_10_full）各跑一遍 | **SMOKE-RESULT PASS (failures=0) 71/71**，RUN_EXIT=0 |
| 真实 Botania 处理器实跑（尽力而为） | `new ForgeCommonInitializer()` + 反射调用真实 `commonSetup`：裸 JVM 下在到达 enqueueWork 之前因 mod 内部依赖中止（子集类目录：`NoClassDefFoundError: net/minecraft/network/chat/Component`；全树类目录：构造器内 BotaniaAPI 桩 NPE）——真实加载链（翻译层 + 舱）才能跑通，不计入断言 | INFO（链接已由精确描述符探针证明） |
| **负对照**（改动前类 /tmp/sa6_10_base 置于类路径首位，`OldSmoke` 纯反射） | `ParallelDispatchEvent` 缺失（CNFE）；`FMLCommonSetupEvent.enqueueWork(Runnable)` / `FMLClientSetupEvent.enqueueWork(Runnable)` NoSuchMethodException（= 真 NSME）；IE `IEContent.commonSetup(ParallelDispatchEvent)` 签名不可解析；IMC/GatherData 三事件非 Event | **NEGATIVE-RESULT ALL-REPRODUCED（5/5）**；另：正向 Smoke 直接加载在旧类上即 `NoClassDefFoundError: ParallelDispatchEvent` |

## REQUESTS

1. **[集成] dist/ 重建**：`dist/nexus-loader.jar`（01-02 09:17）仍是改动前的 Forge 生命周期类（负对照即以其为旧态证据），本轮改动仅在源树 +
   `/tmp/sa6_10_classes`/`/tmp/sa6_10_full`。请主代理 `scripts/build.sh` 后复跑 Botania-1.20.1 / IE-1.20.1 的真实客户端 harness，预期
   `ForgeCommonInitializer.commonSetup` 的 3 处 `enqueueWork` 落到 `BehaviorProbe: ...ParallelDispatchEvent.enqueueWork :: enqueueWork(java.lang.Runnable)`
   而非 NSME；IE 的 `IEContent.commonSetup(ParallelDispatchEvent)` 不再 NCDFE。
2. **[P2 · 非本职文件] ForgeKernel 服务端路径未投递 `FMLDedicatedServerSetupEvent`**（真实 FML 在 SIDED_SETUP 阶段投递）；本轮该类已可投递，
   `(String modId)` 构造就绪——建议在服务端 `loadMod` 的 CLIENT_SETUP 对称位置投递（本生态总线零 handler 静默）。同理 `InterModEnqueueEvent` /
   `InterModProcessEvent`（ENQUEUE_IMC / PROCESS_IMC 阶段）现已是 Event，可投递（构造 `(String modId)` / `(ModContainer, List<IMCMessage>)`）。
3. **[P3 · 非本职文件] NeoForge 侧同名基类异常形态对齐**（SA-5.15 REQUEST #3 仍开放）：`src/net/neoforged/fml/event/lifecycle/ParallelDispatchEvent.java`
   当前为同步 `run()/get()` 重抛；建议改为本轮 Forge 侧形态 `CompletableFuture.runAsync/supplyAsync(work, Runnable::run)` + 失败 BehaviorProbe 留痕，
   使两代生态在 `enqueueWork` 的异常形态上与真实 FML（异常完成 future）一致。
4. **[观察 · 非本职文件] `net.minecraftforge.fml.ModContainer` 层次**：本树为 `ModContainer extends FMLModContainer`（真实 Forge 反向：
   `FMLModContainer extends ModContainer`），且无 `ModContainer.getEventDispatcher()` / `IEventBus.enqueueWork`——真实 `enqueueWork` 正是委托该面。
   本轮以行为级内联实现替代，不依赖该面；若后续补齐 `getEventDispatcher()`，Forge 侧 enqueueWork 可改为委托。
5. **[观察] `GatherDataEvent` 双位置**：本包 `fml.event.lifecycle.GatherDataEvent` 为 1.17–1.19.2 旧位置兼容桩（已对齐 ModLifecycleEvent），
   1.20.1 真实位置 `net.minecraftforge.data.event.GatherDataEvent` 为另一文件（未动）；两者现均为 Event 可投递。
