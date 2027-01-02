# DOCUMENTATION — NexusLoader v9.7

> **口径**：本文档全部内容来自当前仓库实测（目录清单、源码、脚本逐行核对）。
> 历史脉络见 `CHANGELOG.md`；空壳根因/行为化/历史加载器/版本检测分析见
> `ANALYSIS_REPORT.md`。终态指标（数值）在"终态指标"节以回填槽位交付，
> 由主代理管线回填真实值后经 `tools/verify_docs.py` 复算比对。

## 1. 项目概览

全生态跨版本 Minecraft Mod/Plugin 加载器：Forge / NeoForge / Fabric / Quilt /
Paper-Spigot / drop-in 混沌加载，F1-F12 十二大功能面（F1 跨版本自动补全、
F2 冲突询问与持久化、F3 内置 UI 菜单与 GUI、F4 Mixin 冲突不崩溃、F5 多依赖
共存、F6 drop-in 沙箱化、F7 双端通用加载、F8 客户端-服务端网络栈、F9 HMCL
兼容安装器、F10 协议伪装与资源补全、F11 Java 跨版本字节码转译、F12 OpenGL
渲染器转移）。

制品（`dist/`）：`dist/nexus-loader.jar`（agent + 内核）、
`dist/nexus-verifier.jar`（轮次验收 mod）、`dist/nexus-installer.jar`（F9）、
`dist/nexus-loader-fat.jar`（自包含 fat jar，自测用）、
`dist/nexus-loader-universal.jar`（安装器用自包含 jar，剔除 `net/minecraft` 桩类，
避免启动器 classpath 首位遮蔽真实宿主类）。

## 2. 架构（src/nexus 各子包，实测目录）

| 子包 | 职责（代表类） |
|---|---|
| `nexus.agent` | premain 入口（`NexusAgent`），Instrumentation 桥 |
| `nexus.api` | mod API 面：`NexusContext` / `NexusMod` / `NexusEventBus` / `NexusProbeExitException` |
| `nexus.bukkit` | Bukkit 内核：`BukkitKernel` / `PluginYaml` / `NexusScheduler`（Folia 三铁律）/ `HostCommandBridge` / `EntrypointDiagnostics` |
| `nexus.compat` | F11 共享头部工具：`ClassFileVersion`（转译器 canonical 实现在 `nexus.load`，R1-12 接线 `NexusClassLoader`） |
| `nexus.conflict` | F2 冲突询问与持久化：`ConflictResolver`（config/nexus-conflicts.json、mixin 禁用决策） |
| `nexus.core` | 内核编排（`NexusKernel`）/ 生态枚举（`Ecosystem`，含 7 历史加载器）/ 版本检测（`VersionDetector` 8 级回退）/ `NexusLogger` / `ModArtifact` / `Sentinel` / `CompatVerdict` |
| `nexus.forge` | Forge 内核：`ForgeKernel`（@Mod 构造注入 + 注册管线 + 批次级生命周期阶段派发——v9.7 Round 6 `fireRegisterCommandsStage` 舱存活期幂等派发 RegisterCommandsEvent / `awaitLifecycle` 主动驱动，SA-6.7；v9.7 Round 7 `registerStaticSubscriber` 逐处理器总线路由——显式 `bus=MOD` 整类 MOD，否则按 `@SubscribeEvent` 事件参数类型是否实现两代 `IModBusEvent` 拆到 MOD / GAME 两总线（`route=per-handler`，SA-7.3））/ `ForgeEventBus` |
| `nexus.gui` | F3 图形界面（9 类，纯 AWT 无头渲染）：`GuiRenderer` / `AwtGuiRenderer` / `Widget` / `Button` / `CheckboxWidget` / `TabBar` / `ScrollList` / `Screen` / `GuiNexusConfig`（四标签页：Mod List / Resource Porting / Diagnostics / Mixin Conflicts） |
| `nexus.hooks` | 宿主织入钩子（`NexusHooks`，DedicatedServer 织入点） |
| `nexus.load` | 隔离舱类加载核心：`NexusClassLoader`（child-first + ExitGuard→Mixin→翻译管线 + F6 drop-in 沙箱守卫）/ `EntrypointInvoker`（Quilt ModContainer 垫片；客户端 forge-like 生命周期 `invokeForgeClientLifecycle` 先于 `loadModClient` 调 `predefineIntoClientLifecycle` 做 NSME 种子预注入，SA-7.6）/ `ExitGuardTransformer` / `LoaderAwareClassWriter`（纯字节级帧计算）/ `FabricModRegistry`（ModContainer 注入）/ `SideDetector` / `ClientHarness` / `FinalSuperclassBreaker` / `CastShim` / `JavaVersionTranspiler`（F11 canonical，R1-12）/ `JarJarExtractor`（R1-8）/ `DropInSandbox`（R1-9）/ `EcosystemDetector`（R1-11） |
| `nexus.mixin` | Mixin 引导与 F4 冲突防护：`MixinSupport` / `MixinConflictGuard`（混入矩阵）/ `SentinelMixin` / `NexusMixinService` / `NexusServiceBootstrap` / client/server 侧别探针 |
| `nexus.net` | F8 网络栈：`NexusChannels`（真实 TCP）/ `ProtocolGateway`（跨版本网关 + Login 翻译）/ `RegistrySyncEngine` / `HandshakeCodec` / `HeadlessClient` / `StatusResponseRewriter`；F10：`ProtocolSpoofingHandler` / `AssetAutoCompleter`；`MiniJson` |
| `nexus.render.opengl` | F12 OpenGL 渲染器转移：`OpenGLRendererBridge`（LWJGL2 影子垫片 + GLFW 反射桥/无头后端） |
| `nexus.report` | `JsonReport`（nexus-report.json 载体） |
| `nexus.runtime` | 行为探针运行时：`BehaviorProbe`（record/tail/recordedCount/typedDefault——行为化 API 面的留痕记账，parent-first 单探针） |
| `nexus.scan` | 元数据识别：`ModScanner`（readFabric/readForge/readBukkit/readHistoricalLoaders + cursed/legacy 细分）/ `MiniToml` / `MiniYaml` / `JarIntrospector` / `DropInDetector` |
| `nexus.selftest` | 自测体系（见 §5）：`SelfTest` / `SelfTestRunner` / `EngineSelfTest` / `V4SelfTest` / `V8SelfTest` / `V9SelfTest` |
| `nexus.translate` | 跨版本翻译引擎：`TranslationEngine`（调用点拦截 + 适配器生成；管线 [A] 调用点改写 / [B] 命名空间重映射 / [C] `InterfaceKindFilter` 接口形态守卫（Round 5 SA-5.6）/ [D] `ValueConversionBridge` 接口→record 值转换桥（Round 6 SA-6.1，运行期生成 `nexus.bridge.ArmorMaterialBridge`）；[A] 内 `visitFieldInsn` 字段 desc 改写面咨询 `hostFieldDescOverride`（Round 6 SA-6.5）；[B] 类名链在 mojmap 表 miss 后接 Spigot 类名表 `data/mappings/spigot_class_names.properties`（52 条，mojmap 命中优先，Round 7 SA-7.7）；[D] 内 Holder 包装桥 `toHolder` + 调用描述符同步改写（Round 7 SA-7.9））/ `ForgeSrgRemapper`（SRG 三段链）/ `ProguardMappings` / `TinyRemapperIntegration`（intermediary→official）/ `ContentInjector`（F1 donor 内容库）/ `LegacyApiBridge` + `LegacySurface`（旧版语义面）/ `HostBridge`；`nsme` 子包 `NsmeBridgeConsumption`（种子门控 / 影子预注入 / 客户端生命周期入口 `predefineIntoClientLifecycle`，SA-7.6）/ `NsmeTopPatternResolver`（Top-5 解析梯 + 字段 desc 咨询面） |
| `nexus.ui` | F3 菜单命令面：`NexusMenu`（`/nexus` 命令注册进宿主 Brigadier + 控制台交互 + gui 无头渲染入口） |
| `nexus.weaver` | 宿主织入（`HostWeaver`） |

**生成域**（StubGenerator 产物 + 手写桥，目录实测）：`src/net/minecraft`（桥接面、
advancements/critereon 等）、`src/net/minecraftforge`、`src/net/neoforged`、
`src/org/bukkit`、`src/org/quiltmc`、`src/com/mojang`（blaze3d/math/bridge/logging）、
`src/com/destroystokyo`（Paper 面）、`src/me/ichun`、`src/cpw/mods`
（modlauncher/jarhandling）。行为化契约与状态见 `ANALYSIS_REPORT.md` §1/§2。

**MC 类型分离架构**（v5 引入）：内核 API 面中描述符含 MC 类型的类下沉
`dist/lib/nexus-api.jar`（bay 本地重映射装载），由 `scripts/split-kernel-api.py`
在构建期拆分——调用点与声明两侧类型同一命名空间，VerifyError 家族根治。

**Mixin 配置分片与运行时重映射（v9.6，Round 1 已集成，commit 83d3bf18）**：
`resources/nexus.mixins.json` 已瘦身为 core 分片（Sentinel only），
`resources/nexus-title-obf.mixins.json` / `resources/nexus-title-mojmap.mixins.json` /
`resources/nexus-server-obf.mixins.json` 按宿主检测动态注册（obf 宿主不加载
mojmap 分片）+ `resources/nexus-presence.mixins.json`（可见性门控）：
（1）**配置分片动态注册**——根治单配置在 obf 宿主的 PREPARE 毒化
（`MixinApplyError FAILED during PREPARE` / target not found，连坐
Sentinel 致 `Sentinel marker MISSING`）；（2）**`src/nexus/translate/NexusIRemapper.java`
运行时重映射**——实现 Mixin IRemapper 扩展点，配套
`resources/nexus/obf/runtime_mappings.tiny` 与
`-Dmixin.env.refMapRemappingFile`，refmap 按宿主命名空间运行时重映射；
（3）**验证强化**——GUI 以 `[NEXUS-GUI-PROOF]` 特征日志 + xvfb 截图双证
（`scripts/dual_end_test_runner.sh`，截图面 `tools/ScreenCapture.java`），
`VerifyError|APPLICATION_ERROR` 即 FAILED，摘要含 `NEGATIVE-GATE` 行。

**目标重映射调用链（v9.7 补注，javap 实测 `lib/sponge-mixin.jar` = fabric fork
`0.17.5+mixin.0.8.7`；设计文档 `docs/real_client_gui_proof.md` §4）**：
`-Dmixin.env.remapRefMap=true` 即 `MixinEnvironment$Option.REFMAP_REMAP`；`MixinConfig`
初始化以插件 `getRefMapperConfig()`/`mixin.refmap.json` 载入 refmap JSON
（`ReferenceMapper.read`），非默认 mapper 且开关为真时以
`RemappingReferenceMapper.of(env, refMapper)` 包装并绑定 `env.getRemappers()`
（`RemapperChain`）；mixin PREPARE 期 `MixinInfo.readDeclaredTargets` →
`DeclaredTarget.of(String)` → `MixinInfo.remapClassName` → `MixinConfig.remapClassName`
→ `MemberInfo.remapUsing(RemapperChain)` → `NexusIRemapper.map/mapMethodName/
mapFieldName/mapDesc`（`TitleScreen → fof`、`init()V → aT_()V`）。挂载点
`src/nexus/mixin/MixinSupport.java`：`MixinBootstrap.init()` 后、任何 `addConfig` 前，
仅混淆宿主 `NexusIRemapper.activate(host.version)`；数据源
`resources/nexus/obf/runtime_mappings.tiny`（Round 1 SA-1.1 由 203 条摘要扩为 Mojang 官方
1.21.1 client ProGuard 映射全量 119,771 条，`tools/gen_runtime_mappings.py` 幂等生成；
`# version` 行消歧五宿主 TitleScreen obf 名 doy/eeb/fdg/fof/fhk）或
`-Dmixin.env.refMapRemappingFile` 外部表。如实注记（Round 1 入档时点）：无 refmap JSON 时
Mixin 回落默认 mapper、该链不参与目标名解析；title-obf 分片五个版本化 mixin 为硬 obf
目标（`@Mixin(targets = "fof", remap = false)`，`src/nexus/mixin/client/titlescreen/`），
IRemapper 自检 + `openAliasResource` 别名兜底（`TitleScreen.class → fof.class`）为兜底层。
**v9.7 Round 2 补注**：refmap 通道已接入——`resources/nexus-title-mojmap.refmap.json`
（`{"mappings": {}}` 非默认 mapper）+ `nexus-title-mojmap.mixins.json` 增 `"refmap"` 键，
`src/nexus/mixin/MixinSupport.java` title 分片三态决策（IRemapper 就绪 → 仅注册 mojmap
分片，单注入不变量），`src/nexus/mixin/TitleScreenConfigPlugin.java` 门控在重映射路径
激活时放行 mojmap `MixinTitleScreen`（`remapPathActive()`）；真实客户端日志实证
`Remapping refMap nexus-title-mojmap.refmap.json using remapper chain` → `Mixin applied to fof`
（`docs/real_client_gui_proof.md` §4 更新 / §8.4）。
**v9.7 Round 2 终态补注（PASS 跑的三重根修）**：（a）`NexusIRemapper.activate` 改为对
PREINIT / INIT / DEFAULT **三相位** `MixinEnvironment.getRemappers()` 全部挂载（RemapperChain 为
环境实例级，原只挂 PREINIT 时 DEFAULT 链空、注入成员名不重映射）；（b）**版本化 refmap
JSON ×5** `resources/nexus-title-mojmap-{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}.refmap.json`
（`init()V` → `b()V`/`b()V`/`aN_()V`/`aT_()V`/`aO_()V`），由 `TitleScreenConfigPlugin.
getRefMapperConfig()` 按宿主版本返回，`nexus-title-mojmap.mixins.json` 不再写死 `refmap` 键；
（c）`injectors.defaultRequire=1`（注入点丢失由静默跳过变为显式报错）。日志实证
`versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` →
`Remapping refMap nexus-title-mojmap-1.21.1.refmap.json using remapper chain` → `[NEXUS-GUI-PROOF]`
（`docs/real_client_gui_proof.md` §4 / §8.6）。
**v9.7 Round 3/4 补注（多版本实证）**：版本化 refmap ×5 中 **1.20.4（`fdg` / `aN_()V`）与 1.21.1
（`fof` / `aT_()V`）已在真实客户端上实证 PASS**（1.20.4 截图 528,701 B 经 VLM 实判、版本串
"Minecraft 1.20.4"；结构化判定按主代理口径，证据分级见 `docs/real_client_gui_proof.md` §8.7；
1.16.5 / 1.18.2 / 24w06a 仍未实证）；`scripts/real_client_gui_test.sh` 的织入断言改为按版本解析
`EXPECTED_OBF`（`resources/nexus/obf/titlescreen.properties` 的 `<ver>.target`，缺省 fof），消除
1.20.4 上"fdg 注入成功却 FAIL"的假阴性；真实客户端断言链 6 项字面量已纳入
`scripts/gate_literals.py` 契约（37 → 43，Round 3 SA-3.14）。

**bundler 宿主捕获架构（v9.6 Round 5 已集成，commit 3204734d；bootstrap 白名单
v2 为 Round 6 集成，commit e6901639）**：Mojang 服务端 bundler jar 的真实 server 类藏于内层
jar `META-INF/versions/<ver>/server-<ver>.jar`，类加载器链 `getResource` 恒 null——曾是 `hostResourceVisible` 门控恒
skip（混沌二度 FATAL `FAIL F7` 与 `NEXUS-ROUND-SUMMARY total=0` 共同根因）。闭环四件套：（1）**内层 jar 查找**——
`NexusMixinService.lookupResourceAnywhere`（加载器链 → classpath jar 直读 → 内层条目，提取+句柄缓存），
`hostResourceVisible` 接入后 obf 门控恒 skip → `target=apn -> APPLY`；（2）**bootstrap hooks 通道（白名单
v2）**——bundler ServerMain 跑在 parent=Platform 的 URLClassLoader，注入代码解析不到 AppClassLoader 的 nexus
类：`NexusAgent.appendBootstrapHooks` 按 **JDK-only 闭包白名单 v2**（NexusHooks/SideDetector/NexusLogger +
dedicatedserver.properties）提取最小 hooks jar 追加 bootstrap search（整包 agent 会 NCDFE）。v1 白名单曾含
ModArtifact——其 Builder 字段初始化引用 `nexus/core/Ecosystem`，bootstrap 副本解析不可达 → parent-first
命中 bootstrap 副本 NCDFE → premain 兜底吞异常 → kernel 扫描链整链未执行（混沌 R01/R02 73 槽
HARNESS-WIPEOUT 全灭，R6-13 归因）；Round 6 集成裁定**剔除 ModArtifact**（改由内核加载器自副本解析，
SideDetector 引用仅 filterForEnv 懒路径永不触发）——v1（加 Ecosystem）vs v2（剔除）方案对比与 v2 闭包
完备性勘验由 v9.6 Round 7 的 SA-7.13（R7-13）专门归档，本段不重复；防再犯白名单闭包门禁（v9.6 Round 7 R7-1 在途）固化后
接入 `scripts/code_review.sh` 附加门禁；（3）
**setVerifierLoader 门控**（仅 isVerifier 可设，R5-14 修正）；（4）**presence 语义门**（obf 宿主 server-obf 分片等价捕获）。
诊断面 `HostBridge.captureDiagnostics()` 六层自检（L1 hooks 加载器/L2 静态捕获/L3 分片/L4 DS target/L5 侧别/L6 apn 可见性，/nexus diag）。实测 1.21.1 bundler 服务端捕获 + `Done`，acceptance 12/12（Round 6 集成复验仍 12/12）。

**白名单 v1 vs v2 对比归档（SA-7.13/R7-13，javap 静态勘验，v2 为准）**：
（a）**v1（加 Ecosystem）**——1 行正则即修 NCDFE，但 bootstrap 类图膨胀为
ModArtifact+Ecosystem 双副本驻留，传递闭包开放（ModArtifact 后续任何新增字段引用
重演同类事故），且双副本跨加载器 instanceof 恒假（对象回传注入路径即 CCE 面）；
（b）**v2（剔除 ModArtifact）**——注入路径类图最小化（NexusHooks+SideDetector+
NexusLogger+properties=6 条目），数据类仅存 kernel 域，闭包封闭。三类非 JDK 引用
勘验矩阵全 PASS：NexusHooks/NexusLogger/Env/Side 仅自引用+JDK；SideDetector 的
ModArtifact（filterForEnv `artifact.file`）同名恒等验证期零装载、TranslationEngine/
HostBridge 全部 4 调用点实证落在 try→catch(Throwable) 区间（NCDFE 必兜）；clinit
零 foreign。运行期旁证：v2 dist 混沌轮 `premain failed`=0 且
SIDE-DETECTION-CONFIRMED 正常输出。**残留缺口（R7-13 CRITICAL）**：title mixins
注入的 `nexus/gui/TitleScreenHook.onInit` 不在白名单——真实 bundler 客户端
TitleScreen 解析 NCDFE（混沌桩客户端不可见，v1 同有，非 v2 回归），修法=JDK-only
trampoline（勿直接加白名单——其 ASM/TitleScreenMappings 引用会静默降级）。
详细矩阵：progress/archive_v96/round_7_agent_13.md（v9.6 轮次进度档已归档至 `archive_v96/`；v9.7 Round 7 的同名编号 SA-7.13 为文档同步代理，见 `CHANGELOG.md` v9.7「Round 6 完成」段）。

**TitleScreen bootstrap trampoline（v9.6 Round 7 已集成，commit cbb80828；上节残留缺口落地）**：
title mixin init 尾部改调 `NexusHooks.onTitleScreenInit`（白名单 v2 闭包内、JDK-only——
纯反射 children 计数 + `[NEXUS-GUI-PROOF]` 特征日志），再 best-effort 反射委托
`TitleScreenHook.onInit`（不可见时降级日志不崩溃）——真实 bundler 客户端 NCDFE 根除
且白名单零扩大（`src/nexus/hooks/NexusHooks.java` §R7-13）。

**GL 垫片架构（F12，v9.6 Round 1 已集成）**：跨版本渲染系 mod 断点分两层——
（1）GL 固定管线面：`nexus.render.opengl` 的 `GL11Bridge`/`GL13Bridge`/
`GL20Bridge` + `GLDispatch` 以 MethodHandle 转发宿主 GL11C/GL13C/GL20C
（GLxx 兜底），宿主无 LWJGL（dedicated/headless）时每方法一次 F12-GL-DEGRADE
降级日志后安全吞掉（行为级，绝不崩溃），Display List 族由 `GLListBridge`
承载（R2-14 扩面）；（2）窗口/输入面：LWJGL3 删除的 `Display`/`DisplayMode`/
`PixelFormat`/`ContextAttribs`/`Keyboard`/`Mouse` 以影子垫片承载（`src/org/lwjgl/`，
与 org.bukkit 内核面同构装载、舱内父链解析），内核侧 `DisplayBridge` 仅当宿主有
`org.lwjgl.glfw.GLFW` 才反射转发，否则窗口语义桩化 + 每操作一次
F12-GLFW-DEGRADE。常量面 `GLConstants` 直接转发 + `verifyAgainstHost` 装配核对。
（3）**GL 输入桥（Round 3 已集成，commit 647dd9e8）**：`src/org/lwjgl/input/`
   下 `Keyboard`/`Mouse` 垫片行为级强化（isKeyDown / 事件轮询面 / 键码表），
   `nexus.render.input.InputBridge`（`src/nexus/render/input/InputBridge.java`，
   GLFW 反射 + MethodHandle 转发引擎，零 LWJGL 硬依赖，复用 GLDispatch 的
   降级日志语义；getY 按窗口高翻转）已入树——宿主有 GLFW 时键鼠事件真实
   转发，无宿主恒 false + 一次性降级不崩溃。

## 3. 构建

```bash
JDK=/home/z/my-project/tools/jdk21 bash scripts/build.sh
```

JDK 探测序（`scripts/build.sh` 头部）：`$JDK` 环境变量 → 仓库 `tools/` 下的
jdk21 约定 → `/home/z/my-project/tools/jdk21` → 历史路径 → PATH 上的 javac；
无 javac 则 FATAL 退出。

`scripts/build.sh` 各阶段（实测阶段名；v9.1 起 `[0/8]` 为审查门禁前置——
`bash scripts/code_review.sh`，8/8 PASS 方可继续，见 §6）：

| 阶段 | 内容 |
|---|---|
| `[0/8]` | 审查门禁前置（v9.1）：`bash scripts/code_review.sh` |
| `[1/6]` | 下载真实依赖（ASM 9.11.1、gson 2.11.0、sponge-mixin/fabric-loader 最新稳定版 + 版本 sidecar、tiny-remapper、mapping-io、log4j-api、slf4j-api、brigadier；已缓存跳过） |
| `[2/6]` | 编译全部内核源码（javac，sources.txt 全量） |
| `[3/6]` | 编译 1.16.5 mojmap 存根（`legacy-stubs/`）+ nexus-verifier mod（stubs 优先 classpath） |
| `[3.5/6]` | 编译 v4 场景 fixtures（dropin / sharedlib-v1+v2 / mixina+mixinb / autocontent / sideclient → `dist/fixtures/`） |
| `[4/6]` | 打包资源 + `scripts/split-kernel-api.py` 拆分 → `dist/lib/nexus-api.jar` |
| `[5/6]` | 打 manifest（Premain-Class `nexus.agent.NexusAgent`、Main-Class `nexus.selftest.SelfTest`、 brigadier 并入单副本）与 agent jar |
| `[6/6]` | 产物清单（dist/lib 依赖面就位） |
| `[7/7]` | F9 `dist/nexus-installer.jar`（install_profile.json + 内嵌依赖清单（真实 SHA1）+ universal jar 内嵌 + `dist/maven` 布局导出 + fabric-loader 历史假版本目录剔除） |
| `[6.5/7]` | Fat Jar（自测）+ Universal Jar（安装器，`--universal` 剔除 MC 桩） |
| `[8/8]` | （历史编号）Fat Jar 构建 |

阶段编号沿用脚本历史原文（`[1/6]`..`[6/6]` + `[7/7]` + `[8/8]`）。

## 4. 命令行

### 4.1 nexus 菜单命令（`src/nexus/ui/NexusMenu.java` 实测；`/nexus` 注册进宿主真实 Brigadier，控制台 / RCON / 管道统一入口 `handleCommand`）

| 命令 | 作用 |
|---|---|
| `mods` | 组件清单 + 判定状态（读 nexus-report.json 的 artifacts） |
| `toggle <modId>` | 启用/禁用组件（持久化 config/nexus-mods.json，下次启动生效） |
| `override <jar> <eco> <mc>` | 手动标记版本/加载器（写 `<jar>.nexus-override`，下次启动生效） |
| `diag` | 诊断（侧别 / 通道 / 注册表指纹 / 冲突矩阵 / 自动补全面） |
| `gui` | **v9 新增**：F3 四标签页无头渲染，PNG 落盘 `dist` 下的 `gui/` 子目录（命令首次运行时创建），打印每张路径与字节数 |
| `mixin list [modId]` | 混入矩阵（多租户目标 + 优先级 + 禁用态） |
| `mixin disable <modId> <config>` / `mixin enable <modId> <config>` | 禁用/重新启用冲突 mixin（持久化，F4 手动接管） |
| `channels` | 通道快照 |
| `conflicts` | 冲突待决/持久化决策计数 |
| `help` | 命令清单 |
| `menu` | 交互循环（`-Dnexus.menu=true` 时启动即进入；`exit`/`quit` 退出） |

命令可带 `nexus ` 前缀（如 `nexus diag`）；未知命令回 usage。

### 4.2 系统属性（实测清单）

| 属性 | 作用 |
|---|---|
| `nexus.home` | 主目录（默认按 CWD 解析） |
| `nexus.menu` | `true` 时启动即进入交互菜单 |
| `nexus.side` | 侧别覆盖（client/server，F7 / ClientHarness） |
| `nexus.baseGameVersion` | 版本检测 L1 显式声明（`VersionDetector`） |
| `nexus.conflict.auto` | 冲突自动决策开关（F2） |
| `nexus.content.donor` | F1 donor 内容库定位 |
| `nexus.gateway.spoof` / `nexus.gateway.clientVersion` | F10 协议伪装（status JSON 名称/协议号改写） |
| `nexus.gateway.clientProto` / `nexus.gateway.serverProto` / `nexus.gateway.port` / `nexus.server.port` | 跨版本网关参数（成对设置时启动网关） |
| `nexus.assets.serve` / `nexus.assets.bind` / `nexus.assets.port` | F10 资源补全 HTTP 下发 |

## 5. 自测体系

### 5.1 主自测：`java -jar dist/nexus-loader.jar --selftest`

Main-Class `nexus.selftest.SelfTest`（瘦 main）反射调入 kernel 隔离空间的
`src/nexus/selftest/SelfTestRunner.java`，全部真实执行：

1. **基线**：Mixin 子系统引导 + Sentinel 端到端 `@Inject` 织入证据；事件总线
   收发；mods 目录扫描抽查（存在时）。
2. **V4-01..09**（`src/nexus/selftest/V4SelfTest.java`）：codec（HandshakeCodec/
   RegistrySync 往返）/ channels（真实 TCP loopback）/ gateway（回环 765→753）/
   conflicts（决策持久化 + 重启模拟）/ mixin-guard（safeTransform 坏字节码不崩）/
   coexistence（同名类库 v1+v2 双舱共存，fixtures 未构建则 SKIP）/ dropin
   （V4-07：替换类不舱内 define——v9 根因修复后 PASS）/ side（侧别探针）/
   content（F1 donor 内容库扫描，真实发生）。
3. **V9-01..05**（`src/nexus/selftest/V9SelfTest.java`）：version
   （VersionDetector 强制属性 + 非强制非 "unknown" + diagnostics 非空）/
   probe（BehaviorProbe record→tail 可见、recordedCount 递增、typedDefault
   int=0 / String=null（ABSENT）/ List 非空 size==0）/ gui（GuiNexusConfig
   四标签页无头渲染 4 张 PNG，>1KB 且非单色 >8 色）/ historical（临时 jar：
   litemod.json → LITELOADER；fabric.mod.json depends 含 legacy-fabric →
   LEGACY_FABRIC）/ dropin（V4-07 根因回归守卫：手工合成最小 class 的
   net.minecraft.* 替换类不得经第二定义路径泄漏，附加类对照组必须舱内 define）。

期望终态：`SELFTEST final: ALL PASS`。

### 5.2 独立验收主类

```bash
# F11 真实往返（未来版本 class 落地装载；对照组先证 UnsupportedClassVersionError）
java -cp dist/nexus-loader.jar nexus.selftest.V8SelfTest f11 <workDir>

# F12 OpenGL 桥无头端到端验收（窗口/输入生命周期 + 固定管线 GL 矩阵 + 舱内影子解析）
java -cp dist/nexus-loader.jar nexus.render.opengl.OpenGLRendererBridge
# 证据行：[F12-GL-MATRIX] survived=<bool> constOk=<bool> 与
# [F12-GL-MATRIX] forwarded=<n> degraded=<n>（稳定格式；无宿主环境 degraded≥矩阵
# 覆盖面 / forwarded=0，有宿主 forwarded 随帧增长。acceptance_v8.sh F12 段已
# 真实运行本自检并对证据行断言（R3-1 落地：java/类缺失判 FAILED 不 SKIP；
# 字面量走 gate_literals 契约 LIT_F12_GL_MATRIX））

# 引擎端到端预验证（官方映射 + 真实服务端 jar 类路径，不启动完整服务端）
java -cp dist/nexus-loader.jar nexus.selftest.EngineSelfTest <mappings> <verifierJar> [base]
```

### 5.3 历史混沌测试（真实宿主重型测试；由主代理在测试资产重拉后执行）

`scripts/master_test_runner_v4.sh`（16×64 + fixture）/ `scripts/master_test_runner_v8.sh`
（+ 重型远古模组维度与 acceptance_v8）/ `scripts/test_installer.sh`（F9 安装断言；v9.6 Round 1 集成实测 12/12）。
产物：`results_v4_16rounds/`、`results_v8_0/`（16 轮日志/报告/清单/RCON/网络三通道）。

**整合包模组级验证入口（v9.6 Round 2，R2-13）**：`scripts/modpack_test_runner.sh`
`--verify-cmd "<template>"` —— 每槽位替换 `{JAR}`/`{MODDIR}`/`{HOST}`/`{IDX}`（另
`{SLOT}`/`{JAVA}`/`{NEXUS_HOME}`/`{LOADER}`/`{LOADER_CP}`）后 shell 执行，rc=0 即
FUNCTIONAL；缺省 template 为最小单模组探测（ClientHarness + `dist/nexus-loader.jar`
与 dist/lib 显式 classpath）。配套 `--limit N`/`--wave W`（基于全量清单原编号，
可对账）、`--slot-timeout S`（timeout -k 整体收尸）；失败归纳逐槽位输出首命中字面量
行 + 跨槽位 top-N（负面标记 source `scripts/gate_literals.sh` 共享契约，
R3-4 落地；`-j N` 真并发同轮落地）；真跑产物
slots/SLOT-XXXX.{cmd,out,rc,wd/} 目录隔离。R1-14 调度 REQUEST 由此落地（真跑验证）。

### 5.4 双端强化测试验收标准（红线 3）

双端联合测试（`scripts/dual_end_test_runner.sh` 五宿主真实服务端 + clientHost
真实客户端 GUI 会话；`scripts/dual_end_judge.py` 判定，rc 0=HOST_OK /
10=负面门禁 / 1=证据缺失）以四条硬断言为准，任一不过该宿主即非 HOST_OK
（负面断言零容忍；全部字面量走 `scripts/gate_literals.sh` 共享契约，35 项）：

| # | 断言 | 判定标准 | Round 3 集成实测（2027-01-01，commit 647dd9e8） |
|---|---|---|---|
| 1 | 特征日志 | clientHost GUI 会话日志须含 `[NEXUS-GUI-PROOF]`（TitleScreen 注入证据）与 `Mixin applied to net.minecraft.client.gui.screens.TitleScreen`，且 Mixin `Env=CLIENT` | PASS——`results/dual_end/work/1.21.1/gui/gui.out` 三线全命中（button injected, Children count: 1） |
| 2 | 真实截图 | xvfb 真实截图（scrot→xwd→Java AWT Robot 兜底链，首个成功即止），文件 >10240B（10KB）判 GUI_SHOT=OK，显示层不可用判 SKIP | GUI_SHOT=OK 54079B——`results/dual_end/work/1.21.1/gui/screen-capture.png`（java-robot 链路） |
| 3 | 负面门禁（NEGATIVE-GATE） | `VerifyError\|APPLICATION_ERROR` 命中或 crash-reports 非空即整宿主 FAILED（不以进程退出码掩盖崩溃） | OK——五宿主 `negativeGateTripped=false`（`results/dual_end/summary.json` negativeGateHosts=[]） |
| 4 | BASE-VERSION | `BASE-VERSION: <ver>` 检测值 == 宿主期望值（VersionDetector 检测链） | 5/5 PASS——1.16.5/1.18.2/1.20.4/1.21.1/24w06a 逐宿主 ok=true |

Round 3 集成期实测终态：五宿主 `hostVerdict` 全 **HOST_OK**（`DUAL-END RUN
COMPLETE: ALL HOSTS OK`，产物 `results/dual_end/summary.json`）。GUI 段按
`plan.json` 只在 clientHost=1.21.1（mojmap 客户端）执行，其余四 obf 宿主无头
跑并如实记 `guiProofOk=false`（GUI 证据面单一宿主承载，非缺陷）。master 侧
混沌主线另有同语义 `NEGATIVE-GATE` 摘要行（`scripts/master_test_runner_v8.sh`，
与 dual_end 同一契约字面量）。**v9.7 边界补齐**：本段 GUI 证据对象是 ClientHarness
桩 TitleScreen（mojmap 宿主），不覆盖真实客户端渲染栈——真实 Mojang 客户端证据链
见 §5.5。

**v9.7 Round 4 单宿主复测（2027-01-02 07:31–07:33Z，`--hosts 1.21.1 --slots 14`；产物
`results/dual_end/dual_1.21.1.json` / `summary.json`）如实记录**：14 槽 **DUAL_OK 6 / CLIENT_FAIL 3 /
BOTH_FAIL 2 / SERVER_ONLY 1 / CLIENT_ONLY 2**（dualOkRate 0.4286）；`BASE-VERSION: 1.21.1 (from L4)`
assert=PASS；judge `negativeGate.tripped=false`、`guiProof.assertOk=true`、`realClientGui.assertOk=true`
（真实客户端 GUI 主轨 PASS，截图 469,358 B，见 §5.5）；**但 `hostVerdict=HOST_CLIENT_FAILURES`、
runner `DUAL_EXIT=1`**——3 个 CLIENT_FAIL 槽（Botania / Jade / EssentialsX）`clientCrashed=true` +
`negativeGateHit=[VerifyError]` 使整宿主判 FAILED，per-mod 诊断行与宿主级崩溃的口径分离仍是开放项；
`failures.txt` 另记 Mekanism `sidecar-assert: 0/1 .nexus-meta 缺失`（SA-3.1 C4 根因）。上表的
"五宿主全 HOST_OK" 为 2027-01-01 集成期结果；`summary.json` 其余四宿主行沿用 04:55Z 旧值。

**v9.7 Round 5 集成后新 dist 单宿主复测（2027-01-02 09:31–09:32Z，`--hosts 1.21.1 --slots 14`
显式 14 件 modset，被测 `dist/nexus-loader.jar` 09:17Z 重建；产物同上路径，generatedAt 09:32:45Z；
SA-6.16 Round 6 入档）如实记录**：14 槽 **DUAL_OK 7 / CLIENT_FAIL 3 / CLIENT_ONLY 3 / BOTH_FAIL 1**
（dualOkRate 0.5；旧 dist 07:33Z 为 6/3/2/1/2）。**Mekanism 由 SERVER_ONLY 转 DUAL_OK**（客户端
NEXUS_LOADED：SA-4.8 客户端生命周期 + SA-5.1/5.14/5.15 链生效），EssentialsX 由 CLIENT_FAIL 转
CLIENT_ONLY（客户端 VerifyError 消失）；真实失败队列 7 件 = FarmersDelight / IE / Jade（CLIENT_FAIL，
`clientCrashed=true` + `negativeGateHit=[VerifyError]`）、Botania（BOTH_FAIL）、EssentialsX /
GriefPrevention / Dynmap（CLIENT_ONLY，服务端 FAILED_DIAGNOSED）。`BASE-VERSION` / `realClientGui`
（PASS 477,177 B）/ `guiProof` / `negativeGate`（round5b 过滤后）/ `probeCompleteness`（SA-5.9 新证据面）
全部 OK，但 `hostVerdict=HOST_CLIENT_FAILURES`、`DUAL_EXIT=1`（per-slot `neg_hit` 仍裸匹配 harness.out）。
**口径边界**：DUAL_OK 为加载级联合判定（服务端 NEXUS_LOADED 或报告标签 FUNCTIONAL_VERIFIED 均计），未经
`verify_round.py` SA-4.9 行为级收紧，不可与混沌 FUNCTIONAL 直接比较；调度口径 "DUAL_OK 9/14" 与树内
7/14 两套数字并列存证（只读回放 HEAD judge 仍为 7/14，见 `CHANGELOG.md` v9.7 对应段 ④）。
`summary.json` 其余四宿主行仍沿用 04:55Z 旧值（1.20.4 行与树内 `results/real_gui_1204/` PASS 不一致，
R4-3 开放）；混沌 16 轮的新 dist 复跑尚未执行。

**v9.7 Round 6 集成后状态（commit `262963f`，2027-01-02 10:15Z；`dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` /
`dist/lib/nexus-api.jar` 10:12Z 重建；SA-7.13 Round 7 入档）如实记录**：**双端与混沌均未以该 dist 复测**——
`results/dual_end/summary.json` generatedAt 仍为 09:32:45Z（上段 Round 5 集成后 dist 的 7/14 结果），
`results/master_v8.log` 仍为 08:24Z（旧 dist 混沌 16 轮）。Round 6 的 16 项修复（逐条见
`CHANGELOG.md` v9.7「Round 6 完成」段，槽位→修法→残余索引见 `docs/round6_rootfix_map.md`）
全部为"规定命令编译 + 纯 JVM 冒烟"级闭环，其中直接针对上段 09:32Z 失败队列的服务端根修四项：
Botania `BotaniaAPI.<clinit>` 形态槽 VerifyError（SA-6.1 值转换桥）、IE `IModFileInfo.versionString()` NSME
（SA-6.2）、GriefPrevention `FileConfiguration.isBoolean` NSME（SA-6.3）、Dynmap `dfy.q` NSFE 翻译期 desc 改写
（SA-6.5）；EssentialsX 服务端 onEnable NPE 的真因是 `getBukkitVersion()` 违反 `<mc>-R<rev>[-SNAPSHOT]`
契约（SA-6.4，第 3 层 `ChatColor.MAGIC` Round 6 入档时点开放——Round 7 并行落码已在工作树补入，未集成）。验收/归档链同轮变更：`scripts/verify_round.py` 新增
kernel-dispatch 旁证（`[EVIDENCE:dispatch]`，显式否定文案否决，SA-6.14）、`scripts/rcon_client.py` 末行
`RCON-SUMMARY sent=N received=M` + 会话不完整退出码 1（SA-6.12）、`scripts/master_test_runner_v8.sh` 早停路径
同样归档 `plugins/` + `plugins_manifest.txt`（SA-6.13）——这些变更的效果同样要等下一次双端 / 混沌跑才能读出。
复测观察点：`[FORGE] stage=REGISTER_COMMANDS mod=<id> handlers=N`（SA-6.7，N 预期 >0）、`[VALUE_CONVERSION]`
与 `[TRANSLATE] FIELD … desc-rewrite` 行、`[BUKKIT]` 诊断尾段 `plugin log tail:`（SA-6.4 被吞主因回捞）。

**v9.7 Round 7 集成后状态（commit `9b45f65`，2027-01-02 10:52Z，151 文件 +15906/−371，15/16 子代理（SA-7.1 超时 Round 8 重派），累计 110；`dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` / `dist/nexus-loader-universal.jar` / `dist/nexus-installer.jar` 10:49Z 重建，`unzip -l` 实查已含 `ModelEvent$RegisterGeometryLoaders` / `VanillaGuiLayers` / `LevelTimeAccess` 等 Round 7 新类且 fat / universal 内 log4j 影子类计数为 0（SA-7.10）；SA-8.14 Round 8 入档）如实记录**：**双端与混沌仍未以该 dist 复测**——`results/dual_end/summary.json` generatedAt 仍为 09:32:45Z；混沌主控 10:53Z 以新 dist 复跑一次，v8 阻断验收 13/13 PASS 后在 F9 安装器门禁失败（`/tmp` 空间不足：rootfs 96%、`mktemp: No space left on device`，`scripts/test_installer.sh` 临时目录变量为空致路径塌缩 Permission denied），**未进入任何混沌轮**，`results/round_*/verify.txt` 仍为 07:40–08:24Z 旧 dist 基线；主代理已于 10:21Z 打只读快照 `results_pre_r7/`（16 轮目录），`results/master_v8.log` 已被该失败预检覆盖（逐轮证据仍存 `results/round_*/`）。Round 7 的 15 项交付（逐条见 `CHANGELOG.md` v9.7「Round 7 完成」段，索引 `docs/round7_rootfix_map.md`）同为"规定命令编译 + 纯 JVM 冒烟"级闭环，其中直接作用于验收链的三项：`scripts/dual_end_test_runner.sh` 新增 `[1-RCON]` 探针段 + `scripts/dual_end_judge.py` `rcon_evidence_scan`（`[EVIDENCE:rcon]` / `[UNVERIFIED:rcon]`，summary 新增 `rconEvidenceHosts` / `rconSessionFailedHosts`，SA-7.8）；`scripts/verify_round.py` 否定文案 17 条正则族 + 未知文案默认拒绝 `UNCLASSIFIED` + `RCON-SUMMARY` 消费（`INCOMPLETE` 不降级 FUNCTIONAL，SA-7.14）；`scripts/functional_delta.py` 混沌差分（跨判据须 `--fold-loaded`，SA-7.12）。复测前仍需先释放 `/tmp` 空间。

**验收面语义边界（R7-15 标注，R6-13 R01/R02 全灭实证）**：F3-GUI / F8 / RCON
门通过只证明宿主进程本体健康（Done / 握手 / RCON 会话），**不证明 kernel 扫描链健康**（premain →
NexusKernel.boot → mods 扫描 → nexus-probes → nexus-report.json 路径不在现行验收覆盖内，曾与混沌
73 槽全灭并存）——kernel 扫描健康以**第 13 门 kernel-scan** 端到端断言为准（R7-2 在建）；
同语义边界已落注 `scripts/code_review.sh` 头注释（SA-7.14）。

### 5.5 真实客户端 GUI 证明链（v9.7，设计文档 `docs/real_client_gui_proof.md`）

与 §5.4 的本质区别：被测对象是**真实 Mojang 客户端**（piston-meta `client.jar` +
全量 libraries + assets，`-javaagent:dist/nexus-loader.jar`），等真实混淆
`TitleScreen(fof).init()` 真执行后，以 Xvfb 帧缓冲真实截图 + `[NEXUS-GUI-PROOF]`
特征日志双证。三件套：

| 组件 | 职责 |
|---|---|
| `scripts/fetch_real_client.py` | 资产拉取（幂等，SHA1）：`real_client/<ver>/` 下 client jar + libraries（linux `rules` 过滤 + natives 解压）+ `real_client/assets/`（索引 + 对象全量，标题贴图必需）→ 写 `classpath.txt` 与 `launch.properties`（`assetIndex/mainClass/natives/assetsDir/javaVersion`）；`--version`/`--assets-limit N` |
| `scripts/real_client_gui_test.sh` | 主脚本：`bash scripts/real_client_gui_test.sh --version 1.21.1 --work <dir> [--timeout 420]`（环境 `JDK` / `REAL_CLIENT_XMX` 默认 1400M / `REAL_CLIENT_DISPLAY` 默认 97）。五阶段：资产硬门禁 → `Xvfb :97 -screen 0 1024x768x24 -fbdir <work>/fb` → 启动真实客户端（`-Djava.awt.headless=false -Dmixin.env.remapRefMap=true -Dnexus.side=client -Dnexus.home=<work>/game`）→ 5s 轮询 PROOF / 致命标记 / 进程退出 / 超时 → PROOF 后 8s 截图 + 断言。退出码 0=PASS / 1=FAILED / 2=资产缺失 / 64=用法错误 |
| `tools/xwd2png.py` | `Xvfb_screen0`（XWD1，大端 25 字头，version 7 / 32bpp）→ Pillow PNG；打印尺寸/字节数与 nonblank 占比（仅打印，不参与判定）。零外部工具依赖（无 scrot/xwd/ImageMagick 亦可） |

产物（`--work` 目录）：`real_client_gui.out`（全量 stdout/stderr）、
`real_client_screenshot.png`、`real_client_gui.json`（`verdict/proof/screenshot/
shotBytes/crashReports/fatalMarkers/mixinAppliedFoF/targetMissing/elapsedSec`）；
终态行 `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)` 或
`REAL-CLIENT-GUI: FAIL (<原因>)`。

**红线断言清单（零容忍，六条缺一即 FAILED）**：

| # | 断言 | 判定标准 |
|---|---|---|
| 1 | 特征日志 | 日志含 `[NEXUS-GUI-PROOF]`（`NexusHooks.onTitleScreenInit`，纯反射 children 计数） |
| 2 | 真实截图 | `real_client_screenshot.png` 存在且 **> 50000 字节**（Xvfb 帧缓冲，非模拟帧） |
| 3 | 崩溃报告 | `<work>/game/crash-reports/` 不存在或为空 |
| 4 | 致命标记 | `VerifyError\|APPLICATION_ERROR` 命中 = 0（轮询期另含 `MixinApplyError` / `Exception in thread "main"` 即 FATAL 早停） |
| 5 | 目标缺失 | `was not found` 命中 = 0（Mixin 目标解析失败零容忍） |
| 6 | 织入证据 | `Mixin applied to <期望 obf 名>` 命中 ≥ 1（`EXPECTED_OBF` 按版本自 `resources/nexus/obf/titlescreen.properties` 解析：1.21.1=fof / 1.20.4=fdg / 1.18.2=eeb / 1.16.5=doy / 24w06a=fhk）；版本化处理器另打 `[NEXUS-TITLE-MIXIN] <类名> init TAIL reached` 旁证 |

字面量与 `scripts/gate_literals.py` 契约同义（`GUI_PROOF` / `NEGATIVE_MARKERS`）；Round 3 SA-3.14
已把真实客户端断言链 6 项字面量纳入契约（37 → **43 literals**），`--check` 做契约内部 +
脚本断言 ↔ 代码输出双向锚点核验；脚本内 grep 常量仍为独立副本（未 source 单一来源，REQUEST）。

**状态（v9.7 Round 2 终态，2027-01-02 06:41Z：`REAL-CLIENT-GUI: PASS`；详录 `docs/real_client_gui_proof.md` §8，终态 §8.6）**：
真实 Mojang 1.21.1 客户端在 Xvfb + Mesa llvmpipe + JDK 21 下经 `-javaagent:dist/nexus-loader.jar`
启动，**六条红线全部满足**——`results/real_gui/real_client_gui.json` =
`{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":478338,"crashReports":0,"fatalMarkers":0,
"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":15}`。真实截图
`results/real_gui/real_client_screenshot.png`（1024×768，**478,338 B**，MD5 `5f68fc2a…`）经 VLM 判读：
**"Nexus Loader" 按钮位于标题界面左上角**（4,4 / 120×20），Singleplayer / Multiplayer /
Minecraft Realms 主按钮与全景背景正常渲染，非无障碍引导界面；日志 `[NEXUS-GUI-PROOF] …
Children count: 8` → `9`（按钮真实加入 Screen children）、`Mixin applied to fof` /
`Mixin transform fof: 12492B -> 13070B (changed=true)`、零 crash-reports / 零致命标记。
达成路径：三重根修（`NexusIRemapper` RemapperChain 全相位挂载 + 版本化 refmap JSON ×5 +
`defaultRequire=1`，见 §2 补注）+ 按钮注入三修（trampoline 内核加载器优先 / Button Builder
API 兜底 / `findAdd` protected 上溯）+ 脚本 `--work` 绝对化（R2-1 落地，预置 `options.txt`
生效、引导界面被跳过）。Round 2 中段的两次 FAIL 实录（引导界面阻塞、`--work` 相对路径二次
解析）保留在 §8.1–8.5 作为根因存档。**边界（如实）**：仅 1.21.1 一个真实混淆宿主跑通（其余
四宿主版本化 refmap 已入树未实证）；按钮点击未实证（仅渲染入 children + 截图可见）；沙箱无声卡
产生 OpenAL ERROR 行但不阻断。已知设计缺口：复用既有可用 `DISPLAY`（`xdpyinfo` 成功）时帧缓冲
目录置空 → 截图分支跳过 → 必 FAILED（无头环境不受影响；修法 = 改走 xwd /
`tools/ScreenCapture.java` 兜底）。

**Round 4 多版本更新（SA-4.13 入档；详录 `docs/real_client_gui_proof.md` §8.7，证据分级见该节）**：
（a）**1.20.4（fdg / `aN_()V`）**：真实 Mojang 1.20.4 客户端（资产 SA-3.16：`real_client/1.20.4/`
client jar 24,445,539 B + 52 库 + 资源索引 12 全量 3813 对象）经同一脚本 `--version 1.20.4` 启动，
Xvfb 帧缓冲截图 **528,701 B**（MD5 `56febe1f…`，主代理产物 `/tmp/fdg_check.png`，树内未落
`--work` 目录——**Round 5 SA-5.13 已将同脚本 `--version 1.20.4` 的完整 `--work` 落至树内
`results/real_gui_1204/`：截图 524,651 B（MD5 `7a2d4f4a…`）+ `real_client_gui.json` PASS + `MD5SUMS`，
证据分级 (A)，见设计文档 §8.7.1**），VLM 实判 **"Nexus Loader" 按钮左上角 + "Minecraft 1.20.4" 版本串**，按钮像素几何
与 1.21.1 截图逐像素同构；结构化判定（`children 8 → 9`、`REAL-CLIENT-GUI: PASS`）Round 4 入档时按主代理口径，**现已由树内 `results/real_gui_1204/real_client_gui.json`（PASS，elapsedSec 25）坐实，R4-1 关闭**。重映射路径实查：
`resources/nexus-title-mojmap-1.20.4.refmap.json`（`init()V → aN_()V`）+ `titlescreen.properties`
`1.20.4.target=fdg`；脚本 `EXPECTED_OBF` 按版本解析后红线 ⑥ 在 1.20.4 上不再假阴性。
（b）**1.21.1 复跑 ×3**：dual_end 主轨 `results/dual_end/work/1.21.1/gui_real/`（07:33Z，469,358 B，
elapsedSec 20）+ 主代理 `results/master_v8/real_gui_r1/`（07:40Z，479,410 B）/ `real_gui_r2/`
（07:44Z，476,973 B）均 PASS——证明链可重复，截图字节数/MD5 互异而按钮几何一致。
**版本化 refmap ×5 现已实证两宿主（1.20.4 / 1.21.1）；1.16.5 / 1.18.2 / 24w06a 仍未实证。**

**Round 5 更新（SA-5.16 入档；索引 `docs/round5_mainline_analysis.md`）**：混沌主线 16 轮已完成，但基线为
Round 4 修复**之前**的旧 dist（轮 5–16 每轮 FUNCTIONAL 3 / LOADED 58 / FAILED 12，且 FUNCTIONAL 3 全部是
SANDBOXED——SA-4.9 收紧后行为级 FUNCTIONAL 实为 0，`BEHAVIOR-EVIDENCE rcon=0 / event=0 / data=0`）；
REAL-CLIENT-GUI 15/15 轮 PASS（`results/master_v8/real_gui_r{1,2,3,5..16}/`，轮 4 宿主 `no-done` 无钩子产物）。
Round 4 修复（commit `7479027`：Bukkit 42 方法 / PluginLogger / MC 桩层次 / NeoForge FML / Forge 客户端
生命周期 / Botania 26 类 / obf 字段桥）均未经新 dist 复测——Round 5 以
`results/analysis/round3_bothfail_taxonomy.md` 为输入基线做复测，提升面分析
`results/analysis/round5_loaded_uplift.md`（并行代理产出，入档时点生成中）； FUNCTIONAL 比对必须用收紧后口径
（见 `CHANGELOG.md` v9.7「FUNCTIONAL 判定收紧」段）。

**Round 5 完成 + Round 6 复测回填（SA-6.16 入档）**：Round 5 已完成 16/16（SA-5.1..SA-5.16，累计 80 子代理；
集成 commit `4619aa7` + `7a12db6`，逐条见 `CHANGELOG.md` v9.7「Round 5 完成」段）；
`results/analysis/round5_loaded_uplift.md` 已在树（SA-5.12：round_16 的 58 个 LOADED 槽 = (a) 命令已注册但
RCON 未探针 / 负结果 9 / (b) 有监听无真实触发 20 / (c) 无可观测行为面 29）。**新 dist 复测现状如实**：
仅 dual_end 1.21.1 单宿主跑过（DUAL_OK 7/14，详见 §5.4 与 `CHANGELOG.md` v9.7「dual_end 1.21.1 新 dist
复测」段）；混沌 16 轮的 FUNCTIONAL / LOADED / FAILED 基线**尚未**以新 dist 重跑，SA-5.4（控制台权限）/
SA-5.10（plugins/ 归档 + `-p` 锚点）对 (a)/(c) 类证据的提升要在下一次混沌跑中才能读出；SA-5.9 的
`HOST_PROBE_INCOMPLETE` / `probeIncompleteHosts` 已在 09:32Z 真实跑中记账（`incomplete=false`，absent 0/14）。

**Round 6 完成（SA-7.13 入档；索引 `docs/round6_rootfix_map.md`）**：Round 6 已完成 16/16（SA-6.1..SA-6.16，累计 96 子代理；
集成 commit `262963f`，逐条见 `CHANGELOG.md` v9.7「Round 6 完成」段）。主线 = 对 09:32Z dual_end 1.21.1
失败队列 7 槽（Botania / FarmersDelight / IE / Jade / EssentialsX / GriefPrevention / Dynmap）做**源码级根修**，
外加命令注册时机（SA-6.7 RegisterCommandsEvent 舱存活期派发——SA-5.12 b-1 类 9 槽的时序根因）、RCON
证据链（SA-6.8 adventure Component→RCON 桥 + 异步输出收集 / SA-6.12 rcon_client 加固 / SA-6.14 verify_round
dispatch 旁证）、MC 桩边接线（SA-6.9）、Forge FML 家族（SA-6.10）、渲染事件桩（SA-6.11）、早停归档（SA-6.13）、
Jade 残余十项诊断清单（SA-6.15，零源码改动）。**验证边界**：全部为纯 JVM 冒烟级（各 15–71 断言），双端 /
混沌均未以 10:12Z 重建的 dist 复测（§5.4 Round 6 段）；`results/real_gui_1204/` 与 `results/real_gui/` 的
GUI 证据不受本轮影响（真实客户端 GUI 证明链未被 Round 6 改动）。

**Round 7 完成（SA-8.14 入档；索引 `docs/round7_rootfix_map.md`）**：Round 7 已完成 15/16（SA-7.2..SA-7.16，SA-7.1 超时 Round 8 重派；集成 commit `9b45f65`，累计 110 子代理，逐条见 `CHANGELOG.md` v9.7「Round 7 完成」段）。主线 = Mekanism 客户端链推进（SA-7.2 ModelEvent 两代四嵌套事件 / SA-7.3 `@EventBusSubscriber` 逐处理器总线路由——`ClientRegistration#init` 首次被真实调用 / SA-7.11 `ModelLayerLocation` / `VanillaGuiLayers` / `DeferredRegister.createHolder`）、服务端失败队列收尾（SA-7.4 EssentialsX `ChatColor.MAGIC` + `getByChar` / SA-7.5 Registry 39 方法 + 36 SRG 别名 / SA-7.6 FD 客户端种子预注入 / SA-7.7 Spigot 类名表 52 条 / SA-7.9 ArmorItem Holder 包装桥）、验收链加固（SA-7.8 dual_end RCON 子命令 / SA-7.12 functional_delta / SA-7.14 verify_round 否定文案泛化）、构建与语料（SA-7.10 fat 排影子 log4j / SA-7.15 组件池 66 → 124）、MC 桩边（SA-7.16 WorldGenLevel 接口化，`ServerLevel` token + 3 个 CraftBukkit 桩 `implements` 级联由主代理集成落地）。**验证边界**：全部为纯 JVM 冒烟级（各 12–55 断言），双端 / 混沌均未以 10:49Z 重建的 dist 复测（§5.4 Round 7 段）；真实客户端 GUI 证明链未被 Round 7 改动，`results/real_gui_1204/` 与 `results/real_gui/` 证据不受影响（SA-7.10 重建后的 fat jar 在纯净 JVM `--verify-gui` PASS 仅为 ClientHarness 桩面）。

## 6. 审查门禁与文档查证用法

### 6.1 八道门禁（红线 8）：`bash scripts/code_review.sh`

> 编号史：v9.1 五门 → v9.6 R1-15 重排为 `[1/8]`..`[7/8]` + 附加 `[9]/[10]` →
> v9.7 Round 1 SA-1.15 升级为 **8/8**（[4/8] 双引擎、新增 [8/8]）→ 附加门禁顺延
> `[9]/[10]/[11]`。以下按脚本头注释实查（1226 行）。

| # | 门禁 | 通过条件 |
|---|---|---|
| `[1/8]` | `python3 tools/ast_analyzer.py src` | 六类空壳发现全 0（EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR） |
| `[2/8]` | 注释感知扫描 src/ 代码级标记 | `TODO|FIXME|XXX|STUB|placeholder` 命中数 = 0（真实 UOE 抛出由 [1/8] AST 把守） |
| `[3/8]` | AST 空方法体检测（复用 [1/8] 输出） | 方法体三类（EMPTY_BODY/LITERAL_BODY/EMPTY_CTOR）逐类 = 0，并与 `tools/ast_report.json` 契约交叉验证 |
| `[4/8]` | ASM 手写注入检测（双引擎，任一 FAIL 即 FAIL） | ① 内联引擎：`src/nexus/**` / `src/org/**` 下 ClassWriter/visit* 直接改写 `net.minecraft.*` 或混淆表类字节 → FAIL；② `python3 tools/ast_analyzer.py src --asm-injection-gate`（SA-1.15）；白名单 `nexus/gui/TitleScreenHook.java`、`JavaVersionTranspiler`、`LegacySurface`（仅豁免"生成 MC 名"）。`--selftest` 为隔离样本负自检（Round 2 SA-2.14） |
| `[5/8]` | Mixin 目标可见性 | `@Mixin` 目标三命名空间可解析（mojmap / 混淆表 / src 类）+ `resources/*.mixins.json` 注册完备（双向无死项）+ 混淆/mojmap 目标必须由带可见性门控插件的配置承载 |
| `[6/8]` | `python3 tools/verify_docs.py` | 文档查证 missing=0 |
| `[7/8]` | `python3 tools/coverage_checker.py src` | 退出码 0（API 面覆盖率 100%、empty=0） |
| `[8/8]` | 真实 GUI 证据链静态检查（SA-1.15，不跑游戏） | G1 `src/nexus/hooks/NexusHooks.java` 含 `[NEXUS-GUI-PROOF]` 代码级字面量；G2 `scripts/real_client_gui_test.sh` 含 `Mixin applied to fof` 与 `crash-reports` 断言；G3 `resources/nexus-title-mojmap.mixins.json` 的 refmap 配置存在（显式 `refmap` 键或默认约定 `resources/nexus-title-mojmap.refmap.json`） |

附加门禁（红线 8 之外，FAIL 同样阻断、SKIP 不阻断）：`[9]` `python3 tools/stub_eraser.py --check`
无未终清发现；`[10]` `python3 tools/inheritance_checker.py --no-stats` 继承图自洽（map 存在才
启用，`build/` 优先回退 `docs/inheritance/`）；`[11]` `python3 tools/bootstrap_whitelist_check.py`
bootstrap 白名单闭包自检（`dist/nexus-loader.jar` 存在才启用，R7-1）。

任一 FAIL → 退出非 0（`CODE REVIEW: PASS 8/8` 为全绿终态；build.sh `[0/8]`
前置调用，未过不构建）。语义边界：全绿只证明"源码静态面"健康，**不证明 kernel 扫描
路径健康**（R7-15 标注，见 §5.4）；`[8/8]` 只证 GUI 证据链静态要素齐备，真实客户端上的
PROOF/截图/mixin 生效以 `scripts/real_client_gui_test.sh` 运行为准（§5.5）。

### 6.2 行为化管线（主代理）

```bash
python3 tools/behavior_upgrader.py --src src   # 行为级转换（幂等）
python3 tools/ast_analyzer.py src              # 六类空壳扫描（写 tools/ast_report.json）
python3 tools/stub_eraser.py                   # 按报告终清（循环至 0 发现）
python3 tools/coverage_checker.py src          # 覆盖率 100% / empty=0
```

### 6.3 文档查证：`python3 tools/verify_docs.py`

规则（实现见 `tools/verify_docs.py`）：

1. **文件引用**：三文档中 `src/...`、`tools/...`、`scripts/...`、`dist/...`
   路径必须存在；`dist/` 四制品（nexus-loader.jar / nexus-loader-fat.jar /
   nexus-verifier.jar / nexus-installer.jar）按构建产物白名单放行。
2. **数字声明锚点**：终态指标节内，形如 `VERIFY:metric=键` 的 HTML 注释锚点
   后的同行取值逐项复算——方法总数/状态化数/留痕数/手写数/覆盖率/空壳数取
   `tools/coverage_checker.py` 输出，文件数/六类分类计数取
   `tools/ast_analyzer.py` 的 JSON 报告；取值仍为回填占位 → missing+1
   （强制回填真实数字）；不一致 → missing+1。锚点与回填占位只允许出现在
   "终态指标"节（越界 → missing+1）。
3. **语料目录**：`ANALYSIS_REPORT.md` 语料标记块内的目录必须存在，且清单
   必须覆盖 `tools/` 与 `scripts/`（历史修复：语料曾漏这两个目录）。

输出 `checked=N references, missing=M`；M>0 退出码 1。回填流程：主代理管线
跑 §6.2 → 以实测值替换"终态指标"节的占位槽位（锚点不动）→ 重跑本工具至
missing=0 → `bash scripts/code_review.sh` 至 8/8。

---

## 终态指标（v9.1 管线回填）

> 与 `ANALYSIS_REPORT.md` 同批回填；锚点后取值，`tools/verify_docs.py` 复算比对。
> 回收前 v9 会话真实基线见 `RECOVERY_V9.md` §1（7406 文件六类全 0、覆盖率
> 100.000%、empty=0）——重建管线完成后以新实测值回填，不沿用旧值。
> **锚点口径**：下表为 **v9.7 Round 8 快照**（2027-01-02，SA-8.14 文档同步 Round 8 入档时 `tools/verify_docs.py --fix` 回填，具体值以表内
> 锚点为准）：Round 7 集成 commit `9b45f65` 后主代理 10:48Z 回填的 Round 7 集成值为 31757/1583/25776/4398/100.000/0/7824（六类全 0）；
> 本代理入档前只读基线 `checked=399 references, missing=0`（同值）；入档 `--fix` 时 Round 8 并行落码已漂移至 31834/1583/25821/4430/7826
> （`tools/ast_report.json` 11:05Z：六类仍全 0），每次 `--fix` 均能归零，终值随落码持续漂移，以最后一次 `--fix` 回填为准；
> 结果见 `progress/round_8_agent_14.md` VERIFY 段。**Round 7 在途红项已在集成时归零**
> （SA-7.13 快照的 `src/net/minecraft/core/MappedRegistry.java` `wrapAsHolder` LITERAL_BODY 1 / 99.997%，`tools/ast_report.json` 10:48Z 实查六类全 0）。
> **Round 7 快照历史**（SA-7.13，10:27Z）：入档前只读基线 `checked=355 references, missing=0`（Round 6 集成 commit `262963f`
> 后主代理 10:07Z 已回填一次：31495/1585/25716/4194/100.000/0/7824，六类全 0）；该代理 `--fix` 两次终跑均 missing=0：
> 首次 `updated 10 metrics, missing=0`，末次 `updated 13 metrics, missing=0`（Round 7 并行落码漂移：methods 31495→31502→31659 /
> recorded 25716→25721→25787 / handwritten 4194→4197→4287 / files 7824→7826→7822）；末次回填时 `bodies.empty=1` / `LITERAL_BODY=1` / 覆盖率 99.997%
> 为 Round 7 中间态（已于集成归零，见上）；详见 `progress/round_7_agent_13.md` VERIFY 段。
> **Round 6 快照历史**（SA-6.16，09:48Z）：入档前只读基线 `checked=342 references,
> missing=6`（Round 5 集成后漂移 31328→31335 / 25674→25681 / 7824→7825），`--fix` 后 `updated 13 metrics`，终值
> 31495/1585/25716/4194 随后由集成回填定稿。**Round 5 快照历史**（SA-5.16，09:00–09:03Z）：09:00Z `updated 13 metrics,
> missing=0`（Round 4 集成后首次复算：31152→31221 / 3966→3988），09:02Z / 09:03Z 各再 `updated 6 metrics, missing=0`
> （31221→31229→31306 / 3988→3990→4060），Round 5 集成时表内值为 31328/1585/25674/4069/100.000/0/7824。相对 Round 4
> 快照（07:58Z：31152/1585/25601/3966/100.000/0/7823）的增量来自 Round 4 集成（commit `7479027`）、Round 5 集成（commit
> `4619aa7`）、Round 6 集成（commit `262963f`，+6361/−385 行）、Round 7 集成（commit `9b45f65`，+15906/−371 行，含 58 个组件池 jar 二进制）与各轮并行子代理落码。**红项状态如实**：Round 4 在途红项、
> Round 5 在途红项（`OpConsoleSender` 3 处 LITERAL_BODY / empty=3 / 99.990%）与 Round 6 在途红项（`src/nexus/bukkit/BukkitKernel.java`
> `SwallowedCauseCapture.flush` EMPTY_BODY 1 / 99.997%，SA-6.16 快照）**均已在各自集成后归零**——Round 6 该项由集成补
> `BehaviorProbe.record` 留痕（本段入档时点 `tools/ast_report.json` 10:18Z：7824 文件 / 31495 成员 / 六类全 0，覆盖率
> 100.000%）；**Round 7 并行落码在途的 1 处红项**（`MappedRegistry.wrapAsHolder` LITERAL_BODY，见上）**亦已在 Round 7 集成时归零**
> （本段入档时点 `tools/ast_report.json` 10:48Z：7824 文件 / 31757 成员 / 六类全 0，覆盖率 100.000%）；verify_docs 对后续漂移会如实报 missing，文档只回填不改代码。
> 历史：v9.6 Round 7 集成值 30288/1584/25435/3269/7778（commit cbb80828）；v9.7 Round 2 快照
> （06:03Z）30767/1585/25508/3673/7791；Round 3 快照（06:50Z）30904/1585/25507/3812/7793；
> Round 4 快照（07:58Z）31152/1585/25601/3966/7823；Round 5 集成值（09:20Z）31328/1585/25674/4069/7824；
> Round 6 集成值（10:07Z 回填）31495/1585/25716/4194/7824；Round 7 集成值（10:48Z 回填）31757/1583/25776/4398/7824。

| 指标 | 值 | 复算来源 |
|---|---|---|
| AST 扫描文件数 | <!--VERIFY:metric=files.scanned--> 7826 | `tools/ast_analyzer.py` |
| API 面覆盖率（%） | <!--VERIFY:metric=coverage.percent--> 100.000 | `tools/coverage_checker.py` |
| 空壳方法体数（empty） | <!--VERIFY:metric=bodies.empty--> 0 | `tools/coverage_checker.py` |
| 方法总数 | <!--VERIFY:metric=methods.total--> 31856 | `tools/coverage_checker.py` |
| 状态化数 | <!--VERIFY:metric=methods.stateful--> 1583 | `tools/coverage_checker.py` |
| 行为留痕数 | <!--VERIFY:metric=methods.recorded--> 25828 | `tools/coverage_checker.py` |
| 手写真实逻辑数 | <!--VERIFY:metric=methods.handwritten--> 4445 | `tools/coverage_checker.py` |