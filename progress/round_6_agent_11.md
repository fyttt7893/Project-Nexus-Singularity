# Round 6 · SA-6.11 — RegisterGuiLayersEvent / EntityRenderersEvent 桩补齐（SA-5.14 REQUESTS #1 P1）

- 日期：2027-01-02 · 子代理：SA-6.11（Round 6）
- 拥有文件：`src/net/neoforged/neoforge/client/event/RegisterGuiLayersEvent.java`（新建）、
  `src/net/neoforged/neoforge/client/event/EntityRenderersEvent.java`（新建，含嵌套
  RegisterLayerDefinitions / RegisterRenderers / AddLayers / CreateSkullModels）、
  `src/net/minecraftforge/client/event/EntityRenderersEvent.java`（新建，Forge 1.20.1 同构）
- 对象：Mekanism 1.21.1 `mekanism.client.ClientRegistration` 的静态订阅注册阻塞
  （SA-5.14 实测首个报缺类在 `RegisterGuiLayersEvent` / `EntityRenderersEvent$RegisterLayerDefinitions` 间交替）。

## STATUS

**DONE（两缺口消账 + 外层抽象基类 + 两代同构；编译 rc=0；冒烟 55/55 PASS；端到端 before/after 证据闭环）**

- baseline（当前 dist fat jar，09:18 构建）实测：`ClientRegistration` STATIC_SUBSCRIBE
  `CLASS_NOT_FOUND ... ClassNotFoundException: net.neoforged.neoforge.client.event.RegisterGuiLayersEvent`
  at `java.lang.Class.getDeclaredMethods0` → 订阅类整体跳过。
- after（仅叠加本代理 12 个 class）：同一行的报缺类变为 **`ModelEvent$RegisterGeometryLoaders`**（下一缺口，
  非本代理文件，REQUESTS #1）；本代理两类**不再出现于任何 CNFE**。
- 用 smoke-only 临时替身补上 #1 后（不在 src）：`ForgeKernel: @EventBusSubscriber mekanism.client.ClientRegistration
  -> GAME bus (+17 handlers)`，`staticSubscribers=6 → 23`（17 个 `@SubscribeEvent` 全部解析注册）。
  `clientSetupHandlers` 仍 0——根因是总线**路由**而非类缺失（REQUESTS #2）。

## ROOT-CAUSE / 事实核对（字节码，非推测）

- 语料引用面全量扫描（`data/component_pool` + `data/components` + `data/external` 全 jar，按常量池命中类再做 `javap -p -c`）：
  - NeoForge 1.21.1 `RegisterGuiLayersEvent`：`registerBelowAll(RL, LayeredDraw$Layer)`（Mekanism）、
    `registerAbove(RL, RL, LayeredDraw$Layer)`（Mekanism / FarmersDelight / AppleSkin / Create / Supplementaries）、
    `registerBelow(RL, RL, LayeredDraw$Layer)`（FarmersDelight / IE / AppleSkin / Supplementaries）。**无字段引用、无子类化**；
    真实 NeoForge **不存在 `registerGuiLayer` 方法**（任务描述的"registerGuiLayer 方法面"按真实 API 的
    registerAboveAll / registerAbove / registerBelow / registerBelowAll 四件套落地）。
  - NeoForge `EntityRenderersEvent$RegisterLayerDefinitions.registerLayerDefinition(ModelLayerLocation, Supplier)`
    （Mekanism / IE / AE2 / balm / Create）；`$RegisterRenderers.registerEntityRenderer / registerBlockEntityRenderer`；
    `$AddLayers.getContext / getEntityModels / getEntityTypes / getRenderer(EntityType):EntityRenderer /
    getSkin(PlayerSkin$Model):EntityRenderer / getSkins`（Mekanism / IE / moonlight）；`$CreateSkullModels.getEntityModelSet /
    registerSkullModel(SkullBlock$Type, SkullModelBase)`（Supplementaries）。
  - Forge 1.20.1：`$RegisterLayerDefinitions.registerLayerDefinition`（Mekanism 1.20.1 / IE / AE2 / balm / Create）、
    `$AddLayers.getRenderer(EntityType):LivingEntityRenderer / getSkin(String):LivingEntityRenderer / getSkins():Set<String> /
    getEntityModels()`（Mekanism / IE / Botania）。Forge 1.20.x **无 `RegisterGuiLayersEvent`**（HUD 图层走
    `RegisterGuiOverlaysEvent`，源树已有；语料零引用 Forge 侧 RegisterGuiLayersEvent），故 Forge 侧不新建该类。
- 仓库内无 NeoForge/Forge 真实 jar（1050 jar 扫描 `RegisterGuiLayersEvent.class` 零命中），真实形态以语料字节码
  描述符 + NeoForge 1.21.1 公开 API 记忆形态落地，所有对外描述符均经 javap 与 mod 字节码逐条核对（见 COMPILE）。
- 平铺伴生类（`EntityRenderersEvent$AddLayers.java` 等 6 份）与嵌套类**二进制名相同、无法共存**：javac 实测
  `error: classes: EntityRenderersEvent$RegisterRenderers and RegisterRenderers have the same binary name`（任一编译顺序），
  且无外层类时平铺形态可编译。任务明确要求外层文件"含嵌套 RegisterLayerDefinitions/RegisterRenderers/AddLayers"，
  故平铺件由嵌套类取代（6 份原文件备份于 `/home/z/sa6_11_scan/superseded/`）。

## CHANGES

### `src/net/neoforged/neoforge/client/event/RegisterGuiLayersEvent.java`（新建，208 行）

- `public class RegisterGuiLayersEvent extends net.neoforged.bus.api.Event implements IModBusEvent`（真实 NeoForge 形态）。
- 注册面：`registerAboveAll(RL, Layer)` / `registerAbove(RL other, RL id, Layer)` / `registerBelow(RL other, RL id, Layer)` /
  `registerBelowAll(RL, Layer)`，统一走私有 `add(...)`：BehaviorProbe 留痕 → null 校验（NPE）→ 重复 id / 自锚 /
  未知锚点 → `IllegalArgumentException` → 落表。
- 真实状态：`layers`（id → Layer，注册序）、`anchors`（id → `Anchor{other, below}`）、`vanillaLayers`（构造入参：
  `RegisterGuiLayersEvent()` 空宿主集 / `RegisterGuiLayersEvent(List<ResourceLocation>)`）。
- 读取面（内核 GuiLayerManager 消费语义）：`getLayers()`（只读视图）、`hasLayer`、`getVanillaLayers`、`isVanillaLayer`、
  `getAnchor`、`resolveLayerOrder()`——最终绘制序（低→高）= belowAll（注册序）→ 宿主图层（构造序，相对锚点按注册序插入：
  below 插锚点前、above 插锚点后，后注册者更贴近锚点）→ aboveAll（注册序）。

### `src/net/neoforged/neoforge/client/event/EntityRenderersEvent.java`（新建，307 行）

- `public abstract class EntityRenderersEvent extends Event implements IModBusEvent` + 4 个 `public static` 嵌套事件：
  - `RegisterLayerDefinitions`：持 `Map<ModelLayerLocation, Supplier<LayerDefinition>>` 活表；
    `getLayers()` 返回同一张表（内核可传入既有表共享）；`registerLayerDefinition(loc, supplier)` 直接 put（重复以最后为准）。
  - `RegisterRenderers`：`getBlockEntityRenderers()` / `getEntityRenderers()` 两张活表；`registerBlockEntityRenderer` /
    `registerEntityRenderer` 直接落表（描述符与真实泛型形态擦除后一致）。
  - `AddLayers`：`getContext` / `getEntityModels`（经 context.getModelSet()）/ `getEntityTypes` / `getRenderer(EntityType)` /
    `getSkins` / `getSkin(PlayerSkin$Model)` 读取内核提供的渲染器表；`registerSkin` / `registerRenderer` 以真实
    `EntityRendererProvider#create(Context)` 形态实例化（按名 "create"+单参反射，不依赖同一 Class 对象）后落表，
    工厂级注册事实另存 `getRendererProviders()` / `getSkinProviders()`——宿主工厂不可调用时**不伪造渲染器**，留痕说明。
  - `CreateSkullModels`：`getEntityModelSet` / `getSkullModels`（活表）/ `registerSkullModel`。
- 每个嵌套类均有「内核投递用无参构造」+「真实 FML 形态（携带内核表）构造」。

### `src/net/minecraftforge/client/event/EntityRenderersEvent.java`（新建，295 行）

- 同构（`extends net.minecraftforge.eventbus.api.Event implements net.minecraftforge.fml.event.IModBusEvent`）；
  差异按 Forge 1.20.1 字节码：`AddLayers` 皮肤键为 `String`，`getRenderer/getSkin` 返回 `LivingEntityRenderer`，
  `registerSkin/registerRenderer` 要求工厂产物为 `LivingEntityRenderer`（否则 `IllegalArgumentException`）。

### 移除（被嵌套类取代，二进制名相同）

- `src/net/neoforged/neoforge/client/event/EntityRenderersEvent${AddLayers,RegisterRenderers,CreateSkullModels}.java`
- `src/net/minecraftforge/client/event/EntityRenderersEvent${AddLayers,RegisterRenderers,CreateSkullModels}.java`
- 原 6 份的全部方法签名（NeoForge 9 个 + Forge 7 个）均保留在新嵌套类中（javap 逐条核对，见 COMPILE）；原平铺类无继承链、方法体仅留痕返 null。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa6_11_classes && mkdir -p /tmp/sa6_11_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa6_11_classes src/net/neoforged/neoforge/client/event/RegisterGuiLayersEvent.java \
  src/net/neoforged/neoforge/client/event/EntityRenderersEvent.java \
  src/net/minecraftforge/client/event/EntityRenderersEvent.java
# javac rc=0（零错误零告警）。中途一次因并行代理在改 src/nexus/translate/TranslationEngine.java（隐式编译链 3~1 处瞬态错误），
# 该窗口期改用 -cp "lib/*:dist/nexus-loader-fat.jar" 取内核依赖（rc=0）；对端稳定后按任务原命令复跑 rc=0。
```

- 产物 12 class：`RegisterGuiLayersEvent{,$Anchor}`、两代 `EntityRenderersEvent{,$RegisterLayerDefinitions,$RegisterRenderers,
  $AddLayers,$CreateSkullModels}`。
- 描述符核对（javap 产物 vs Mekanism 字节码）：`registerBelowAll(RL,LayeredDraw$Layer)V`、`registerAbove(RL,RL,Layer)V`、
  `registerBelow(RL,RL,Layer)V`、`registerLayerDefinition(ModelLayerLocation,Supplier)V`、
  `registerEntityRenderer(EntityType,EntityRendererProvider)V`、`registerBlockEntityRenderer(BlockEntityType,BlockEntityRendererProvider)V`、
  `getSkin(PlayerSkin$Model):EntityRenderer`（NeoForge）/ `getSkin(String):LivingEntityRenderer`（Forge）——全部一致。
- 两包整体编译（`src/net/neoforged/neoforge/client/event/**` + `src/net/minecraftforge/client/event/**`，177 文件，
  `-cp "lib/*:dist/nexus-loader-fat.jar"`）rc=0：包内无其它源引用被移除的平铺类（rg 零命中）。
- 门禁：`python3 tools/ast_analyzer.py <3 文件>` → `{'EMPTY_BODY':0,'LITERAL_BODY':0,'UOE':0,'NOT_IMPL':0,'MARKER':0,'EMPTY_CTOR':0}`；
  `python3 tools/ast_analyzer.py src --asm-injection-gate` → `[ASM-INJECTION] PASS`。零 ASM、零 net/minecraft 触碰。

## SMOKE

### ① 单元 + 真实字节码链接（`/home/z/sa6_11_smoke/Sa611Smoke.java`，classpath = overlay → fat jar → lib/*）

```
java -cp "/tmp/sa6_11_classes:dist/nexus-loader-fat.jar:dist/lib/*" Sa611Smoke \
  data/component_pool/Mekanism-1.21.1-10.7.20.86.jar data/component_pool/Mekanism-1.20.1-10.4.16.80.jar
```

- 无替身（真实 src 状态）：`SA-6.11 SMOKE RESULT pass=52 fail=1`，唯一 FAIL =
  `Mekanism 1.21.1 ClientRegistration linkage: NoClassDefFoundError: net.neoforged.neoforge.client/event/ModelEvent$RegisterGeometryLoaders`
  （下一缺口；Forge 1.20.1 同报 `net.minecraftforge.client.event.ModelEvent$RegisterGeometryLoaders`）。
  该 FAIL 之前的 52 项全部 PASS，含：11 个类 `Class.forName` + 继承/接口形态（extends Event、IModBusEvent、abstract 基类、
  嵌套 public static）；`RegisterGuiLayersEvent` 5 次注册留痕、重复/自锚/未知锚点 IAE、null 锚点 NPE、只读视图、
  `resolveLayerOrder == [mekanism:radiation_overlay, minecraft:hotbar, mod:energy2, mod:energy, mod:below_crosshair,
  minecraft:crosshair, minecraft:boss_event_progress, mod:top]`；`RegisterLayerDefinitions` 活表/重复后者覆盖/内核表共享（identity）；
  `RegisterRenderers` 两表 identity；`AddLayers` 读取 identity + `create(Context)` 工厂实例化落表 + 无 create 的桥接工厂
  "工厂保留、渲染器不伪造"；`CreateSkullModels` 落表 + null NPE；Forge 侧 `registerSkin("slim")`/`registerRenderer` →
  `LivingEntityRenderer`、`getSkins()==[slim]`。
- 叠加 smoke-only 替身（仅补 REQUESTS #1 的 `ModelEvent$RegisterGeometryLoaders` 两代 + `VanillaGuiLayers` 3 个静态 id；
  替身源在 `/home/z/sa6_11_smoke/standin/`，**不在 src**）：`SA-6.11 SMOKE RESULT pass=55 fail=0`，`BehaviorProbe.recordedCount=82`。
  关键行（逐字）：
  - `PASS Mekanism 1.21.1 ClientRegistration class loaded + <clinit> ran`
  - `PASS ClientRegistration.getDeclaredMethods() resolved all signatures (methods=46)`
  - `PASS subscriber methods bind to SA-6.11 classes: registerOverlays(RegisterGuiLayersEvent)=true registerRenderers(EntityRenderersEvent$RegisterRenderers)=true registerLayer(EntityRenderersEvent$RegisterLayerDefinitions)=true`
  - `PASS Mekanism 1.20.1 ClientRegistration resolved + 2 subscriber methods bound to Forge EntityRenderersEvent nested classes (methods=45)`
- 真实 Mekanism 方法体**调用**本桩的三条路径（registerOverlays / registerLayer / registerRenderers）在替身环境下仍不可达，
  原因均在 Mekanism 类内部链的其它桩缺口（非本代理文件，REQUESTS #3）：`MekanismStatusOverlay.<clinit>` VerifyError
  （`Component` 未实现 `FormattedText`）、`ModelJetpack.<clinit>` NSME `ModelLayerLocation.<init>(RL, String)`、
  `MekanismDeferredRegister.register` CCE（`DeferredHolder` → `MekanismDeferredHolder`）。

### ② 端到端（真实 ClientHarness，`-Dnexus.side=client`，fat jar + lib/* + client-1.21.1.jar）

| 项 | baseline（dist 09:18） | after（+/tmp/sa6_11_classes） | after+替身 #1 |
|---|---|---|---|
| `[FORGE] mod=mekanism stage=STATIC_SUBSCRIBE class=mekanism.client.ClientRegistration` | `CLASS_NOT_FOUND ... RegisterGuiLayersEvent` @ getDeclaredMethods0 | `CLASS_NOT_FOUND ... ModelEvent$RegisterGeometryLoaders` @ getDeclaredMethods0 | 无告警；`ForgeKernel: @EventBusSubscriber mekanism.client.ClientRegistration -> GAME bus (+17 handlers, eco=neoforge)` |
| `staticSubscribers` | 6 | 6 | **23** |
| `clientSetupHandlers` | 0 | 0 | 0（路由问题，REQUESTS #2） |
| verdict | NEXUS_LOADED / rc=0 | 同 | 同 |

其余 `[FORGE]` 证据行（MekanismRenderer `Util.makeDescriptionId` NSME、SoundHandler `ResourceKey.createRegistryKey` NSME、
MeltdownLevelData `LevelTickEvent$Post` CNFE）三侧逐字一致，无回归。输出：`/home/z/sa6_11_smoke/run/{baseline,after,after_standin}.out`。

## REQUESTS

1. **[P1] 下一缺口 `ModelEvent$RegisterGeometryLoaders`（两代）**：`net.neoforged.neoforge.client.event.ModelEvent$RegisterGeometryLoaders`
   与 `net.minecraftforge.client.event.ModelEvent$RegisterGeometryLoaders` 均不在 src（src 内 ModelEvent 只有
   `$BakingCompleted / $ModifyBakingResult / $RegisterAdditional` 平铺件）。语料引用：Mekanism 1.21.1 / 1.20.1、IE 1.20.1、
   Botania 1.20.1、AE2 1.20.1（5 类）。真实形态 `extends ModelEvent`，`register(ResourceLocation, UnbakedGeometryLoader)`
   （`net.minecraft.client.resources.model.UnbakedGeometryLoader` 亦缺）。补齐后 `ClientRegistration` 即可完成静态订阅（+17 handlers 实证）。
2. **[P1] 静态订阅总线路由（`ForgeKernel.registerStaticSubscriber/usesModBus`，非本代理文件）**：
   `@EventBusSubscriber` 省略 `bus` 时内核整类路由到 GAME 总线。实证：Mekanism 1.21.1 `ClientRegistration`
   `@EventBusSubscriber(modid="mekanism", value={Dist.CLIENT})`（javap，无 bus），其 17 个处理器**全部**是 Mod 总线事件
   （`FMLClientSetupEvent` / `RegisterGuiLayersEvent` / `EntityRenderersEvent.*` / `RegisterKeyMappingsEvent` …）→ 路由到 GAME 后
   `CLIENT_SETUP` 投递 `FMLClientSetupEvent` 到 MOD 总线 0 handler，`clientSetupHandlers` 恒 0。Create 1.21.1 `ClientEvents`
   同样省略 bus 却混订 Mod 总线（`RegisterGuiLayersEvent`、`FMLLoadCompleteEvent`）与 GAME 总线（`ClientTickEvent`、`ViewportEvent`）
   事件，说明真实 NeoForge 1.21.1 对该形态按**事件类型**路由（`IModBusEvent` 子类型 → Mod 总线）。建议
   `registerStatic` 改为逐处理器路由：参数类型 `IModBusEvent.isAssignableFrom` → MOD 总线，否则 GAME 总线（显式 `bus=MOD` 仍整类走 MOD）。
3. **[P2] Mekanism 客户端处理器调用链的其它桩缺口（真实字节码调用本桩前即失败，非本代理文件）**：
   `net.minecraft.network.chat.Component` 缺 `implements FormattedText`（`MekanismStatusOverlay.<clinit>` VerifyError）；
   `ModelLayerLocation` 缺 `(ResourceLocation, String)` 构造器（`ModelJetpack.<clinit>` NSME，阻塞 `registerLayer`）；
   `DeferredRegister.register` 返回裸 `DeferredHolder` 而非 mod 的子类（`MekanismDeferredRegister.register` CCE，阻塞 `registerRenderers`）；
   `net.neoforged.neoforge.client.gui.VanillaGuiLayers` 缺失（Mekanism `registerOverlays` getstatic `ARMOR_LEVEL / SELECTED_ITEM_NAME /
   SUBTITLE_OVERLAY`，仅在实际投递 `RegisterGuiLayersEvent` 时触发）。
4. **[P3] 内核尚未投递本批 Mod 总线客户端事件**：`src/nexus` 内无 `RegisterGuiLayersEvent` / `EntityRenderersEvent.*` 的 post
   （只有 `Register`/`FMLCommonSetupEvent`/`FMLClientSetupEvent`/`FMLLoadCompleteEvent`）。三类事件均已提供无参构造（空注册表）
   与携带内核表的构造，可直接 `post`。投递 `RegisterGuiLayersEvent` 时建议以宿主 HUD 图层序构造
   （`RegisterGuiLayersEvent(List<ResourceLocation>)`），`resolveLayerOrder()` 可直接作为 GuiLayerManager 的排序结果。
5. **[集成] dist/ 未重建**：本批仅在源树 + `/tmp/sa6_11_classes` overlay。集成 `scripts/build.sh` 时请注意 6 份平铺件已移除
   （否则 javac 报 "same binary name"，整包编译失败）；StubGenerator 再生成时 `existsInSrc` 按外层实际内容判定应能识别嵌套类，
   请勿再按 `$` 名恢复生成平铺件。
6. **[说明·路径/形态更正]** 任务描述的 `registerGuiLayer` 方法在真实 NeoForge 不存在；按真实 API 四件套 + 语料引用面落地。
   Forge 侧无 `RegisterGuiLayersEvent`（1.20.x 为 `RegisterGuiOverlaysEvent`，已存在），未新建。
