# SA-6.9 Round 6 — MC 桩层次边接线（SA-5.8 REQUESTS #1/#2/#3 配方落地）

## STATUS

DONE — 按 SA-5.8 验证过的配方把 4 条缺失的真实继承边接入，仅改动授权的 4 个文件（3 改 1 新建）：
`LevelReader extends SignalGetter, BiomeManager.NoiseBiomeSource`；新建 `CommonLevelAccessor extends EntityGetter, LevelReader`，
`LevelAccessor extends …, CommonLevelAccessor`（Level / ServerLevel 经 LevelAccessor 传递获得 EntityGetter）；
`Entity implements EntityAccess, ScoreHolder, SyncedDataHolder` + 显式覆写 `getDisplayName()`。
编译：任务指定 javac 子集 **EXIT=0**；**全树 7825 文件 javac EXIT=0（error 0）**。冒烟：**SMOKE-RESULT PASS (failures=0)**，
45 项断言全过（Level→SignalGetter / NoiseBiomeSource / EntityGetter、LevelAccessor→EntityGetter / CommonLevelAccessor、
Entity→EntityAccess / ScoreHolder / SyncedDataHolder 等 assignable=true；getDisplayName 经 ScoreHolder/MenuProvider 两条
invokeinterface 路径均落到 Entity 覆写）；负对照（接线前源码重建）复现 8 处 assignable=false。
真实形态对照：real_client/1.21.1 `javap` —— `dcz extends dbz,dcg,ddm,ddy$a`、`dci extends dcn,dcz,ddb`、`dcx extends dci,ddd`、
`bsr implements ajz,bqw,dxg,es,eyf` 且 `bsr` 自身声明 `Component getDisplayName()`（mappings 行 73514 位于 Entity 块内）。
未 git、未启动游戏、未手写 ASM；未动任何非授权文件。

## CHANGES

| # | 文件 | 改动 | 真实依据（1.21.1 obf） |
|---|---|---|---|
| 1 | `src/net/minecraft/world/level/LevelReader.java` | `extends` 列表 **+ `SignalGetter`, `net.minecraft.world.level.biome.BiomeManager.NoiseBiomeSource`**（保留既有 BlockAndTintGetter / CollisionGetter / LevelHeightAccessor）；头部注释订正：原写 `BiomeManager.NoopBiomeManager`（SA-4.2 误读，该类型不存在）→ 改为 NoiseBiomeSource 并追加 SA-6.9 说明。22 个成员逐字未动 | `interface dcz extends dbz,dcg,ddm,ddy$a` |
| 2 | `src/net/minecraft/world/level/CommonLevelAccessor.java`（**新建**） | `public interface CommonLevelAccessor extends EntityGetter, LevelReader {}`（真实无自有成员；LevelSimulatedRW 桩不存在故未列） | `interface dci extends dcn,dcz,ddb` |
| 3 | `src/net/minecraft/world/level/LevelAccessor.java` | `extends` 列表 **+ `CommonLevelAccessor`**（其余 BlockGetter / BlockAndTintGetter / LevelReader 保留）；头注释追加 SA-6.9 说明。54 个成员逐字未动 | `interface dcx extends dci,ddd` |
| 4 | `src/net/minecraft/world/entity/Entity.java` | `implements` 列表 **+ `net.minecraft.world.level.entity.EntityAccess`, `net.minecraft.world.scores.ScoreHolder`, `net.minecraft.network.syncher.SyncedDataHolder`**；新增显式覆写 `public Component getDisplayName() { BehaviorProbe.record("net.minecraft.world.entity.Entity.getDisplayName", "getDisplayName()"); return null; }`（消解 MenuProvider 与 ScoreHolder 两个 unrelated default `getDisplayName()`；真实 Entity 亦有此覆写）。既有 376 成员 + 2 字段逐字未动 | `abstract class bsr implements ajz,bqw,dxg,es,eyf` + `getDisplayName()` 自有声明 |

为何 EntityGetter 不直接挂在 Level 上：直接加会报 `class Level inherits unrelated defaults for getPlayerByUUID(UUID) from types EntityGetter and LevelAccessor`
（LevelAccessor 桩自带同名 default）；把 EntityGetter 放到 LevelAccessor 的父接口 CommonLevelAccessor 上，子接口 default 合法覆盖，冲突自然消解（与 SA-4.2 修 LevelAccessor→LevelReader 手法相同）。
为何 Entity 必须显式覆写 getDisplayName：只加接口会报 `class Entity inherits unrelated defaults for getDisplayName() from types MenuProvider and ScoreHolder`。
EntityAccess.getId/getUUID/blockPosition/… 与 SyncedDataHolder.onSyncedDataUpdated 在 Entity 及其其他接口中无同名对手；Entity 既有的 `isAlwaysTicking()` / `getSelfAndPassengers()` 与 EntityAccess default 擦除签名一致，构成普通覆写。

## COMPILE

- 任务指定命令：`javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa6_9_classes <LevelReader, LevelAccessor, CommonLevelAccessor, Entity>` → **EXIT=0**，`error` 0（经 sourcepath 连带编译 1498 个类；仅既有 deprecation/unchecked Note）。日志 /tmp/sa6_9_compile.log。
- **全树回归**：`find src -name '*.java'` = **7825** 文件（7824 + 新建 CommonLevelAccessor），`javac -J-Xmx4g -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -d /tmp/sa6_9_full @sources` → **EXIT=0，error 0**，产出 8255 个 class。日志 /tmp/sa6_9_full.log。
  （Level / ServerLevel / WorldGenLevel / LivingEntity / Player 等实现方与子类零级联，未报任何 unrelated-defaults / 返回类型不兼容。）
- javap 终态（/tmp/sa6_9_full）：
  - `public interface LevelReader extends BlockAndTintGetter,CollisionGetter,LevelHeightAccessor,SignalGetter,BiomeManager$NoiseBiomeSource`
  - `public interface CommonLevelAccessor extends EntityGetter,LevelReader`
  - `public interface LevelAccessor extends BlockGetter,BlockAndTintGetter,LevelReader,CommonLevelAccessor`
  - `public class Entity implements …,Nameable,EntityAccess,ScoreHolder,SyncedDataHolder` 且含 `public Component getDisplayName();`
- 注意：指定子集命令经 sourcepath 并不会连带编译 Level.java（这 4 个文件不引用 Level），Level 的兼容性由上面的全树编译覆盖。

## SMOKE

纯 JVM，不启动游戏。装置：`Run` 用 `URLClassLoader(parent=null)` 装载 `/tmp/sa6_9_full` + `lib/*`（32 jar）+ 冒烟目录，反射调用 `Smoke.main`
（Smoke 与被测类共用同一加载器，避免 BehaviorProbe / checkcast 跨加载器）。源码 /home/z/sa6_9_smoke/{Smoke,Run}.java，日志 /home/z/sa6_9_smoke/smoke.log。

| 组 | 断言 | 结果 |
|---|---|---|
| assignable（Level 侧） | Level → LevelReader / SignalGetter / NoiseBiomeSource / EntityGetter / CommonLevelAccessor；LevelReader → SignalGetter / NoiseBiomeSource；LevelAccessor → EntityGetter / CommonLevelAccessor；ServerLevel → EntityGetter / SignalGetter | **11/11 PASS**（目标均为 interface） |
| assignable（Entity 侧） | Entity → EntityAccess / ScoreHolder / SyncedDataHolder；LivingEntity → ScoreHolder；Player → EntityAccess / SyncedDataHolder；ItemEntity → ScoreHolder；Villager → EntityAccess；Minecart → SyncedDataHolder | **9/9 PASS** |
| 声明边 | LevelReader 超类型含 SignalGetter + NoiseBiomeSource（+ 既有 3 个）；CommonLevelAccessor 含 EntityGetter + LevelReader；LevelAccessor 含 CommonLevelAccessor + LevelReader + EntityGetter；Entity 含 EntityAccess + ScoreHolder + SyncedDataHolder + Nameable + CommandSource + MenuProvider | **16/16 PASS** |
| getDisplayName 归属 | `Entity.getDeclaredMethod("getDisplayName")` 返回 Component 且 declaringClass==Entity | PASS |
| 行为分发（invokeinterface 路径） | `new Entity()` 经 `(ScoreHolder)` / `(MenuProvider)` 调 getDisplayName 两次 → BehaviorProbe 增量 2，尾部两条均为 `net.minecraft.world.entity.Entity.getDisplayName` | PASS |
| 行为分发 | 经 `(EntityAccess)` 调 getId、经 `(ScoreHolder)` 调 getScoreboardName、经 `(SyncedDataHolder)` 调 onSyncedDataUpdated → 增量 3 且留痕各自落到接口 default | PASS |
| 成员解析 | LevelReader.getMethod(getSignal / hasNeighborSignal) 声明于 SignalGetter；getNoiseBiome 声明于 NoiseBiomeSource；Level.getMethod(players) 声明于 EntityGetter；Level.getMethod(getPlayerByUUID) 声明于 LevelAccessor（子接口 default 胜出，无冲突）；Level.getMethod(getNearestPlayer(Entity,double)) 声明于 Level（类方法胜出） | **6/6 PASS** |
| **汇总** | | **SMOKE-RESULT PASS (failures=0)**，45 PASS / 0 FAIL，RUN_EXIT=0 |
| **负对照**（接线前源码：/tmp/sa6_9_old_src 仅去掉本轮 4 处 token 重建，javac EXIT=0） | 同一 Smoke：Level→SignalGetter / NoiseBiomeSource、LevelReader→SignalGetter / NoiseBiomeSource、LevelAccessor→EntityGetter **5 FAIL（assignable=false）**，随后在 CommonLevelAccessor 处 CNFE（旧树无该类）；补充 OldEntity 冒烟：Entity→EntityAccess / ScoreHolder / SyncedDataHolder **3 FAIL**。日志 /home/z/sa6_9_smoke/{old,RunAny OldEntity}.log | 旧状态 **FAIL 复现（合计 8 处）** → 本轮改动确为这 8 条边的充分条件 |

## REQUESTS

1. **WorldGenLevel 定形（SA-4.2 #1 / SA-5.8 #4 仍开放，非本人文件）**：`class WorldGenLevel implements LevelReader, LevelAccessor, …`，真实为 `interface WorldGenLevel extends ServerLevelAccessor`；本轮之后它已经由 LevelAccessor 传递实现 EntityGetter（编译零级联），但 class 形态对 mod 的 invokeinterface 仍是 ICCE 风险，需归属代理做 class→interface。
2. **LevelSimulatedRW / LevelTimeAccess 桩缺失（非本人文件）**：真实 `dci extends dcn,dcz,ddb`、`dcx extends dci,ddd`，ddb=LevelSimulatedRW、ddd=LevelTimeAccess 在本树无桩，故 CommonLevelAccessor / LevelAccessor 未列这两个父接口；若后续补齐这两个接口（全 default），建议在 CommonLevelAccessor / LevelAccessor 的 extends 列表各加一个 token 即可（预期无冲突，这两个真实接口无与 EntityGetter / LevelAccessor 同签名的 default）。
3. **Level.java 头注释（非本人文件，仅提示）**：Level 的 `implements` 列表仍直接列 LevelReader / BlockGetter / BlockAndTintGetter / CollisionGetter / LevelHeightAccessor 等（真实仅 `LevelAccessor, AutoCloseable`），现因均为传递可达而编译/可赋值性无碍；若后续有归属代理整理 Level，可按真实形态收敛为 `implements LevelAccessor, AutoCloseable`（需先确认 ILevelReaderExtension 等 neoforge 扩展接口的归属）。
4. **Direction 桩（SA-5.8 #6 仍开放）**：`SignalGetter.DIRECTIONS` 仍为空数组；若 Direction 桩补齐 `values()`，SignalGetter 归属代理可改为 `Direction.values()`。
5. 顺带观察：本轮编译期间 `src/nexus/bukkit/BukkitKernel.java`、`src/nexus/translate/TranslationEngine.java`、`src/org/bukkit/configuration/*` 被其他子代理修改（与本轮文件无交集；全树 EXIT=0 的时间点在其之后），本轮未动这些文件。
