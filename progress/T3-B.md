# T3-B Bukkit Configuration 行为化深化

## 任务（来自派发）
- 审查 src/org/bukkit/configuration/ 全部类，把"配置持久化读写链"行为化：
  点分路径导航 / addDefault+copyDefaults / 类型化读取 / createSection / getKeys/getCurrentPath
  递归收集 / YamlConfiguration 最小真实 YAML 读写 / MemorySection 语义补全
- 独占：src/org/bukkit/configuration/**（含 file/、serialization/ 子包）；禁改其他目录
- 每文件 javac 单命令验证；严禁 UnsupportedOperationException；不 commit

## 语料证据提取（2026-12-31 14:44 开工，方法ref全量扫描）
语料源（jar 解包 + javap -v 全量 Methodref/InterfaceMethodref/MethodHandle 扫描）：
- components: Chunky-Bukkit-1.4.40 / CoreProtect-CE-25.0 / DiscordSRV / worldedit-bukkit×2 / slimefun
- plugin_recon: FancyHolograms / FastAsyncWorldEdit-Paper / SkinsRestorer / multiverse-core

### 关键发现（当前面 = 潜在运行时故障）
| # | 证据 | 当前 src 状态 | 后果 |
|---|------|--------------|------|
| K1 | `ConfigurationSection.set:(Ljava/lang/String;Ljava/lang/Object;)V` invokeinterface ×126+26，另有 YamlConfiguration/FileConfiguration/MemorySection 同描述符 invokevirtual ×20+5+7 | 接口声明 `Object set(...)`（返回类型错） | 描述符不匹配 → 152+ 调用点 NoSuchMethodError |
| K2 | `MemorySection.set` 出现在 **LambdaMetafactory bootstrap** REF_invokeVirtual（SkinsRestorer StoredData） | `MemorySection.java 不存在` | lambda 物化时 NoClassDefFoundError |
| K3 | Slimefun LocalizationService 异常表 `catch InvalidConfigurationException`（Verifier 要求 Throwable 子类） | 纯类，不 extends 任何东西 | 装载该类即 VerifyError |
| K4 | CoreProtect ItemUtils: `checkcast DelegateDeserialization` + `invokeinterface value()`（注解读取） | 普通类+实例方法 value() | invokeinterface 非接口 → IncompatibleClassChangeError |
| K5 | CoreProtect BlockMetaCodec/EntityDataCodec: `invokestatic ConfigurationSerialization.deserializeObject/getAlias/getClassByAlias` | 实例方法 | invokestatic 落到实例方法 → ICCE/NSME |
| K6 | multiverse MultiverseCore: `invokestatic ConfigurationSerialization.registerClass(Class)V` ×3 | 无此方法 | NSME |
| K7 | multiverse NullSpawnLocation 带运行时注解 `org.bukkit.configuration.serialization.SerializableAs(value="MVNullLocation ...")` | 类不存在 | 注解静默丢失（可反射验证为 null，注册链断） |
| K8 | bstats Metrics（CoreProtect/WorldEdit/Chunky/DiscordSRV 四份拷贝）：addDefault×20 → options().header(str).copyDefaults(true) → save → getString/getBoolean 回读 | options() 每次 new（无缓存）、addDefault 直写主 map、无 defaults 层 | copyDefaults 标志丢失；addDefault 语义不符（真语义=写 defaults 层） |
| K9 | `MemoryConfiguration."<init>":()V` ×11 + `set(String,Object)V` ×7 + `getInt(String)I`（multiverse MemoryConfigurationHandle） | 2 方法空壳桩（getInt 恒 0） | 读配置行为=假 |
| K10 | `FileConfiguration.getItemStack(String)ItemStack`（Slimefun Config）/ `ConfigurationSection.getItemStack(String,ItemStack)` + `isItemStack`（SkinsRestorer XItemStack）/ `getIntegerList`（Slimefun）/ `isLong/isInt/isDouble/isBoolean/isString`（FAWE→FileConfiguration 表面） | 缺失 | NSME |
| K11 | `YamlConfiguration.load:(Ljava/lang/String;)V`（multiverse）/ `setInlineComments(String,List)V` ×2（FAWE）/ `saveToString` / `YamlConfigurationOptions.width(I)`（FAWE） | 缺失 | NSME |
| K12 | `FileConfigurationOptions.setHeader:(Ljava/util/List;)` / `copyHeader()Z`（Chunky BukkitConfig） | 缺失 | NSME |
| K13 | `ConfigurationSection.createSection(String)` invokeinterface ×15 + YamlConfiguration.createSection ×4（multiverse/FancyHolograms） | 缺失 | NSME |
| K14 | `ConfigurationSection.getConfigurationSection(String)` invokeinterface ×43+（multiverse/FancyHolograms/SkinsRestorer/Slimefun） | 仅 FileConfiguration 实现有；接口面仅 Configuration 假 default | invokeinterface NSME |
| K15 | `ConfigurationSection.getCurrentPath()String` / `getValues(Z)Map` / `isList` / `isString` / `getLong(String)J` / `getString(String,String)` / `getDouble(String,D)` / `getInt(String,I)` invokeinterface 各 1-13 | 缺失/部分缺失 | NSME |

### FAWE 影子拷贝 = 完整真签名参照
`com.fastasyncworldedit.core.configuration.MemorySection`（Bukkit API 全量拷贝）给出真实
MemorySection 方法集：getKeys/getValues/contains/isSet/getCurrentPath/getName/getRoot/getParent/
addDefault/getDefaultSection/set/get×2/createSection×2/getString×2/isString/getInt×2/isInt/
getBoolean×2/isBoolean/getDouble×2/isDouble/getLong×2/isLong/getList×2/isList/getStringList/
getIntegerList/getBooleanList/getDoubleList/getFloatList/getLongList/getByteList/getCharacterList/
getShortList/getMapList/getConfigurationSection/isConfigurationSection —— 本任务据此实现。

## 修改文件清单（全部在独占目录内）
1. `src/org/bukkit/configuration/ConfigurationSection.java` — 全量真签名接口（K1/K14/K15 修复）
2. `src/org/bukkit/configuration/Configuration.java` — extends ConfigurationSection；addDefault/addDefaults×2/setDefaults/getDefaults（真实 defaults 层契约）
3. `src/org/bukkit/configuration/MemorySection.java` — 新建：嵌套节引擎（K2）
4. `src/org/bukkit/configuration/MemoryConfiguration.java` — 重写：extends MemorySection implements Configuration（K9）
5. `src/org/bukkit/configuration/InvalidConfigurationException.java` — extends Exception + 4 构造器（K3）
6. `src/org/bukkit/configuration/file/FileConfiguration.java` — extends MemoryConfiguration；+load(String)；options() 惰性缓存
7. `src/org/bukkit/configuration/file/YamlConfiguration.java` — 重写：嵌套 YAML 子集读写（自带 parser/serializer）
8. `src/org/bukkit/configuration/file/FileConfigurationOptions.java` — +setHeader(List)/getHeader()
9. `src/org/bukkit/configuration/file/YamlConfigurationOptions.java` — +width(int)/width()
10. `src/org/bukkit/configuration/serialization/ConfigurationSerializable.java` — 抽象 serialize()
11. `src/org/bukkit/configuration/serialization/ConfigurationSerialization.java` — 全 static 注册表 + 反序列化尽力构造
12. `src/org/bukkit/configuration/serialization/DelegateDeserialization.java` — 改为 @interface（K4）
13. `src/org/bukkit/configuration/serialization/SerializableAs.java` — 新建 @interface（K7）

## 状态
- [x] 语料证据提取（本表）
- [ ] 13 文件实现
- [ ] javac 编译验证
- [ ] 行为语义清单定稿

## 发现的问题
- 见 K1–K15（当前 dual_end 80 槽以 mod 为主，plugin 槽未铺开，故 K 系尚未在 nexus-loader.log 爆发；
  但 K3 属 VerifyError 家族、K4/K5 属 ICCE 家族，与主代理靶谱同根——配置面是下一层故障面）

## 编译状态
- 待实现后记录
