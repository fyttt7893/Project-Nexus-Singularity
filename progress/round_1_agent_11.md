# SA-1.11 Round 1 — EcosystemDetector 遗留生态检测加固

## STATUS
DONE — 仅改 `src/nexus/load/EcosystemDetector.java`（+1528 行，净增约 320 行）。FishModMod 三信号 / 遗留标记 / mcmod.info 加固 / 分支隔离 / `[ECOSYS]` 日志 / 优先级表全部落地；派发单编译命令 EXIT=0；24 件合成 jar 行为探针 + 1 件分支隔离探针全部通过。未改 net/minecraft 类、无新增依赖（日志用既有 `nexus.core.NexusLogger`）、未 git 操作、未跑真实游戏。

## 现状盘点（改动前识别信号表）
| 生态 | 信号（真读内容） | 置信度 |
|---|---|---|
| BUKKIT | 根 `plugin.yml` / `paper-plugin.yml`，`main` 键必填（MiniYaml 实解析） | VERIFIED |
| FISH_MOD_LOADER | 根 `fml.mod.json` + depends.fishmodloader → VERIFIED；`fml.mod.json` 无该键 → CANDIDATE；`fabric.mod.json` depends.fishmodloader（v2 形态）→ CANDIDATE；`net/xiaoyu233/fml/` 包（仅 fabric.mod.json 在场时）→ CANDIDATE | 混合 |
| FABRIC | 根 `fabric.mod.json`（id/name/version/depends/entrypoints/mixins） | VERIFIED |
| ├ CURSED_FABRIC | loader 版本 `-babric.` 签名 / depends legacy-api-base / cursed-* / minecraft `1.0.0-beta.7.3` 尾 / b1.·a1.·c0. 前缀 | 混合 |
| ├ LEGACY_FABRIC | depends legacy-fabric(-api) / id legacy-fabric-api / minecraft 上界 ≤1.13.2 | VERIFIED |
| QUILT | 根 `quilt.mod.json` quilt_loader 表 | VERIFIED |
| NEOFORGE | `META-INF/neoforge.mods.toml` | VERIFIED |
| FORGE（现代） | `META-INF/mods.toml`（容忍损坏表头；`${file.jarVersion}` 回填 MANIFEST） | VERIFIED |
| LITELOADER | 根 `litemod.json`；`.litemod` 扩展名 | VERIFIED |
| RIFT | 根 `riftmod.json`；`net/rift/` 类条目 | VERIFIED / CANDIDATE |
| MEDDLE | `meddle.json`；`.meddle` / `meddle/`；MANIFEST TweakClass/TransformerClass（黑名单排除） | CANDIDATE |
| FORGE（旧线） | 根 `mcmod.info`（可解析时）；`cpw/mods/fml/`、`net/minecraftforge/fml/` 包前缀 | VERIFIED / CANDIDATE |

盘点结论的盲区：① 无任何 FishModMod（fishmodmod.json / .fmm）信号；② `mcmod.info` 在场但不可解析时静默跳过直至 UNKNOWN；③ `mcmod.info` 仅认 `modid` 小写键、`mcversion` 仅认字符串；④ 无 pack.mcmeta / version.plist 任何处理；⑤ 单分支内部异常（如损坏 mods.toml 令 MiniToml 抛 IOException）把整个可读 jar 判为 `unreadable`；⑥ 无任何日志，判定依据不可追溯。

## CHANGES（仅 `src/nexus/load/EcosystemDetector.java`）
1. **FishModMod 分支 `readFishModMod`**（新，CANDIDATE，位于 mcmod.info 之后、FML 包前缀之前）：① 根 `fishmodmod.json`（id/modid 变体、name、version、mcversion/minecraft、entrypoints 三形态尽力读；不可解析 → 文件名回退）；② 文件名 `.fmm` 后缀；③ 入口类族 `net/xiaoyu233/fml/` 类条目（此前仅 fabric.mod.json 在场时可达，现覆盖裸加载器类 jar）。
2. **遗留加固 `readLegacyForge`**：`mcmod.info` 在场但不可解析/首元素非对象 → FORGE CANDIDATE（此前静默跳过）；`modid` 兼容 `modId` 变体键，缺失回退文件名；`mcversion` 兼容字符串数组形态；佐证追加遗留标记。`*.litemod` 已支持，确认无需改动。
3. **遗留时代标记 `legacyEraMarkers`**：根 `pack.mcmeta` 且 `pack_format ≤3`（1=1.6.1-1.8.9 / 2=1.9-1.10.2 / 3=1.11-1.12.2；现代 ≥4 不计）、根 `version.plist`。仅作旧 Forge 分支 source 佐证（`withLegacyMarkers`）与全链未命中的 UNKNOWN 源标注（`legacy-era markers only (...): no loader metadata, ecosystem undetermined`），**不单独判定生态**（无加载器归属证据）。
4. **分支隔离 `probe`**：识别链每分支经 `probe(b, 标签, 闭包)` 执行；分支内部任何异常（含解析器 StackOverflowError）记入 `branchErrors` 并继续后续分支，标量字段复位。可读 jar 不再因单个损坏元数据被整体判 unreadable。外层 `catch (Exception | StackOverflowError)` 回退 UNKNOWN。
5. **`[ECOSYS]` 日志 `logDetection`**：每次 `detect()` 恰一行（NexusLogger.info；不可读为 warn）：`[ECOSYS] <file> -> <eco> [CONF] branch=<命中分支> via=<判定依据文件名/属性/包前缀> | markers=[在场标记文件] | legacy=[...] | branch-errors=[...]`；未命中附 `probed=` 探测清单。日志器自身异常吞掉。
6. **标记在场探测 `presentMarkers` + `MARKER_FILES`**：入口一次哈希查找 15 个根级标记 + `.litemod`/`.fmm` 扩展名，记入 `Detection.markers`（被高优先级覆盖的信号可追溯）。
7. **Detection 新增只读字段**：`branch`（命中分支标签，未命中 "none"）、`markers`、`branchErrors`。既有字段/语义不变（ModScanner.backfillFromEcosystemDetector 零影响）。
8. **Javadoc**：指纹表新增 FishModMod 行与遗留时代标记行；"识别链优先级"改为显式优先级表（含 SA-1.11 新信号排位与两处与派发单相对序的差异说明）；新增分支隔离与日志段落。

## 优先级表（最终实现）
plugin.yml/paper-plugin.yml → BUKKIT ｜ fml.mod.json → FISH_MOD_LOADER ｜ fabric.mod.json → FABRIC(+细分) ｜ quilt.mod.json → QUILT ｜ neoforge.mods.toml → NEOFORGE ｜ mods.toml → FORGE ｜ litemod.json/.litemod → LITELOADER ｜ riftmod.json/net/rift → RIFT ｜ meddle → MEDDLE ｜ mcmod.info → FORGE ｜ fishmodmod.json/.fmm/net.xiaoyu233.fml → FISH_MOD_LOADER(CANDIDATE) ｜ FML 包前缀 → FORGE(CANDIDATE) ｜ 仅遗留标记 → UNKNOWN(标注) ｜ 其余 → UNKNOWN ｜ 不可读 → UNKNOWN(unreadable)。
与派发单表（fabric.mod.json > neoforge.mods.toml > mods.toml > mcmod.info > litemod > fishmodmod > 插件 yml）的相对序差异仅两处，均为保持与 `ModScanner.scanDeep` 同序（R2-9 固化的双层不变量）：① **Bukkit 优先**（多生态打包 jar 在 vanilla 宿主上只有 BukkitKernel 提供真实功能；合成样本 Hybrid.jar 实测 plugin.yml+fabric.mod.json → BUKKIT，markers 同时记录两者）；② **litemod/rift/meddle 先于 mcmod.info**（避免 Rift 等形态被旧 Forge 兜底吞掉；LiteAmb.jar 实测 litemod.json+mcmod.info → LITELOADER）。其余相对序（fabric > neoforge > mods.toml > mcmod.info > fishmodmod）与派发单一致。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_11_classes src/nexus/load/EcosystemDetector.java
```
结果：**EXIT=0**，无输出。产物：`nexus/load/EcosystemDetector{,$Branch,$Builder,$Confidence,$Detection}.class` + `-sourcepath` 隐式编译的 `nexus/core/Ecosystem.class`、`nexus/core/NexusLogger.class`、`nexus/scan/MiniToml.class`、`nexus/scan/MiniYaml.class`。

## 行为验证（合成 jar，非真实游戏；源码在 /home/z/my-project/tmp_sa111/，可删）
- `Sa111Probe`：**PASS=24 FAIL=0**。覆盖：fishmodmod.json / .fmm / net.xiaoyu233.fml 三臂 → fishmodloader CANDIDATE；fml.mod.json+depends 仍 VERIFIED；mcmod.info+旧 pack.mcmeta → forge VERIFIED 且 source 带 `(+pack.mcmeta pack_format=1)`；mcmod.info 不可解析 → forge CANDIDATE；modId 变体 + mcversion 数组 → VERIFIED mc=[1.7.10, 1.7.2]；FML 包+version.plist → CANDIDATE 带 `(+version.plist)`；仅旧 pack.mcmeta / 仅 version.plist → UNKNOWN 带 legacy-era 标注；现代 pack.mcmeta(15) → UNKNOWN 普通；优先级样本（bukkit>fabric、fml.mod.json>fabric、mcmod.info>fishmodmod.json、litemod>mcmod.info、neoforge>forge）；fabric/forge/litemod/quilt 回归；非 zip / null 路径 / 20 万层嵌套 JSON / 无元数据 → UNKNOWN 不抛。
- `Sa111BranchIso`：**ISO-OK**。mods.toml 含 `[broken`（MiniToml 抛 IOException）+ 完好 mcmod.info → 改动前为 `unreadable: java.io.IOException: malformed table header`，现为 forge VERIFIED via mcmod.info，日志 `branch-errors=[forge:mods.toml=IOException: malformed table header: [broken]`。
- 日志样例：`[ECOSYS] Hybrid.jar -> bukkit [VERIFIED] branch=bukkit via plugin.yml | markers=[plugin.yml, fabric.mod.json]`；`[ECOSYS] NotZip.jar -> unknown [VERIFIED] branch=none via unreadable: java.util.zip.ZipException: zip END header not found`（WARN）。

## REQUESTS
1. **fishmodmod.json / .fmm / version.plist 无实证**：仓库（src/docs/progress/results 全文）与上游 XiaoYuOvO/FishModLoader（发现入口为 fml.mod.json）均未见这三个信号，Web 检索亦未命中；按派发单实现为 CANDIDATE（不回填主链）。若主代理有真实样本请提供以升级 VERIFIED；若确认不存在可整臂移除（`readFishModMod` 前两臂 / `legacyEraMarkers` 第二项，互不耦合）。"fishmod 入口"实现为加载器入口类族 `net/xiaoyu233/fml/`（真实加载器 jar 实证）+ fishmodmod.json 的 entrypoints 收集，未虚构 `fishmod.json` 等文件名。
2. **优先级表两处相对序与派发单不同**（Bukkit 优先、litemod 先于 mcmod.info）：为保持双层同序未改；若主代理坚持派发单序，需同步改 `ModScanner.scanDeep`（非本文件权限）。
3. **仅遗留标记（旧式 pack.mcmeta / version.plist）的 1.6/1.7 jar 维持 UNKNOWN**（无加载器归属常量，映射到 FORGE 即臆造）。若希望对这类 jar 给出可回填判定，需新增 Ecosystem 常量（如 LEGACY_UNIVERSAL / MODLOADER），属 nexus/core 决策。
4. **非本文件观察（未改）**：`MiniYaml.scalar` 会把去引号后的 `api-version: '1.20'` 解析为 Double 1.2（合成样本 mc=[1.2]），影响 Bukkit `declaredMcVersions`（LuckPerms 等真实 plugin.yml 同形）；建议 nexus/scan 侧对 version 语义键保留字符串。
5. 日志量：`detect()` 调用方仅 ModScanner UNKNOWN 兜底与直调方，每次一行；UNKNOWN 行含 ~400 字符 probed 清单，若嫌冗长可去掉 `probed=` 段。
