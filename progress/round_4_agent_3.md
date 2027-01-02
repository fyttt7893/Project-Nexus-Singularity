# Round 4 · SA-4.3 NeoForge FML 生命周期事件桩补齐

- 代理：SA-4.3（Round 4）
- 拥有文件（仅改这些）：`src/net/neoforged/fml/event/lifecycle/**`
- JDK：`/home/z/my-project/tools/jdk21`；未启动游戏/服务端；无 git 操作；未手写 ASM 修改 net/minecraft 类
- 验证面：规定命令编译 EXIT=0 + 纯 JVM 冒烟（24 项 ALL PASS）+ 崩溃复现 A/B 对照 + 真实 IE 类链接验证

## STATUS

**DONE** — 按 NeoForge 1.21.1 真实类层次补齐 lifecycle 事件族：新增 `ModLifecycleEvent`（抽象基类）与
`ParallelDispatchEvent`（抽象，`enqueueWork` 双重载行为级实现），`FMLCommonSetupEvent` / `FMLClientSetupEvent` /
`FMLLoadCompleteEvent` 由「直接 extends Event / 非 Event 生成桩」改为 `extends ParallelDispatchEvent`，新增
`FMLDedicatedServerSetupEvent`，`InterModEnqueueEvent` / `InterModProcessEvent` 挂到 `ModLifecycleEvent` 基类。
编译通过；冒烟全绿；旧桩 A/B 对照精确复现 `NoClassDefFoundError: .../ParallelDispatchEvent`，新桩消除。
双端真跑未做（禁止启动游戏），需主代理重建 dist 后复跑验收。

## ROOT-CAUSE（真实字节码核对，data/component_pool/ImmersiveEngineering-1.21.1-12.4.2-194.jar）

1. `blusunrize/immersiveengineering/ImmersiveEngineering.setup(FMLCommonSetupEvent)` 尾部
   `invokestatic IEContent.commonSetup:(Lnet/neoforged/fml/event/lifecycle/ParallelDispatchEvent;)V`
   ——把 `FMLCommonSetupEvent` 当 `ParallelDispatchEvent` 传参：要求**子类关系**。
2. `IEContent.commonSetup` 内 `invokevirtual ParallelDispatchEvent.enqueueWork:(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;`
   ——要求 `ParallelDispatchEvent` 类**存在且可解析**。
3. `ClientProxy` 同样 `invokevirtual FMLClientSetupEvent.enqueueWork(Runnable)`（继承方法，声明类须在层级上）。
4. 旧桩现状：`ParallelDispatchEvent` **类缺失**（`build/classes`、`dist/nexus-loader.jar` 均无此类），
   且 `FMLCommonSetupEvent/FMLClientSetupEvent` 直接 `extends net.neoforged.bus.api.Event`，
   `FMLLoadCompleteEvent` 是 StubGenerator 生成的非 Event 桩（`enqueueWork` 返回 null、不可投递）。
   → 真实运行期首次执行到上述调用点即 `NoClassDefFoundError: net/neoforged/fml/event/lifecycle/ParallelDispatchEvent`。

## CHANGES（`src/net/neoforged/fml/event/lifecycle/`，共 8 个类）

| 类 | 变更 | 层次 / 签名（对齐真实 NeoForge 1.21.1） |
|---|---|---|
| `ModLifecycleEvent` | **新建** | `abstract extends net.neoforged.bus.api.Event implements IModBusEvent`；无参 + `(String modId)` 构造；`getModId()`（内核扩展面） |
| `ParallelDispatchEvent` | **新建** | `abstract extends ModLifecycleEvent`；`CompletableFuture<Void> enqueueWork(Runnable)`、`<T> CompletableFuture<T> enqueueWork(Supplier<T>)` |
| `FMLCommonSetupEvent` | 重写 | `extends ParallelDispatchEvent`（原 `final extends Event`）；保留 `(String modId)` 内核投递构造 + 新增无参真实签名构造 |
| `FMLClientSetupEvent` | 重写 | 同上 |
| `FMLDedicatedServerSetupEvent` | **新建** | `extends ParallelDispatchEvent`；无参 + `(String modId)` 构造（此前 NeoForge 侧缺失，Forge 侧同名类已存在） |
| `FMLLoadCompleteEvent` | 重写 | `extends ParallelDispatchEvent`（原为非 Event 生成桩，`enqueueWork` 返回 null）；现为可投递 Event，`enqueueWork` 继承基类实现 |
| `InterModEnqueueEvent` | 改基类 | `extends ModLifecycleEvent`（原生成桩无父类，非 Event 不可投递）；IE 真实处理器 `enqueueIMCs(InterModEnqueueEvent)` |
| `InterModProcessEvent` | 改基类 | `extends ModLifecycleEvent`；保留原 `getIMCStream(Predicate)` + BehaviorProbe 留痕行为 |

`enqueueWork` 行为级实现（真实 FML 语义的串行退化形态）：Runnable **直接 run** / Supplier **直接 get**，
返回 `CompletableFuture.completedFuture(...)`（调用方 join/get 立即得值，不引入并行执行器/屏障等待），
每次执行经 `BehaviorProbe.record` 留痕（可 grep `BehaviorProbe: net.neoforged.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork`）。

兼容性：ForgeKernel 现有调用点 `new net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent(modId)`（ForgeKernel.java:224）
签名不变；`ForgeEventBus.isLifecycleOnce` 按包前缀判定，不受影响。

## COMPILE

规定命令（最终一次）：
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa4_3_classes $(find src/net/neoforged/fml/event -name '*.java')
→ EXIT=0
```
产物：`net/neoforged/fml/event/lifecycle/{ModLifecycleEvent,ParallelDispatchEvent,FMLCommonSetupEvent,FMLClientSetupEvent,FMLDedicatedServerSetupEvent,FMLLoadCompleteEvent,InterModEnqueueEvent,InterModProcessEvent}.class`。
附加验证：把 `src/nexus/forge/ForgeKernel.java` + 两代 `FMLJavaModLoadingContext.java` 一并纳入同一次编译，
**我的 8 个类与 ForgeKernel/ForgeEventBus/FMLJavaModLoadingContext 全部产出 class**（内核调用点兼容）。
备注：该附加编译报了 **1 个与本任务无关的既有错误**——`src/net/minecraft/server/level/ServerPlayer.java:89`
`getBukkitEntity()` 返回类型 `CraftPlayer` 与 `Entity` 的 `CraftEntity` 不兼容（非拥有文件，未触碰，仅在此报备）。

## SMOKE（纯 JVM，不启动游戏；源码在 `/tmp/sa4_3_smoke/`，不入库）

1. `Smoke`（**24 项 ALL PASS**，classpath=/tmp/sa4_3_classes）：
   - `Class.forName` 逐个解析 8 个新类（initialize=true）全部 LOADED；
   - 层次断言：`ParallelDispatchEvent extends ModLifecycleEvent`、`ModLifecycleEvent extends bus Event implements IModBusEvent`、
     四个 setup/load-complete 事件均 `extends ParallelDispatchEvent` 且 `bus Event` 可投递、两个 IMC 事件 `extends ModLifecycleEvent`；
   - 签名断言：`enqueueWork(Runnable)` / `enqueueWork(Supplier)` 均声明于 `ParallelDispatchEvent`，返回 `CompletableFuture`；
   - 行为断言：`enqueueWork(Runnable)` 内联执行（副作用标志置位）且返回已完成 future（join()==null、非异常完成）；
     `enqueueWork(Supplier)` 返回已完成 future（join()=="value-42"）；`(String modId)` 构造 + `getModId()` 记账正确；
     `FMLClientSetupEvent()` 无参真实签名构造可用；
   - mod 字节码形态链接：独立编译的 `ModLike.commonSetup(ParallelDispatchEvent)` + `invokevirtual enqueueWork`
     以 `FMLCommonSetupEvent` 实参调用 → 链接并执行成功（复刻 IE `commonSetup` 调用形态）。
2. **崩溃复现 A/B 对照**（同一 `ModLike` 类、同一 runner，仅切换类路径）：
   - A 旧桩（FMLCommonSetupEvent extends Event、无 ParallelDispatchEvent）：
     `java.lang.NoClassDefFoundError: net/neoforged/fml/event/lifecycle/ParallelDispatchEvent` ——与双端实测报错逐字一致；
   - B 新桩（SA-4.3）：`ran:true`，BehaviorProbe 留痕一行。
3. **真实 IE 类链接**：以 `/tmp/sa4_3_classes + build/classes + 解包的 IE jar` 建 URLClassLoader，
   `ImmersiveEngineering` / `IEContent` / `ClientProxy` 三个真实类 `Class.forName` 链接通过
   （真实方法体执行需 mojmap MC 类，`versions/1.21.1/server-1.21.1.jar` 为混淆名，无法在纯 JVM 下继续，非本任务范围）。
4. **内核形态兼容**：`KernelMimic` 复刻 ForgeKernel 构造/投递形态
   （`new FMLCommonSetupEvent("immersiveengineering")`、`new FMLLoadCompleteEvent("batch")`、
   `new FMLDedicatedServerSetupEvent(...)` 作为 `bus Event` 引用）→ 输出 `common=true loadComplete=true dedicated=true`。

## REQUESTS

1. **【验收】重建 dist 后复跑双端**：`build/classes` 与 `dist/nexus-loader.jar` 内仍是旧桩（无 `ParallelDispatchEvent`），
   需 `scripts/build.sh` 重建后 IE 服务端崩溃才会消失。复跑验收点：IE 舱不再出现
   `NoClassDefFoundError: net/neoforged/fml/event/lifecycle/ParallelDispatchEvent`，日志出现
   `BehaviorProbe: net.neoforged.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork` 留痕。
2. **【ForgeKernel 属主，非拥有文件】可顺带解锁两项投递**（本任务已把事件类变为可投递 Event，但投递逻辑在 ForgeKernel）：
   - `fireLoadCompleteStage()` 目前只投 Forge 侧 `FMLLoadCompleteEvent`（注释「NeoForge 侧同名类非 Event，不可投递」已失效），
     可加投 `net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent(batchId)`（Jade-1.21.1-NeoForge 真实引用该处理器）；
   - 客户端/服务端 setup 事件（`FMLClientSetupEvent` / `FMLDedicatedServerSetupEvent`）内核目前从未构造投递，
     若要按 dist 投递，`(String modId)` 构造器已就绪。
3. **【StubGenerator 回归风险】** `FMLLoadCompleteEvent`/`InterModEnqueueEvent`/`InterModProcessEvent` 原为
   「v9.1 AUTO-GENERATED」生成桩，本轮手工改写；若后续重跑 StubGenerator 会覆盖本修复，请把本文件层次
   （`ModLifecycleEvent`/`ParallelDispatchEvent` 基类 + `extends` 关系）登记进生成器继承表（参考 build/inheritance-map.properties 机制）。
4. **【既有无关编译错误报备】** `src/net/minecraft/server/level/ServerPlayer.java:89` `getBukkitEntity()` 协变返回类型冲突
   （CraftPlayer vs CraftEntity）——全量 sourcepath 编译会在此报错，属 net/minecraft 属主，本轮未触碰。
