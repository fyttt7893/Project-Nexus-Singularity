# Round 2 Agent 9 — R2-9 ModScanner Morph 容错回灌 + UNKNOWN 统一入口

STATUS: DONE

## 任务目标（R1-11 REQUEST #1/#3 回灌）
- ModScanner 自身识别 UNKNOWN 时调用 `nexus.load.EcosystemDetector.detect(path)` 兜底
  （R1-11 产物，本轮只读）；EcosystemDetector 置信度低（CANDIDATE）时保持 UNKNOWN（不臆造）。
- upload 四真实样本（SRParasites/Morph/PortalGun/slimefun）静态验证 + 编译验证。

## 名下文件
- `src/nexus/scan/ModScanner.java`（ModScanner 真实路径；EcosystemDetector.java 本轮只读未动）。

## 实现（行为说明）
1. **UNKNOWN 统一兜底入口 `backfillFromEcosystemDetector(Path, Builder)`**（新增私有方法）：
   - 触发点一：scanDeep 主链（fabric→quilt→neoforge/mods.toml→bukkit→历史加载器→mcmod.info）
     全未命中且 `resolveUnknown()==UNKNOWN` 时回灌；
   - 触发点二：主链 catch 分支（异常未必真不可读——个别解析器抛出而 JarFile 完好）同走兜底，
     兜底也失败时保留 `unreadable:` 语义（内核按 classCount==0+UNKNOWN 判 UNREADABLE，不伪造）。
   - 回填门槛：仅 `Detection.ecosystem != UNKNOWN && confidence == VERIFIED` 回填
     ecosystem/source/modId/name/version/declaredMcVersions/versionRanges/entrypoints/
     client·server 入口/mixinConfigs/modDependencies（ModArtifact.Builder 既有字段通路）；
     CANDIDATE（net.rift 包前缀 / meddle / FML 包前缀 / fishmodloader）与 UNKNOWN 一律不回填。
   - 回灌成功 source 带 ` [EcosystemDetector backfill]` 尾标 → DropInDetector 的
     `!source.startsWith("ASM heuristic")` 判据视为有真实元数据（与直读命中 mods.toml 同语义）；
     兜底失败则 source/UNREADABLE 判定路径完全不变。
2. **`readForgeToml` 的 `${file.jarVersion}` 回填**（新增 `resolveJarVersion`，FML 真实行为：
   以 MANIFEST Implementation-Version 代入；清单缺失保留字面量，与 EcosystemDetector 同口径）。
   这是本次勘察发现的 Morph **真实**残余缺口（见下），ModScanner 原先输出字面量 `${file.jarVersion}`。

## ⚠ 关键勘察发现：R1-11 的"[ods]] 损坏表头"系显示层伪影
R1-11 进度文件（round_1_agent_11.md）记载 upload/Morph-1.16.5-10.2.1.jar 的 mods.toml
表头为损坏的 `[ods]]`，并据此认定 ModScanner 对 Morph 判 UNKNOWN。本轮字节级复核
（`unzip -p | od -c` + 逐字符打印，line6.length=8 → `[[mods]]`，**完全完好**）：
该文件表头从未损坏——"[ods]]" 是本沙箱输出管道对 `[[m` 序列的吞字伪影（实测
`printf 'A[[mods]]B'` 回显 `A[ods]]B`；`od -c`/逐字符打印不受影响，`cat -A` 受影响）。
因此 **ModScanner 主链一直就能识别真实 Morph 为 forge**（R1-11 REQUEST #1 前提不成立），
其真实缺口仅为 `version=${file.jarVersion}` 字面量（本轮已由 resolveJarVersion 修复为 10.2.1）。
R1-11 的 EcosystemDetector 容忍回退逻辑本身仍正确（对真正损坏表头有效，本轮合成样本实证回灌成功）。

## 真实样本矩阵（改后 ModScanner.scanDeep 完整链，探针 /tmp/r2a9/R2A9Probe.java，EXIT=0）
| 样本 | 识别输出（ecosystem/modId/version/source） | EcosystemDetector.detect 对照 | 一致 |
|---|---|---|---|
| upload/SRParasites-1.12.2v1.9.21.jar | forge / srparasites / 1.9.21 / mcmod.info（mc=[1.12.2]，classCount=868） | forge [VERIFIED] via mcmod.info 同字段 | ✅ 主链命中，回灌未触发（无尾标） |
| upload/Morph-1.16.5-10.2.1.jar | forge / morph / **10.2.1**（jarVersion 回填）/ META-INF/mods.toml（deps=[ichunutil]，classCount=150） | forge [VERIFIED] version=10.2.1 | ✅ **改前 version 为字面量 `${file.jarVersion}`，改后与 detector 对齐** |
| upload/PortalGun-1.12.2-7.1.0.jar | forge / portalgun / 1.12.2-7.1.0 / mcmod.info（classCount=39） | forge [VERIFIED] 同字段 | ✅ 主链命中 |
| upload/slimefun-united-4.10-alpha+050decd.jar | bukkit / Slimefun / 4.10-alpha+050decd / plugin.yml（mc=[1.19]，entrypoints=main 类，classCount=3935） | bukkit [VERIFIED] 同字段 | ✅ 主链命中 |

### 回灌行为验证（探针 PASS=3 FAIL=0）
| 场景 | 结果 | 判定 |
|---|---|---|
| 合成真实损坏表头 `[ods]]` + `${file.jarVersion}` + MANIFEST Impl-Version 10.2.1 | ModScanner 链→UNKNOWN→回灌：forge/morph/**10.2.1**/source=`META-INF/mods.toml [EcosystemDetector backfill]`/deps=[ichunutil×2]（detector 侧重复收集，见 REQUESTS） | ✅ 正向回灌通路实证 |
| 合成 candidate-only jar（仅 net/rift/ 类条目，无元数据） | unknown + `ASM heuristic`（detector 判 RIFT CANDIDATE 被拒） | ✅ 低置信度保持 UNKNOWN |
| 非 zip 文件 | unknown + `unreadable: ZipException...` | ✅ 兜底不伪造 |
| data/heavy_pool(6)+data/components(75) 全池冒烟 | 0 异常；池内无一触发回灌（全部主链命中；components 2 件 UNKNOWN 为 BTWMod4/MITE drop-in，detector 亦 unknown，正确保持） | ✅ 无回归 |

## 编译验证（真实执行）
- 派发单原样命令：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a9_final src/nexus/scan/ModScanner.java` → **exit=0**（仅 MIXIN 注解处理器 Note 与 implicit-compile 警告，与 R1-11 记录的既有噪音一致；隐式编译 EcosystemDetector/JarIntrospector/MiniToml 等一并通过）。
- 探针编译+真跑（-cp /tmp/r2a9:lib/*）→ PASS=3 FAIL=0 EXIT=0；全池冒烟 0 异常。

## REQUESTS
1. **R1-11 进度文件勘误建议**（主代理决策，EcosystemDetector.java 本轮只读未动）：
   round_1_agent_11.md 的 Morph 行"[ods]] 真实损坏表头"与 REQUEST #1 的"ModScanner 判
   Morph UNKNOWN"前提均为沙箱显示层伪影（`[[m` 吞字），实际文件表头完好、ModScanner 一直
   识别为 forge。EcosystemDetector 的容忍回退与 jarVersion 回填逻辑本身正确保留即可。
2. **EcosystemDetector 容忍路径 dependencies 双收**（其名下文件，未动）：损坏表头形态下
   `readForgeToml` 先按 `dependencies.<modId>` 收集、再按 firstTable("mods")==null 的全
   `dependencies.*` 轮询重复收集 → modDependencies 出现 `[ichunutil, ichunutil]`（本探针
   合成样本实证）。建议 R1-11 归属方加去重或二选一。
3. 沙箱显示层 `[[m` 吞字伪影影响所有 cat 管道读文件的操作（含其他代理的勘验），建议主代理
   向后续轮次通告：字节级复核一律用 `od -c` 或逐字符打印。
4. nexus 打包（build.sh，本轮禁用）需确认 nexus/load/EcosystemDetector.class 随 ModScanner
   一并入 nexus-loader.jar（同在 src 树，常规打包即覆盖）。

## 工作日志
- 定位 ModScanner（src/nexus/scan/ModScanner.java:45）→ 通读 846 行识别链 + UNKNOWN 两处判定
  （scanDeep ASM-heuristic 分支 / catch 分支）+ DropInDetector 对 source 的 startsWith 判据。
- 实现回灌 + jarVersion 回填 → 编译 → 四样本探针 → 发现 Morph 竟由主链识别（无回灌尾标）→
  字节级复核揭穿显示伪影（od -c + 逐字符 + printf 复现）→ 确认真实缺口为 version 字面量并已修。
- 全池冒烟（heavy_pool/components 81 件）0 异常、无意外回灌。

## 阻塞点
- 无。未跑全量 build / 未跑真实游戏（按纪律，静态识别验证 + 探针真跑已覆盖）。
完成时间戳：2027-01-01T11:45:00Z（沙箱时钟）
