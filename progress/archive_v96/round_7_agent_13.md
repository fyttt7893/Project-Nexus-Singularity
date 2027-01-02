# Round 7 — Agent 13 (SA-7.13) bootstrap 白名单方案对比归档 + v2 完备性勘验（Task ID R7-13）

- Task ID: R7-13（round7_plan R7-9 治理面；R6-13 根因链后续）
- STATUS: DONE（收工 2027-01-01 15:03 UTC；全程静态分析只读——javap/javac 输出到 /tmp，未触碰 dist（混沌引擎 pid 29731 正以 v2 dist 运行中）、未 git、未真实游戏）
- 产出：本文件（勘验矩阵 + 方案对比归档）+ 根目录 DOCUMENTATION.md 白名单 v1/v2 对比小节（bundler 架构段内）

## 1. 勘验对象

- v2 白名单正则（dist/nexus-loader.jar 内 NexusAgent CP #172 实证，与 src v2 注释一致）：
  `nexus/hooks/.+\.class | nexus/load/SideDetector(\$.+)?\.class | nexus/core/NexusLogger(\$.+)?\.class | nexus/obf/dedicatedserver\.properties`
- jar 内命中 6 条目：NexusHooks / SideDetector / SideDetector$Env / SideDetector$Side / NexusLogger / dedicatedserver.properties
- 前提校验：dist jar（14:37 构建）与当前 v2 源码同步——javac 重编三类后 CP 外部引用集 diff 逐一 SYNC-OK ✓

## 2. v2 完备性勘验矩阵（javap -v/-c 只读；非 JDK 引用全标注）

| 类 | 非 JDK CP 引用 | 判定 | 依据 |
|---|---|---|---|
| NexusHooks | 仅自身（self） | **白名单内** | CP 唯一 Class 自引用 + JDK；资源读 dedicatedserver.properties（白名单内条目）✓ |
| NexusLogger | 仅自身（self） | **白名单内** | CP 唯一 Class 自引用；clinit 全 java.base（Collections/DateTimeFormatter/Files）✓ |
| SideDetector$Env | Env 自身 + SideDetector | **白名单内** | 枚举机制（java.base Enum）+ 外部类均在白名单 ✓ |
| SideDetector$Side | Side 自身 + SideDetector | **白名单内** | 同上；无匿名常量子类（jar 无 SideDetector$1）✓ |
| SideDetector | NexusLogger（#28+Methodref）、Env/Side（Fieldref） | **白名单内** | 注入路径直接触达 ✓ |
| SideDetector | ModArtifact（Class #226 + Fieldref #225 file） | **惰性（安全）** | 仅 filterForEnv 形参/`artifact.file` getfield：接收者静态类型与 CP owner **同名恒等**（HotSpot 验证期零装载）；执行期仅 kernel 链调用（EntrypointInvoker→内核/app 类路径副本），注入路径不触达 |
| SideDetector | TranslationEngine（#96）+ HostBridge（#106；get/bridge/hostLoader/dedicatedServer 4 组 Methodref） | **惰性（try-catch 兜底实证）** | 仅存在于 detect()/refreshFromRuntime() 方法体内；异常表实证：detect try[100,123)→catch Throwable@126 覆盖 get@100/bridge@109,116/hostLoader@119；refreshFromRuntime try[35,68)→catch Throwable@71 覆盖 get@35/bridge@44,51/dedicatedServer@54——NCDFE(Error)⊂Throwable 必兜；验证期同名恒等不装载 |
| SideDetector | Ecosystem | **零引用** | CP 全量 grep 无命中（v1 病灶已根除）✓ |

### 三路径特别核对（SideDetector）
1. **noteServerLoaded→reconfirm 路径**：字节码仅 Env（getstatic/putstatic+getfield label）+ String concat（invokedynamic StringConcatFactory=java.base）+ NexusLogger.result + 自身字段——零 ModArtifact/Ecosystem/TranslationEngine 解析期引用 ✓
2. **类初始化器 static{}**：完整 dump——anewarray String×4 + ldc 字符串 + `Env.UNKNOWN` getstatic + "not probed yet"，零非白名单引用 ✓
3. **字段初始化器**：全部聚合于 static{}（上条已含），零非白名单引用 ✓

→ **三路径零解析期 foreign 触达：v2 白名单三类内部闭包 PASS。**

### 运行期旁证（只读，当前混沌轮 v2 dist，14:53 起）
- nexus-loader.log `premain failed` 计数 = **0**（对比 R01/R02 全灭同位同文）；NEXUS-MOD 探测行正常流动（14:55 carpet / 14:58 supplementaries·waystones）；
- `SIDE-DETECTION-CONFIRMED: env=server-dedicated (launch-arg: server.jar nogui)` 14:59:37——SideDetector 装载+初始化+reconfirm 全通（宿主为 server.jar bundler = parent=Platform 链，走的正是 bootstrap 副本通道）。

## 3. 注入调用面清点（白名单完备性的另一半）

宿主织入代码实际调用的 nexus.* 面（handler 体 javap 逐一核实）：
| 注入源 | 注入调用 | 白名单覆盖 |
|---|---|---|
| presence mixins（Client/DedicatedServerPresence） | SideDetector.noteClientLoaded/noteServerLoaded | ✓ |
| versioned server mixins（MixinDedicatedServer_V*×5） | NexusHooks.onDedicatedServerCtor + SideDetector.noteServerLoaded | ✓ |
| SentinelMixin（目标=nexus.core.Sentinel，kernel 域） | NexusLogger.info（Sentinel.INJECTED_MARKER 编译期内联，CP 无 Sentinel 执行引用） | ✓（且非 bootstrap 面） |
| **title mixins（MixinTitleScreen + titlescreen/V*×5，目标=宿主 TitleScreen，bundler 客户端 parent=Platform 链）** | **nexus/gui/TitleScreenHook.onInit** | **✗ 缺口** |

## 4. 方案对比归档（v1 vs v2，v2 为准）

| 维度 | v1：白名单 += Ecosystem（round7_plan R7-1 原案） | v2：白名单剔除 ModArtifact（主代理采纳，commit e6901639） |
|---|---|---|
| 修复量 | 1 行正则 | 正则缩窄 + 注入面仅 NexusHooks/SideDetector/NexusLogger |
| bootstrap 类图 | 膨胀：ModArtifact+Ecosystem 两类双副本驻留 | 最小化：注入路径类图 = 三类 + properties（6 条目） |
| 传递闭包风险 | 开放：ModArtifact 每新增字段引用新类（v1 已实证 Ecosystem；未来任意漂移重演同类 NCDFE） | 封闭：三类 JDK-only 闭包（本勘验逐引用证实）；SideDetector 内 foreign 引用靠"同名恒等验证 + 惰性解析 + try-catch 兜底"三重前提（已实证），R7-1 闭包门禁应将此前提固化为断言 |
| 双副本语义 | 隐患：bootstrap ModArtifact 与 kernel ModArtifact 跨加载器 instanceof 恒假（对象经注入路径回传即 CCE/Linkage 面） | 消除：数据类仅存 kernel/app 域 |
| 结论 | 备选 | **为准**（混沌 v2 dist 实证运行中，premain 0 失败） |

## 5. REQUESTS

1. **CRITICAL（当日修，主代理定夺）——TitleScreenHook 注入面缺口（v2 残留，v1 同有，非 v2 回归）**：
   title mixins（nexus-title-obf/mojmap.mixins.json）handler 体注入 `nexus/gui/TitleScreenHook.onInit`（javap 实证：`invokestatic TitleScreenHook.onInit:(Ljava/lang/Object;)V`，无 try-catch 包裹）到宿主 TitleScreen——真实 bundler 客户端（parent=Platform，App 类路径不可见，NexusAgent v2 注释自证此前提）解析 TitleScreenHook → NCDFE → TitleScreen.init 崩溃。与 R5-1 前的 SideDetector 缺失同类。**混沌不可见**（桩客户端走 kernel 链解析成功——R01 F3-GUI 4/4 PASS 即此路径），不阻塞当前 73 槽服务端矩阵与混沌重启决策。修法建议：**不要**直接把 TitleScreenHook 加白名单（其 onInit 引用 ASM ClassWriter/TitleScreenMappings/VersionDetector——bootstrap 副本将执行期 NCDFE 被外层 catch 吞成 F3-GUI 静默死）；正解为仿 NexusHooks 做 JDK-only trampoline（白名单类 + 静态字段，kernel 轮询/反射调 kernel 域实现），或 handler 体加 try-catch Throwable 守卫。
2. （低）`nexus/hooks/.+\.class` 为开区间模式——未来向 nexus/hooks/ 增类即自动进 bootstrap 白名单而无 JDK-only 断言；建议 R7-1 闭包门禁对提取条目断言"CP 非 JDK 引用 ∈ 白名单集合"（与 SideDetector 惰性前提断言一并固化）。
3. （信息）运行期旁证已入档（§2）；当前轮 waystones-neoforge 出现 VerifyError "Bad type on operand stack（'za' not assignable to ICommonPacketListener）"——mod 侧 NSME 桥接面问题，非白名单问题，建议移交 NSME 归属代理跟踪。

## 6. 编译验证

无源码改动（本任务=纯勘验）。勘验结论三重支撑：(a) javac -cp dist 重编三类 + Env/Side → CP 外部引用集与 dist 逐一 diff **SYNC-OK**（dist=当前 v2 源码，勘验对象即发行面）；(b) javap 矩阵全 PASS；(c) 混沌运行期 0 premain 失败 + SIDE-DETECTION-CONFIRMED。
