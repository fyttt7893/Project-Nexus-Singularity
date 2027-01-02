# Round 8 · SA-8.3 — Mekanism init 执行链四个桩缺口（SA-7.3 REQUEST #1）

- 日期：2027-01-02 · 子代理：SA-8.3（Round 8）
- 拥有文件（仅改这些）：`src/net/minecraft/util/RandomSource.java`、`src/net/minecraft/client/model/PlayerModel.java`、
  `src/net/minecraft/client/model/HumanoidModel.java`（任务写的 `client/player/PlayerModel.java` 为笔误，真实类在 `client/model`）、
  `src/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java`（新建）、
  `src/net/neoforged/neoforge/client/event/RenderLivingEvent.java`（新建）。
  Forge 侧 `src/net/minecraftforge/client/event/RenderLivingEvent.java`：**未动**——平铺 `RenderLivingEvent$Pre/$Post/$Specials$Pre`
  与 `ClientPlayerNetworkEvent$LoggingOut` 均已存在（"若缺"条件不成立；细节见 REQUESTS #7）。
- 禁区遵守：零 git 操作、零 ASM、未启动游戏；桩源码改动全部在文件清单内。冒烟工程在舱外 `/home/z/sa8_3_smoke/`。

## STATUS

**四缺口 DONE（编译 rc=0；冒烟 `init` 执行链逐一越过全部四处：ICCE→CNFE×2→VerifyError 均消失）；
冒烟指标 `clientSetupHandlers>=1` **未达成（=0）**——`init` 仍在方法体内抛异常，但阻塞点已从"桩形态缺口"推进到
"桩行为级 null 返回链"（NeoForge `RegistryBuilder` 流式方法返回 null → `MekanismAPI.<clinit>` NPE），不在本代理文件（REQUESTS #2）。
另有一个**由本任务必然引发的 P0 构建请求**：`RandomSource` 接口化后，src 中 3 个 `extends RandomSource` 的桩必须改为 `implements`，
否则 `scripts/build.sh` 全树编译失败（REQUESTS #1，各 1 个词的改动，非本代理文件）。**

对照（Mekanism 1.21.1，ClientHarness，`-Dnexus.side=client`，dist fat jar 10:49 已含 SA-7.3 路由修复与 `ModelEvent$RegisterGeometryLoaders`）：

| 项 | baseline（dist 10:49） | after（+ 本代理 8 个 class overlay） | src-state（全树预览，见 COMPILE） |
|---|---|---|---|
| `ClientRegistration` 路由 | `MOD (+9) + GAME (+8)` | 同 | `MOD (+16) + GAME (+1)`（其它 Round-8 代理补了 IModBusEvent 标记） |
| `handler=init event=FMLClientSetupEvent bus=MOD` | ✓ | ✓ | ✓ |
| `NeoForgeModContainer.MOD_BUS: FMLClientSetupEvent posted` | `1 handlers invoked` | `1 handlers invoked` | `1 handlers invoked` |
| `init` 失败原因 | ICCE `RandomSource.create()` must be Methodref（`ClientTickHandler.<clinit>:77`） | **EIIE ← NSME `ResourceKey.createRegistryKey`**（`IModuleHelper.<clinit>:43`；dist 未含 SA-8.12 的 ResourceKey 修复） | **EIIE ← NPE**（`IModuleHelper.<clinit>:43` → `MekanismAPI.<clinit>`：`RegistryBuilder.defaultKey(...)` 返回 null） |
| `ClientTickHandler` 实例注册（含 `LoggingOut`/`RenderLivingEvent$Pre,$Post` 参数解析） | 未到达（死于 clinit） | **`10 @SubscribeEvent methods registered`** | 10 |
| `RenderTickHandler` 类校验（PlayerModel→HumanoidModel 可赋值性） | 未到达 | **`7 @SubscribeEvent methods registered`**（无 VerifyError） | 7 |
| `clientSetupHandlers` | 0 | 0 | 0 |
| `staticSubscribers` / `verdict` | 23 / NEXUS_LOADED rc=0 | 23 / NEXUS_LOADED rc=0（无回归） | 23 / NEXUS_LOADED rc=0 |

## CHANGES

形态核对方式：`data/mappings/1.21.1_client_mappings.txt` 查混淆名 → `javap -p [-constants] -cp real_client/1.21.1/client-1.21.1.jar <obf>`；
mod 调用面用 `javap -p -c -cp data/component_pool/Mekanism-1.21.1-10.7.20.86.jar`（`ClientTickHandler` / `RenderTickHandler` / `MekaSuitArmor`）。
本机无 NeoForge universal jar，NeoForge 事件类形态以 NeoForge 21.1 源码记忆 + Mekanism 字节码调用面（描述符）双重核对。

### ① `src/net/minecraft/util/RandomSource.java` — class → `interface`（缺口 ①）

- 真实：`public interface ayw`；`GAUSSIAN_SPREAD_FACTOR = 2.297d`（javap -constants）；静态 `a()/b()/a(long)/c()` =
  `create()/createThreadSafe()/create(long)/createNewThreadLocalInstance()`；实例 `fork()/forkPositional()/setSeed/nextInt×3/nextLong/
  nextBoolean/nextFloat/nextDouble/nextGaussian/triangle(default)/consumeCount(default)/nextIntBetweenInclusive(default)`。
- 改动：`public interface RandomSource`；原 7 个静态方法保留方法体（stub 级：`BehaviorProbe.record` + 返回 null）；原 21 个实例方法一律
  `default` 化（记录 + 原缺省返回值，行为级不变）；按真实补 `createThreadSafe()`（static）、`fork()`（default）、`consumeCount(int)`（default）、
  常量 `GAUSSIAN_SPREAD_FACTOR`。保留全部 SRG 名成员（`m_188499_`…、`m_216327_()`…）。
- 未声明 `forkPositional()`：返回类型 `net.minecraft.world.level.levelgen.PositionalRandomFactory` 在 src 无桩（REQUESTS #5）。
- 生成器误判说明：`判定: class (kind=3)` —— kind=3 在其它桩即 interface（如 `ICancellableEvent`），同类误发还有 `ArmedModel`/`HeadedModel`。

### ④ `src/net/minecraft/client/model/PlayerModel.java` / `HumanoidModel.java` — 继承方向修正（缺口 ④）

- 真实：`fwp<T extends btn(LivingEntity)> extends fvx(HumanoidModel)<T>`；`fvx<T extends LivingEntity> extends fuf(AgeableListModel)<T>
  implements fuj(ArmedModel), fvs(HeadedModel)`；链 `AgeableListModel → EntityModel → Model`。
- `HumanoidModel`：`public class HumanoidModel<T extends LivingEntity> extends Model`（直接挂 `Model`：src 无 `AgeableListModel` 桩、本代理无新建权；
  `EntityModel` 桩仍倒置为 `extends HumanoidModel`，非本代理文件）。按 javap 补真实成员：常量 `OVERLAY_SCALE/HAT_OVERLAY_SCALE/
  LEGGINGS_OVERLAY_SCALE/TOOT_HORN_XROT_BASE/TOOT_HORN_YROT_BASE`；字段 `head/hat/body/rightArm/leftArm/rightLeg/leftLeg`（ModelPart）、
  `leftArmPose/rightArmPose`（引用平铺桩 `HumanoidModel$ArmPose`）、`crouching`、`swimAmount`；构造 `(ModelPart)`、`(ModelPart, Function<ResourceLocation,RenderType>)`；
  `protected headParts()/bodyParts()`、`prepareMobModel(T,F,F,F)`、`setupAnim(T,FFFFF)` + 桥 `setupAnim(Entity,FFFFF)`、`copyPropertiesTo(HumanoidModel)`、
  `setAllVisible(boolean)`、`translateToHand(HumanoidArm,PoseStack)`、`protected getArm(HumanoidArm)`、`getHead()`、`getAttackArm(T)`、`createMesh(CubeDeformation,float)`。
  原桩成员保留（无参构造、`m_102872_`/`m_170681_`/`m_5585_`）。
  **BRIDGE（非真实成员，注释已标注）**：`attackTime/riding/young`（真实属 EntityModel）、`babyBodyScale/bodyYOffset`（真实属 AgeableListModel）
  ——Mekanism 以 `HumanoidModel`/`PlayerModel`/`EntityModel` 为 owner 的 `getfield/putfield`（`RenderTickHandler.renderArm`：
  `putfield PlayerModel.attackTime/crouching/swimAmount/rightArmPose/leftArmPose`；`MekaSuitArmor.render`：`getfield HumanoidModel.young/babyBodyScale/bodyYOffset`）
  需在本链可解析；上游修正 EntityModel / 新建 AgeableListModel 后删除（REQUESTS #4）。
- `PlayerModel`：`public class PlayerModel<T extends LivingEntity> extends HumanoidModel<T>`；按 javap 补常量 `EAR/CLOAK/LEFT_SLEEVE/
  RIGHT_SLEEVE/LEFT_PANTS/RIGHT_PANTS`、字段 `leftSleeve/rightSleeve/leftPants/rightPants/jacket/cloak/ear`、`slim`；
  `protected bodyParts()`、`renderEars/renderCloak(PoseStack,VertexConsumer,int,int)`、`setupAnim(T,FFFFF)` + 桥、`setAllVisible`、
  `translateToHand`、`getRandomModelPart(RandomSource)`。原桩成员保留（无参构造、`m_170825_`、`m_7695_`、`m_8009_`、`renderToBuffer` 5 参）。
- 效果：`RenderTickHandler.renderArm` 中 `MekaSuitArmor.renderArm(HumanoidModel<?>,…)` ← 传入 `PlayerModel` 的赋值现已合法（VerifyError 消失，
  `RenderTickHandler` 7 个方法全部注册）。src 内引用 `HumanoidModel/PlayerModel` 的仅 `EntityModel.java`（`extends HumanoidModel` 裸类型，编译通过）与平铺 `HumanoidModel$ArmPose`。

### ② `src/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java`（新建，缺口 ②）

- `public abstract class ClientPlayerNetworkEvent extends net.neoforged.bus.api.Event`：字段 `player/connection`，构造 `(Player, Connection)`，
  `getConnection()`/`getPlayer()`（返回构造实参，非 null）；嵌套 `public static class LoggingOut extends ClientPlayerNetworkEvent`（构造 `(Player, Connection)`）。
- 只声明 `LoggingOut` 嵌套：`LoggingIn`/`Clone` 已有生成器平铺源文件（非本代理文件；若再声明嵌套会与之重名 → 全树 duplicate class），
  二者仍未 `extends Event`（合并请求 REQUESTS #3）。内核 `ForgeEventBus.register(Object)` 不要求参数类型为 Event 子类型，故平铺形态不影响注册。

### ③ `src/net/neoforged/neoforge/client/event/RenderLivingEvent.java`（新建，缺口 ③）

- `public abstract class RenderLivingEvent<T extends LivingEntity, M extends EntityModel> extends net.neoforged.bus.api.Event`：字段
  `entity/renderer(LivingEntityRenderer)/partialRenderTick/poseStack/multiBufferSource/packedLight/x/y/z`，构造
  `(T, LivingEntityRenderer, float, PoseStack, MultiBufferSource, int)`；`getEntity()`（擦除 `LivingEntity`）、`getRenderer()`
  （擦除 `LivingEntityRenderer`，与 Mekanism `ClientTickHandler.renderEntityPre/Post` 的 invokevirtual 描述符一致）、`getPartialRenderTick()`、
  `getPoseStack()`、`getMultiBufferSource()`、`getPackedLight()`、`getX/getY/getZ()`。
- 嵌套 `Pre<T,M> extends RenderLivingEvent<T,M> implements ICancellableEvent`（可取消）、`Post<T,M> extends RenderLivingEvent<T,M>`（不可取消）。
- 泛型上界退化为裸 `M extends EntityModel`（真实 `M extends EntityModel<T>`）：src `EntityModel` 桩非泛型（非本代理文件）；擦除面不受影响。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa8_3_classes && mkdir -p /tmp/sa8_3_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa8_3_classes \
  src/net/minecraft/util/RandomSource.java src/net/minecraft/client/model/PlayerModel.java src/net/minecraft/client/model/HumanoidModel.java \
  src/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java src/net/neoforged/neoforge/client/event/RenderLivingEvent.java
# javac rc=0（sourcepath 连带 1333 源 → 1612 class）。日志 /tmp/sa8_3_compile_v.log
```

- 第一次 rc=1：两处真实错误已改（`EntityModel` 非泛型 → 裸上界；`PlayerModel.bodyParts()` 曾弱于父类可见性 → 父子均 `protected`，与 javap 一致）；
  另 3 条 `org/bukkit… CommandSender and Audience are incompatible` 为并行代理 SA-8.15 对 `CommandSender.java`（10:58 落盘）的瞬态，
  复跑即消失，与本代理无关。
- 产物 javap 自检：`public interface net.minecraft.util.RandomSource`（static×7 + default×25 + 常量）；
  `PlayerModel<T extends LivingEntity> extends HumanoidModel<T>`；`HumanoidModel<T extends LivingEntity> extends Model`；
  `ClientPlayerNetworkEvent$LoggingOut extends ClientPlayerNetworkEvent`；`RenderLivingEvent$Pre extends RenderLivingEvent implements ICancellableEvent`。
- **全树影响预览**（`/tmp/sa8_3_full`，不改 src）：`find src -name '*.java'` 全量 javac → **rc=1，恰好且仅有 3 个错误**
  `LegacyRandomSource.java:8 / XoroshiroRandomSource.java:8 / WorldgenRandom.java:8: error: no interface expected here`
  （三者 `extends net.minecraft.util.RandomSource`）；排除这 3 个文件后全树 **rc=0（7823 源 → 8297 class）**，说明本代理改动与 src 其余全部兼容，
  `scripts/build.sh` 重建前必须先应用 REQUESTS #1。

## SMOKE

命令（与 SA-7.3 同形）：`java -Dnexus.side=client -Dnexus.home=<dir> -cp "<overlay>:dist/nexus-loader-fat.jar:dist/lib/*"
nexus.load.ClientHarness data/component_pool/Mekanism-1.21.1-10.7.20.86.jar real_client/1.21.1/client-1.21.1.jar`。
overlay 与日志均在 `/home/z/sa8_3_smoke/`（`overlay/` = 仅本代理 8 个 class；`run/*.out`）。

| 轮 | classpath 前置 | `init` 结果 |
|---|---|---|
| baseline | dist 10:49 | ICCE `RandomSource.create()`（`ClientTickHandler.<clinit>`），`clientSetupHandlers=0` |
| after | `overlay/`（本代理 8 class） | 越过 ①②③④：`BehaviorProbe: RandomSource.create` ✓、`ClientTickHandler` 10 方法注册 ✓、`RenderTickHandler` 7 方法注册 ✓（无 VerifyError）；止于 `ExceptionInInitializerError` ← `NoSuchMethodError ResourceKey.createRegistryKey(ResourceLocation)` at `IModuleHelper.<clinit>:43`（dist 尚未含 SA-8.12 的 ResourceKey 修复） |
| src-state | `/tmp/sa8_3_full`（全树预览 = 重建后 dist 的等价物） | 止于 `ExceptionInInitializerError` ← **NPE** at `IModuleHelper.<clinit>:43` → `MekanismAPI.getService` → `MekanismAPI.<clinit>`（`new RegistryBuilder(CHEMICAL_REGISTRY_NAME).defaultKey(EMPTY_CHEMICAL_KEY).sync(…)`：`RegistryBuilder.defaultKey` 桩返回 null）→ `NoClassDefFoundError: Could not initialize class mekanism.api.MekanismAPI` |
| chain_A（smoke-only 替身） | src-state + 替身 `RegistryBuilder`（流式返回 `this`，`create()` 返回 Registry 动态代理；**不在 src**） | 越过 `MekanismAPI.<clinit>`；止于 NPE `StandaloneGeometryBakingContext.builder()` 返回 null at `MekanismModelCache.<init>:33`（`withGui3d(boolean)` 链；该 `Builder` 桩仅 3 个 `with*`、无 `build()`，下一跳将是 NSME） |

断言 `clientSetupHandlers>=1`：**FAIL（=0）**。`init` 处理器每轮均被命中（`1 handlers invoked (real dispatch)`），异常在方法体内抛出故不计成功。
旁证：三轮均 `staticSubscribers=23`、`verdict=NEXUS_LOADED` rc=0，无回归；`IRadiationManager.<clinit>`（STATIC_SUBSCRIBE）同根 NPE
（`RegistryBuilder.defaultKey` 返回 null → `.sync`）在 baseline 已存在。

## REQUESTS

1. **[P0 · 构建阻塞，由本任务必然引发] 3 个 `RandomSource` 实现桩改 `extends` → `implements`**（各 1 词，非本代理文件）：
   `src/net/minecraft/world/level/levelgen/LegacyRandomSource.java:8`、`XoroshiroRandomSource.java:8`、`WorldgenRandom.java:8`
   —— `public class X implements net.minecraft.util.RandomSource`（接口 default 方法已齐，无需补成员；`RandomSource` 接口化是 SA-7.3 REQUEST #1(a) 的
   要求，mod 以 `invokestatic InterfaceMethodref` 调用，class 形态必 ICCE）。未应用前 `scripts/build.sh` 全树 javac 必失败（已实证 rc=1，仅此 3 错）。
2. **[P1 · `clientSetupHandlers>=1` 的新阻塞点：桩行为级 null 返回链，非形态缺口]**（按命中顺序）：
   (a) `src/net/neoforged/neoforge/registries/RegistryBuilder.java`：流式方法 `defaultKey/sync/withIntrusiveHolders/onBake/…` 应返回 `this`，
       `create()` 应返回非 null `Registry`（smoke-only 替身证明：补齐后 `init` 越过 `MekanismAPI.<clinit>`）；
   (b) `src/net/neoforged/neoforge/client/model/geometry/StandaloneGeometryBakingContext.java` `builder()` 返回 null，且 `StandaloneGeometryBakingContext$Builder`
       仅 3 个 `with*`、缺 `build()` 等（Mekanism `MekanismModelCache.<init>:33` 起链式调用；建议 javap NeoForge 21.1 universal 核对 Builder 全貌）；
   (c) 生成器规则建议：返回类型为声明类自身 / `*Builder` / `$Builder` 的方法（流式/工厂）默认返回 `this`/`new Builder()`，而非 null——
       `ClientRegistration#init` 大量使用 builder 链，逐点补齐预计多轮。
3. **[P2] 合并平铺 `ClientPlayerNetworkEvent$LoggingIn` / `$Clone` 到新建的外层类**：外层 `ClientPlayerNetworkEvent` 已存在，建议把两平铺文件改为嵌套
   （`LoggingIn extends ClientPlayerNetworkEvent`、`Clone extends PlayerEvent`）或至少 `extends net.neoforged.bus.api.Event`；在此之前请勿在外层再声明同名嵌套（重名）。
4. **[P2] 模型层级剩余倒置/缺失（非本代理文件）**：`EntityModel` 应为 `EntityModel<T extends Entity> extends Model`（声明 `attackTime/riding/young`、
   抽象 `setupAnim(T,FFFFF)`、`prepareMobModel`、`copyPropertiesTo(EntityModel<T>)`）；新建 `AgeableListModel<T extends Entity> extends EntityModel<T>`
   （`scaleHead/babyYHeadOffset/babyZHeadOffset/babyHeadScale/babyBodyScale/bodyYOffset`，抽象 `headParts/bodyParts`，`renderToBuffer` 5 参覆写）；
   然后 `HumanoidModel extends AgeableListModel<T>` 并**删除本代理在 `HumanoidModel` 中的 BRIDGE 字段**（`attackTime/riding/young/babyBodyScale/bodyYOffset`）。
   同时建议：`ArmedModel`/`HeadedModel` 桩 kind=3 却为 class → 改 interface，使 `HumanoidModel implements ArmedModel, HeadedModel` 可接线；
   `Model` 改 abstract（`renderToBuffer(PoseStack,VertexConsumer,int,int,int)` 抽象、4 参 final）；`HumanoidModel$ArmPose` 应为 `HumanoidModel` 内真实枚举
   （现为平铺 class、8 个常量均 null——`RenderTickHandler.renderArm` 执行期 `getstatic ArmPose.EMPTY` 得 null 可用，但 `isTwoHanded()` 等会 NPE）。
   `RenderLivingEvent<T,M>` 的 `M extends EntityModel<T>` 上界待 `EntityModel` 泛型化后同步收紧（现为裸类型）。
5. **[P3] `RandomSource.forkPositional()` 未声明**：缺 `net.minecraft.world.level.levelgen.PositionalRandomFactory` 桩（真实接口，返回 `PositionalRandomFactory`）。
6. **[集成] dist/ 未重建**：冒烟 overlay 仅本代理 8 个 class；全树预览产物 `/tmp/sa8_3_full` 为临时目录。重建 dist 前先应用 #1。
7. **[说明] Forge 侧 `net.minecraftforge.client.event.RenderLivingEvent`**：外层类缺，但平铺 `$Pre`（仅 `getBuffers()`，`extends net.minecraftforge.fml.common.eventhandler.Event`
   ——1.12 时代基类，真实 1.20.1 Forge 为 `net.minecraftforge.eventbus.api.Event`）、`$Post`（空）、`$Specials$Pre` 已存在。Forge 1.20.1 Mekanism
   `ClientTickHandler.renderEntityPre` 会调 `getRenderer()/getEntity()` → 运行期 NSME；因任务条件为"若缺"且平铺文件非本代理所有，本轮未动，建议参照 NeoForge 侧同构补齐。
8. **[说明] 计数口径**（同 SA-7.3 #4）：`1 handlers invoked (real dispatch)` 与 `handlersExecuted=0 verdict=NO_HANDLERS` 并存仍易误读，建议阶段行加 `handlersInvoked`。
