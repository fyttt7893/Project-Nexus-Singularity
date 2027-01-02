# SA-4.2 Round 4 — net/minecraft 桩类层次 VerifyError 根修（Jade / Botania 客户端）

## STATUS
DONE — 两条断裂链已按真实 mojmap 闭合（1.20.4 / 1.21.1 两版 client jar 逐类 javap 核对，两版完全一致）：
`Level → LevelAccessor → LevelReader` 与 `Player → LivingEntity → Entity`。根因是 StubGenerator v9.1 把继承边
**反向/缺失**：`LevelReader` 被生成为 `class LevelReader extends Level`（真实为 interface）、`Entity extends
LivingEntity`（真实相反）。改动仅限声明行（extends/implements）+ 新建 1 个最小接口，所有既有成员（方法体、
BehaviorProbe 留痕、SRG 别名）逐字保留。编译：任务指定 javac 子集 EXIT=0；**全树 7823 文件 javac EXIT=0**
（仅既有 Unsafe 警告）。冒烟：旧桩负对照在纯 JVM 下**逐字复现**两条 VerifyError，新桩在同条件下链接 PASS
（1.21.1 与 1.20.4 两套真实 client classpath 均 PASS）。未 git、未启动游戏、未手写 ASM 改 net/minecraft 类。

## CHANGES（层次修复表）

真实层次依据：`data/mappings/{1.21.1,1.20.4}_client_mappings.txt` 取 obf 名 → 对 `real_client/<v>/client-<v>.jar`
`javap`（两版输出逐行相同）：

```
abstract class Level implements LevelAccessor, AutoCloseable
interface LevelAccessor extends CommonLevelAccessor, LevelTimeAccess
interface CommonLevelAccessor extends EntityGetter, LevelReader, LevelSimulatedRW
interface LevelReader extends BlockAndTintGetter, CollisionGetter, SignalGetter, BiomeManager$NoopBiomeManager
interface WorldGenLevel extends ServerLevelAccessor          (ServerLevelAccessor extends LevelAccessor)
abstract class Entity implements Nameable, EntityAccess, CommandSource, ScoreHolder   (1.21.1 另加 SyncedDataHolder)
abstract class LivingEntity extends Entity implements Attackable
abstract class Player extends LivingEntity
```

| # | 文件 | 修复前（生成器产物） | 修复后 | 真实依据 | 归属 |
|---|---|---|---|---|---|
| 1 | `src/net/minecraft/world/level/LevelReader.java` | `class LevelReader extends Level implements BlockGetter, BlockAndTintGetter, LevelAccessor`（**反向**） | `interface LevelReader extends BlockAndTintGetter, CollisionGetter, LevelHeightAccessor`；8 个既有方法改为 `default`（方法体逐字保留） | interface LevelReader extends BlockAndTintGetter, CollisionGetter, SignalGetter, BiomeManager$NoopBiomeManager | 拥有 |
| 2 | `src/net/minecraft/world/level/Level.java` | `implements BlockGetter, LevelAccessor, BlockAndTintGetter, ServerLevelAccessor, CollisionGetter, LevelHeightAccessor, ILevelReaderExtension`（无 LevelReader 可达路径） | 首位增补 `implements LevelReader, …`（其余不动；因 #3 已使 LevelAccessor→LevelReader，此边为显式冗余，合法） | Level implements LevelAccessor → … → LevelReader | 拥有 |
| 3 | `src/net/minecraft/world/level/LevelAccessor.java` | `interface LevelAccessor extends BlockGetter, BlockAndTintGetter` | `+ extends LevelReader`（1 token） | LevelAccessor → CommonLevelAccessor → LevelReader | **越界 1 行**（REQUESTS #2） |
| 4 | `src/net/minecraft/world/level/WorldGenLevel.java` | `class WorldGenLevel extends LevelReader implements …` | `class WorldGenLevel implements LevelReader, LevelAccessor, …`（extends→implements，1 token） | interface WorldGenLevel extends ServerLevelAccessor（形态问题未动，见 REQUESTS #1） | **越界 1 行（被迫）**（REQUESTS #1） |
| 5 | `src/net/minecraft/world/entity/Entity.java` | `class Entity extends LivingEntity implements Leashable, Container, CommandSource, ContainerEntity, ICapabilityProvider, MenuProvider, IForgeShearable`（**反向**） | 去掉 `extends LivingEntity`；`+ implements net.minecraft.world.Nameable`（既有接口桩全 default，真实边） | Entity implements Nameable, EntityAccess, CommandSource, ScoreHolder (+SyncedDataHolder@1.21.1) | 拥有 |
| 6 | `src/net/minecraft/world/entity/LivingEntity.java` | `class LivingEntity implements IForgeShearable, ICapabilityProvider`（无父类） | `extends Entity implements IForgeShearable, ICapabilityProvider, Attackable` | LivingEntity extends Entity implements Attackable | 拥有 |
| 7 | `src/net/minecraft/world/entity/Attackable.java` | （缺失） | **新建最小接口**：`default LivingEntity getLastAttacker()`（mojmap 签名，BehaviorProbe 体） | 1.21.1 `bso { btn Y_() }` / 1.20.4 `blt { bml V_() }` = `LivingEntity getLastAttacker()` | 新建（任务允许） |
| 8 | `src/net/minecraft/world/entity/player/Player.java` | `class Player extends LivingEntity` | **无需修改**（边已正确；Botania 失败根因在 #5/#6） | Player extends LivingEntity | 拥有（未改） |
| 9 | `src/org/bukkit/craftbukkit/entity/{CraftEntity,CraftLivingEntity,CraftHumanEntity,CraftPlayer}.java` | `CraftEntity extends CraftPlayer`（**反向**）；其余三类无父类 | `CraftLivingEntity extends CraftEntity`；`CraftHumanEntity extends CraftLivingEntity`；`CraftPlayer extends CraftHumanEntity`；`CraftEntity` 去掉 `extends CraftPlayer`，并删除 9 个仅靠反向边才成立的 `@Override` 注解（方法体不动） | 真实 Bukkit 链 CraftPlayer→CraftHumanEntity→CraftLivingEntity→CraftEntity | **越界 4 行声明 + 9 注解**（REQUESTS #5，见"级联"） |

**级联说明（#9 为何被迫）**：修好 `Player→Entity` 后，`ServerPlayer.getBukkitEntity(): CraftPlayer` 第一次成为
`Entity.getBukkitEntity(): CraftEntity` 的覆写，javac 报 "return type CraftPlayer is not compatible with
CraftEntity"——因为 CraftBukkit 桩链同样被生成器反向（CraftEntity extends CraftPlayer）。该包仅 5 个文件、
无其他继承方，签名扫描（4 类 44 方法）无任何冲突（同名方法返回类型全同），故按真实链补 4 条声明边。
**级联说明（#3 为何需要）**：`Level implements LevelReader` 后 javac 报 "inherits unrelated defaults for
m_141937_() / getMinBuildHeight() from LevelReader and LevelAccessor"（两接口各自带同名 default、互无父子关系）；
补上真实的 `LevelAccessor extends LevelReader` 边后，子接口 default 合法覆写父接口，冲突消失且
`LevelAccessor → LevelReader` 可赋值性同时成立。

## COMPILE

- 任务指定子集（`-sourcepath src`，输出 `/tmp/sa4_2_classes`）：
  `Level.java LevelReader.java Entity.java LivingEntity.java Attackable.java Player.java` → **EXIT=0**。
- 含越界文件的子集（+ `LevelAccessor.java WorldGenLevel.java Craft×4`）→ **EXIT=0**。
- **全树回归**：`find src -name '*.java'` = 7823 文件，`javac -J-Xmx4g -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -d /tmp/sa4_2_full @sources` → **EXIT=0**，仅 `ForgeKernel.java:367` 既有 Unsafe 2 条警告。覆盖了 5 个直接 `extends LivingEntity` 的类（AbstractClientPlayer/Creeper/ArmorStand/ShoulderRidingEntity/AbstractHorse）首次继承 Entity 238 成员的情形，零新增错误。
- **全树二次复验（08:0x，含并发子代理对 Server/World/neoforged.fml.event.lifecycle/NsmeBridge* 等的最新改动）**：同一命令输出 `/tmp/sa4_2_full2` → **EXIT=0**。
- javap（`/tmp/sa4_2_full`）终态：
  `interface LevelReader extends BlockAndTintGetter,CollisionGetter,LevelHeightAccessor` /
  `interface LevelAccessor extends BlockGetter,BlockAndTintGetter,LevelReader` /
  `class Level implements LevelReader,BlockGetter,LevelAccessor,…` /
  `class LivingEntity extends Entity implements IForgeShearable,ICapabilityProvider,Attackable` /
  `class Player extends LivingEntity` / `class CraftPlayer extends CraftHumanEntity implements Player`。
- 签名冲突预检脚本（name+params 对比）：Entity(238) × LivingEntity(328) 交集 0；× Player 交集 0；Craft 四类交集全为同签名覆写。

## SMOKE（纯 JVM，不启动游戏）

装置：`T { void f(Level l){ LevelReader r=l; LevelAccessor a=l; LevelReader r2=a; … } void g(Player p){ Entity e=p; …(Player)e… } }`
与 `T2 { static void use(LevelReader r){} void f(Level l){ use(l); } static void useE(Entity e){} void g(Player p){ useE(p); } }`
先对新桩编译（`-cp /tmp/sa4_2_full:lib/*:<real_client/1.21.1/classpath.txt>`，**真实 client jar 与库在 classpath 上**，obf 名不遮蔽 mojmap 桩），
再在隔离 `URLClassLoader(parent=null)` 中以 **"桩目录 + 真实 client classpath"** 为视图 `Class.forName("T2", true, cl)` 触发链接/校验。
旧桩对照 = 把 10 个文件的声明行还原到修复前（方法体与修复后逐字相同）后编译到 `/tmp/sa4_2_old_full`。

| 视图 | classpath | 结果 |
|---|---|---|
| **旧桩**（修复前声明） | real_client/1.21.1 | `VerifyError: Bad type on operand stack — Type 'net/minecraft/world/level/Level' (current frame, stack[0]) is not assignable to 'net/minecraft/world/level/LevelReader'`（**Jade 报错逐字复现**）；`T` 另报 `Type 'net/minecraft/world/entity/player/Player' … is not assignable to 'net/minecraft/world/entity/Entity'`（**Botania 报错复现**）；`LevelReader.isInterface()=false` |
| **新桩** `/tmp/sa4_2_full` | real_client/1.21.1 | `LINK-T2=PASS`；`SMOKE-RUNTIME=PASS`：`LevelReader.isInterface()=true`、`LevelReader.isAssignableFrom(Level/LevelAccessor)=true`、`Entity.isAssignableFrom(LivingEntity/Player)=true`，`invokeinterface LevelReader.getMinBuildHeight()` 作用于 Level 实例实际执行（分发至 LevelAccessor 覆写 default，BehaviorProbe 留痕 1 条，返回 0） |
| **新桩** `/tmp/sa4_2_full` | real_client/1.20.4 | 同上，`LINK-T2=PASS` / `SMOKE-RUNTIME=PASS` |
| **新桩** 任务子集 `/tmp/sa4_2_classes` | real_client/1.21.1 | `SMOKE-RUNTIME=PASS` |

结论：两条 VerifyError 的直接成因（桩层次不可赋值 + LevelReader 类形态导致 invokeinterface 必 ICCE）在桩源码层消除；
旧→新在相同装置下从 VerifyError 翻转为链接 PASS。

## REQUESTS

1. **（越界改动备案）** `WorldGenLevel.java` 声明行 `extends LevelReader` → `implements LevelReader`：LevelReader 转为 interface 后原声明无法编译，属被迫的 1 token 改动，请集成时确认无并发冲突。另：真实形态为 `interface WorldGenLevel extends ServerLevelAccessor`，当前仍是 class（mod 对其 invokeinterface 会 ICCE），建议 StubGenerator/归属代理后续定形。
2. **（越界改动备案）** `LevelAccessor.java` `+ extends LevelReader`（1 token）：既是真实边（LevelAccessor→CommonLevelAccessor→LevelReader），也是消除 `Level` "unrelated defaults for m_141937_()/getMinBuildHeight()" 的必要条件；成员未动。
3. `LevelReader` 的真实父接口 `SignalGetter`、`EntityGetter`（1.21.1 经 CommonLevelAccessor）在桩树中被生成为 **class**，`BiomeManager$NoopBiomeManager` 缺失 → 本轮无法 extends，已用 `LevelHeightAccessor`（getMinBuildHeight/getHeight 的真实声明处）替代。建议归属代理把 `SignalGetter`/`EntityGetter` 定形为 interface 后补边。
4. `Entity` 真实实现的 `EntityAccess`、`ScoreHolder` 在桩树中同样是 **class 且 EntityAccess extends Entity**（反向），`SyncedDataHolder`（1.21.1 新增，1.20.4 无）缺失 → 未补；建议与 #3 同批定形（`SyncedDataHolder` 两抽象方法 `onSyncedDataUpdated(EntityDataAccessor)` / `onSyncedDataUpdated(List)` 需从 mojmap 抄签名，Entity 已有 `getEntityData()`）。
5. **（越界改动备案）** `org/bukkit/craftbukkit/entity/` 四类声明边 + CraftEntity 9 个失效 `@Override` 删除：由 `Player→Entity` 修复级联暴露的 `ServerPlayer.getBukkitEntity()` 协变冲突所迫；仅声明/注解，方法体零改动。`CraftVillager`（真实 extends CraftEntity）未动。
6. 实测复验建议：Jade / Botania 客户端槽位重跑，负面断言 `is not assignable to 'net/minecraft/world/level/LevelReader'` 与 `'net/minecraft/world/entity/Entity'` 应消失；若出现次级 `ICCE`/`NSME`，优先核对 REQUESTS #1/#3/#4 列出的未定形接口。
7. 并发提示：本轮期间观测到 `src/org/bukkit/Server.java` 于 07:54:32 被其他子代理改动（SA-4.1），与本人改动无交集；全树编译通过的时间点在该改动之后。
