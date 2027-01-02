# Round 4 — Agent 4（SA-4.4）Botania API 桩 ICCE 根修

- 日期：Round 4
- 名下文件：`src/vazkii/botania/**`（全部为本次新建，26 个源文件；未做任何 git 操作；未启动游戏；未手写 ASM 改 net/minecraft 类）
- JDK：`/home/z/my-project/tools/jdk21`
- 真实 jar：`data/component_pool/Botania-1.20.1-457-FORGE.jar`（1372 类）
- 宿主：1.21.1（`versions/1.21.1/server-1.21.1.jar` bundler 内层 jar）
- 冒烟脚本：`/home/z/sa44_smoke/Sa44Smoke.java`（仓库外）；输出 `/home/z/sa44_smoke/smoke_exact.out`

## STATUS

DONE_WITH_REQUESTS —— 桩形态按真实字节码落地（26 类，kind/成员面与真实 jar 全量一致，规定命令编译 EXIT=0，冒烟 28/28 PASS）。
**关键结论（与任务前提不同）**：仓库里**原本不存在任何 `vazkii.botania` 桩**（`find src -path '*vazkii*'` 为空、`dist/nexus-loader*.jar` 无 `vazkii/` 条目），因此本次双端实测的
`IncompatibleClassChangeError: class vazkii.botania.api.BotaniaAPI$2 can not implement csg` **不是桩形态错误造成的**，而是跨版本语义变化：
1.20.1 `net.minecraft.world.item.ArmorMaterial` 是 **interface**，1.21.1 宿主同名类 `csg` 已是 **`public final class csg extends java.lang.Record`**。
本代理名下文件无法修改翻译管线，根修请求见 REQUESTS #1。

## ROOT-CAUSE（证据）

### 1. 实测诊断（`results/dual_end/dual_1.21.1.json` mods[idx=1] Botania）

```
load failed at CONSTRUCT [CLASS_NOT_FOUND]: ... java.lang.IncompatibleClassChangeError: class vazkii.botania.api.BotaniaAPI$2
can not implement csg, because it is not an interface (csg is in unnamed module of loader java.net.URLClassLoader @1b0e81b3)
| nexus-kernel//nexus.forge.ForgeKernel.constructMod(ForgeKernel.java:299)
| ... <- java.lang.NoClassDefFoundError: vazkii/botania/api/BotaniaAPI$2
| nexus-probe-botania//vazkii.botania.forge.ForgeCommonInitializer.coreInit(ForgeCommonInitializer.java:182)
```

### 2. 真实 Botania 字节码（`javap -cp data/component_pool/Botania-1.20.1-457-FORGE.jar`）

| 类 | 真实形态 | 备注 |
|---|---|---|
| `vazkii.botania.api.BotaniaAPI` | **`public interface`** | 实现者：匿名 `BotaniaAPI$1`、`vazkii.botania.common.impl.BotaniaAPIImpl`（`public class ... implements BotaniaAPI`） |
| `BotaniaAPI$1` | `class`（包私有，非 synthetic） `implements vazkii.botania.api.BotaniaAPI` | `ServiceUtil.findService` 的 fallback 实例 |
| `BotaniaAPI$2` | `class`（包私有） **`implements net.minecraft.world.item.ArmorMaterial`** | `DUMMY_ARMOR_MATERIAL`；方法 `m_266425_/m_7366_/m_6646_/m_7344_/m_6230_/m_6082_/m_6651_/m_6649_` |
| `BotaniaAPI$3` | `class`（包私有） `implements net.minecraft.world.item.Tier` | `DUMMY_ITEM_TIER` |
| `BotaniaAPI$ForgeClientInitializer` | **不存在** | Forge 入口是顶层类：`vazkii.botania.forge.ForgeCommonInitializer`（`public class`，服务端）与 `vazkii.botania.forge.client.ForgeClientInitializer`（客户端包），均非 BotaniaAPI 嵌套类 |
| `vazkii.botania.api.BotaniaAPIClient` | `public interface`；嵌套 `$1` 为 `class implements BotaniaAPIClient` | |
| `BotaniaAPI.<clinit>` | `INSTANCE = ServiceUtil.findService(BotaniaAPI.class, () -> new BotaniaAPI$1())`；`DUMMY_ARMOR_MATERIAL = new BotaniaAPI$2()`；`DUMMY_ITEM_TIER = new BotaniaAPI$3()` | 失败链：`ForgeCommonInitializer.coreInit:182` 触发 `BotaniaAPI.<clinit>` → `new BotaniaAPI$2` → ICCE |

### 3. 宿主侧（1.21.1）`csg` / `cwi` 实形

- `data/mappings/1.21.1_server_mappings.txt:60957` `net.minecraft.world.item.ArmorMaterial -> csg:`，且紧随字段 `b..h` + `Codec CODEC` + `<init>(Map,int,Holder,Supplier,List,float,float)` → record。
- 对 bundler 内层 jar 直接 javap 实证：`public final class csg extends java.lang.Record`（**非 interface**）；`cwi`（`net.minecraft.world.item.Tier`）仍是 `public interface cwi`。
- 结论：翻译管线把 `BotaniaAPI$2` 的 `implements net/minecraft/world/item/ArmorMaterial` 正确重映射到宿主 `csg`，但宿主 `csg` 已不是接口 → JVM 定义期 ICCE。同类问题也会在 `BotaniaAPIImpl$ArmorMaterial`（`final class ... implements ArmorMaterial`，enum）上复现，以及所有把 `ArmorMaterial` 当接口调用的 1.20.1 mod（`invokeinterface ArmorMaterial.m_xxx`）。

### 4. 与本代理桩的关系

- 本次新建的桩只在**内核命名空间**（kernel classpath）生效：`NexusClassLoader.loadClass` 对非 parent-first 名（`vazkii.botania.*` 不在 `PARENT_FIRST_PREFIXES`）先读舱内 jar 字节再问父链，因此 Botania 舱内永远用真实 jar 的 `BotaniaAPI*`，桩不会介入、也不会改变现有 ICCE 行为。
- 桩的价值：(a) 其他软依赖 Botania API 的 mod 在 Botania 不在舱内时，`vazkii.botania.api.*` 从 CNFE 变为可解析的行为级接口面（与仓库既有 StubGenerator 桩同一策略）；(b) 形态表成为后续管线修复的对照基线。

## CHANGES（形态修正/新建表 —— 全部 `src/vazkii/botania/`）

| # | 文件 | 真实形态（javap） | 桩形态 | 成员面 |
|---|---|---|---|---|
| 1 | `api/BotaniaAPI.java` | `public interface` | `public interface` ✅ | 6 static 字段（MODID="botania"、GOG_MODID="gardenofglass"、LOGGER、INSTANCE、DUMMY_ARMOR_MATERIAL、DUMMY_ITEM_TIER）+ `static instance()` + 20 default（签名逐字照抄；体=常量/空集合/no-op，与真实 default 体一致） |
| 2 | `api/BotaniaAPI$1.java` | `class implements BotaniaAPI` | 同 ✅ | 包私有无参构造 |
| 3 | `api/BotaniaAPI$2.java` | `class implements net.minecraft.world.item.ArmorMaterial` | 同 ✅ | 8 个 SRG 方法名照抄；在内核命名空间解析到内核 `ArmorMaterial` 桩（interface），不触发 ICCE |
| 4 | `api/BotaniaAPI$3.java` | `class implements net.minecraft.world.item.Tier` | 同 ✅ | 6 个 SRG 方法名照抄 |
| 5 | `api/BotaniaAPIClient.java` | `public interface` | 同 ✅ | INSTANCE / `instance()` / 4 default |
| 6 | `api/BotaniaAPIClient$1.java` | `class implements BotaniaAPIClient` | 同 ✅ | |
| 7 | `api/ServiceUtil.java` | `public class`（非 final） | 同 ✅ | `public static <T> T findService(Class<T>, Supplier<T>)`，ServiceLoader 优先、异常/无 provider 回退 |
| 8 | `api/brew/Brew.java` | `public class` | 同 ✅ | 2 ctor + 10 公共方法照抄 |
| 9 | `api/block/FloatingFlower.java` | `public interface` | 同 ✅ | 5 abstract |
| 10 | `api/block/FloatingFlower$IslandType.java` | `public class`（非 enum，注册表型） | 同 ✅ | registry Map + 10 常量 + `ctor(String)` + `ofType(String)` + `toString()` |
| 11 | `api/configdata/ConfigDataManager.java` | `public interface extends PreparableReloadListener` | 同 ✅ | 1 abstract |
| 12 | `api/configdata/LooniumStructureConfiguration.java` | `public class` | 同（**最小面**） | 常量 DEFAULT_COST=35000 / DEFAULT_MAX_NEARBY_MOBS=10 / DEFAULT_CONFIG_ID=botania:default + 字段 manaCost/maxNearbyMobs/parent；CODEC/Builder/泛型重字段未复制（深链 WeightedRandomList 等，避免再拉 6+ 类型） |
| 13 | `api/corporea/CorporeaNodeDetector.java` | `public interface` | 同 ✅ | |
| 14 | `api/corporea/CorporeaNode.java` | `public interface` | 同 ✅ | |
| 15 | `api/corporea/CorporeaSpark.java` | `public interface extends vazkii.botania.api.item.SparkEntity` | 同 ✅ | |
| 16 | `api/corporea/CorporeaRequest.java` | `public interface` | 同 ✅ | |
| 17 | `api/corporea/CorporeaRequestMatcher.java` | `public interface extends java.util.function.Predicate<ItemStack>` | 同 ✅ | 真实 `test(Object)` 为编译器桥方法，源码不显式声明（显式声明会与 `Predicate.test` 擦除冲突） |
| 18 | `api/item/SparkEntity.java` | `public interface` | 同 ✅ | 3 abstract + `default Entity entity()` |
| 19 | `api/internal/ManaNetwork.java` | `public interface` | 同 ✅ | |
| 20 | `api/internal/ManaBurst.java` | `public interface`（含 `static final BlockPos NO_SOURCE`） | 同 ✅ | NO_SOURCE 行为级取 `new BlockPos(0,-1,0)` |
| 21 | `api/internal/DummyManaNetwork.java` | `public class implements ManaNetwork`，`public static final instance` | 同 ✅ | 空集合/null/no-op |
| 22 | `api/mana/ManaReceiver.java` | `public interface` | 同 ✅ | |
| 23 | `api/mana/ManaCollector.java` | `public interface extends ManaReceiver` | 同 ✅ | |
| 24 | `api/mana/ManaPool.java` | `public interface extends ManaReceiver` | 同 ✅ | |
| 25 | `api/mana/ManaBlockType.java` | `public final enum`（POOL, COLLECTOR） | `enum` ✅ | |
| 26 | `api/mana/ManaNetworkAction.java` | `public final enum`（REMOVE, ADD） | `enum` ✅ | |

源文件约定：`$` 嵌套二进制名按仓库既有做法用独立顶层源文件（`X$N.java`，同 `src/net/minecraftforge/common/Tags$Biomes.java`）；跨包引用只能写全名 `vazkii.botania.api.block.FloatingFlower$IslandType`（javac 不接受 `import ...FloatingFlower$IslandType`）。

## COMPILE

规定命令（原样）：

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa4_4_classes $(find src/vazkii -name '*.java')
```

- 最终结果：**EXIT=0，0 error**，`/tmp/sa4_4_classes_exact/vazkii/**` 26 个 `.class`。
- 过程记录：中途两次运行因**并发同轮代理**（SA-4.2 LevelReader class→interface 等）的在途修改在 `src/net/minecraft/world/level/Level.java`、`server/level/ServerPlayer.java`、`org/bukkit/craftbukkit/entity/CraftEntity.java` 报错（均非本代理名下文件，未改动）；等待其落地后原命令通过。期间本代理曾用 `src` 的 /tmp 副本（仅副本改 2 行绕过在途冲突）验证自身 26 文件 EXIT=0。

## SMOKE

脚本 `Sa44Smoke`（隔离 `URLClassLoader(parent=platform)`，A 部分真实侧以真实 jar 优先 + 桩 MC 类仅供解析超接口，绝不覆盖 Botania 类）：

```
== A) kind parity (stub vs real Botania-1.20.1-457-FORGE.jar) ==   26/26 OK
vazkii.botania.api.BotaniaAPI            | interface/public  | interface/public  | OK
vazkii.botania.api.BotaniaAPI$1          | class/package     | class/package     | OK
vazkii.botania.api.BotaniaAPI$2          | class/package     | class/package     | OK
vazkii.botania.api.BotaniaAPI$3          | class/package     | class/package     | OK
vazkii.botania.api.BotaniaAPIClient      | interface/public  | interface/public  | OK
vazkii.botania.api.BotaniaAPIClient$1    | class/package     | class/package     | OK
vazkii.botania.api.ServiceUtil           | class/public      | class/public      | OK
vazkii.botania.api.brew.Brew             | class/public      | class/public      | OK
vazkii.botania.api.block.FloatingFlower  | interface/public  | interface/public  | OK
vazkii.botania.api.block.FloatingFlower$IslandType | class/public | class/public   | OK
vazkii.botania.api.configdata.ConfigDataManager | interface/public | interface/public | OK
vazkii.botania.api.configdata.LooniumStructureConfiguration | class/public | class/public | OK
vazkii.botania.api.corporea.CorporeaNodeDetector | interface/public | interface/public | OK
vazkii.botania.api.corporea.CorporeaNode | interface/public | interface/public   | OK
vazkii.botania.api.corporea.CorporeaSpark | interface/public | interface/public    | OK
vazkii.botania.api.corporea.CorporeaRequest | interface/public | interface/public  | OK
vazkii.botania.api.corporea.CorporeaRequestMatcher | interface/public | interface/public | OK
vazkii.botania.api.item.SparkEntity      | interface/public  | interface/public   | OK
vazkii.botania.api.internal.ManaNetwork  | interface/public  | interface/public   | OK
vazkii.botania.api.internal.ManaBurst    | interface/public  | interface/public   | OK
vazkii.botania.api.internal.DummyManaNetwork | class/public  | class/public       | OK
vazkii.botania.api.mana.ManaReceiver     | interface/public  | interface/public   | OK
vazkii.botania.api.mana.ManaCollector    | interface/public  | interface/public   | OK
vazkii.botania.api.mana.ManaPool         | interface/public  | interface/public   | OK
vazkii.botania.api.mana.ManaBlockType    | enum/final/public | enum/final/public  | OK
vazkii.botania.api.mana.ManaNetworkAction | enum/final/public | enum/final/public | OK
（每行比对项：isInterface/isEnum/isRecord/final/public/synthetic + superclass + 接口名列表，全等）

== A2) member-set parity ==
vazkii.botania.api.BotaniaAPI:    real=27 stub=27 missingInStub=[] extraInStub=[] -> OK
vazkii.botania.api.BotaniaAPIClient: real=6 stub=6  missingInStub=[] extraInStub=[] -> OK

== B) stub <clinit> + behavior-level calls (initialize=true) ==   14/14 OK
INSTANCE 非 null 且 isInstance / instance()==INSTANCE / apiVersion()==0 / getPaintableBlocks().isEmpty()
getManasteelArmorMaterial()==DUMMY_ARMOR_MATERIAL / hasSolegnoliaAround(null)==false
getManaNetworkInstance()==DummyManaNetwork.instance / DUMMY_ARMOR_MATERIAL instanceof 内核 ArmorMaterial(interface)
DUMMY_ITEM_TIER instanceof 内核 Tier(interface) / BotaniaAPIClient.instance() 非 null
IslandType.ofType("GRASS")==GRASS / ofType("nope")==null / ServiceUtil.findService 回退 / Brew.getManaCost()==100

SMOKE RESULT: ok=28 bad=0 -> PASS
```

`javap -cp /tmp/sa4_4_classes_exact vazkii.botania.api.BotaniaAPI` → `public interface vazkii.botania.api.BotaniaAPI { ... }`，与真实 jar 首行一致。

## REQUESTS

1. **【根修 · 翻译管线 owner】接口→record 跨版本形态变化（ICCE 真因）**：`net.minecraft.world.item.ArmorMaterial` 1.20.1=interface → 1.21.1=`final class csg extends Record`（Tier=`cwi` 仍为 interface，无此问题）。建议在 `defineThroughPipeline`/重映射阶段（`NexusClassLoader` / `ForgeSrgRemapper`，非本代理名下）增加"接口目标形态变化"守卫：当 mod 类 `implements X` 的重映射目标在宿主解析为非接口时，(a) 从接口表剔除 X 并记录 `INTERFACE_KIND_CHANGE` 诊断（避免 `<clinit>` 期 ICCE 级联成 `NoClassDefFoundError: BotaniaAPI$2` 的误报）；(b) 对 `ArmorMaterial` 这类 1.21.1 record，`BotaniaAPIImpl$ArmorMaterial`/`BotaniaAPI$2` 需要接口→record 适配器（按 record 规范构造参数映射 `m_6646_/m_7366_/m_6624_…` accessor 结果）才能让 Botania 真正过 CONSTRUCT——属于跨版本 API 语义适配，桩层无法替代。
2. **【可选 · 主代理】** 若希望 Botania 软依赖 mod 在 Botania 缺席时也能解析 API 面，可考虑把 `vazkii.botania.api.` 加入 `NexusClassLoader.PARENT_FIRST_PREFIXES`；**不建议**在 Botania 自身舱内这样做（会让桩遮蔽真实 `BotaniaAPIImpl`，语义降级为常量实现）。
3. **【信息】** `LooniumStructureConfiguration` 为最小面（见 CHANGES #12）；若后续有 mod 引用其 `CODEC/builder()`，需按真实字节码补全（牵涉 `WeightedRandomList/LooniumMobSpawnData/StructureSpawnOverride$BoundingBoxType` 等 6+ 类型）。
4. **【信息】** 编译期间观察到的 `Level`/`ServerPlayer`/`CraftEntity` 在途错误属 SA-4.2 等同轮代理，已自行落地；原命令最终 EXIT=0。
