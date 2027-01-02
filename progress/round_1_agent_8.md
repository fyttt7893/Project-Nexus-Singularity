# Round 1 · SA-1.8 JarJarExtractor 递归提取加固

## STATUS

DONE — 四项真实变体全部落地并自检通过（22+ 项断言 ALL PASS），`JarJarExtractor.java` 单文件编译通过，JDK-only 零新增依赖。

## CHANGES（仅 src/nexus/load/JarJarExtractor.java）

1. **metadata.json 缺失兜底**
   - 新增 `readDeclared()`：读取 `META-INF/jarjar/metadata.json`，解析为「声明路径 -> sha256」映射（JDK-only 极简 JSON 游标解析器 `JsonCursor`，兼容 `{"jars":[...]}` 与任意嵌套形态，字符串转义/`\uXXXX` 全支持）。
   - 清单缺失 / 不可读 / 不可解析 / 无可用声明 -> 回退目录扫描全量提取，日志 `[JARJAR] metadata.json missing or unusable in <jar>; directory-scan fallback for N nested jar(s)`。
   - 清单在位时按 Forge 运行时语义只装载声明项（未声明条目 `[JARJAR] undeclared nested jar ignored`）；声明了但容器内缺失 -> `[JARJAR] declared but absent in container`。
   - 清单给出 sha256 时做完整性校验，不一致拒绝落盘（`[JARJAR] sha256 mismatch, entry rejected`），防被替换/损坏的内嵌库进舱。
   - Fabric jij（`META-INF/jars/`）无清单概念，始终全量，且不触发兜底告警（避免每个 Fabric mod 刷噪音）。

2. **嵌套再嵌套 + zip-bomb 保险丝**
   - 递归深度上限沿用 `MAX_NESTING_DEPTH = 8`（含环检测）。
   - 新增 `MAX_ENTRY_BYTES = 64MB`（单条目）与 `MAX_TOTAL_BYTES = 512MB`（单 JVM 累计），`transferWithBudget()` 流式计数熔断；声明尺寸超限条目在解压前快速否决；累计预算耗尽只告警一次（`BUDGET_WARNED` 闸）。
   - 熔断按条目级容错处理（`BudgetExceededException` 被逐条捕获、跳过、记录），不中断整轮提取。
   - metadata.json 自身读取上限 1MB（`readBounded`），防元数据当炸弹。

3. **路径穿越规范化拒绝**
   - 新增 `normalizeEntryName()`：折叠 `./` 与重复分隔符，遇 `..` 段、绝对路径、反斜杠、空字节、空名抛 `IllegalArgumentException`。
   - 条目循环先规范化再二次安全校验（`isSafeEntryName`），拒绝项打 `[JARJAR] path traversal rejected: entry <raw> ... (原因)`；目标仍须 `isUnderRoot` 落在 jarjar 根内。
   - 清单里的声明路径同样走规范化安全校验（`../x.jar` 直接忽略并告警）。

4. **已提取缓存（CRC32 + size）**
   - 新增 `EXTRACT_CACHE`：键 = `CRC32:size:规范化条目名` -> 已落盘槽位绝对路径。
   - 两级命中：① 同 JVM 内存表命中且槽位尺寸一致 -> 零解压零哈希复用；② 跨 JVM 冷启动 -> 槽位尺寸 == 条目声明尺寸且磁盘 CRC32 == 条目 CRC32 即复用（只读磁盘算 CRC，不解压 zip 条目）。
   - 无指纹（CRC/size 未知）或内容不符一律按未命中处理，回落完整解压 + SHA 冲突决策，避免误复用。
   - 命中日志 `[JARJAR] cache hit <slot> (<bytes> bytes, crc32 <hex>) — reuse extracted slot, decompression skipped`。
   - 新增自检面：`cacheHitCount()`、`decompressedBytes()`（原有 `extractedCount()` 语义不变，缓存命中计入）。

5. 全部新增逻辑带中文注释 + `[JARJAR]` 前缀日志；公有 API 仅新增常量与两个只读自检方法，`collectJarJar/extractJarJar` 签名与行为完全兼容（NexusKernel / ClientHarness 调用点无需改动）。

## COMPILE

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn \
  -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_8_classes src/nexus/load/JarJarExtractor.java
# 退出码 0，无 error / warning
```

自检脚手架（不入库，`/home/z/.sa18-test`）：`Sa18JarJarSelfTest` 覆盖
metadata 缺失兜底、嵌套两层递归、声明集过滤、sha256 拒绝、`../` 穿越拒绝、
缓存命中零解压、70MB 条目快速否决、谎报 size 的流式熔断、JSON 解析、Fabric jij 不刷告警
—— `SA18-SELFTEST: ALL PASS`（24 项 CHECK 全 PASS）。

门禁旁证：`python3 tools/ast_analyzer.py src` -> EMPTY_BODY=0 / UOE=0 / NOT_IMPL=0 / MARKER=0（仅存量 2 项：`OpenGLRendererBridge.degradedAvailable` LITERAL_BODY、`org.bukkit.Registry` EMPTY_CTOR，均非本文件）；`coverage_checker` empty=2（同上存量）。注：跑分析器会重新生成 `tools/ast_report.json`（内容等价，仅时间戳/扫描计数刷新）。

## REQUESTS

1. **依赖方全量编译当前被并行改动的其他文件阻断**：`EcosystemDetector.java:410`（illegal start of expression）、`ForgeSrgRemapper.java:290/296/422/714`、`DropInSandbox.java:306`、`MixinConflictGuard.kernelShardBlockedForThirdParty` 缺符号 —— 与本文件无关（本文件独立编译干净），请对应 SA 修复后再做一次全量 `javac` 回归。
2. **同名内嵌库跨容器冲突（设计遗留，未擅自改路径契约）**：提取目录按「容器 jar 文件名」命名，若两个不同容器带同名不同内容的内嵌库（如都叫 `common.jar`），现有 SHA 冲突决策会「保留首个」并丢弃后者，可能挂错库。若要彻底消除，需把嵌套容器目录名加上内容指纹（如 `<name>-<sha8>`），但这会改变既有 `nexus-remapped/jarjar/<mod>/` 路径契约与日志锚点，建议主代理裁定后再做。
3. `metadata.json` 的 sha256 校验按「不匹配即拒绝落盘」实现（安全优先）。若后续真实 Forge 语料出现清单哈希与文件字节不一致的合法案例（例如清单记录的是重签名前的哈希），需要降级为「告警但放行」——建议 R2 用真实 create/flywheel jar 验证一轮。
