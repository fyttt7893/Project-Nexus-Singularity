# Round 1 — SA-1.7 Bukkit 深层 API 行为级补全

## STATUS
DONE — 仅改动 `src/org/bukkit/**`（29 个文件，全部含中文沙箱语义注释，无 TODO/空方法体）。
编译通过；行为自检 70 项断言 ALL OK；全仓 7788 文件回归编译通过（类→接口形态修正零破坏）。

## STATS

| 指标 | 补前 | 补后 | 增量 |
| --- | --- | --- | --- |
| `src/org/bukkit` .java 文件 | 1058 | 1058 | 0 |
| 接口 / 类 / 枚举（源码声明口径） | 86 / 908 / 61 | 89 / 905 / 61 | +3 接口（形态修正） |
| 编译产物 class 数（含匿名/嵌套） | 2447 | 2460 | +13 |
| 方法数（`javap -p` 口径，含构造器） | **15989** | **16105** | **+116** |

覆盖抽查（重型插件常用面，均已非空/行为化）：`Server.getScheduler/getPluginManager/
getOnlinePlayers/getPlayer(UUID)`（既存，实现在 nexus 侧）、`Server.getRegistry(Class)`
（新增）、`World.getChunkAt/getBlockAt`（null → 有状态实例）、`BlockData`（既存 R1-7 行为化，
本轮经 `Block#getBlockData` 打通）、`Particle`（15 → 74 常量 + 真实 dataType）、
`AttributeInstance`（null/0 → 状态舱）、`Registry`（空类 → 接口 + 真实常量池）。

## CHANGES

### 1. org.bukkit.Registry：class → 接口 + 真实常量池（本轮核心）
- **形态修正**：原为 `public class Registry`（StubGenerator 生成），真实 Bukkit 为
  `interface Registry<T extends Keyed> extends Iterable<T>`。插件字节码对 Registry 成员的
  调用一律是 `invokeinterface`，运行期解析到类形态会直接 **ICCE**；反射
  `getDeclaredMethods()` 解析签名时同样拿到"class 而非 interface"的错误形态。现定为接口。
- **接口面补全**（真实成员全集）：`get(NamespacedKey)`、`get(net.kyori.adventure.key.Key)`、
  `getOrThrow(NamespacedKey/Key)`（未命中抛 `NoSuchElementException`，不伪造占位对象）、
  `iterator/forEach/stream/spliterator/keyStream/keySet`、`@Deprecated register`（冻结语义：
  静默忽略并返原值，不让"已废弃写路径"打断插件启动）。
- **真实常量池**：新增内部承载 `Registry.SimpleRegistry`（`LinkedHashMap` 保序）+ 
  `Registry.Lookup`（类型 → 注册表静态映射，初始化一次）。填充 13 个注册表：
  `ART/ATTRIBUTE/BIOME/EFFECT/ENCHANTMENT/ENTITY_TYPE/INSTRUMENT/MATERIAL/PARTICLE_TYPE/
  SOUNDS/SOUND_EVENT`（真实 values()）；`BANNER_PATTERN/WOLF_VARIANT/FLUID/GAME_EVENT/
  GAME_RULE/DAMAGE_TYPE/ITEM/TRIM_MATERIAL/TRIM_PATTERN/STRUCTURE_TYPE/JUKEBOX_SONG`
  为"本树无常量池"的**空注册表**（遍历/流/键集合安全，不返 null、不伪造键）。
  自检：`Registry.MATERIAL.size=2307`、`ATTRIBUTE.get(minecraft:generic.max_health)` 命中、
  `EFFECT.size=40`、`getOrThrow` 抛异常、`lookup(未知类型)` 空注册表。
- 桥接：`Server#getRegistry(Class)`、`Bukkit.getRegistry(Class)`（静态门面，未绑定 Server 时
  直接走静态常量池）。

### 2. org.bukkit.attribute.AttributeInstance：null/0 → 状态舱
- `getModifiers()` 由 **null → 空集合**（插件普遍直接遍历/stream）；`getValue()` 由恒 0 →
  **vanilla 合成算法**（基值 + ADD_NUMBER 加算 + MULTIPLY_SCALAR_1 乘算）。
- 新增成员：`getModifier(Key)`、`removeModifier(Key)`（既有）、`addTransientModifier` 语义化。
- 新增内部承载 `AttributeInstance.Holder`（per-实体 WeakHashMap 状态舱，同实体同属性恒同一
  实例 → `setBaseValue` 后 `getValue` 可读回）+ `SimpleAttributeInstance`（真实基值/修饰器表，
  vanilla 默认基值表：MAX_HEALTH=20、FOLLOW_RANGE=32、MOVEMENT_SPEED=0.25、ATTACK_SPEED=4 …）。
- `Attributable` **class → interface**（同 ICCE 理由，全树无外部引用，零破坏），
  `getAttribute` 由返 null → 状态舱派发；`LivingEntity#getAttribute`、`Player#getAttribute`
  同样接入状态舱（Player 侧原为返 null）。
- `Attribute` 补 `getKey()` 真实键（原 implements Keyed 但无实现 → 返 null，插件拿键作配置
  键即 NPE）+ 补齐 16 个 1.20.5+/1.21 属性常量（GENERIC_GRAVITY/GENERIC_SCALE/
  GENERIC_MAX_ABSORPTION/GENERIC_STEP_HEIGHT/PLAYER_BLOCK_INTERACTION_RANGE …）。

### 3. org.bukkit.potion.PotionEffectType：值缓存
- 40 个常量全部装上**真实 legacy id（1..40）+ 真实注册名 + 真实 NamespacedKey**
  （原为 `new PotionEffectType()`：id=0/name=null/key=null）。
- 值缓存入口：`values()`（40 项只读数组拷贝）、`getById(int)`（id 索引表）、
  `getByName(String)`（注册名/大写常量名双索引，大小写不敏感）。
- 新增行为面：`isInstant()`（治疗/伤害两类）、`getCategory()`+嵌套枚举 `Category`
  （BENEFICIAL/HARMFUL/NEUTRAL + vanilla 分类表）、`getColor()`、`getDurationModifier()`、
  `createEffect(duration,amplifier)` → **真实 PotionEffect 实例**（原返 null）、
  `equals/hashCode/toString`。
- `PotionEffect` 状态化：6 个字段真实持久化（原构造器只记探针，getter 恒 0/null）；
  `serialize()` 输出真实键值表（type/duration/amplifier/ambient/particles/icon），
  `Map` 构造容错还原（往返自检通过）；新增 `isAmbient/hasParticles/isShowIcon/apply`。

### 4. org.bukkit.entity.Player：adventure 面（Paper 真实形态）
- `Player extends HumanEntity, CommandSender, net.kyori.adventure.audience.Audience`——
  Paper 编译的插件对 `sendActionBar(Component)/sendMessage(Component)/showTitle(Title)`
  的调用为 `invokeinterface`，缺该超型即 **NSME**。Audience 全成员为 default
  （无新增抽象方法，现有实现类零改动；`CraftPlayer` 等不受影响）。
- 显式声明并沙箱化：`sendActionBar(Component)`、`sendActionBar(ComponentLike)`（null 抛 NPE，
  与 adventure 契约一致）、`sendMessage(Component)`——隔离舱无客户端会话，**静默丢弃**
  （不伪造失败，避免插件中断消息流程），均记录 BehaviorProbe。
- 顺带修行为断裂：`addPotionEffect/hasPotionEffect/removePotionEffect` 由"恒 false/no-op"
  改为 LivingEntity 同状态舱（add→has 往返成立）；新增 `getActivePotionEffects()`
  （树内原缺失 → EssentialsX/MythicMobs/mcMMO 调用即 NSME），返只读真实快照。

### 5. Server / Bukkit 深层面补齐
- `Server#getRegistry(Class)`（见 §1）、`getWorld(String)`、`getWorld(UUID)`、
  `getAdvancement(NamespacedKey)`（无进度数据面 → null，真实契约）、
  `getBanList(BanList.Type)`、`getScoreboardManager()`。
- `getBanList` 返回**有状态**列表（每类型独立记录表，内存不落盘）：
  `addBan → isBanned → getBanEntry → getBanEntries → pardon` 全链真实往返（自检通过）。
- `Bukkit.getRegistry(Class)` 静态门面（与 Server 同构）。

### 6. org.bukkit.World：getChunkAt / getBlockAt 由 null → 有状态轻量实例
- `getBlockAt(x,y,z)`：坐标/世界/`Location`/`getRelative`/`getChunk` 全部真实，
  `getType()=AIR`、`getBlockData()=BlockData(AIR)`、`getBiome()=PLAINS`（隔离舱无方块状态层，
  "空方块"语义）。原返 null 使 WorldEdit/CoreProtect 的
  `getBlockAt(...).getType()` 直接 NPE。
- `getChunkAt(x,z)`：区块坐标/归属世界真实，`getBlock(localX,y,localZ)` 按
  `(chunk<<4)+(local&0xF)` 转世界坐标后派发（与真实 CraftChunk 语义一致）。

### 7. Keyed 与常量覆盖（缺常量 = 插件 getstatic 直接 NoSuchFieldError）
- 新增 `implements Keyed` + 真实 `getKey()`：`Material`、`Sound`、`Particle`、
  `EntityType`、`Enchantment`、`Instrument`、`Art`、`Biome`（原全部返 null → 插件拿键即 NPE）。
- `Particle`：15 → **74** 常量（CLOUD/FLAME/CRIT/NOTE/TOTEM/GUST/SNOWFLAKE/… +
  1.20.5+/1.21 新增）；`getDataType()` 由恒 null → 真实映射
  （DUST→DustOptions、DUST_COLOR_TRANSITION→DustTransition、BLOCK→BlockData、
  ITEM→ItemStack、其余 `Void.class`，插件 `== Void.class` 判定恢复成立）。
- `Biome`：2 → **64** 常量（FOREST/DESERT/CHERRY_GROVE/…）；`toString()` 由 null → 常量名。
- `EntityType`：137 → **152** 常量（BOAT/CHEST_BOAT/ENDER_CRYSTAL/LIGHTNING/MARKER/…）；
  `getName()`/`toString()`/`translationKey()` 由 null → 真实值（`entity.minecraft.<id>`）；
  `isAlive()` 由恒 false → 非生物黑名单判定；`isSpawnable()` 由恒 false → 除 PLAYER/UNKNOWN
  为 true；`fromName(String)` 由恒 null → 大小写不敏感查表；
  `getEntityClass()` 由 null → `Entity.class` 兜底（避免 `isAssignableFrom` NPE）。

### 8. toString() 返回 null 的系统性修复（9 处）
`GameMode`、`Difficulty`、`WeatherType`、`MapView$Scale`、`Villager$Profession`、
`Axolotl$Variant`、`SpawnCategory`、`InventoryType`、`EntityType` 的 `toString()` 原返 null
——插件日志/字符串拼接会出现 `"gm=null"`，且 `String.valueOf` 语义异常。现统一返回真实
常量名/枚举名。

### 9. BanList / BanEntry / ScoreboardManager
- `BanList`：补真实嵌套枚举 `BanList.Type`（NAME/IP/PROFILE，二进制名
  `org/bukkit/BanList$Type`，缺失即 CNCFE）；`getBanEntries()` 由 null → 空集合。
- `BanEntry`：由"三个恒 null getter"→ 真实值对象（target/reason/expiration/source 可读写 +
  `getSource()` 默认 "server" + `save()` no-op + `hasExpired()`）。
- `ScoreboardManager`：**class → interface**（ICCE 同理）+ 补 `getNewScoreboard()`，
  两个 getter 均返轻量 `Scoreboard` 实例（原 `getMainScoreboard()` 返 null）。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_7_classes \
  $(find src/org/bukkit -name '*.java')
```
结果：**COMPILE_OK**（exit 0，仅既存 unchecked/deprecation note；产物 2460 class）。

附加验证（均在 /tmp，不跑真实游戏、不做 git 操作）：
1. 全仓回归编译：`$(find src -name '*.java')`（7788 文件）→ exit 0，无 error
   （证明 `Attributable`/`ScoreboardManager`/`Registry` 的 class→interface 形态修正
   对 nexus/net.minecraft 侧零破坏）。
2. 行为自检（70 项断言，ALL OK）：Registry 接口性与 13 个注册表装载/查找/遍历/异常契约；
   PotionEffectType 值缓存与 createEffect/serialize 往返；AttributeInstance 状态舱与修饰器
   合成（20→30→35）；World.getBlockAt/getChunkAt 坐标往返（chunk(6,-2).getBlock(4,64,3)
   → 世界坐标 100,64,-29）；
   Particle/Biome/Material/EntityType/Enchantment 键面；Server.getRegistry/getBanList 全链；
   ScoreboardManager/Bukkit.getRegistry 静态门面。
3. 运行期依赖确认：`net.kyori.adventure` 族已由 `NexusAgent.KERNEL_LIBS` 挂载、
   `NexusClassLoader` 保留前缀委派（`dist/lib` 六件齐全），`Player extends Audience` 不会 CNCFE。

## REQUESTS
- 无阻塞。
- 建议后续（非本任务文件）：
  1. `nexus` 侧 `Player`/`LivingEntity` 运行时实现若自行覆写 `getAttribute`，应改为委派
     `AttributeInstance.Holder.of(this, attr)`，避免与内核状态舱双写不一致；
  2. `Registry.GAME_EVENT/GAME_RULE/DAMAGE_TYPE/ITEM` 等"空注册表"后续若在树内补出对应
     常量类（`GameEvent` 键名、`ItemType`、`StructureType`），只需在 `Registry.Lookup` 与
     常量字段处各加一行装载；
  3. `World.getBlockAt` 目前材质恒 AIR——若后续接入宿主方块状态层，仅需替换该匿名
     `Block#getType/getBlockData` 两处返回。
