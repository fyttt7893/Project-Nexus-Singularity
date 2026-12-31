# T3-H 历史加载器识别复查 + ModScanner 强化

## 任务（来自派发，2026-12-31）
1. 通读 EcosystemDetector + ModScanner，列出支持清单与识别特征
2. 真实语料回测（data/components + data/plugin_recon + data/heavy_pool）
3. 语料存在但规则未覆盖的加载器形态补规则（真实特征，不虚构）
4. Drop-in 检测路径核查（nexus-report dropin verdict 佐证）
5. javac 编译验证
6. 本文件（覆盖矩阵/新增规则/编译证据）

## 独占目录（遵守情况）
- 仅改动 `src/nexus/scan/ModScanner.java`（1 文件，62 行 diff，git 确认）+
  本进度文件。其余 M 文件（GuiNexusConfig/ClientHarness/NexusClassLoader/
  DropInSandbox.java 等）为 T3-F/T3-L 等并行代理的改动，与本任务无关。

## 关键前置发现（2026-12-31 开工，先于一切改动）
- **`src/nexus/scan/EcosystemDetector.java` 不存在**（Glob 全树 0 命中）。生态
  识别逻辑全部在 `ModScanner.java`（类头 javadoc 即识别表）；Drop-in 在
  `DropInDetector.java`；Ecosystem 枚举（含 T2-D 新增 7 个历史加载器常量）在
  `src/nexus/core/Ecosystem.java`。本任务实际作业对象 = ModScanner.java，
  未虚构新文件。派发单中的"EcosystemDetector 与 ModScanner 负责识别"按
  "ModScanner 负责识别"落实。

## 复查结论：当前支持清单与识别特征（源码实读，全部核到行）
scanDeep 链序：bukkit 优先（多生态打包，vanilla 宿主需 BukkitKernel）→
fabric(+refineFabricFamily 细分) → quilt → neoforge.mods.toml → mods.toml →
bukkit → readHistoricalLoaders（fabric 细分 / litemod / rift / meddle / kaolin）
→ legacy forge(mcmod.info) → ASM heuristic（无元数据兜底）。

| 加载器 | Ecosystem | 探测文件/类/清单字段 | 置信度（T2-D 定级） |
|---|---|---|---|
| Fabric | FABRIC | 根 fabric.mod.json：id/name/version/depends/entrypoints(main+server+client)/mixins | verified |
| Cursed Fabric | CURSED_FABRIC | 同上细分①：depends 键 cursed-fabric-loader/cursed-fabric/cursedlegacy/cursed-legacy（归一化 equals）；②minecraft 上界/精确值 Cursed 尾段 `-beta.\d+.\d+` 或 b1./a1./c0. 前缀 | candidate |
| Legacy Fabric | LEGACY_FABRIC | 同上细分①：depends 键 legacy-fabric/legacy-fabric-api；②上界正式版号 ≤1.13 | candidate |
| FishModLoader | FISH_MOD_LOADER | 同上细分：depends 键 fishmodloader/fish-mod-loader | candidate |
| Quilt | QUILT | 根 quilt.mod.json：quilt_loader.id/version/minecraft/entrypoints(init/main/client/server) | verified |
| Forge | FORGE | META-INF/mods.toml [[mods]] modId/displayName/version + [[dependencies.<id>]]；legacy 兜底：根 mcmod.info（JSON 数组 modid/name/version/mcversion） | verified |
| NeoForge | NEOFORGE | META-INF/neoforge.mods.toml（同上结构） | verified |
| Bukkit 系 | BUKKIT/SPIGOT/PAPER/PURPUR/FOLIA | 根 plugin.yml 或 paper-plugin.yml：main/name/version/api-version；细分靠 Modrinth override 回填 | verified（细分 candidate） |
| LiteLoader | LITELOADER | 根 litemod.json：name/mcversion/version（name 充当 modId） | verified |
| Rift | RIFT | ①根 riftmod.json：id/name/version/listeners→entrypoints（verified）；②mcmod.info rift 标记（candidate）；③rift/ 顶层包（candidate） | mixed |
| Meddle | MEDDLE | ①MANIFEST.MF 主属性 TweakClass/TransformerClass（非 Meddle tweaker 黑名单排除）；②meddle.json；③.meddle / meddle/ 包 | candidate×3 |
| Kaolin | KAOLIN | 根 extension.toml：[extension] id/name/version | candidate |
| Drop-in | UNKNOWN→沙箱 | 无元数据（source==null 或 ASM heuristic）+ jar 内 net/minecraft/** .class（DropInDetector.patchedVanillaClasses） | verified |
| Risugami's ModLoader / Sponge（派发单背景声称） | **无** | **无任何规则** | **gap（声称未实现，语料亦无该形态）** |

## 回测方法与语料（真实执行，非推演）
1. Python 特征提取器 `/tmp/t3h/t3h_scan.py`：遍历 data/components(75) +
   data/plugin_recon(62 jar) + data/heavy_pool(8) + data/component_pool(66，
   交叉校验池) 共 211 件 zip，提取全部根元数据清单 / fabric.mod.json
   depends+custom 载荷 / MANIFEST 属性 / 顶层包 → `/tmp/t3h/t3h_features.json`。
2. **Java 真机探针 `/tmp/t3h/T3HProbe.java`（ground truth，211 件全跑）**：
   直接调 `ModScanner.scanDeep` + `DropInDetector.isDropIn`，输出
   eco/source/modId/entrypoint。Python 重放与 Java 真机逐件 diff：修改前
   208/211 一致（3 件差异 = MiniYaml JSON 形态解析行为，Python 副本限界，
   以 Java 真机为准）。
3. 断言测试 `/tmp/t3h/T3HAssert.java`：16 断言（含 4 个 T3-H 新修复案例 +
   T2-D 契约回归 12 项）→ **PASS=16 FAIL=0 EXIT=0**。

## 加载器覆盖矩阵（主池 145 件 = components 75 + plugin_recon 62 + heavy_pool 8）
按修复后 Java 真机探针（`/tmp/t3h/probe_out2.txt`）统计：

| 加载器 | 主池语料件数 | 规则命中 | 命中来源分布 | 备注 |
|---|---|---|---|---|
| Bukkit 系 | 73 | 73 | plugin.yml 62 + paper-plugin.yml 11 | paper-plugin.yml 的 11 件中 3 件为 JSON 形态（dpshim） |
| Forge | 28 | 28 | META-INF/mods.toml 20 + mcmod.info 8 | 1.7-1.12 老线全覆盖 |
| Fabric | 25 | 25 | fabric.mod.json | 修复后 placeholder-api 归位 fabric |
| NeoForge | 14 | 14 | META-INF/neoforge.mods.toml | |
| Quilt | 1 | 1 | quilt.mod.json（qfapi） | |
| unknown | 4 | 4→ASM heuristic | BTW/MITE dropin jar×2 + heavy_pool BTW/MITE 分发 zip×2 | 见 Drop-in 节 |
| LITELOADER/RIFT | 1（Literally-Nothing 多生态 jar 同时含 litemod.json+riftmod.json+fabric.mod.json+mcmod.info+plugin.yml） | 0（被 bukkit-first 优先级有意压过） | — | 规则本身由合成断言 PASS 16/16 佐证仍工作 |
| MEDDLE/KAOLIN/FISH/CURSED/LEGACY_FABRIC | 0 | 0 | — | 语料无该形态（见"发现的问题"） |

主池外交叉校验池 component_pool 66 件：行为一致（仅 placeholder-api 因
CURSED 误报从修复前 cursed-fabric → fabric，即 T3-H 修复项）。

语料中出现过的**多平台形态**（未加新规则，理由见"发现的问题"③）：
- velocity-plugin.json ×11、bungee.yml ×8、extension.json ×1（pv-addon-broadcast，
  Minestom 平台描述文件，字段 name/entrypoint/version/dependencies）——
  **100% 与 plugin.yml 共存**，BUKKIT-first 已正确归类，无识别缺口。

## 本任务改动（ModScanner.java，全部有真实语料证据）
### 修复 1：CURSED_FABRIC beta 规则误报（真实语料案例）
- 案例：`data/component_pool/placeholder-api-2.1.4+1.20.1.jar`（现代 Fabric
  mod，MC 1.20.1），其 fabric.mod.json depends.minecraft = `">=1.19-beta.1"`
  （现代 fabric semver 预发布**下界**）。旧规则 `s.contains("beta")` 对任意
  形态的 spec 生效 → 误细分 CURSED_FABRIC（真机探针实证）。
- 修复：beta/b1./a1./c0. 判定仅对 `upperBoundOf(spec)` 非 null（精确值或上界）
  生效（与既有"单独下界不构成信号"保守口径对齐）；且 beta 尾段须为**两段式**
  （`-beta.\d+.\d+`，Cursed Legacy 真实形态 "1.0.0-beta.7.3" = Beta 1.7.3），
  现代 "1.19-beta.1"（单段尾）不细分。新增常量 `CURSED_BETA_TAIL`。
- 效果：placeholder-api → fabric（探针 diff 仅此 1 行变化）；"1.0.0-beta.7.3"
  与 "b1.7.3" 精确值仍 → cursed-fabric（断言 PASS）。
### 修复 2：JSON 形态 paper-plugin.yml 的标量污染（真实语料案例×3）
- 案例：`armor-stand-arms-v2.7.3-paper / mob-heads-v5.5.1-paper /
  no-enderman-grief-v3.1.2-paper`（dpshim datapack 桥）的 paper-plugin.yml
  是 **JSON**。YAML 是 JSON 超集，MiniYaml 解析出键值，但引号外的 JSON 行尾
  逗号卡住 unquote → modId=`"armor-stand-arms",`、
  entrypoint=`"dev.jodek.dpshim.PackPlugin",`（真机探针实证，运行时 CNFE 风险）。
- 修复：readBukkit 全部标量过新私有方法 `sanitizeBukkitScalar`——**手术式**只剥
  确切 JSON 残留形态（`"x",` = 引号开头 + `",` 结尾），普通 YAML 标量零影响。
- 效果：3 件 modId/entrypoint 干净归位（探针 diff 恰 3 行变化，其余 208 件
  零变化，含正常 plugin.yml 全量回归）。
### 修改后全量回归证据
`diff probe_out.txt probe_out2.txt` → **仅 4 行变化 = 4 个预期修复点**，
208/212 件行为逐字节不变。V9SelfTest V9-04 契约（litemod→LITELOADER、
depends legacy-fabric + mc 1.14.4→LEGACY_FABRIC）由 T3HAssert 同型断言 PASS。

## Drop-in 检测路径核查（任务 4，报告佐证）
- 消费链（read-only 核实）：NexusKernel L174-177 `DropInDetector.isDropIn →
  sandboxPolicyReport + markDropIn`；L491-502 汇总 `dropInSandboxed`。
- `results/dual_end/work/1.16.5/nexus-report.json`：
  - `MITE-1.6.4-R196-dropin.jar`：eco=unknown / source="ASM heuristic (no
    ecosystem metadata)" / verdict=**RECOGNIZED_ISOLATED** / **dropInSandboxed
    列表内**。MITE jar 含 2 个 net/minecraft 替换类（client/main/Main.class、
    server/MinecraftServer.class，1186 entries）→ isDropIn=true（探针实证）。
  - `BTWMod4-B0000003-dropin.jar`：eco=unknown / verdict=RECOGNIZED_ISOLATED /
    quarantined=true。904 个**混淆根类**（aab.class 等，无任何包结构）→
    无 net/minecraft/** 条目 → isDropIn=**false**（探针实证）——
    **DropInDetector 对 pre-1.8 混淆分发的已知盲区**（net/minecraft 包名在
    1.8 前 obfuscated 环境不存在），该 jar 退回 UNKNOWN→隔离舱路径，
    宿主完整性仍不受污染（RECOGNIZED_ISOLATED，未加载）。
- 结论：ecosystem=unknown 时 ASM heuristic 兜底**工作正常**——主池 4 件
  unknown（2 dropin jar + 2 heavy_pool 分发 zip）全部安全落位（沙箱/隔离），
  0 件 unreadable、0 异常。
- 佐证补充：heavy_pool 的 BTW/MITE .zip 是原始分发 zip（顶层 MINECRAFT-JAR/
  MINECRAFT_SERVER-JAR 目录 = 直接替换安装包），扫描为 unknown/ASM heuristic，
  与 components 内 *-dropin.jar（管线的实际输入）行为一致。

## 发现的问题（按"不虚构"原则处置）
1. ✅已修：CURSED beta 误报（placeholder-api，见修复 1）。
2. ✅已修：JSON 形态 paper-plugin.yml 标量污染（3 件 dpshim，见修复 2）。
3. ⚠不处置（无缺口）：velocity-plugin.json(11)/bungee.yml(8)/extension.json
   (Minestom,1) 在语料中 100% 与 plugin.yml 共存，BUKKIT-first 归类正确；
   Velocity/BungeeCord/Minestom 代理平台不在 Ecosystem 枚举（Ecosystem.java
   不在本任务独占目录），为无消费方的形态写规则=虚构+死代码，仅记录。
4. ⚠不处置（语料缺失）：FISH_MOD_LOADER/KAOLIN/CURSED/LEGACY_FABRIC/MEDDLE
   五个 candidate 路径在 145+66 件语料中 0 行使（depends 键清单实证：无
   legacy-*/cursed-*/fishmodloader 键；无 extension.toml；无 Meddle TweakClass）
   ——T2-D 待闭环清单依旧成立，语料库需扩充 MITE R196 mod（fishmodloader）、
   b1.7.3 mod（cursed）、1.8.9 mod（legacy-fabric）后方可升级 verified。
   派发单举例的 fishmodloader.json / kaolin 特征 / cursed custom 载荷 loader
   字段在语料中**均不存在**（custom 载荷键实测仅 modmenu/lithium/mc-publish
   等），按"不虚构"原则未加对应规则。
5. ⚠gap（声称未实现）：Risugami's ModLoader（com/modloader 包）与 Sponge
   （META-INF/sponge_plugins.json）在派发单背景声称清单内但**无任何识别规则**；
   语料 0 件（"sponge" 命中 6 件实为 shaded Mixin org.spongepowered.asm 与
   ImmersiveEngineering 内部 sponge 引用，非 Sponge 插件）。补规则需
   Ecosystem 常量（核心目录，超出本任务独占），建议主代理决策。
6. ⚠盲区（他任务域）：DropInDetector 对混淆形态 drop-in（BTW）失效（见上），
   DropInDetector.java 不在本任务独占目录；T3-L 正在 src/nexus/load/
  DropInSandbox.java 作业，移交该发现。

## 编译状态（真实执行）
1. `javac -encoding UTF-8 -cp lib/gson.jar:lib/asm.jar -sourcepath src -d
   /tmp/t3h/classes2 src/nexus/scan/ModScanner.java` → **exit=0**。
   （派发单字面命令 `javac -cp src -d /tmp/t3h src/nexus/scan/*.java` 缺
   gson/asm 依赖，会报 `package com.google.gson does not exist`——T2-D 已
   记录同一坑；本任务按含 CP 的等价命令执行。）
2. 全 scan 包 + 消费方回归（NexusKernel/V9SelfTest/SelfTestRunner/
   DropInDetector，sourcepath 连带闭包，lib/* 全 CP）→ **exit=0**，仅 2 条
   deprecation note（既有）。
3. 真机探针 211 件全跑 EXIT=0；断言 T3HAssert **pass=16 fail=0 EXIT=0**。

## 交付物清单
- 代码：`src/nexus/scan/ModScanner.java`（sanitizeBukkitScalar 新方法 +
  refineFabricFamily beta 上界/两段尾修复 + CURSED_BETA_TAIL 常量 + 注释更新）
- 工具（/tmp，不入库）：`/tmp/t3h/t3h_scan.py`（特征提取）/ `/tmp/t3h/T3HProbe.java`
  （真机探针）/ `/tmp/t3h/T3HAssert.java`（断言）/ `probe_out.txt|probe_out2.txt`
  （前后对照）/ `t3h_features.json`（全量特征快照）

## 下一步（移交主代理）
1. 全量 build + 双端重跑后，核对 1.16.5 报告中 3 件 dpshim jar 的 modId/entrypoint
   是否已净化（当前报告为修复前数据）。
2. 语料扩充建议（升级 candidate→verified 的唯一路径）：MITE R196 FishModLoader
   mod、b1.7.3 Cursed Legacy mod、1.8.9 Legacy Fabric mod、Kaolin extension.toml
   真实 jar、Meddle 时代 mod。
3. Risugami's ModLoader/Sponge 的规则补齐需先在 Ecosystem 增常量（核心目录）。
4. BTW 混淆 drop-in 检测盲区移交 T3-L（其 DropInSandbox.java 域内）。

## 阻塞点
- 无代码阻塞。环境：未跑全量 build（3.9G 内存约束，按派发单仅 javac 验证）。
完成时间戳：2026-12-31T14:41:17Z
