# Round 6 · SA-6.3 — FileConfiguration.isBoolean 缺口根修 + config API 全面审计

## STATUS
DONE（根修落地 + 字节码引用面 29/29 存在性审计 + set/isBoolean 往返冒烟 30 断言 PASS + 全树编译 PASS）。
改动文件（仅领地内 2 个）：
- `src/org/bukkit/configuration/MemorySection.java`（+6 方法：isInt/isBoolean/isDouble/isLong/isVector/isOfflinePlayer）
- `src/org/bukkit/configuration/file/FileConfiguration.java`（仅类 Javadoc 补"is* 家族解析说明"，无方法体改动——见 ROOT-CAUSE）
纪律：未改 src/net/minecraft；无手写 ASM；未 git 操作；未启动游戏；未写回共享 build/（全部编译/冒烟在 /tmp/sa6_3_* 与 /home/z/sa6_3_scratch 隔离目录）。

## ROOT-CAUSE
报错：`NoSuchMethodError: 'boolean org.bukkit.configuration.file.FileConfiguration.isBoolean(java.lang.String)'`。

调用点（GriefPrevention.jar javap 实证，`me.ryanhamshire.GriefPrevention.GriefPrevention.loadConfig`，offset 1777/1804）：
```
if (config.isBoolean("GriefPrevention.LimitPistonsToLandClaims") && !config.getBoolean(...)) config_pistonMovement = EVERYWHERE_SIMPLE;
if (config.isBoolean("GriefPrevention.CheckPistonMovement") && !config.getBoolean(...)) config_pistonMovement = IGNORED;
```
（旧版配置键迁移分支；同方法另有 `isList("GriefPrevention.Siege.BreakableBlocks")` → `getStringList`。）

缺口位置：真实 Bukkit 中 is* 家族（isInt/isBoolean/isDouble/isLong/isList/isVector/isOfflinePlayer/isItemStack/
isConfigurationSection）**全部声明于 MemorySection**，FileConfiguration 自身不声明任何 is*。字节码以
`FileConfiguration` 为 owner 的 invokevirtual 由 JVM（JVMS 5.4.3.3）沿 FileConfiguration → MemoryConfiguration
→ MemorySection 上溯解析；本仓库整条链此前均无 `isBoolean` → NoSuchMethodError。
基线复现：同一审计工具对 `dist/nexus-loader.jar`（修前产物）解析 → `MISS FileConfiguration.isBoolean:(Ljava/lang/String;)Z`，
其余 28/29 OK——与报错逐一吻合。

## AUDIT（字节码引用面 × 编译产物存在性，JVMS 5.4.3.3 解析语义）
引用面提取：`javap -c -p` 全量反编译 GriefPrevention.jar / EssentialsX-2.20.1.jar / Dynmap-3.7-beta-8-spigot.jar，
grep `org/bukkit/configuration` 的 Method/InterfaceMethod/Field/class 引用 → 去重 **29 个方法引用**
（GP 25 个 FileConfiguration/YamlConfiguration/Options 成员 + EssentialsX/Dynmap 各 9 个，均被 GP 集合覆盖；
EssentialsX/Dynmap 对 Bukkit config 的引用全部来自 bstats Metrics，Dynmap 核心走自有 ConfigurationNode，无嵌套 jar）。
存在性核对：反射按"owner → 超类 → 超接口"逐级查找 public 同名同描述符方法。

| 产物 | 结果 |
|---|---|
| dist/nexus-loader.jar（修前基线） | **28/29**，MISS = `FileConfiguration.isBoolean:(Ljava/lang/String;)Z` |
| /tmp/sa6_3_classes（任务编译命令产物） | **29/29** |
| /tmp/sa6_3_full/classes（全树 7825 文件编译产物） | **29/29** |

29 个引用清单（修后全部 OK）：FileConfiguration.{set, getBoolean×2, getInt(S,I), getString×2, getStringList, getDouble(S,D),
isBoolean, isList, options, save(String)}；YamlConfiguration.{<init>, addDefault, getBoolean×2, getLong(S,J), getString,
getStringList, isSet, loadConfiguration(File), loadFromString, options, save(File), saveToString, set}；
FileConfigurationOptions.header(String)；YamlConfigurationOptions.{copyDefaults(Z), header(String)}。
审计工具：`/home/z/sa6_3_scratch/ConfigAudit.java` + `refs.txt` + `audit_result.txt`。

## CHANGES
### MemorySection.java（根修）
在 `isList` 之后新增"is* 类型判定家族"段（含根因注释），6 个 public 方法，语义严格对齐真实 Bukkit
`MemorySection`（`get(path) instanceof 精确类型`，含 defaults 层回退，不做 String→目标宽化）：
- `isInt(String)` → `instanceof Integer`；`isLong(String)` → `instanceof Long`；`isDouble(String)` → `instanceof Double`
  （与本仓库 YAML 解析器产出一致：int 范围 Integer、溢出 Long、小数 Double）
- `isBoolean(String)` → `instanceof Boolean`（**本缺口**；"true" 字符串不是 Boolean，getBoolean 才解析字符串）
- `isVector(String)` → `instanceof org.bukkit.util.Vector`；`isOfflinePlayer(String)` → `instanceof org.bukkit.OfflinePlayer`
（均 BehaviorProbe.record 留痕，与既有 is* 同模式。）
已有且核对无误：isString/isList/isItemStack/isConfigurationSection/contains/isSet。
因 `ConfigurationSection.java` 不在本代理领地，新方法未加 `@Override`（接口未声明；MemorySection 是仓库内唯一实现类）。

### FileConfiguration.java
类 Javadoc 追加 "is* 家族说明（SA-6.3）"：说明 owner=FileConfiguration 的 is* 调用由超类链解析、已在 MemorySection
补齐、本类不重复声明（保持真实 Bukkit 的 FileConfiguration 方法表形态）。

## COMPILE
任务指定命令：
```
javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa6_3_classes \
  src/org/bukkit/configuration/file/FileConfiguration.java src/org/bukkit/configuration/MemorySection.java
→ EXIT=0（隐式编译 502 个依赖类，无 error）
```
编译产物描述符（javap）：`public boolean isBoolean(java.lang.String)` / isInt / isDouble / isLong / isVector / isOfflinePlayer
均在 `org.bukkit.configuration.MemorySection`。
全树回归：`find src -name '*.java'`(7825) → `javac ... -d /tmp/sa6_3_full/classes` → **EXIT=0**（仅 ForgeKernel 既有 2 条 Unsafe 警告）。

## SMOKE（/home/z/sa6_3_scratch/SmokeIsBoolean.java）
以 **FileConfiguration 为静态类型** 调用（javap 核对冒烟类字节码：`invokevirtual FileConfiguration.isBoolean:(Ljava/lang/String;)Z` ×13
——与 GriefPrevention 的 owner/描述符完全一致，复现同一 JVM 解析路径）：
1. set + isBoolean 往返：`set(k, TRUE/FALSE)` → `isBoolean(k)=true`；`getBoolean` 往返 true/false；String 值/缺失键 → false；
   Integer 值 → isBoolean=false；isList/getStringList(2)/isInt(Integer)/isLong(Long)/isDouble(Double)/isInt(Long)=false。
2. YAML 解析路径（loadFromString）：`true/false` → isBoolean true；裸字符串 → false；带引号 `"true"` → isBoolean false
   但 getBoolean=true（无宽化 + 解析分离，真实语义）；GP 迁移分支形态：LimitPistonsToLandClaims=true 不触发、
   CheckPistonMovement=false 触发 IGNORED 迁移。
3. defaults 层：defaults 命中 → isBoolean true；isSet 仍忽略 defaults（既有语义不变）；MemorySection/YamlConfiguration 静态类型同样可达。
4. 其余 is*：isOfflinePlayer/isVector 非目标类型 false；isConfigurationSection(nested)/isString/contains 正常。
结果：`SMOKE OK: 30 assertions passed`（对 /tmp/sa6_3_classes 与 /tmp/sa6_3_full/classes 各跑一遍，均 EXIT=0）。

## REQUESTS / NEXT
1. **重建 dist**：`dist/nexus-loader*.jar` 仍是修前产物（基线 MISS 可复现）。请由构建负责人执行 `scripts/build.sh`
   （全树 javac 已验证 EXIT=0），使 isBoolean 进入发布 jar；随后在真实轮次加载 GriefPrevention 验证 NSME 消失。
   javap 审计表明 GP/EssentialsX/Dynmap 对 config API 的 29 个引用已全部可解析，若再出 NSME 应在 config API 之外。
2. `src/org/bukkit/configuration/ConfigurationSection.java`（非本代理领地，低优先）：真实 Bukkit 在接口上声明
   isInt/isBoolean/isDouble/isLong/isVector/isOfflinePlayer；若补上这 6 条声明，`ConfigurationSection` 类型的调用方
   也可编译通过（当前 src 无此类调用方，运行时无影响）。
3. 冒烟/审计工具留在 `/home/z/sa6_3_scratch/`（ConfigAudit.java、SmokeIsBoolean.java、refs.txt、audit_result.txt），
   可并入回归脚本作为 config API 面的持续守卫（refs.txt 由三插件 javap 提取，可扩展到全部语料插件）。
