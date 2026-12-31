# T2-D 历史加载器识别（Ecosystem 枚举 + ModScanner.readHistoricalLoaders）

## 状态：已完成 ✅（2026-12-31）

## 改动文件（仅独占清单内 2 个）
1. `src/nexus/core/Ecosystem.java`
   - 新增 7 个常量：LITELOADER / RIFT / MEDDLE / FISH_MOD_LOADER / KAOLIN /
     CURSED_FABRIC / LEGACY_FABRIC（均置于 UNKNOWN 之前，既有 10 常量未动）。
   - 风格对齐既有常量：复用 (modrinthId, dir, fabricLike) 三参构造（委托到新六参），
     新增 3 个 final 字段 displayName / era / mcRange + 六参构造器。
   - 新增 `isHistoricalLoader()`（7 常量判定）。
   - fabricLike 取值：CURSED_FABRIC / LEGACY_FABRIC / FISH_MOD_LOADER = true
     （三者均为 Knot+Mixin 之上的 Fabric Bootstrap 系 fork），其余 4 个 = false。
   - modrinthId：liteloader / rift 为 Modrinth 现有类目；meddle / fishmodloader /
     kaolin / cursed-fabric / legacy-fabric 为候选描述符（javadoc 均已注明
     "候选描述符，识别置信度：candidate，待真实语料闭环"）。
2. `src/nexus/scan/ModScanner.java`
   - 新增公共入口 `readHistoricalLoaders(JarFile, Builder)`（与 readFabric/
     readForgeToml 同签名风格：JarFile+Builder→boolean）；类头 javadoc 补识别表。
   - 新增私有读取器：readLiteLoader / readRift / readMeddle / readKaolin
     + 辅助 refineFabricFamily / hasDependsKey / flattenVersionSpecs /
     upperBoundOf / compareMcLoose / mcmodInfoHasRiftMarker / hasTopLevelDir /
     isNonMeddleTweak；readLegacyForge 重构为复用新抽出的 readMcmodInfoInto
     （行为 1:1 不变）。
   - readFabric：depends 解析后追加 refineFabricFamily 细分（任务指定的
     cursed/legacy 判断，文件独占可改）。
   - scanDeep 链：readHistoricalLoaders 插在 readBukkit 之后、readLegacyForge
     之前（Rift 的 mcmod.info/rift 包候选路径必须先于 legacy Forge 兜底）。

## 每个加载器的识别依据与置信度表
| 加载器 | 识别路径 | 置信度 | 依据（真实语料，2026-12-31 检索/源码核实） |
|---|---|---|---|
| LITELOADER | jar 根 litemod.json（读 name/mcversion/version） | verified | LiteLoader 官方 metadata 格式，教程语料含完整字段示例（name/mcversion/version/revision/author/description/url） |
| RIFT（主） | jar 根 riftmod.json（id/name/listeners→entrypoints） | verified | DimensionalDevelopment/Rift RiftLoader.java 源码原句 "jars containing a 'riftmod.json' at their root"；ModInfo 字段 id/name/authors/listeners |
| RIFT（备1） | mcmod.info 含 rift 标记（rift 专属键或 modid=rift） | candidate | 任务假设路径；保守判定避免 "Dimensional Rift" 类名称误报 |
| RIFT（备2） | rift/ 顶层包 | candidate | 任务假设路径，未见语料 |
| MEDDLE（主） | MANIFEST.MF 主属性 TweakClass / TransformerClass | candidate（标记源码核实） | FyberOptic/Meddle Meddle.java:151/181；Meddle 本质是 launchwrapper TweakClass 直通；OptiFine 等第三方 tweak jar 同用该属性 → 黑名单排除（cpw.mods.fml / net.minecraftforge / net.neoforged / org.spongepowered / optifine / net.fybertech.meddle / com.mumfrey.liteloader / org.dimdev.riftloader）后仍留 candidate |
| MEDDLE（备） | meddle.json / .meddle / meddle/ 包 | candidate | 任务假设路径，未见语料 |
| FISH_MOD_LOADER | fabric.mod.json depends 键 fishmodloader（连字符归一化） | candidate（键源码核实） | FishModLoader v2+ 复用 fabric-loader 发现机制（FishModLoader.java import net.fabricmc.loader.impl.discovery.*）；Constants.MOD_ID="fishmodloader" |
| KAOLIN | jar 根 extension.toml（MiniToml 宽容读 id/name/version） | candidate | kaolinmc.com/docs 证实文件存在于项目根；jar 内位置与字段 schema 未见语料 |
| CURSED_FABRIC | ① depends 键 cursed-fabric-loader/cursed-fabric/cursedlegacy/cursed-legacy ② minecraft 版本串含 beta（如 "1.0.0-beta.7.3"）或 b1./a1./c0. 前缀 | candidate（键与版本形态源码核实） | minecraft-cursed-legacy org："Bringing Fabric to beta 1.7.3"；Example-Mod/A 真实 fabric.mod.json 用 "1.0.0-beta.7.3"；loader modid cursed-fabric-loader（gradle.properties） |
| LEGACY_FABRIC | ① depends 键 legacy-fabric / legacy-fabric-api ② minecraft 精确/上界 ≤1.12.2（任务保守线） | candidate（键源码核实） | Legacy-Fabric/fabric 的 API modid = legacy-fabric-api；示例 mod minecraft "1.8.9" 精确旧版约束；FTB wiki 版本面 1.3.2-1.13.2（任务线取 ≤1.12.2；1.13.x 精确约束暂不细分，待语料闭环） |

细分规则要点（防误报，均有注释）：
- depends 键用归一化后 equals 而非 contains——两个 fork 的 API 模块均以 legacy-
  前缀命名（Cursed Legacy 的 legacy-attached-data / legacy-commands 等），
  contains 会交叉误伤。
- 版本上界仅对 `\d+(\.\d+)*(\.x)?` 形态的正式版号比较；"24w06a" 快照码与 "*"
  通配一律跳过（自测发现并修复的真实误报：快照 fabric mod 被误细分）。
- beta 检查先于 ≤1.13 上界检查（"1.0.0-beta.7.3" 数值比较天然 <1.13，
  若无先后序会被 LEGACY 规则吞掉）。

## 元数据摘要（Ecosystem 常量，宽泛优先不编造）
- LITELOADER：LiteLoader / 2012-2017 / 1.5.2 - 1.12.2
- RIFT：Rift / 2018-2020（仓库 2020-04-28 归档）/ 1.13 - 1.13.2
- MEDDLE：Meddle / 2015-2016（FTB wiki：2015-07-30–2016-10-01）/ 1.9 - 1.11 快照线
- FISH_MOD_LOADER：Fish Mod Loader / 约 2020 年代至今 / MITE R196（基于 MC 1.6.4）
- KAOLIN：Kaolin / 约 2021 至今（Developer Beta）/ 现代版本（文档示例 1.21.4）
- CURSED_FABRIC：Cursed Fabric / 约 2019-2021 / b1.7.3
- LEGACY_FABRIC：Legacy Fabric / 约 2020 至今 / 1.3.2 - 1.13.2

## 验证结果（全部真实执行）
1. **两文件编译**：`javac -encoding UTF-8 -d /tmp/t2d-classes -cp lib/gson.jar:lib/asm.jar
   -sourcepath src src/nexus/core/Ecosystem.java src/nexus/scan/ModScanner.java`
   → **EXIT=0**。
   ⚠️ 任务原文命令缺 -cp：ModScanner→gson、JarIntrospector→asm（经 sourcepath
   连带编译），lib/ 下的外部 jar 必须入 classpath（build.sh 全量 CP 亦含）。
   字面命令实测报 `package com.google.gson does not exist`（与并行代理无关，
   无需 sleep 重试）。
2. **JDK 路径**：`/home/z/my-project/tools/jdk21/bin` 当前为空（T2-K 正在重拉
   JDK），全程使用同版本树 `/tmp/my-project/tools/jdk21`（javac/jar 21.0.5）。
   JDK 恢复后可直接用任务原路径重跑第 1 条命令。
3. **临时 main（/tmp/T2DMain.java，不入库）**：对 11 个构造 jar 断言 →
   **PASS=19 FAIL=0，EXIT=0**：
   - readHistoricalLoaders 直调 10 断言（lite→LITELOADER、legacy-fabric→
     LEGACY_FABRIC、mcmod.info+rift/包→RIFT(candidate)、riftmod.json→RIFT
     (verified)、1.0.0-beta.7.3→CURSED_FABRIC、fishmodloader→FISH_MOD_LOADER、
     TweakClass 清单→MEDDLE、extension.toml→KAOLIN、两个负例：>=1.20 与
     24w06a 快照的现代 fabric 均不细分）；
   - scanDeep 主链集成 9 断言（含普通 mcmod.info→FORGE 回归）。
4. **消费方回归编译**：V9SelfTest / NexusKernel / ClientHarness / SelfTestRunner /
   ForgeKernel / BukkitKernel（连带 sourcepath 大树）+ 全量 lib CP → **EXIT=0，
   0 error**。
5. 与 T2-F 的 V9SelfTest V9-04 契约核对：其 litemod.json {name,version,
   mcversion,revision}→LITELOADER 与 depends{"legacy-fabric":">=1.0",
   "minecraft":"1.14.4"}→LEGACY_FABRIC 两断言均被本实现满足
   （键匹配先于版本规则，mcversion 1.14.4 不影响键命中）。

## 阻塞
- 无代码阻塞。唯一环境项：`/home/z/my-project/tools/jdk21/bin` 仍空
  （T2-K 资产重拉进行中；已用 /tmp 同版本树完成全部验证，JDK 就位后可原路径复跑）。

## 交接
- 下一步（主代理/其他代理）：无需改动即可被 build.sh 全量编译与 V9SelfTest V9-04
  直接使用；Ecosystem.of("liteloader"/"rift") 现可命中新常量（Modrinth 回填语义）。
- 待语料闭环清单（candidate→verified 升级路径）：① FishModLoader mod 的
  fabric.mod.json depends 是否用 "fishmodloader"（推断自 MOD_ID，需真实 MITE mod
  jar 验证）；② Kaolin extension.toml 的 jar 内位置与字段 schema；③ Meddle 清单
  路径的 OptiFine 类误报率；④ Rift 的 mcmod.info/rift 包假设路径是否存在于真实
  语料；⑤ Legacy Fabric 1.13.x 精确约束是否纳入细分线。
