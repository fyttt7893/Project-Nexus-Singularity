# T3-G VersionDetector 版本检测自测固化

- 任务：把"五宿主 BASE-VERSION 精确命中 / 日志零 unknown"固化为可回归的自测（防止继承链重生成等后续迭代引入回归）
- 独占目录：`src/nexus/selftest/SelfTestVersionDetector.java`（新建，唯一改动文件）+ `src/nexus/core/VersionDetector.java`（**只读，未改一字**）
- 基线：git main @91df4a3（工作树另有 T3 并行子代理对 gui/load/mixin/scan 的改动，与本任务无关、未触碰）
- 时间：2026-12-31 14:47 UTC 定稿

---

## 1. VersionDetector 8 级回退真实结构摘要（读码结论，src/nexus/core/VersionDetector.java 640 行）

公共 API：`detect()`（no-throw，绝不返回 null/""/unknown）、`diagnostics()`（每级一条证据/未命中原因 + RESULT 行，永不为空，防御性拷贝）、`detectedFrom()`（"L1".."L8"/"none"）、`UNRESOLVED="unresolved"`。
语义：**管线 8 级全跑**（为 diagnostics 留痕），`Detection.hit` 只记**首个命中**——与依序回退等价；safeRun 兜底任何崩溃 → UNRESOLVED，绝不抛出。

| 级 | 来源 | 命中形态要点 |
|---|---|---|
| L1 | 系统属性 `nexus.baseGameVersion` | sanitizeExplicit：trim；空/"unknown"（不区分大小写）不采信 |
| L2 | 环境变量 `NEXUS_BASE_GAME_VERSION` | 同上 |
| L3 | `sun.java.command` | `--gameVersion X` / `--gameVersion=X` / `-Dnexus.baseGameVersion=X`；值以 `-` 开头不采信；**首个**合法 token 优先 |
| L4 | `java.class.path` 条目文件名 | 正式版需 minecraft/server/client/forge 标记或**纯版本文件名**（防 gson-2.11.0 误报）；快照 `(?:2\d)w\d{2}[a-z]` 自身特异免标记 |
| L5 | cwd/上级 × {"",data,dist,dist/fixtures,fixtures} 下 version.json / version_manifest*（version.json 字典序优先） | 字段序 id→snapshot→latest.release→latest.snapshot，须完整 VERSION_TOKEN；8MB 护栏 |
| L6 | MC 类特征（8 对探针，Items/Screen/RenderSystem/GlStateManager/Blocks/CommandDispatcher/Block/旧GlStateManager） | 仅**外来**类（CodeSource ≠ 自身 fat-jar 垫片）算证据；只给家族级标签（如 1.17-family），绝不虚构精确号 |
| L7 | 兄弟 `versions/` 子目录名 | 须完整版本 token；同名 jar/version.json 佐证优先，否则字典序取首 |
| L8 | dist/fixtures 与 data 下 *.jar 文件名 | 同 L4 消歧规则；dist/fixtures 先于 data |

历史红线：L4-L8 全部未命中 → `"unresolved"` + 逐级诊断，**绝不返回 "unknown"**（V8 前的 unknown 曾被翻译链当真版本号用）。
调用方：`NexusKernel.readBaseVersion`（boot 时 BASE-VERSION + BASE-VERSION-EVIDENCE 逐行 result 日志）。

## 2. 测试覆盖矩阵（SelfTestVersionDetector.java，1053 行，T3G-01..11 共 216 断言）

策略：**进程内**（可 System.setProperty 驱动的 L1/契约）+ **子进程隔离**（每用例一个全新 JVM `--child`，受控 cwd=临时目录/环境变量默认剥除 NEXUS_BASE_GAME_VERSION/classpath=从当前类路径抽取的 4 类最小运行时——VersionDetector 同字节拷贝，天然防 fat-jar 桩污染；机器可读协议 VALUE=/FROM=/DIAG=/END=）。子进程运行时类集含内部类递归抽取（VersionDetector$Detection 漏抽即 NoClassDefFoundError，实测踩过并修复）。

| 组 | 断言要点 | 子进程数 |
|---|---|---|
| T3G-01 L1 | 命中 1.20.4/L1；trim " 1.21.1 "→1.21.1；""/"   "/"unknown"/"Unknown" 全拒绝（from≠L1）；L1 优先于伪造 L3/L4 证据；链式下沉 L1→L3→L4（父环境干净时） | 0 |
| T3G-02 契约 | UNRESOLVED="unresolved"、PROP/ENV 键名反射冻结；diagnostics() 恒 9 行（L1..L8 各 1 + RESULT）；RESULT 行与 value/from 一致；防御性拷贝（外部 clear 不影响） | 0 |
| T3G-03 L2 | 命中 1.19.2/L2；trim；env="unknown"→unresolved/none | 3 |
| T3G-04 L3 | 空格/= 两种 --gameVersion、-Dnexus.baseGameVersion=、快照 24w06a、首 token 优先（-D 在前）、`--gameVersion -invalid` 不采信→unresolved | 6 |
| T3G-05 L4 | minecraft 标记 / 快照 / 纯版本名 1.20.4.jar / forge 标记 / 1.21-pre2 后缀保留 / **gson-2.11.0 不采信** | 6 |
| T3G-06 L5 | id / snapshot / latest.release 优先于 latest.snapshot / version_manifest.json / version.json 优先于 version_manifest / data 子目录 / garbage 串拒绝（"字段无效"日志）/ 数字 id 拒绝 | 8 |
| T3G-07 L6 | FAMILY_PROBES 8 对清单**反射深冻结**；自身垫片剔除（同 CodeSource 的 Items→未命中+“垫片已剔除: Items”）；外来 jar 的 Screen→1.17-family/L6 且值必以 -family 结尾（家族级语义冻结） | 2 |
| T3G-08 L7 | 无佐证字典序取首 1.16.5；同名 jar 佐证优先 1.20.4；非版本目录名忽略 | 3 |
| T3G-09 L8 | dist/fixtures 命中 / data 命中 / dist/fixtures 优先于 data / nxlib-2.11.0.jar 库版本号不采信 | 4 |
| T3G-10 UNRESOLVED | 全空环境→"unresolved"/none，8 级全"未命中"，RESULT 行精确等于 `RESULT: unresolved from none（8 级回退全部未命中——绝不返回 unknown）`；`--diag-first`：diagnostics() 先于 detect() 调用现场补跑（9 行 + from=none） | 2 |
| T3G-11 跨级优先级 | L2>L5、L3>L5、L4>L5、L5>(L6+L7+L8)、L6>(L7+L8)、L7>L8、L1>全部（7 级证据同时在场） | 7 |
| **合计** | 216 断言（每子进程另含全局不变量：协议完整/值非 unknown/9 行/RESULT 一致） | **41** |

## 3. 编译与运行证据

```bash
# 编译（4 文件闭包 = 自测类 + VersionDetector + MiniJson + NexusLogger；与 build.sh 同参风格）
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp src -d /tmp/t3g \
    src/nexus/selftest/SelfTestVersionDetector.java src/nexus/core/VersionDetector.java \
    src/nexus/net/MiniJson.java src/nexus/core/NexusLogger.java
# → COMPILE OK（仅 MiniJson 既有 unchecked 提示，非本任务面）

# 独立运行（repo 根 cwd / 中性 cwd=/tmp 各一次 + 稳定性复跑×2 + 单 jar 类路径模拟 fat-jar + run(Path) 挂载式调用）
/home/z/my-project/tools/jdk21/bin/java -cp /tmp/t3g nexus.selftest.SelfTestVersionDetector --selftest
```
输出（全部一致，exit=0）：
```
SELFTEST T3G-01 l1-property: PASS (forced=1.20.4/L1; trim=true; rejected=[blank,unknown,Unknown]=true; priorityOverL3L4=true; chain L1->L3->L4=true)
SELFTEST T3G-02 contract: PASS (9-lines=true; per-level=1=true; RESULT-consistent=true; defensive-copy=true; constants-frozen=true)
SELFTEST T3G-03 l2-env: PASS (hit=1.19.2/L2=true; trim=true; unknown-rejected->unresolved=true)
SELFTEST T3G-04 l3-commandline: PASS（6 用例全 ✓，含 --gameVersion -invalid→unresolved/none）
SELFTEST T3G-05 l4-classpath: PASS（6 用例全 ✓，含 gson-2.11.0→unresolved/none）
SELFTEST T3G-06 l5-manifest: PASS (id->1.20.4; snapshot->24w06a; latest.release->1.21.1; manifest->1.16.5; version.json-priority->1.20.4; data-subdir->1.18.2; garbage->unresolved; numeric-id->unresolved)
SELFTEST T3G-07 l6-class-probe: PASS (probes-frozen=true; own-stub-excluded=true/true; foreign->1.17-family/L6=true)
SELFTEST T3G-08 l7-versions-dir: PASS (no-evidence->1.16.5; evidence->1.20.4; non-version-ignored->1.18.2)
SELFTEST T3G-09 l8-jar-names: PASS (fixtures->1.16.5; data->24w06a; precedence->1.16.5; lib-version-rejected->unresolved)
SELFTEST T3G-10 unresolved-semantics: PASS (value=unresolved/from=none; 8-level-miss=true; exact-RESULT=true; diag-first-autorun=true)
SELFTEST T3G-11 cross-level-priority: PASS (L2>L5->1.19.2; L3>L5->1.18.2; L4>L5->1.19.2; L5>rest->1.20.4; L6>rest->1.17-family; L7>L8->1.16.5; L1>all->1.21.1)
SELFTEST T3G version-detector: PASS (216/216 assertions)   # exit=0
```
- 单 jar 类路径（模拟 fat-jar 注册场景）：PASS 216/216（证明资源抽取对 jar 代码源同样成立）
- `run(Path)` 挂载式调用（模拟 SelfTestRunner）：返回空列表，耗时 **3.45s**（41 个 -Xmx256m 短命子 JVM 串行）
- 临时目录清理实测无残留（/tmp/nxtg* 全清）

## 4. 发现的问题

**核心逻辑：未发现需要修改 VersionDetector 的真实缺陷**（8 级语义、消歧、优先级、no-unknown 兜底全部按设计实证通过）。记录观察项（非缺陷，未改只读面）：
1. **测试基建坑（本任务自踩自修）**：子进程最小运行时若漏抽被测类的内部类（`VersionDetector$Detection` 在 detect() 字节码内被引用），子 JVM 链接期即 NoClassDefFoundError。已修复：RT_CLASSES 经 class 字面量 + `getDeclaredClasses()` 递归全量抽取（重命名即编译失败，天然冻结）。
2. L4/L8 消歧标记集（minecraft/server/client/forge）未含 "paper"/"fabric" 等——纯版本文件名兜底 + 五宿主已全命中，现状安全；若未来宿主命名形如 `paper-1.21.1.jar`（无 "server"/"client" 字样）需扩 RELEASE_MARKERS。**当前不算缺陷**。
3. L5 只扫 cwd 与其上级两层（不递归），性能可控，符合 .minecraft 惯例布局；深嵌套部署需靠 L1/L2/L3 显式声明。
4. 快照正则 `(?:2\d)w\d{2}[a-z]` 到 29w99 后失效（2030 年前无虞，工程上可忽略）。
5. `V9SelfTest.V9-01` 是弱断言（只测 L1 强制 + 非 unknown）；T3G 套件是其严格超集。建议保留（互不冲突，成本 <50ms），主代理可自行决定是否退役。

## 5. 需要的注册 diff（SelfTestRunner.java —— 不在独占面，**未直接改**，主代理应用）

`src/nexus/selftest/SelfTestRunner.java` 的 `run(String homeArg)` 中、v9 段（约 L96-103）之后追加：
```java
// 6) T3G 版本检测 8 级回退回归固化（VersionDetector 自测，子进程隔离，约 +3.5s）
List<String> t3gFailures = SelfTestVersionDetector.run(home);
if (t3gFailures.isEmpty()) {
    NexusLogger.result("SELFTEST t3g-version-detector: PASS (8-level fallback regression matrix)");
} else {
    failures.addAll(t3gFailures);
    NexusLogger.result("SELFTEST t3g-version-detector: FAILURES=" + t3gFailures);
}
```
说明：新文件已在 `src/nexus/selftest/`，`scripts/build.sh` 全量编译会自动打进 dist/nexus-loader.jar；应用上述 3 行后 `java -jar dist/nexus-loader.jar --selftest` 即含本回归。

## 6. 已完成 / 下一步 / 阻塞点

**已完成**
- [x] 通读 VersionDetector.java（core/，确认 8 级真实结构与 API）
- [x] 摸清 selftest 注册机制：SelfTest(瘦 main, 反射调入内核隔离加载器) → SelfTestRunner.run → V4SelfTest/V9SelfTest.run(home) 返回 List<String>（空=过）；V9-01 即现有弱版本自测
- [x] 新建 src/nexus/selftest/SelfTestVersionDetector.java（T3G-01..11，216 断言，41 子进程，纯单元级不启动 MC）
- [x] javac 编译验证（-encoding UTF-8 -nowarn -proc:none，与 build.sh 同风格）
- [x] java 运行验证：repo cwd / 中性 cwd / 单 jar 类路径 / run(Path) 挂载式，全部 PASS 216/216、exit=0、复跑稳定
- [x] 反射冻结：UNRESOLVED 常量、PROP/ENV 键名、FAMILY_PROBES 8 对探针（防无声漂移）
- [x] git 足迹确认：仅新增本文件，VersionDetector.java 零改动

**下一步（主代理）**
1. 应用 §5 注册 diff（SelfTestRunner +3 段）→ build.sh → `java -jar dist/nexus-loader.jar --selftest` 期望新增 `SELFTEST t3g-version-detector: PASS`，final 仍 ALL PASS
2. T3-A 继承链重生成落地后重跑本套件 + 五宿主双端（本套件是重生成对检测面回归的第一道闸）

**阻塞点**：无

## 7. 编译/运行状态（时间戳）

| 时间 (UTC) | 事件 | 结果 |
|---|---|---|
| 2026-12-31 14:39 | 源码定稿（1053 行） | - |
| 2026-12-31 14:45 | javac 4 文件闭包 → /tmp/t3g | COMPILE OK |
| 2026-12-31 14:45 | 首跑（子进程漏抽内部类） | FAILURES（基建坑，见 §4.1） |
| 2026-12-31 14:46 | 修复 RT_CLASSES 递归抽取后复跑 | **PASS 216/216，exit=0** |
| 2026-12-31 14:46 | 中性 cwd(/tmp) / 单 jar 类路径 / 复跑×2 | PASS 216/216 ×4，exit=0 |
| 2026-12-31 14:47 | run(Path) 挂载式调用（SelfTestRunner 模拟） | OK，3454ms |
