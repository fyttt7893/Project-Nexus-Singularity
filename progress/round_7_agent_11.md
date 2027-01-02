# Round 7 · SA-7.11 — Mekanism 客户端链成员缺口（SA-6.11 REQUESTS #3）

- 日期：2027-01-02 · 子代理：SA-7.11（Round 7）
- 拥有文件：`src/net/minecraft/client/model/geom/ModelLayerLocation.java`（补齐）、
  `src/net/neoforged/neoforge/client/gui/VanillaGuiLayers.java`（新建）、
  `src/net/neoforged/neoforge/registries/DeferredRegister.java`（register 返回面根修）
- 对象：Mekanism 1.21.1 `mekanism.client.ClientRegistration` 的 `registerLayer` / `registerOverlays` / `registerRenderers`
  三条处理器体在真实字节码调用 SA-6.11 事件桩之前即失败的三个成员缺口。
- 跳过（按任务）：`Component implements FormattedText`（SA-7.1 在修）。

## STATUS

**DONE（三缺口全部消账；编译 rc=0；冒烟 32 PASS / 0 FAIL / 3 下一缺口；真实 Mekanism 字节码 before/after 闭环）**

| 缺口 | before（dist 10:21 fat jar） | after（叠加 /tmp/sa7_11_classes） |
|---|---|---|
| `ModelLayerLocation.<init>(ResourceLocation,String)` | `ModelJetpack.<clinit>(ModelJetpack.java:26)` **NSME** | 构造器命中（BehaviorProbe `ModelLayerLocation.<init>` 由 Mekanism 记录 1 次）；下一缺口 `CubeListBuilder.create()` NSME（行 27） |
| `VanillaGuiLayers.{ARMOR_LEVEL,SELECTED_ITEM_NAME,SUBTITLE_OVERLAY}` | `registerOverlays` **CNFE/NSFE** | 三个 getstatic 全部解析；`registerAbove(minecraft:armor_level, mekanism:energy_level)` 已落表；下一缺口 `MekanismStatusOverlay.render` VerifyError（Component→FormattedText，SA-7.1） |
| `DeferredRegister.register` 裸 `DeferredHolder` → Mekanism `checkcast MekanismDeferredHolder` | **CCE** `class DeferredHolder cannot be cast to class MekanismDeferredHolder`（`MekanismDeferredRegister.register`） | 真实 CCE 点通过：`super.register(...)` 产物 `instanceof MekanismDeferredHolder`；`registerRenderers` 链下一缺口为 `Registries.ENTITY_TYPE == null`（NPE in `MekanismDeferredRegister.createHolder`） |

## ROOT-CAUSE / 事实核对（字节码，非推测）

### ModelLayerLocation（真实签名两路实证）
- 官方 1.21.1 client mappings（`data/mappings/1.21.1_client_mappings.txt:21575`）：`net.minecraft.client.model.geom.ModelLayerLocation -> fyi`，
  成员：`ResourceLocation model` / `String layer` / `9:12 <init>(ResourceLocation,String)` / `15:15 ResourceLocation getModel()` /
  `19:19 String getLayer()` / `24:30 equals` / `35:37 hashCode` / `42:42 toString`。1.20.1 client mappings 同形（`fec`）。
- 真实混淆类 `javap -p -cp real_client/1.21.1/client-1.21.1.jar fyi`：`public final class fyi { private final akr a; private final String b;
  public fyi(akr, String); public akr a(); public String b(); equals/hashCode/toString }` —— **final、无接口、无静态工厂**
  （无 1.21.2+ 的 `id()/layer()/create()`，不得按新形态伪造）。
- 语料引用面（340 jar 常量池 Memberref 全扫，`/home/z/sa7_11_work/scan_cp.py`）：`<init>(ResourceLocation,String)` ←
  Botania 1.20.1 / IE 1.20.1+1.21.1 / Mekanism 1.20.1+1.21.1 / Quark / BiomesOPlenty 1.21.1；Mojang 映射侧无其它成员直接引用
  （equals/hashCode/toString 走 Object 槽）。Fabric yarn 侧 `layer()/model()` 为 `Identifier` 形态，与 NeoForge 域无关。

### VanillaGuiLayers（NeoForge 1.21.1 独有；Forge 1.20.1 无此类，HUD 走 `VanillaGuiOverlay`，源树已有）
- 仓库/全盘无 NeoForge 真实 jar（340 jar + `*neoforge*.jar`/`fmlcore*`/`javafmllanguage*` 搜索零命中），无法 javap 真类；
  字段面以**语料 Fieldref 为实证**（340 jar，17 个）：AIR_LEVEL(Pixelmon/Create) ARMOR_LEVEL(Mekanism/Quark) BOSS_OVERLAY(balm)
  CAMERA_OVERLAYS(Supplementaries) CHAT(Quark/balm) CROSSHAIR(IE/Mekanism/Quark) DEBUG_OVERLAY(IE/Quark/balm/JourneyMap)
  EFFECTS(Pixelmon/Quark/JourneyMap) EXPERIENCE_BAR(Quark/Create/Supplementaries) EXPERIENCE_LEVEL(Supplementaries)
  FOOD_LEVEL(FarmersDelight/AppleSkin) HOTBAR(Pixelmon/Quark/Create/Supplementaries) PLAYER_HEALTH(FarmersDelight/AppleSkin/balm)
  SCOREBOARD_SIDEBAR(JourneyMap) SELECTED_ITEM_NAME(Mekanism) SUBTITLE_OVERLAY(IE/Mekanism) TAB_LIST(balm)。
- 其余 9 个（VIGNETTE SPYGLASS FROSTBITE MOUNT_HEALTH OVERLAY_MESSAGE TITLE_TEXT SLEEP_FADE PUMPKIN SPECTATOR_GUI）为
  1.21.1 `Gui.render` 宿主图层的知识面补全，文件头已标注"未经语料实证"；多余常量对 mod 字节码无副作用。
- id 命名空间取 `minecraft`（宿主图层 id；SA-6.11 的 RegisterGuiLayersEvent 宿主集亦以 `minecraft:*` 锚点语义测试）。

### DeferredRegister.register 返回类型核对（任务 #3）
- 真实擦除签名 = `register:(Ljava/lang/String;Ljava/util/function/Supplier;)Lnet/neoforged/neoforge/registries/DeferredHolder;`
  （340 jar 常量池：Mekanism/balm/IE/AE2/cc-tweaked/FarmersDelight…），`register(String,Function)` 同；**本桩签名一致**。
- CCE 来源不是签名而是**返回对象的运行时类型**。Mekanism 1.21.1 `mekanism.common.registration.MekanismDeferredRegister`（javap -p -c）：
  - `<I extends T> MekanismDeferredHolder<T, I> register(String, Supplier<? extends I>)` = `aload_0/aload_1/aload_2;
    invokespecial DeferredRegister.register:(String;Supplier)DeferredHolder; checkcast MekanismDeferredHolder; areturn`；
  - 另有**编译器桥** `protected DeferredHolder createHolder(ResourceKey, ResourceLocation)` → `invokevirtual
    createHolder(...)MekanismDeferredHolder`，真身 = `holderCreator.apply(ResourceKey.create(registryKey, id))`；
    `MekanismDeferredHolder<R, T extends R> extends DeferredHolder<R, T>`，构造走 `super.<init>(ResourceKey)`。
  - 桥方法存在 ⇒ 真实 NeoForge 1.21.1 `DeferredRegister` 声明了 `protected DeferredHolder createHolder(ResourceKey, ResourceLocation)`，
    且真实 `register` 经该**虚工厂**取 holder——mod 的 Supplier 返回的是*值*（`EntityTypeDeferredRegister.registerBuilder`：
    `register(name, () -> builder.get().build(name))`），holder 只能来自 `createHolder`。原桩恒返回裸 `DeferredHolder`，故 checkcast 必 CCE。
- 顺带核对 Forge 1.20.1 侧 `net.minecraftforge.registries.DeferredRegister.register(String,Supplier)` 返回 `RegistryObject`——与语料
  1.20.1 引用面（`register:(String;Supplier)RegistryObject` ← FarmersDelight/IE/Mekanism 1.20.1/balm-forge/AE2-forge）一致，未改。

## CHANGES

### `src/net/minecraft/client/model/geom/ModelLayerLocation.java`（空壳 → 真实签名，72 行）
- `public final class ModelLayerLocation`；`private final ResourceLocation model; private final String layer;`
- `public ModelLayerLocation(ResourceLocation, String)`；`getModel()`；`getLayer()`；
- `equals`（model 与 layer 均相等）/ `hashCode`（`31 * model.hashCode() + layer.hashCode()`）/ `toString`（`model + "#" + layer`）——逐字按 mappings 行号形态。
- 构造器/getModel/getLayer 留 BehaviorProbe 痕；equals/hashCode/toString 不留痕（纯度/性能）。

### `src/net/neoforged/neoforge/client/gui/VanillaGuiLayers.java`（新建，87 行）
- `public final class VanillaGuiLayers`，私有构造，26 个 `public static final ResourceLocation`：
  17 语料实证 + 9 知识面补全（分组注释，逐个标注引用 jar）。
- `private static ResourceLocation id(String)` = `ResourceLocation.fromNamespaceAndPath("minecraft", name)`（仅调真实 1.21.1 成员）。

### `src/net/neoforged/neoforge/registries/DeferredRegister.java`（register 返回面根修）
- 新增 `protected DeferredHolder createHolder(ResourceKey registryKey, ResourceLocation id)`（真实钩子；默认 =
  `DeferredHolder.create(registryKey, id)`；擦除描述符与 Mekanism 桥方法逐字一致，mod 子类覆盖经 JVM 虚分派自动命中）。
- `register(String, Supplier)` / `register(String, Function)` 改经私有 `newHolder(name, sup)`：
  - 默认工厂产物（裸 `DeferredHolder.class`）→ 替换为原 R9-6 登记形态 `DeferredHolder(registryKey, namespace, name, sup)`
    （**默认路径行为不变**：get() 取值 / getId() = modid:name / entries 含 holder）；
  - mod 子类工厂产物 → **原样登记并返回**（Mekanism checkcast 命中），留痕 `mod-holder <class>`。
- 新增私有 `entryId(String)`（真实 keyFunction 语义 `modid:name`；命名空间未知时沿用 DeferredHolder 的 `minecraft` 默认）。
- `createHolder` 真实可见性为 protected（Mekanism 覆写为 protected，跨包 ⇒ 超类只能 protected）。
- 未触碰 `DeferredHolder.java`（非本代理文件）。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa7_11_classes && mkdir -p /tmp/sa7_11_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*:dist/nexus-loader-fat.jar" \
  -d /tmp/sa7_11_classes src/net/minecraft/client/model/geom/ModelLayerLocation.java \
  src/net/neoforged/neoforge/client/gui/VanillaGuiLayers.java \
  src/net/neoforged/neoforge/registries/DeferredRegister.java        # rc=0（3 class；仅 unchecked Note）
# 等价 -sourcepath src 形态（隐式编译 33 个依赖桩）rc=0
```
- 产物描述符核对（javap 产物）：`public final class ModelLayerLocation { (ResourceLocation,String); ResourceLocation getModel();
  String getLayer(); equals; hashCode; toString }`；`DeferredRegister`: `protected DeferredHolder createHolder(ResourceKey,ResourceLocation)`、
  `public DeferredHolder register(String,Function)`、`public DeferredHolder register(String,Supplier)`；`VanillaGuiLayers` 26 个
  `public static final ResourceLocation` + 私有构造。
- 门禁：`python3 tools/ast_analyzer.py src/net/minecraft/client/model/geom` → 全 0；`.../neoforge/client/gui` → 全 0；
  `.../neoforge/registries` → 全 0；`python3 tools/ast_analyzer.py src --asm-injection-gate` → `[ASM-INJECTION] PASS`。
  零 ASM、零 git、零游戏启动；`src` 内无其它 `extends ModelLayerLocation` / `new ModelLayerLocation` 引用（rg 零命中）。
- 内核依赖核对：`src/nexus/translate/nsme/NsmeBridgeConsumption.java` 的 `registerComponentType → 父类桩 register(String,Supplier) →
  holder.get()` 影子委托走默认路径（裸 DeferredHolder 携 Supplier），行为不变。

## SMOKE

### ① 单元 + 真实 Mekanism 1.21.1 字节码（`/home/z/sa7_11_work/Sa711Smoke.java`，classpath = `/tmp/sa7_11_classes` →
`/tmp/sa7_11_standin`（仅 SA-6.11 的 `ModelEvent$RegisterGeometryLoaders` 两代替身）→ `dist/nexus-loader-fat.jar` → `dist/lib/*` → Mekanism jar）

```
java -cp "/tmp/sa7_11_classes:/tmp/sa7_11_standin:dist/nexus-loader-fat.jar:dist/lib/*:data/component_pool/Mekanism-1.21.1-10.7.20.86.jar:/home/z/sa7_11_work/smoke_classes" Sa711Smoke
# after : SA-7.11 SMOKE RESULT pass=32 fail=0 known_gap(next, not this agent)=3   BehaviorProbe.recordedCount=68
# baseline（去掉 /tmp/sa7_11_classes）: pass=4 fail=8 known_gap=1
```
- A `ModelLayerLocation`（6 PASS）：Class.forName → final/无接口；`getConstructor(ResourceLocation,String)` 反射构造 →
  `getModel()/getLayer()` 同一性；`toString == mekanism:jetpack#main`；equals/hashCode 契约；仅 1 个公共构造器。
  baseline：`NoSuchMethodException ModelLayerLocation.<init>(ResourceLocation,String)`。
- B `VanillaGuiLayers`（6 PASS）：final + 私有构造；17 语料字段 `public static final ResourceLocation` 且 `== minecraft:<snake>`；
  9 补全字段存在；总 26 无杂项；Mekanism 三个 getstatic 解析；26 个 id 互异。baseline：`ClassNotFoundException`。
- C `DeferredRegister` 默认路径（9 PASS）：`createHolder(ResourceKey,ResourceLocation)` protected、返回类 == DeferredHolder；
  `register` 两形态擦除返回 DeferredHolder（真实描述符）；裸 holder / Supplier 取值 / `modid:x` / entries / Function 形态 / `create(ResourceLocation,String)` 命名空间。
  baseline：`NoSuchMethodException createHolder`。
- D 模拟 mod 子类工厂（4 PASS）：覆盖 `createHolder` 返回 `MyHolder extends DeferredHolder` → `register` 产物 == MyHolder（checkcast 无 CCE），
  `createHolder` 恰调用 1 次且参数 `(registryKey, modid:robit)`，entries 含之。baseline：**`ClassCastException DeferredHolder → MyHolder`**（复现 CCE）。
- E **真实 CCE 点**（6 PASS）：加载真实 `mekanism.common.registration.MekanismDeferredRegister`（super == 本桩）；
  以 `MekanismDeferredRegister(ResourceKey, String)` 真实构造（`Registries.ENTITY_TYPE` 桩为 null，见 REQUESTS #1，故不走
  `EntityTypeDeferredRegister("mekanism")`）；反射调用其 `register(String, Supplier)`（返回 `MekanismDeferredHolder`）→
  **`PASS REAL CCE SITE PASSED: super.register(...) product instanceof MekanismDeferredHolder`**，holder id `mekanism:robit`。
  baseline 同点：`ClassCastException: DeferredHolder cannot be cast to class MekanismDeferredHolder`。
- F `mekanism.client.ClientRegistration` 真实处理器体（`Class.forName` + `getDeclaredMethods` 46 个方法全部解析 PASS）：
  - `registerLayer(RegisterLayerDefinitions)`：原 NSME（ModelLayerLocation 构造器）**消失** → 下一缺口
    `NoSuchMethodError CubeListBuilder.create()` @ `ModelJetpack.<clinit>(ModelJetpack.java:27)`（REQUESTS #2）。
  - `registerOverlays(RegisterGuiLayersEvent)`：以 26 个 VanillaGuiLayers 常量构造宿主集（内核形态，SA-6.11 REQUESTS #4）→
    **`PASS getstatic VanillaGuiLayers.ARMOR_LEVEL resolved + registerAbove(minecraft:armor_level) landed`**
    （layers = {mekanism:radiation_overlay, mekanism:energy_level}）→ 下一缺口 `VerifyError: Component is not assignable to FormattedText`
    @ `MekanismStatusOverlay.render`（SA-7.1 在修，REQUESTS #3）。baseline：`ClassNotFoundException VanillaGuiLayers`。
  - `registerRenderers(RegisterRenderers)`：原 `MekanismDeferredRegister.register` **CCE 消失** → `MekanismEntityTypes.<clinit>` 内
    `MekanismDeferredRegister.createHolder` NPE（`Registries.ENTITY_TYPE == null` → `ResourceKey.create(null, id)`，REQUESTS #1）。
    baseline 同点：CCE。

### ② 端到端（真实 ClientHarness，`-Dnexus.side=client`，fat jar + lib/* + client-1.21.1.jar + libraries/*，输出 `/home/z/sa7_11_work/run/{baseline,after}.out`）
- 两侧逐字一致：`@EventBusSubscriber mekanism.client.ClientRegistration -> GAME bus (+17 handlers, eco=neoforge)`、
  `staticSubscribers=23 clientSetupHandlers=0 verdict=OK`、`CLIENT-HARNESS verdict=NEXUS_LOADED`（rc=0）。无回归。
- 说明：内核当前不投递 Mod 总线客户端事件（`LOAD_REGISTRIES handlersExecuted=0`，SA-6.11 REQUESTS #2/#4），端到端无法触达三条处理器体；
  本批进展以 ① 的真实字节码反射调用为准。

## REQUESTS

1. **[P1] `net.minecraft.core.registries.Registries.*` 的 `ResourceKey` 常量均为 null 桩**（`Registries.java:30 public static ResourceKey ENTITY_TYPE = null;`，
   非本代理文件）：Mekanism `new EntityTypeDeferredRegister("mekanism")` → `super(Registries.ENTITY_TYPE, modid)` → `createHolder` →
   `ResourceKey.create(null, id)` NPE，现已成为 `registerRenderers` / `MekanismEntityTypes.<clinit>` 的下一缺口。
   真实语义 `ResourceKey.createRegistryKey(ResourceLocation.withDefaultNamespace("entity_type"))`；`ResourceKey.createRegistryKey` 同为桩域缺口
   （Mekanism SoundHandler `MekanismAPI.registryKey` NSME 同根，端到端日志可见）。
2. **[P2] `net.minecraft.client.model.geom.builders.CubeListBuilder.create()` NSME**（`ModelJetpack.<clinit>` 行 27）——`registerLayer` 链在
   ModelLayerLocation 之后的首个缺口（1.21.1 真实静态工厂 `CubeListBuilder.create()` → `new CubeListBuilder()`）。
3. **[P1·SA-7.1 在修] `Component implements FormattedText`**（`MekanismStatusOverlay.render(LayeredDraw$Layer)` VerifyError）——
   `registerOverlays` 在 `energy_level` 已落表后的阻塞点；SA-7.1 合入后请以 ①F 的 `RegisterGuiLayersEvent(List)` 宿主集形态复测。
4. **[P3·DeferredHolder 域] mod 子类工厂产物无取值绑定面**：经 `createHolder` 产生的 `MekanismDeferredHolder` 由 mod 构造，
   本桩 `DeferredHolder.get()` 因无 Supplier 返回 null（真实 NeoForge 在 RegisterEvent 时绑定值）。建议 DeferredHolder 负责人补
   包私有/protected 的 Supplier 绑定（如 `bind(Supplier)`，真实 `accept(RegisterEvent$RegisterHelper)` 语义），DeferredRegister.register 可随即接入。
5. **[集成] dist/ 未重建**：本批仅在源树 + `/tmp/sa7_11_classes`。集成时注意：① `VanillaGuiLayers` 现为源树正身，SA-6.11 的 smoke-only
   替身（`/home/z/sa6_11_smoke/standin_classes/.../VanillaGuiLayers.class`）勿再进入 classpath；② StubGenerator 再生成时
   `ModelLayerLocation` 按 `existsInSrc` 应保留现内容（原为 ctors=0 空壳，勿回退）；③ `DeferredRegister` 新增的 `createHolder` 需随 fat jar 发布，
   否则 mod 子类（MekanismDeferredRegister 等）的桥方法无超类目标（不影响加载，但 CCE 回归）。
6. **[说明·字段面来源]** 机器上无 NeoForge 真实 jar，`VanillaGuiLayers` 17 个字段以 340 jar 语料 Fieldref 实证、9 个为知识面补全（文件头已标注）；
   若后续拿到真实 NeoForge 1.21.1 jar（`neoforge-21.1.x-client.jar`）请 javap 核对补全集并修正命名（如 `MOUNT_HEALTH`）。
7. **[P3·扫描顺带] `DeferredRegister$Items` / `DeferredRegister$Blocks` 嵌套类缺失**（ironchest 1.21.1 / AE2 1.21.1 引用
   `DeferredRegister$Blocks.DR` / `$Items.DR`），源树仅有 `$DataComponents`；非本批范围。
