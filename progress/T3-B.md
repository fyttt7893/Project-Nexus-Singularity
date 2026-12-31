# T3-B Bukkit Configuration 行为化深化（已完成收尾验证 2026-12-31 15:20）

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
addDefault/getDefaultSection/set/set×2/createSection×2/getString×2/isString/getInt×2/isInt/
getBoolean×2/isBoolean/getDouble×2/isDouble/getLong×2/isLong/getList×2/isList/getStringList/
getIntegerList/getBooleanList/getDoubleList/getFloatList/getLongList/getByteList/getCharacterList/
getShortList/getMapList/getConfigurationSection/isConfigurationSection —— 本任务据此实现。

## 修改文件清单（已核对全部入库 @69cfae8，工作树无未提交改动）
`git show 69cfae8 --stat=250 | rg bukkit/config`：13/13 文件全部在提交内，行数与实现一致：

1. `src/org/bukkit/configuration/ConfigurationSection.java`（+73）— 全量真签名接口（K1/K14/K15）
2. `src/org/bukkit/configuration/Configuration.java`（+33）— extends ConfigurationSection；addDefault/addDefaults×2/setDefaults/getDefaults
3. `src/org/bukkit/configuration/MemorySection.java`（新建 683 行）— 嵌套节引擎（K2）
4. `src/org/bukkit/configuration/MemoryConfiguration.java`（+95）— defaults 层宿主（K9）
5. `src/org/bukkit/configuration/InvalidConfigurationException.java`（+36）— extends Exception + 4 构造器（K3）
6. `src/org/bukkit/configuration/file/FileConfiguration.java`（+60）— 抽象文件面 + load(String) + options() 惰性缓存
7. `src/org/bukkit/configuration/file/YamlConfiguration.java`（616 行重写）— 自带 parser/serializer 的行为级 YAML
8. `src/org/bukkit/configuration/file/FileConfigurationOptions.java`（+33）— setHeader(List)/getHeader()（K12）
9. `src/org/bukkit/configuration/file/YamlConfigurationOptions.java`（+21）— width(int)/width()（K11）
10. `src/org/bukkit/configuration/serialization/ConfigurationSerializable.java`（+16）— 抽象 serialize()
11. `src/org/bukkit/configuration/serialization/ConfigurationSerialization.java`（+203）— 全 static 注册表（K5/K6）
12. `src/org/bukkit/configuration/serialization/DelegateDeserialization.java`（+25）— @interface（K4）
13. `src/org/bukkit/configuration/serialization/SerializableAs.java`（+23）— 新建 @interface（K7）

### 逐文件实现完整性核对（收尾第 1 步，全部通过）
- 点分键路径导航：`MemorySection.set/get/navigateOwn/containerOf/liveChild`——set("a.b.c") 沿路径逐级建节（LinkedHashMap 保序）、get 沿点分导航（活节+原始 Map 双形态下钻）、value=null 删除不建中间节、深路径撞标量 lenient 覆写（真实 Bukkit 抛 IAE，行为级不抛，有留痕）。
- addDefault+defaults 回退：`MemoryConfiguration.addDefault(s)×3/setDefaults/getDefaults` 写 defaults 层不污染主 map；`MemorySection.get/contains` 主层未命中回退根配置 defaults 全路径查询；`isSet` 只看本层（bstats serverUuid 语义）。
- 类型化读取：getInt/getBoolean/getDouble/getLong（1/2 参）、getString（非串值 toString 化=真实语义）、getList/isList、getStringList（永不 null）、getIntegerList（逐项转换+跳坏项）、getItemStack/isItemStack（同引用回读）。
- createSection 父子关联：双参建节/取已存同实例（assertSame）、getCurrentPath=点分全路径、getName=末段、getParent/getRoot 一致、子节 set 反映到根（同一棵树）。
- getKeys 递归：deep=true 输出 "a.b.c" 全路径含中间节（mapChildrenKeys 语义），deep=false 仅直接子键；getValues 同构。
- YamlConfiguration 行为级序列化：嵌套缩进解析（缩进栈）、"- item" 块列表（含深缩进归属）、行内 [a, b] 列表、布尔/整数/超界 Long/浮点/单双引号（引号=类型保真）、'#' 引号感知注释、空键→空节；写侧两空格缩进递归 + 类标量/特殊串双引号转义（往返类型稳定）+ header "# " 行 + copyDefaults 落盘合并 + save/load(File/String) + loadConfiguration(File/Reader/InputStream) 工厂 + setInlineComments/setComments 保态 + options() 协变 YamlConfigurationOptions。

## 编译证据
- 主构建：主代理已全量编译通过（BUILD OK @69cfae8，dist/nexus-loader.jar 1,874,848 B 含全部 13 文件改动；dist/lib/nexus-api.jar 同步重建）。
- 收尾只做探针编译（禁全量 build 守约）：源代码 0 改动，`git status --porcelain` 干净。

## 行为探针（收尾第 2-3 步）
- 文件：`/tmp/t3b/T3BProbe.java`（纯 JVM，不入库；暂存副本 `/home/z/t3b-probe/T3BProbe.java`）。
- 编译：`javac -proc:none -cp "src:lib/*" -d /tmp/t3b /tmp/t3b/T3BProbe.java` → **exit 0**。
  （比派发模板多 `lib/*`：探针引用 ItemStack（T3-E 域），其源码引用 net.kyori.adventure 真品三件（lib/ 下，主构建同源）；`-cp src` 单独不足——这是依赖面事实，非全量 build。）
- 运行：`java -cp "/tmp/t3b:src:lib/*" T3BProbe` → **exit 0，PASS=160 FAIL=0 TOTAL=160**（连跑两次结果一致：probe-run.log / probe-run2.log）。

### 断言清单（160 条，A–H 八组，全过）
| 组 | 覆盖 | 条数 | 结果 |
|----|------|------|------|
| A 点分路径导航 | set("a.b.c")/get 导航、中间节活体、null 删除不建中间节、标量 lenient 覆写、set(Map) 转活节 | 14 | 14 PASS |
| B defaults 层 | addDefault 不落主层/isSet 区分、contains 含 defaults、addDefaults(Map/Configuration) 拷贝语义、setDefaults 替换、defaults 节回退 getConfigurationSection/getDefaultSection、bstats serverUuid 场景 | 24 | 24 PASS |
| C 类型化读取 | getInt/Boolean/Double/Long（1/2 参、Integer/String/缺省/坏值）、getString toString 化、getIntegerList/getStringList/isList/getList、getItemStack 同引用、ConfigurationSection+Configuration 接口面分派 | 27 | 27 PASS |
| D createSection | getCurrentPath/getName/getParent/getRoot/assertSame、同一棵树 set 反映、重复建节同实例、createSection(path,map) 填充、已存中间节复用 | 10 | 10 PASS |
| E 键值递归收集 | getKeys(false/true) 顺序+全路径、子节相对键、getValues(false/true) | 6 | 6 PASS |
| F YAML 序列化 | 嵌套/块列表/行内列表/引号保型/引号内#/负数/超界 Long/浮点/空键/活树续写；**saveToString→loadFromString→saveToString 幂等**+9 键类型往返；options 缓存+协变、header/setHeader、width、copyDefaults 落盘合并（K8/bstats 全链）；save(File)/loadConfiguration(File)/load(String)；垃圾文本/缺文件容忍；setInlineComments | 43 | 43 PASS |
| G 序列化注册表 | '==' 提示反序列化→(Map) 构造器/valueOf 工厂链/@DelegateDeserialization 委托宿主构造、registerClass×2/getAlias/getClassByAlias/unregisterClass×2 闭环、absent 语义不抛、ICE 可 catch（K3 行为面） | 19 | 19 PASS |
| H K1–K15 签名面 | 反射逐项验证（见下表 K 映射）+继承链 Configuration→ConfigurationSection、Yaml→File→MemoryConfiguration→MemorySection | 17 | 17 PASS |

关键单项：**F15 往返幂等**（saveToString→loadFromString→saveToString 字节级相等）、F19 引号保型（"123" 往返仍 String）、B2/B23 isSet 与 contains 的 defaults 语义区分、D8 createSection 活节同一性、G6/G8/G10 三条反序列化构造链、H1 set 描述符 void。

### dist 产物描述符级证据（javap dist/nexus-loader.jar）
- `MemorySection.set(java.lang.String, java.lang.Object)` → **public void**（K1/K2 链接前提）
- `ConfigurationSection.set/getConfigurationSection/getItemStack×2/createSection×2` 抽象接口面齐全（K10/K13/K14）
- `ConfigurationSerialization.registerClass×2/unregisterClass×2/getClassByAlias/getAlias/deserializeObject` 全 **static**（K5/K6）
- `InvalidConfigurationException extends java.lang.Exception`（K3）

## K1–K15 收尾状态（全部解决 [x]，探针 H 组+行为组证据）
- [x] K1 set void 描述符（H1 + A 组；dist javap 复核）
- [x] K2 MemorySection 存在 + public void set（H2；SkinsRestorer lambda REF_invokeVirtual 绑定前提）
- [x] K3 ICE extends Exception（H3 + G17-G19；Slimefun 异常表不再 VerifyError）
- [x] K4 DelegateDeserialization @interface（H4 + G4/G9/G10）
- [x] K5 ConfigurationSerialization 全 static（H5 + G 组；CoreProtect invokestatic 链）
- [x] K6 registerClass(Class) static（H6 + G5）
- [x] K7 SerializableAs RUNTIME 注解（H7 + G2/G3；multiverse NullSpawnLocation 注册链）
- [x] K8 options() 惰性缓存 + addDefault 真语义 + copyDefaults 落盘合并（F25/F30-F35 + B 组 bstats 全链）
- [x] K9 MemoryConfiguration 行为化（H9 + C 组；getInt 不再恒 0）
- [x] K10 getItemStack/isItemStack/getIntegerList（H10 + C16-C24）
- [x] K11 load(String)/saveToString/setInlineComments/width（H11 + F29/F38/F42-43）
- [x] K12 setHeader(List)/copyHeader()Z（H12 + F28）
- [x] K13 createSection 双重载（H13 + D 组）
- [x] K14 getConfigurationSection 接口面（H14 + B18-B21/F2）
- [x] K15 类型化读取杂项面（H15 + C 组）

## 发现的缺陷/偏差（探针未失败；不直接改 src，交主代理裁定）
- **O1（低）** `MemorySection.getInt/getBoolean/getDouble/getLong` 对 String 值做了解析（"42"→42、"true"→true）；真实 Bukkit 仅 `instanceof Number/Boolean` 否则回退 def。本仓库 YAML 层未加引号标量已产出真实类型，差异仅出现在手工 set String 值的路径。探针 C2/C6/C9 按 IMPL-LENIENT 断言现行为并留痕。建议（若需严格对齐）：删除四个 typed read 的 String parse 分支。
- **O2（低）** `getIntegerList` 对单标量返回单元素列表；真实 Bukkit：getList 非 List → null → 空列表。语料调用面（Slimefun）均为真实列表。建议：`if (!(v instanceof List)) return new ArrayList<>();`。探针 C17 按现行为断言并留痕。
- **O3（低，输出等价）** `YamlConfiguration.mergeDefaults` 把 defaults 树的**活节实例**直接 set 进主层：saveToString 落盘输出与真实语义等价（F32-F35 过），但主层该子节 `getRoot()` 指向 defaults 配置而非本配置（树身份异常）。建议：仅并入叶值、中间节由深键重建——
  ```java
  // YamlConfiguration.mergeDefaults 建议 diff
  for (String key : defaults.getKeys(true)) {
      if (!isSet(key)) {
          Object v = defaults.get(key);
          if (v != null && !(v instanceof ConfigurationSection)) { // 仅并入叶值
              set(key, v);
          }
      }
  }
  ```
- **O4（低，已声明的边界）** `setInlineComments/setComments` 保态不落盘（真实 Bukkit 序列化输出注释）。FAWE 语料仅调用 set 侧。后续可在 serializeSection 按 inlineComments 输出 "# " 行。

## 转移下一步
- O1–O4 收紧与否由主代理裁定（可并入全量重生成管线或挂后续 T 任务；均为低风险，当前输出面与语料调用面等价）。
- YamlConfiguration 已知未实现边界（真实 Bukkit 有）：锚点/引用、多文档、流式映射、列表项映射（"- k: v"）、Date/自定义类型往返有损、行内注释落盘。
- 语料 plugin 槽铺开后，复核 K 系在 nexus-loader.log 的真实爆发面收敛（当前 dual_end 80 槽以 mod 为主，plugin 槽未铺开，K 系尚未在日志爆发——配置面是下一层故障面）。
- 探针可复用：`/tmp/t3b/T3BProbe.java`（160 断言）可直接纳入后续回归（如收进 selftest 家族，由主代理决定）。

## 状态
- [x] 语料证据提取（K1–K15 表）
- [x] 13 文件实现
- [x] javac 编译验证（主构建 BUILD OK @69cfae8 + 收尾探针编译 exit 0）
- [x] 行为语义清单定稿（本文件 + 探针 160 断言全过）
- [x] K1–K15 全 [x]；O1–O4 偏差记录在案转交主代理
