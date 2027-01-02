# Round 8 · SA-8.5 — Bukkit Material 三方法缺口补齐（isTransparent / getData / getId）

## STATUS

DONE（三方法全部补齐 + EssentialsX 17 方法审计面复核 + 冒烟全绿；EssentialsX `onEnable`
越过 `LocationUtil.<clinit>` 卡点，推进到下一缺口 `Command.setDescription` 链式签名，已出具精确请求）。

- 仅改 `src/org/bukkit/Material.java`（2424 → 2616 行）。未 git 操作、未启动游戏、未手写 ASM
  触碰 net/minecraft 类、未触碰他人文件。
- 编译：任务指定命令 `EXIT=0`。
- 回归：`BukkitApiSelfTest` → `PASS (263 assertions)`（与 SA-3.6/SA-6.4/SA-7.4 基线一致）。
- 冒烟：纯 JVM `SA85-SMOKE: ALL PASS (18/18)`，真实 `EssentialsX-2.20.1.jar` 走完整
  `BukkitKernel.loadPlugin` 链，**`Material.isTransparent` NSME 消失**。

## CHANGES（全部在 `src/org/bukkit/Material.java`）

对 EssentialsX 全 jar（1088 类）常量池扫描（`results/sa85_smoke/material_refs.txt`）：
`org/bukkit/Material` 成员引用面 = **17 方法 + 40 字段**，缺失恰 3 个方法（与 SA-7.4 审计一致）：

| 缺失方法 | 引用方（EssentialsX） | 真实 Bukkit 契约 |
|---|---|---|
| `isTransparent()Z` | `LocationUtil`（**onEnable 卡点**） | 不遮光方块判定（@Deprecated） |
| `getId()I` | User / Commanditemdb / Commandrepair / LegacyItemDb / MaterialUtil | pre-flattening 数据值 id（@Deprecated） |
| `getData()Ljava/lang/Class;` | Worth | 关联 legacy MaterialData 类型（@Deprecated） |

### 1. `isTransparent()`

- **语义**：真实契约 "Check if the material is a block and does not block any light"。真实实现先
  gate 在 `isBlock()` 上，但本树 `isBlock()` 是探针默认 `false`（无方块注册表），照搬会退化为
  全 false——故直接以**枚举属性表**判定（只收现代方块材质，`LEGACY_*` 恒 false）。
- **表结构**：显式清单 `TRANSPARENT_NAMES`（空气族/水/火/植物/作物/藤蔓/轨道/红石元件等散点）
  + 名称族规则 `isTransparentName`（`_LEAVES`/`_GLASS`/`_GLASS_PANE`/`_SAPLING`/`_FENCE`/
  `_FENCE_GATE`/`_WALL`/`_DOOR`/`_TRAPDOOR`/`_BUTTON`/`_PRESSURE_PLATE`/`_SIGN`/`_BANNER`/
  `_HEAD`/`_SKULL`/`_CARPET`/`_CANDLE`/`_RAIL`/`_TORCH`/`_CHAIN`/`_LANTERN`/`_CAULDRON`/
  `_CORAL*`/`_LIGHTNING_ROD`/`POTTED_` 前缀）。`TINTED_GLASS` 显式排除（1.17 起遮光）。
  楼梯/台阶不收录（虽不遮光但玩家不可占位——EssentialsX HOLLOW 语义为"可站入"）。
- **结果**：2307 常量中 557 个 transparent；`AIR/CAVE_AIR/VOID_AIR/玻璃族/树叶族/栅栏族/墙/
  门/栏杆/火把/水` true，`STONE/OBSIDIAN/GLOWSTONE/TINTED_GLASS/LEGACY_*` false。
- 不记 `BehaviorProbe`：属性表给的是真实值（非探针默认），且 `LocationUtil.<clinit>` 会以
  `values()` 全量调用（2307 次），留痕会冲刷 8192 条环形缓冲内的其他证据。

### 2. `getId()`

- **数据来源**：`data/components/worldedit-bukkit-7.2.20.jar` 捆绑的
  `com/sk89q/worldedit/world/registry/legacy.json`（权威 pre-flattening 数据值表），以
  `results/sa85_smoke/harness/LegacyExtract.java` 程序化导出——**非手写记忆表**
  （导出规则：方块 id 优先于物品 id；data==0 基态优先；技术态显式覆盖：双台阶 43/125/181→
  44/126/182、点燃红石火把 75/76→76、未点燃熔炉 62→61、dead_bush 31/32→32、pumpkin 补 86、
  RED_BED 与其余 15 色床统一取物品 id 355）。
- **规模**：698 项 `"常量名=legacy id"`（`LEGACY_ID_TABLE`，7 项/行紧凑排版），构建期一次
  解析进不可变 `LEGACY_IDS` map。无对应（1.13+ 新材质、`LEGACY_*` 常量）→ `-1`（与真实
  Bukkit 一致）。代表性验证：`AIR=0 STONE=1 GRANITE=1 GLASS=20 OAK_LOG=17 GLOWSTONE=89
  OAK_SIGN=63 OAK_DOOR=64 DIAMOND=264 IRON_PICKAXE=257 MUSIC_DISC_13=2256`。
- 不记 `BehaviorProbe`：纯数据查表，且 `MaterialUtil.convertToMaterial` 会以 `values()` 全量调用。

### 3. `getData()`

- 签名按 EssentialsX 链接形 `()Ljava/lang/Class;`（泛型 `Class<? extends org.bukkit.material.MaterialData>`，
  与真实 Bukkit 同形）；实现返回既有 legacy 数据面字段 `data`（`public transient Class<?> data`，
  恒 null = ABSENT，与该字段注释"无注册表——null 为 ABSENT 语义"同口径）。
  EssentialsX `Worth` 仅在 `PRE_FLATTENING` 分支判 null，现代版本恒 false，不改变其控制流。
- 附注：任务书写的"getData()（返回 legacy data 值或 0）"与 jar 实际链接形不符——
  `Worth` 的常量池是 `getData:()Ljava/lang/Class;`，返回数值会继续 NSME，已按字节码事实实现。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "lib/*" -sourcepath src -d /tmp/sa8_5_classes src/org/bukkit/Material.java
COMPILE_EXIT=0        # -sourcepath 传递编译依赖闭包 514 类
```

`javap -cp /tmp/sa8_5_classes org.bukkit.Material` 复核三描述符在位：
`public boolean isTransparent()` / `public int getId()` /
`public java.lang.Class<? extends org.bukkit.material.MaterialData> getData()`。

## SMOKE（纯 JVM，不启动游戏/服务端）

夹具与证据：`results/sa85_smoke/`（`harness/Smoke.java`、`smoke.out`、`selftest.out`、
`material_refs.txt`（17 方法/40 字段审计）、`command_refs.txt`（下一缺口审计）、
`legacy_id_table.txt`（698 项表导出）、`harness/LegacyExtract.java`（表导出器））。运行：

```
# /tmp/sa8_5_cp 只含新编译的 org/bukkit/Material.class（前置遮蔽 dist 旧版，模拟重建后的 dist）
java -Dnexus.home=results/sa85_smoke/home \
  -cp "/tmp/sa8_5_cp:results/sa85_smoke/harness:dist/nexus-loader.jar:lib/*" Smoke
== SMOKE SUMMARY: PASS=18 FAIL=0 ==
SA85-SMOKE: ALL PASS        RUN_EXIT=0

java ... -cp "/tmp/sa8_5_cp:dist/nexus-loader.jar:lib/*" nexus.bukkit.BukkitApiSelfTest
BUKKIT-API SELFTEST: PASS (263 assertions)   EXIT=0
```

| 断言 | 结果 |
|---|---|
| A1 17 个 EssentialsX 引用的 Material 方法全部反射解析 | PASS |
| A2 描述符 `isTransparent()Z` / `getId()I` / `getData()Ljava/lang/Class;` | PASS |
| A3 `getData` 泛型返回 `? extends MaterialData`（真实 Bukkit 形态） | PASS |
| A4 40 字段面：39 个现代名直接解析；`MONSTER_EGG` 为 pre-flattening 专用引用（`SpawnEggRefl` 现代服务器不加载，真实现代 Bukkit 同样无此字段），且 `LEGACY_MONSTER_EGG` 在位 | PASS |
| B1-B3 isTransparent 表：空气/玻璃/树叶/栅栏/墙/门/栏杆/火把/水 true；实心方块 + `TINTED_GLASS` + `LEGACY_*` false；557/2307 | PASS |
| C1-C3 getId：代表性 legacy id 全对；无对应返 -1；convertToMaterial 式首个命中 20→GLASS / 1→STONE / 264→DIAMOND | PASS |
| D1-D2 getData 返 null（ABSENT）；`MaterialData(Material,byte)` 构造在位（convertToMaterial 依赖） | PASS |
| E1 ChatColor 修复回归（MAGIC/getByChar，SA-7.4 基线） | PASS |
| F1/F1b **`Material.isTransparent` NSME 消失**；链上无 `Material.getData`/`getId` NSME | PASS |
| F2 前三层不复发（无 ChatColor MAGIC/getByChar 错、无版本串 IAE、无 CraftServer CNFE） | PASS |
| F3/F5 阶段 `ON_ENABLE`、插件名来自自身 jar、下一缺口被抽出 | PASS |

### EssentialsX 推进实证（同一真实 jar）

| 轮次 | `onEnable` 失败点 | 主因 |
|---|---|---|
| SA-7.4 终态 | `Settings._isWaterSafe` → `LocationUtil.<clinit>:46` | `NoSuchMethodError: Material.isTransparent()` |
| **本轮终态** | 命令注册期（`Essentials.onEnable` 深部） | **`NoSuchMethodError: org.bukkit.command.Command org.bukkit.command.Command.setDescription(java.lang.String)`** |

诊断佐证：`LocationUtil` 已过点（HOLLOW/TRANSPARENT 材质集合构建成功），配置模板创建、
userdata 检查均已走过，失败点推进到命令注册的链式 setter 调用（EssentialsX 惯用
`cmd.setDescription(...).setUsage(...)` 链式写法）。`onDisable` 的 `Backup.setPendingShutdown` NPE
为 `handleCrash → setEnabled(false)` 的次生异常（SA-6.4/SA-7.4 已解释），主因看 plugin log tail 末条。

## REQUESTS

1. **R8-5-1（`src/org/bukkit/command/Command.java` 属主，EssentialsX 当前实际卡点）**：
   常量池扫描（`results/sa85_smoke/command_refs.txt`）显示 EssentialsX 引用 `Command` 的 10 个方法，
   当前缺/错 3 个，建议一次补齐：
   - `setDescription(String)` 与 `setUsage(String)`：本树返回 `void`，真实 Bukkit 返回 `Command`
     （链式 fluent，描述符 `(Ljava/lang/String;)Lorg/bukkit/command/Command;`）——**当前卡点**，
     返回 void 即 NSME（方法描述符含返回类型）。
   - `tabComplete(CommandSender, String, String[])`：本树完全缺失（EssentialsX 的
     `Essentials`/`EssentialsCommand` 引用）——修掉前两个后即下一个 NSME。
2. **R8-5-2（主代理，重建 dist）**：本轮 `Material` 修复需随下次 `scripts/build.sh` 重建进入
   `dist/nexus-loader.jar`。`Material.java` 常量池无 `net/minecraft` 引用（依赖面为
   `org.bukkit.*` + `nexus.runtime.BehaviorProbe`），按 split-kernel 规则不会被下沉，留在
   agent jar 侧；冒烟已用"新 class 前置遮蔽 dist"验证等效形态。
3. **R8-5-3（后续排查口径，备忘）**：`Material.MONSTER_EGG`（SpawnEggRefl 引用）是
   pre-flattening 专用代码路径——真实现代 Bukkit 同样无此字段（现代名 `LEGACY_MONSTER_EGG`，
   本树在位），该引用不构成缺口；同理 `getId()` 的数据位转换（如 263:1→CHARCOAL）依赖
   `UnsafeValues.fromLegacy` 的数据位映射，属 `UnsafeValues.java` 属主范围，本轮未触碰。
