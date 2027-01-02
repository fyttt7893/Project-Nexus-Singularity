# Round 4 · SA-4.8 — Mekanism SERVER_ONLY 根修（NeoForge 客户端入口未执行）

- 日期：2027-01-02 · 子代理：SA-4.8（Round 4）
- 拥有文件（仅改这两份）：`src/nexus/load/EntrypointInvoker.java`、`src/nexus/forge/ForgeKernel.java`
- 对象：`data/component_pool/Mekanism-1.21.1-10.7.20.86.jar`（NeoForge 1.21.1，`@Mod("mekanism")` ×2：
  `mekanism.client.MekanismClient`（`dist=CLIENT`，ctor `(ModContainer)`）+ `mekanism.common.Mekanism`
  （无 dist，ctor `(ModContainer, IEventBus)`），`@EventBusSubscriber` 9 类，jar 内 **0** 处 DistExecutor 引用、
  8 类引用 `FMLEnvironment`、4 类引用 `ModList`、2 类引用 `FMLClientSetupEvent`）

## STATUS

**DONE（client lifecycle 接线 + 冒烟通过；dist/ 未重建，待主代理集成构建）**

- 冒烟（ClientHarness，`-Dnexus.side=client`，真实 client-1.21.1.jar extras）：`ISOLATED_PROBED` → **`NEXUS_LOADED`**，
  rc 0，2.16s（看门狗 20s 内），`crashed=false timeout=false exitAttempted=false`。
- 证据行：`[ENTRYPOINT] side=client file=Mekanism-1.21.1-10.7.20.86.jar mod=mekanism client lifecycle executed=true
  stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP,CLIENT_SETUP,LOAD_REGISTRIES,LOAD_COMPLETE classes=1/2
  staticSubscribers=4 commonSetupHandlers=0 clientSetupHandlers=0 verdict=OK`。
- 双端含义：服务端既有 NEXUS_LOADED + 客户端现 NEXUS_LOADED → dual_end judge 的 SERVER_ONLY（仅服务端 ≥ RECOGNIZED）
  判定条件不再成立。残余阻塞全部是**内核 API 桩缺口**（见 REQUESTS #1-#3），不在本代理文件所有权内。

## ROOT-CAUSE

客户端侧对 forge-like 工件从未执行 Forge/NeoForge 生命周期：

1. `ClientHarness` → `EntrypointInvoker.probe` → `invoke`，对 @Mod 类只做 `clazz.getDeclaredConstructor().newInstance()`
   （EntrypointInvoker.java 旧 :395，"instantiated (no onInitialize method) [forge-like @Mod entry: construction only,
   no Forge lifecycle bus on entrypoint path]"）。MekanismClient 仅有 `(ModContainer)` 注入式构造器 →
   `NoSuchMethodException: mekanism.client.MekanismClient.<init>()`（baseline 实测，`init failed`）。
   服务端 `NexusKernel.runProbes` 对 forge-like 走的是 `ForgeKernel.loadMod`（注入式构造器逐尝试 + 静态订阅 +
   MOD 总线 setup），客户端从未接到这条链——**同一 jar 两端走的是两套入口语义**，这才是 SERVER_ONLY 的根因。
2. 客户端 verdict 由 `invoked==0` 直落 `ISOLATED_PROBED`（两个 @Mod 类：MekanismClient 无参构造失败；
   `mekanism.common.Mekanism` 类加载期 `<clinit>` → `MekanismHooks.<init>:79` → `NoSuchMethodError:
   net.neoforged.fml.ModList.get()`，内核 `src/net/neoforged/fml/ModList.java` 桩无 `get()` 静态方法）。
3. 即便构造成功，旧客户端路径也没有 `FMLClientSetupEvent` 分发、没有静态订阅注册、`FMLEnvironment.dist` 恒为
   桩默认 `DEDICATED_SERVER`（DistExecutor `*WhenOn(Dist.CLIENT)` 永不选 client 分支）。

## CHANGES

### `src/nexus/forge/ForgeKernel.java`（797 → 1119 行）

- 新增 `loadModClient(ModArtifact, NexusClassLoader)` / `loadModClient(artifact, loader, List<String> selectedClasses)`：
  客户端环境完整生命周期入口。内部：未声明批次时 `beginBatch(1)`（ClientHarness 单 mod JVM 使收尾触发
  LOAD_REGISTRIES / LOAD_COMPLETE）→ `applyDist(CLIENT)` → `loadClasses(..., distNote)`。
- `loadMod` 行为保持（服务端：首个 @Mod 类），主体抽为共用 `loadClasses(artifact, loader, classes, distNote)`：
  逐 @Mod 类 **容器级隔离**（单类失败记 `[FORGE] mod=.. stage=.. verdict=.. class=..`，其余类继续）；
  STATIC_SUBSCRIBE → COMMON_SETUP（两代 MOD 总线 FMLCommonSetupEvent）→ **CLIENT_SETUP**（仅客户端路径：两代
  MOD 总线投递 `FMLClientSetupEvent`，本生态总线零 handler 才告警，`[FORGE] mod=.. side=client stage=CLIENT_SETUP
  handlersExecuted=N verdict=OK|NO_HANDLERS`）→ 批次级阶段。成功证据行客户端附 `side=client`、
  `clientSetupHandlers=N classesConstructed=N/M`。阶段序按真实 FML：CONSTRUCT → STATIC_SUBSCRIBE → COMMON_SETUP
  → SIDED_SETUP(FMLClientSetupEvent)（静态订阅必须先于事件分发，否则 client setup 事件到达 0 handler）。
- `ModLoadResult` 扩展字段：`side`、`clientSetupHandlers`、`classesAttempted`、`classesConstructed`
  （旧 6 参构造保留，服务端路径 / NexusKernel 消费面零改动）。
- `applyDist(Env)`：两代 `FMLEnvironment.dist`（`net.neoforged.fml.loading.FMLEnvironment` /
  `net.minecraftforge.fml.loading.FMLEnvironment`）置为 `Dist.CLIENT`。字段是 `static final` 非编译期常量，
  JDK 21 反射 `Field.set` 实测抛 `IllegalAccessException: Can not set static final`，改走
  `sun.misc.Unsafe.staticFieldOffset/putObject`（内核 `ConfigTracker` 同一 JDK 面）；证据
  `[FORGE] side=client FMLEnvironment dist applied: FMLEnvironment{net.neoforged.fml/FMLEnvironment.dist=CLIENT(unsafe),
  net.minecraftforge.fml/FMLEnvironment.dist=CLIENT(unsafe)}`。服务端路径不调用，DEDICATED_SERVER 语义不变。
- `selectModClassesForSide(artifact, env)`（public static）：@Mod 类按 dist 选类——显式匹配本侧的类优先、无 dist
  的 common 类次之、对侧类剔除（真实 `FMLJavaModLanguageProvider` dist 过滤同义；STANDALONE/UNKNOWN 不过滤）。
- `modDistAttribute(artifact, className)`（public static）：内核 `@Mod` 桩注解接口没有 `dist` 元素，反射面拿不到，
  按 jar 字节码 ASM 只读（`ClassReader` + `ClassVisitor.visitAnnotation` → `AnnotationVisitor.visitArray/visitEnum`，
  ASM 对 `Dist[] dist()` 的枚举数组元素逐项调 `visitEnum`，第一版只覆写 `visit(name,value)` 实测恒 null 已修正）。
  两代描述符 `net/neoforged/fml/common/Mod` 与 `net/minecraftforge/fml/common/Mod`；任何失败按"未声明"处理，绝不抛。
- 新增 `STAGE_CLIENT_SETUP = "CLIENT_SETUP"` 常量（ForgeDiagnostics 非本代理文件，本地定义）。

### `src/nexus/load/EntrypointInvoker.java`（1036 → 1105 行）

- `selectEntries` forge-like 分支：改为 `ForgeKernel.selectModClassesForSide(artifact, env)`，对侧类入
  `skipped=[dist-opposite:<class>]`；rule 文本客户端追加 "client env: full client lifecycle via ForgeKernel
  (construct -> static subscribe -> common setup -> client setup)"。
- `invoke`：`isForgeLike() && env()==CLIENT && loader instanceof NexusClassLoader` → 新增
  `invokeForgeClientLifecycle(artifact, entries, bay, notes)`（在 mixin 预载之后、逐入口浅实例化之前分流；
  非 client / 非 Nexus 舱保留原回退语义并更新注释）。
- `invokeForgeClientLifecycle`：调 `ForgeKernel.get().loadModClient(artifact, bay, entries)`（选择证据行与执行同一份
  类序）→ 落 RESULT 级 `[ENTRYPOINT] side=client file=.. mod=.. client lifecycle executed=true stages=..
  classes=N/M staticSubscribers=.. commonSetupHandlers=.. clientSetupHandlers=.. verdict=OK|CONSTRUCT_FAILED`
  → 判定：`constructed()` → `NEXUS_LOADED`（与服务端 forge 批次「constructed → NEXUS_LOADED」同构）；
  全部类构造失败 → `ISOLATED_PROBED`（保持客户端 harness 既有标签族，避免报告面标签漂移；服务端同况为
  FAILED_DIAGNOSED，见 REQUESTS #7）；内核自身异常 → `FAILED_DIAGNOSED` + `client lifecycle executed=false
  reason=kernel-failure`。诊断串完整携带逐类 `[FORGE]` 证据行与 `FMLEnvironment{..}` 片段，不吞。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa4_8_classes && mkdir -p /tmp/sa4_8_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa4_8_classes src/nexus/load/EntrypointInvoker.java src/nexus/forge/ForgeKernel.java \
  src/net/minecraft/world/entity/Entity.java
# javac rc=0；仅 2 条 "Unsafe is internal proprietary API" 警告（applyDist，预期）
```

- 说明：任务给定的命令（仅两文件）在当前源树**无法通过**——`-sourcepath src` 隐式编译链拉到
  `src/net/minecraft/server/level/ServerPlayer.java:89`（`getBukkitEntity()` 协变覆写，SA-4.2 follow-up 修过的继承边），
  javac 隐式归因阶段报 `CraftPlayer is not compatible with CraftEntity`（与本次改动无关：未改动的
  EntrypointInvoker.java 单独编译同样不触发，ForgeKernel 经 `ForgeRegistries` 桩链拉到该文件）。
  两种等价解法均已验证：① 命令行显式追加未修改的 `src/net/minecraft/world/entity/Entity.java`（采用，见上）；
  ② `-cp "lib/*:build/classes"` 让隐式依赖从上次全量构建产物解析。全量构建（`scripts/build.sh`）本身不受影响。
- `scripts/code_review.sh`：FAIL 为**既有门禁态**（[1/8][3/8] 空壳、[7/8] 覆盖率、[9/8] stub_eraser），
  输出与 `tools/ast_analyzer.py src` 均零命中本代理两文件；[4/8] ASM 手写注入门（红线 1）PASS（本改动 ASM 只读注解，
  零 ClassWriter）。

## SMOKE

命令（overlay：本代理 8 个新 class 目录前置 + 既有 `dist/nexus-loader.jar`，dist/ 未重建）：

```
cd /tmp/sa4_8_smoke/after && java -Dnexus.side=client -Dnexus.home=/tmp/sa4_8_smoke/home \
  -cp "/tmp/sa4_8_overlay:dist/nexus-loader.jar:dist/lib/*" nexus.load.ClientHarness \
  data/component_pool/Mekanism-1.21.1-10.7.20.86.jar real_client/1.21.1/client-1.21.1.jar
```

| 项 | baseline（dist 现状） | after（overlay） |
|---|---|---|
| rc / verdict | 1 / `ISOLATED_PROBED` | **0 / `NEXUS_LOADED`** |
| 耗时 | ~1.9s | 2.16s（看门狗 20s） |
| `client lifecycle executed=true` | 0 | **2**（RESULT 行 + diagnostic 回显） |
| `stage=CLIENT_SETUP` | 0 | **1**（`handlersExecuted=0 verdict=NO_HANDLERS`） |
| `FMLEnvironment dist applied` | 0 | **1**（两代 `.dist=CLIENT(unsafe)`） |
| report | crashed=false timeout=false exitAttempted=false | 同左 |

after 关键行（`/tmp/sa4_8_smoke/FINAL-mekanism-harness.out`，逐字）：

```
[ENTRYPOINT] side=client file=Mekanism-1.21.1-10.7.20.86.jar selected=[mekanism.client.MekanismClient, mekanism.common.Mekanism] skipped=[] reason=eco=neoforge (forge-like: @Mod annotated classes (no static entrypoints); client env: full client lifecycle via ForgeKernel (construct -> static subscribe -> common setup -> client setup)); ...
[FORGE] side=client FMLEnvironment dist applied: FMLEnvironment{net.neoforged.fml/FMLEnvironment.dist=CLIENT(unsafe),net.minecraftforge.fml/FMLEnvironment.dist=CLIENT(unsafe)}
[FORGE] mod=mekanism stage=CLASS_LOAD verdict=LINKAGE_MEMBER_MISSING class=mekanism.common.Mekanism cause=java.lang.NoSuchMethodError: 'net.neoforged.fml.ModList net.neoforged.fml.ModList.get()' at mekanism.common.integration.MekanismHooks.<init>(MekanismHooks.java:79) (mod class isolated, batch continues)
ForgeKernel: @EventBusSubscriber mekanism.client.render.MekanismShaders -> GAME bus (+1 handlers, eco=neoforge)
ForgeKernel: @EventBusSubscriber mekanism.common.lib.multiblock.MultiblockManager -> GAME bus (+1 handlers, eco=neoforge)
ForgeKernel: @EventBusSubscriber mekanism.common.lib.transmitter.TransmitterNetworkRegistry -> GAME bus (+2 handlers, eco=neoforge)
[FORGE] mod=mekanism side=client stage=CLIENT_SETUP handlersExecuted=0 verdict=NO_HANDLERS
[FORGE] mod=mekanism side=client stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP,CLIENT_SETUP verdict=OK class=mekanism.client.MekanismClient staticSubscribers=4 setupHandlers=0 clientSetupHandlers=0 classesConstructed=1/2
[FORGE] stage=LOAD_REGISTRIES mod=batch(1) registries=16 handlersExecuted=0 verdict=NO_HANDLERS
[FORGE] stage=LOAD_COMPLETE mod=batch(1) handlersExecuted=0 verdict=NO_HANDLERS
[ENTRYPOINT] side=client file=Mekanism-1.21.1-10.7.20.86.jar mod=mekanism client lifecycle executed=true stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP,CLIENT_SETUP,LOAD_REGISTRIES,LOAD_COMPLETE classes=1/2 staticSubscribers=4 commonSetupHandlers=0 clientSetupHandlers=0 verdict=OK
CLIENT-HARNESS verdict=NEXUS_LOADED
```

辅助验证（/tmp/sa4_8_exp/Dist.java，同 JVM 调 `loadModClient` 后）：
`selectModClassesForSide(CLIENT)=[MekanismClient, Mekanism]`，`(SERVER_DEDICATED)=[Mekanism]`，
`modDistAttribute(MekanismClient)=CLIENT`、`(Mekanism)=null`；`FMLEnvironment.dist` 两代 `DEDICATED_SERVER → CLIENT`，
`getDist()=CLIENT`；`DistExecutor.safeRunWhenOn/runWhenOn(Dist.CLIENT)` **走 client 分支**；
`safeRunForDist(client, server)` 仍走 server 分支（桩硬编码，REQUESTS #5；Mekanism 自身 0 引用，非阻塞）。

回归：
- 服务端语义：`ForgeKernel.loadMod`（单类路径）在同 JVM 复跑，证据行
  `[FORGE] mod=mekanism stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP verdict=OK class=mekanism.client.MekanismClient staticSubscribers=4 setupHandlers=0`
  与 diag 开头 `; ctor=no-arg absent -> context-injected forms; ctor#1(ModContainer) constructed; ...` **与 baseline 逐字一致**。
- 其它 NeoForge 1.21.1 槽（ironchest / Jade / balm，client harness）baseline → after 均 `ISOLATED_PROBED`（标签无漂移），
  诊断由"无参构造 NoSuchMethodException"升级为分阶段 `[FORGE] ... stage=CLASS_LOAD/CONSTRUCT verdict=LINKAGE_VERIFY|...`
  真实根因（`BlockCapability.createSided` NSME、Level/LevelReader VerifyError——harness 无重映射管线，既有缺口）。

## REQUESTS

1. **[P0] 桩缺口 `net.neoforged.fml.ModList.get()`**（`src/net/neoforged/fml/ModList.java`，非本代理文件）：补
   `public static ModList get()`（返回单例/新实例均可）+ 按需 `isLoaded` 真实值。阻塞 `mekanism.common.Mekanism`
   （common @Mod 类）CLASS_LOAD（MekanismHooks:79 / ClientHolidayInfo:26 / MethodData / ModVersionLoadedCondition /
   MekAnnotationScanner），双端同因；也是 REQUESTS #6 的前置。
2. **[P0] 桩缺口 `ObfuscationReflectionHelper$UnableToFindFieldException`**（`src/net/neoforged/fml/util/ObfuscationReflectionHelper.java`）：
   补嵌套 `public static class UnableToFindFieldException extends RuntimeException {}`（及 `UnableToFindMethodException`）。
   `mekanism.client.ClientRegistration.<clinit>:229` 以其为 catch 类型 → CNFE；该类是 Mekanism **唯一**
   `FMLClientSetupEvent` 订阅类（`init(FMLClientSetupEvent)`），补齐后 `clientSetupHandlers` 才可能 ≥1。
3. **[P1] 桩缺口 `FMLClientSetupEvent.enqueueWork(Runnable)`**（`src/net/neoforged/fml/event/lifecycle/FMLClientSetupEvent.java`，
   Forge 同名桩同样缺）：`ClientRegistration.init` 调 `event.enqueueWork(Runnable) -> CompletableFuture`，#2 落地后下一道 NSME。
   建议同步执行（或单线程 executor）并返回已完成 future。
4. **[P1] 桩缺口 `net.neoforged.fml.loading.FMLEnvironment.production`**（Forge 桩已有 `public static final boolean production = true`）：
   Mekanism `ItemDeferredRegister` / `GeneralConfig` 以 getstatic 读取 → NSFE。
5. **[P2] `src/net/minecraftforge/fml/DistExecutor.java`**：`safeRunForDist/runForDist/callForDist/unsafeRunForDist`
   硬编码 server 分支，应按 `FMLEnvironment.dist` 选择（本代理已在客户端把 dist 置为 CLIENT，`*WhenOn` 家族已正确）。
   Mekanism 1.21.1 jar 0 处 DistExecutor 引用——非阻塞，影响其它用 DistExecutor 的 Forge mod 客户端。
6. **[决策] 服务端 @Mod dist 选类**：`ForgeKernel.loadMod` 仍取 `entries.get(0)`（Mekanism 在专用服务端实际构造的是
   `MekanismClient`，真实 FML 只会装 `mekanism.common.Mekanism`）。切到 `selectModClassesForSide(SERVER_DEDICATED)` 是一行改动，
   但在 #1 落地前会把 Mekanism 服务端从 NEXUS_LOADED 回归为 FAILED_DIAGNOSED（`Mekanism.<clinit>` NSME）——建议与 #1 同批落地。
7. **[决策] 判定标签对称**：客户端"全部 @Mod 类构造失败"记 `ISOLATED_PROBED`（harness 既有标签族），服务端 forge 批次同况记
   `FAILED_DIAGNOSED`；judge 两者均 < RECOGNIZED，不影响 SERVER_ONLY/CLIENT_ONLY 判定，是否统一由主代理定。
8. **[集成] dist/ 重建**：本代理未重建 `dist/nexus-loader.jar`（并行代理 + dist 互斥锁），冒烟以 overlay classpath 等价验证；
   集成时 `scripts/build.sh` 后请用 `scripts/dual_end_test_runner.sh` 复跑 Mekanism-1.21.1 双端确认 SERVER_ONLY 消账。
9. **[工具链] javac `-sourcepath src` 隐式编译**：ForgeKernel 经 `ForgeRegistries` 桩链隐式拉入 `ServerPlayer.java`，
   隐式归因阶段误报协变覆写错误（显式传 `Entity.java` 或 cp 加 `build/classes` 即过）——其它代理编译 ForgeKernel 时会撞同一坑。
