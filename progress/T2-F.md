# T2-F NexusKernel 委托 + nexus gui 命令 + V9SelfTest

## 状态：已完成（2026-12-31 12:08，编译 0 错误 + 5 用例真实运行全 PASS）

## 目标回顾
1. `NexusKernel.readBaseVersion` 委托 `nexus.core.VersionDetector.detect()`（T2-B 契约），
   null -> UNRESOLVED；日志一行 `BASE-VERSION: <v>` + 每条 diagnostics() 证据一行；保留原签名。
2. `NexusMenu` 新增 `gui` 命令：`nexus.gui.GuiNexusConfig.build().renderEachTab(dist/gui)`
   （T2-C 契约），打印每张 PNG 路径与字节数；help 文本同步补 gui。
3. 新建 `V9SelfTest`（V9-01..05）并在 SelfTestRunner 注册（镜像 V4 模式）。

## 改动文件（独占清单内）
- `src/nexus/core/NexusKernel.java`
  - `readBaseVersion(Path home)`：签名不变，全部逻辑改为委托
    `VersionDetector.detect()`（try/catch 包裹，崩溃 -> warn + UNRESOLVED）；
    null/空串 -> `VersionDetector.UNRESOLVED`；
    `NexusLogger.result("BASE-VERSION: <v> (from <detectedFrom()>)")` 一行
    + 每条 `diagnostics()` 证据一行 `BASE-VERSION-EVIDENCE: <evidence>`；
    `detectedFrom()` 不可用时省略来源（`detectorSource()` 辅助方法，不阻断启动）。
  - `baseVersion` 字段初始值 "unknown" -> `VersionDetector.UNRESOLVED`
    （"绝不返回 unknown" 语义；UNRESOLVED 为编译期常量，无类加载副作用）。
- `src/nexus/ui/NexusMenu.java`
  - switch 新增 `case "gui": return guiRender();`（diag 之后）；
  - `guiRender()`：`home/dist/gui` 不存在则 `Files.createDirectories`，
    `nexus.gui.GuiNexusConfig.build().renderEachTab(outDir)`，每张 PNG
    `NEXUS-MENU-GUI: <path> (<bytes> bytes)`（result 日志）+ 命令返回文本逐张列出；
  - help 文本补 `gui`；类 javadoc 命令清单补 gui 一行。
- `src/nexus/selftest/V9SelfTest.java`（新建，294 行）
  - 签名 `public static List<String> run(Path home)`（与 V4SelfTest 同款，空列表=全过）。
- `src/nexus/selftest/SelfTestRunner.java`
  - v4 段之后新增第 5 段：`V9SelfTest.run(home)`，PASS/FAILURES 日志格式与 v4 段一致，
    failures 并入总表（final: ALL PASS 判定覆盖 v9）。

## 5 个自测用例断言细节
- **V9-01 version**：备份 `nexus.baseGameVersion` 原值 → setProperty("1.20.4") →
  `detect()=="1.20.4"` → 还原/清除属性 → `detect()` 非 null 且 != "unknown"
  （resolved 或 UNRESOLVED 均可）→ `diagnostics()` 非空。实测：
  forced=1.20.4，unforced=1.17-family（L6 类特征真实命中），evidence=9 条。
- **V9-02 probe**：`recordedCount()` 前后取值（long，兼容 int/long 返回）→
  `record("nexus.selftest.V9SelfTest.v902probe","v902-selftest-marker")` →
  `tail(64)` 中出现 "v902"（键/值双含 token，兼容仅键/仅值/联合格式）→
  after>before → `typedDefault(int.class)` equals Integer(0) →
  `typedDefault(String.class)==null`（ABSENT）→
  `typedDefault(List.class)` instanceof List 且 size==0。实测：0→1，int=0/string=null/list.size=0。
- **V9-03 gui**：`Files.createTempDirectory` → `GuiNexusConfig.build().renderEachTab(dir)`
  返回恰 4 张；每张 `Files.isRegularFile` 且 `Files.size>1024` 且 `ImageIO.read` 读回
  统计不同 RGB 颜色数 >8（早退阈值 64，非单色判定）。实测：4/4 张
  17-43KB、65 色（早退值），无头 AWT 渲染可用。
- **V9-04 historical**：JarOutputStream 自包含构造两个临时 jar——
  ①`litemod.json`（name/mcversion/version/revision）→ `ModScanner.scanDeep` →
  `ecosystem==Ecosystem.LITELOADER`；②`fabric.mod.json`（depends 含键
  "legacy-fabric" + minecraft "1.14.4"）→ `ecosystem==Ecosystem.LEGACY_FABRIC`。
  已按 T2-D 落地实现核对调用方式：scanDeep 主链 readHistoricalLoaders（litemod 路径）
  + readFabric 内 refineFabricFamily hasDependsKey 精确匹配（"legacy-fabric" 归一化
  equals）→ 两条路径均命中。实测：liteloader[litemod.json] / legacy-fabric[fabric.mod.json]。
- **V9-05 dropin-guard**（镜像 V4-07）：`DataOutputStream` 手工合成最小合法 class 文件
  （Java 8 版本头，public 类 + 默认构造器，常量池 9 项，字节码
  aload_0/invokespecial/Object.<init>/return）×2——`net/minecraft/v9probe/LeakProbe`
  + `net/nexus/v9/dropin/AdditiveProbe`，写入临时 jar；`new NexusClassLoader("bay-v9-dropin",
  jar, null, true)`：
  ①附加类 `Class.forName(...,true,sandbox)` 成功且 `getClassLoader()==sandbox`
  （对照组：证明 jar 内字节码本身可加载，排除"CNFE 只因字节坏"假阳性）；
  ②`net.minecraft.v9probe.LeakProbe`：CNFE = 重定向生效（内核链无该宿主类）；
  若可加载则其加载器必须 != sandbox（V4-07 根因回归守卫：第二定义路径不得
  define net.minecraft.*）。实测：additive=true、未泄漏=true，
  且 NexusClassLoader 打出 `SANDBOX-REDIRECT: net.minecraft.v9probe.LeakProbe`。

## 验证结果
1. **编译**：`javac -encoding UTF-8 -d /tmp/t2f-classes -cp "dist/lib/*:<brigadier类目录>"
   -sourcepath src <4 个文件>` → **0 error**（T2-B/C/D/E 全部落地后一次通过；
   并行未完成期间已按契约先写好并经 /tmp 桩验证）。
   说明：任务原始命令无 -cp，会因 gson/asm/brigadier 等第三方 jar 不在默认
   classpath 报错（dist/lib 才有）；补 `-cp "dist/lib/*"` 后干净通过。
   brigadier 类来自旧会话 /tmp/my-project/nexus/build/brigadier（src 无其源码，
   生成域 RegisterCommandsEvent 需要）。
2. **运行时冒烟**（/tmp 驱动，非游戏、非 build.sh）：
   - `V9SelfTest.run` 单独：**5/5 PASS**，failures=[]；
   - `SelfTestRunner.run` 全链：v4 段 PASS/SKIP（SKIP 均为 /tmp 临时 home 无
     fixtures/donor 的环境因素）+ **v9-features: PASS**；mixin-pipeline FAIL 仅
     为裸 classpath 运行环境所致（基线 dist/nexus-loader.jar 原生跑同项 PASS、
     final ALL PASS，已对照排除回归）；
   - `NexusMenu.handleCommand("gui")`：渲染 4 张 PNG 至 home/dist/gui，逐张打印
     路径+字节；`help` 含 gui；
   - 反射调 `readBaseVersion`：`BASE-VERSION: 1.17-family (from L6)` + 9 条
     BASE-VERSION-EVIDENCE 逐行落日志，返回值非 unknown；
     `baseVersionSafe()`（未 boot）= "unresolved"。

## 阻塞 / 环境发现（供主代理处理）
1. **`/home/z/my-project/tools/jdk21/bin/javac` 仍不存在**（bin/ 空，T2-K 资产重拉中）。
   本次验证用 `/tmp/my-project/tools/jdk21/bin/javac`（旧会话残留，javac 21.0.5，
   可用）；T2-E 另有 /tmp/t2e-jdk-dl/。canonical 路径恢复前 build.sh 无法执行。
2. 验证命令需补 `-cp "dist/lib/*"`（gson/asm 等）与 brigadier 类源——真实
   build.sh（T2-J 域）的完整 classpath 不受影响。
3. 契约观察（已自然消解）：T2-C 曾按 String 理解 `VersionDetector.diagnostics()`，
   最终 T2-B 实现为 `List<String>`，T2-C 已自行适配（本次全量编译 0 错误含 gui 套件）。
   MAIN 无需行动，仅备案。

## 交接
- V9SelfTest 五用例对 T2-B（VersionDetector/BehaviorProbe）、T2-C（GuiNexusConfig
  四标签页无头渲染）、T2-D（litemod/legacy-fabric 识别）、T2-E（NexusClassLoader
  第二定义路径守卫 + nexus.runtime. parent-first）形成端到端回归网：
  主代理重建 dist 后 `java -jar dist/nexus-loader.jar --selftest` 应见
  `SELFTEST v9-features: PASS` 且 final ALL PASS（V4-06/07 需 fixtures，
  V4-05 依赖 mixin 环境，均由正式构建环境满足）。
- `nexus gui` 命令输出目录为 home 相对 `dist/gui`（与 dist/fixtures 同层）。
- 未动独占清单外任何文件；/tmp 驱动与桩均为一次性验证产物，不入库。
