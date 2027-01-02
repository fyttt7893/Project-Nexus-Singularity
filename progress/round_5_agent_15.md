# Round 5 · SA-5.15 — FMLClientSetupEvent.enqueueWork + FMLEnvironment.production 补齐（SA-4.8 REQUEST #3/#4 P1）

- 日期：2027-01-02 · 子代理：SA-5.15（Round 5）
- 拥有文件（仅改这两份）：`src/net/neoforged/fml/event/lifecycle/FMLClientSetupEvent.java`、
  `src/net/neoforged/fml/loading/FMLEnvironment.java`
- 对象：SA-4.8 冒烟报告的两处 NeoForge 内核 API 桩缺口（Mekanism 1.21.1 客户端 `ClientRegistration.init` 的
  `event.enqueueWork(Runnable)` 调用；`GeneralConfig` / `ItemDeferredRegister` / `TileEntityTypeDeferredRegister`
  的 `getstatic FMLEnvironment.production`）。

## STATUS

**DONE（production 真缺口已补；enqueueWork 核实为基类继承可见、无需补声明；编译 rc=0；冒烟 16/16 PASS）**

- `FMLEnvironment.production`：**真实缺口**（baseline 实测 `NoSuchFieldError`），已补 `public static final boolean production = true`。
- `FMLClientSetupEvent.enqueueWork(Runnable/Supplier)`：**非缺口**——SA-4.8 的"下一道 NSME"是只读 `FMLClientSetupEvent.java`
  的静态误判。真实调用形态 `invokevirtual net/neoforged/fml/event/lifecycle/FMLClientSetupEvent.enqueueWork:(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;`
  由 JVM 沿超类链解析到 `ParallelDispatchEvent` 的两个 public 行为级实现（直接执行 + completedFuture，SA-4.3 落地），
  baseline（未改动 dist 桩）实测即可完成。本次按"若基类已有则确认继承可见"处理：**不重复声明**（与真实 NeoForge 类形一致），
  在类 javadoc 中把继承面写明，消除后续静态复读的同类误判。
- `dist` 访问面核对：`public static final Dist dist` + `getDist()`，Mekanism 5 个类的 `getstatic dist` 形态与内核 `ForgeKernel.applyDist(CLIENT)`
  （Unsafe 写 static final）在改动后的类上均正常（默认 DEDICATED_SERVER 语义不变，客户端路径变 CLIENT）。

## CHANGES

### `src/net/neoforged/fml/loading/FMLEnvironment.java`（16 → 35 行）

- 新增 `public static final boolean production = true;`：真实语义——仅开发运行态（userdev / 数据生成等非正式启动）为 false，
  正式启动的游戏进程（客户端或专用服务端）恒 true；内核加载正式发布工件、无 dev 运行态 → 恒 true（与 Forge 侧桩
  `net.minecraftforge.fml.loading.FMLEnvironment.production` 同值）。Mekanism 1.21.1 二进制实际读点（javap 核对）：
  `GeneralConfig` / `ItemDeferredRegister` / `TileEntityTypeDeferredRegister` → `getstatic ...FMLEnvironment.production:Z`。
- `dist` 字段补 javadoc（访问面说明 + 内核客户端路径置 CLIENT 的机制），**声明零改动**。
- 事实说明：真实 NeoForge 的 `production` 不是编译期常量（否则 Mekanism 字节码会被 javac 内联为 `true` 而非 getstatic）；
  本桩按任务要求写成 `= true`（带 ConstantValue 属性）。二者对真实 mod 二进制等价（getstatic 读到的都是 true），
  仅内核自身代码编译时会把 `true` 内联——值相同，无行为差。

### `src/net/neoforged/fml/event/lifecycle/FMLClientSetupEvent.java`（仅 javadoc，声明零改动）

- 类注释补充 SA-5.15 核对结论：enqueueWork 两个重载由 `ParallelDispatchEvent` public 继承可见（反射 `getMethod` 可见、
  `getDeclaredMethod` 不在本类，与真实 NeoForge 同形），并记录 Mekanism `ClientRegistration.init` 的真实 invokevirtual 描述符，
  以及 Supplier 泛型重载 `public <T> CompletableFuture<T> enqueueWork(Supplier<T>)`。
- 构造器 / 继承层次 / 行为探针全部保持（SA-4.3 形态）。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa5_15_classes && mkdir -p /tmp/sa5_15_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa5_15_classes src/net/neoforged/fml/event/lifecycle/FMLClientSetupEvent.java \
  src/net/neoforged/fml/loading/FMLEnvironment.java
# javac rc=0（隐式编译链：ParallelDispatchEvent / ModLifecycleEvent / IModBusEvent / bus.api.Event / Dist / BehaviorProbe / NexusLogger，共 11 class，零警告）
```

javap（编译产物）：

```
public class net.neoforged.fml.event.lifecycle.FMLClientSetupEvent extends net.neoforged.fml.event.lifecycle.ParallelDispatchEvent {
  public net.neoforged.fml.event.lifecycle.FMLClientSetupEvent();
  public net.neoforged.fml.event.lifecycle.FMLClientSetupEvent(java.lang.String);
}
public final class net.neoforged.fml.loading.FMLEnvironment {
  public static final net.neoforged.api.distmarker.Dist dist;
  public static final boolean production;        # 新增，ConstantValue=true
  private net.neoforged.fml.loading.FMLEnvironment();
  public static net.neoforged.api.distmarker.Dist getDist();
}
```

- `python3 tools/ast_analyzer.py src --asm-injection-gate`：`[ASM-INJECTION] PASS`（7824 文件扫描；本改动零 ASM、零 net/minecraft 触碰）。

## SMOKE

冒烟设计（`/tmp/sa5_15_smoke/`）：`smoke.ModLike` 按 Mekanism 真实字节码形态编译——
`invokevirtual FMLClientSetupEvent.enqueueWork:(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;`、
`invokevirtual ...enqueueWork:(Ljava/util/function/Supplier;)...`、`getstatic FMLEnvironment.production:Z`、`getstatic FMLEnvironment.dist:Lnet/neoforged/api/distmarker/Dist;`
（为逼出真实 getstatic，ModLike 对照一份"仅编译用"的非常量 production 变体编译，运行时不进 classpath）。`smoke.Smoke` 做 16 项断言，
客户端 dist 以内核真实 `ForgeKernel.applyDist(CLIENT)`（反射调用私有静态）切换。

| 项 | baseline（dist/nexus-loader.jar 现状桩） | after（/tmp/sa5_15_classes 前置 overlay） |
|---|---|---|
| `enqueueWork(Runnable)` on `FMLClientSetupEvent`（Mekanism init 形态） | **已可完成**（`CompletableFuture[Completed normally]`，继承解析） | 同左，counter==1 |
| `getstatic FMLEnvironment.production` | **`NoSuchFieldError: ... does not have member field 'boolean production'`** | **true** |
| 断言汇总 | — | **`SMOKE RESULT pass=16 fail=0`**，rc 0 |

after 关键行（`/tmp/sa5_15_smoke/SMOKE.out`，逐字）：

```
PASS enqueueWork(Runnable) runs synchronously exactly once (Mekanism init shape, invokevirtual FMLClientSetupEvent.enqueueWork) :: counter=1
PASS enqueueWork(Runnable) returns completed future (join never blocks) :: done=true exceptional=false
PASS enqueueWork(Supplier<T>) runs synchronously exactly once :: counter=1
PASS enqueueWork(Supplier<T>) future carries supplied value
PASS FMLClientSetupEvent extends ParallelDispatchEvent
PASS FMLClientSetupEvent is net.neoforged.bus.api.Event + IModBusEvent (MOD-bus dispatchable)
PASS getMethod(enqueueWork,Runnable) public, declaring class = ParallelDispatchEvent :: return=java.util.concurrent.CompletableFuture
PASS getMethod(enqueueWork,Supplier) public, declaring class = ParallelDispatchEvent
PASS not redeclared in FMLClientSetupEvent (same as real NeoForge; SA-4.8 static-read false positive explained)
PASS enqueueWork declared on ParallelDispatchEvent returns CompletableFuture<Void>
PASS ModLike.isProduction() -> getstatic FMLEnvironment.production == true
PASS FMLEnvironment.production is public static final boolean :: modifiers=public static final
PASS FMLEnvironment.production reflective value == true
PASS FMLEnvironment.dist is public static final Dist
PASS server semantics unchanged: dist/getDist() default DEDICATED_SERVER (getstatic + invokestatic)
  applyDist evidence: FMLEnvironment{net.neoforged.fml/FMLEnvironment.dist=CLIENT(unsafe),net.minecraftforge.fml/FMLEnvironment.dist=CLIENT(unsafe)}
PASS after ForgeKernel.applyDist(CLIENT): getstatic dist == CLIENT && getDist() == CLIENT
INFO enqueueWork(Runnable) throwing body -> synchronous rethrow (stub: direct run; real FML: exceptional future)
SMOKE RESULT pass=16 fail=0 BehaviorProbe.recordedCount=5
```

BehaviorProbe 留痕（内核证据面，mod 调用事实未丢失）：`BehaviorProbe: net.neoforged.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork :: enqueueWork(java.lang.Runnable)` /
`:: enqueueWork(java.util.function.Supplier)`；构造探针 `...FMLClientSetupEvent.FMLClientSetupEvent :: FMLClientSetupEvent()` 各 1 条。

## REQUESTS

1. **[集成] dist/ 重建**：`FMLEnvironment.production` 仅在源树 + `/tmp/sa5_15_classes` overlay，`dist/nexus-loader.jar`（08:50 构建）仍是旧桩
   （baseline 列即其现状）。主代理集成 `scripts/build.sh` 后请复跑 Mekanism-1.21.1 客户端 harness，确认 `GeneralConfig` /
   `ItemDeferredRegister` / `TileEntityTypeDeferredRegister` 的 getstatic 不再 NSFE；`ClientRegistration.init` 的 enqueueWork 路径本身已无桩阻塞，
   其余前置仍是 SA-4.8 #1（`ModList.get()`）与 #2（`ObfuscationReflectionHelper$UnableToFindFieldException`，本代理核对时源树仍缺）。
2. **[P2 · 非本职文件] Forge 侧同名桩**：`src/net/minecraftforge/fml/event/lifecycle/FMLClientSetupEvent.java` 为 `final class extends Event`、
   仅 `(String modId)` 构造、**无 enqueueWork**，且 src 中不存在 `net.minecraftforge.fml.event.lifecycle.ParallelDispatchEvent`——
   Forge 1.17+ 生态 mod 的 `invokevirtual FMLClientSetupEvent.enqueueWork` 会真 NSME（Mekanism 为 NeoForge，不受影响）。
   建议对齐 NeoForge 侧形态（抽 Forge `ParallelDispatchEvent` 行为级基类，`FMLClientSetupEvent/FMLCommonSetupEvent/...` 继承）。
3. **[P3 · 行为级差异观察，非本职文件] `ParallelDispatchEvent.enqueueWork` 异常形态**：工作项抛异常时桩同步重抛
   （直接 `run()`/`get()`），真实 FML（`CompletableFuture.runAsync/supplyAsync`）捕获为异常完成的 future。用
   `enqueueWork(...).exceptionally/whenComplete` 的 mod 在桩下会看到同步异常而非异常 future。一行级修法：try/catch 后
   `CompletableFuture.failedFuture(t)`（`src/net/neoforged/fml/event/lifecycle/ParallelDispatchEvent.java`）。
4. **[流程] 桩缺口核验方式**：SA-4.8 #3 由"只读叶类源码"得出，未走超类链 / javap。建议后续"某类缺某成员"的判定以
   `javap -p <类>` + 超类链（或直接对照 mod 字节码做 baseline 运行）为准，避免同类误判占用一轮代理。
