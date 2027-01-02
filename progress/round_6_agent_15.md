# SA-6.15 Round 6 — Jade 客户端 VerifyError 残余诊断（Level 修复后仍 CLIENT_FAIL）

## STATUS

DONE（诊断型任务，**零源码改动**）— 纯 JVM 反射逐类加载 Jade-1.21.1-NeoForge 15.11.0 全部 308 类，
完整错误链已捕获并逐条定根因。结论：

1. **SA-4.2 / SA-5.8 的 Level/Entity 族修复已闭环**：`Level → LevelReader/SignalGetter/EntityGetter/NoiseBiomeSource`
   与 `Entity → EntityAccess/ScoreHolder/SyncedDataHolder` 可赋值性矩阵全部 =true，Jade 残余错误中**不再有任何 Level 族符号**。
2. Jade 客户端 `ISOLATED_PROBED + VerifyError` 的真实残余 = **4 组新的"桩层次/形态反向"缺口**（与 SA-4.2 同一病根：StubGenerator v9.1 把
   `A extends B` 生成为 `B extends A`），外加 2 个 class/interface 形态反转、1 个嵌套 record 被生成为 interface、若干成员缺失。
   日志里的 `BlockHitResult not assignable to HitResult` 只是首见的一条，**修掉它后同一类里还藏着 Component→FormattedText 等**。
3. **NsmeBridgeFabricMember 对 Jade 的 NSME 不适用**（证据见 DIAGNOSIS §4）：Jade 的 NSME/NSFE 全部是
   "mojmap 桩 owner 自身缺成员"，不是"mojmap 成员残留于 obf owner"；桥返回 `no bridge resolved` 是正确行为，无可修缺口 → 未改源码。
4. 用 **overlay（仓库外临时桩副本，/home/z/sa6_15/overlay）** 逐层剥离验证：补齐本报告 REQUESTS #1~#5 的层次/形态/成员后，
   JVM 链接 **VerifyError 13→0、ICCE 2→0、InstantiationError 5→0、NSME 4→0、NSFE 3→0**，加载成功 263→284/308；
   ASM 逐方法穷举校验剩余 **0 处可赋值性错误**。残余 24 类 = 12 个行为级 NPE（桩静态常量/注册表为 null）+ 10 个由其派生的 EIIE + 2 个外部 CNFE。
5. 复现装置：`java -cp "build/classes:lib/*:Jade.jar"`（build/ 在本会话被并发清理，改用等价的全树编译产物 /home/z/sa6_15/classes，
   javac EXIT=0，8255 class）；探针源码 /home/z/sa6_15/probe/Sa615JadeProbe.java，日志 /home/z/sa6_15/{link,asm,link_overlay4}.log。
   未 git、未启动游戏、未手写 ASM 改 net/minecraft。

## DIAGNOSIS

### 1. 复现命令与装置

```bash
cd /home/z/my-project/nexus-main
# 全树编译（与 scripts/build.sh [2/6] 同参；build/ 被异步清理故输出到家目录）
javac -J-Xmx4g -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -d /home/z/sa6_15/classes @sources.txt   # EXIT=0
# 探针：NexusClassLoader(jade) 舱内 Class.forName(n, true, cl) 逐类链接+初始化；mode=asm 用 CheckClassAdapter 穷举
java -Dmode=link -cp "/home/z/sa6_15/out:/home/z/sa6_15/classes:lib/*:data/component_pool/Jade-1.21.1-NeoForge-15.11.0.jar" \
     Sa615JadeProbe data/component_pool/Jade-1.21.1-NeoForge-15.11.0.jar
```

与真实 harness 的同一性：dual_end 1.21.1 client/05（generatedAt 2027-01-02T09:32:45Z）首个失败为
`[LINKAGE_VERIFY] CommonProxy.getBlockPickedResult @11: BlockHitResult not assignable to HitResult`，本探针 PRIMARY #2/#43 逐字相同。

### 2. 完整错误链（基线 = 当前仓库桩，308 类）

`RESULT ok=263 primaryFail=45`，按 JVM 首见错误分族：

| 族 | n | 类 | 根因（→ 修复项） |
|---|---|---|---|
| **VerifyError** | 13 | CommonProxy, ClientProxy, HarvestToolProvider, RayTracing, CreditButton, OptionValue, CycleOptionValue, InputOptionValue, SliderOptionValue, ProgressElement, TextElement, SpecialTextElement, ThemeHelper | 见下表 §3（4 个根因，其中 5 个为派生：ClientProxy/HarvestToolProvider 的 location 实为 CommonProxy.getBlockPickedResult；Cycle/SliderOptionValue、SpecialTextElement 实为 OptionValue.getTextWidth / TextElement.<init>） |
| **InstantiationError** | 5 | network/{ReceiveDataPacket,RequestBlockPacket,RequestEntityPacket,ServerPingPacket,ShowOverlayPacket} | `new CustomPacketPayload$Type(ResourceLocation)`，桩把 record 生成为 **interface** → #6 |
| **ICCE** | 2 | StatusEffectsProvider ("ByteBufCodecs.list() must be Methodref constant"), JadeFluidObject ("Found class DefaultedRegistry, but interface was expected") | 桩 ByteBufCodecs/DefaultedRegistry 为 class，真实为 **interface** → #7 |
| **NSME** | 4 | ShearsToolHandler, BlockAccessorImpl$SyncData, ArmorElement, HealthElement | `ResourceLocation.withDefaultNamespace(String)` ×3、`FriendlyByteBuf.writeBlockHitResult(BlockHitResult)` ×1 → #8 |
| **NSFE** | 3 | ItemStorageProvider, WailaCommonRegistration, WailaConfig$ConfigOverlay | `ResourceLocation.STREAM_CODEC`（net/minecraft/network/codec/StreamCodec）、`ResourceLocation.CODEC`（com/mojang/serialization/Codec）→ #8 |
| **EIIE** | 10 | JadeIds, Theme, BoxStyle$GradientBorder/$SpriteBase, ItemStorageProvider$ForBlock/$ForEntity, WailaConfig$ConfigGeneral, ElementHelper, JadeCodecs, JsonConfig | 全部派生自上两行（NSME/NSFE）或下行 NPE |
| **NPE** | 5 | BoxStyle, OptionsList, EntityAccessorImpl$SyncData, WailaConfig, WailaConfig$ConfigFormatting | 行为级：桩静态量为 null：`Style$Serializer.CODEC`、`CommonComponents.OPTION_ON`、`ByteBufCodecs.VECTOR3F`、`StringRepresentable.fromEnum()` → #10 |
| **IAE** | 1 | snownee.jade.Jade（主 @Mod 类！） | `JsonConfig.<clinit>` → `GsonBuilder.registerTypeAdapter(ResourceLocation.class, new ResourceLocation$Serializer())`，桩 Serializer **未 implements JsonSerializer/JsonDeserializer** → Gson 抛 IAE → #9 |
| **CNFE** | 2 | compat.JEICompat (mezz/jei/api/IModPlugin), overlay.WailaTickHandler (com/mojang/text2speech/Narrator) | 外部闭包：JEI 依赖 jar 未同舱；text2speech 在 real_client/1.21.1/libraries 但不在 lib/* → #11 |

ASM 穷举（每方法首错）额外发现 JVM 首错掩盖项：`InputOptionValue.<init>` **EditBox not assignable to AbstractWidget**（#5）、
`ItemStorageProvider.putData` / `$Extension.getGroups` 引用 **缺失桩类 net.minecraft.world.LockCode**（#8）、
`snownee.jade.test.ExamplePlugin`（Jade 自身 dev-only 引用，真实游戏亦 CNFE，非缺口）。

### 3. 根因表（真实形态依据：data/mappings/1.21.1_client_mappings.txt → javap real_client/1.21.1/client-1.21.1.jar；1.20.4 交叉核对）

| # | 桩文件 | 当前（生成器产物） | 真实 1.21.1（obf） | 影响面（Jade 类数，字节常量池扫描） | 修复 |
|---|---|---|---|---|---|
| 1 | `world/phys/HitResult.java` + `BlockHitResult.java` | `class HitResult extends BlockHitResult`；`class BlockHitResult`（无父） | `public abstract class exa { protected final Vec3 location; protected exa(Vec3); double distanceTo(Entity); abstract exa$a getType(); Vec3 getLocation() }`；`class ewy extends exa` | 17 类引用 HitResult / 9 类 BlockHitResult；VE 直接 2 类/2 处（CommonProxy @11 invokevirtual、RayTracing @702 areturn），派生 2 类（ClientProxy、HarvestToolProvider 经 CommonProxy 链接失败）| HitResult → `abstract class`（去 extends，补 location/ctor/getLocation）；`BlockHitResult extends HitResult`（构造器 `super(p0)`）；EntityHitResult 已正确 `extends HitResult` |
| 2 | `network/chat/FormattedText.java` + `Component.java` | `class FormattedText implements Component`（**反向**）；`interface Component`（无父） | `interface xe { static Optional STOP_ITERATION; static xe EMPTY; <T> Optional<T> visit(FormattedTextVisitor); <T> Optional<T> visit(FormattedTextStylingVisitor, Style); static of(String); static of(String,Style); static composite(FormattedText...); static composite(List); default String getString() }`；`interface wz extends com.mojang.brigadier.Message, xe` | Component 被 **111 类**引用、FormattedText 10 类；VE ×8 直接（putfield / invokevirtual 形参）| FormattedText → `interface`（既有 4 个静态成员 `f_130760_/m_130762_/m_130773_/m_130775_/of` 对应 EMPTY/of/composite，保留）；`Component extends Message, FormattedText` |
| 2b | `network/chat/MutableComponent.java`（级联） | `class MutableComponent extends FormattedText implements Component` | `public class xn implements wz`（1.20.4 `class vt implements vf` 同形，**保持 class**） | Jade 对其调用全为 invokevirtual（`withStyle` 等），转 interface 必 ICCE | 去掉 `extends FormattedText`，保留 `class MutableComponent implements Component`（overlay 实测：若误转 interface → `Found interface MutableComponent, but class was expected` ICCE ×3） |
| 3 | `ReportedException.java` | `class ReportedException`（extends Object） | `class z extends RuntimeException { z(CrashReport); CrashReport getReport(); Throwable getCause(); String getMessage() }` | 1 类（ThemeHelper.apply @126 athrow） | `extends RuntimeException` |
| 4 | `client/gui/components/AbstractWidget.java` + `EditBox.java` | `class AbstractWidget extends EditBox`（**反向**） | `abstract class fik implements fjp,fki,fmb,fmg`；`class fiv extends fik implements fjp` | AbstractWidget 11 类 / EditBox 3 类 | `AbstractWidget` 去 extends；`EditBox extends AbstractWidget` |
| 5 | `network/protocol/common/custom/CustomPacketPayload.java`（嵌套） | `interface Type<T extends CustomPacketPayload> {}` | `public final record aaj$b<T extends aaj> extends Record { akr id; aaj$b(akr) }` | 6 类（5 个 packet `<clinit>` InstantiationError） | `record Type<T extends CustomPacketPayload>(ResourceLocation id)` |
| 6 | `network/codec/ByteBufCodecs.java` | `public class ByteBufCodecs` | `public interface yv`（全 static 成员，含 `VECTOR3F`=r、`list()`=a → `yx$a`） | 19 类 | class → **interface**（成员已全 static，直接转） |
| 7 | `core/DefaultedRegistry.java` | `public class DefaultedRegistry implements Registry` | `public interface jh<T> extends jz<T> { ResourceKey getKey(T); T get(ResourceKey); T byId(int); ResourceKey getDefaultKey() }` | 10 类 | class → **interface**（5 个实例方法改 default） |
| 8 | 成员缺失（owner 为桩自身） | `ResourceLocation`：无 `withDefaultNamespace(String)`(akr.b)、`CODEC`(akr.a: Codec)、`STREAM_CODEC`(akr.b: StreamCodec)；`FriendlyByteBuf`：无 `writeBlockHitResult`(vw.a)/`readBlockHitResult`(vw.v)（仅 SRG 别名 m_130062_/m_130283_）；`Registry`：无 `byNameCodec()`(jz.c)；**缺类** `world/LockCode.java`（真实 `record bqu(String key){ static NO_LOCK; static Codec CODEC; boolean unlocksWith(ItemStack); void addToTag(CompoundTag); static fromTag(CompoundTag) }`，`BaseContainerBlockEntity.lockKey:LockCode` 已引用） | — | NSME 4 + NSFE 3 + ASM 2 处 | 按上列签名补齐（行为级可为零值） |
| 9 | `resources/ResourceLocation$Serializer.java` | `class Serializer`（无接口） | `class akr$a implements JsonDeserializer<akr>, JsonSerializer<akr>` | 1 类，但阻断 **主类 snownee.jade.Jade** 初始化 | `implements JsonDeserializer<ResourceLocation>, JsonSerializer<ResourceLocation>`（Gson.registerTypeAdapter 否则 IAE） |
| 10 | 行为级 null 静态量 | `Style$Serializer.CODEC=null`、`CommonComponents.OPTION_ON/OPTION_OFF=null`、`ByteBufCodecs.VECTOR3F=null` 与 `list()/registry()` 返回 null、`StringRepresentable.fromEnum()` 返回 null / `EnumCodec.fieldOf()` 返回 null、`Items.SHEARS=null`、`BuiltInRegistries.FLUID=null` | 真实均为真实 Codec/常量对象 | NPE 12（含派生 EIIE 10） | Codec 类可用真 DataFixerUpper 对象（lib/datafixerupper.jar）构造；StreamCodec 接口可用 Proxy；Items/Registries 需生成器层面的"常量非 null"策略（超本轮范围） |
| 11 | 外部闭包 | `mezz/jei/api/IModPlugin`（JEICompat）、`com/mojang/text2speech/Narrator`（WailaTickHandler） | — | CNFE 2 | JEI jar 同舱 stage（R6-11 deps 机制）；text2speech-1.17.9.jar（real_client/1.21.1/libraries）纳入 harness extras |

### 4. NSME 桥判定（为何 NsmeBridgeFabricMember 无可修缺口）

用 `NsmeBridgeFabricMember.resolveDiagnostic` 对 6 条 Jade NSME/NSFE 原文逐一解析（Sa615NsmeProbe）：

```
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  METHOD net/minecraft/resources/ResourceLocation.withDefaultNamespace(Ljava/lang/String;)...
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  METHOD net/minecraft/network/FriendlyByteBuf.writeBlockHitResult(...)
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  METHOD net/minecraft/network/FriendlyByteBuf.readBlockHitResult()...
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  METHOD net/minecraft/core/DefaultedRegistry.byNameCodec()...
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  FIELD  net/minecraft/resources/ResourceLocation.STREAM_CODEC ...
MOJMAP_MEMBER_ON_OBF_OWNER  plan=no bridge resolved  FIELD  net/minecraft/resources/ResourceLocation.CODEC ...
```

分类落入 MOJMAP_MEMBER_ON_OBF_OWNER 是因为名字是 mojmap 形；但 owner 已是 mojmap **桩类**（舱内由桩解析，非 obf 宿主类），
链 B 的 `host.mojmapOf(owner)` 对非 obf owner 必 miss → "none"。即使补反向查找（mojmap owner → obf 类 → obf 成员），桥的反射重试
作用在**桩实例**上（`net.minecraft.resources.ResourceLocation` 桩对象 ≠ 宿主 `akr` 实例），必然类型不匹配。
**正确修法只能是桩侧补成员（REQUESTS #8）**，故本桥不改。

### 5. overlay 逐层剥离（仓库外临时副本，验证修复清单的充分性）

| 视图 | ok | VE | ICCE | InstE | NSME | NSFE | NPE | EIIE | CNFE | IAE |
|---|---|---|---|---|---|---|---|---|---|---|
| 基线（仓库桩） | 263 | 13 | 2 | 5 | 4 | 3 | 5 | 10 | 2 | 1 |
| overlay L1（#1/#2/#3/#5/#6/#7/#8/#10 部分） | 281 | 0 | 2* | 0 | 2 | 0 | 8 | 12 | 2 | 1 |
| overlay L2（+ #2b MutableComponent 纠正、byNameCodec、readBlockHitResult） | 282 | 0 | 0 | 0 | 0 | 0 | 10 | 11 | 2 | 1 |
| overlay L3（+ #9 Serializer implements） | **284** | **0** | **0** | **0** | **0** | **0** | 12 | 10 | 2 | 0 |

\*L1 的 ICCE 是我自己把 MutableComponent 误转 interface 造成的，反向验证了 #2b 的"保持 class"结论。
ASM 穷举在 L3 视图：`classesWithErrors=2`，均为外部 CNFE（JEI / jade.test.ExamplePlugin），**可赋值性错误 0**。

## CHANGES

无（授权文件 NsmeBridgeFabricMember.java 未改；理由见 §4）。编译：全树 7824 文件 javac EXIT=0（/home/z/sa6_15/classes）。
冒烟复跑：基线 / overlay 三轮探针日志见 /home/z/sa6_15/link.log、link_overlay{,2,3,4}.log、asm.log。

## REQUESTS

1. **world/phys/HitResult + BlockHitResult（归属两桩的代理）**：HitResult → `public abstract class HitResult`（去 `extends BlockHitResult`；
   真实成员 `protected final Vec3 location`、`protected HitResult(Vec3)`、`getLocation()`、`distanceTo(Entity)` 已有、`abstract HitResult$Type getType()`），
   `BlockHitResult extends HitResult`（(Vec3,Direction,BlockPos,boolean) 构造器 `super(p0)`；桩多出的无参构造器 `super(null)` 或删除）。消除 CommonProxy/ClientProxy/HarvestToolProvider/RayTracing 的 VerifyError（= harness 首见错误）。
2. **network/chat/FormattedText + Component + MutableComponent（归属代理，三文件同批）**：FormattedText → `public interface FormattedText`
   （既有静态成员保留）；`Component extends com.mojang.brigadier.Message, FormattedText`；MutableComponent **保持 class**，仅去掉 `extends FormattedText`。
   注意 Component 被 111 个 Jade 类引用，是 8 个 VerifyError 的共同根因，优先级与 #1 同级。
3. **ReportedException extends RuntimeException**（1 行）；**getReport()/getCause() 可后补**。
4. **AbstractWidget/EditBox 反向边纠正**：`EditBox extends AbstractWidget implements …`，AbstractWidget 去掉 `extends EditBox`
   （AbstractSliderButton/CycleButton/Button 三类已 extends AbstractWidget，无需动）。
5. **CustomPacketPayload.Type → record**：`record Type<T extends CustomPacketPayload>(ResourceLocation id)`（Provider 接口不动）。
6. **ByteBufCodecs / DefaultedRegistry class → interface**（ByteBufCodecs 成员已全 static；DefaultedRegistry 5 个实例方法加 `default`）。
7. **成员/缺类补齐**：`ResourceLocation.{withDefaultNamespace(String), CODEC, STREAM_CODEC, withPrefix, withSuffix, withPath}`、
   `FriendlyByteBuf.{writeBlockHitResult, readBlockHitResult}`、`Registry.byNameCodec()`、新建 `world/LockCode.java`（record，签名见 §3 #8）。
8. **ResourceLocation$Serializer implements JsonDeserializer/JsonSerializer**——阻断主类 `snownee.jade.Jade` 的 `<clinit>`，1 行声明 + 2 个方法。
9. **行为级 null 静态量策略（StubGenerator 层）**：Codec 族可用真 DataFixerUpper 对象（`Codec.STRING` 等）、StreamCodec 接口可用动态 Proxy，
   `Items.*`/`BuiltInRegistries.*` 为 null 则需生成器"常量非 null"规则；否则 #1~#8 修完后 Jade 仍停在 WailaConfig/ShearsToolHandler 的 NPE。
10. **外部闭包**：JEI jar 同舱 stage（R6-11 deps 机制可覆盖）；`com.mojang.text2speech` 库纳入 harness extras。
11. 复验建议：#1~#8 落地后重跑 dual_end 1.21.1 client/05（Jade 槽），预期 `negativeGateHit` 中 VerifyError 消失、
    `verdict` 从 `CONSTRUCT_FAILED(CLASS_LOAD)` 推进到 `CONSTRUCT` 之后；若出现 ICCE，优先核对 #2b（MutableComponent 必须 class）与 #6。
12. 工具沉淀：探针 `Sa615JadeProbe`（link/asm/assign 三模式）可泛化为"mod jar × 桩树 全类链接体检"门禁，用于其它 CLIENT_FAIL 槽（Botania/EssentialsX）。
