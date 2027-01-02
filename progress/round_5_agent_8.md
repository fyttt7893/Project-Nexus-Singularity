# SA-5.8 Round 5 — net/minecraft 桩接口形态收尾（SA-4.2 遗留清单 #3/#4）

## STATUS

DONE — 6 个归属文件全部按真实 mojmap 形态定形（1.21.1 client jar 逐类 javap；1.20.4 交叉核对形态一致）：
`SignalGetter` / `EntityGetter` / `EntityAccess` / `ScoreHolder` 四个桩 **class → interface**，`BiomeManager` 补齐真实嵌套接口
`NoiseBiomeSource` 与 6 个缺失公有成员，`SyncedDataHolder` **新建**（1.21.1 专有）。改动仅限任务授权的 6 个文件，既有成员
（a(long) / getBiome / m_204214_ / obfuscateSeed / forNameOnly）方法体逐字保留，新成员为行为级实现（BehaviorProbe + 零值）。
编译：任务指定 javac 子集 EXIT=0；**全树 7824 文件 javac EXIT=0**（零 error）。冒烟：桩 `isInterface()` 与真实 jar 的
7 对类逐一相等；真实 jar 每个公有成员（名字 + 擦除后参数/返回类型 + static 性）均在桩中存在；旧桩负对照 6 处 FAIL 复现。
**一处事实修正**：SA-4.2 REQUESTS #3 所称 `BiomeManager$NoopBiomeManager` 在 1.21.1 / 1.20.4（及 1.20.1、1.16.5 mapping）中
**均不存在**——真实 `LevelReader` 的第 4 个父接口是 `BiomeManager$NoiseBiomeSource`（SA-4.2 把 javap 的 `ddy$a` 误读为 Noop）。
未 git、未启动游戏、未手写 ASM。补边（LevelReader/Level/Entity 的 implements 列表）不在本人授权文件内，已在临时副本中验证可行并写入 REQUESTS。

## CHANGES（形态表）

真实依据：`data/mappings/1.21.1_client_mappings.txt` 取 obf 名 → `javap -p real_client/1.21.1/client-1.21.1.jar`；
括号内为 1.20.4 的 obf 名（`1.20.4_client_mappings.txt` + `client-1.20.4.jar`，形态完全相同）。

```
interface SignalGetter (ddm|cuf) extends BlockGetter            { Direction[] DIRECTIONS; 7 default methods }
interface EntityGetter (dcn|ctg)                                { 3 abstract + 17 default + 2 private lambda }
interface EntityAccess (dxg|dmy)                                { 10 abstract }
interface ScoreHolder (eyf|emw)                                 { String WILDCARD_NAME; ScoreHolder WILDCARD; abstract getScoreboardName; 2 default; 2 static }
interface SyncedDataHolder (ajz|—)   [1.21.1 only]              { 2 abstract: onSyncedDataUpdated(EntityDataAccessor<?>) / onSyncedDataUpdated(List<DataValue<?>>) }
class     BiomeManager (ddy|cuq)                                { public CHUNK_CENTER_QUART=2; ctor(NoiseBiomeSource,long); static obfuscateSeed; withDifferentSource; getBiome; getNoiseBiomeAtPosition x2; getNoiseBiomeAtQuart }
interface BiomeManager$NoiseBiomeSource (ddy$a|cuq$a)           { Holder getNoiseBiome(int,int,int) }
interface LevelReader (dcz|cts) extends BlockAndTintGetter, CollisionGetter, SignalGetter, BiomeManager$NoiseBiomeSource   ← 边未补（见 REQUESTS）
abstract class Entity (bsr) implements Nameable, EntityAccess, CommandSource, ScoreHolder, SyncedDataHolder            ← 边未补（见 REQUESTS）
```

| # | 文件 | 修复前（生成器产物） | 修复后 | 真实依据 |
|---|---|---|---|---|
| 1 | `src/net/minecraft/world/level/SignalGetter.java` | `public class SignalGetter {}`（空类） | `public interface SignalGetter extends BlockGetter`；`DIRECTIONS`（Direction 桩无 values()，初始化为空数组）+ 7 个 `default`：getDirectSignal / getDirectSignalTo / getControlInputSignal / hasSignal / getSignal / hasNeighborSignal / getBestNeighborSignal | `public interface ddm extends dcc`，7 方法全 default |
| 2 | `src/net/minecraft/world/level/EntityGetter.java` | `public class EntityGetter {}`（空类） | `public interface EntityGetter`；20 个成员全 `default`：getEntities×3 / getEntitiesOfClass×2 / players / isUnobstructed / getEntityCollisions / getNearestPlayer×6 / hasNearbyAlivePlayer / getNearestEntity×2 / getNearbyPlayers / getNearbyEntities / getPlayerByUUID（泛型按生成器惯例擦除；名字+擦除签名与 Level 既有 getNearestPlayer(double,double,double,double,boolean) / getNearestPlayer(Entity,double) 兼容） | `public interface dcn` |
| 3 | `src/net/minecraft/world/level/entity/EntityAccess.java` | `class EntityAccess extends Entity`（**反向**） | `public interface EntityAccess`；10 个 `default`：getId / getUUID / blockPosition / getBoundingBox / setLevelCallback / getSelfAndPassengers / getPassengersAndSelf / setRemoved / shouldBeSaved / isAlwaysTicking（与 Entity 既有 getSelfAndPassengers():Stream、isAlwaysTicking():boolean 同擦除签名） | `public interface dxg` |
| 4 | `src/net/minecraft/world/scores/ScoreHolder.java` | `class ScoreHolder { static forNameOnly }` | `public interface ScoreHolder`；新增 `WILDCARD_NAME="*"`、`WILDCARD=forNameOnly(WILDCARD_NAME)`、default `getScoreboardName` / `getDisplayName` / `getFeedbackDisplayName`、static `fromGameProfile(GameProfile)`（authlib 在 lib/*）；既有 forNameOnly 体逐字保留 | `public interface eyf` |
| 5 | `src/net/minecraft/world/level/biome/BiomeManager.java` | `class BiomeManager`，仅 4 成员；**无嵌套类型** | class 形态保持；**新增嵌套 `public interface NoiseBiomeSource { default Holder getNoiseBiome(int,int,int) }`**；新增 `CHUNK_CENTER_QUART=2`（=QuartPos.fromBlock(8)，javap -c 常量）、ctor `(NoiseBiomeSource,long)`、`withDifferentSource`、`getNoiseBiomeAtPosition(double,double,double)` / `(BlockPos)`、`getNoiseBiomeAtQuart(int,int,int)`；4 个既有成员逐字保留 | `class ddy` + `interface ddy$a` |
| 6 | `src/net/minecraft/network/syncher/SyncedDataHolder.java` | （缺失） | **新建** `public interface SyncedDataHolder { default onSyncedDataUpdated(EntityDataAccessor); default onSyncedDataUpdated(List); }`（EntityDataAccessor 桩为裸类，故擦除泛型） | `public interface ajz`（1.20.4 无） |

未改（非授权文件，形态仍偏差）：`WorldGenLevel.java` 仍为 `class WorldGenLevel implements LevelReader, LevelAccessor, …`
（真实 `interface dds extends ServerLevelAccessor`）；`BlockGetter` 桩未 `extends LevelHeightAccessor`（真实有）。

## COMPILE

- 任务指定命令（`-sourcepath src`，输出 `/tmp/sa5_8_classes`，6 个改动文件）→ **EXIT=0**（经 sourcepath 连带编译 1420 个类；仅既有 deprecation/unchecked Note）。
- **全树回归**：`find src -name '*.java'` = 7824 文件（7823 + 新建 SyncedDataHolder），`javac -J-Xmx4g -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -d /tmp/sa5_8_full @sources` → **EXIT=0，error 0**。
- javap（`/tmp/sa5_8_classes`）终态：
  `public interface SignalGetter extends BlockGetter` / `public interface EntityGetter` / `public interface EntityAccess` /
  `public interface ScoreHolder` / `public interface SyncedDataHolder` / `public class BiomeManager` + `public interface BiomeManager$NoiseBiomeSource`。
- 调用点形态（`javap -c` 对新桩编译的 Probe 类）：对 SignalGetter/EntityGetter/EntityAccess/ScoreHolder/SyncedDataHolder 的调用全部为 **invokeinterface**（与真实 mod 字节码对真实 MC 的调用形态一致），对 BiomeManager 为 invokevirtual（真实亦为 class）。
- 全树中无任何 `extends`/`new` 这四个原 class 桩的代码（签名扫描），故 interface 化零级联。

## SMOKE（纯 JVM，不启动游戏；源码在 /home/z/sa5_8_smoke/src/{Smoke,Impl,Probe}.java，日志 /home/z/sa5_8_smoke/{new,old}.log）

装置：`URLClassLoader(parent=null)` 分别加载 **桩目录（/tmp/sa5_8_full + lib/*）** 与 **真实 client classpath（real_client/1.21.1/classpath.txt，56 项）**；
对 7 对（桩 FQN ↔ 真实 obf 类）断言 `isInterface()` 与 `isPublic()` 相等；再解析 mapping 文件，对真实类每个**非 private 非 synthetic** 成员断言桩中存在
同名成员且**擦除参数类型序列 + 返回类型 + static 性**相同（obf 类型经 mapping 的类头表 obf→mojmap 转换后比较）。

| 视图 | 结果 |
|---|---|
| **新桩** `/tmp/sa5_8_full` vs real_client/1.21.1 | **SMOKE-RESULT PASS (failures=0)**：7/7 形态相等（SignalGetter/EntityGetter/EntityAccess/ScoreHolder/SyncedDataHolder/NoiseBiomeSource interface=true；BiomeManager interface=false）；成员核对 MEMBERS-OK：SignalGetter 8、EntityGetter 20、EntityAccess 10、ScoreHolder 7、SyncedDataHolder 2、BiomeManager 7、NoiseBiomeSource 1（含字段 WILDCARD_NAME/WILDCARD/DIRECTIONS/CHUNK_CENTER_QUART）；无 UNMAPPED |
| 行为级分发 | 裸 `Impl implements` 全部 6 个接口编译通过（证明成员全 default/static）；反射调用 10 个 default 方法返回 0/false/null，`BehaviorProbe.recordedCount` 增量 = 10 → PASS；`new BiomeManager(null,0L)` PASS；`ScoreHolder.WILDCARD_NAME="*"` |
| **旧桩负对照** `/tmp/sa5_8_old`（修复前源码重建） vs real_client/1.21.1 | **SMOKE-RESULT FAIL (failures=6)**：SignalGetter/EntityGetter/EntityAccess/ScoreHolder `isInterface()=false` ≠ 真实 `true`；SyncedDataHolder、BiomeManager$NoiseBiomeSource MISSING-STUB；BiomeManager PASS。另：Probe.java 对旧桩**编译失败**（成员不存在） |
| 待补边信息（当前仓库） | `Level → SignalGetter assignable=false`，`Entity → EntityAccess assignable=false`（边在 LevelReader/Entity，非本人文件，见 REQUESTS） |
| **补边可行性（临时副本 /tmp/sa5_8_edge_src，未动仓库）** | 按 REQUESTS #1/#2 配方改 LevelReader/LevelAccessor/Entity（+新建 CommonLevelAccessor）后 `javac` **EXIT=0**，同一 Smoke 显示 `Level→SignalGetter assignable=true`、`Entity→EntityAccess assignable=true`，SMOKE-RESULT PASS |

## REQUESTS

1. **LevelReader 补边（归属 LevelReader 的代理）**：`public interface LevelReader extends BlockAndTintGetter, CollisionGetter, LevelHeightAccessor, SignalGetter, net.minecraft.world.level.biome.BiomeManager.NoiseBiomeSource`（SignalGetter extends BlockGetter，而 LevelReader 已经 BlockAndTintGetter/CollisionGetter 传递继承 BlockGetter，临时副本验证无 unrelated-defaults 冲突）。补边后 `Level → SignalGetter` 可赋值，Jade 式 `invokeinterface SignalGetter` 不再 VerifyError/ICCE。
2. **EntityGetter 边（归属 Level/LevelAccessor 的代理）**：**不要**直接在 `Level implements …` 里加 `EntityGetter`——临时副本实测报 `class Level inherits unrelated defaults for getPlayerByUUID(UUID) from types EntityGetter and LevelAccessor`（LevelAccessor 桩自带同名 default）。已验证配方：新建 `interface CommonLevelAccessor extends EntityGetter, LevelReader`（真实：`dci extends dcn,dcz,ddb`，可再加 LevelSimulatedRW 若桩存在），并让 `LevelAccessor extends BlockGetter, BlockAndTintGetter, LevelReader, CommonLevelAccessor`（真实边 `dcx extends dci,ddd`），Level 经 LevelAccessor 传递获得 EntityGetter，冲突自然消解（与 SA-4.2 修 LevelAccessor→LevelReader 的手法相同）。
3. **Entity 补边（归属 Entity 的代理）**：`implements …, Nameable, EntityAccess, ScoreHolder, SyncedDataHolder`。**不要**只加接口——临时副本实测报 `class Entity inherits unrelated defaults for getDisplayName() from types MenuProvider and ScoreHolder`（MenuProvider 桩与 ScoreHolder 各带 default `Component getDisplayName()`，互无父子关系；真实 MenuProvider extends NamedProvider 且 Entity 自己覆写 getDisplayName）。已验证配方：在 Entity 中显式声明覆写 `public net.minecraft.network.chat.Component getDisplayName() { BehaviorProbe.record(...); return null; }`（真实 Entity 确有此覆写），之后 EntityAccess/ScoreHolder/SyncedDataHolder 三边一次补齐，EXIT=0；ItemEntity/PartEntity/EnderMan 等子类零级联。
4. **WorldGenLevel 定形（归属 WorldGenLevel 的代理，SA-4.2 REQUESTS #1 仍开放）**：真实 `interface WorldGenLevel extends ServerLevelAccessor`（1.21.1 dds / 1.20.4 同形）。当前 `class WorldGenLevel implements LevelReader, LevelAccessor, …`，mod 对其 invokeinterface 必 ICCE。需 class→interface、extends ServerLevelAccessor、26 个成员改 default（本人未获授权，未动）。
5. **事实修正备案**：SA-4.2 REQUESTS #3 的 "`BiomeManager$NoopBiomeManager` 缺失" 为误读——该类型在 1.21.1/1.20.4/1.20.1/1.16.5 mapping 中均不存在；真实第 4 父接口是 `BiomeManager$NoiseBiomeSource`（本轮已补）。LevelReader.java 头部注释第 9/12 行仍写着 NoopBiomeManager，建议归属代理补边时一并改注释。
6. 顺带观察（非本人文件）：`BlockGetter` 桩未 `extends LevelHeightAccessor`（真实 `dcc extends dcy`）；`Direction` 桩无 `values()`/UP..DOWN 常量，故 `SignalGetter.DIRECTIONS` 只能初始化为空数组——若后续 Direction 桩补齐，可改为 `Direction.values()`。
7. 并发提示：本轮期间 09:0x 观测到 `src/net/minecraft/world/entity/Entity.java` 一次瞬时 "No such file"（疑为其他子代理原子替换），随后文件恢复且与本人无交集；全树编译 EXIT=0 的时间点在该事件之后。
