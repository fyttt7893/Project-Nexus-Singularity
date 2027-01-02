# SA-7.16 Round 7 — WorldGenLevel / LevelSimulatedRW / LevelTimeAccess 定形（SA-6.9 REQUESTS #1/#2 落地）

## STATUS

DONE — 仅改动授权的 5 个文件（3 改 2 新建），未做 git 操作、未启动游戏、未手写 ASM。
`WorldGenLevel` class → **`interface extends ServerLevelAccessor`**（真实 1.20.4/1.21.1 形态，17 个成员全部 default 化、BehaviorProbe 体原样保留）；
新建 `LevelSimulatedRW`（真实自有成员 = 0）与 `LevelTimeAccess extends LevelReader`（真实 4 成员 default 化）；
`CommonLevelAccessor` +1 token `LevelSimulatedRW`，`LevelAccessor` +1 token `LevelTimeAccess` —— 两个 extends 列表现在与真实
`dci extends dcn,dcz,ddb` / `dcx extends dci,ddd` 1:1 对齐。
编译：任务指定 javac 子集 **EXIT=0，error 0**（隐式闭包 1516 class，含 ServerLevel/Level 单独闭包编译 EXIT=0 —— 零级联、无 unrelated-defaults）。
冒烟：三态对照 **BEFORE 9/7 → AFTER(仅授权文件) 29/1 + 13/0 → AFTER+级联 overlay 30/0 + 13/0 + 7/0**。
AFTER 唯一 1 项 FAIL（`WorldGenLevel <- ServerLevel`）**不是本文件可修的**：真实 `ServerLevel implements WorldGenLevel`（`aqu implements dds`，两版本一致），
树内 `ServerLevel.java` 缺该 token（非本人文件，见 REQUESTS #1）；另 3 个 CraftBukkit 桩 `extends WorldGenLevel` 需改 `implements`（REQUESTS #2）。
4 处级联均已在 /tmp overlay 中验证：仅改这 4 个 token 即全部编译通过、冒烟 50/50 全过。

## 真实形态核对（javap，data/mappings 混淆名 → real_client/{1.20.4,1.21.1}，两版本完全一致）

| mojmap | obf 1.21.1 / 1.20.4 | 真实形态 | 成员 |
|---|---|---|---|
| WorldGenLevel | dds / cuk | `public interface dds extends ddl(ServerLevelAccessor)` | `long getSeed()` abstract；`default boolean ensureCanWrite(BlockPos)`(f_)；`default void setCurrentlyGenerating(Supplier<String>)`(a(Supplier)=m_143497_) |
| LevelSimulatedRW | ddb / ctu | `public interface ddb extends ddc(LevelSimulatedReader),dde(LevelWriter)` | **无自有成员** |
| LevelTimeAccess | ddd / ctw | `public interface ddd extends dcz(LevelReader)` | `long dayTime()` abstract；`default float getMoonBrightness()`；`default float getTimeOfDay(float)`；`default int getMoonPhase()` |
| （父链核对） | dci / dcx / ddl / dcw / aqu | `dci extends dcn,dcz,ddb`；`dcx extends dci,ddd`；`ddl extends dcx`；`dcw(Level) implements dcx,AutoCloseable`；`aqu(ServerLevel) extends dcw implements dds` | — |

结论：树内 `CommonLevelAccessor`/`LevelAccessor` 的 SA-6.9 形态正确，仅缺 ddb/ddd 两个父接口；`WorldGenLevel` 的 class 形态是生成器偏差（SA-4.2 已标注）。

## CHANGES

| # | 文件 | 改动 |
|---|---|---|
| 1 | `src/net/minecraft/world/level/WorldGenLevel.java`（改） | `public class … implements LevelReader, LevelAccessor, LevelHeightAccessor, BlockGetter, ServerLevelAccessor` → **`public interface WorldGenLevel extends ServerLevelAccessor`**。原 17 个成员逐一保留为 `default`（名称、raw 类型、BehaviorProbe 字符串与体完全一致，含 SRG 别名 m_143497_/m_180807_/m_7328_/m_7654_/m_141928_/m_6425_/m_213780_）。删去私有字段 `__nexus_items`（接口不能有实例字段；它原本只写不读），`addFreshEntityWithPassengers` 因此从"加入只写列表"变为标准 BehaviorProbe no-op —— **唯一可观测差异：每次调用多一行 probe 留痕**。LevelReader/LevelHeightAccessor/BlockGetter/LevelAccessor 不再显式列出，全部经 ServerLevelAccessor→LevelAccessor→… 传递继承，对它们的 assignable 全部保留（冒烟 PRESERVED 段 6/6）。 |
| 2 | `src/net/minecraft/world/level/LevelSimulatedRW.java`（新建） | `public interface LevelSimulatedRW {}` —— 最小真实面（真实自有成员 0）。真实父接口 LevelSimulatedReader/LevelWriter 树内无桩且非本人文件，故未 extends、**刻意不把其 8 个成员扁平化进来**（保持"真实声明类型"诚实；已核实这 8 个签名在 LevelReader/BlockGetter/… 树中均无声明，后续补父接口不会 unrelated-defaults，见 REQUESTS #3）。 |
| 3 | `src/net/minecraft/world/level/LevelTimeAccess.java`（新建） | `public interface LevelTimeAccess extends LevelReader`，4 个 `default`：`dayTime()→0L`、`getMoonBrightness()→0F`、`getTimeOfDay(float)→0F`、`getMoonPhase()→0`（BehaviorProbe 留痕）。真实 dayTime 在 LevelAccessor 被 override 为 `levelData().dayTime()`；树内 LevelAccessor 全 default 无此方法、Level 仅带 SRG 别名 m_46468_()，故以 default 补齐，Level/ServerLevel 零新增实现负担。 |
| 4 | `src/net/minecraft/world/level/CommonLevelAccessor.java`（改，+1 token） | `extends EntityGetter, LevelReader` → `extends EntityGetter, LevelReader, LevelSimulatedRW`（= 真实 dci）。头注释更新（SA-6.9 的"LevelSimulatedRW 桩不存在"偏差注释已被本段取代）。 |
| 5 | `src/net/minecraft/world/level/LevelAccessor.java`（改，+1 token） | `extends …, CommonLevelAccessor` → `extends …, CommonLevelAccessor, LevelTimeAccess`（= 真实 dcx；保留原有 BlockGetter/BlockAndTintGetter/LevelReader 显式 token 以兼容）。LevelTimeAccess extends LevelReader 与 LevelAccessor 既有 LevelReader 边构成菱形，无新 unrelated-defaults：4 个成员在接口树中无其他声明（Level.getTimeOfDay(float) / ServerLevel.getMoonBrightness() 是类方法，自然覆盖新 default）。 |

未改动：ServerLevelAccessor.java（真实 `getServer()` abstract + `addFreshEntityWithPassengers` default a_，树内为空接口；addFreshEntityWithPassengers 因此仍留在 WorldGenLevel 作为 default，属子接口重声明、无害）、ServerLevel.java、3 个 CraftBukkit 桩（均非本人文件）。

## COMPILE

命令（任务指定，`cd /home/z/my-project/nexus-main`）：
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa7_16_classes \
  src/net/minecraft/world/level/WorldGenLevel.java src/net/minecraft/world/level/LevelSimulatedRW.java \
  src/net/minecraft/world/level/LevelTimeAccess.java src/net/minecraft/world/level/CommonLevelAccessor.java src/net/minecraft/world/level/LevelAccessor.java
```
结果：**EXIT=0，error 0**，隐式闭包 1516 class（日志 /tmp/sa7_16_compile.log）。
- 补充闭包编译：`javac … -d /tmp/sa7_16_smoke_classes src/net/minecraft/server/level/ServerLevel.java`（传递拉入 Level.java）→ **EXIT=0，error 0，1554 class**：Level / ServerLevel 对新层次零级联（无 "unrelated defaults"、无缺失抽象方法）。
- 插曲（非本人文件、与本改动无关）：10:28:0x 一次重跑 EXIT=1，唯一错误在 `src/nexus/translate/TranslationEngine.java:1630 cannot find symbol recordValueHolderWrap()` —— 该文件 mtime 10:28:22，是 Round 7 另一代理的并发中间态（调用点先于定义点落盘）；闭包经 BehaviorProbe→NexusLogger→NexusKernel→TranslationEngine 到达它。10:28:5x 重跑即 EXIT=0。
- 级联 overlay 编译（见 REQUESTS #1/#2）：`javac … -sourcepath /tmp/sa7_16_overlay:src -d /tmp/sa7_16_overlay_classes ServerLevel.java + 3 个 CraftBukkit 文件`（overlay 副本仅改 4 个 token）→ **EXIT=0，error 0**，证明 4 个 token 即全部级联，无需任何其他改动。

## SMOKE

冒烟源码在 /home/z/sa7_16_smoke/（ShapeCheck 纯反射三态通用；DispatchCheck 编译期+invokeinterface，仅授权文件态；ServerLevelDispatch 需 ServerLevel token，仅 overlay 态），日志 smoke_*.log 同目录。运行态无BehaviorProbe 副作用写入仓库（probe 只到 stdout）。

**[1] BEFORE —— dist/nexus-loader-fat.jar（v9.1 旧桩）**：`pass=9 fail=7`（7 个 FAIL 恰是本任务要关闭的缺口）
```
FAIL WorldGenLevel is interface (real: interface extends ServerLevelAccessor)
FAIL WorldGenLevel extends exactly [ServerLevelAccessor]  (got [BlockGetter, LevelAccessor, LevelHeightAccessor, LevelReader, ServerLevelAccessor])
FAIL LevelSimulatedRW present
FAIL LevelTimeAccess present
FAIL CommonLevelAccessor extends LevelSimulatedRW
FAIL LevelAccessor extends LevelTimeAccess
FAIL WorldGenLevel <- ServerLevel  (real: aqu implements dds)
PASS NEGATIVE CONTROL: WorldGenLevel <- Level is NOT assignable  (real: dcw implements dcx,AutoCloseable only)
PRESERVED 6/6 PASS (ServerLevelAccessor/LevelAccessor/LevelReader/LevelHeightAccessor/BlockGetter/EntityGetter <- ServerLevel)
```
**[2] AFTER —— 仅本人 5 个文件（当前 src 状态）**：ShapeCheck `pass=29 fail=1`；DispatchCheck `pass=13 fail=0`
```
PASS WorldGenLevel is interface / extends exactly [ServerLevelAccessor] / all 17 declared methods are default
PASS LevelSimulatedRW present / is interface / has 0 own members (real: 0)
PASS LevelTimeAccess present / is interface / extends exactly [LevelReader] / own members == {dayTime,getMoonPhase,getMoonBrightness,getTimeOfDay} / all 4 are default
PASS CommonLevelAccessor extends LevelSimulatedRW ; PASS LevelAccessor extends LevelTimeAccess
PASS LevelSimulatedRW <- LevelAccessor / <- Level / <- ServerLevel / <- WorldGenLevel
PASS LevelTimeAccess  <- LevelAccessor / <- Level / <- ServerLevel / <- WorldGenLevel
PASS NEGATIVE CONTROL: WorldGenLevel <- Level is NOT assignable   （与真实一致）
FAIL WorldGenLevel <- ServerLevel   ← 需非本人文件 ServerLevel.java +implements WorldGenLevel（REQUESTS #1）；BEFORE 也 FAIL，非回归
PRESERVED 6/6 PASS
DispatchCheck: new EmptyImpl(){} implements WorldGenLevel 可空体编译；getSeed→0L ensureCanWrite→false setCurrentlyGenerating/addFreshEntityWithPassengers ok；
  7 个 SRG 别名 ok；WorldGenLevel→LevelTimeAccess/LevelSimulatedRW 无需 cast；dayTime→0L getMoonBrightness→0F getTimeOfDay(0.5F)→0F getMoonPhase→0；
  instanceof LevelSimulatedRW / EntityGetter / LevelReader / LevelHeightAccessor / BlockGetter / SignalGetter 全 true
```
**[3] AFTER + 级联 overlay（/tmp，4 个非本人 token）**：ShapeCheck **30/0**；DispatchCheck **13/0**；ServerLevelDispatch **7/0**
```
PASS WorldGenLevel <- ServerLevel  (real: aqu implements dds)
PASS source: ServerLevel assignable to WorldGenLevel / LevelSimulatedRW / LevelTimeAccess without cast
PASS WorldGenLevel.getSeed() on ServerLevel -> 0L (invokeinterface resolves, no ICCE/NSME)   ← probe 显示分发到 ServerLevel.getSeed（类方法覆盖 default，语义正确）
PASS WorldGenLevel.ensureCanWrite(null) on ServerLevel -> false                             ← probe 显示落到 WorldGenLevel.ensureCanWrite 的 default 体
PASS WorldGenLevel.setCurrentlyGenerating(null) on ServerLevel ok                           ← 分发到 ServerLevel 自有方法
PASS LevelTimeAccess.dayTime() on ServerLevel -> 0L ; getMoonPhase() -> 0 ; LevelSimulatedRW instanceof ServerLevel ok
```

## REQUESTS

1. **ServerLevel 缺真实 token `implements WorldGenLevel`（非本人文件，1 token）**：`src/net/minecraft/server/level/ServerLevel.java` 第 8 行
   `implements net.minecraft.world.level.BlockGetter, …` → `implements net.minecraft.world.level.WorldGenLevel, net.minecraft.world.level.BlockGetter, …`。
   依据：真实 1.20.4/1.21.1 `class and/aqu(ServerLevel) extends ctp/dcw(Level) implements cuk/dds(WorldGenLevel)`。生成器 "v9.1 inheritance" 行漏了这条边（偏差先于本任务存在）。
   影响：缺它时 `WorldGenLevel.class.isAssignableFrom(ServerLevel.class)==false`，mod 对 ServerLevel 做 `checkcast WorldGenLevel`（世界生成/结构检查路径）仍会 ClassCastException；
   `Level` 本身**不应**加（真实 dcw 不是 WorldGenLevel，冒烟作负对照）。overlay 已验证：加 token 后编译 EXIT=0、ServerLevelDispatch 7/7。
2. **3 个 CraftBukkit 桩 `extends WorldGenLevel`（class→interface 后不再编译，非本人文件）**：
   - `src/org/bukkit/craftbukkit/util/TransformerGeneratorAccess.java` 第 8 行：`extends net.minecraft.world.level.WorldGenLevel` → `implements …`
   - `src/org/bukkit/craftbukkit/util/TransformerLevelAccessor.java` 第 8 行：同上
   - `src/org/bukkit/craftbukkit/util/BlockStateListPopulator.java` 第 6 行：`extends net.minecraft.world.level.WorldGenLevel implements net.minecraft.world.level.LevelHeightAccessor` → `implements net.minecraft.world.level.WorldGenLevel, net.minecraft.world.level.LevelHeightAccessor`
   因 WorldGenLevel 现已全 default，三者无需补任何方法体（overlay 验证 EXIT=0）。注：这 3 个文件不在本人 5 文件闭包内，故不影响本任务 COMPILE，但在下一次全树编译前必须由归属代理落地。
3. **（可选，后续）LevelSimulatedReader / LevelWriter 桩补齐**：真实 `ddb extends ddc,dde`。若日后补这两个全 default 接口，只需在 `LevelSimulatedRW` 的 extends 列表加 2 token；已核实其 8 个成员
   （isStateAtPosition/isFluidAtPosition/getBlockEntity(BlockPos,BlockEntityType)/getHeightmapPos；setBlock×2/removeBlock/destroyBlock）在 LevelReader/BlockGetter/BlockAndTintGetter/LevelHeightAccessor/SignalGetter/CollisionGetter/EntityGetter 中均无声明 → 不会 unrelated-defaults。
   在此之前，mod 若对 `LevelSimulatedRW` 类型接收者 invokeinterface 这 8 个方法仍会 NoSuchMethodError（但 assignable/checkcast 已通，较之前 NoClassDefFoundError 是严格改善）。
4. **（可选）ServerLevelAccessor 真实 2 成员**：`MinecraftServer getServer()` abstract（树内由 LevelAccessor default 提供）与 `default void addFreshEntityWithPassengers(Entity)`（树内暂留 WorldGenLevel）。归属代理若补齐，可把 WorldGenLevel 中的 addFreshEntityWithPassengers default 删除（纯冗余）。
5. `docs/inheritance/inheritance-map.properties` / `inheritance-gaps.txt` / `resources/nexus/obf/runtime_mappings.tiny` 中若记录了 `WorldGenLevel` 的 class 形态或 `ServerLevel implements` 列表，需同步（非本人文件，未动）。
