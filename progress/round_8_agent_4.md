# Round 8 · SA-8.4 — NeoForge 客户端事件桩补 IModBusEvent（SA-7.3 REQUEST #2）

- 日期：2027-01-02 · 子代理：SA-8.4（Round 8）
- 拥有文件：`src/net/neoforged/neoforge/client/event/**`（除已完成的 ModelEvent / EntityRenderersEvent / RegisterGuiLayersEvent）
- 禁区遵守：零 git 操作、零 ASM / 零 `net/minecraft` 类改动、未启动游戏。

## STATUS

**DONE —— 11 个客户端事件桩补齐 MOD 总线标记（9 个直接 `implements IModBusEvent` + RegisterColorHandlersEvent$Block/$Item 经修正后的继承链取得）；
编译 rc=0；冒烟 27/27 PASS（逐类 `IModBusEvent.isAssignableFrom` 对真实 NeoForge 1.21.1 字节码分类逐类比对：80/80 一致，1 项既有/范围外形态差异记为 KNOWN）。**

## 真实形态核对方法（以 neoforge 源/字节码为准，不凭记忆）

- 本地无 NeoForge universal jar（lib/、libraries/、real_client/、data/ 均无），从 maven.neoforged.net 取
  `neoforge-21.1.77-universal.jar` 与 `neoforge-21.1.269-universal.jar`（21.1.x 首尾两版）到 `/tmp/sa8_4_ref/`。
- universal jar 不含 fml/bus 类，故用 ASM 继承链扫描（`/tmp/sa8_4_ref/tool/RefAsm.java`，仅读 class 头部
  super/interfaces，沿 jar 内超类链 + 接口链传递闭包判定 `net/neoforged/fml/event/IModBusEvent`）。
  两版 `client/event` 包 152 类（含嵌套）分类**完全一致**（`diff` 为空）：MOD 33 / GAME 119。
  产物：`/tmp/sa8_4_ref/scan_21.1.77.txt`、`scan_21.1.269.txt`。
- 关键类另以 `javap -cp <解包 class>` 核对成员面（见各文件头注）。

### 真实 NeoForge 1.21.1 `client/event` 的 MOD 总线事件全集（33 类）

| 外层 | 嵌套 | 仓库桩状态 |
|---|---|---|
| EntityRenderersEvent（abstract, MOD） | AddLayers / CreateSkullModels / RegisterLayerDefinitions / RegisterRenderers | 已完成（SA-6.11） |
| ModelEvent（abstract, **外层本身 GAME**） | BakingCompleted / ModifyBakingResult / RegisterAdditional / RegisterGeometryLoaders（各自 MOD） | 已完成（SA-7.2，外层多标了 MOD，见 REQUESTS #3） |
| RegisterColorHandlersEvent（abstract, MOD） | Block / Item / ColorResolvers（继承取得） | **本轮**（ColorResolvers 语料零引用未建桩） |
| RegisterGuiLayersEvent | — | 已完成（SA-6.11） |
| RegisterKeyMappingsEvent / TextureAtlasStitchedEvent / RegisterClientReloadListenersEvent / RegisterClientTooltipComponentFactoriesEvent / RegisterItemDecorationsEvent / RegisterMenuScreensEvent / RegisterParticleProvidersEvent / RegisterShadersEvent | — | **本轮** |
| RegisterDimensionSpecialEffectsEvent / RegisterDimensionTransitionScreenEvent / RegisterEntitySpectatorShadersEvent / RegisterJsonAnimationTypesEvent / RegisterMaterialAtlasesEvent / RegisterNamedRenderTypesEvent / RegisterPresetEditorsEvent / RegisterRecipeBookCategoriesEvent / RegisterRenderBuffersEvent / RegisterSpriteSourceTypesEvent | — | **无桩**（见 REQUESTS #1） |
| — | RenderLevelStageEvent$RegisterStageEvent（外层 RenderLevelStageEvent 为 GAME） | **无桩**（见 REQUESTS #1） |

**任务描述中举例的 `ComputeFovModifierEvent` 真实为 GAME 总线**（`extends Event`，无 IModBusEvent，由 AbstractClientPlayer 投递到 game bus），
`RegisterClientCommandsEvent` / `AddAttributeTooltipsEvent` / `RecipesUpdatedEvent` / `TextureAtlasStitchedEvent` 之外的全部 Render*/Screen*/Input*/Viewport*/ClientTick*/ClientPlayerNetwork* 同为 GAME——**未**给这些加标记（冒烟反向断言 11/11 PASS）。`sound/` 子包 3 类均为 GAME。

## CHANGES（11 类，11 文件；均在 `src/net/neoforged/neoforge/client/event/`）

统一形态：`public class X extends net.neoforged.bus.api.Event implements net.neoforged.fml.event.IModBusEvent`（与已完成的 EntityRenderersEvent / RegisterGuiLayersEvent 写法一致；原 BehaviorProbe 方法与探针串原样保留；每个文件头注记录真实 javap 形态）。

| # | 文件 | 改动 |
|---|---|---|
| 1 | `RegisterKeyMappingsEvent.java` | 补 `extends Event implements IModBusEvent` |
| 2 | `TextureAtlasStitchedEvent.java` | 同上（任务写作 TextureAtlasStitchEvent，真实类名为 Stitched） |
| 3 | `RegisterClientReloadListenersEvent.java` | 同上（真实成员 ctor(ReloadableResourceManager)+registerReloadListener(PreparableReloadListener) 仍缺，仅注释记录） |
| 4 | `RegisterClientTooltipComponentFactoriesEvent.java` | 同上 |
| 5 | `RegisterItemDecorationsEvent.java` | 同上（真实 register(ItemLike, IItemDecorator) 仍缺，仅注释记录） |
| 6 | `RegisterMenuScreensEvent.java` | 同上 |
| 7 | `RegisterParticleProvidersEvent.java` | 同上（真实另有 registerSprite 未建桩） |
| 8 | `RegisterShadersEvent.java` | 同上 |
| 9 | `RegisterColorHandlersEvent.java` | **继承链倒置修正**：原 v9.1 生成器据 evidence=2 判成 `class RegisterColorHandlersEvent extends RegisterColorHandlersEvent$Block`（外层反而是子类）。改为真实形态 `public abstract class RegisterColorHandlersEvent extends Event implements IModBusEvent`。倒置形态下 `$Item` 不继承任何类，仅给外层加标记无法让它走 MOD 总线，故必须摆正 |
| 10 | `RegisterColorHandlersEvent$Block.java` | `extends RegisterColorHandlersEvent`（原无父类），register 方法原样 |
| 11 | `RegisterColorHandlersEvent$Item.java` | `extends RegisterColorHandlersEvent`；补真实引用面 `register(ItemColor, ItemLike...)`（erasure `ItemLike[]`，javap 核对；此前该桩零方法，mod 调用会 NoSuchMethodError） |

- 平铺伴生件（文件名含 `$` 的顶层类）与真实嵌套类二进制名一致，保持平铺、未合并进外层文件（与 SA-6.11/7.2 替换法不同，改动面最小）。
- 未动：ModelEvent / EntityRenderersEvent / RegisterGuiLayersEvent 及其嵌套；全部 GAME 总线桩。
- 同目录 `ClientPlayerNetworkEvent.java` / `RenderLivingEvent.java` 在本轮期间由并行代理新增/修改（非本代理产物），已随本轮编译一并通过。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa8_4_classes && mkdir -p /tmp/sa8_4_classes
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa8_4_classes $(find src/net/neoforged/neoforge/client/event -name '*.java')
# 最终 rc=0（日志 /tmp/sa8_4_compile.log，error 0；产物 83 class）
```

- 基线（改动前）与本轮中段两次 rc=1：全部为范围外并行代理的瞬态——`src/nexus/translate/TranslationEngine.java`
  （`spigotCtxToMojmap` 缺失，9 错，对端 11:00 落盘后消失）与 `src/org/bukkit/{entity/Player,craftbukkit/entity/CraftPlayer,projectiles/ProjectileSource}.java`
  （adventure `Audience` 默认方法冲突，3 错，随后亦消失）。`client/event` 目录内 0 错。
- 隔离验证（不依赖 sourcepath 隐式链）：`javac -cp "lib/*:dist/nexus-loader-fat.jar" <client/event 全部 java> bus/api/Event.java fml/event/IModBusEvent.java` → rc=0（`/tmp/sa8_4_iso`）。
- 门禁：`python3 tools/ast_analyzer.py --asm-injection-gate src/net/neoforged/neoforge/client/event` → `[ASM-INJECTION] PASS`（78 文件，ClassWriter/ClassReader 0）。

## SMOKE

工具 `/tmp/sa8_4_smoke/Sa84Smoke.java`（输出 `/tmp/sa8_4_smoke/smoke.out`）：以 `/tmp/sa8_4_iso`（本轮编译产物，置于 fat jar 之前）加载目录内全部类，
逐类 `net.neoforged.fml.event.IModBusEvent.class.isAssignableFrom(cls)`（= ForgeKernel.isModBusEvent 第 830–834 行同一谓词），
与真实 jar 的 ASM 分类（`scan_21.1.269.txt`，与 21.1.77 一致）逐类比对。

```
java -cp "/tmp/sa8_4_smoke:/tmp/sa8_4_iso:dist/nexus-loader-fat.jar:lib/*" Sa84Smoke /tmp/sa8_4_iso /tmp/sa8_4_ref/scan_21.1.269.txt
# rc=0
SA-8.4 SMOKE RESULT: parity pass=80 fail=0 | targets pass=27 fail=0 known(pre-existing, out-of-scope)=1
                      | stub MOD-bus classes=21 | real MOD-bus classes missing as stubs=38(含 GAME 类)
```

- 目标断言 27/27：本轮 11 类 **全为 MOD**；已完成 5 类（EntityRenderersEvent / ModelEvent / ModelEvent$RegisterGeometryLoaders / RegisterGuiLayersEvent …）回归 MOD；
  反向 11 类（ComputeFovModifierEvent / RegisterClientCommandsEvent / RecipesUpdatedEvent / AddAttributeTooltipsEvent / GatherSkippedAttributeTooltipsEvent /
  ClientTickEvent$Post / RenderLevelStageEvent / RenderTooltipEvent$Color / ScreenEvent$Opening / ViewportEvent$ComputeCameraAngles / sound.PlaySoundEvent）保持 GAME；
  层次断言：`$Block`/`$Item` assignable to 外层，外层 assignable to `Event` 且 abstract。
- 逐类 parity 80/80（NO-REF 1：仓库自建辅助类 `RegisterGuiLayersEvent$Anchor`，真实无此类）。
- KNOWN 1：`ModelEvent` 外层——SA-7.2 把 IModBusEvent 标在抽象外层，真实只标 4 个嵌套类（超集标记，嵌套类路由结果相同；范围外，未动）。
- 桩树 MOD 总线客户端事件：21 = 本轮 11 + 既有 10（EntityRenderersEvent×5、ModelEvent×5、RegisterGuiLayersEvent×1）。
- 未做端到端 mod 启动（任务禁止启动游戏）；真实 mod 的 `@EventBusSubscriber` 逐处理器路由由 SA-7.3 的 ForgeKernel 按本谓词落 MOD 总线。

## REQUESTS

1. **缺桩（MOD 总线客户端事件，12 个）**：RegisterDimensionSpecialEffectsEvent、RegisterDimensionTransitionScreenEvent、RegisterEntitySpectatorShadersEvent、
   RegisterJsonAnimationTypesEvent、RegisterMaterialAtlasesEvent、RegisterNamedRenderTypesEvent、RegisterPresetEditorsEvent、RegisterRecipeBookCategoriesEvent、
   RegisterRenderBuffersEvent、RegisterSpriteSourceTypesEvent、RenderLevelStageEvent$RegisterStageEvent、RegisterColorHandlersEvent$ColorResolvers。
   对 `data/component_pool` 124 jar 做常量池二进制名扫描：仅 **RegisterDimensionSpecialEffectsEvent（AE2 19.2.20）** 与
   **RegisterRecipeBookCategoriesEvent（FarmersDelight 1.3.4）** 被引用，其余 10 个零引用——建议只按这两处引用面建桩（需 `extends Event implements IModBusEvent`）。
2. **成员面缺口（仅注释记录，未补）**：RegisterClientReloadListenersEvent.registerReloadListener(PreparableReloadListener)、
   RegisterItemDecorationsEvent.register(ItemLike, IItemDecorator)、RegisterParticleProvidersEvent.registerSprite(ParticleType, ParticleProvider$Sprite)，
   以及各 Register* 事件的真实构造器——mod 在处理器里调用这些方法会 NoSuchMethodError；建议按语料引用面补 BehaviorProbe 桩。
3. **ModelEvent 外层形态（SA-7.2 范围，低优先）**：仓库抽象外层 `implements IModBusEvent`，真实仅 4 个嵌套类各自实现。
   对 SA-7.3 路由是超集（处理器参数只会是嵌套类），可择机改为与真实一致，避免外层类型参数被误路由到 MOD。
4. **【高】同款"外层 extends 自身 $Xxx 伴生类"倒置另有 4 例（范围外，未动）**——`rg 'class (\w+) extends [\w.]*\.\1\$'` 扫 src/net/neoforged + src/net/minecraftforge：
   - `net/neoforged/fml/event/config/ModConfigEvent extends ModConfigEvent$Unloading`、`net/minecraftforge/fml/event/config/ModConfigEvent`（Forge 代同形）；
     且 `$Loading` / `$Unloading` / `$Reloading`（两代）**全部无 IModBusEvent**。真实形态（Forge 1.19+ / NeoForge 1.21，待拥有者以 fml jar javap 复核）：
     `public abstract class ModConfigEvent extends Event implements IModBusEvent`，Loading / Unloading /（NeoForge）Reloading 为嵌套子类。
     后果：几乎所有 mod 都有的 `@SubscribeEvent static void(ModConfigEvent.Loading/Reloading/Unloading)` 处理器被 SA-7.3 路由判为 GAME 总线 → 配置加载回调永不触发。
     建议下一轮按本轮同一方法（abstract 外层 `extends Event implements IModBusEvent`，嵌套子类 extends 外层）修正。
   - `net/neoforged/neoforge/event/entity/player/PlayerInteractEvent extends PlayerInteractEvent$RightClickBlock implements ICancellableEvent`（GAME 总线，无路由影响，
     但外层抽象基类反成子类且被标可取消；真实为 abstract extends Event，嵌套 RightClickEmpty/RightClickBlock/RightClickItem/LeftClickBlock/EntityInteractSpecific）。
   - `net/minecraftforge/client/event/RegisterColorHandlersEvent extends RegisterColorHandlersEvent$Block`（Forge 1.20.1 代同款倒置，建议同步修正）。
   建议对 StubGenerator 的 inheritance 推断（evidence 来自伴生类引用时把外层判成子类）做根因修正。
