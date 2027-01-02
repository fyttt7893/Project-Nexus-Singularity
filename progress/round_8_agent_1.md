# Round 8 · SA-8.1 — Jade 残余缺口桩修复（重派 SA-7.1，SA-6.15 清单 #1~#8 分批闭环）

- 日期：2027-01-02 · 子代理：SA-8.1（Round 8，重派 SA-7.1——上轮超时）
- 拥有文件：`world/phys/{HitResult,BlockHitResult}.java`、`network/chat/{FormattedText,Component,MutableComponent}.java`、
  `ReportedException.java`、`client/gui/components/{AbstractWidget,EditBox}.java`、`CustomPacketPayload.java`、
  `network/codec/ByteBufCodecs.java`、`core/{DefaultedRegistry,Registry}.java`、`resources/{ResourceLocation,ResourceLocation$Serializer}.java`、
  `network/FriendlyByteBuf.java`、`world/LockCode.java`
- 对象：Jade-1.21.1-NeoForge-15.11.0 308 类在 NexusClassLoader 舱内逐类链接；基线 ok=263（SA-6.15）。

## STATUS

**DONE（三批全部闭环；全树 javac EXIT=0；冒烟 Jade ok 263 → 282/308；VerifyError/ICCE/InstantiationError/NSME/NSFE 五族全部归零）**

- 关键事实：SA-7.1 超时前**源码编辑已全部落盘**（15 个文件 mtime 10:36–10:47，文件头均带 `SA-7.1（Round 7）` 修正注释），
  但未做编译验证、未冒烟、未写进度文件。SA-8.1 本轮**零新增源码改动**，职责为：逐批编译验证 → 全树编译 → Jade 冒烟对照 → 归档。
- 任务书第三批写的是 `src/net/minecraft/world/level/lock/LockCode.java`；实际落盘位置为 `src/net/minecraft/world/LockCode.java`。
  核对依据：`data/mappings/1.21.1_client_mappings.txt:71817` `net.minecraft.world.LockCode -> bqu`，且 Jade 字节码
  （`ItemStorageProvider.class` 常量池）引用的就是 `net/minecraft/world/LockCode`。`world/level/lock/` 是更高版本的包名，**不应新建**。
- 残余 26 类全部为 SA-6.15 已判定为"本清单之外"的两类：行为级 null 静态量（NPE 13 + 派生 EIIE 11 = 24，清单 #10）+ 外部闭包 CNFE 2（清单 #11）。
  与 SA-6.15 overlay L3 的 284 相差 2 类，差额**完全来自** overlay 中混入的 #10 部分修复（`Style$Serializer.CODEC`/`ByteBufCodecs.VECTOR3F` 非 null，
  见 /home/z/sa6_15/overlay/src），属本任务范围外，非回归。

## CHANGES

SA-8.1 零源码改动。以下为 SA-7.1 落盘、本轮验证通过的 15 文件清单（按批次），供集成对账：

| 批 | 文件 | 修正（SA-6.15 清单编号） |
|---|---|---|
| 1 | `world/phys/HitResult.java` | #1 `abstract class HitResult`（去 `extends BlockHitResult`），`protected final Vec3 location` + `protected HitResult(Vec3)` + `getLocation()`/`distanceTo()`；为桩树子类兼容保留 `protected HitResult()` 与非 abstract `getType()`（按 instanceof 分派，见 REQUESTS #3） |
| 1 | `world/phys/BlockHitResult.java` | #1 `extends HitResult`，四字段 + `(Vec3,Direction,BlockPos,boolean)` 构造器 `super(vec)`，`miss/withDirection/withPosition/getBlockPos/getDirection/getType/isInside` 行为级 |
| 1 | `network/chat/FormattedText.java` | #2 `class implements Component`（反向）→ `interface FormattedText`；嵌套 `ContentConsumer<T>` 按真实 `xe$a` 声明；`EMPTY/of/composite/getString` 为真实算法；`STOP_ITERATION` 为 `Optional.of(Unit.INSTANCE)` |
| 1 | `network/chat/Component.java` | #2 `interface Component extends com.mojang.brigadier.Message, FormattedText`；`getString()` 经 visit 拼接（非 null）；补 default `visit(ContentConsumer)`/`visit(StyledContentConsumer,Style)` |
| 1 | `network/chat/MutableComponent.java` | #2b **保持 class**，仅去 `extends FormattedText`，`implements Component`（Jade 对 withStyle/append 全为 invokevirtual） |
| 2 | `ReportedException.java` | #3 `extends RuntimeException`；`report` 字段 + `getReport()`/`getCause()`/`getMessage()`；删除无参构造器 |
| 2 | `client/gui/components/AbstractWidget.java` | #4 去 `extends EditBox`，`abstract class` + 真实四接口 + `active` 等字段 |
| 2 | `client/gui/components/EditBox.java` | #4 `extends AbstractWidget implements GuiEventListener, LayoutElement` |
| 2 | `CustomPacketPayload.java` | #5 嵌套 `Type` interface → `record Type<T extends CustomPacketPayload>(ResourceLocation id)`；`type()` 暂为 default |
| 2 | `network/codec/ByteBufCodecs.java` | #6 `class` → `interface`（成员本已全 static） |
| 2 | `core/DefaultedRegistry.java` | #6 `class implements Registry` → `interface DefaultedRegistry<T> extends Registry<T>`，实例方法转 default |
| 3 | `resources/ResourceLocation.java` | #7/#8 `withDefaultNamespace/withPath/withPrefix/withSuffix/tryParse/tryBuild/bySeparator/read/isValidPath/isValidNamespace`；`CODEC`（真 DataFixerUpper RecordCodecBuilder）+ `STREAM_CODEC`（自洽 ByteBuf 编解码） |
| 3 | `resources/ResourceLocation$Serializer.java` | #9 `implements JsonSerializer<ResourceLocation>, JsonDeserializer<ResourceLocation>` + 真实 serialize/deserialize |
| 3 | `network/FriendlyByteBuf.java` | #8 补 `writeBlockHitResult(BlockHitResult)` / `readBlockHitResult()`；SRG 别名改为委托 |
| 3 | `core/Registry.java` | #8 `byNameCodec()` 行为级（ResourceLocation.CODEC + get/getKey 映射）；与 SA-7.5 的 5 static + `getIdOrThrow` + 36 SRG 别名合并保留 |
| 3 | `world/LockCode.java`（新建） | #8 `record LockCode(String key)` + `NO_LOCK`/`CODEC`/`TAG_LOCK` + `unlocksWith/addToTag/fromTag` |

## COMPILE

全部使用 `/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src`，输出 `/tmp/sa8_1`（分批）/ `/tmp/sa8_1_full`（全树）。

| 步 | 输入 | EXIT | 产物 class 数 |
|---|---|---|---|
| 第一批 | HitResult / BlockHitResult / EntityHitResult / FormattedText / Component / MutableComponent | **0** | 1511（含 sourcepath 依赖） |
| 第二批 | ReportedException / AbstractWidget / EditBox / CustomPacketPayload / ByteBufCodecs / DefaultedRegistry | **0** | 累计 1729 |
| 第三批 | ResourceLocation / `$Serializer` / FriendlyByteBuf / Registry / LockCode | **0** | 累计 1732 |
| 全树 | `src/**/*.java` 7824 文件（与 scripts/build.sh [2/6] 同参，`-J-Xmx4g`） | **0**（2 warnings，0 error） | 8294 |

全树日志：`/home/z/sa8_1/fulltree_javac.log`。全树通过意味着 FormattedText/ByteBufCodecs/DefaultedRegistry 接口化与
AbstractWidget↔EditBox 反边**未破坏任何下游桩**（`FormattedText` 的 `StyledContentConsumer`、`Component` 的 111 处引用方、`WritableRegistry→Registry` 链等均编译通过）。

## SMOKE

装置（与 SA-6.15 §1 同一探针，源码副本 `/home/z/sa8_1/Sa8_1JadeProbe.java`）：

```bash
cd /home/z/my-project/nexus-main
javac -cp "/tmp/sa8_1_full:lib/*" -d /tmp/sa8_1_probe /home/z/sa8_1/Sa8_1JadeProbe.java
java -Dmode=link -cp "/tmp/sa8_1_probe:/tmp/sa8_1_full:lib/*" Sa615JadeProbe data/component_pool/Jade-1.21.1-NeoForge-15.11.0.jar
java -Dmode=asm  -cp "..." Sa615JadeProbe data/component_pool/Jade-1.21.1-NeoForge-15.11.0.jar
```

NexusClassLoader 舱 `Class.forName(n, true, cl)` 逐类链接 + 初始化，308 类，extras=0（JEI/text2speech 未同舱，与基线一致）。日志 `/home/z/sa8_1/{link,asm}.log`。

### 1. link 模式：`RESULT ok=282 primaryFail=26 secondaryFail=0`

| 族 | 基线（SA-6.15） | 修后（本轮） |
|---|---|---|
| **VerifyError** | 13 | **0** |
| **IncompatibleClassChangeError** | 2 | **0** |
| **InstantiationError** | 5 | **0** |
| **NoSuchMethodError** | 4 | **0** |
| **NoSuchFieldError** | 3 | **0** |
| IllegalArgumentException（主类 Jade，Gson Serializer） | 1 | **0**（主类 `snownee.jade.Jade` 推进到 NPE @ `WailaConfig$ConfigGeneral`，Gson 注册已通过） |
| NullPointerException（行为级 null 静态量） | 5 | 13 |
| ExceptionInInitializerError（派生） | 10 | 11 |
| ClassNotFoundException（外部闭包） | 2 | 2 |
| **ok** | **263** | **282** |

残余 26 类全部落在 SA-6.15 清单 #10/#11（非本任务范围）：

- NPE 13：`Jade`、`ShearsToolHandler`、`ItemStorageProvider`、`StatusEffectsProvider`、`JadeFluidObject`、`BoxStyle`、`OptionsList`、
  `CycleOptionValue`、`EntityAccessorImpl$SyncData`、`WailaConfig$ConfigFormatting`、`WailaConfig$ConfigOverlay`、`RequestBlockPacket`、`ServerPingPacket`。
  首因全部为桩静态量返回 null：`StringRepresentable.fromEnum()`、`Component.literal()`、`ByteBufCodecs.list()/registry()/VECTOR3F`、
  `Items.SHEARS`、`BuiltInRegistries.FLUID`、`Style$Serializer.CODEC`、`CommonComponents.OPTION_ON`。
- EIIE 11：`ItemStorageProvider$ForBlock/$ForEntity`、`BoxStyle$GradientBorder/$SpriteBase`、`InputOptionValue`、`OptionValue`、`SliderOptionValue`、
  `WailaConfig`、`WailaConfig$ConfigGeneral`、`RequestEntityPacket`、`JadeCodecs`——均为上列 NPE 类的 `<clinit>` 派生。
- CNFE 2：`compat.JEICompat`（`mezz.jei.api.IModPlugin`）、`overlay.WailaTickHandler`（`com.mojang.text2speech.Narrator`）。

与 overlay L3（284）的差额 2 类 = `EntityAccessorImpl$SyncData`（需 `ByteBufCodecs.VECTOR3F` 非 null）与 `WailaConfig$ConfigFormatting`
（需 `Style$Serializer.CODEC` 非 null）——overlay 把这两项置为非 null（#10 部分），本轮按任务边界未动。

### 2. asm 模式：`ASM-RESULT classesWithErrors=2 totalErrors=2`

仅 `snownee.jade.Jade.loadComplete` → `snownee.jade.test.ExamplePlugin`（Jade 自身 dev-only 引用，真实游戏亦 CNFE）与
`compat.JEICompat.onKeyPressed` → `mezz.jei.api.ingredients.IIngredientType`（外部）。**可赋值性错误 0 处**，与 overlay L3 完全一致。

### 3. assign 模式（修后形态矩阵，rows→cols）

```
HitResult         [class  super=Object]        → HitResult ✓
BlockHitResult    [class  super=HitResult]     → HitResult ✓
FormattedText     [interface]
Component         [interface]                  → FormattedText ✓
MutableComponent  [class  super=Object]        → Component ✓ FormattedText ✓（保持 class）
AbstractWidget    [class  super=Object]
EditBox           [class  super=AbstractWidget] → AbstractWidget ✓
DefaultedRegistry [interface]
CustomPacketPayload$Type [class super=Record]  （record）
ByteBufCodecs     [interface]（编译 + ICCE 归零双重确认）
```

未 git、未启动游戏、未手写 ASM 修改 net/minecraft 类。

## REQUESTS

1. **#10 行为级 null 静态量（Jade 从 282 → 308 的唯一剩余本体缺口，24 类）**——归属 StubGenerator 常量策略 / 相关桩文件代理：
   `StringRepresentable.fromEnum()` 返回真 `EnumCodec`（`EnumCodec.fieldOf` 被 Jade 直接调用）、`Component.literal/translatable/empty()` 返回真
   `MutableComponent`（可直接 `MutableComponent.create(PlainTextContents)`）、`ByteBufCodecs.list()/registry()/VECTOR3F` 与 `StreamCodec.composite()`
   返回可用对象（overlay 实证：VECTOR3F 用 Proxy 即可通过 `EntityAccessorImpl$SyncData`）、`Style$Serializer.CODEC`、`CommonComponents.OPTION_ON/OFF`、
   `Items.SHEARS`、`BuiltInRegistries.FLUID`。
2. **#11 外部闭包**：JEI jar 同舱 stage（R6-11 deps 机制）；`text2speech` 库纳入 harness extras——消掉最后 2 个 CNFE。
3. **EntityHitResult 收尾后回收 HitResult 兼容项**：`EntityHitResult.java`（非本轮归属）三构造器均未 `super(Vec3)` 且未覆写 `getType()`，
   HitResult 为此保留 `protected HitResult()`（真实无）与非 abstract `getType()`。EntityHitResult 补 `super(location)` + `getType()→ENTITY` 后，
   可将二者回收为真实形态（删无参构造器、`getType` 改 abstract）。
4. `CustomPacketPayload.type()` 暂为 default：`DiscardedPayload`（非本轮归属）实现 `type()` 后可按真实抽象化。
5. `FormattedText$StyledContentConsumer`（非本轮归属）为空接口，无 `accept(String, Style)` → `Component.visit(StyledContentConsumer, Style)` 无法转发，
   只能返回 `Optional.empty()`；补 `accept` 后可接通带样式遍历路径。
6. 复验建议：重跑 dual_end 1.21.1 client/05（Jade 槽），预期 `[LINKAGE_VERIFY] CommonProxy.getBlockPickedResult … BlockHitResult not assignable to HitResult`
   首见错误消失，`verdict` 从 `CONSTRUCT_FAILED(CLASS_LOAD)` 推进；若仍停在 CLIENT_FAIL，首因应落在 REQUESTS #1 的 NPE 族。
7. INDEX.md：SA-7.1 行当前记录为"bootstrap 白名单门禁"（Round 7 另一任务），本轮 Jade 桩修复请在 INDEX 以 SA-8.1 行入账，勿覆盖 SA-7.1 既有记录。
