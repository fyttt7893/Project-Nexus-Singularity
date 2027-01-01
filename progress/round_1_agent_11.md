# Round 1 Agent 11 (SA-1.11 / R1-11) — EcosystemDetector 历史加载器识别完善

STATUS: DONE

## 任务
1. 通读/落地 src/nexus/load/EcosystemDetector.java（文件此前不存在——与 T3-H 记录
   一致，生态识别逻辑原先全部在 nexus/scan/ModScanner.java；本任务名下文件为
   src/nexus/load/EcosystemDetector.java，按 ModScanner 行为级风格新建）
2. 完善指纹库（行为级，每分支真读 jar 结构/清单/入口文件）
3. 真实样本静态验证（unzip -p 读 JSON/清单，不运行游戏）
4. javac 编译验证

## 交付物
- `src/nexus/load/EcosystemDetector.java`（新文件，~840 行）：公共 API
  `detect(Path) -> Detection`（ecosystem/source/confidence/modId/name/version/
  declaredMcVersions/versionRanges/entrypoints/clientEntrypoints/serverEntrypoints/
  mixinConfigs/modDependencies）。识别链与 ModScanner.scanDeep 同序：
  bukkit → fabric(+FishModLoader 细分) → quilt → neoforge.mods.toml → mods.toml
  → liteloader → rift → meddle → 旧 Forge(mcmod.info) → FML 包前缀 → UNKNOWN。
  不可读 jar 不抛异常（UNKNOWN + "unreadable: ..."）。

## 指纹库（数据来源与置信度，全部真读）
| 生态 | 指纹 | 置信度 | 数据来源 |
|---|---|---|---|
| Bukkit | 根 plugin.yml / paper-plugin.yml（main 必填，MiniYaml 实解析 + dpshim JSON 标量净化） | verified | slimefun 实测 |
| Fabric | 根 fabric.mod.json（id/name/version/depends/entrypoints/mixins 全量） | verified | Literally-Nothing 实测 |
| Quilt | 根 quilt.mod.json（quilt_loader 表） | verified | ModScanner 同型格式（T3-H 回测） |
| NeoForge | META-INF/neoforge.mods.toml | verified | ModScanner 既有 verified 路径 |
| Forge 现代 | META-INF/mods.toml；**容忍真实损坏表头**（Morph 实测 "[ods]]"）+ `${file.jarVersion}` 按 FML 真实行为回填 MANIFEST Implementation-Version | verified | Morph-1.16.5 实测 |
| Forge 旧线 | mcmod.info（JSON 数组 modid/name/version/mcversion）+ 佐证：cpw/mods/fml、net/minecraftforge/fml 类条目（非必要条件）；无 mcmod.info 但有 FML 包前缀 → 候选路径 | verified/candidate | SRParasites、PortalGun-1.12.2 实测 |
| LiteLoader | 根 litemod.json（name 充当 modId）；或 **.litemod 扩展名**（官方分发惯例 zip，根内同 litemod.json） | verified | Literally-Nothing litemod.json 实测（name/version/mcversion/author） |
| Rift | 根 riftmod.json（id/version/name/listeners 字符串+{"class"} 两形态）；或 net/rift/** 类条目 | verified / candidate | riftmod.json：Literally-Nothing 实测；net.rift：R1-11 派发单指纹规格 |
| Meddle | meddle.json / .meddle 标记 / meddle/ 顶层包 / MANIFEST TweakClass+TransformerClass（非 Meddle tweaker 黑名单 8 前缀排除） | candidate | FyberOptic/Meddle 源码核实（T2-D）；语料 0 件（T3-H） |
| FishModLoader | fabric.mod.json depends 键 fishmodloader（归一化 equals）；或 id==fishmodloader（加载器本体） | candidate | Ecosystem.java T2-D 源码核实（Constants.MOD_ID，v2+ 复用 fabric-loader 发现机制）；**仓库无样本**（MITE zip=2017 原始 class 分发先于 FML；component_pool depends 键无 fishmodloader——T3-H 实证；mods.7z 无 7z 工具不可解） |

## 真实样本矩阵（实读指纹 vs detect() 实跑）
| 样本 | 实读指纹（unzip -p 内容摘要） | 识别结果 | 一致 |
|---|---|---|---|
| upload/SRParasites-1.12.2v1.9.21.jar | mcmod.info JSON 数组：modid=srparasites / name="Scape and Run Parasites" / version=1.9.21 / mcversion=1.12.2；MANIFEST 仅 Manifest-Version；**无** cpw/mods/fml 与 net/minecraftforge/fml 条目（FML 包仅佐证信号，非必要条件） | forge [VERIFIED] via mcmod.info，modId=srparasites，version=1.9.21，mc=[1.12.2] | ✅ |
| upload/Morph-1.16.5-10.2.1.jar | META-INF/mods.toml：modLoader=javafml；**真实损坏表头 "[ods]]"**（[[mods]] 缺字）；表体 modId=morph/displayName=Morph/version=${file.jarVersion}；[[dependencies.morph]] modId=ichunutil versionRange=[10.7.0,11)；MANIFEST Implementation-Version: 10.2.1 + MixinConfigs | forge [VERIFIED] via META-INF/mods.toml，modId=morph，**version=10.2.1**（jarVersion 回填），modDependencies=[ichunutil] | ✅（含容错+回填） |
| upload/PortalGun-1.12.2-7.1.0.jar | mcmod.info：modid=portalgun / version=1.12.2-7.1.0（无 mcversion 键）；MANIFEST 为签名清单（Name+SHA-256-Digest 逐条目属性，无 TweakClass） | forge [VERIFIED] via mcmod.info，modId=portalgun，version=1.12.2-7.1.0 | ✅（签名清单不误报 Meddle） |
| upload/slimefun-united-4.10-alpha+050decd.jar | plugin.yml：name=Slimefun / version=4.10-alpha+050decd / main=io.github.thebusybiscuit.slimefun4.implementation.Slimefun / api-version='1.19' / softdepend 列表 | bukkit [VERIFIED] via plugin.yml，modId=Slimefun，entrypoints=[main 类]，mc=[1.19] | ✅ |
| （附加）component_pool/Literally-Nothing.jar | 多生态共存：plugin.yml + litemod.json(name=literally_nothing,mcversion=1.7.2) + riftmod.json(id=literally_nothing) + fabric.mod.json + mcmod.info + mods.toml | bukkit [VERIFIED] via plugin.yml（Bukkit-first 优先级，与 ModScanner 一致——vanilla 宿主需 BukkitKernel） | ✅ |

### 合成结构样本（真 zip 结构，/tmp/r1a11_synth；历史分支全覆盖）
探针 `/tmp/r1a11/R1A11Probe.java`（真跑 EcosystemDetector.detect）：**PASS=22
FAIL=0 EXIT=0**。覆盖：liteloader（litemod.json / .litemod 扩展名含根文件 /
.litemod 纯扩展名无文件→文件名回退 modId）、rift（riftmod.json listeners 字符串
+{"class"} 两形态 / net/rift/ 类条目 candidate）、meddle（meddle.json / .meddle
+meddle/ 包 / MANIFEST TweakClass / **Forge tweaker 黑名单不误报**→unknown）、
fishmodloader（depends 键 / id=fishmodloader 加载器本体）、fabric（entrypoints
main+client、mixins、depends.minecraft 精确版本）、quilt（quilt_loader 表）、
neoforge（neoforge.mods.toml + versionRange + 同生态依赖）、forge（mods.toml
versionRange）、cpw/mods/fml 包前缀 candidate、非 zip → unreadable UNKNOWN。

## 编译验证（真实执行）
1. 派发单原样命令：`cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "/home/z/my-project/nexus-main/lib/*" -sourcepath /home/z/my-project/nexus-main/src -d /tmp/r1a11 src/nexus/load/EcosystemDetector.java` → **exit=0**（仅 MIXIN 注解处理器 Note 与 implicit-compile 警告，既有噪音）。
2. 探针编译+真跑（-cp /tmp/r1a11:lib/*）→ PASS=22 FAIL=0 EXIT=0。

## 工作日志
- 仓库勘察：EcosystemDetector.java 不存在（Glob 全树 0 命中；T3-H 已记录同一
  事实）→ 以 ModScanner 行为级风格新建于名下路径。
- 通读 ModScanner.java（846 行识别链）/ Ecosystem.java（枚举+T2-D 历史加载器
  线索）/ ModArtifact.java（builder 契约）/ MiniToml / MiniYaml。
- 实读 4 件 upload 样本 + Literally-Nothing（riftmod.json/litemod.json 真实格式
  佐证）+ MITE zip（确认 2017 原始 class 分发、无 FishModLoader 特征）。
- 发现 Morph-1.16.5 mods.toml 真实损坏表头 "[ods]]"（MiniToml 表头解析为
  "ods]"，firstTable("mods")=null）→ 实现容忍回退 firstModsTableTolerant +
  ${file.jarVersion}→Implementation-Version 回填。
- 实现全部指纹分支 + 探针 22 断言全过。

## REQUESTS
1. **ModScanner 回灌**：Morph-1.16.5-10.2.1.jar（heavy_pool）在现 ModScanner
   链下为 ASM heuristic→UNKNOWN（firstTable("mods")=null→readForgeToml 返回
   false，无其他元数据）。EcosystemDetector 的容忍回退已修复该形态。是否将
   ModScanner.readForgeToml 切换/委托 EcosystemDetector（或回灌容忍逻辑）需
   主代理决策——ModScanner.java 非本任务名下文件，未动。
2. FishModLoader 指纹仍为 candidate：仓库无真实样本（MITE zip=2017 原始分发；
   mods.7z.001-007 无 7z 工具不可解——建议主代理提供 7z 或解压 MITE R196
   FishModLoader mod 语料后升级 verified）。
3. Cursed Fabric / Legacy Fabric 版本约束细分未在本类重复实现
   （ModScanner.refineFabricFamily T3-H 修复面所有）；统一入口需协调归属。
4. 派生自 T3-H 的既有缺口沿袭：Risugami's ModLoader / Sponge 无 Ecosystem
   常量（核心目录），本任务范围未处理。

## 阻塞点
- 无。未跑全量 build（按纪律仅 javac 验证 + 探针真跑）。
完成时间戳：2026-01-01T11:05:00Z
