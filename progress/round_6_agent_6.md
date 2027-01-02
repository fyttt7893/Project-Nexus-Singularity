# Round 6 · SA-6.6 — BuiltInRegistries.PLACEMENT_MODIFIER_TYPE 缺口补齐 + FarmersDelight 剩余链冒烟

## STATUS
DONE（两处桩根修 + 编译 + 纯净 JVM 复现/修后冒烟，1.21.1 与 1.20.1 两条 FD 链的 NSFE 均消失）。
改动文件（仅领地内两处）：
- `src/net/minecraft/core/registries/BuiltInRegistries.java`（46 → 153 个 public static 字段）
- `src/net/minecraft/world/level/levelgen/placement/PlacementModifierType.java`（class → 真实形状的泛型接口）

纪律：未改其它 net/minecraft、net/neoforged 文件；无手写 ASM；未 git 操作；未启动游戏；全部编译/冒烟在 /tmp/sa6_6_classes、/tmp/sa6_6 隔离目录完成，未写共享 build/。
注：`dist/nexus-loader-fat.jar`（09:18）仍是旧桩，冒烟以「/tmp/sa6_6_classes 前置 + fat 解包」验证；共享产物需重建后才生效。

## CHANGES
### 1. BuiltInRegistries.java（审计源：1.21.1 client mappings `BuiltInRegistries -> lt` + `javap -p client-1.21.1.jar lt`）
真实 `lt` 字面：3 个 private static（LOGGER `aB` / LOADERS `aC` / WRITABLE_REGISTRY `aD`）+ 79 个 `public static final` 注册表字段（`a`..`aA`）。
原桩只有 23 个 Mojang 名 + 19 个 1.20.1 SRG 名 + `e`/`f`（RegistryBlocks），**PLACEMENT_MODIFIER_TYPE 缺席**。现按三段并集补齐：
| 段 | 数量 | 说明 |
|---|---|---|
| [1.21.1] Mojang 名 | 79 | 全部 public 注册表字段，声明序 = `lt` 的 a..aA；新增行行尾标注 1.21.1 obf 名 |
| [1.20.4 / 24w06a] 1.21.1 已移除名 | 4 | BANNER_PATTERN、DECORATED_POT_PATTERNS、ENCHANTMENT（Registry）、PAINTING_VARIANT（DefaultedRegistry） |
| [1.20.1] Forge SRG 运行期名 | 68 | `mcp_config_1.20.1.zip!config/joined.tsrg`（jb=C_256712_）× `1.20.1_client_mappings`，含 `f_256986_`（= PLACEMENT_MODIFIER_TYPE，FD-1.20.1 实证引用）、`f_256779_` ROOT_REGISTRY_NAME；原 19 个 f_ 名全部与 1.20.1 表一致（并入本段，声明类型不变） |
| [legacy] 原样保留 | 2 | `e`/`f`（RegistryBlocks）；原 46 个字段名+声明类型逐一断言保留 |

关键设计点：
- **声明类型必须按真实类取 DefaultedRegistry / Registry**（不能统一写 Registry）：JVM 字段解析按「名+描述符」，1.21.1 mod 对 `BLOCK`/`ITEM`/`ENTITY_TYPE`/`FLUID`/`GAME_EVENT`/`CHUNK_STATUS`/`MEMORY_MODULE_TYPE`/`SENSOR_TYPE`/`VILLAGER_*` 的 getstatic 描述符是 `Lnet/minecraft/core/DefaultedRegistry;`，写成 Registry 会 NSFE。
- 脚本化校验：79/79 个 1.21.1 字段「Mojang 名 ↔ obf 名 ↔ jh/jz 描述符 ↔ 桩声明类型」零不一致（`/home/z/sa6_6_scratch/gen_bir.py` 生成 + 断言）。
- 字段保持 `public static`（非 final）：链接不看 final；`HostFieldBridge.putStatic` 的反射写路径对 final static 不可写（代码注释已自述）。
- 3 个 private static 按生成器口径不收录（mod 字节码无法合法引用）。
- 已知跨版本冲突：`POTION` 在 1.20.4 为 DefaultedRegistry、1.21.1 为 Registry（同名不同描述符），桩取 1.21.1；1.20.4 mod 若以 Mojang 名引用 POTION 仍会 NSFE（1.20.4 NeoForge 运行期 = 官方名，属真实跨版本差异，已注释）。
- 文件头补「SA-6.6 审计面」说明，提醒重跑 StubGenerator 时保留三段。

### 2. PlacementModifierType.java
原为生成器误判的 `public class PlacementModifierType {}`（无成员）。真实 1.21.1（mappings `-> eiz`，`javap eiz`）：
`public interface PlacementModifierType<P extends PlacementModifier> { 16× static final 常量 a..p; MapCodec<P> codec(); }`。
改为接口 + `com.mojang.serialization.MapCodec<T> codec()`（编译期自 lib/datafixerupper.jar 解析）+ 16 个常量（BLOCK_PREDICATE_FILTER … FIXED_PLACEMENT，桩口径置 null）。
理由：保持 class 会让 mod 的 `invokeinterface PlacementModifierType.codec()` 直接 NSME，且 mod 侧 `implements PlacementModifierType`（lambda 目标/自定义类型）触发 IncompatibleClassChangeError。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa6_6_classes src/net/minecraft/core/registries/BuiltInRegistries.java \
  src/net/minecraft/world/level/levelgen/placement/PlacementModifierType.java
```
→ exit 0，产出 20 个 class（含 sourcepath 带入的 Registry/DefaultedRegistry/ResourceKey/PlacementModifier 等）。
`javap -p` 复核：`BuiltInRegistries` 153 个 `public static` 字段；`PlacementModifierType` 为 interface，16 常量 + `codec()` + `static {}`。

## SMOKE（SA-5.3 冒烟 main 复刻：真实 `NexusClassLoader(FD.jar)` → `predefineInto` → 反射 `(IEventBus, ModContainer)` 构造）
类路径：`/tmp/sa6_6_smoke : [/tmp/sa6_6_classes] : /tmp/sa6_6/fatx : lib/*`（fatx = fat jar 解包并**删除 org/apache/logging/log4j**（202 个影子类，与 SA-5.3「去 log4j」同口径；否则 FD `FarmersDelight.<clinit>` 的 `LogManager.getLogger` 先于目标缺口炸 `UnsupportedOperationException: No class provided`），log4j-api 取 lib 2.22.1）。
**1.21.1（FarmersDelight-1.21.1-1.3.4.jar）**
- 修前（fatx 旧桩，/tmp/sa6_6/smoke_before.txt）：
  `PREDEFINED=2`（defineList / registerComponentType 种子命中，SA-5.3 链在位）→
  `ROOT-CAUSE java.lang.NoSuchFieldError: Class net.minecraft.core.registries.BuiltInRegistries does not have member field 'net.minecraft.core.Registry PLACEMENT_MODIFIER_TYPE'` @ `ModPlacementModifiers.<clinit>(ModPlacementModifiers.java:15)` ← `FarmersDelight.<init>(:50)`
- 修后（/tmp/sa6_6_classes 前置，/tmp/sa6_6/smoke_after.txt）：
  `NoSuchFieldError` 计数 = 0；构造推进到同位置的下一缺口：
  ```
  ROOT-CAUSE java.lang.NoSuchMethodError: 'net.minecraft.resources.ResourceKey net.minecraft.core.Registry.key()'
      at nexus-isolated//vectorwing.farmersdelight.common.registry.ModPlacementModifiers.<clinit>(ModPlacementModifiers.java:15)
      at nexus-isolated//vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:50)
  ```
  （字节码：`getstatic BuiltInRegistries.PLACEMENT_MODIFIER_TYPE:Lnet/minecraft/core/Registry;` 已解析成功，紧随 `invokeinterface Registry.key()` 断链。）
**1.20.1（FarmersDelight-1.20.1-1.3.4.jar，reobf SRG）** `ModPlacementModifiers.<clinit>`：
- 修前：`NoSuchFieldError ... 'net.minecraft.core.Registry f_256986_'` @ :14
- 修后：字段解析通过 → `NoSuchMethodError: 'net.minecraft.resources.ResourceKey net.minecraft.core.Registry.m_123023_()'`（= key() 的 1.20.1 SRG 名）@ :14

断言：**PLACEMENT_MODIFIER_TYPE NSFE 消失（1.21.1 与 1.20.1 两条链）**；defineList/registerComponentType 消解状态保持。

## REQUESTS
1. **【Registry 桩 owner】`src/net/minecraft/core/Registry.java` 是手工「不透明标记接口」（0 方法）**，现成为 FD 构造链的硬阻塞：`NoSuchMethodError Registry.key()`（1.21.1）/ `Registry.m_123023_()`（1.20.1 SRG）。FD-1.21.1 全 jar 对 `Registry` 的实际需求面（javap 统计）：`key()`、`get(ResourceLocation)`、`getOptional(ResourceLocation)`、`getHolder(ResourceKey)`、`getHolderOrThrow(ResourceKey)`、`getResourceKey(Object)`、`getKey(Object)`；真实 1.21.1 接口共 ~33 个抽象方法（mappings `Registry -> jz`，含 getKey/getResourceKey/getId/get/registrationInfo/registryLifecycle/keySet/entrySet/registryKeySet/containsKey×2/freeze/getHolder×3/getTag/getOrCreateTag/holders/holderOwner/asLookup…）。建议按真实签名补齐（擦除后描述符：`key()Ljava/lang/Object;`→`ResourceKey`、`get(Lnet/minecraft/resources/ResourceLocation;)Ljava/lang/Object;` 等）。
2. **【BuiltInRegistries 领地 · 下一步】** `Registry.key()` 补齐后，桩字段仍为 `null` → 同位置转为 `NullPointerException`。可选方案：在本文件用 `MappedRegistry` 实例初始化各字段（需 `MappedRegistry` 桩可用构造器 + `ResourceKey.createRegistryKey`），使 `key()` 返回真实 `ResourceKey`，让 `DeferredRegister.create(ResourceKey, String)` 链继续；需 Registry owner 先落 #1。
3. **【构建】** `dist/nexus-loader-fat.jar` 仍是旧桩（无 PLACEMENT_MODIFIER_TYPE、PlacementModifierType 为 class），且影子 log4j-api（202 类）在纯净 JVM 冒烟中先于目标缺口炸 `LogManager.callerClass` 异常；建议重建 fat 时排除 `org/apache/logging/log4j`（或与 lib 2.22.1 对齐）。
4. **【StubGenerator】** `net.minecraft.world.level.levelgen.placement.PlacementModifierType` 被判为 `class (kind=2, ctors=0, methods=0)`，实为泛型接口；`BuiltInRegistries` 的「146 jar 引用面」不含未被样本引用的真实字段（PLACEMENT_MODIFIER_TYPE 等 56 个），重跑生成器会回退——文件头已标注三段必须保留，建议生成器改读 mappings 全集。
