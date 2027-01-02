# Round 5 · SA-5.14 — ObfuscationReflectionHelper 嵌套异常类补齐（SA-4.8 REQUEST #2 P0）

- 日期：2027-01-02 · 子代理：SA-5.14（Round 5）
- 拥有文件：`src/net/minecraftforge/fml/ObfuscationReflectionHelper.java`（任务给定路径，**源树中不存在**，
  见 REQUESTS #7）→ 实际落地 `src/net/neoforged/fml/util/ObfuscationReflectionHelper.java` +
  `src/net/minecraftforge/fml/util/ObfuscationReflectionHelper.java`（两代同名类，Mekanism 双版本字节码各引用一代）
- 对象：`data/component_pool/Mekanism-1.21.1-10.7.20.86.jar`（NeoForge）与
  `Mekanism-1.20.1-10.4.16.80.jar`（Forge）

## STATUS

**DONE（P0 CNFE 消账；21/21 冒烟断言 PASS；端到端 before/after 证据闭环）**

- `mekanism.client.ClientRegistration.<clinit>(ClientRegistration.java:229)` 的
  `ClassNotFoundException: net.neoforged.fml.util.ObfuscationReflectionHelper$UnableToFindFieldException`
  **已消失**（真实 ClientHarness before/after 对照，唯一变量 = 本代理 overlay class 目录）。
- 该类 `<clinit>` 现已跑通，阻塞点后移到客户端事件类缺失（`RegisterGuiLayersEvent` /
  `EntityRenderersEvent$RegisterLayerDefinitions`，REQUESTS #1，非本代理文件）。

## ROOT-CAUSE（字节码对照，非推测）

- 全 jar 扫描（两版本各一次，逐 class 文件字节匹配）：ORH 的引用面**只有一个类**
  `mekanism.common.lib.FieldReflectionHelper`：
  - 1.21.1：`invokestatic net/neoforged/fml/util/ObfuscationReflectionHelper.findField:(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;`
    + 异常表 `Class net/neoforged/fml/util/ObfuscationReflectionHelper$UnableToFindFieldException`
  - 1.20.1：同形，owner 为 `net/minecraftforge/fml/util/...`
- `ClientRegistration.<clinit>` 第一条业务指令即 `new FieldReflectionHelper` → 该类链接期解析异常表 catch 类型
  → 嵌套类缺失 → `NoClassDefFoundError`/CNFE，`ClientRegistration`（Mekanism **唯一** `FMLClientSetupEvent`
  订阅类）整体加载失败 → `clientSetupHandlers` 恒 0。
- 控制组复现（旧桩 class 前置 classpath，真实 Mekanism 字节码）：
  `LOAD FieldReflectionHelper -> java.lang.NoClassDefFoundError: net/neoforged/fml/util/ObfuscationReflectionHelper$UnableToFindFieldException`
  ← `ClassNotFoundException`，与 harness 报告逐字一致。

## CHANGES

### `src/net/neoforged/fml/util/ObfuscationReflectionHelper.java`（22 → 154 行；P0 主目标）

- 补嵌套异常类（真实 NeoForge 形态）：`public static class UnableToFindFieldException extends RuntimeException`、
  `UnableToFindMethodException extends RuntimeException`，各带 `(String)` 与 `(String, Throwable)` 构造器
  （javap 复核：`public ...$UnableToFindFieldException(java.lang.String)` / `(java.lang.String, java.lang.Throwable)`）。
- 本体由「record + return null」空壳改为**行为级真实反射**（旧桩 `findField` 返 null → 调用方 `Field.get` 必 NPE）：
  - `findField(Class,String)`：父类链逐级 `getDeclaredField` + **`setAccessible(true)`**（Mekanism 拿到 Field 后
    直接 `Field.get/set`，不 setAccessible 则私有字段必抛 IllegalAccessException）；全链 miss 抛
    `UnableToFindFieldException`（cause = NoSuchFieldException）。
  - **新增 `findMethod(Class,String,Class...)`**（旧桩缺）：父类链逐级 `getDeclaredMethod` + `setAccessible(true)`；
    miss 抛 `UnableToFindMethodException`（cause = NoSuchMethodException）。varargs 与旧 `Class[]` 形参擦除后
    描述符同为 `(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;`，字节码兼容。
  - `getPrivateValue` / `setPrivateValue`：改为真实 `Field.get/set`（泛型签名与真实 Forge 同形
    `<T,E> T getPrivateValue(Class<? super E>,E,String)`，擦除描述符不变）；访问失败包装为 `UnableToFindFieldException`。
- `BehaviorProbe.record(...)` 留痕全部保留（原文案不变），调用事实仍不静默。

### `src/net/minecraftforge/fml/util/ObfuscationReflectionHelper.java`（27 → 140 行；Forge 代际同形）

- 同上：两个嵌套异常类 + `findField`/`findMethod`/`getPrivateValue`/`setPrivateValue` 行为级
  （Mekanism 1.20.1 引用同一套面，此前 `findField` 返 null）。
- 未动 `src/net/minecraftforge/fml/common/ObfuscationReflectionHelper.java`（内核 SRG 链变体，
  非 mod 字节码引用面，FQCN 不同，补嵌套类无意义）。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa5_14_classes && mkdir -p /tmp/sa5_14_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa5_14_classes src/net/neoforged/fml/util/ObfuscationReflectionHelper.java \
  src/net/minecraftforge/fml/util/ObfuscationReflectionHelper.java
# javac rc=0（零告警零错误；任务给定路径 src/net/minecraftforge/fml/ObfuscationReflectionHelper.java 不存在，见 REQUESTS #7）
```

- 产物：`net/neoforged/fml/util/ObfuscationReflectionHelper{,$UnableToFindFieldException,$UnableToFindMethodException}.class`
  与 `net/minecraftforge/fml/util/` 同名三件套。
- 门禁：`python3 tools/ast_analyzer.py src` → `{'EMPTY_BODY':0,'LITERAL_BODY':3,'UOE':0,'NOT_IMPL':0,'MARKER':0,'EMPTY_CTOR':0}`，
  本代理两文件**零命中**；余 3 条 LITERAL_BODY 全在 `nexus/bukkit/BukkitKernel.java`（既有，非本代理文件）。
  ASM 手写注入红线：本改动零 ASM、零 ClassWriter。

## SMOKE

### ① 单元冒烟（`/home/z/sa5_14_smoke/Sa514Smoke.java`，21 断言）

```
java -cp "/home/z/sa5_14_smoke/classes:/tmp/sa5_14_classes:lib/*" Sa514Smoke   # rc=0
```

- `Class.forName` 解析 4 个嵌套类（两代 × 2）→ `PASS nested ...` ×4（public static extends RuntimeException，
  两个构造器真实实例化并断言 message/cause）。
- 真实私有字段读写：`getPrivateValue(Holder.class, h, "secret") = sa5_14-private-value`、
  `setPrivateValue(...,42,"count")` 回读 42、`getPrivateValue(static)` 读 `private static hiddenStatic = static-ok`。
- Mekanism 路径：`findField(...)` 返回的 Field 已 accessible，直接 `Field.get` 取到值；父类链遍历
  `Child -> Holder.secret`；`findMethod("ping", String)` invoke 得 `pong:x`。
- 失败语义：缺字段 → `ORH$UnableToFindFieldException`（cause NoSuchFieldException）；缺方法 →
  `ORH$UnableToFindMethodException`（cause NoSuchMethodException）。
- `BehaviorProbe.recordedCount()=24`（行为面留痕未丢）。
- 末行：`SA-5.14 SMOKE OK (0 failures)`（`PASS` 21 行 / `FAIL` 0 行）。

### ② 真实 Mekanism 字节码路径（`/home/z/sa5_14_smoke/Sa514MekPath.java`，before/after）

| 项 | control（旧桩 ORH 前置） | after（新 ORH 前置） |
|---|---|---|
| `Class.forName("mekanism.common.lib.FieldReflectionHelper")` | `NoClassDefFoundError: net/neoforged/fml/util/ObfuscationReflectionHelper$UnableToFindFieldException` ← CNFE | **OK**（catch 类型可解析） |
| `getValue(FakeBaked,"baseModel")`（真实 `findField`+`Field.get`） | 不可达 | **`base-model-value`**（经 Mekanism 自身字节码读到私有字段） |

### ③ 端到端（真实 ClientHarness，`dist/nexus-loader-fat.jar` + `dist/lib/*` + 真实 client-1.21.1.jar extras）

```
cd /home/z/sa5_14_run && java -Dnexus.side=client -Dnexus.home=<home> \
  -cp "[/tmp/sa5_14_classes:]dist/nexus-loader-fat.jar:dist/lib/*" nexus.load.ClientHarness \
  data/component_pool/Mekanism-1.21.1-10.7.20.86.jar real_client/1.21.1/client-1.21.1.jar
# baseline rc=0 / after rc=0；两侧 verdict 均 NEXUS_LOADED（标签无漂移）
```

唯一差异（逐字）：

```
- [FORGE] mod=mekanism stage=STATIC_SUBSCRIBE verdict=CLASS_NOT_FOUND class=mekanism.client.ClientRegistration cause=java.lang.ClassNotFoundException: net.neoforged.fml.util.ObfuscationReflectionHelper$UnableToFindFieldException (nexus bay client-harness-mekanism: not in own jars, kernel chain, or host loader) at mekanism.client.ClientRegistration.<clinit>(ClientRegistration.java:229) (subscriber skipped, loading continues)
+ [FORGE] mod=mekanism stage=STATIC_SUBSCRIBE verdict=CLASS_NOT_FOUND class=mekanism.client.ClientRegistration cause=java.lang.ClassNotFoundException: net.neoforged.neoforge.client.event.RegisterGuiLayersEvent (nexus bay client-harness-mekanism: not in own jars, kernel chain, or host loader) at java.lang.Class.getDeclaredMethods0(Class.java:-2) (static subscriber registration failed)
```

含义：`<clinit>` 已通过（ORH CNFE 消账），`ClientRegistration` 推进到下一道缺口（`getDeclaredMethods0`
解析订阅方法签名时缺客户端事件类；final 复跑同环境报 `EntityRenderersEvent$RegisterLayerDefinitions`，
与 `RegisterGuiLayersEvent` 交替出现——两者均不在 src，见 REQUESTS #1）。`staticSubscribers=5`、`clientSetupHandlers=0` 两侧相同——
后者要等 REQUESTS #1/#2/#4 落地后才可能 ≥1。其余 `[FORGE]` 证据行（Mekanism CLASS_LOAD `ModList.get()` NSME、
MekanismRenderer/SoundHandler/ClientHolidayInfo、CLIENT_SETUP/LOAD_* 阶段序）两侧逐字一致，无回归。

## REQUESTS

1. **[P1] 桩缺口 `net.neoforged.neoforge.client.event` 两个客户端事件类**（非本代理文件）：
   `RegisterGuiLayersEvent` 与 `EntityRenderersEvent$RegisterLayerDefinitions`（src 内该包只有
   `EntityRenderersEvent${AddLayers,CreateSkullModels,RegisterRenderers}`，无 RegisterLayerDefinitions）。
   二者是 `ClientRegistration` 静态订阅注册的当前阻塞（`getDeclaredMethods0` 解析订阅方法签名时逐方法解析，
   **多次运行首个报缺的类在两者之间交替**：after 轮报 RegisterGuiLayersEvent、final 轮报
   EntityRenderersEvent$RegisterLayerDefinitions）→ 建议同批补齐，补齐后 `clientSetupHandlers`
   才可能 ≥1（该类是唯一 FMLClientSetupEvent 订阅类）。
2. **[P0 已在案未消账] `net.neoforged.fml.ModList.get()`**（SA-4.8 REQUESTS #1）：本次实测仍是
   `mekanism.common.Mekanism.<clinit>:158 → MekanismHooks.<init>:79 → NoSuchMethodError: ModList.get()`，
   双端同因，阻塞 common @Mod 类 CLASS_LOAD。
3. **[P1 已在案] `FMLClientSetupEvent.enqueueWork(Runnable) -> CompletableFuture`**（SA-4.8 REQUESTS #3）：
   `ClientRegistration.init` 的下一道 NSME，建议同步执行并返回已完成 future。
4. **[P2] `net.minecraft.resources.ResourceKey.createRegistryKey(ResourceLocation)` 缺失**：
   `mekanism.api.MekanismAPI.registryKey:52` → `NoSuchMethodError`（SoundHandler 订阅链，实测证据行在案）。
5. **[P3] `SeparateTransformsModel$Baked` 桩缺 `baseModel`/`perspectives` 私有字段**（两代同名桩均缺）：
   Mekanism `ClientRegistration` 对其 `findField` 会走 `UnableToFindFieldException` → fallback supplier
   （行为正确、非阻塞，但模型 perspectives 修正失效，属外观级降级）。
6. **[环境] ClientHarness classpath 建议统一用 `dist/nexus-loader-fat.jar`**：本次用 `nexus-loader-universal.jar`
   时 `com.mojang.logging.LogUtils` CNFE（`Mekanism.<clinit>:149`），fat jar 内含 `com/mojang/logging/` 故正常。
   baseline/after 两侧同现，非本改动引入。
7. **[说明·路径更正]** 任务给定文件 `src/net/minecraftforge/fml/ObfuscationReflectionHelper.java` 在源树中不存在。
   源树实际为三份同名类：`net/neoforged/fml/util`（1.21.1 引用）、`net/minecraftforge/fml/util`（1.20.1 引用）、
   `net/minecraftforge/fml/common`（内核 SRG 变体，无 mod 引用面）。按「补齐 Mekanism 引用面」意图落地前两份，
   第三份保持不动（如需其嵌套异常类请显式指派）。编译/冒烟命令中的路径已按实际文件更正，其余参数与任务一致。
8. **[集成] dist/ 未重建**（并行代理 + dist 互斥锁，且本次运行期间 `build/classes` 正被其它代理重建为空）：
   以上均为 overlay classpath 等价验证。集成时 `scripts/build.sh` 后请用 `scripts/dual_end_test_runner.sh`
   复跑 Mekanism 双端，确认 SERVER_ONLY/CLIENT_ONLY 判定与 `clientSetupHandlers` 变化。
