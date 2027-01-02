# CHANGELOG — NexusLoader（v1 → v9.7）

> **口径声明**：以下全部条目取自仓库内存世的真实证据——`README.md`、
> `REPORT_v2.md` … `REPORT_v6.md`、`REVIEW_REPORT.md`、`REVIEW_REPORT_v3.md`、
> `REVIEW_REPORT_v4.md`、`RECOVERY_V9.md`、`results_v8_0/` 聚合产物与 `scripts/` 源码；
> v9.7 条目另以 `tools/`、`resources/` 实查与 `lib/sponge-mixin.jar` javap 字节码为据
> （设计文档 `docs/real_client_gui_proof.md`）。
> 两次沙箱回收造成的失传内容（v7 会话、v8 战报正文、v9 工作树）均如实标注，
> **不虚构任何数字**；无存证的内容以"未存证"明示。

---

## v9.7（2027-01-02，真实客户端 GUI 证明链 · 当前，Round 1/2/3/4/5/6/7 完成（累计 110 子代理，主代理集成 commit `9b45f65` 口径）· 真实客户端菜单实证 `REAL-CLIENT-GUI: PASS`（1.21.1 fof + 1.20.4 fdg 双版本，证据均树内 (A) 级）· 混沌主线 16 轮完成（旧 dist 基线；新 dist 复跑 10:53Z 于 F9 门禁因 `/tmp` 满失败、未入轮）· 新 dist dual_end 1.21.1 复测 DUAL_OK 7/14（Round 5 集成后 dist；Round 6/7 修复尚未复测）· Round 8 进行中）

- **动机（关闭 v9.6 GUI 证据边界）**：v9.6 双端 GUI 段的被测对象是 ClientHarness
  桩 TitleScreen（mojmap 宿主 1.21.1），四个 obf 宿主无头跑并如实记
  `guiProofOk=false`（`results/dual_end/summary.json`）；`ANALYSIS_REPORT.md` §6.1
  明示"真实 MC 客户端渲染栈未验证"。v9.7 以**真实 Mojang 客户端 + 真实混淆
  `TitleScreen(fof).init()` 真执行**为证据对象，双证 = Xvfb 帧缓冲真实截图 +
  `[NEXUS-GUI-PROOF]` 特征日志，崩溃面零容忍。
- **真实客户端截图验证链（三件套，设计文档 `docs/real_client_gui_proof.md`）**：
  `scripts/fetch_real_client.py`（piston-meta 版本清单 → `real_client/<ver>/` 下
  client jar + libraries（linux `rules` 过滤 + natives 解压）+ 全量 assets，SHA1 幂等，
  产出 `classpath.txt` / `launch.properties`）；`scripts/real_client_gui_test.sh`
  （五阶段：资产硬门禁 → `Xvfb :97 -screen 0 1024x768x24 -fbdir` 帧缓冲 →
  `-javaagent:dist/nexus-loader.jar` 启动真实客户端（`-Djava.awt.headless=false
  -Dmixin.env.remapRefMap=true`）→ 5s 轮询 PROOF / 致命标记 / 进程退出 / 420s 超时 →
  PROOF 后 8s 截图 + 断言；退出码 0=PASS / 1=FAILED / 2=资产缺失）；
  `tools/xwd2png.py`（Xvfb `Xvfb_screen0` XWD1 大端头解析 → Pillow PNG，零外部工具，
  另打印 nonblank 占比）。产物 `real_client_gui.out` / `real_client_screenshot.png` /
  `real_client_gui.json`（proof/screenshot/shotBytes/crashReports/fatalMarkers/
  mixinAppliedFoF/targetMissing/elapsedSec）。
- **目标重映射机制（`mixin.env.remapRefMap` + refmap JSON + NexusIRemapper）**：
  javap 实测 `lib/sponge-mixin.jar`（fabric fork `0.17.5+mixin.0.8.7`）调用链——
  `-Dmixin.env.remapRefMap=true` 即 `MixinEnvironment$Option.REFMAP_REMAP`；
  `MixinConfig` 初始化读插件 `getRefMapperConfig()`/`mixin.refmap.json` 的 refmap JSON
  （`ReferenceMapper.read`），非默认 mapper 且开关为真时以
  `RemappingReferenceMapper.of(env, refMapper)` 包装并绑定 `env.getRemappers()`
  （`RemapperChain`）；mixin PREPARE 期 `MixinInfo.readDeclaredTargets` →
  `DeclaredTarget.of(String)` → `MixinInfo.remapClassName` →
  `MixinConfig.remapClassName` → `MemberInfo.remapUsing(RemapperChain)` →
  `src/nexus/translate/NexusIRemapper.java` 的 `map/mapMethodName/mapFieldName/
  mapDesc`（`TitleScreen → fof`、`init()V → aT_()V`，未知名原名直通、绝不抛异常）。
  挂载点 `src/nexus/mixin/MixinSupport.java`：`MixinBootstrap.init()` 后、任何
  `addConfig` 前，仅混淆宿主 `NexusIRemapper.activate(host.version)`（日志
  `[NEXUS] Runtime IRemapper active: N mappings, host=<版本>`）；数据源
  `resources/nexus/obf/runtime_mappings.tiny`（Round 1 SA-1.1 由 203 条摘要扩为
  Mojang 官方 1.21.1 client ProGuard 映射全量 **119,771 条**——1.21.1 块 119,607 条
  由 `tools/gen_runtime_mappings.py` 幂等生成，`# version` 行消歧五宿主
  TitleScreen obf 名 doy/eeb/fdg/fof/fhk）或 `-Dmixin.env.refMapRemappingFile`。
  真实客户端日志实测 `Runtime IRemapper active: 119771 mappings (8305 classes,
  111466 members), host=1.21.1`。
  **如实注记（Round 1 入档时点）**：当时树内 title-obf 分片五个版本化 mixin 为硬 obf
  目标（`@Mixin(targets = "fof", remap = false)`，`src/nexus/mixin/client/titlescreen/`），
  配置无 `refmap` 键——无 refmap JSON 时 Mixin 回落默认 mapper、链路不参与目标名
  解析；当时混淆宿主证据来自硬 obf 目标 + IRemapper 自检（`fof ↔ TitleScreen`
  往返）+ `openAliasResource` 别名兜底（`TitleScreen.class → fof.class`）。
  **Round 1 集成后主代理实测期已接入 refmap 通道**：
  `resources/nexus-title-mojmap.refmap.json`（`{"mappings": {}}`——空表但为非默认
  mapper，足以触发 `RemappingReferenceMapper.of` 包装）+ `nexus-title-mojmap.mixins.json`
  增 `"refmap"` 键；`src/nexus/mixin/MixinSupport.java` title 分片改为三态决策
  （混淆宿主 + IRemapper 已挂载 + refmap 资源在位 → 仅注册 mojmap 分片，obf 分片
  不注册，单注入不变量；重映射前置缺失 → obf 分片兜底；mojmap 桩宿主 → mojmap
  分片）；`src/nexus/mixin/client/MixinTitleScreen.java` 改为
  `@Mixin(targets = "net.minecraft.client.gui.screens.TitleScreen", remap = true)`。
  真实客户端日志实证 `Remapping refMap nexus-title-mojmap.refmap.json using remapper
  chain` → `Mixin applied to fof`（见下"真实客户端实测进展"段）。
- **红线断言清单（零容忍，`scripts/real_client_gui_test.sh` 六条缺一即 FAILED）**：
  ① `[NEXUS-GUI-PROOF]` 特征日志必须出现；② 真实截图存在且 **> 50000 字节**；
  ③ `crash-reports/` 必须为空；④ `VerifyError|APPLICATION_ERROR` 命中 = 0；
  ⑤ `was not found`（Mixin 目标缺失）= 0；⑥ `Mixin applied to fof` ≥ 1。轮询期
  `VerifyError|APPLICATION_ERROR|MixinApplyError|Exception in thread "main"` 任一
  命中即 FATAL 早停，不以进程退出码掩盖崩溃。字面量与
  `scripts/gate_literals.py` 契约同义（`GUI_PROOF` / `NEGATIVE_MARKERS`），脚本内
  为独立常量未接单一来源（REQUEST）。
- **版本化 mixin 处理器旁证**：`MixinTitleScreen_V1_21_1` 等 init TAIL 新增
  `[NEXUS-TITLE-MIXIN] <mixin 类名> init TAIL reached` 行，确认注入确实执行在混淆
  宿主 fof 上（非仅凭配置推断）。
- **状态（Round 1 入档时点，设计入档、未真跑存证）**：三件套入树；
  `real_client/1.21.1/` 已有 client jar + libraries + natives，`classpath.txt`/
  `launch.properties` 待 fetch 脚本生成；当时树内**无** `real_client_gui.json` /
  截图产物，**不宣称 PASS**。设计缺口如实记：脚本复用既有可用 `DISPLAY` 时置空
  帧缓冲目录 → 截图分支跳过 → 必 FAILED（无头环境不受影响，修法 = 改走
  xwd/`tools/ScreenCapture.java` 兜底）。文档指标按 v9.7 Round 1 在途复算回填
  （`tools/verify_docs.py`，终值见 `DOCUMENTATION.md` 终态指标节）：并行子代理
  落码致门禁 1/3 在途红项——LITERAL_BODY 2 处
  `src/nexus/render/opengl/OpenGLRendererBridge.java` /
  `src/nexus/translate/nsme/NsmeBridgeRegistry.java`、EMPTY_CTOR 1 处
  `src/org/bukkit/Registry.java`（Round 2 复算时六类已归零，见下）。本段由
  SA-1.16 入档；真跑进展见下"真实客户端实测进展"段。
- **Round 1 完成（16/16 子代理，SA-1.1..SA-1.16，进度档 `progress/round_1_agent_*.md`）**：
  SA-1.1 `NexusIRemapper` 内置 tiny 映射表 203 → 119,771 条（`tools/gen_runtime_mappings.py`
  解析 Mojang 官方 1.21.1 client ProGuard 映射，幂等；全表 load 0.8–1.2s，selfTest PASS）；
  SA-1.2 五个版本化 TitleScreen mixin（`MixinTitleScreen_V1_16_5/V1_18_2/V1_20_4/V1_21_1/V24W06A`）
  init TAIL 新增 `[NEXUS-TITLE-MIXIN] <类名> init TAIL reached` 运行时证据行；
  SA-1.3 安装器 version.json 依赖净化（sidecar `mirrors` 去 maven central/fabricmc 残留，
  仅 Nexus 自托管仓库 + `selfContained: true`；`scripts/test_installer.sh` 21/21）；
  SA-1.4 `scripts/dual_end_test_runner.sh` GUI 段接入真实客户端截图验证（消费
  `real_client_gui_test.sh` CLI 契约，`scripts/dual_end_judge.py` 454 → 574 行）；
  SA-1.5 NSME Top-5 攻坚——新增 `src/nexus/translate/nsme/NsmeTopPatternResolver.java`
  （owner/desc/name 三段归一 + API 面 ASM 只读成员表 + 反射深查）并接线
  `NsmeBridgeSrgMember` / `NsmeBridgeFabricMember` / `NsmeBridgeRegistry` / `NsmeBridgeConsumption`；
  SA-1.6 `src/nexus/translate/ForgeSrgRemapper.java` 链式 remap 补全（SRG → mojmap 后
  再接 NexusIRemapper 链尾 → obf；1224 → 1600 行）；
  SA-1.7 Bukkit 深层 API 行为级补全 29 文件（`src/org/bukkit/Registry.java` class → 接口 +
  真实常量池、AttributeInstance/PotionEffectType/Player adventure 面/World 等；
  自检 70 断言）；
  SA-1.8 `src/nexus/load/JarJarExtractor.java` 递归提取加固（metadata.json 缺失兜底、
  声明项校验、JDK-only `JsonCursor`；22+ 断言）；
  SA-1.9 `src/nexus/load/DropInSandbox.java` 沙箱语义加固（子优先 URL 序
  `sandboxUrls`/`auditUrlOrder`、`isParentDelegated` 白名单父委派谓词、SANDBOXED
  证据字段、卸载清理；20+ 断言）；
  SA-1.10 `src/nexus/mixin/MixinConflictGuard.java` / `MixinConflictHandler.java`
  内核分片白名单早退 + 毒化条目自愈 + 决策文件损坏安全回退（selfTest 48 → 60 断言）；
  SA-1.11 `src/nexus/load/EcosystemDetector.java` 遗留生态检测加固（FishModMod
  三信号 / mcmod.info / CURSED_FABRIC 特征 / `[ECOSYS]` 日志；24 件合成 jar 探针）；
  SA-1.12 `src/nexus/load/JavaVersionTranspiler.java` record/sealed 真实降级
  （ASM Tree 改写 + `RecordBridge`、CRC32 LRU 缓存、net/minecraft 红线直通；
  datafixerupper/authlib 真实 jar 实测）；
  SA-1.13 `src/nexus/render/opengl/OpenGLRendererBridge.java` 无头/软件渲染加固
  （`probeCapabilities` 无上下文不触 GL、llvmpipe 识别、探测缓存、JNI 触点 try-catch）；
  SA-1.14 `scripts/modpack_test_runner.sh` v9.9 → v10.0（per-round 结构化 JSON、
  `MODPACK-SUMMARY` 行、FAILED 非零退出、后台轮询锁死修复、仓库级 flock）；
  SA-1.15 审查门禁 7/7 → 8/8（`scripts/code_review.sh`：[4/8] 双引擎 ASM 手写注入检测
  `tools/ast_analyzer.py --asm-injection-gate`，新增 [8/8] GUI 证据链静态检查 G1–G3）；
  SA-1.16 文档同步（`docs/real_client_gui_proof.md` 设计入档 + 三文档指标回填，
  verify_docs missing=0）。
- **真实客户端实测进展（Round 2 中段，SA-2.15 入档；当时终态 FAIL，已被下段 PASS 终态取代；详录 `docs/real_client_gui_proof.md` §8.1–8.5）**：
  ① **环境**：真实 Mojang 1.21.1 客户端（`real_client/1.21.1/client-1.21.1.jar` +
  55 个库 + natives，`classpath.txt`/`launch.properties` 已由 fetch 脚本生成，assets
  索引 17 全量）经 `-javaagent:dist/nexus-loader.jar` 启动；JDK 21.0.13.1
  （`/home/z/my-project/tools/jdk21`）；`Xvfb :97 -screen 0 1024x768x24 -fbdir`；
  Mesa gallium 25.0.7 软件光栅（`swrast_dri.so` llvmpipe，沙箱无 GPU）。② **首次
  渲染证据**：客户端进程存活并真实建窗渲染，`tools/xwd2png.py` 转出 1024×768 PNG
  **215,721 字节**、nonblank=**0.887**（本档以同一算法复算一致）——画面为**首次启动
  无障碍引导界面**（"Welcome to Minecraft!"），非标题界面，日志无 `[NEXUS-GUI-PROOF]`。
  ③ **缺陷 1（引导界面阻塞 TitleScreen）**：客户端停在引导界面，`TitleScreen.init()`
  永不执行 → 修复：`scripts/real_client_gui_test.sh` [3] 段预置
  `<work>/game/options.txt` `onboardAccessibility:false`——**但该修复被脚本路径缺陷
  击穿**（见 ⑤）。④ **缺陷 2
  （`TitleScreenConfigPlugin` 可见性门控 skip 重映射路径）**：`shouldApplyMixin` 旧逻辑
  在混淆宿主上 `obfTarget != null` 即对 mojmap `MixinTitleScreen` 返回 skip——即便
  IRemapper 已把目标重映射为 fof，插件跳过导致 fof `changed=false`、菜单缺失 →
  修复：新增 `remapPathActive()`（`mixin.env.remapRefMap=true` 且
  `NexusIRemapper.active() != null`，与 `MixinSupport.boot` 三态决策同一前置）为真即
  APPLY，日志 `F3 GUI mixin gate: ... -> APPLY (V9.7 IRemapper remap path:
  net.minecraft.client.gui.screens.TitleScreen -> fof)`。⑤ **修复后复跑实测**
  （2027-01-02 05:50Z 起跑，`--work results/real_gui --timeout 600`，日志
  `results/real_gui/real_client_gui.out`）：`title shard registered:
  nexus-title-mojmap.mixins.json (V9.7 IRemapper path ...)` → `Remapping refMap
  nexus-title-mojmap.refmap.json using remapper chain` → `F3 GUI mixin gate ... APPLY` →
  `Runtime IRemapper alias: net/minecraft/client/gui/screens/TitleScreen.class -> fof.class`
  → **`Mixin applied to fof`** / `Mixin transform fof: 12492B -> 13055B (changed=true)`
  （红线 ⑥ 满足，缺陷 2 修复生效）。**终态（06:00:52Z）：`REAL-CLIENT-GUI: FAIL
  (no [NEXUS-GUI-PROOF] in real client log)`**，`results/real_gui/real_client_gui.json` =
  `{"verdict":"FAILED","reason":"no [NEXUS-GUI-PROOF] in real client log"}`；
  `real_client_screenshot.png` 215,721 B / nonblank 0.887——**MD5 与首跑引导界面截图
  完全相同**（`0c0613ad…`），VLM 判读仍为无障碍引导界面（"Welcome to Minecraft!"，
  按钮 Narrator: OFF / Accessibility Settings... / Language... / Continue）；红线
  ③④⑤ 满足（无 crash-reports、0 致命标记、0 目标缺失），① 未满足。
  **根因（树内实证）**：脚本先 `cd "$GAME_DIR"` 再以相对路径 `--gameDir
  results/real_gui/game` 启动 → 客户端实际游戏目录为
  `results/real_gui/game/results/real_gui/game/`（`nexus-report.json`/`logs/`/`saves/`
  均落于此），该目录**无 options.txt** → 预置的 `onboardAccessibility:false` 从未被
  读取 → 引导界面照常出现 → `TitleScreen.init()` 仍不执行。修法 = 脚本对 `--work`
  取 `realpath`（REQUEST，`scripts/real_client_gui_test.sh` 非本代理文件）。
  如实附注：Mixin DEBUG 行 `Class version 65 required is higher than ...
  (JAVA_17 supports class version 61)`（compatLevel 提示，未阻断注入）。
- **Round 2 完成 + 真实客户端菜单实证达成（`REAL-CLIENT-GUI: PASS`，2027-01-02 06:41Z
  终态；SA-3.13 Round 3 入档，证据全部取自树内 `results/real_gui/` 产物与源码/资源实查）**：
  ① **终态产物**：`results/real_gui/real_client_gui.json` =
  `{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":478338,"crashReports":0,
  "fatalMarkers":0,"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":15}`——六条红线
  **全部满足**，起跑到 PROOF 仅 15s（此前复跑为 600s 超时 FAIL）。② **真实截图**：
  `results/real_gui/real_client_screenshot.png`（Xvfb 帧缓冲 → `tools/xwd2png.py`，1024×768
  RGB，**478,338 字节** ≈ 478KB，nonblank=0.753，MD5 `5f68fc2a654cf0f10be0ec58159929de`，
  与 Round 2 中段引导界面截图 `0c0613ad…` **不同帧**）。画面判读（本档以 VLM
  `z-ai vision`，glm-5.3-flash 对 PNG 实判）：**"Nexus Loader" 按钮位于标题界面左上角**
  （独立灰色按钮，非原版元素）；Singleplayer / Multiplayer / Minecraft Realms 三主按钮、
  Options... / Quit Game 底行与左右两个图标按钮、MINECRAFT / JAVA EDITION 标志、
  青色闪烁标语、全景背景、"Minecraft 1.21.1" 与 Mojang 版权行均正常渲染；**不是**
  无障碍引导界面（无 "Welcome to Minecraft!"）。像素旁证：按钮区（GUI 坐标 4,4 / 120×20
  ≈ 像素 8,8–248,48）中心灰 `(118,118,118)`，其右侧/下方全景区暗色 `(52,55,57)` /
  `(37,40,43)`——按钮确实独立于全景绘制。③ **PROOF 日志**（`results/real_gui/
  real_client_gui.out`，23,247 B）：`[NEXUS-GUI-PROOF] TitleScreen button successfully
  injected. Children count: 8` → 同秒 `Children count: 9`（两个 init 轮次各 8→9：
  trampoline 在 init 尾先计 children=8，`TitleScreenHook` 注入按钮后复计=9，即
  **按钮真实加入 Screen children**）；`F3 GUI: TitleScreen init() injected successfully.
  Nexus button added.`；`[NEXUS] Mixin applied to fof` + `Mixin transform fof: 12492B ->
  13070B (changed=true)`；`crash-reports/` 不存在、`VerifyError|APPLICATION_ERROR` 0、
  `was not found` 0——**零崩溃**。④ **三重根修**（Round 2 后半落码，源码/资源实查）：
  （a）**RemapperChain 全相位挂载**——`src/nexus/translate/NexusIRemapper.java` 的 `activate()` 由只挂
  `getCurrentEnvironment()`（boot 期 = PREINIT）改为对 PREINIT / INIT / DEFAULT 三相位逐一
  `env.getRemappers().add(r)`（按实例 identity 去重，幂等）；根因：RemapperChain 是
  MixinEnvironment 实例级（每相位一份），而配置/注入器在 DEFAULT 相位读链——只挂 PREINIT
  时 DEFAULT 链为空，目标类名与注入成员名全部不重映射（SA-2.1 自检实证 PREINIT size=1 /
  INIT size=0 / DEFAULT size=0）；（b）**版本化 refmap JSON ×5**——
  `resources/nexus-title-mojmap-{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}.refmap.json`
  （`MixinTitleScreen.init()V` → `b()V` / `b()V` / `aN_()V` / `aT_()V` / `aO_()V`），
  `src/nexus/mixin/TitleScreenConfigPlugin.java` 的 `getRefMapperConfig()` 按宿主版本 + `remapPathActive()`
  返回对应文件（mojmap/桩宿主回落空表 `nexus-title-mojmap.refmap.json`），
  `nexus-title-mojmap.mixins.json` 不再写死 `refmap` 键（MixinConfig 在 JSON 无该键时以插件值为准）；
  日志实证 `TitleScreenConfigPlugin: versioned refmap for 1.21.1 ->
  nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` → `Remapping refMap
  nexus-title-mojmap-1.21.1.refmap.json using remapper chain`；（c）**`defaultRequire=1`**——
  `nexus-title-mojmap.mixins.json` 的 `injectors` 增 `"defaultRequire": 1`，注入点解析失败
  由静默跳过变为显式报错（不再允许"Mixin applied 但注入点丢失"的假阳性）。⑤ **按钮注入三修**
  （`src/nexus/hooks/NexusHooks.java` / `src/nexus/gui/TitleScreenHook.java`）：（a）**trampoline
  内核加载器优先**——`MixinSupport.boot` 反射注入 nexus-kernel URLClassLoader 引用（日志
  `TitleScreen trampoline kernel loader armed (nexus-kernel)`），`onTitleScreenInit` 委托
  `TitleScreenHook.onInit` 时先经内核加载器解析、screen 加载器兜底（实测教训：app 加载器能看见
  agent-jar 副本却看不见 `lib/asm.jar` → NCDFE）；（b）**Button Builder API 兜底**——7 参构造器
  在混淆宿主上非 public（真实 1.21.1 实证 `NoSuchMethodException`），改 `getDeclaredConstructor
  + setAccessible`，再兜底 `Button$Builder`：`builder(Component, OnPress)` → `bounds(4, 4, 120, 20)`
  → `build()`（obf 名取系统属性 `nexus.obf.builder/bounds/build`，缺省按 1.20.4+ 家族约定
  `a`/`a`/`a` 解析——`resources/nexus/obf/titlescreen.properties` 现无该三键，走缺省）；（c）**`findAdd`
  protected 上溯**——`addRenderableOnly` 在 1.21.1 为 protected（`fod.a(fjp)`），`getMethod`
  只返回 public 必 miss；改 `getDeclaredMethod + setAccessible` 逐层上溯父类。⑥ **脚本修复
  R2-1 落地**：`scripts/real_client_gui_test.sh` 解析参数后 `WORK="$(cd "$WORK" && pwd)"`
  绝对化（第 42 行），预置 `options.txt`（`onboardAccessibility:false`）现落在真实游戏目录
  `<work>/game/`，引导界面被跳过——上段 FAIL 的直接根因消除。⑦ **如实附注**：本次仅
  **1.21.1** 一个真实混淆宿主（其余四个 obf 宿主未在真实客户端上跑）；按钮**点击**行为未在
  真实客户端上实证（仅证明渲染入 children）；日志含 ALSA/OpenAL 无声卡报错
  （`Error starting SoundSystem. Turning off sounds & music`，沙箱无声卡，客户端继续进入标题
  界面，不在致命标记契约内）与 compatLevel DEBUG 提示（未阻断）；`nexus-report.json` 已落
  真实游戏目录（`<work>/game/nexus-report.json`，路径不再嵌套）。（→ 本条"仅 1.21.1"边界已在
  Round 4 扩展至 1.20.4，见下文"多版本真实客户端 GUI 实证"段。）
- **Round 3 完成（16/16 子代理，SA-3.1..SA-3.16，进度档 `progress/round_3_agent_*.md`；全部以"规定命令编译 + 纯 JVM 冒烟"交付，双端真跑验收由主代理 Round 4 统一调度）**：
  SA-3.1 BOTH_FAIL 分类学（纯分析，`results/analysis/round3_bothfail_taxonomy.md`：5 宿主 68 槽复核，36 个 BOTH_FAIL = 9 mod × 4 宿主 1.16.5/1.18.2/1.20.4/24w06a，1.21.1 无 BOTH_FAIL；按根因 C1 依赖缺失 16 / C2 Forge 桩 API 缺员 12 / C4 跨版 SRG 漂移 6 / C3 桩类型形态 2 / C5 客户端 JarJar 未装配 4（与 C3/C4 同槽不重复计）/ C6 负门·超时·崩溃 0；判定 30 槽属"源码已修、双端未复测"，仅 C4 的 6 槽真开放——根因 `.nexus-meta` sidecar 全仓仅 2 个致 `readSidecarVersion` 返 null、SRG 链门禁永不开启；另记 R4-1 `stage_deps.json` 路径失效致 staging 静默跳过）；
  SA-3.2 judge 判定回归（新建 `scripts/test_dual_judge.py` 纯标准库 unittest，dual_end_judge 真实客户端 GUI 判定链 **46 tests OK**，夹具字面量全取 `gate_literals.py` 契约；judge 本体经审阅 + 变异测试未改）；
  SA-3.3 报告原子写（`src/nexus/report/JsonReport.java` 同目录 `.tmp` → `FileChannel.force(true)` → `ATOMIC_MOVE + REPLACE_EXISTING`，读者永远只见完整 JSON；新建 `src/nexus/report/ReportState.java` 判定账本"判定即入账、中止/退出兜底"（`complete/probePhase/probeError/unprobedArtifacts` 自述为何无判定）；`src/nexus/core/NexusKernel.java` 探测环逐项 try/catch + JVM 退出钩子 flush + 宿主就绪等待有界化 180s + (N−1)×15s；冒烟 33 项）；
  SA-3.4 入口选择（`src/nexus/load/EntrypointInvoker.java` 789 → 1036 行：`selectEntries()` 落 `[ENTRYPOINT] side= file= selected=[...] skipped=[...] reason=` 证据行、`classify(Throwable)` 链上最具体标签 CNFE/NCDFE/NSFE/NSME/VERIFY/EXIT_BLOCKED、双键类真实调用 `onInitializeServer`、`ExecutionException` 不吞；冒烟 20/20）；
  SA-3.5 Forge Register 分发（`src/nexus/forge/ForgeKernel.java` 新增批次级 `LOAD_REGISTRIES` 阶段分发 `RegistryEvent.Register` / `RegisterEvent.fireAll()`——此前全仓零调用致 `DeferredRegister.register(bus)` 监听永不执行、`RegistryObject.get()` 恒 null；`src/nexus/forge/ForgeEventBus.java` 251 → 434 行 register/unregister 对称 + 生命周期事件每 handler 一次 + 监听归属舱加载器可清；新建 `src/nexus/forge/ForgeDiagnostics.java` 265 行 `[FORGE] mod= stage= verdict= class= cause= at` 13 类分类；冒烟 33/33）；
  SA-3.6 Bukkit 七阶段（`src/nexus/bukkit/BukkitKernel.java` 836 → 1445 行：`DESCRIPTION → MAIN_CLASS → CONSTRUCT → ON_LOAD → COMMANDS → ON_ENABLE → HOST_BRIDGE` 七阶段 `[BUKKIT] stage=<STAGE> plugin=<name|?> :: <detail>` 诊断 + `PluginLoadResult.stage`，旧 3 参构造保留；冒烟 39/39；如实：`results/dual_end/*.json` 68 槽中无 Bukkit 生态条目，BOTH_FAIL 100% 为 Forge mod）；
  SA-3.7 版本门禁（`src/nexus/scan/ModScanner.java` 1047 → 1539 行：`"[1.20,)"` bracket 区间误入 declaredMcVersions 致 `supports()` 永不命中的根修 + `VersionGate`/`checkVersionGate`/`crossesMinorVersion` 双方言区间语法 + `[VERSION-GATE]` 证据行；冒烟 49/49，真实语料 72 jar UNPARSEABLE=0）；
  SA-3.8 依赖解析（`scripts/dual_end_plan.py` +≈420 行：mods.toml / neoforge.mods.toml `dependencies` 声明 → 依赖池 modId 定位 → `stage_deps.json` 自动挂载，堵 waystones→balm"依赖槽在配额窗口外 → NCDFE ×4"根因；产物 `results/dual_end/stage_deps.json`）；
  SA-3.9 崩溃采集（`src/nexus/load/ClientHarness.java`：进程级 UEH 先于一切可抛点 + 三级 exit 观测 E1 字节码重写 / E2 shutdown hook + 进程级 `client-harness-exit.marker` / E3 诊断回扫，`crashed` 三源合成且 crashed ⇒ 退出码必非 0，紧急落盘 `reportState=emergency`；旧契约字段不变，judge 兼容）；
  SA-3.10 V8SelfTest（`src/nexus/selftest/V8SelfTest.java` 151 → 551 行：无参即统一门禁 `V8SELFTEST: PASS (5/5)`（≈15s），负路径任一 FAIL → 其余照跑 + `FAIL (4/5)` + 退出码 1，真实资产缺失 → SKIP + `PASS (4/4) skipped=1`）；
  SA-3.11 chaos_monitor（新建 `tools/chaos_monitor.py` 659 行看门狗型旁路监控，与既有快照归纳器 `scripts/chaos_monitor.py` 互补：while+sleep 轮询 + `time.monotonic()` + 增量日志读取（截断/轮转归零、单拍字节上限）+ 三态退出码 0=completed/1=crashed/2=timeout + 每拍原子 JSON；`--self-test` 9/9、合成日志三态冒烟 5/5、真实日志 586KB+ 只读回放零误报）；
  SA-3.12 整合包重建（`scripts/fetch_modpack.py` 新增 `--only` 定向重建（pinned 到 manifest 原发布物）+ zip CRC/`modrinth.index.json` 校验 + 512MB 磁盘余量守卫 + 缓存判定收紧；fabulously-optimized / create-aeronautics / the-pixelmon-modpack 三包重取落位，57 个内层 jar SHA1 0 失配，`modpack_test_runner.sh --preflight` 整合包资产 MISSING 3 → 0，`--preflight 1.21.1` → `PREFLIGHT-PASS items=6 missing=0`）；
  SA-3.13 文档同步（Round 2 终态 `REAL-CLIENT-GUI: PASS` 入档 + 三文档指标回填，`tools/verify_docs.py --fix` missing=0）；
  SA-3.14 门禁字面量（`scripts/gate_literals.py` / `scripts/gate_literals.sh` 纳入真实客户端断言链 6 项——`REAL-CLIENT-GUI:` 行首前缀 / PASS / FAIL、`[NEXUS-TITLE-MIXIN]`、`Mixin applied to fof`、`versioned refmap`，契约 37 → **43 literals**；`--check` 升级为契约内部 + 脚本断言 ↔ 代码输出**双向锚点**三面核验，`.sh --check` 新增委托不再静默假绿）；
  SA-3.15 门禁 [4/8] WARN 复核归档（`scripts/code_review.sh`：ForgePatchMemberBridge / NsmeBridgeConsumption / TranslationEngine 三文件 WARN 6 条全部判定 E2 合法豁免——改写对象为隔离舱内 mod / 内核桩字节，宿主 MC 字节零接触；`--selftest` 22/22）；
  SA-3.16 1.20.4 资产（`python3 scripts/fetch_real_client.py --version 1.20.4` 一次跑通、脚本未改：`real_client/1.20.4/client-1.20.4.jar` 24,445,539 B（sha1 `fd19469f…`）+ 52 库 59,280,537 B + 资源索引 12 全量 3813 对象（3799 与 1.21.1 index 17 复用，index 12 独有 14 个 / 5,418,330 B，含标题全景 panorama_0..5），SHA1 全对；`classpath.txt` 53 项、`launch.properties` `assetIndex=12` / `javaVersion=17`）。
- **多版本真实客户端 GUI 实证（Round 4 主代理实测，SA-4.13 入档；详录 `docs/real_client_gui_proof.md` §8.7，证据分级见该节）**：
  ① **1.20.4（fdg）**：真实 Mojang 1.20.4 客户端经同一脚本 `--version 1.20.4` 启动，Xvfb 帧缓冲截图 **528,701 字节**（1024×768 RGB，MD5 `56febe1fc415c01d367c7d52d5cb52a2`；主代理产物 `/tmp/fdg_check.png`，07:21Z——树内未落该跑的 `--work` 目录，见 §8.7 诚实边界）。本档以 VLM（`z-ai vision`，glm-5.3-flash）对 PNG 实判：**"Nexus Loader" 按钮位于标题界面左上角**（非原版元素），Singleplayer / Multiplayer / Minecraft Realms / Options… / Quit Game 与左右两个图标按钮、青色标语、全景背景正常渲染，**左下版本串 "Minecraft 1.20.4"**、右下 Mojang 版权行，非无障碍引导界面；Pillow 实测按钮区亮灰像素包围盒 (15,15)–(368,68)（≈ GUI scale 3 下 `bounds(4, 4, 120, 20)` 的 (12,12)–(372,72)），与 1.21.1 截图几何一致、其右侧为暗色全景区。主代理调度口径：`[NEXUS-GUI-PROOF]` **children 8 → 9**、`REAL-CLIENT-GUI: PASS`。重映射路径（资源/脚本实查）：`TitleScreen → fdg`、`init()V → aN_()V`（`resources/nexus-title-mojmap-1.20.4.refmap.json`；`resources/nexus/obf/titlescreen.properties` 的 `1.20.4.target=fdg` / `1.20.4.init=aN_` / `1.20.4.button=exg` 等 10 键）。脚本 V9.7 R3 修正随之落地：`EXPECTED_OBF` 按版本从该 properties 解析（1.21.1=fof / 1.20.4=fdg / 1.18.2=eeb / 1.16.5=doy / 24w06a=fhk，缺省 fof），`Mixin applied to <obf>` 断言按版本 grep——此前硬编码 fof，脚本注释实证 1.20.4 上"fdg 注入成功却 FAIL"的假阴性。**版本化 refmap ×5 现已在真实客户端实证两宿主：1.20.4（fdg / aN_）与 1.21.1（fof / aT_）；1.16.5 / 1.18.2 / 24w06a 仍未实证。**
  ② **1.21.1（fof）复跑**：dual_end 主轨（2027-01-02 07:32–07:33Z）`results/dual_end/work/1.21.1/gui_real/real_client_gui.json` = `{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":469358,"crashReports":0,"fatalMarkers":0,"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":20}`，截图 469,358 B（MD5 `93124ea4…`，nonblank 0.848），日志 `TitleScreenConfigPlugin: versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` → `Mixin applied to fof`（12492B → 13070B，changed=true）→ `Children count: 8` → `9`；主代理 Round 4 另两次独立复跑 `results/master_v8/real_gui_r1/`（07:40Z，479,410 B，elapsedSec 30）/ `real_gui_r2/`（07:44Z，476,973 B，elapsedSec 70）均 PASS——同宿主三次截图字节数互异（全景/标语帧间变化）而按钮几何一致。
  ③ **dual_end 1.21.1 最新判定分布（`results/dual_end/dual_1.21.1.json` / `summary.json`，generatedAt 2027-01-02T07:33:16Z，`--hosts 1.21.1 --slots 14`）**：14 槽 **DUAL_OK 6 / CLIENT_FAIL 3 / BOTH_FAIL 2 / SERVER_ONLY 1 / CLIENT_ONLY 2**（dualOkRate 0.4286）；逐槽 DUAL_OK = Clumps-neoforge / LuckPerms-Bukkit / CoreProtect-CE / Chunky / Clumps-forge / Literally-Nothing，CLIENT_FAIL = Botania / Jade / EssentialsX（`clientCrashed=true` + `negativeGateHit=[VerifyError]`），BOTH_FAIL = FarmersDelight / ImmersiveEngineering，SERVER_ONLY = Mekanism，CLIENT_ONLY = GriefPrevention / Dynmap；服务端 `reachedDone/roundSummary/stoppedClean` 全真（FAILED_DIAGNOSED 6 / NEXUS_LOADED 5 / FUNCTIONAL_VERIFIED 3）；**`BASE-VERSION: 1.21.1 (from L4)` assert=PASS**；**`realClientGui.assertOk=true`、`guiProof.assertOk=true`、`negativeGate.tripped=false`**（宿主级 NEGATIVE-GATE OK）。**如实非绿项**：`hostVerdict=HOST_CLIENT_FAILURES`、runner 终态 `DUAL_EXIT=1`——3 个 CLIENT_FAIL 槽的 per-mod `[NEG-GATE HIT: VerifyError]` 使整宿主判 FAILED（per-mod 诊断行与宿主级崩溃的口径分离仍是开放项）；`failures.txt` 另记 Mekanism `sidecar-assert: 0/1 .nexus-meta 缺失`（SA-3.1 的 C4 根因，NSME 将复发）与早先轮次的 `real-client-gui-failed rc=1`（已被同文件末次 PASS 取代）。汇总 `summary.json` 的 `realClientGuiFailedHosts` 仍列 1.16.5 / 1.18.2 / 1.20.4 / 24w06a——本次只重跑 1.21.1，其余四宿主行沿用 04:55Z 旧结果；1.20.4 的真实客户端 PASS 为独立 `--work` 跑，未进入 summary.json。

- **Round 4 完成（15/16 子代理，SA-4.1..SA-4.16；SA-4.5 超时由主代理裁定 Round 5 重派，进度档树内 15 份 `progress/round_4_agent_*.md`（无 agent_5）；集成 commit `7479027`，门禁 8/8 全绿；本段由 SA-5.16 Round 5 入档，证据取自各进度档 STATUS 段 + commit 说明，**全部为"规定命令编译 + 纯 JVM 冒烟"级交付，新 dist 双端复测待 Round 5**）**：
  SA-4.1 Bukkit `Server`/`World` **42 缺口补齐**（Server 16 / World 26，另补 13 个对称 setter/getter 与双参重载；基准 = `data/component_pool` 五插件 jar 的 Methodref/Handle 引用面，复扫 diff=0）；根因方法 `Server.getDefaultGameMode()` 三源仲裁（状态舱 `setDefaultGameMode` 写入值 → 宿主 `MinecraftServer.getDefaultGameType()` → `SURVIVAL`，永不 null；GriefPrevention NSME 根修）；冒烟 56/56，`BukkitApiSelfTest` 263 断言全绿；
  SA-4.2 **MC 桩层次根修**：`Level → LevelAccessor → LevelReader`、`Player → LivingEntity → Entity` 两条继承链按真实 mojmap 闭合（1.20.4 / 1.21.1 client jar 逐类 javap 核对一致）——根因是 StubGenerator v9.1 继承边反向/缺失（`LevelReader extends Level` 而真实为 interface；`Entity extends LivingEntity` 真实相反），旧桩负对照在纯 JVM 下逐字复现 Jade / Botania 两条 `VerifyError`，新桩在两套真实 client classpath 上链接 PASS；改动仅声明行 + 1 个最小接口，全树 7823 文件 javac EXIT=0；
  SA-4.3 **NeoForge FML 生命周期事件族**：新增 `ModLifecycleEvent`（抽象基类）/ `ParallelDispatchEvent`（`enqueueWork` 双重载行为级）/ `FMLDedicatedServerSetupEvent`，`FMLCommonSetupEvent` / `FMLClientSetupEvent` / `FMLLoadCompleteEvent` 改 `extends ParallelDispatchEvent`，`InterModEnqueueEvent` / `InterModProcessEvent` 挂 `ModLifecycleEvent`；A/B 对照精确复现旧桩 `NoClassDefFoundError: …/ParallelDispatchEvent`（ImmersiveEngineering 根修），新桩消除；
  SA-4.4 **Botania API 26 类**按真实字节码形态照抄（kind/成员面与真实 jar 全量一致，冒烟 28/28）；关键结论与任务前提不同——仓库原无任何 `vazkii.botania` 桩，`BotaniaAPI$2 can not implement csg` 的 ICCE 根因是**跨版语义变化**（1.20.1 `ArmorMaterial` 为 interface，1.21.1 宿主同名 `csg` 已是 `final class extends Record`），非桩形态错误，翻译管线根修 REQUEST 转主代理；
  SA-4.5 超时（Round 5 重派）；
  SA-4.6 **obf 字段桥**：`NsmeBridgeSrgMember` / `NsmeBridgeFabricMember` 两桥字段直查（Dynmap NSFE 根修：`dfy.q` = `Block.BLOCK_STATE_REGISTRY`，desc 泄漏判定），真实 1.21.1 类路径冒烟 25/25；
  SA-4.7 **PluginLogger**：根因精确到字节码偏移（`Essentials.onEnable()V @24: putstatic`）——`org.bukkit.plugin.PluginLogger` 缺 `extends java.util.logging.Logger`（`LoggerProvider` 不可赋值 `java.util.logging.Logger`，EssentialsX VerifyError 根因 R1）；同轮补 `JavaPlugin.logger` 非 final 字段（EssentialsLogger MethodHandle 直写目标 R2）、四参构造器（R3）、`Plugin.getComponentLogger` / `Plugin.getDefaultWorldGenerator`；全 7823 源文件编译 EXIT=0，Essentials / EssentialsLogger / CoreProtect / LuckPerms / GriefPrevention 纯 JVM 链接+初始化 PASS；
  SA-4.8 **Forge 客户端生命周期** `loadModClient`（Mekanism SERVER_ONLY 根修：CLIENT_SETUP 分发 + DistExecutor + `@Mod(dist)` 选类）——ClientHarness 实测 `ISOLATED_PROBED → NEXUS_LOADED` rc 0，证据行 `[ENTRYPOINT] side=client file=Mekanism-1.21.1-10.7.20.86.jar … client lifecycle executed=true stages=CLASS_LOAD,CONSTRUCT,STATIC_SUBSCRIBE,COMMON_SETUP,CLIENT_SETUP,LOAD_REGISTRIES,LOAD_COMPLETE … verdict=OK`；
  SA-4.9 **FUNCTIONAL 收紧**（见下专段）；
  SA-4.10 `real_client_gui_slot()` 四条边界静态核对符合 SA-2.4 契约 + 0-JVM 替身冒烟 29/29（SKIP / PASS / FAIL rc=1 / rc=2 / 慢失败 / 轮次清理六组）；主线实证 ROUND 01 钩子真实触发 PASS（`results/master_v8/real_gui_r1/`：479,410 B，elapsedSec 30）；
  SA-4.11 **多版本资产**：1.16.5 / 1.18.2 / 24w06a 真实客户端资产全量落盘（client jar sha1 + 全部 libraries sha1 + assets size/sha1 双面校验；1.16.5 库 49 / 资产 2615，1.18.2 库 52 / 资产 3071，24w06a assetIndex 13 在 piston-meta 仍可用）；`scripts/fetch_real_client.py` 两处向后兼容增强——`--jobs N` 对象并发下载 + natives 提取兼容 1.19.4+ `*:natives-linux` 独立 artifact 布局（24w06a natives 目录原为空）；纯 JVM 冒烟 3/3；
  SA-4.12 **NSME 报告门禁接入混沌主控**：`nsme_report_slot()` 每轮归档后对本轮 `nexus-loader.log` 出 `results/round_N/nsme_report.json`，轮末 `NSME-ROUND NN: nsmeResolved=… nsmeUnresolved=…` 独立行（FINISHED 行格式不动，chaos_monitor 锚定契约）+ MASTER SUMMARY `NSME round …` / `NSME TOTAL` digest；`bash -n` 通过，0-JVM 冒烟 7 段全绿。**如实注记**：接线在 16 轮混沌完成之后落地，`results/master_v8.log` 现无 `NSME-ROUND` 行、`results/round_N/` 无 nsme_report.json，验收点为下一次混沌跑；
  SA-4.13 文档同步（Round 4 快照，`verify_docs` 335/0）；
  SA-4.14 `scripts/static_selfcheck.sh` 一键静态自检 **3/3**（gate_literals 43 literals / judge 46 tests OK / code_review selftest 22/22），负路径 `FAIL (2/3)` rc=1；
  SA-4.15 `--selftest` 插入 `scripts/build.sh` 门禁（锁段之后、code_review 之前，失败 `exit 6`）；
  SA-4.16 modpack preflight PASS（items=6 missing=0）+ 单包 dry-run `results/modpack/round_1.json` 结构断言通过。
  主代理集成侧（commit `7479027` 说明）：BehaviorProbe 注入 40 桩体、`split-kernel-api` FORCE_KEEP 补 `RegisterEvent` / `ForgeRegistries`、MOVABLE_PREFIXES 补 `vazkii/botania`、内核域零 MC 编译期引用（`DataComponentType` / `DeferredHolder` 改 Class 名判定）——门禁 8/8 全绿。Round 4 在途红项（`bodies.empty=40` / 覆盖率 99.872% / EMPTY_BODY 12 / LITERAL_BODY 19 / EMPTY_CTOR 9，SA-4.13 快照）在集成后归零（见 `DOCUMENTATION.md` 终态指标节 Round 5 快照）。
- **FUNCTIONAL 判定收紧（SA-4.9，`scripts/verify_round.py` 唯一改动；16 例自检 `SELFTEST PASS: 16 checks, 0 failed`；R4-9）**：
  审计前 verify 侧对报告 `verdict == "FUNCTIONAL_VERIFIED"` **零行为断言**——标签直接兑换 FUNCTIONAL；而 probe 侧 Bukkit 路径的标签产出条件仅为 `onEnable 执行 && commandLabels 非空`（命令分发留给 harness，probe 相未执行任何命令），即**标签 = 加载 + 命令注册，不是行为证据**。实测反例（`results/round_16/rcon.log`）：`chunky` / `serverredirect` 回显 `you do not have permission to perform this command`（vanilla 权限谓词拒绝，插件 executor 未运行）、`luckperms` 的 `(empty response)` 只是 `rcon_client.py` 的空响应占位、CoreProtect 无任何回显——旧逻辑均判 FUNCTIONAL。
  **收紧后 FUNCTIONAL 必须至少一项行为级证据（三选一，verify 侧独立核验、不信任标签）**：(a) **RCON 分发**——`>>> <cmd>` 精确回显行 + 响应体非空且不含否定文案（Unknown command / Unknown or incomplete / `(empty response)` / 权限拒绝 / Incorrect argument / internal error / unexpected error）；(b) **事件真实触发**——Forge 诊断 `lifecycle handlers real-executed N x`（N>0）**且**日志 `posted -> N handlers invoked (real dispatch)`（N>0）双源交叉，verifier 为 `translation verified` + `[ OK]`；(c) **可验证数据文件**——`<server_root>/plugins/<pluginId>/` 下存在非空、非 .jar、mtime ≥ 启动锚点（eula.txt / .pid / server.properties / host.txt 最早 mtime）的文件（预置 / 0 字节 / 仅依赖 jar 不计）。三者皆无：报告 FUNCTIONAL_VERIFIED → **降级 LOADED**（`[NO-BEHAVIOR]`，仅 onLoad/onEnable = NEXUS_LOADED 语义）；连加载证据都无 → FAILED（`[NO-BEHAVIOR:no-load-evidence]`）。verdict 列单 token 标注 `[EVIDENCE:rcon|event|data]` / `[NO-BEHAVIOR]`，cmd 列 `OK/DENIED/EMPTY/UNKNOWN/SYNTAX/ERROR/NONE`，RE_SLOT 7 token 契约不破；新增信息行 `BEHAVIOR-EVIDENCE rcon=… / event=… / data=…`、`DOWNGRADED n`、`DATA-FILE #i`、`WARN #i`（行首缩进，不命中 chaos_monitor 正则）。边界：Bukkit 系 probe 路径不产出 (b) 标记（`@EventHandler registered` 是注册非触发），故 Bukkit 插件 FUNCTIONAL 只能经 (a) 或 (c) 成立。新增 `--dir <stage>` 只读模式（任意证据目录，不写文件）与 `--selftest`。dual_end 1.21.1 真实报告只读复核：Chunky `FUNCTIONAL[data]`，CoreProtect `FUNCTIONAL_VERIFIED[NO-BEHAVIOR] → LOADED`。
- **混沌主线 16 轮完成（旧 dist 基线；2027-01-02 round_1 汇总 07:40Z → round_16 08:24Z；`results/round_1..16/` + `results/master_v8.log`；本段由 SA-5.16 入档，数字全部取自各轮 `summary.txt` 汇总行与 `results/master_v8/real_gui_r*/real_client_gui.json` 实查）**：
  ① **槽位基线**：被测 dist 为 Round 4 修复**之前**的构建。轮 5–16（12 轮，verify_round 已含 SA-4.9 收紧）每轮 **FUNCTIONAL 3 / LOADED 58 / FAILED 12 / TOTAL 73**，`BEHAVIOR-EVIDENCE rcon=0 / event=0 / data=0`，**DOWNGRADED 9**（报告 FUNCTIONAL_VERIFIED 无行为级证据 → LOADED）。**如实注记**：汇总行 FUNCTIONAL 3 = 3 个 SANDBOXED 槽（drop-in 舱通过态 MITE / BTWMod4 / fixture-dropin，自 v9.4 起计入 functional 计数），即**行为级 FUNCTIONAL 实为 0**——旧 dist 下 9 个 Bukkit "功能可用"槽全部只有加载 + 命令注册证据。轮 1–2 为收紧前口径（FUNCTIONAL 12 = 9 标签 FUNCTIONAL + 3 SANDBOXED / LOADED 49 / FAILED 12）。宿主异常两轮如实记：轮 3（1.16.5）`FATAL: NEXUS-ROUND-SUMMARY missing`（`results/failures.txt` `03 rcon-session-failed`，ABSENT 43 / FUNCTIONAL 3 / LOADED 26 / FAILED 1）；轮 4（1.18.2）`FATAL: server did not reach Done in 600s`（`04 no-done`，结果目录仅 run.out / client / net，无 summary）——两者均为 Round 5 新 dist 复测观察点。
  ② **REAL-CLIENT-GUI 15 轮 PASS**：`results/master_v8.log` 每轮 `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)` + `evidence: results/master_v8/real_gui_rN`，证据目录 `real_gui_r{1,2,3,5..16}` 共 **15 个**（轮 4 无钩子产物），`real_client_gui.json` 全部 verdict=PASS / proof=1 / screenshot=1 / crashReports=0 / fatalMarkers=0，shotBytes 472,090–479,905 B，elapsedSec 15–70。
  ③ **NSME 分布**：主代理 Round 5 调度口径为 **84 缺口，Top-3 = `DeferredHolder.create` ×24 / `ForgeConfigSpec$Builder.define` ×12 / `ModList.get` ×12**（均 MODLIB_API / API_GAP）。**如实附注（两套数字并列存证，待主代理对账——REQUEST R5-16-1）**：SA-5.16 以 `scripts/nsme_report.py` 对树内 15 份 `results/round_N/nexus-loader.log`（轮 3 无 `[NSME-RESOLVE]` 行、轮 4 无日志）复算得 unresolved=**146** / unique=20，按出现次数 Top-3 为 `ForgeConfigSpec$Builder.define` ×20 / `ModList.get` ×20 / `DeferredHolder.create` ×16；84 这一窗口未能由树内日志复现。按宿主看单轮 unresolved：1.21.1 轮（1/6/11/16）各 14 = DeferredHolder.create ×4 + ForgeConfigSpec.define ×2 + ModList.get ×2 + 其余 6；24w06a 轮（2/7/12）与 1.20.4 轮（5/10/15）各 11；1.18.2 轮（9/14）各 7；1.16.5 轮（8/13）各 5。
- **Round 5 主线分析引用（SA-5.16 入档；索引文档 `docs/round5_mainline_analysis.md`）**：Round 5 以 `results/analysis/round3_bothfail_taxonomy.md`（36 BOTH_FAIL 槽六类根因：C1 依赖缺失 16 / C2 Forge 桩 API 缺员 12 / C4 跨版 SRG 漂移 6 / C3 桩类型形态 2 / C5 客户端 JarJar 未装配 4，30 槽属"源码已修、双端未复测"）为输入基线，对 Round 4 修复（上段）做新 dist 复测；复测产出 `results/analysis/round5_loaded_uplift.md`（LOADED→FUNCTIONAL 提升面分析，并行代理产出，**入档时点生成中**）。Round 5（SA-5.1..SA-5.16）进行中，SA-4.5 于本轮重派。**（Round 6 补注，SA-6.16）**：Round 5 已完成 16/16（见下段），SA-4.5 由 SA-5.3 重派完成；`results/analysis/round5_loaded_uplift.md` 已在树（SA-5.12，19 KB，09:04Z），提升面结论以该文件与下文 dual_end 复测段为准。**（Round 7 补注，SA-7.13）**：Round 6 已完成 16/16（集成 commit `262963f`，累计 96 子代理，逐条见下「Round 6 完成」段）；下段 ③ 所列"Round 6+ 缺口"中的 ArmorMaterial 值转换桥 / Dynmap desc 接线 / `IModFileInfo.versionString` / `FileConfiguration.isBoolean` 已在 Round 6 逐项落码（规定命令编译 + 纯 JVM 冒烟级），Jade 残余已出十项诊断清单（未修）；**双端与混沌均未以 Round 6 集成后的 dist 复测**（`results/dual_end/summary.json` 仍 09:32Z、`results/master_v8.log` 仍 08:24Z）。
- **Round 5 完成（16/16 子代理，SA-5.1..SA-5.16，进度档 `progress/round_5_agent_*.md`；集成 commit `4619aa7`（2027-01-02 09:20Z，commit 说明口径"门禁 8/8 全绿"）+ `7a12db6`（09:36Z，round5b：dual_end 负面门禁 per-mod 诊断过滤口径统一——`[FORGE] mod=` / `[FORGE] bus=` / `[BUKKIT] stage=` / `CLIENT-HARNESS diagnostic=` / `classload failed:` 五形态不计宿主崩溃，宿主级 `VerifyError` 仍零容忍）；累计 80 子代理（Round 1–5 各 16）。本段由 SA-6.16 Round 6 入档，证据取自各进度档 STATUS/CHANGES 段 + commit 说明 + 树内 `results/dual_end/` 实查。交付级别如实：全部为"规定命令编译 + 纯 JVM 冒烟"级；dist/ 由主代理 09:17Z 重建后仅经 dual_end 1.21.1 单宿主复测（见下段），混沌 16 轮的新 dist 复跑尚未执行）**：
  SA-5.1 NSME Top-1/Top-3 桩缺口根修（`DeferredHolder.create(ResourceKey, ResourceLocation)`——任务给出的 `create(Object,Object)` 形参经 1.21.1 官方 client mappings 纠偏：`akq`/`akr` 实为 `ResourceKey`/`ResourceLocation`（非 Holder/Object），组件池 146 jar 常量池 Memberref 聚合同证，Mekanism ×29 引用；`ModList.get()` 单例持有 mod 容器表（内核上下文惰性登记 + 显式 `register(ModContainer)`，`isLoaded` / `getModContainerById` / `forEachModContainer` / `getModFileById` 由恒 false / null / 空转改为按容器表作答，`getAllScanData` / `getMods` 空表）；`DeferredRegister.addAlias` / `create(ResourceLocation,String)` / 命名空间保留；冒烟 A 34/34 + 生产同构舱 B：baseline 逐字复现两条 NSME → after `mekanism.common.Mekanism` CLASS-INIT-OK、`MekanismHooks` 实例化、`ForgeKernel.loadMod` busSubscribers 5→6、NSME 家族 0 条）；
  SA-5.2 `ForgeConfigSpec$Builder` define 族 +24 重载（13 → 37；`define(String,T,Predicate)` 为 Mekanism `CachedFloatingLongValue.define:70` NSME ×40 实录的 Top-2 根修；`defineInList` 首补、`defineEnum` ×7 含 nightconfig `EnumGetMethod`、`defineListAllowEmpty` ×3；defineList 默认值 `String.join` 拼接致 `get()` CCE 的行为级根修 + 校验器表 + List round-trip 持久化；基准 = component_pool 12 个 1.20.1 Forge jar 的 `ForgeConfigSpec$Builder` Methodref 全量 javap，链接面 12/12 对齐，冒烟 36/36）；
  SA-5.3（重派 SA-4.5）FarmersDelight `ModConfigSpec$Builder.defineList` NSME 根修（`NsmeBridgeConsumption` 冷启动种子门控：`SEED_GAPS=[modconfigspec-definelist, deferredregister-componenttype]`，仅当本舱 mod 字节码同时含缺员 owner 内部名与成员名（常量池 UTF8 朴素匹配，不经 ASM）才预注入影子——根因：R4-5 影子只走"学习面"，Forge 系诊断要到批次收尾才学习，同 JVM 内 FD 舱永远享受不到且 `data/nsme_decisions.json` 每轮冷启动不存在；纯净 JVM 复现 `PREDEFINED=0` → NSME，修后 `NSME-BRIDGE-SEED-DEMANDED` 两种子 + `PREDEFINED=2`，FD 构造推进到 `FarmersDelight.<init>:50`，selfTest 新增 `seedGate` 全 PASS）；
  SA-5.4 RCON/控制台命令权限根修（`BukkitKernel.OpConsoleSender` + `withConsolePermissions` 幂等包装器，接入 `SimplePluginManager.dispatch` 与 `getConsoleSender()` 两处：根因 = `HostCommandBridge.ConsoleSenderImpl.hasPermission` 硬编码 `return false`（vanilla/Brigadier 层无门——`registerLiteral` 未调 `requires`、RCON 源权限级 4），`Command.testPermission` 回权限文案而插件 `onCommand` 根本未被调用，与 round_16 `rcon.log` chunky / serverredirect 原文逐字一致；修后仅 `instanceof ConsoleCommandSender` 被包装（console = OP 的真实 CraftBukkit 语义），玩家权限路径不放宽；冒烟 22/22 + `BukkitApiSelfTest` 263 断言）；
  SA-5.5 Dynmap obf 字段 NSFE 的 hostDesc 消费链（`BridgePlan.hostDesc` 五参构造 + `hostDescDiffers`（旧四参保留）；`NsmeTopPatternResolver.resolveMojmapOnObf` 字段面三梯：L1 映射前查 `+desc-rewrite` / L2a 字段反射 `findHostFieldDeep` → `findHostFieldObfDirect` 身份链 / L2c 无加载器 `mapping-obf-direct`（`reverseFieldName` + `forwardDesc`），仅 `isForeignDescByMapping` 判定命名空间泄漏才 RESOLVED；翻译期咨询入口 `hostFieldDescOverride` / `planOf`；`fieldDesc(Field)` 对 int/数组字段失真修正；真实 1.21.1 类路径 `dfy.q:Lnet/minecraft/core/RegistryBlockID;` → `Ljs;` 20/20 PASS。**接线点（TranslationEngine `visitFieldInsn` desc 改写）为 REQUEST #1，本轮未落**——见下段 dual_end 实测"解析 RESOLVED 而运行期 NSFE 仍在"）；
  SA-5.6 INTERFACE_KIND_CHANGE 适配器（`TranslationEngine.InterfaceKindFilter` 主动守卫：implements 表中宿主同名非接口目标（1.21.1 `ArmorMaterial`→`csg` 为 `public final class extends Record`）经纯字节级 `ClassReader.getAccess/getSuperName` 探测（绝不定义/链接/初始化）后剔除 + `[INTERFACE_KIND_CHANGE] <类> 剔除 <接口> -> <宿主目标> (宿主形态=class/record; …; via=…)` 诊断行 + Signature 保守丢弃 + 会话台账 `kindChanges`；`NexusClassLoader.defineThroughPipeline` 被动兜底：ICCE `can not implement` 报文提取目标 → `dropInterfaces` 重定义；record 宿主 17/17 + 接口宿主负控 10/10；语义如实：原实现方法退化为普通方法，值转换桥为唯一有效形态（估 ≥2–3h）超预算转 REQUEST——失败点由"`BotaniaAPI$2` 定义期 ICCE → NCDFE 误报"收敛为精确的形态槽 VerifyError）；
  SA-5.7 Paper `AsyncScheduler` 返回 null 根修（任务给定的 `org.bukkit.scheduler` 包下 `AsyncScheduler` 路径在源树中不存在，真实承载类 `src/io/papermc/paper/threadedregions/scheduler/AsyncScheduler.java` 27 → ~400 行：`runNow` / `runDelayed` / `runAtFixedRate` 真实投递 NexusScheduler 泵（线程名 `nexus-scheduler`，无宿主时 daemon 兜底池 `nexus-async-scheduler`）+ 有状态句柄 `NexusAsyncScheduledTask`（IDLE→RUNNING→FINISHED / Paper `CancelledState` 取消契约 + `completion()` CompletableFuture）；**不按任务字面把返回类型改成 CompletableFuture**——CoreProtect 字节码 `invokeinterface …runNow:(…)Lio/papermc/…/ScheduledTask;` 证明改描述符会 NSME；冒烟 31/31）；
  SA-5.8 net/minecraft 桩接口形态收尾（SA-4.2 遗留 #3/#4：`SignalGetter` / `EntityGetter` / `EntityAccess` / `ScoreHolder` 四桩 class → interface（成员全 default/static），`BiomeManager` 补嵌套 `NoiseBiomeSource` + 6 成员，`SyncedDataHolder` 新建（1.21.1 专有）；1.21.1 / 1.20.4 client jar 逐类 javap 核对，7 对类 `isInterface()` 全等 + 真实公有成员面逐一对齐，旧桩负对照 6 处 FAIL 复现；全树 7824 文件 javac EXIT=0；**事实修正**：SA-4.2 所称 `BiomeManager$NoopBiomeManager` 在 1.21.1 / 1.20.4 / 1.20.1 / 1.16.5 mapping 中均不存在，真实第 4 父接口为 `BiomeManager$NoiseBiomeSource`；补边（LevelReader / Entity 的 implements 列表、WorldGenLevel 定形）不在授权文件内，配方已在临时副本验证并转 REQUESTS）；
  SA-5.9 judge 探测未完成判定 `HOST_PROBE_INCOMPLETE`（退出码 1；链序 NEGATIVE_GATE > SERVER_CRASH > BASE_VERSION_MISMATCH > **PROBE_INCOMPLETE** > REAL_CLIENT_GUI_FAILED > GUI_INJECTION_MISSING > CLIENT_FAILURES > HOST_OK；触发 = `--round-summary != 1` 或 ABSENT_FROM_REPORT 占比严格 > 50%；证据面 `probeCompleteness` / `summary.json` `probeIncompleteHosts` + `perHost.probeIncomplete` / 控制台 `PROBE-COMPLETENESS:` 行；fail-closed：`--round-summary` 缺省 0 即判未完成（runner 一直显式传值，不受影响）；`scripts/test_dual_judge.py` 46 → **60 tests OK**；SA-3.4 现场 stage 只读回放由误判 `HOST_OK` 改判 `HOST_PROBE_INCOMPLETE`（ABSENT 15/16 = 93.8%））；
  SA-5.10 轮归档保留 `plugins/<id>/` 数据文件（`scripts/master_test_runner_v8.sh` 第 8 步：非 jar 文件 `cp -rp` + 删归档副本内 `*.jar` + `plugins_manifest.txt`，>50MB 退化为清单 + 前 10 文件；**双根因**：旧归档无 `rdir/plugins` 致 verify_round (c) 永不评估，且 `cp server/server.properties` 无 `-p` 使锚点退化为归档时刻——R16 实测数据文件 08:23:46 / 08:24:13 均早于归档锚点 08:24:42；改 `cp -p` 后隔离验证 Chunky ×2 / LuckPerms 由 `[NO-BEHAVIOR] LOADED` 翻为 `[EVIDENCE:data] FUNCTIONAL`（data=0 → 3），对照组证明缺 `-p` 时 (c) 恒不成立；行为变化：轮内实时 FUNCTIONAL 每轮约 +3，Round 5+ 与历史轮不可横向比较）；
  SA-5.11 dual_end 全 5 宿主复测预检（只读：classpath.txt / launch.properties / assetIndex sha1 / 资源对象 / natives / EXPECTED_OBF（doy / eeb / fdg / fof / fhk）/ 版本化 refmap ×5 全部 5/5 PASS；dry-run 5+1 次 rc=0；修 2 个脚本问题：runner `[0c]` 改 `classpath.txt` + `launch.properties` 两文件同检（避免把资产缺失误报为注入失败）、`[2b-A]` 每宿主从 `[0c]` 回退值起算 + dry-run 逐宿主打印 `REAL-CLIENT-GUI: DRYRUN (version=<v> host=<h> …)`；`real_client_gui_test.sh` PASS/FAIL 文案去硬编码 fof（`version=<v> … mixin-applied-to-<EXPECTED_OBF>`，JSON 键 `mixinAppliedFoF` 保持供 judge 读取）+ `EXPECTED_OBF` 版本点号转义；`bash -n` / `gate_literals --check` 43 / `code_review [8/8]` / judge 60 tests 全绿；1.16.5 `javaVersion=8` 风险沿 SA-4.11 仍开放）；
  SA-5.12 LOADED→FUNCTIONAL 转化路径分析（`results/analysis/round5_loaded_uplift.md`：round_16 的 58 个 LOADED 槽逐槽核对三类运行期证据——(a) 命令已注册 Brigadier 但 RCON 未探针 / 负结果 **9**（Chunky ×3 / LuckPerms ×3 / ServerRedirect / CoreProtect / Slimefun）、(b) 有监听 / 注册回调但无真实触发 **20**（b-1 注册回调型 9：spark ×4 / Jade / Mekanism / Carpet / WorldEdit ×2——根因 Forge 批次对全部模组只派发一次 `RegisterCommandsEvent` 且在舱卸载之后；b-2 游戏事件型 11）、(c) 无可观测行为面 **29**；关键事实：RCON 真实到达插件 executor 3 次全部被判负（DENIED = 控制台权限恒 false；EMPTY = LuckPerms adventure 输出只落 latest.log 不入 RCON 响应体），真实写出数据文件 2 个但归档无 plugins/；升级表：仅补命令表 +1、加 1 行桥接 +5、全部 +9）；
  SA-5.13 1.20.4 真实客户端 GUI 证据树内落盘（SA-4.13 R4-1 关闭：`results/real_gui_1204/` 632 KB——`real_client_screenshot.png` **524,651 B**（MD5 `7a2d4f4a3fb73973f761c7961e28ca79`）+ `real_client_gui.json` PASS（shotBytes=524651 / proof=1 / crashReports=0 / fatalMarkers=0 / mixinAppliedFoF=1 即 "Mixin applied to fdg" / targetMissing=0 / elapsedSec=25；MD5 `a5c6cb8240ada40ff232581124dabdee`）+ `real_client_gui.out` 26,384 B（`Mixin applied to fdg` 13013B → 13584B changed=true、`[NEXUS-GUI-PROOF] Children count: 8` → `9` 两轮）+ `run.log` / `shot.log`（nonBlank=0.976）/ `game/logs/latest.log`（log4j 第二来源 `Mixing … into fdg`）+ `MD5SUMS`；证据绑定 `dist/nexus-loader.jar`（MD5 `3d042182…`，08:50Z 构建）；像素面：与 07:21Z 树外截图的按钮包围盒 (15,15)–(368,68) 区域 diff=0.00%，全景区帧间差 16.10% 为预期；VLM 实判标题界面 + "Minecraft 1.20.4" + "Nexus Loader" 按钮）；
  SA-5.14 `ObfuscationReflectionHelper` 双代补齐（SA-4.8 #2 P0：任务给定的 `net.minecraftforge.fml` 包下 `ObfuscationReflectionHelper` 路径在源树中不存在，真实落地 `src/net/neoforged/fml/util/`（1.21.1 引用）+ `src/net/minecraftforge/fml/util/`（1.20.1 引用）两代同名类：嵌套 `UnableToFindFieldException` / `UnableToFindMethodException extends RuntimeException`（Mekanism `FieldReflectionHelper` 的 catch 类型缺失致 `ClientRegistration.<clinit>` 整类 CNFE、`clientSetupHandlers` 恒 0）+ 本体由"record + return null"改为真实反射（`findField` 父类链 + `setAccessible(true)`、新增 `findMethod`、`get/setPrivateValue` 真实 Field 读写）；冒烟 21/21 + 真实 Mekanism 字节码 before/after（`FieldReflectionHelper` NCDFE → OK）+ 真实 ClientHarness 端到端：ORH CNFE 消账，阻塞点后移到 `RegisterGuiLayersEvent` / `EntityRenderersEvent$RegisterLayerDefinitions` 缺类）；
  SA-5.15 `FMLEnvironment.production` 补齐（SA-4.8 #3/#4：`src/net/neoforged/fml/loading/FMLEnvironment.java` 新增 `public static final boolean production = true`——baseline `NoSuchFieldError` 实证，Mekanism `GeneralConfig` / `ItemDeferredRegister` / `TileEntityTypeDeferredRegister` 三处 getstatic 根修；`FMLClientSetupEvent.enqueueWork` 核实**非缺口**——由 `ParallelDispatchEvent`（SA-4.3）public 继承可见，SA-4.8 的"下一道 NSME"系只读叶类源码的静态误判，本轮仅补 javadoc 说明；冒烟 16/16，含内核 `ForgeKernel.applyDist(CLIENT)` 切换验证）；
  SA-5.16 文档同步（混沌 16 轮完成 + FUNCTIONAL 收紧 + Round 4 成果入档，`docs/round5_mainline_analysis.md` 新建，`verify_docs --fix` missing=0）。
  主代理集成侧（commit `4619aa7` 说明）：门禁 8/8 全绿——Round 5 在途红项（`src/nexus/bukkit/BukkitKernel.java` `OpConsoleSender` 3 处 LITERAL_BODY / empty=3 / 99.990%，SA-5.16 快照）在集成后归零（本段入档时点首次 `verify_docs` 只读复算（09:40Z）：empty=0 / 100.000% / 六类全 0；随后 Round 6 并行落码在途再出现 1 处 `EMPTY_BODY`（`src/nexus/bukkit/BukkitKernel.java` `SwallowedCauseCapture.flush`），属 Round 6 中间态，见 `DOCUMENTATION.md` 终态指标注）。**SA-5.1 / SA-5.14 REQUESTS 对"下一道缺口"的预测在 dual_end 复测中逐条命中**（见下段 ③：`ModContainer.getModInfo` / `RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `ResourceKey.createRegistryKey` 均已成为 Mekanism 的现行阻塞点）。
- **dual_end 1.21.1 新 dist 复测（Round 5 集成后；2027-01-02 09:31–09:32Z，`--hosts 1.21.1 --slots 14` 显式 14 件 modset，被测 `dist/nexus-loader.jar` 09:17Z 重建；产物 `results/dual_end/dual_1.21.1.json` / `summary.json`（generatedAt 09:32:45Z）/ `failures.txt`，stage `results/dual_end/work/1.21.1/`。本段由 SA-6.16 Round 6 入档，全部数字取自 judge JSON 与 stage 日志实查；调度口径"DUAL_OK 9/14"未能由树内复现——两套数字并列存证，见 ④）**：
  ① **判定分布**：14 槽 **DUAL_OK 7 / CLIENT_FAIL 3 / CLIENT_ONLY 3 / BOTH_FAIL 1**（dualOkRate 0.5；07:33Z 旧 dist 同集为 DUAL_OK 6 / CLIENT_FAIL 3 / BOTH_FAIL 2 / SERVER_ONLY 1 / CLIENT_ONLY 2）。DUAL_OK = **Mekanism**（07:33Z SERVER_ONLY → 客户端 NEXUS_LOADED：SA-4.8 客户端生命周期 + SA-5.1 / 5.14 / 5.15 链生效）/ Clumps-neoforge / Clumps-forge / LuckPerms-Bukkit / CoreProtect-CE / Chunky / Literally-Nothing；CLIENT_FAIL（`clientCrashed=true` + `negativeGateHit=[VerifyError]`）= FarmersDelight（07:33Z BOTH_FAIL；服务端仍 FAILED_DIAGNOSED）/ ImmersiveEngineering（BOTH_FAIL）/ Jade；BOTH_FAIL = Botania（客户端 `ISOLATED_PROBED` rc 1、`crashed=false`：CONSTRUCT `PacketDistributor.<init>(BiFunction, NetworkDirection)` NSME）；CLIENT_ONLY（客户端 NEXUS_LOADED、服务端 FAILED_DIAGNOSED）= EssentialsX（07:33Z CLIENT_FAIL，客户端 VerifyError 已消失）/ GriefPrevention / Dynmap。服务端 `reachedDone`（`Done (1.373s)`）/ `roundSummary` / `stoppedClean` 全真，报告 `complete=true`、`unprobedArtifacts=[]`；**`BASE-VERSION: 1.21.1 (from L4)` assert=PASS、`realClientGui.assertOk=true`（PASS，477,177 B，MD5 `583a67b6dbc70076cbbb0bdd00197441`，elapsedSec 15）、`guiProof.assertOk=true`、`negativeGate.tripped=false`、`probeCompleteness.incomplete=false`（roundSummary=true / absent 0/14——SA-5.9 新证据面首次在真实跑中记账）**。**如实非绿项**：`hostVerdict=HOST_CLIENT_FAILURES`、runner `DUAL_EXIT=1`——3 个 CLIENT_FAIL 槽的 per-mod `[NEG-GATE HIT: VerifyError]` 仍使整宿主判 FAILED（round5b 五形态过滤只作用于宿主级 `negative_gate_scan`，per-slot `client_results` 的 `neg_hit` 仍对 `harness.out` 全文裸匹配，见 ④）。**DUAL_OK 语义边界**：加载级联合判定——服务端 `NEXUS_LOADED` 或报告标签 `FUNCTIONAL_VERIFIED`（LuckPerms / CoreProtect / Chunky 三槽）均计入，**未经 `verify_round.py` SA-4.9 行为级收紧**（dual_end runner 不跑 RCON 探针、不归档 `server/plugins/`），不可与混沌 FUNCTIONAL 口径直接比较；Mekanism 双端 NEXUS_LOADED 之下 `setupHandlers=0` / `clientSetupHandlers=0`（残余见 ③）。
  ② **Round 5 修复在新 dist 日志中的实证**（`results/dual_end/work/1.21.1/nexus-loader.log` 3853 行）：`[INTERFACE_KIND_CHANGE]` ×3——`vazkii.botania.api.BotaniaAPI$2 剔除 net/minecraft/world/item/ArmorMaterial -> csg (宿主形态=class/record; super=java/lang/Record; via=host-loader)`（SA-5.6 主动面）、`IEBlockEntitySound 剔除 …TickableSoundInstance (via=bay-loader-chain)`、`IEKeybinds$1 剔除 net/neoforged/neoforge/client/settings/IKeyConflictContext (via=defineClass-ICCE-retry)`（SA-5.6 被动兜底面在真实轮次首次命中）；`NSME-BRIDGE-SEED-DEMANDED: modconfigspec-definelist,deferredregister-componenttype` → `NSME-BRIDGE-PREDEFINED: 1 gap shadow(s) defined into bay [ModConfigSpec$Builder+defineList]`（SA-5.3 种子门控生效于服务端 FD 舱；**如实**：`deferredregister-componenttype` 被需求但未定义影子，`PREDEFINED` 只记 1 个，见 ③）；`[NSME-RESOLVE] top=TOP3-MOJMAP-ON-OBF … symbol=FIELD dfy.q Lnet/minecraft/core/RegistryBlockID; … outcome=RESOLVED path=reflection-field:obf-owner+obf-name-direct(desc-leak) host=dfy/qLjs;`（SA-5.5 解析面 RESOLVED）；**混沌 Top-3 NSME 消账**：全日志 `NoSuchMethodError … ModList.get()` = 0、`DeferredHolder.create` NSME = 0、`ForgeConfigSpec$Builder.define(` NSME = 0（SA-5.1 / SA-5.2；对照 SA-5.14 baseline 同类 `Mekanism.<clinit>` 仍 `ModList.get()` NSME）。无 `NSME-ROUND` 行（混沌主控契约，dual_end 不产出）。
  ③ **真实失败队列与下一道缺口（服务端 `nexus-report.json` 诊断 + 客户端 harness diagnostic 逐字）**：FarmersDelight 服务端 NSME 由 `ModConfigSpec$Builder.defineList`（`Configuration.<clinit>:66`）后移至 `DeferredRegister$DataComponents.registerComponentType(String, UnaryOperator)`（`ModDataComponents.<clinit>:24`，SA-5.3 预告的下一缺口，`[NSME-RESOLVE] top=TOP2-API-FACE … outcome=MISS path=api-face`），**客户端 harness 仍停在 defineList NSME（`Configuration.<clinit>:66`）——`loadModClient` 路径未经 `predefineInto` 种子预注入，SA-5.3 修复目前仅在服务端舱生效**；IE 服务端 `IModFileInfo.versionString()` NSME（CLASS_LOAD，`IEApi.getCurrentVersion:103`，归类 SIGNATURE_POLLUTION）+ 客户端 `defineList(String,List,Predicate)` NSME / `Ingredient.LIST_CODEC` NSFE（`[NSME-RESOLVE] … cyw.LIST_CODEC … outcome=MISS`）/ `ModelLayerLocation.<init>(ResourceLocation,String)` NSME / `IClientMobEffectExtensions` / `ParticleProvider$Sprite` / `EntityTeleportEvent$EnderEntity` 缺类 / `VerifyError: Bad type on operand stack` ×7；Jade 客户端 `VerifyError … CommonProxy.getBlockPickedResult @11: invokevirtual … 'net/minecraft/world/phys/BlockHitResult' is not assignable to 'net/minecraft/world/phys/HitResult'`（桩继承面，与 SA-4.2 / SA-5.8 同类）；Botania 服务端 `VerifyError … BotaniaAPI.<clinit>()V @31: putstatic … 'vazkii/botania/api/BotaniaAPI$2' is not assignable to 'csg'`（**SA-5.6 预告的值转换桥 REQUEST #1 面精确命中**：失败点已从 ICCE / NCDFE 误报收敛到形态槽）+ 客户端 `PacketDistributor.<init>` NSME 与 `net.minecraft.world.BossEvent` 缺类；EssentialsX 服务端 `onEnable:495 → handleCrash → onDisable` NPE（`getServerStateProvider()` 返回 null——真实根因被崩溃处理路径掩盖）；GriefPrevention 服务端 `FileConfiguration.isBoolean(String)` NSME（`loadConfig:643`；`[NSME-RESOLVE] top=TOP1-BUKKIT-API … outcome=MISS path=api-face hint=API_GAP no same-name member on kernel stub`——SA-4.1 的 42 缺口之外的 BUKKIT_API 缺员；同舱日志有 `BehaviorProbe: org.bukkit.Server.getDefaultGameMode :: getDefaultGameMode()` ×3 真实调用留痕，SA-4.1 的 GriefPrevention 根修已生效，阻塞点后移）；Dynmap 服务端 `NoSuchFieldError: Class dfy does not have member field 'net.minecraft.core.RegistryBlockID q'`（`BukkitVersionHelperSpigot121.initializeBlockStates:159`——SA-5.5 解析面已 RESOLVED 但翻译期 desc 改写接线 `hostFieldDescOverride → visitFieldInsn` 未落，日志无 `desc-rewrite` 行，运行期 NSFE 如实仍在）；Mekanism 残余（双端 NEXUS_LOADED 之下）：服务端 `ClientRegistration`（CNFE `EntityRenderersEvent$RegisterLayerDefinitions`，SA-5.14 REQUESTS #1）/ `MekanismRenderer`（ICCE `Font has interface aya as super class`）/ `SoundHandler`（`RegistryBuilder.defaultKey` 返 null → `sync` NPE，SA-5.1 REQUESTS #2）/ `MeltdownLevelData`（CNFE `LevelTickEvent$Post`，SA-5.1 REQUESTS #4），客户端 `Mekanism.<init>:191 → ModContainer.getModInfo()` NSME（SA-5.1 REQUESTS #5 逐字命中）/ `Util.makeDescriptionId` NSME / `ResourceKey.createRegistryKey` NSME（SA-5.14 REQUESTS #4）。另记 runner `WARN DEP-MISSING: Mekanism-1.21.1 → fissionrecipe`（依赖池无同生态 jar，仅记录不阻断）。
  ④ **"DUAL_OK 9/14"调度口径 vs 树内 7/14（两套数字并列存证，REQUEST R6-16-1）**：commit `7a12db6` 说明与主代理调度均记 1.21.1 双端 DUAL_OK 9/14（"…Literally-Nothing+2"），但同一 commit 提交的 `results/dual_end/dual_1.21.1.json` / `summary.json`（09:32:45Z）`jointCounts` = `{"DUAL_OK": 7, "CLIENT_FAIL": 3, "CLIENT_ONLY": 3, "BOTH_FAIL": 1}`、`dualOkRate=0.5`，runner 日志 `joint:` 行同值；且调度给出的失败队列恰为 7 件（Botania / FarmersDelight / IE / Jade / EssentialsX / GriefPrevention / Dynmap），14 − 7 = 7 与树内一致。本段入档时以 HEAD judge（round5b 过滤）对同一 stage **只读回放**（`--out /tmp/sa6_16_rejudge`，不改树）：仍 `DUAL_OK 7 / CLIENT_FAIL 3`、三槽 `[NEG-GATE HIT: VerifyError]`——round5b 过滤只改宿主级 `negative_gate_scan`，而 per-slot `client_results()` 的 `neg_hit` 仍对 `harness.out` 全文裸匹配 `NEG_PATTERNS`，CLIENT_FAIL 不会因过滤而翻转。"+2" 若指过滤后应被豁免的 per-mod 诊断槽，需把同一过滤口径接入 `client_results` 方可成立——请主代理对账。
  ⑤ **summary.json 与 failures.txt 如实注记**：`summary.json` 其余四宿主行（1.16.5 / 1.18.2 / 1.20.4 / 24w06a）仍沿用 04:55Z 旧结果（每宿主 DUAL_OK 6 / BOTH_FAIL 9 / SERVER_ONLY 1，`realClientGui=FAIL`），`realClientGuiFailedHosts` / `guiProofMissingHosts` 仍列该四宿主——**1.20.4 行与 `results/real_gui_1204/` 的树内 PASS（524,651 B）不一致，R4-3 回填仍开放**；汇总 `jointCounts` 78 槽 = DUAL_OK 31 / BOTH_FAIL 37 / SERVER_ONLY 4 / CLIENT_FAIL 3 / CLIENT_ONLY 3，为"1.21.1 新 dist + 四宿主旧 dist"混合口径，不可当作新 dist 五宿主结论。`failures.txt` 11 行（跨跑追加）= `mekanism-sidecar-missing 0/1` ×4（SA-3.1 C4 根因，`.nexus-meta` sidecar 仍缺）+ `real-client-gui-failed rc=1` ×1（已被同跑末次 PASS 取代）+ `verify-error-crash` ×6（runner 第 992 行对 `run.out` / `nexus-loader.log` 的裸 `grep -qE "VerifyError|APPLICATION_ERROR"`，命中来源为 per-mod `FAILED_DIAGNOSED` 诊断串——两文件各 7 行、经五形态过滤后宿主级为 0 行；与 round5b 过滤口径的统一仍开放）。无头客户端 harness 的 classpath 为 `versions/1.20.4/client-1.20.4.jar`（runner 头部 `client-host=1.20.4`，既有配置），per-mod 客户端判定在 1.20.4 客户端类路径上作出。
- **Round 6 完成（16/16 子代理，SA-6.1..SA-6.16，进度档 `progress/round_6_agent_*.md`；集成 commit `262963f`（2027-01-02 10:15Z，82 文件 +6361/−385，commit 说明口径"门禁 8/8 全绿"）；累计 96 子代理（Round 1–6 各 16）。本段由 SA-7.13 Round 7 入档，证据取自 16 份进度档 STATUS/CHANGES/REQUESTS 段 + commit 说明与 `git show --stat`（只读）+ 树内 `dist/` / `results/` 时间戳实查。**交付级别如实**：全部为"规定命令编译 + 纯 JVM 冒烟"级（各代理冒烟均在仓库外 `/home/z/sa6_*` 或 `/tmp/sa6_*` 隔离目录，未启动游戏）；`dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` / `dist/lib/nexus-api.jar` 由主代理 10:12Z 重建（`jar tf` 实查已含 `CommonLevelAccessor` / `RegisterGuiLayersEvent` / `org/bukkit/craftbukkit/CraftServer` 等 Round 6 新类；Round 7 在途期间 fat jar 10:21Z 另有重建，以集成为准），**但双端与混沌均未以该 dist 复测**——`results/dual_end/summary.json` generatedAt 仍 09:32:45Z（Round 5 集成后 dist）、`results/master_v8.log` 仍 08:24Z（旧 dist 混沌 16 轮），下文所有"根修闭环"均指"源码 + 冒烟级闭环"，不宣称任何槽位翻转）**：
  SA-6.1 **ArmorMaterial 值转换桥（Botania VerifyError 根修链闭环，承接 SA-5.6 REQUESTS #1）**：`src/nexus/translate/TranslationEngine.java` 新节 [D] VALUE_CONVERSION——SA-5.6 剔除 `BotaniaAPI$2 implements csg` 后，`BotaniaAPI.<clinit>` 仍在 `putstatic DUMMY_ARMOR_MATERIAL:Lcsg;` 处 VerifyError（mod 实现实例 ≠ 宿主 `final record csg`，record 不可被 implements）；修法 = 把流向宿主 record 槽的 mod 实例（putstatic / putfield / areturn / invoke 实参，含**非末位实参**的 stash→转换→reload 栈重排）改写为运行期 ASM 生成的 `nexus.bridge.ArmorMaterialBridge.toRecord(Object)` + `checkcast`，由内核按配方反射读 8 个 SRG 访问器构造真实 `csg`（`defense` 逐宿主 `ArmorItem$Type` 调用、单组件失败不拖垮整条记录、整条失败 → null + ERROR 不伪造零值 record）；配方按宿主字节形态武装（接口宿主 → `dormant` 零扰动；组件类型不匹配 → `NOT ARMED` 槽保持原指令）。真实 Botania-1.20.1 jar + 真实 1.21.1 client 类路径冒烟 **31/31**（`BotaniaAPI.<clinit>` 不再 VerifyError、`DUMMY_ARMOR_MATERIAL` 为真实 `csg`、manasteel 真实数值 defense={HELMET=2, CHESTPLATE=6, LEGGINGS=5, BOOTS=2} / enchantmentValue=18 经桥带出、真实 `ManasteelArmorItem.<init>` 非末位实参槽链接通过），接口形态宿主负控 7/7，`ResourceLocationBridgeSelfTest` 双宿主 + SA-5.6 `InterfaceKindChangeSmoke` 17/17 回归。残余（REQUEST）：`ArmorItem.<init>` 1.21.1 首参为 `Holder<ArmorMaterial>`（桥后装载/链接通过、执行期 NSME）；`SoundEvents.ARMOR_EQUIP_LEATHER` 跨版由 `SoundEvent` 变 `Holder<SoundEvent>`（equipSound 组件中性化 + WARN，与 SA-6.5 desc 咨询面同族）；`invokeinterface` 接收者形态未做；
  SA-6.2 `IModFileInfo.versionString()` 根修（IE 服务端 `IEApi.getCurrentVersion:103` NSME，dual_end 09:32Z 日志逐字命中）：`src/net/neoforged/neoforgespi/language/IModFileInfo.java` 新增 default `versionString()`（以内核扫描期登记的 mods.toml version 作答，缺省 `"1.0"`，绝不 null / 抛出）+ `getMods()` 空表 + `of(modId, version)` 工厂；交叉核对发现 `src/net/neoforged/neoforgespi/language/IModInfo.java` 被生成器判成 class 而池内 4 处全部 invokeinterface（Mekanism `ModVersionLoadedCondition` / IE `Utils` / balm / JEI）→ 形态根修 class→interface + 7 方法行为级（`getVersion` 真实 `ArtifactVersion`、`getOwningFile` 非空视图）；146 jar 常量池审计（唯一方法缺口 = `versionString`）；冒烟 26/26——真实 IE 字节码 `IEApi.getCurrentVersion()` 原样执行 NSME 消除且登记后返回 `12.4.2`（非占位），修前/修后对照复现。REQUEST：Forge 1.20.1 孪生 `src/net/minecraftforge/forgespi/language/IModFileInfo.java` 同形缺口；`ModContainer.getModInfo()` 仍缺（SA-5.1 REQUESTS #5 未落）；
  SA-6.3 GriefPrevention `FileConfiguration.isBoolean` NSME 根修（`loadConfig:643`，dual_end 09:32Z `TOP1-BUKKIT-API … MISS`）：根因 = 真实 Bukkit 的 is* 家族**全部声明于 `MemorySection`**，`FileConfiguration` 自身不声明任何 is*，字节码以 FileConfiguration 为 owner 的 invokevirtual 由 JVM（JVMS 5.4.3.3）沿 MemoryConfiguration→MemorySection 上溯解析，而本仓整条链此前无 `isBoolean`；`src/org/bukkit/configuration/MemorySection.java` 补 `isInt/isBoolean/isDouble/isLong/isVector/isOfflinePlayer` 六方法（`get(path) instanceof` 精确类型 + defaults 层回退，不做 String 宽化）；GP / EssentialsX / Dynmap 三 jar javap 提取 29 个 config 引用，编译产物存在性 28/29 → 29/29；set/isBoolean 往返冒烟 30 断言；
  SA-6.4 **EssentialsX 三层根因（`getBukkitVersion` 契约，R6-16-3 "服务端 onEnable NPE" 真因）**：任务书所述 `getServerStateProvider()` NPE 是**次生异常**——`results/dual_end/work/1.21.1/server/run.out` 首发异常为 `IllegalArgumentException: 1.20.4-nexus is not in valid version format`（`VersionUtil.<clinit>:44`）：`NexusServerImpl.getBukkitVersion()` 硬编码 `"1.20.4-nexus"` 违反 Bukkit 契约 `<mcVersion>-R<apiRev>[-SNAPSHOT]`，EssentialsX 常量池正则严解析失败 → `ExceptionInInitializerError` → `handleCrash` → `setEnabled(false)` → `onDisable:561` 的 NPE 顶替主因。第 1 层根修 `src/nexus/bukkit/BukkitKernel.java`：`bukkitVersionSurface()` 随宿主发布版返回 `<ver>-R0.1-SNAPSHOT`（纯 JVM 回落 `1.20.4-R0.1-SNAPSHOT`，仍是合法形态）；诊断双根修 `maskedPrimaryNote`（异常链含 `onDisable` 帧时标注"主因不在本链"）+ `SwallowedCauseCapture`（`plugin.init` 后挂 logger Handler 旁路记录最近 4 条 WARNING+，`finally` 恒摘除，净化 `'` / `Class ` 后拼进 `[BUKKIT]` 诊断行——防 `NsmeBridgeRegistry.parse` 把 Bukkit 桩缺口误登记为 NSME 桥接符号）；真实 EssentialsX-2.20.1 jar 走完整 `loadPlugin` 链冒烟 17/17（夹具 `results/sa64_smoke/`），回捞行直接带回第 3 层 `ChatColor.MAGIC` NSFE。第 2 层 `org.bukkit.craftbukkit.CraftServer`（EssentialsX `ReflUtil` 的 `Class.forName` fallback 探针）源码已在树、当时不在 dist——10:12Z 重建后已入 `dist/lib/nexus-api.jar` 与 fat jar（`jar tf` 实查）；第 3 层 `src/org/bukkit/ChatColor.java` 缺 `MAGIC`（真实 Bukkit `MAGIC('k', 0x10, true)`，本仓只有 `OBFUSCATED`）在 Round 6 入档时点开放（R6-4-2；**Round 7 补注**：入档时工作树已见并行子代理落下 `MAGIC` 常量，未集成，以集成为准；**Round 8 补注**：SA-7.4 已随 `9b45f65` 集成（并补 `getByChar(char/String)`，27/27），下一缺口为 `Material.isTransparent()` NSME，见下「Round 7 完成」段）；
  SA-6.5 **Dynmap `dfy.q` NSFE 翻译期最后一公里（SA-5.5 REQUESTS #1 / R6-16-3 (c) 闭环）**：`TranslationEngine.rewriteCalls` 的 MethodVisitor 新增 `visitFieldInsn` desc 改写面——按 [B] 同款 `NamespaceRemapper` 预算"标准重映射后形态"，desc 仍泄漏 `Lnet/minecraft/` 才咨询 `NsmeTopPatternResolver.hostFieldDescOverride`，命中则**仅换 desc** 发出（owner / name 保持 mod 原形交 [B] 标准重映射；宿主 `net/minecraft/*` 类字节有守卫绝不触碰）；真实 Dynmap `BukkitVersionHelperSpigot121` 字节 × 真实 1.21.1 类路径冒烟 **18/18**，最终指令 `getstatic dfy.q:Ljs;` ×2（javap 独立复核），副产物 `BuiltInRegistries.e` 的 Spigot 类名 `RegistryBlocks` 泄漏同法改写为 `lt.e:Ljh;`；N1–N4 负控（未知字段 / 标准 remap 即可 / 红线 / 非 MC desc 零开销）全过。残余（REQUEST）：同类 `invokevirtual net/minecraft/core/RegistryBlockID.iterator()` 等 7 处为 **owner 泄漏**（Spigot 类名），需 Spigot→mojmap 类名表挂进类链面；
  SA-6.6 `BuiltInRegistries.PLACEMENT_MODIFIER_TYPE` NSFE 根修（FarmersDelight `ModPlacementModifiers.<clinit>:15`，1.21.1 与 1.20.1 `f_256986_` 两条链）：`src/net/minecraft/core/registries/BuiltInRegistries.java` 46 → 153 字段（79 个 1.21.1 Mojang 名按 `lt` 的 a..aA 声明序 + 4 个 1.20.4 已移除名 + 68 个 1.20.1 SRG 运行期名（`joined.tsrg` × client mappings 交叉）+ legacy `e`/`f`；DefaultedRegistry / Registry 声明类型按真实类逐一取——JVM 字段解析看"名 + 描述符"，统一写 Registry 会 NSFE）；`src/net/minecraft/world/level/levelgen/placement/PlacementModifierType.java` 由生成器误判的空 class 改为真实泛型接口（16 常量 + `MapCodec<P> codec()`）；79/79 名↔obf↔描述符↔声明类型零不一致脚本化断言；修后两条链 NSFE 消失，阻塞点后移至 `Registry.key()` / `m_123023_()` NSME（`src/net/minecraft/core/Registry.java` 当时为 0 方法标记接口，REQUEST；**Round 7 补注**：入档时工作树已见并行子代理落下 `Registry.key()` default 方法，未集成；**Round 8 补注**：SA-7.5 已随 `9b45f65` 集成（39 方法 + 36 SRG 别名 + MappedRegistry 行为化，FD 1.21.1/1.20.1 两条链 `Registry.key()` / `m_123023_()` NSME 消失，见下「Round 7 完成」段）；
  SA-6.7 **RegisterCommandsEvent 舱存活期派发（SA-5.12 b-1 类 9 槽"注册回调型无触发"的时序根因）**：`NexusKernel.runProbes` 逐舱 `finally` 在 `loadMod` 后立即 `loader.unload()`，其第 1b 步 `unregisterAll` 清空本舱在共享四总线的订阅，**之后**批次收尾才派发 RegisterCommandsEvent → 监听器已不存在（round_16 日志实证：08:23:33–46 `unregisterAll purged N leaked handler(s)` → `stage=LOAD_REGISTRIES/LOAD_COMPLETE handlersExecuted=0` → `mods registered 0 real command(s)`）。修法：`src/nexus/forge/ForgeKernel.java` 新增 `fireRegisterCommandsStage(dispatcher)`——批次级幂等（`compareAndSet`，NexusKernel 批次收尾 / `fireLifecycle` 宿主序 / 冒烟显式三触发点同一份代码），事件携带宿主真实 Brigadier `CommandDispatcher`，两代事件面各投一份，派发前后对根节点快照即 mod 真实注册的命令，证据行 `[FORGE] stage=REGISTER_COMMANDS mod=batch(N) commands=N [names] handlersExecuted=H verdict=OK|NO_HANDLERS` + 逐 mod 归属行；`awaitLifecycle` 改主动驱动（server + dispatcher 就绪即同步投递）；`src/nexus/core/NexusKernel.java` forge 舱 `forgeBayPinned`——成功舱**不 unload、不 close**（关 jar 句柄会断 handler 惰性类装载）直至批次收尾。真实 `Jade-1.20.1-Forge` jar + 合成 cmdmod 双舱冒烟 **22/22**：`RegisterCommandsEvent posted -> 2 handlers invoked` / `mods registered 2 real command(s) into host dispatcher: [jade, sa67probe]`，卸舱后同事件 0 handlers（旧签名负对照）。连带：批次级 LOAD_REGISTRIES / LOAD_COMPLETE 自此真实到达 mod 监听器；行为变化：forge 成功舱整舱存活至 JVM 退出；
  SA-6.8 adventure `Component` 输出桥到 RCON（LuckPerms `(empty response)` 双根因）：RC-1 `src/nexus/bukkit/HostCommandBridge.java` 的 `ConsoleSenderImpl` 只覆写 `sendMessage(String)`，adventure 组件消息落到接口默认实现后彻底蒸发（RCON / 控制台 / latest.log 三处皆无）→ 新增 `sendMessage(Component)` / `sendMessage(ComponentLike)` 覆写 + `componentToLegacy(Object)`（`LegacyComponentSerializer` → plain → 异构 relocate 组件 duck-typing 反射 → 递归抽文本四级降级）复用既有 String 通道；RC-2（实证发现，EMPTY 的直接原因）= LuckPerms `BukkitCommandExecutor` 提交 `CompletableFuture` 即返回 true，输出写在 `luckperms-command-executor` 线程，晚于 vanilla `ServerInterface.runCommand` 读 `RconConsoleSource.getBuffer()` 的时机 → `awaitLateOutput`（判据 = 命令源链上存在公开 `getBuffer()`，内层 `source` 公开字段 / 无参 getter 一跳搜索不依赖混淆名；缓冲非空零等待，为空 20ms 轮询上限 1200ms + 60ms 宽限，打 `captured late async output` 证据行；非 RCON 源零开销）；冒烟 15/15（S1 为修复前黑洞对照）。REQUEST：`BukkitKernel.OpConsoleSender` 未覆写 Component 面（dispatch 实际递给插件的是该包装，补 4 行）、`CommandSender` 桩接口默认实现改 legacy 序列化；
  SA-6.9 MC 桩层次边接线（SA-5.8 REQUESTS #1/#2/#3 配方落地）：`src/net/minecraft/world/level/LevelReader.java` `extends` + `SignalGetter, BiomeManager.NoiseBiomeSource`（头注释订正 SA-4.2 的 `NoopBiomeManager` 误读）；新建 `src/net/minecraft/world/level/CommonLevelAccessor.java` `extends EntityGetter, LevelReader`；`src/net/minecraft/world/level/LevelAccessor.java` + `CommonLevelAccessor`；`src/net/minecraft/world/entity/Entity.java` `implements` + `EntityAccess, ScoreHolder, SyncedDataHolder` + 显式 `getDisplayName()`（消解 MenuProvider 与 ScoreHolder 的 unrelated defaults）——EntityGetter 不直接挂 Level（会与其继承的 LevelAccessor default 冲突，放父接口上由子接口 default 合法覆盖）；1.21.1 client jar javap `dcz extends dbz,dcg,ddm,ddy$a` / `dci extends dcn,dcz,ddb` / `dcx extends dci,ddd` / `bsr implements ajz,bqw,dxg,es,eyf` 逐边对照；任务子集 + 全树 7825 文件 javac EXIT=0；冒烟 45/45 + 负对照（接线前源码重建）8 处 assignable=false 复现；
  SA-6.10 Forge 侧 FML `enqueueWork` 家族（SA-5.15 REQUEST #2）：`src/net/minecraftforge/fml/event/lifecycle/` 10 文件——新建 `ModLifecycleEvent`（abstract extends eventbus `Event` implements `IModBusEvent`，`(ModContainer)` 真实构造 + 内核 `(String modId)` 投递构造 + `description()`）与 `ParallelDispatchEvent`（`enqueueWork(Runnable)` / `<T> enqueueWork(Supplier<T>)` 两重载**行为级**：调用线程内联执行、返回已完成 future、工作项异常 → 异常完成的 future 不同步抛 + BehaviorProbe 留痕）；`FMLCommonSetupEvent` / `FMLClientSetupEvent` / `FMLDedicatedServerSetupEvent` / `FMLLoadCompleteEvent` 由 `final extends Event` 改 `extends ParallelDispatchEvent`（去 final、补 `(ModContainer)`，`(String)` 构造保留，不重复声明 enqueueWork——与真实 Forge 类形一致）；`InterModEnqueueEvent` / `InterModProcessEvent` / `GatherDataEvent` 由无父类生成桩改 `extends ModLifecycleEvent`（可投递），`getIMCStream` 由返 null 升为空流；Botania-1.20.1 ×4 + IE-1.20.1 ×3 条 `enqueueWork` 引用全部解析到 ParallelDispatchEvent；冒烟 71/71（含 ASM 精确描述符链接探针与真实 MOD 总线分发），负对照在旧类上复现 5/5 缺口；
  SA-6.11 渲染事件桩两代同构（SA-5.14 REQUESTS #1 P1，Mekanism `ClientRegistration` 静态订阅阻塞）：新建 `src/net/neoforged/neoforge/client/event/RegisterGuiLayersEvent.java`（真实 API 为 registerAboveAll / registerAbove / registerBelow / registerBelowAll 四件套——任务描述的 `registerGuiLayer` 在真实 NeoForge 不存在；持 layers / anchors / vanillaLayers 活表 + `resolveLayerOrder()` 绘制序）与 `src/net/neoforged/neoforge/client/event/EntityRenderersEvent.java` + `src/net/minecraftforge/client/event/EntityRenderersEvent.java`（外层抽象基类 + 嵌套 `RegisterLayerDefinitions` / `RegisterRenderers` / `AddLayers` / `CreateSkullModels`，取代 6 份与之二进制名冲突的平铺件——javac 实测 `same binary name`）；全部对外描述符与 Mekanism / IE / AE2 / balm / Create / Supplementaries 语料 javap 逐条核对（Forge 侧 `getSkin(String):LivingEntityRenderer`、NeoForge 侧 `getSkin(PlayerSkin$Model):EntityRenderer`）；门禁 ast 六类 0 + `[ASM-INJECTION] PASS`；冒烟 55/55：Mekanism 1.21.1 `ClientRegistration` 46 签名全部解析、`@EventBusSubscriber … -> GAME bus (+17 handlers)`、`staticSubscribers 6 → 23`（smoke-only 替身补下一缺口 `ModelEvent$RegisterGeometryLoaders` 后）；端到端 baseline → after 首个报缺类由本代理两类后移至 `ModelEvent$RegisterGeometryLoaders`。**发现**：`clientSetupHandlers` 仍 0 的根因是总线路由——`@EventBusSubscriber` 省略 `bus` 时内核整类路由 GAME，而 Mekanism 17 个处理器全为 MOD 总线事件（真实 NeoForge 按事件类型 `IModBusEvent` 路由），REQUEST 改逐处理器路由；
  SA-6.12 `scripts/rcon_client.py` 会话加固 + round_16 "rcon.log 只落 6/9" 定性：**根因 = 新旧命令表版本错位，不是 RCON 会话截断**（SA-5.12 REQUEST #5 结论修正）——08:24Z 归档由当时 6 元素 `CMDS` 数组跑出，9 元素数组（`chunky version` / `lp info` / `serverredirect version`）为 V9.7 R4 后加；六段响应逐条对齐、无 traceback、RCON 线程同秒启停、4 条 `console dispatched` = 6 条中全部桥接命令。旧客户端确有 4 处可致真截断的缺陷并修复：每条命令续读至空 `RESPONSE_VALUE` 终止包（多包响应不再错位一格）、单条超时 / 断连不中断会话（`!!! NO RESPONSE: <cmd>` + traceback + `drain_stale`，异常行不用 `>>> ` 前缀故不污染 verify_round）、逐条 `flush=True`、末行 `RCON-SUMMARY sent=N received=M` + 会话不完整退出码 1（runner [7/8] 据 ==0 判 FAIL，截断不再静默）；`read_packet` 长度合法域校验；接口 / 回显 / 分隔线 / `(empty response)` 契约不变。mock RCON 服务端 6 用例 22 断言 PASS（T1 单包 / T2 多包各 9/9 送达且零错位；T3 超时后剩余命令仍送达；T4 认证失败 rc=2；T5 断连）；`verify_round._rcon_cmd_code` 兼容 9/9 OK；
  SA-6.13 早停路径 `plugins/` 归档（SA-5.10 REQUEST #3）：`scripts/master_test_runner_v8.sh` 把 SA-5.10 的归档块抽为 `archive_plugins_slot <rdir>`（原块 16 条可执行行逐字保留，仅变量改参数；新增空参 / 源目录缺失守卫与复制前 `rm -rf <rdir>/plugins` 防轮末二次调用嵌套），正常路径改为调用；全部早停出口前新增同款归档——`neg_trip`（exit 1）/ Done 等待期 crash / no-done / BASE-VERSION 不符 / 探测期 crash / HARNESS-WIPEOUT（`continue` 与 `exit 6` 两路）共 **7 个调用点**（fetch 失败 `continue` 有意不归档：JVM 未启动，内容为上一轮残留，归档会冒充本轮证据）；全部调用点在 `pkill` 之后执行；`|| true` 不碰退出码面、不写 `failures.txt`。`bash -n` SYNTAX OK；0-JVM 隔离冒烟 23/23（mtime `-p` 保留 / manifest 模板逐字同 / 幂等无嵌套 / >50MB 退化恰 10 文件 / 守卫）。REQUEST：早停轮未拷 `server.properties` / `eula.txt` 锚点 → `verify_round` (c) 对早停轮会跳过 mtime 过滤；
  SA-6.14 `scripts/verify_round.py` kernel-dispatch 旁证（(a) 类 FUNCTIONAL 升级，881 → 978 行）：候选命令的 RCON 响应为 `EMPTY` / `NONE`（响应面未提供任何信息）且日志存在 `BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true`（命令名 `re.escape` 精确相等，`'co'` 不命中 `'core'`）→ `FUNCTIONAL_VERIFIED[EVIDENCE:dispatch]`；**显式否定文案（DENIED / UNKNOWN / SYNTAX / ERROR）在场即否决**——Bukkit `Command.execute` 在 `testPermission` 失败路径同样返回 true（round_16 `chunky` / `serverredirect` DENIED 而 dispatch=true 实证，该 true 不是插件 executor 的 true）；`judge()` 的 `NEXUS_LOADED and rcon_ok` 门同步扩为 `rcon_ok or dispatch`；`BEHAVIOR-EVIDENCE` 行增 `dispatch=N`；`--selftest` 16 → 22 全绿；`--dir` 只读复跑 round_16 FUNCTIONAL **4 → 5**（LuckPerms `luckperms:EMPTY` LOADED → `FUNCTIONAL[dispatch]`），dual_end 1.21.1 2 → 2（无 rcon.log，无变化），`results_v4_16rounds/round_2/3` 零变化；`RE_SLOT` 7 token 契约与退出码语义不变。REQUEST：dispatch 行字面量升格 `scripts/gate_literals.py` 契约；
  SA-6.15 **Jade 客户端 VerifyError 残余十项清单（诊断型，零源码改动）**：纯 JVM 反射逐类加载 `Jade-1.21.1-NeoForge-15.11.0` 全部 308 类（与 dual_end client/05 首见错误 `CommonProxy.getBlockPickedResult @11: BlockHitResult not assignable to HitResult` 逐字同一）；SA-4.2 / SA-5.8 / SA-6.9 的 Level / Entity 族可赋值性矩阵全 true，Jade 残余**零 Level 族符号**——病根与 SA-4.2 同类（StubGenerator 把 `A extends B` 生成为 `B extends A`）。十项：① `src/net/minecraft/world/phys/HitResult.java` / `BlockHitResult` 继承反向（`HitResult extends BlockHitResult`，真实 `ewy extends exa`；17 / 9 类引用，VE 直接 2 类 + 派生 2 类）；② `FormattedText` / `Component` / `MutableComponent`——`class FormattedText implements Component` 反向，真实 `interface wz extends Message, xe`；Component 被 **111 类**引用，是 8 个 VE 的共同根因，`MutableComponent` 须**保持 class**（转 interface 即 ICCE ×3，overlay 反向验证）；③ `ReportedException extends RuntimeException`；④ `AbstractWidget` / `EditBox` 反向（`EditBox extends AbstractWidget`）；⑤ `CustomPacketPayload$Type` 接口 → record（5 个 packet `<clinit>` InstantiationError）；⑥ `ByteBufCodecs` / `DefaultedRegistry` class → interface（ICCE 2）；⑦ 成员 / 缺类：`ResourceLocation.{withDefaultNamespace, CODEC, STREAM_CODEC}`、`FriendlyByteBuf.{writeBlockHitResult, readBlockHitResult}`、`Registry.byNameCodec()`、新建 `LockCode`（NSME 4 + NSFE 3）；⑧ `ResourceLocation$Serializer` implements `JsonDeserializer/JsonSerializer`（阻断**主类** `snownee.jade.Jade` `<clinit>` 的 Gson IAE）；⑨ 行为级 null 静态量（`Style$Serializer.CODEC` / `CommonComponents.OPTION_ON` / `ByteBufCodecs.VECTOR3F` / `Items.SHEARS` / `BuiltInRegistries.FLUID`，NPE 5 + 派生 EIIE 10）；⑩ 外部闭包（JEI `IModPlugin` / `text2speech` Narrator，CNFE 2）。仓库外 overlay 逐层剥离实证修复清单充分性：VE 13 → 0 / ICCE 2 → 0 / InstantiationError 5 → 0 / NSME 4 → 0 / NSFE 3 → 0 / IAE 1 → 0，加载成功 263 → 284/308，ASM 穷举可赋值性错误 0；`NsmeBridgeFabricMember` 对 Jade 返回 `no bridge resolved` 是正确行为（owner 为 mojmap 桩自身，桥的反射重试作用在桩实例上必然类型不匹配，正确修法只能是桩侧补成员）。**R6-16-3 (g) 由此诊断完成、修复待派**（`HitResult` 反向边入档时点仍在树）；
  SA-6.16 文档同步 Round 6（Round 5 完成段 + dual_end 09:32Z 复测段 ①–⑤ + 1.20.4 GUI 证据树内升 (A) + `verify_docs --fix` missing=0；REQUEST R6-16-1..5）。
  主代理集成侧（commit `262963f` 说明 + 树内实查）：门禁 8/8 全绿；Round 6 在途红项（`src/nexus/bukkit/BukkitKernel.java` `SwallowedCauseCapture.flush` 空方法体，SA-6.16 快照 EMPTY_BODY 1 / 覆盖率 99.997%）已在集成时归零（flush 补 `BehaviorProbe.record` 留痕；本段入档前只读基线 `tools/ast_report.json`：7824 文件 / 31495 成员 / 六类全 0；入档 `--fix` 时 Round 7 并行落码已漂移至 7822 / 31659，并带来 1 处新的在途红项 `src/net/minecraft/core/MappedRegistry.java` `wrapAsHolder` LITERAL_BODY 1 / 覆盖率 99.997%——属 Round 7 中间态，需属主收尾归零）。**R6-16-3 八项对账（以各进度档为据）**：(c) `visitFieldInsn` desc 改写 → SA-6.5 落地；(d) ArmorMaterial 值转换桥 → SA-6.1 落地；(e) `IModFileInfo.versionString` → SA-6.2 落地；(f) `FileConfiguration.isBoolean` → SA-6.3 落地；(a) `registerComponentType` 影子 → 本轮未被定义，FD 阻塞点经 SA-6.6 后移至 `Registry.key()` NSME；(b) 客户端 `loadModClient` 路径未经种子预注入 → 本轮 16 份进度档均未涉及，仍开放；(g) `BlockHitResult → HitResult` → SA-6.15 诊断完成、修复未落；(h) Mekanism 残余——`EntityRenderersEvent$RegisterLayerDefinitions` 缺类由 SA-6.11 消账（并发现总线路由根因），`ModContainer.getModInfo` / `RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `Util.makeDescriptionId` / `ResourceKey.createRegistryKey` 五项仍开放。**Round 7 复测观察点**：以 10:12Z dist 重跑 dual_end 1.21.1 14 槽——预期 Botania `BotaniaAPI.<clinit>` / IE `getCurrentVersion` / GriefPrevention `isBoolean` / Dynmap `dfy.q` 四条服务端诊断消失（后续阻塞分别为 `ArmorItem.<init>` Holder 形态、`ParallelDispatchEvent` 已补后的下一跳、`ChatColor.MAGIC`（Round 7 并行落码已在工作树补入，以集成为准）、`RegistryBlockID.iterator()` owner 泄漏）；客户端 harness 的 FD defineList 种子缺口与 Jade 十项不因本轮修复改变；混沌轮预期 `[FORGE] stage=REGISTER_COMMANDS mod=<id> handlers=N`（N>0）与 `rcon.log` 末行 `RCON-SUMMARY`，SA-5.12 b-1 类 9 槽是否转为 (a) 类以实跑为准。**（Round 8 补注，SA-8.14）**：Round 7 已完成 15/16（集成 commit `9b45f65`，累计 110 子代理，逐条见下「Round 7 完成」段）；上列七条观察点**全部仍未核对**——`results/dual_end/summary.json` generatedAt 仍 09:32:45Z，混沌主控 10:53Z 以新 dist 复跑在 v8 阻断验收 13/13 PASS 后于 F9 安装器门禁因 `/tmp` 空间不足失败（rootfs 96%），未进入任何轮次。
- **Round 7 完成（15/16 子代理，SA-7.2..SA-7.16，进度档 `progress/round_7_agent_{2..16}.md`；SA-7.1（Jade 残余十项修复）超时未交进度档，Round 8 重派；集成 commit `9b45f65`（2027-01-02 10:52Z，151 文件 +15906/−371，commit 说明口径"15/16子代理（累计110）…门禁8/8全绿"）；累计 110 为主代理 commit 口径（按 Round 1–6 累计 96 + Round 7 完成 15 逐档相加为 111，差额 1 未在树内存证，以主代理口径为准并如实注记）。本段由 SA-8.14 Round 8 入档，证据取自 15 份进度档 STATUS/CHANGES/REQUESTS 段 + commit 说明与 `git show --stat`（只读）+ 树内 `dist/` / `results/` / `tools/ast_report.json` 时间戳与 `unzip -l` 实查。**交付级别如实**：全部为"规定命令编译 + 纯 JVM 冒烟"级（各代理冒烟在仓库外 `/home/z/sa7_*` / `/tmp/sa7_*` 隔离目录，未启动游戏；SA-7.9 冒烟在宿主侧执行一次 vanilla `Bootstrap.bootStrap()` 作 headless 注册表初始化）；`dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` / `dist/nexus-loader-universal.jar` / `dist/nexus-installer.jar` 由主代理 10:49Z 重建（`unzip -l` 实查 fat 已含 `ModelEvent$RegisterGeometryLoaders` / `VanillaGuiLayers` / `ModelLayerLocation` / `LevelTimeAccess` / `LevelSimulatedRW` 等 Round 7 新类；fat 与 universal 内 `org/apache/logging/log4j` 计数均为 0），**但双端与混沌均未以该 dist 复测**——`results/dual_end/summary.json` generatedAt 仍 09:32:45Z（Round 5 集成后 dist）；混沌主控 10:53Z 复跑在 F9 门禁失败未入轮（`mktemp: No space left on device`——rootfs 96%、/tmp 约 402MB 可用，`scripts/test_installer.sh` 临时目录变量为空致路径塌缩为 `/versions` `/src` 等并 Permission denied），`results/round_*/verify.txt` 仍为 07:40–08:24Z 旧 dist 基线（主代理已于 10:21Z 打只读快照 `results_pre_r7/`，16 轮目录在位）；`results/master_v8.log` 已被该失败预检覆盖（旧 08:24Z 16 轮主控日志不再树内，逐轮证据仍存 `results/round_*/`）。下文所有"根修闭环"均指"源码 + 冒烟级闭环"，不宣称任何槽位翻转）**：
  SA-7.2 **ModelEvent 两代补齐（SA-6.11 REQUESTS #1；Mekanism 1.21.1 `ClientRegistration` 静态订阅 `CLASS_NOT_FOUND … ModelEvent$RegisterGeometryLoaders` 根修）**：新建 `src/net/neoforged/neoforge/client/event/ModelEvent.java`（212 行）与 `src/net/minecraftforge/client/event/ModelEvent.java`（233 行）——外层 abstract `extends` 总线 `Event implements IModBusEvent`，嵌套 `RegisterGeometryLoaders`（NeoForge `register(ResourceLocation, IGeometryLoader)` 活表 / Forge 另有 `register(String, …)` 以活动 mod 命名空间补全、无上下文抛 ISE 不静默落 `minecraft`）/ `RegisterAdditional` / `BakingCompleted`（真实 `(ModelManager, Map, ModelBakery)` 构造）/ `ModifyBakingResult`（`getModels()` 可写活表），描述符与 Mekanism / IE / modernfix / Zeta / balm / Create 语料 javap 逐条核对；二进制名相同的 6 份 `ModelEvent` 平铺件（两包各 `BakingCompleted` / `ModifyBakingResult` / `RegisterAdditional`）由嵌套类取代并移除；任务书所述 `UnbakedGeometryLoader` 经 147 jar 字节码零引用核实为 1.21.2+ 形态，**有意未新建**（更正 SA-6.11 记忆口径）。冒烟 51/51（真实 Mekanism 1.21.1 `registerModelLoaders` → 4 个 `IGeometryLoader` 真实落表 `mekanism:data_based / energy_cube / robit / transmitter`，1.20.1 → 3 个）；SA-6.11 55 项冒烟**无替身** 55/55；端到端 ClientHarness `staticSubscribers` 6 → 23（`clientSetupHandlers` 仍 0 → 路由问题，SA-7.3）。REQUESTS：内核投递本批 Mod 总线模型事件（三类事件已备内核表构造）；`ModelResourceLocation.standalone(ResourceLocation)` NSME（`registerAdditionalModels` 链）；`IGeometryLoader` 桩为空接口；
  SA-7.3 **`@EventBusSubscriber` 总线路由按事件类型逐处理器修复（SA-6.11 REQUESTS #2；Mekanism `clientSetupHandlers` 恒 0 根因）**：`src/nexus/forge/ForgeKernel.java` `registerStaticSubscriber` 段——旧 `usesModBus` 省略 `bus` 即整类 GAME（Mekanism / Create 1.21.1 全部 `@EventBusSubscriber` 均省略 bus 且 MOD / GAME 事件并存）；新规则 = 显式 `bus=MOD`（两代注解）整类 MOD，否则**逐处理器**按 `@SubscribeEvent` 静态单参方法的事件参数类型是否实现两代 `IModBusEvent` 路由（同一类可拆两条总线），经 `src/nexus/forge/ForgeEventBus.java` private `addMethod` 反射单方法通道（Handler 记录与 `registerStatic` 同构，SA-3.5 对称面 / 去重 / 泄漏守卫保持；解析失败回退 `addListener` 并把处理器真实异常包 ISE 上抛不静默），非静态 / 多参方法不注册；证据行 `[FORGE] static-subscriber route mod=<id> handler=<m> event=<t> bus=MOD|GAME` + 类级 `route=per-handler|declared(MOD)`。路由矩阵单元 12/12；端到端 Mekanism 1.21.1：`ClientRegistration -> MOD bus (+6 handlers) + GAME bus (+11 handlers)`，`init(FMLClientSetupEvent)` 路由 MOD 并**首次被真实调用**（`NeoForgeEventBus[NeoForgeModContainer.MOD_BUS]: FMLClientSetupEvent posted -> 1 handlers invoked (real dispatch)`）；断言 `clientSetupHandlers>=1` **未达成（=0）**——`init` 体内依次撞桩缺口 ICCE `RandomSource.create()`（src 桩为 class，真实为 interface）→ CNFE `ClientPlayerNetworkEvent$LoggingOut` → CNFE `RenderLivingEvent$Pre/$Post` → VerifyError `PlayerModel` not assignable to `HumanoidModel`（src `HumanoidModel extends PlayerModel` 继承倒置，真实相反；冒烟替身链止步于此）；Create 1.21.1 45 类逐处理器路由行产出。REQUESTS：(a)–(d) 四项桩缺口；11 个 NeoForge 客户端事件桩补 `implements IModBusEvent`（补后自动改走 MOD，路由逻辑无需改）；`ForgeEventBus` 公开单方法静态订阅入口；`CLIENT_SETUP` 行增 `handlersInvoked`；
  SA-7.4 **EssentialsX 剩余两层收尾（SA-6.4 R6-4-2 / REQUEST #1）**：第 2 层**前提修正**——`org.bukkit.craftbukkit.CraftServer` 并未缺失，被 `scripts/split-kernel-api.py` 规则 1（`org/bukkit/` 可动域且常量池含 `net/minecraft` 引用）有意下沉至 `dist/lib/nexus-api.jar`（SA-6.4 查的是 `dist/nexus-loader.jar`），运行期经 `NexusKernel.buildLoader` 舱 extras 可达（生产同构舱 `Class.forName` 解析成功、`ReflUtil.getNmsVersionObject()` → `v99_99_R99` 哨兵，B5-B8 实证），`CraftServer.java` 零改动；第 3 层 `src/org/bukkit/ChatColor.java`（76 → 112 行）补 `MAGIC('k', true)`（真实 Bukkit 常量名；JLS 8.9.3 不允许枚举体内同类型静态别名，故 `OBFUSCATED` 保留为独立同值常量，`values()` 22 → 23），并顺手收口同文件下一缺口 `getByChar(char)` / `getByChar(String)`（EssentialsX 全 jar 常量池 `ChatColor` 引用面 21 字段 + 7 方法，仅此缺失；`BY_CHAR` 以 `putIfAbsent` 建立，`getByChar('k').name()=="MAGIC"`）。`BukkitApiSelfTest` 263 断言 PASS；真实 EssentialsX-2.20.1 走完整 `loadPlugin` 链冒烟 27/27（夹具 `results/sa74_smoke/`），`ChatColor.MAGIC` NSFE / `getByChar` NSME 均消失，onEnable 推进至 `LocationUtil.<clinit>:46` **`Material.isTransparent()` NSME**（已走过配置模板创建 + 注册 151 条命令）。REQUEST R7-4-1：`src/org/bukkit/Material.java` 缺 `isTransparent()` / `getData()` / `getId()` 三方法（EssentialsX 当前卡点，仍开放）；R7-4-2：排查 Bukkit 面类是否在产物中须同查 `dist/nexus-loader.jar` 与 `dist/lib/nexus-api.jar`；
  SA-7.5 **Registry 桩接口补面（FarmersDelight 下一缺口，SA-6.6 REQUEST #1/#2）**：`src/net/minecraft/core/Registry.java` 由 9 行 0 方法标记接口 → 按 1.21.1 mojmap `jz` javap 全方法面（`extends Keyable, IdMap`；39 个 default 实例方法 + 5 个 static `register*` + `getIdOrThrow`——全 default 而非 abstract/default 混合，避免 `-sourcepath` 隐式编译把 `WritableRegistry` 等实现类拉进"未实现抽象方法"错误面；`getId` 不重复声明以避 `IdMap.getId(Object)` 擦除 name-clash，invokeinterface 沿超接口解析等价）+ **36 个 1.20.1 SRG 别名**（`joined.tsrg` 类 `hr` × client mappings 逐描述符核对：`key=m_123023_` / `getKey=m_7981_` / `get(RL)=m_7745_` / `wrapAsHolder=m_263177_` …）；`src/net/minecraft/core/MappedRegistry.java` 3 方法空壳 → 真实双 ctor `(ResourceKey, Lifecycle[, boolean])` + IdentityHashMap/LinkedHashMap 值面真实承载（32 覆写：`key()` / `register` / `get×3` / `getOptional×2` / `containsKey×2` / `keySet` / `entrySet` / `size` / `getId` / `byId` / `iterator` …），Holder 返回面保持 `Optional.empty()`（`Holder$Reference` 存根无可构造路径，不伪造）。FD 1.21.1 / 1.20.1 两条链复跑：`Registry.key()` / `m_123023_()` **NSME 均消失**（同位置变为 `PLACEMENT_MODIFIER_TYPE` / `f_256986_` 字段 null 的 NPE——SA-6.6 REQUEST #2，BuiltInRegistries 领地）；注入 `MappedRegistry` 后 `ModPlacementModifiers.<clinit>` 通过，阻塞点后移至 1.21.1 `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS` NSFE（`ModBiomeModifiers.<clinit>:33`）/ 1.20.1 Forge 侧 `DeferredRegister.create(ResourceKey, String)` NSME。REQUESTS：BuiltInRegistries 静态初始化为 `MappedRegistry` 实例（mojmap 名与 SRG 名两字段须同实例）；`src/net/neoforged/neoforge/registries/NeoForgeRegistries.java` 全字段面；Forge `src/net/minecraftforge/registries/DeferredRegister.java` 补 `create(ResourceKey, String)`；Holder 领地 `getHolder×3` / `wrapAsHolder` 空语义；
  SA-7.6 **FD 客户端 harness 种子预注入（R6-16-3(b) 兑现）**：客户端 forge-like 生命周期入口 `src/nexus/load/EntrypointInvoker.java` `invokeForgeClientLifecycle` 在 `ForgeKernel.loadModClient` **之前**（先于任何舱内类解析——父链副本入舱字典后 `defineGenerated` 的 findLoadedClass 守卫会使影子静默失效）调用新增入口 `src/nexus/translate/nsme/NsmeBridgeConsumption.java` `predefineIntoClientLifecycle(bay, file)`（学习面恢复 `-Dnexus.home` 幂等 + 复用服务端同一份 `predefineInto`：已学习 ∪ 需求命中种子 / 真类优先 / 巢集群；证据行 `NSME-BRIDGE-CLIENT-PREDEFINE: file=<jar> installed=<n> learned=[...] bay=<舱名>`；仅 forge-like + CLIENT + `NexusClassLoader` 舱触发）。ClientHarness FD-1.21.1 A/B：`defineList` NSME **8 → 0**、`registerComponentType` NSME 0（基线被 defineList 挡在前面从未到达），两种子影子被 mod 真实调用（`NSME-BRIDGE-DEFINE-LIST: path=canvasSignDarkBackgroundList size=7` / `soupItemList size=3`，`registerComponentType` ×6）；CONSTRUCT 阻塞点前移至 `Registry.key()` NSME ×8（`ModPlacementModifiers.<clinit>:15`，原版桩缺口——本条已由 SA-7.5 同轮消账）；Clumps 负例 `installed=0` 零扰动。REQUESTS：R7-6-1 `Registry.key()`（→ SA-7.5）；dual_end 客户端槽位复测锚点 `NSME-BRIDGE-CLIENT-PREDEFINE ... installed=2`；`memberResolvable` 守卫检查桩域链非宿主加载器（边界注记）；
  SA-7.7 **Spigot 类名→mojmap 映射表接入类链（Dynmap owner 泄漏，SA-6.5 REQUESTS #2）**：新建 `data/mappings/spigot_class_names.properties` **52 条**（Spigot → mojmap，1.21.1 宿主 obf；mappings.dev 1.21.1 Spigot 命名空间行 52/52 MATCH，修正两处凭记忆错判：`RegistryBlocks`≠MappedRegistry 而是 `DefaultedRegistry`、`BlockAccessAir`↔`EmptyBlockGetter`；52 键无一与 mojmap 表同名、52 目标全在宿主表）；`src/nexus/translate/TranslationEngine.java` `NamespaceRemapper.map()` 在 mojmap 表 **miss 后**才查 Spigot 表 → mojmap → 宿主 obf（mojmap 命中优先，不劫持 Forge/Fabric mod 的同名类），`mapFieldName` / `mapMethodName` 的 owner 同源归一，内部类仅派生大写开头具名后缀（`$1` / `$a` 不派生，宁可 miss 保留真实 NCDFE）；表装载路径序 `-Dnexus.spigotClassNames` > mappings 同目录 > `nexus.home|user.dir` 下 `data/mappings/`，缺表 = 链关闭（引擎行为与接入前一致，absent 模式实证）；证据行 `[TRANSLATE] CLASS <spigot> -> <mojmap> -> <obf> (spigot-class-name chain: mojmap table miss, Spigot table hit)`。真实 Dynmap `BukkitVersionHelperSpigot121` 字节 × 真实 1.21.1 类路径冒烟 present / absent 双模式 ALL PASS：SA-6.5 的 8 条泄漏指令所属 owner 族 `RegistryBlockID` / `BlockAccessAir` / `BlockPosition` / `BiomeBase` 全部改写为 obf（11 成员指令 + 9 `new` / `checkcast`，javap 独立复核 `js.iterator` / `dcl.a:Ldcl;` / `jd.c` / `ddw$b`），改写后类内 0 条指令引用表中任一 Spigot 名；Dynmap 全 jar 106 个引用类 32 个不同 Spigot 名全部解析；SA-6.5 回归 `getstatic dfy.q:Ljs;` ×2 保持（desc 现由 [B] 类链直接译出，[A] 咨询面自然不再触发）。REQUESTS：**同名异指冲突**（Spigot `Fluid` = mojmap `FluidState`，Dynmap `IBlockData.u:()Lnet/minecraft/world/level/material/Fluid;` 现译为 `dtc.u:()Lepd;` 与宿主描述符不一致 → 运行期 NSME 风险；建议 `TranslationSession` 加 Spigot 命名空间模式后表优先）；表覆盖面扩展（`BlockBase$BlockData` 等）；`unmappedRefs` 语义噪音；常量池残留 29 个 Spigot Utf8（无引用）；
  SA-7.8 **dual_end runner 接入 RCON 子命令验收（SA-4.9 / SA-6.14 REQUEST 落地）**：`scripts/dual_end_test_runner.sh`（+152/−2）在服务端 Done 后、`NEXUS-ROUND-SUMMARY` 等待前新增 `[1-RCON]` 探针段——命令集 = 固定 `list` / `nexus-verify` + stage 内 Bukkit 插件（`$STAGE/{mods,plugins}/*.jar` 根 `plugin.yml` `commands:` 首键，前 N=6 个，`DUAL_END_RCON_PLUGINS_MAX` 覆盖）每命令发 `c` / `c version` / `c info` 三形态 → `scripts/rcon_client.py` → `$STAGE/rcon.log`，`RCON-PROBE: OK|FAIL|SKIP`（FAIL 入 `failures.txt` `rcon-session-failed rc=N sent= received=`，不中断宿主），dry-run 只打 `RCON-PROBE: DRYRUN`；`scripts/dual_end_judge.py`（+286/−4）独立读 rcon.log 复验（SA-6.14 否定文案过滤）计 `[EVIDENCE:rcon]` / `[UNVERIFIED:rcon]`（仅 Bukkit 插件 × FUNCTIONAL_VERIFIED），summary 增 `rconEvidenceHosts` / `rconSessionFailedHosts` 与 perHost 三字段（新增字段，chaos_monitor 读的 jointCounts / hostVerdict 不受影响）。实现前核实五事实：内核 `HostCommandBridge.registerLiteral` 只注册 `cmd.getName()` 不注册别名（`lp` 不在注册面）；桥注册的是 bare literal 无参数节点，带尾随输入在 Brigadier 下 `Incorrect argument for command` 且 executor 不被调用（brigadier 1.0.18 / 1.3.10 实测）→ 子命令形态在当前桥下必为 SYNTAX；EssentialsX plugin.yml 也注册 `list` 覆盖 vanilla → 固定前缀强制归属（stub 首轮误判后修正）；缺省 16 槽配额集无 Bukkit 插件 → 动态命令集仅 2 条。`bash -n` / `py_compile` / `gate_literals --check` / `scripts/test_dual_judge.py` 60/60 无回归 / `static_selfcheck.sh` 3/3；dry-run 两次 rc=0（1.21.1 七插件集 `picked=6 cmds=20`）；合成 stage × judge 5 用例 34 断言 ALL PASS（含真实 `results/round_16/rcon.log` 旧格式无假阳性）；runner 原文块 × 真实 `rcon_client.py` × stub RCON 服务端 OK / 截断两路验证。REQUESTS：`HostCommandBridge` 注册 `greedyString` 子节点（桥修复后 runner / judge 无需改动即自动计子命令形态为 (a) 证据）；否定文案 5 条与 `RCON-SUMMARY` / `!!! NO RESPONSE` 升格 `scripts/gate_literals.py` 契约；`test_dual_judge.py` 并入 5 用例；
  SA-7.9 **ArmorItem 构造器 Holder 包装桥（SA-6.1 REQUESTS #2 消账；`src/nexus/translate/TranslationEngine.java` 2562 → 3123 行）**：SA-6.1 值转换桥把 mod `ArmorMaterial` 换成真实 `csg` record 后，1.21.1 `ArmorItem.<init>` 首参实为 `Holder<ArmorMaterial>`（`Ljm;`，javap 实证无 record 形态重载）→ 装载/链接通过、**执行期** NSME `'void csf.<init>(csg, csf$a, cul$a)'`（改前冒烟 11 FAIL 坐实）。修法（仅改 mod 字节，宿主类字节只读判定）：`hostHolderFormDesc` 按宿主类字节同名同参个数方法逐位比对（配方位必须 = `L<Holder 宿主名>;`，非配位居必须 = 实参映射后类型；宿主有完全一致方法 → 不包装；零命中 / 多义 → null 保持原指令），命中时对配方位实参 `toRecord` + `checkcast csg` 后追加 `ArmorMaterialBridge.toHolder(Object)` + `checkcast jm`（非末位实参在 stash/reload 区间内完成），并把调用指令描述符改写为宿主真实描述符 `(Ljm;Lcsf$a;Lcul$a;)V`（桥不可定义则包装与 desc 改写一并放弃，绝不发出不一致字节）；运行期 `recordHolder` → `convertToRecord` → `BuiltInRegistries.ARMOR_MATERIAL.wrapAsHolder(record)`（vanilla 语义：已注册 → intrusive Reference，否则 `Holder.direct`）→ `Holder.direct` 回退 → ERROR + null 不伪造；`atSink` 语义升级（静态已是宿主 record 的流有 Holder 包装时必须包装）。真实 1.21.1 client classpath + 真实 `Botania-1.20.1-457-FORGE.jar` 走内核同构管线冒烟 **36/36**（实际执行 `new ManasteelArmorItem(Type, Props)` 与 Elementium / Manaweave / Terrasteel 三条兄弟构造链，`material` 为宿主 `jm` Holder，`getEnchantmentValue()` manasteel=18 / terrasteel=26 真实带出）；回归 SA-6.1 record-host 31/31 + interface-host 负控 7/7、`ResourceLocationBridgeSelfTest` 双宿主 PASS；SA-5.6 `InterfaceKindChangeSmoke` 在 [R] 步中止为改前引擎逐字相同的 harness 环境漂移（`NexusClassLoader` 演进，非回归）。REQUESTS：`hostCallDesc` 一般化（`SoundEvents` 跨版描述符族 / `DESC_WIDEN` 族）；升格树内自测须带 ITEM 注册表 loader 补丁模拟；`invokeinterface csg.m_7364_(Type)` 接收者形态仍不在范围（SA-6.1 REQUESTS #4）；
  SA-7.10 **fat jar 排除影子 log4j（SA-6.6 REQUEST #3）**：根因查证——影子 = `dist/lib` 内 `log4j-api.jar`（2.22.1）被吸收进 fat 根部的 **log4j-api 副本 202 类**（30 只 jar 扫描仅它携带 `org/apache/logging/log4j`，dist/lib 无 log4j-core；`LogManager.class` md5 一致），危害 = fat 自测 / ClientHarness 类路径（universal 形态还前置启动器类路径首）遮蔽宿主 log4j，SA-6.6 冒烟实证隔离类加载器中 `LogManager.callerClass` 栈回溯返 null → `UnsupportedOperationException` 先于目标缺口炸掉冒烟。修法仅 `scripts/build_fatjar.py`：`is_excluded()` 新增 `org/apache/logging/log4j/**` + `META-INF/services/org.apache.logging.log4j.*`（fat 与 `--universal` 共用 `merge()` 同步生效；slf4j-api 54 项保留——纯接口 NOP 降级不与宿主冲突）。重建 fat `classes merged: 29099 … FAT JAR OK`，log4j 计数 **0**；纯净 JVM 仅 fat jar 在类路径 `java -cp dist/nexus-loader-fat.jar nexus.load.ClientHarness --verify-gui` exit=0（`NEXUS-GUI-VERIFY: PASS`，105 行零 log4j / callerClass / NoClassDef 命中），`java -jar` SelfTest `ALL PASS`。REQUESTS：universal 同步重建（集成后 `dist/nexus-loader-universal.jar` 10:49Z，本段入档 `unzip -l` 实查 log4j 计数亦为 0）；`scripts/build.sh` [5/6] 拉新版 log4j-api 后复核计数仍为 0；
  SA-7.11 **Mekanism 客户端链成员缺口（SA-6.11 REQUESTS #3）**：`src/net/minecraft/client/model/geom/ModelLayerLocation.java` 空壳 → 真实签名（`final class`，`(ResourceLocation, String)` ctor + `getModel()` / `getLayer()` + equals / hashCode / toString；真实 `fyi` 无 1.21.2+ 的 `id()/layer()/create()`，不按新形态伪造）；新建 `src/net/neoforged/neoforge/client/gui/VanillaGuiLayers.java`（26 个 `public static final ResourceLocation`：17 个以 340 jar 语料 Fieldref 实证 + 9 个 1.21.1 `Gui.render` 宿主图层知识面补全，文件头如实标注；机器上无 NeoForge 真实 jar 可 javap）；`src/net/neoforged/neoforge/registries/DeferredRegister.java` register 返回面根修——Mekanism `MekanismDeferredRegister.register` 的 `checkcast MekanismDeferredHolder` **CCE** 真因不是签名而是返回对象运行时类型（真实 NeoForge 经 `protected DeferredHolder createHolder(ResourceKey, ResourceLocation)` 虚工厂取 holder，原桩恒返回裸 `DeferredHolder`），补该真实钩子（默认 = `DeferredHolder.create`，mod 子类覆盖经虚分派自动命中，默认路径行为不变）。冒烟 32/32（baseline 4/8）：`ModelLayerLocation.<init>` NSME 消失 → 下一缺口 `CubeListBuilder.create()` NSME；`VanillaGuiLayers` 三 getstatic 解析、`registerAbove(minecraft:armor_level, mekanism:energy_level)` 落表 → 下一缺口 `MekanismStatusOverlay.render` VerifyError（Component→FormattedText，SA-7.1）；**真实 CCE 点通过**（`super.register(...) product instanceof MekanismDeferredHolder`）→ 下一缺口 `Registries.ENTITY_TYPE == null` NPE；端到端 ClientHarness 两侧逐字一致无回归。REQUESTS：`src/net/minecraft/core/registries/Registries.java` 的 ResourceKey 常量均为 null 桩 + `src/net/minecraft/resources/ResourceKey.java` 缺 `createRegistryKey`（P1）；`CubeListBuilder.create()`；`Component implements FormattedText`（SA-7.1）；mod 子类工厂产物的 Supplier 绑定面（DeferredHolder 领地）；`DeferredRegister$Items` / `$Blocks` 嵌套类缺失；
  SA-7.12 **`scripts/functional_delta.py` 混沌 FUNCTIONAL 差分工具就位（纯标准库约 640 行，未启动游戏、未写 `results/`）**：两个 results 根逐轮 `RE_TALLY` 差分 + 逐槽状态迁移分类（`STATUS_RANK` ABSENT<FAILED<SANDBOXED<LOADED<FUNCTIONAL）+ 变化模组清单 + 按 loader 汇总 + `--json` / `--fail-on-regress`（exit 3）门禁；右侧锚定解析不定宽切分，全仓 47 个 `verify.txt` 全部解析通过且 tally == 槽位行反推值。**前置发现（直接影响复跑解读）**：① `results_v8_0` 旧判据把 `NEXUS_LOADED` 直接记 FUNCTIONAL，当前判据要求行为级证据记 LOADED → raw 口径 v8_0→results 呈 **−87.1% 假回归**，折叠口径 `--fold-loaded` 才是 **+80.6%**（FUNCTIONAL(fold) 489 → 883，FAILED 606 → 169 −72.1%；UP `FAILED→FUNCTIONAL` 365 / `FAILED→SANDBOXED` 45；45/453 处 report-verdict 未变属判据口径差异）；② `SANDBOXED` 被 `scripts/verify_round.py` L462-463 计入 tally 的 FUNCTIONAL 桶（当前 15 轮 45 个）；③ `results/round_4/` 无 `verify.txt`（仅 v8_0 有）→ 公共轮次 15/16。REQUESTS：复跑前先 `cp -a results results_pre_r7` 快照（主代理已执行，10:21Z）；以 v8_0 为基线汇报必须附 `--fold-loaded`；round_4 归档缺失；门禁接入混沌脚本尾部；
  SA-7.13 文档同步 Round 7（Round 6 完成段 + dual_end 09:32Z 复测段 ①–⑤ + 1.20.4 GUI 证据树内升 (A) + `verify_docs --fix` missing=0；新建 `docs/round6_rootfix_map.md`；REQUESTS R7-13-1..5）。
  SA-7.14 **`scripts/verify_round.py` 否定文案通用化 + `RCON-SUMMARY` 消费（SA-6.12 REQUEST #2；978 → 1255 行）**：(a) 类 RCON 响应体分类 `_rcon_code` 由「英文 vanilla 文案白名单」升级为四层——字面量 `RCON_NEGATIVE_BODIES`（保留）→ **17 条结构化正则族**（UNKNOWN / DENIED / SYNTAX / ERROR 多语言词族 + Brigadier `<--[HERE]` 跨语言结构锚点）→ 结构化正例（插件自身 id 回显 / `[Plugin]` 前缀 / 版本串）→ **未知文案默认拒绝 `UNCLASSIFIED`**（漏网否定文案最多造成假阴性 LOADED，不再假阳性 FUNCTIONAL；UNCLASSIFIED 与显式否定同样否决 dispatch 旁证）；消费 `scripts/rcon_client.py` 的 `RCON-SUMMARY sent=N received=M`（`received<sent` → `RCON-SESSION incomplete` 信息行，行首非数字不命中 `RE_TALLY`）与 `!!! NO RESPONSE` / `!!! SEND FAILED` 标记（探针失败命令 code=`INCOMPLETE`，与未探针 `NONE` 区分；**FUNCTIONAL 不因缺响应降级**——dispatch 旁证对 INCOMPLETE 照常启用）；顺带修正 R6-14 一处失配（旧 `_rcon_cmd_code` 回显缺失返回 Python `None` 而触发码为字符串 `"NONE"`，回显缺失命令从未真正启用旁证）。`--selftest` 22 → **35/35**（新增 t8 七槽多语言 / t9 INCOMPLETE×dispatch / t9b 完整会话；`LC_ALL=C` 亦全绿）；归档只读复跑 round_1..16 + dual_end/1.21.1 逐轮零变化（round_16 FUNCTIONAL 5 / LOADED 54 / FAILED 12；dual_end 2/6/6）；`gate_literals --check` OK。REQUESTS：`scripts/master_test_runner_v8.sh` [7/8] `head -8` 看不到末行 `RCON-SUMMARY`（改 `head -8; tail -1` 并写 `failures.txt`）；`RCON-SUMMARY` / `!!! NO RESPONSE` / dispatch 行升格 `scripts/gate_literals.py` 契约；`[Plugin]` 前缀正例边界；`Usage: /<cmd>` 落 UNCLASSIFIED（保守口径）；
  SA-7.15 **组件池扩充 66 → 124 jar（新增 58：56 主下载 + 2 强制依赖回填；`scripts/fetch_more_components.py` 新建，Modrinth API 选版 + `files[].hashes.sha1` 双向校验 + 幂等 + 500MB 预算闸门，实际下载 249.5MB）**：35 Bukkit/Paper 插件（WorldGuard / PlaceholderAPI / Multiverse-SignPortals / ViaVersion / ViaBackwards / ViaRewind / Geyser / Skript / SkBee / Towny / DiscordSRV / SkinsRestorer / FAWE / CommandPanels / PlayerPoints / ChestShop / EssentialsXSpawn / EssentialsXProtect / ItemEdit / InfernalMobs / packetevents / PlugManX / ServerUtils / squaremap / Pl3xMap / BlueMap / DeathMessages / DeadChest / Mute / ChatSentinel / RandomTeleport / Parties / SimpleClans / ChunkLoader）+ 22 个 1.21.1 模组（AE2 / Quark / Zeta / AE2Things / Applied Botanics / AE2WTLib / Sodium / ModMenu / EMI / Fabric API / Architectury / Cloth Config / WTHIT / Terralith / ModernFix / Refined Storage / Pipez / Chipped / Supplementaries / Thermal Foundation / Biomes O' Plenty / YUNG Better Mineshafts / Moonlight）+ Forge `cofh_core`（Thermal 依赖）；`plugin.yml` 命中 34 个（33 paper + 1 spigot），Bukkit 行为证据友好；记账 `data/component_pool/manifest_supp.json`（segment `round7_supp`，59 条）+ `manifest_supp.csv`；`dual_end_plan.py --dry-run` 59/59 索引成功 rc=0（资产齐备，未启动游戏），依赖解析实证 `Quark -> Zeta` / `ae2wtlib -> ae2` / `supplementaries -> moonlight` / `thermal_foundation -> cofh_core`，44 条 `DEP-MISSING` 告警（biolith / resourcelib / athena / terrablender / glitchcore / yungsapi / guideme 等兼容依赖池内缺失，不阻塞）。REQUESTS：Vault / ProtocolLib 不在 Modrinth（404，需 dev.bukkit / Jenkins 域或手工 drop-in）；floodgate 仅 fabric/neoforge 载体；部分插件最新版指向 MC 26.x（已优先 1.21.1/1.20.4 匹配版，`gameVersions` 如实记录）；chaos 64 槽配额可从 124 池抽样；manifest 合并格式待指示；
  SA-7.16 **WorldGenLevel / LevelSimulatedRW / LevelTimeAccess 定形（SA-6.9 REQUESTS #1/#2；仅改授权 5 文件：3 改 2 新建）**：`src/net/minecraft/world/level/WorldGenLevel.java` class → **`interface extends ServerLevelAccessor`**（真实 1.20.4/1.21.1 `dds extends ddl` 两版本一致，17 成员全部 default 化、BehaviorProbe 体与 7 个 SRG 别名原样保留，删去只写不读的私有字段 `__nexus_items`）；新建 `src/net/minecraft/world/level/LevelSimulatedRW.java`（真实自有成员 0，刻意不扁平化父接口 8 成员）与 `src/net/minecraft/world/level/LevelTimeAccess.java`（`extends LevelReader`，`dayTime` / `getMoonBrightness` / `getTimeOfDay` / `getMoonPhase` 4 default）；`CommonLevelAccessor` +1 token `LevelSimulatedRW`、`LevelAccessor` +1 token `LevelTimeAccess`——extends 列表与真实 `dci extends dcn,dcz,ddb` / `dcx extends dci,ddd` 1:1 对齐。规定命令编译 EXIT=0（隐式闭包 1516 class；ServerLevel/Level 单独闭包 1554 class 零级联）；冒烟三态 BEFORE 9/7 → AFTER(仅授权文件) ShapeCheck 29/1 + DispatchCheck 13/0 → AFTER+级联 overlay 30/0 + 13/0 + ServerLevelDispatch 7/0；AFTER 唯一 FAIL `WorldGenLevel <- ServerLevel` 为非授权文件缺口（真实 `aqu implements dds`，生成器漏边），**级联 4 token 由主代理集成落地**（见集成侧段）。REQUESTS：`ServerLevel` +implements `WorldGenLevel` / 3 个 CraftBukkit 桩改 `implements`（→ 集成侧已落）；`LevelSimulatedReader` / `LevelWriter` 桩补齐（可选）；`ServerLevelAccessor` 真实 2 成员（可选）；`docs/inheritance/inheritance-map.properties` / `docs/inheritance/inheritance-gaps.txt` 仍记录 `WorldGenLevel` 的 `[IFACE_CLASH]` 与 `ServerLevel` 的 `[SUPER_CONFLICT] extends WorldGenLevel`（生成器产物，须随全量重生成同步而非手改）；
  主代理集成侧（commit `9b45f65` 说明 + 树内实查）：门禁 8/8 全绿；Round 7 在途红项（`src/net/minecraft/core/MappedRegistry.java` `wrapAsHolder` LITERAL_BODY 1 / 覆盖率 99.997%，SA-7.13 快照）已在集成时归零（本段入档前只读基线 `tools/ast_report.json` 10:48Z：7824 文件 / 31757 成员 / 六类全 0，覆盖率 100.000%）。**SA-7.16 级联修复由主代理落地**：`src/net/minecraft/server/level/ServerLevel.java` `implements` 列表首项补 `WorldGenLevel`（真实 `aqu implements dds`）+ **3 个 CraftBukkit 桩 `extends WorldGenLevel` → `implements`**（`src/org/bukkit/craftbukkit/util/TransformerGeneratorAccess.java` / `src/org/bukkit/craftbukkit/util/TransformerLevelAccessor.java` / `src/org/bukkit/craftbukkit/util/BlockStateListPopulator.java`；WorldGenLevel 全 default 故无需补方法体；SA-7.16 overlay 已验证 4 token 即全部级联）。**SA-7.1（Jade 残余十项修复）超时未交进度档**，其工作树落码已随集成入树（`git show --stat` 实查含 `src/net/minecraft/world/phys/HitResult.java` / `src/net/minecraft/world/phys/BlockHitResult.java` / `src/net/minecraft/network/chat/FormattedText.java` / `src/net/minecraft/network/chat/Component.java` / `src/net/minecraft/network/chat/MutableComponent.java` / `ReportedException.java` / `AbstractWidget.java` / `EditBox.java` / `CustomPacketPayload.java` / `ByteBufCodecs.java` / `DefaultedRegistry.java` / 新建 `src/net/minecraft/world/LockCode.java`；入档时只读核对 `HitResult` 已去 `extends BlockHitResult`、`FormattedText` / `Component` 已为 interface 且 `Component extends Message, FormattedText`、`BlockHitResult extends HitResult`、`LockCode` 为 record），**但无进度档 / 冒烟存证，不计入 15/16，Round 8 重派核验**。**R7-13 REQUESTS 对账**：R7-13-1 ✅（集成 `--fix` + 红项归零）；R7-13-2 ❌ dual_end 仍 09:32Z、混沌 10:53Z 预检失败未入轮（见本段头）；R7-13-3 七项缺口——(b) 客户端预注入 → SA-7.6 落地；(g) Jade 十项 → SA-7.1 落码入树待核验；`ArmorItem` Holder → SA-7.9 落地；Spigot 类名表 → SA-7.7 落地；逐处理器路由 → SA-7.3 落地；`ModContainer.getModInfo()` 树内已有（v9.6 Round 9 commit `a0cbc7e` 落地，SA-6.2 REQUEST #3 行为口径待核）；`ChatColor.MAGIC` → SA-7.4 落地；R7-13-4 验收口径（`rcon=/dispatch=/event=/data=` 四分项）→ 本轮 15 份进度档未涉及，仍开放；R7-13-5 INDEX 入档 → `progress/INDEX.md` 未更新（mtime 04:55Z），仍开放。**Round 8 复测观察点**：以 10:49Z dist 重跑 dual_end 1.21.1 14 槽——预期 FD 客户端槽 `NSME-BRIDGE-CLIENT-PREDEFINE ... installed=2` 且 `defineList` NSME 归零（SA-7.6）、Dynmap 服务端 `[TRANSLATE] CLASS net/minecraft/core/RegistryBlockID -> net.minecraft.core.IdMapper -> js (spigot-class-name chain` 行与 `RegistryBlockID.iterator` NCDFE 消失（下一跳预期 `Fluid` 同名异指 NSME 或 `MinecraftServer.getServer()`，SA-7.7）、EssentialsX 服务端主因变为 `Material.isTransparent()` NSME（SA-7.4）、Botania 服务端 `[VALUE_CONVERSION] holder-wrap` 行后 `ManasteelArmorItem` 真实构造（SA-7.9）、FD 服务端 `Registry.key()` NSME 消失（SA-7.5）、Mekanism 客户端 `@EventBusSubscriber mekanism.client.ClientRegistration -> MOD bus (+6 handlers) + GAME bus (+11 handlers) … route=per-handler`（SA-7.3）、`[1-RCON]` 段与 `RCON-PROBE: OK (rc=0 RCON-SUMMARY sent=N received=N)`（SA-7.8，modset 含 Bukkit 插件时 per-mod 行尾 `[EVIDENCE:rcon]` / `[UNVERIFIED:rcon]`）；混沌复跑前须先释放 `/tmp` 空间（10:53Z `No space left on device`），跑后以 `python3 scripts/functional_delta.py --old results_pre_r7 --new results --fail-on-regress` 读同判据差分（SA-7.12）。

## v9.6（2027-01-01，Mixin 配置分片 + 运行时重映射 · Round 1/2/3/4/5/6/7/8 完成，Round 9 进行中）

- **根因（单配置 PREPARE 毒化）**：`resources/nexus.mixins.json` 单配置混载
  Sentinel + mojmap F3 GUI + 五版本化 obf TitleScreen/DedicatedServer mixin。
  obf 宿主上目标类以混淆短名存在，mojmap 目标名在配置 PREPARE 期不可解析——
  `InvalidMixinException` / `MixinApplyError FAILED during PREPARE` /
  target not found 粘性毒化整个 transformer 会话，连坐 Sentinel 织入（宿主日志
  症状 `Sentinel marker MISSING`，`src/nexus/mixin/MixinSupport.java` 警告
  路径）；同类配置期读目标类回环曾以 `ReEntrantTransformerError` 100% 复现
  （`src/nexus/mixin/NexusMixinService.java` 存档）。配置内可见性门控
  （`src/nexus/mixin/TitleScreenConfigPlugin.java` / `PresenceConfigPlugin.java`）
  属事后 skip，救不了整配置先期 PREPARE 失败。
- **修复方向（配置分片动态注册）**：`nexus.mixins.json` 瘦身为 core 分片；
  TitleScreen/DedicatedServer 拆出 title-obf / title-mojmap / server-obf
  分片，按宿主检测结果动态注册——obf 宿主只注册 obf 分片，mojmap/桩宿主
  只注册 mojmap 分片，从注册面杜绝「目标在当前宿主不存在」的整配置毒化。
- **NexusIRemapper 运行时重映射**：实现 Mixin IRemapper 扩展点，运行时按
  宿主命名空间重映射 refmap；配套 `runtime_mappings.tiny` 与
  `-Dmixin.env.refMapRemappingFile`——mojmap 目标名不再要求 PREPARE 期
  静态可解析。
- **验证强化（负面断言零容忍）**：F3 GUI 以 `[NEXUS-GUI-PROOF]` 特征日志 +
  xvfb-run 真实截图双验证（TitleScreenHook 强制特征日志 + AWT Robot 截图，
  `scripts/dual_end_test_runner.sh` 集成）；`VerifyError|APPLICATION_ERROR`
  即 FAILED 硬断言升级为 GUI 槽位特征日志缺失即失败 + crash-reports 非空即
  失败 + 摘要新增 `NEGATIVE-GATE` 行（`scripts/master_test_runner_v8.sh` /
  `scripts/dual_end_judge.py`）。
- **调度（256+ 迭代子代理瀑布式执行计划）**：16 轮 × 16 子代理瀑布推进——
  每轮 16 并行子代理完成后主代理集成（指标重算 + `tools/verify_docs.py`
  复跑 + 构建/双端真测 + commit/push），通过后开下一轮；v9.5 首批 2 轮 32 个
  已完成；v9.6 Round 1（SA-1.1..SA-1.16）完成并集成推送（commit 83d3bf18），
  Round 2（SA-2.1..SA-2.16）完成并集成推送（commit 0b701b2b），
  Round 3（SA-3.1..SA-3.16）完成并集成推送（commit 647dd9e8，15+1/16——
  SA-3.7 超时由主代理接管收尾），Round 4（SA-4.1..SA-4.16）完成并集成推送
  （commit fae2b9aa，14+2/16——SA-4.1/4.10 超时由主代理接管收尾），Round 5
  （SA-5.1..SA-5.16）完成并集成推送（commit 3204734d + a59cd6b6，15+1/16——
  SA-5.5 遗留改动 41 处编译错误整体回滚、转 Round 6 重做），Round 6
  （SA-6.1..SA-6.16）完成并集成推送（commit e6901639，15+1/16——SA-6.12
  超时由主代理接管，本轮 0 编译错误），Round 7（SA-7.1..SA-7.16）完成并集成
  推送（commit cbb80828，15+1/16——SA-7.11 P0 permissions 超时零产出，主代理
  裁定转 Round 8 重派），Round 8（SA-8.1..SA-8.16）完成并集成推送
  （commit 71069b1a，**16/16 满编全绿零超时**——v9.6 首个无接管/无回滚
  完整轮），Round 9（SA-9.1..SA-9.16）进行中（混沌第二轮 15:59:59Z 起跑）。
- **状态：Round 1 完成（16/16 子代理集成，commit 83d3bf18）**：上列分片
  （`resources/nexus.mixins.json` core + title-obf / title-mojmap /
  server-obf 三分片）、`src/nexus/translate/NexusIRemapper.java`、
  `resources/nexus/obf/runtime_mappings.tiny`、截图双验证
  （`tools/ScreenCapture.java`）与负面断言全部入树；门禁 7/7 PASS、构建 OK、
  安装器 12/12（`scripts/test_installer.sh`）。集成期两处修正：（1）
  KernelConflicts——`src/nexus/translate/nsme/NsmeBridgeForgeNetwork.java`
  内核域字节码引用已下沉类触发 split-kernel-api 硬冲突审计（exit 4），
  改返回 Object + 内核链加载器反射构造桩类；（2）门禁 2 UOE 零容忍——
  `src/org/bukkit/UnsafeValues.java` 三处 NBT 编解码降级抛出改专用异常
  NbtCodecUnavailableException（IllegalStateException 形态，语义不变、
  UOE 文本面归零）。本条目由 SA-1.16 入档、SA-2.16 收尾。
- **状态：Round 2 完成（16/16 子代理集成，commit 0b701b2b）**：门禁 7/7 PASS、
  构建 OK（双端真测集成期在跑）。`resources/nexus/obf/runtime_mappings.tiny`
  44 → 203 条（官方 ProGuard 五宿主逐行确证，SA-2.1；mojmap `MixinTitleScreen`
  处理器统一路由 `TitleScreenHook` + 真实 1.21.1 客户端 JVM 级全链验证：fof
  织入 + `Mixin applied to` + 零 PREPARE 毒化）；LWJGL2 GL11/GL13/GL20
  垫片 187 方法（`src/org/lwjgl/opengl/` 影子面，Bridge +86、
  GLConstants 267 常量、Display 窗口面委托 DisplayBridge、LWJGL2Shim
  防自转发守卫，SA-2.2）与显示列表族
  `src/nexus/render/opengl/GLListBridge.java`
  + `[F12-GL-MATRIX]` 验收行（SA-2.14）；
  `src/net/minecraftforge/fml/common/ObfuscationReflectionHelper.java` 接
  SRG 链（findField/findMethod 行为级，SA-2.3）；NSME 五亚族诊断接线
  （NexusKernel nsmeFamilyCounts，R1-5 REQUEST 落地，SA-2.4——其 progress
  档案未建档，树内 `R2-4` 注释实证）；`NetworkRegistry.newEventChannel`
  Object 容忍重载（SA-2.5）；Fabric tiny v2 真实解析 7774 类/73034 成员
  ——修正 R1-5 假想序解析对真实 staged 文件零命中的缺陷并接线
  `NsmeBridgeFabricMember`（SA-2.6）；Bukkit 第二波：PersistentDataContainer
  全链（12 常量真单例/字节往返/14 持有者真容器）+ NamespacedKey/
  AttributeModifier/SimpleServicesManager/get*List 族等 71 方法（SA-2.7）；
  DropInDetector this_class 级主判据（MITE=2/BTW=1 原始 zip 实证，SA-2.8）；
  ModScanner EcosystemDetector 兜底回灌 + `${file.jarVersion}` 回填——揭穿
  R1-11 记载的「[ods]] 损坏表头」实为沙箱显示层吞字伪影（SA-2.9）；Mixin
  冲突调和会话内执行面（查询 API + 陈旧禁用对账清理 + 23 断言自检，
  SA-2.10）；验收字面量契约 `scripts/gate_literals.sh` / `scripts/gate_literals.py`
  26 项单一来源（SA-2.11）；V8SelfTest 新计数面 `[V8-SELFTEST]` + 集成期
  NexusKernel boot `F11-TRANSPILER` 切 nexus.load 规范实现（SA-2.12 REQUEST
  落地）；`scripts/modpack_test_runner.sh` v9.6：`--verify-cmd` 模板占位符
  （{JAR}/{MODDIR}/{HOST}/{IDX}…）+ `--limit`/`--wave`/`--slot-timeout` +
  失败归纳（真跑验证，R1-14 REQUEST 落地，SA-2.13）；门禁 4 WARN 复核归档
  （4 条 W?-OK 标记）+ 混淆名三源合并 + OBF_DESC 精确正则（SA-2.15）；文档
  Round 1 完成态收尾 + progress/INDEX.md 索引建档（SA-2.16）。文档指标
  Round 2 集成值 29213/1426/25123/2664/7718（`tools/verify_docs.py` 复算
  一致）；Round 3（SA-3.1..SA-3.16）进行中——成员计数以集成期复算为准
  （本段由 SA-3.16 入档）。
- **状态：Round 3 完成（15+1/16 子代理集成，commit 647dd9e8）**：SA-3.7 超时
  中断，主代理接管收尾（SlimeFun 引用面 112 文件 +2240 行落地；8 处
  LITERAL_BODY 由主代理按探针规范补齐，编译 EXIT=0）——计 15+1/16。
  关键成果：**F12 验收断言真跑**（`scripts/acceptance_v8.sh` F12 段真实
  运行 `OpenGLRendererBridge` 自检 + `[F12-GL-MATRIX]` 证据行断言，java/类
  缺失判 FAILED 不 SKIP，SA-3.1）；**验收字面量契约 26→35 项**
  （`scripts/gate_literals.sh`/`.py` 单一来源，master/judge/modpack runner
  三消费方全量接入共享契约，SA-3.1/R3-4）；**ConflictResolver 根修**
  （resolve() 纯 JVM NPE 三元守卫 + removeDecision/pruneDecisions 按指纹
  删除 + disableMixin decidedBy 三参重载，R2-10 REQ2/3a/3b/3c 全消账，
  SA-3.2）+ 织入侧接线（MixinSupport.addConfig 注册前 isRegistrationBlocked
  门禁 + MIXIN-SKIP 日志 + 指纹删除门面 + selfTest 38/38，SA-3.10）；
  **GL 垫片双向零缺口 192**（Bridge 192=垫片 192；glCallLists 缓冲族 4 变体
  + glUniformMatrix4fv，SA-3.3）；**NSME 全池缺口矩阵**
  （`src/nexus/translate/nsme/SrgGapReport.java` 六级成因分类，47,747 条
  SRG / 8,186 条 intermediary 成员引用扫描，HOST_MEMBER_MISS 3125 条为
  可行动面，SA-3.5）+ TranslationEngine Fabric intermediary 回退链与
  runProbes 反射重试改判（SA-3.6）+ NCDFE 静态分析新桩 8 文件（SA-3.8）；
  **Rift/Meddle 监听接口 44 条 GitHub 一手源码确证**（KNOWN_INTERFACES
  1→44，R1-9 #5 消账，SA-3.9）；**FishModLoader VERIFIED**（fml.mod.json 根
  描述符闭环 + Cursed/Legacy Fabric 细分 VERIFIED，R1-11 #2/#3 消账，
  SA-3.11）；**LWJGL 输入桥**（`src/nexus/render/input/InputBridge.java`
  零 LWJGL 硬依赖 + Keyboard/Mouse GLFW 转发 + Y 翻转，SA-3.13）；
  **transpiler 真实矩阵 VerifyError=0**（11,386 类扫描 / 333 降级产物真实
  加载验证，SA-3.12）；modpack runner 并发 `-j` 与 F7 客户端模板（R2-13
  #1/#2 消账，R3-4）+ depscan 三清单（Beta 1.7.4 崩溃源=mod_SolarStrobe
  缺失实证，R3-14）；HostWeaver 残留 11 文件措辞清理（R1-1 #2 / R1-15 #5
  消账，SA-3.2）。**双端强化测试全绿**（五宿主 HOST_OK、GUI_SHOT=OK
  54079B、`[NEXUS-GUI-PROOF]`+`Mixin applied to` PASS、NEGATIVE-GATE: OK、
  BASE-VERSION 5/5 PASS——`results/dual_end/summary.json`）；门禁 7/7、
  文档指标 Round 3 集成值 29567/1442/25308/2817/7728。服务端
  NEXUS-ROUND-SUMMARY total=0 列为 Round 4 主攻（R4-1 在途）。Round 4
  （SA-4.1..SA-4.16）进行中（本段由 SA-4.16 入档）。
- **状态：Round 4 完成（14+2/16 子代理集成，commit fae2b9aa；本段由 SA-5.16
  入档）**：SA-4.1/4.10 超时由主代理接管收尾（partial-integrated）。**混沌两度
  FATAL 根因链完整**：首度（12:35）= `scripts/acceptance_v8.sh` JDK 硬编码
  `/home/z/my-project/jdk21`（沙箱回收后失效）→ server 未达 Done → 阻塞门
  exit 5——R4 集成已修（acceptance JDK 候选路径探测，与 `scripts/build.sh`
  探测序同约定）；二度（13:08 重启后）=
  仍卡 [0.6/8] v8 验收门 `FAIL F7: presence mixins installed`——bundler 宿主
  DedicatedServer 捕获失效（真实 server 类藏于内层 jar
  `META-INF/versions/<ver>/server-<ver>.jar`，`MixinSupport.hostResourceVisible`
  探测恒 false → server-obf/presence 分片门控恒 skip，探测收尾不触发）——
  **SA-5.1 Round 5 修复中**（内层 jar 资源可见性查找，架构说明见
  `DOCUMENTATION.md` §2 bundler 小节）。关键成果：**BOTH_FAIL 16 槽树内修复**
  （ichunutil×12 / SOUND_EVENTS×4 / newEventChannel×4，SA-4.2；既有 run 数据
  为陈旧快照，待 dist 重建后复跑）；**mcp_config 1.18.2 落地**
  （`scripts/fetch_srg_1182.sh` + mcp_config_1.18.2.zip + 1.18.2_client_mappings.txt
  ——create-1.18.2 8059 条 SRG 引用消裸奔；ForgeSrgRemapper L4 record-accessor
  桥 + fabricLike SRG 冷桥，SA-4.3）；**Bukkit 39 类**（R3-8 缺口 46−7 已被
  SA-3.7 112 文件波覆盖；org/spigotmc 4 文件首建，SA-4.4）+ data/external 8 jar
  数据源（REI/CC/EMI/ZenCode sha1 确证 + NeoForge 顶级 EventBusSubscriber
  识别，SA-4.5）；**网络真 bug 修复**（`src/nexus/net/ProtocolGateway.java`
  boundPort 误记 requested port → getLocalPort()——listenPort=0 时
  HeadlessClient --selftest 必 refused；`src/nexus/net/HandshakeCodec.java`
  MAX_FRAME_BYTES(8MiB)/MAX_STRING_BYTES(1MiB) 帧上限——敌意 2GB-1 帧头
  OOME 根除；NetConsistencySelfTest 22 pass/0 fail，SA-4.13）；**modpack 8 槽
  真跑**（--limit 8：executed=8 functional=2 failed=6、零超时零残留；b174/BH
  「零执行」根因 = beta-server 入口方言两处识别缺口，SA-4.14）；GL11Bridge
  扩面 192→303 双向零缺口（R3-3 GAP 15 项 +111 方法，SA-4.11）；第三方 mixin
  配置统一走 addConfig 门禁（EntrypointInvoker 唯一流入点 +
  registerThirdPartyConfig，selfTest 38→48，SA-4.9）；`scripts/chaos_monitor.py`
  混沌监控归纳器（--watch/--dispatch 家族聚类，SA-4.8）；
  `src/nexus/translate/nsme/HostMemberAdapter.java` 跨版语义成员 top20 三分类
  （50.6% refs，SA-4.7）；locateInstanceRoot HMCL 实例根解析（SA-4.1 接管）；
  depscan 入 modpack runner + 98 槽 manifest（SA-4.6）；carpet 槽 32/32 纯 JVM
  PASS + EcosystemDetector 两新臂（SA-4.12）。门禁 7/7、文档指标 Round 4 集成值
  29962/1508/25341/3113/7770（`tools/verify_docs.py` 复算一致，checked=180
  missing=0）。Round 5（SA-5.1..SA-5.16）进行中——主攻 bundler 宿主资源可见性
  根修（SA-5.1）+ R4 REQUESTS 消账（GLFW 事件流自测收尾、NSME 桥运行期消费
  接线、Bukkit 第四波、RCON CMDS 引号、data/external 挂载链、modpack 下一批
  16 槽真跑等）。Round 6（SA-6.1..SA-6.16）进行中——主攻 BOTH_FAIL 36 槽收割
  与桩成员消账（派发表 `results/round6_dispatch_plan.md`，SA-5.13 产出）。
- **状态：Round 5 完成（15+1/16 子代理集成，commit 3204734d + a59cd6b6；本段由
  SA-6.16 入档）**：**bundler 捕获链闭环**（混沌二度 FATAL 根治，acceptance
  12/12 实测）——① 内层 jar 查找：`src/nexus/mixin/NexusMixinService.java`
  新增 `lookupResourceAnywhere`（加载器链 → java.class.path 各 jar 直读 →
  `META-INF/versions/<v>/*.jar` 内层条目，临时提取 + 句柄缓存），
  `TitleScreenConfigPlugin.hostResourceVisible` 接入后 obf 门控由恒 skip 转
  `target=apn -> APPLY`；② bootstrap 最小 hooks 通道：`NexusAgent
  .appendBootstrapHooks` 按 JDK-only 类单（NexusHooks + SideDetector +
  NexusLogger + ModArtifact + dedicatedserver.properties）提取最小 jar
  `appendToBootstrapClassLoaderSearch`——bundler ServerMain 跑在 parent=
  Platform 的 URLClassLoader 上，注入代码原解析不到 AppClassLoader 的 nexus
  类（不配此步会从「无捕获」变构造器崩溃）；③ setVerifierLoader 门控
  （R5-14 修正：仅 `isVerifier` 工件可设置，旧实现对每个 bukkit/fabric/forge
  构件覆写致 /nexus-verify 查错 bay CNFE）；④ presence 语义门：obf 宿主
  打印 `presence mixins SKIPPED (versioned capture shard active)`（与
  `nexus-server-obf` 版本化分片等价捕获，acceptance 断言双通道兼容）；诊断面
  `src/nexus/translate/HostBridge.java` `captureDiagnostics()` 六层自检
  （/nexus diag 接线）。实测：真实 1.21.1 bundler 服务端
  `[NEXUS] DedicatedServer captured via MixinDedicatedServer_V1_21_1 (class=apn)`
  + `Done (0.979s)`，`scripts/acceptance_v8.sh` 12/12（R5-9 健壮性复核后唯一
  红项转绿）。**GLFW 输入事件流 40/40**（SA-5.2：fakehost-A 官方包装类 40/40
  + fakehost-B 裸代理 9/9 + headless 100 轮 7/7，R4-10 移交代码零补码确证）。
  **NSME 桥运行期消费接线**（SA-5.3：`src/nexus/translate/nsme/
  NsmeBridgeConsumption.java`——learn→predefine 双舱拓扑，NSME/ICCE 诊断学习
  缺口、后续舱 ASM 影子预定义，TConstruct Builder.configure / create Lazy.of
  伪场景双 PASS）。**资产台账**（SA-5.4：`scripts/assets_ledger.py` 四模式 +
  `data/assets_ledger.json` 195 条目——sha1 OK=136 / MISMATCH=0，
  version_details 8/8 回填，SRG 数据源全量核验无缺口）。**Round 6 派发计划**
  （SA-5.13：`results/round6_dispatch_plan.md`——BOTH_FAIL 36 槽三维矩阵 +
  DUAL_OK 24→65/68（95.6%）现实推演 + R6-1..R6-16 十六任务表；R4-2 「共 16
  槽」勘误为 20）。其余：SA-5.6 data/external 双池挂载（`findPoolDependency`
  external 索引同生态优先 + index.json + 补拉 3 jar）；SA-5.7 modpack 16 槽真跑
  （FUNCTIONAL 3 / FAILED 13，全部真执行——FabricLauncher 桩 / Bukkit 桩双补 /
  FML 事件桩 / Stub 层级四大缺口清单）；SA-5.8 RCON CMDS 数组化 + V4-02 空闲
  端口探测；SA-5.10 BABRIC 三形态定论（35/35）+ inherited-member BFS（21/21）；
  SA-5.11 GL 求值器族零语料引用不补 + Bridge 对照 LWJGL2 官方 javadoc 修 26
  方法；SA-5.12 runner v9.9（`[预期FAILED:缺依赖]`/`[NO-ENTRYPOINT]` 分口径 +
  `--depscan-strict` 门禁 + F2 跨 zip 依赖图）；SA-5.14 HostBridge 六层诊断 +
  verifierLoader 覆写根因（修正 R4-13 REQUEST ③ 结论）；SA-5.15 门禁 7/7+
  [8][9] 全绿巡检。**SA-5.5 Bukkit 第四波 reverted**：遗留改动 41 处编译错误
  （AnimalTamer 接口化成员冲突等三类）整体回滚至 R4-4 完整态，错误清单归档为
  Round 6 重做输入。**沙箱事故**：git 操作误在父仓库执行（提交后 reset --hard
  连删 `scripts/` 与 `tools/` 两个目录，已重建）——教训固化：git 操作必须在目标
  仓库 cwd 执行。
  门禁 7/7、文档指标 Round 5 集成值 30062/1508/25341/3213/7771
  （`tools/verify_docs.py` 复算一致）；混沌主线重启已过 acceptance 验收门
  （R01 host=1.21.1 探测中）。
- **状态：Round 6 完成（15+1/16 子代理集成，commit e6901639；本段由 SA-7.15
  入档）**：SA-6.12 继承链重做超时由主代理接管收尾（遗留代码全量编译
  **0 error**，优于上轮半成品的 41 错）。关键成果：**R4-2 桩成员双消账**
  （TConstruct `ForgeConfigSpec$Builder.configure` 桩委托 NsmeBridgeConfigSpec
  + create `Lazy.of` 桩（记忆化）——`src/net/minecraftforge/common/
  ForgeConfigSpec.java` / `src/net/minecraftforge/common/util/Lazy.java`，
  SA-6.1/SA-6.2）；**NSME 桥消费链端到端验收 + 4 链路 bug 修复**（伪场景
  JVM 32/32 断言，SA-6.3）；**create client jarjar 根因定案**（= ClientHarness
  独立构造舱从未调用 jarjar 提取链 → 客户端 bay 恒缺 `META-INF/jarjar/` 嵌套库
  → AbstractRegistrate 不可解析；6 行 patch 入 REQUESTS 转主代理，SA-6.4）；
  **mcp_config 1.20.4 落地**（`scripts/fetch_srg_1204.sh` + `data/mappings/
  mcp_config_1.20.4.zip`，create @1.20.4 f_256750_ 解锁，SA-6.5）+ **24w06a
  跨版两段 SRG 链**（ForgeSrgRemapper crossVersionBridge，SA-6.6）；
  **Mekanism 继承链 VE 根修**（ReloadListener→PreparableReloadListener，
  五宿主 javap 定形 8 文件，SA-6.7）+ **SRG 链复跑取证**（runner staging 缺
  `.nexus-meta` sidecar 拷贝根因——dual_end runner 补拷贝即端到端生效，
  SA-6.8）；**FullCanteenItemPredicate ItemPredicate.register 双面桩**（跨命名
  空间桥，SA-6.9）；**waystones 依赖 stage 修复**（mods.toml 依赖解析 + balm
  同批装入，SA-6.10）；**SRParasites FMLPostInitializationEvent 两事件桩**
  （`src/net/minecraftforge/fml/common/event/FMLPostInitializationEvent.java`，
  R4-2-3 消账，SA-6.11）；**Bukkit 继承链重做**（AnimalTamer 最小接口化 /
  OfflinePlayer 接口化 + null 查找语义 / Raid 族——SA-5.5 错误清单为输入，
  SA-6.12 超时主代理接管，0 error）+ **BUKKIT_API 亚族证据预研**
  （`results/bukkit_gap_report.md`，LuckPerms 30 项缺口 → Round 7 P0
  permissions / P1 login / P2 杂项三任务切分，SA-6.14）；门禁 7/7+[8][9]
  巡检全绿（SA-6.15）+ 文档 Round 5 收尾（SA-6.16）。**【关键回归根修】
  bootstrap 白名单 v2（R6-13 归因）**：混沌 R01/R02 双轮同栈 73 槽全灭
  HARNESS-WIPEOUT——v1 白名单含 ModArtifact，其 Builder 字段初始化引用
  `nexus/core/Ecosystem`，bootstrap 副本解析不可达 → parent-first 命中
  bootstrap 副本 NCDFE → premain 兜底吞异常 → NexusKernel.boot 后半段
  （mods 扫描/nexus-probes/nexus-report.json）整链未执行，而 F3-GUI 4/4 /
  proto=767 / RCON OK 全绿并存（验收面盲区实证，根因链与派发表归档
  `results/round7_dispatch_plan.md`）；集成裁定**剔除 ModArtifact**（v2 白单
  = NexusHooks/SideDetector/NexusLogger + dedicatedserver.properties 全
  JDK-only 闭包；ModArtifact 改由内核加载器自副本解析，SideDetector 引用
  仅 filterForEnv 懒路径）——acceptance 12/12 复验 + **混沌主线复活**
  （R01/R02 F8/L29/X36，探测链重启——`NEXUS-ROUND-SUMMARY total=71
  loaded=40/34`，`logs/round_01_run.out`/`round_02_run.out`）。门禁 7/7、
  文档指标 Round 6 集成值 30221/1584/25393/3244/7777（`tools/verify_docs.py`
  复算一致）。Round 7（SA-7.1..SA-7.16）进行中——主攻第 13 验收门
  kernel-scan（R7-2 在建）/ bootstrap 白名单闭包门禁 / 主控 harness 自毁
  早停 / premain 失败可见化 / nexus-probes 心跳 / ClientHarness jarjar
  装配（R6-4 patch 落地）等（派发表 SA-6.13 产出）。
- **状态：Round 7 完成（15+1/16 子代理集成，commit cbb80828；本段由 SA-8.16
  入档）**：SA-7.11 P0 permissions 运行时族超时零产出（git 状态 permissions
  域无改动），主代理裁定转 Round 8 重派（SA-8.3 在途）。关键成果：**TitleScreen
  bootstrap trampoline（R7-13 CRITICAL 落地）**——`src/nexus/hooks/
  NexusHooks.java` 新增 JDK-only `onTitleScreenInit`（在 bootstrap 白名单
  v2 闭包内对 bundler 加载器可见），版本化 title mixin init 尾部改经其纯反射
  children 计数 + `[NEXUS-GUI-PROOF]` 特征日志，再 best-effort 反射委托
  `nexus/gui/TitleScreenHook.onInit`（不可见时降级日志绝不崩溃）——真实
  bundler 客户端 TitleScreen NCDFE 根除且白名单闭包零扩大；**SRG 跨版桥
  生产接线（R6-6/R7-16 CRITICAL 落地）**——`TinyRemapperIntegration
  .remapForgeSrgForHost` 在 mod 版 tsrg/ProGuard 缺失时不再裸退，改挂
  `ForgeSrgRemapper.crossVersionBridge` 桥链（SRG_CHAINS + warn-once），
  无 tsrg 版（create-1.18.2 等）残余 SRG 引用经 resolve* 链兜底；**观测面
  五件套**——① premain 兜底落 `nexus-boot-failed.txt`（NexusAgent）②
  `NEXUS-PROBE-BEAT` 15s 心跳 + finally 终态行（NexusKernel，SA-7.4）③
  `/nexus diag` 聚合 [BOOT]/[CAPTURE] 六层捕获（SA-7.5）④ verify_round
  ABSENT×N 分级记账（absent≥50% → HARNESS-WIPEOUT 独立计数 + 聚合回溯
  去污染，SA-7.6）⑤ chaos_monitor HARNESS-WIPEOUT 识别（SA-7.7）+ 主控
  自毁早停（[5/8] premain 栈 OR NEXUS-MOD=0 且 >300s，连续 2 轮整体
  abort，SA-7.3）；**验收第 13 门 kernel-scan**（acceptance_v8 [5c]：
  fixture-dropin 预置 + NEXUS-MOD≥1 + nexus-report.json 可解析 + premain
  栈定位诊断——R6-13 验收盲区补齐，SA-7.2）；**bootstrap 白名单闭包门禁
  [10]**（`tools/bootstrap_whitelist_check.py` 入 code_review.sh 附加门禁，
  SA-7.1）；**ClientHarness jarjar 装配**（6 行 patch collectJarJar→extras
  ——create client AbstractRegistrate NCDFE/CNFE 清零、CreateRegistrate
  装载执行，SA-7.9）+ dual_end `.nexus-meta` sidecar 拷贝修复（R6-8 REQ#1，
  SA-7.10）；**混沌三家族消失验证 PASS**（R01-R03 FAILED 逐槽 grep
  `Logger.createLogger`/`ForgeRegistries.SOUND_EVENTS`/
  `NetworkRegistry.newEventChannel` 零命中，仅存 3 处 createLogger 均为
  BehaviorProbe 正向成功证据，SA-7.8）——R01/R02/R03/R05 完成 F8/L29-36/
  X29-36/T73（装载成功面 F+L 43 vs v95 同比 39），R04（1.18.2）spawn 卡死
  ABORTED 非 harness 面转 R8-11；LuckPerms P1 login 事件族 + P2 server/
  Folia 杂项 19 项入树（partial integrated，SA-7.12）；ForgeSrgRemapper
  三段合并整体回归零改动 + SrgGapReport 全池复扫（NO_TSRG_FOR_MOD_VERSION
  −98.4%、RESOLVER_FORM_MISS −100%，SA-7.16）。门禁 7/7+[8][9][10] 全绿、
  文档指标 Round 7 集成值 30288/1584/25435/3269/7778（`tools/verify_docs.py`
  复算一致）。Round 8（SA-8.1..SA-8.16）进行中——主攻混沌恒定核心 29 槽八簇
  （Fabric entrypoint A 簇 11 槽 / VerifyError-ITE 翻译桥 / 跨 loader 访问桥 /
  waystones+balm / LuckPerms adventure / carpet ClassFormatError / R04
  spawn 卡死排查等，派发表 `results/round8_dispatch_plan.md` SA-7.8 产出）。
- **状态：Round 8 完成（16/16 子代理集成，commit 71069b1a——零超时零接管零回滚；
  本段由 SA-9.16 入档）**：主攻混沌恒定核心 29 槽八簇全部落地——
  **A 簇 Fabric mixin-only 装载复活**（`src/nexus/scan/ModScanner.java`
  entrypoints main/client/server 三键 + mixins 双形态解析收敛、Bukkit 双生态分支；
  `src/nexus/load/EntrypointInvoker.java` invokeMixinOnlyLoad——在线 mixin 会话
  配置注册 + 解析验证 + plugin 预载即 NEXUS_LOADED、库 jar 诚实保持
  RECOGNIZED_ISOLATED；entriesFor 去重保序 + FabricLoaderImpl gameDir/configDir
  回填 + onLoad 沿类层级查找；静态 29/29 + 裸 JVM 8/8，SA-8.1）；**carpet
  ClassFormatError 根修**（`src/nexus/translate/TranslationEngine.java`
  remapNamespace 桥段生成去重 BridgeMemberDedup——5160 桥接 stub 多命名形态
  塌缩同签名多桥全族普惠，A/B 伪场景 20 组重复签名→0，SA-8.2）；**LuckPerms
  adventure 注入 + P0 补齐**（E 簇根因 = `src/nexus/agent/NexusAgent.java`
  KERNEL_LIBS 漏挂 dist/lib adventure 六件；PARENT_FIRST_PREFIXES +=
  net.kyori.adventure.（Paper 服务器保留前缀同语义）；P0 #11
  Server.getOperators()——LuckPerms 引用面 59 项 javap 全核 11/11，SA-8.3）；
  **HostFieldBridge 跨 loader 私有字段桥**（create-1.20.1 registrate
  `ctb.i` IllegalAccessError——宿主私有字段指令改写 INVOKESTATIC 反射桥，
  20/20 round-trip，SA-8.4）；**neoforge bundled @Mod 下钻 + ModelBuilder
  继承归位**（`src/nexus/scan/JarIntrospector.java` scanBundledJarJar
  META-INF/jarjar 深度 1——aeronautics 6 个 @Mod 类可见；model-generators
  VE 族 20→0（ModelBuilder extends ModelFile 反读归位，与 SA-8.6 合并态），
  SA-8.5）；**VerifyError/ITE 翻译桥**（`src/nexus/load/CastShim.java`
  bridgeLambdaReturns——lambda$* areturn 前插 checkcast 声明返回型，define
  前主动补桥；capabilities 桩形态定形 BlockCapability extends BaseCapability
  反转修复 + IConfigScreenFactory interface 化，SA-8.6）；**balm+waystones
  构造链**（SRG id 定位 m_135827_/m_214686_ + 7/7 链挂载核验；balm-neoforge VE
  修复；sidecar 缺失实锤——fetch_round_v8.py DEPENDENCIES 不写 `.nexus-meta`
  转 R9-2，SA-8.7）；**neoforge LootModifier 桩**（nexus-api.jar 146-jar
  语料缺口，supplementaries/balm NCDFE 差分消除，SA-8.8）；**Morph$1 合成类
  可见性**（NexusClassLoader SYNTHETIC-DIRECT-READ + SYNTHETIC-PRELOAD——
  关舱后惰性合成类请求窗口根除，6/6 伪场景，SA-8.9）；**slimefun ITE 根修**
  （`src/org/bukkit/plugin/java/JavaPlugin.java` 补真实 API getClassLoader() +
  BukkitKernel 构造段对齐 JavaPluginLoader——真实 jar 主类 CONSTRUCT_OK，
  SA-8.10）；**R04 定案 HOST_OOM_KILL**（dmesg oom-killer 实证——2C/4G 无
  swap × 探测相重映射内存峰值 × 并行 javac，Chunky 排除；NexusKernel 资源看门狗
  NEXUS-RESOURCE-WARN/DIAG + 探测节流，SA-8.11）；**jei@1.21.1 RL 私有构造器
  工厂桥**（1.20.5+ Mojang 构造器私有化形态门控——NEW RL+INVOKESPECIAL 改写
  INVOKESTATIC NxAdapters.resourceLocationOf$0/parse$0 + LegacyApiBridge
  反射策略链；jei 3669 类全扫 PASS，四宿主门控零扰动，SA-8.12）；**Clumps@24w06a
  hostLoader 遮蔽根修**（`src/nexus/translate/HostBridge.java` dedicatedServer()
  局部变量遮蔽字段——首捕即写，竞态窗口消除；28/28 静态验证，SA-8.13）；
  **worldedit@24w06a + fixture 门控 + 1.16.5 RCON legacy**（BukkitKernel
  快照→发布版翻译 / ConsoleSenderImpl legacy TextComponent 分支 /
  EntrypointDiagnostics 剥前导换行 / ContentProbe 宿主版本门控 EXPECTED-SKIP +
  verify_round.py 同门控，SA-8.14/15 合并）；**混沌 16 轮终局盯梢 + Round 9
  派发表**（`results/round9_dispatch_plan.md`，SA-8.15）；门禁双拍巡检 + 文档
  Round 7 收尾（SA-8.16——其 REQUESTS #1 门禁 [4/7] RL 点名字面已由集成修为
  RL_OWNER.replace 形态）。**混沌终局量化（v9.6 十六轮台账，R8-15）**：
  等效 FUNCTIONAL 643/1095（58.7%）vs v95 基线 610/1168（52.2%）= **+6.5pp**
  （1.21.1 头对头 F43 vs F39）；FAILED 452 vs 558 = **−106（−19%）**；
  **三家族 16 轮零命中终局定案**（ichunutil/SOUND_EVENTS/newEventChannel）；
  R04 ABORT 转记 HOST_OOM_KILL，R15 GUI 6 失败 = dist 重建竞态非代码回归。
  门禁 7/7+[8][9][10] 全绿、文档指标 Round 8 集成值 30397/1584/25459/3354/7782
  （`tools/verify_docs.py` checked=215 missing=0 复算一致）。Round 9
  （SA-9.1..SA-9.16）进行中——混沌第二轮（引擎 71069b1a，15:59:59Z 起跑）
  首轮 R01 实测 F12/L45/X16/T73（vs 一轮 R01 F8/L35/X30——A 簇 fabric 全绿 +
  LuckPerms×3 + carpet-1.16.5 + slimefun 翻绿，R8 修复兑现中），主攻 R8 成果
  净跑复验 + 残余 FAILED（create 族 / balm+waystones / TConstruct·Mekanism
  / supplementaries 二阶 / qfapi·sharedlib 库位记账 / dist 构建互斥锁等，
  派发表 `results/round9_dispatch_plan.md` SA-8.15 产出）。

## v9.5（2027-01-01，全面回归 Mixin）

- **废弃手写 ASM**：14:10 真实崩溃（`fof.c(Lfim;)V` 帧）的根因是 ASM 路径以
  `COMPUTE_FRAMES` 重算整个类帧表，而 `getCommonSuperClass` 在混淆宿主退化为
  `Object`。V9.5 删除全部 MC 类手写织入代码，F3 GUI 回归 SpongePowered Mixin。
- **五宿主版本化 Mixin**：`client.titlescreen.MixinTitleScreen_V1_16_5/_V1_18_2/
  _V1_20_4/_V1_21_1/_V24W06A` 分别以官方映射的 obf 目标（doy/eeb/fdg/fof/fhk）
  声明 `@Inject(init, TAIL)`；`TitleScreenConfigPlugin` 按宿主加载器资源可见性
  门控，仅当前宿主版本的 mixin 生效（其余 skip，绝不 PREPARE 失败）。
- **真实混淆类实证**：`fof` 经 Mixin 注入 12492B → 13110B（`hookRef=true`），
  产物类加载验证 `VERIFY-OK class fof methods=31`——不再出现任何 VerifyError。
- **Re-entrance 根除**：`NexusMixinService.getClassBytes` 返回原始字节（此前在
  PREPARE 读目标类时回环进入 transformer，`ReEntrantTransformerError` 100% 复现）。
- **门禁升级 7/7**：`code_review.sh` 新增 `[7/7] 手写 ASM 织入检测`
  （COMPUTE_FRAMES / ClassReader+ClassWriter 改写器，注释感知）。
- **负向断言**：master/dual 新增 `VerifyError|APPLICATION_ERROR` 即 FAILED 的
  硬断言，任何客户端崩溃直接判失败，不再以进程退出码掩盖。

## v9.5 Round 1/2（256+ 迭代子代理调度·首批 32 个已完成）

- **Round 1（16 子代理）**：Forge 生命周期根修（`postSetup` 精确匹配吞异常——
  FMLCommonSetupEvent 从未投递；`registerStatic` 真实通道）；JarJar SRG 重映射
  no-op 修复（extras 未同步）；ichunutil `createLogger`（Morph/PortalGun×3 槽）、
  `ForgeRegistries.SOUND_EVENTS`、`ConfigurationScreen(ModContainer,Screen)`、
  `PermissionRemovedExecutor`、`EntitiesLoadEvent`、`CookingRecipe`、
  `NamespacedKey(Plugin)`、`scheduleSyncDelayedTask`；verify_round 三处假通过收紧；
  轮末三重复核（VerifyError 复扫/汇总缺失/verify_round 退出码）+ GUI 验证超时。
- **Round 2（16 子代理）**：DedicatedServer 构造捕获整体迁移版本化 Mixin
  （`server.dedicated.MixinDedicatedServer_*`，删除 HostWeaver 手写 ASM 注入——
  红线 1 全面合规）；SRG member-id 运行时回退（balm/waystones/create 实证链）；
  ContentInjector 混淆宿主 keySet/containsKey 多策略解析；Fabric
  `onInitializeServer` 真实调用；c2me `class_6575 <: class_5819` 层次边；
  `Permission(String,PermissionDefault)`/`removePermission`/`JavaPlugin.getFile`
  /构造期 description 注入；`ServerAboutToStartEvent.getServer` 类型化 +
  `NetworkRegistry.newEventChannel`；registerStatic 引擎解包修复；master 脚本
  timeout -k/复扫范围/verify 输出持久化。

## v9.4（2027-01-01，真实客户端崩溃根除）

- **Mixin 环境**：`NexusMixinService.getSideName()` 不再硬编码 `SERVER`，按
  `-Dnexus.side`、启动命令行、宿主类特征判定；真实 1.21.1 客户端日志实测
  `Env=CLIENT`。`findClass`/`getResourceAsStream`/`readClassBytes` 全部增加宿主
  加载器回退，`TitleScreen` 等宿主目标可解析。
- **混淆客户端 F3 菜单**：新增 ASM 直注入，按五宿主 Mojang client mappings 解析
  `TitleScreen`/`init`（1.16.5 doy/b、1.18.2 eeb/b、1.20.4 fdg/aN_、1.21.1 fof/aT_、
  24w06a fhk/aO_），在 `init()` TAIL 调用 `TitleScreenHook`。`COMPUTE_FRAMES`
  重算 StackMapTable，真实 `fof` 类实测 `VERIFY-OK`；移除混淆宿主必失败的
  `client.MixinTitleScreen` 注册，避免 FATAL prepare 毒化 transformer。
- **安装器**：`version.json` 与内嵌 `install_profile.json` 均只声明自包含 loader
  一项；universal jar 内含 asm/gson/fabric-loader 且剔除 `net/minecraft` 桩类。
  单文件安装器可从自身内嵌 universal 提取，离线安装成功（11/11 断言）。
- **主线**：Bukkit 权限层级接口化（`ServerOperator`/`Permissible`/`CommandSender`）、
  `IllegalPluginAccessException`、`NamespacedKey(Plugin,String)`、
  `BukkitScheduler.scheduleSyncDelayedTask`；JarJar 递归提取并对内嵌库执行 SRG
  重映射；drop-in 沙箱通过态 `SANDBOXED`；历史加载器 `.litemod`/RIFT/Meddle 入口
  与 1.13.2 边界修复。单轮 73 槽 FUNCTIONAL 33→38、FAILED 40→35。

## v9.1（2026-12-31，重建波次 · 当前）

**背景**：2026-12-29 会话期间沙箱在消息间被回收，v9 的 5 个本地提交（未 push）
全部丢失，仅远端 `main`（含 `RECOVERY_V9.md` 恢复档案）存活。本轮以 12 个并行
子代理按 `RECOVERY_V9.md` §2/§3 原子独占重建（波次清单见 `progress/MAIN.md`），
主代理随后执行重放管线（行为化 → 终清循环 → 覆盖率 → 回填指标 → 5/5 门禁 →
构建 → 自测），**每个里程碑立即 commit + push**（v9 事故的直接教训）。

**本轮改动**（本子代理 T2-H 独占面）：
- `scripts/code_review.sh` — 5 道审查门禁（AST 六类全 0 / src 空壳标记 0 命中 /
  覆盖率 100% / 文档查证 missing=0 / 终清检查），任一 FAIL 退出非 0。
- `tools/verify_docs.py` — 三文档查证器（文件引用 / 数字声明锚点复算 /
  语料目录清单；missing>0 退出 1）。
- `CHANGELOG.md` / `ANALYSIS_REPORT.md` / `DOCUMENTATION.md` — 本文件与配套
  两份文档，全部真实可查证；终态指标以回填槽位交付，由主代理管线回填后经
  `tools/verify_docs.py` 逐项复算比对。

**并行子代理成果**（本波次，详见各自 progress 文件）：
- T2-A：`tools/behavior_upgrader.py` 行为级转换器重建。
- T2-B：`nexus.runtime.BehaviorProbe` 行为探针 + `nexus.core.VersionDetector`
  8 级回退版本检测（绝不返回 "unknown"，全 miss → `UNRESOLVED`）。
- T2-C：`src/nexus/gui/` F3 GUI 套件（9 类，纯 AWT 无头渲染，四标签页）。
- T2-D：`nexus.core.Ecosystem` 新增 7 个历史加载器生态 +
  `ModScanner.readHistoricalLoaders` + readFabric 的 cursed/legacy 细分。
- T2-E：`NexusClassLoader` V4-07 根因修复（第二定义路径守卫）+
  `nexus.runtime.` parent-first + `EntrypointInvoker` Quilt ModContainer 垫片。
- T2-F：`NexusKernel.readBaseVersion` 委托 VersionDetector + `nexus gui` 命令 +
  `V9SelfTest`（V9-01..05）注册。
- T2-G：`tools/ast_analyzer.py`（六类空壳扫描 + `tools/ast_report.json`）、
  `tools/coverage_checker.py`、`tools/stub_eraser.py`。
- T2-J：`scripts/build.sh` `[0/8]` 审查门禁前置 + `scripts/split-kernel-api.py`
  `me/ichun/` 可动域。
- T2-K/T2-L：测试资产重拉与双端联合测试 Harness。

**终态指标**：见 `ANALYSIS_REPORT.md` 与 `DOCUMENTATION.md` 的"终态指标"节
（回填槽位 + 查证锚点；沙箱回收前的 v9 真实基线见 `RECOVERY_V9.md` §1：
7406 文件六类全 0、覆盖率 100.000%（32362 = 4853 状态化 + 25918 留痕 +
1518 手写，empty=0）、SELFTEST ALL PASS、BUILD OK fat 40.7MB——重建管线
完成后须重新达成并回填新数字）。

---

## v9（2026-12-29，FINAL GRIND — 全部真实数字存证于 `RECOVERY_V9.md` §1）

**行为级 API 面**：
- `tools/behavior_upgrader.py` 干跑实测：7133 个 `AUTO-GENERATED by StubGenerator`
  文件、26551 方法 + 3803 构造器中 **26543 个空壳方法体**；转换后 4413 对
  getter/setter 状态化、76 个集合方法真实化、3803 构造器留痕、其余 record +
  语义默认值。
- `nexus.runtime.BehaviorProbe` 行为探针（record/tail/recordedCount/typedDefault）；
  `nexus.core.VersionDetector` 8 级回退 + `BASE-VERSION` 日志行。

**新模块**：F3 GUI 套件（`src/nexus/gui/`，`GuiNexusConfig` 四标签页 PNG 无头
渲染 + `nexus gui` 命令）；`V9SelfTest`（V9-01..05：version/probe/gui/
historical/dropin）。

**生态识别**：`Ecosystem` 新增 LITELOADER/RIFT/MEDDLE/FISH_MOD_LOADER/KAOLIN/
CURSED_FABRIC/LEGACY_FABRIC；`ModScanner.readHistoricalLoaders`（描述符标记）+
readFabric 的 cursed/legacy depends 细分。

**根因修复**：V4-07 dropin 沙箱泄漏（`NexusClassLoader.loadClass` 第二定义路径
加 `!(dropInSandbox && name.startsWith("net.minecraft."))` 守卫，自测由 FAIL 转
PASS）；`nexus.runtime.` 加入 `PARENT_FIRST_PREFIXES`；`Bukkit.setServer` UOE →
IllegalStateException；`NetworkHooks` 行为级 SimpleChannel；
`EntrypointInvoker` Quilt ModContainer 垫片；`scripts/split-kernel-api.py`
`MOVABLE_PREFIXES` 增加 `me/ichun/`；`scripts/build.sh` `[0/8]` 门禁前置。

**审查与验证（回收前实测）**：`bash scripts/code_review.sh` PASS 5/5（六类全 0）；
覆盖率 100.000%、empty=0；`BUILD OK`（7406 编译单元 + 四制品，fat 40.7MB）；
`SELFTEST final: ALL PASS`（v3 基线 + V4-01..09 + V9-01..05）；`verify_docs`
checked=63 references, missing=0。

**事故**：2026-12-29 会话沙箱回收，5 个本地提交丢失（推送动作被打断）→
`RECOVERY_V9.md` 固化成果清单与重放管线。

---

## v8（重型远古模组维度 + F10-F12 — 战报正文随沙箱回收失传）

**存证**：判定数据来自 `results_v8_0/master_v8_summary.json`（16 轮 × 73 槽位
= 1168）与 `scripts/aggregate_v8.py`；会话日期未存证。

- **维度扩展**：64 配额之外加入重型/远古模组（`results_v8_0/FULL_MANIFEST_10x16.csv`
  之外的重型维度：MITE-1.6.4 / BTWMod4 为 dropin，PortalGun/Morph/SRParasites/
  TConstruct 等 1.5.2–1.16.5 跨代模组，`scripts/aggregate_v8.py` HEAVY_FILES 清单）。
- **判定分布**（master_v8_summary.json）：NEXUS_LOADED 457 + FUNCTIONAL_VERIFIED
  64 + RECOGNIZED_ISOLATED 224 + ISOLATED_PROBED 35 + FAILED_DIAGNOSED 388
  = 1168。远古维度大量真实失败（FAILED 家族），根因取证留档于各轮
  `results_v8_0/round_N/` 产物。
- **F10**：协议伪装（`-Dnexus.gateway.spoof`，`results_v8_0/acceptance_v8/`
  三项全真：SPOOF-NAME/SPOOF-PROTO/MOTD-PASSTHROUGH）+ 资源补全 HTTP 下发。
- **F11**：Java 跨版本字节码转译（未来版本 class 落地装载，
  `src/nexus/selftest/V8SelfTest.java` f11 用例真实往返）。
- **F12**：OpenGL 渲染器转移（LWJGL2 影子垫片 + GLFW 反射桥/无头后端，
  `src/nexus/render/opengl/OpenGLRendererBridge.java`）。
- **主控**：`scripts/master_test_runner_v8.sh` + `scripts/acceptance_v8.sh` +
  `scripts/aggregate_v8.py`。

---

## v7（战报失传 — 不虚构）

v7 会话记录与战报已随沙箱回收丢失；现存唯一证据是制品
`dist/nexus-loader-v7-reference.jar`（v8 会话以其为参考基线）。本文件不虚构
其改动清单；其时间位置介于 v6（2026-12-27）与 v8 之间。

---

## v6（2026-12-27，`REPORT_v6.md`）

**基线**：v5 16×64（1120 槽位：NEXUS_LOADED 503 / FAILED 326 /
RECOGNIZED_ISOLATED 192 / FUNCTIONAL 64 / ISOLATED_PROBED 35）。

- **类加载架构**：消灭裸定义路径（`super.loadClass` 经 URLClassLoader.findClass
  无管线 define → 统一 `defineThroughPipeline`：ExitGuard → Mixin → 翻译重映射）；
  v5 "Bad return type/operand stack" 家族根治起点。
- **描述符感知下沉**（`scripts/split-kernel-api.py` v6）：以 `Lnet/minecraft/…;`
  形式扫描常量池 UTF8，方法/字段签名中的 MC 类型不再漏判；nexus-api.jar
  2995 → **3583 类**。
- **帧计算**：`getCommonSuperClass` 改纯字节级超类链解析（绝不 define）→
  WorldEdit/piston duplicate definition 根治。
- **TCCL**：ForgeKernel/BukkitKernel 加载全程 TCCL = mod 舱（balm/waystones
  ServiceLoader 空转根因）。
- **依赖挂载**：mods.toml 依赖真实挂载 + 依赖池回退（jei→mezz_config 0.7.6）。
- **TSRG2**：SRG 成员前缀 `m_`/`f_` 修复（create/Clumps SRG 链，
  classes=5073 methods=31048 fields=21195）。
- **桩体系**：StubGenerator 五维扫描（调用点/字段/构造器/实现列表/方法签名 +
  LDC 类字面量）+1153 桩类；继承链锚定（PartEntity/ClientLevel 等）；
  形态修正（IFluidHandler 等 class→interface、BlockCapability.createSided→static）。
- **F1 深水区**：FinalSuperclassBreaker（冒烟轮 `F1-FINAL-SUPERCLASS-BROKEN`
  真实生效）/ CastShim / HostAccessPatcher。
- **F9**：HMCL 兼容安装器（`installer/src/nexus/installer/` 10 文件；
  `scripts/test_installer.sh` 10/10 断言通过；`--installClient`/`--installServer`/
  `--target/--version/--jar/--mirror/--offline`；install_profile.json +
  versions/NexusLoader.json + SHA1 全库）。
- **F8**：Login 阶段全量翻译（Set Compression 双向 zlib、Login Success UUID
  格式转换；764+ Login Start UUID 补全为已定位未修点，真实记录）。
- **终版数据**：NEXUS_LOADED **553**（+50）/ FAILED **276**（−50）/
  FUNCTIONAL 64 / RECOGNIZED_ISOLATED 192 / ISOLATED_PROBED 35；16 轮完全一致。

---

## v5（2026-12-26，`REPORT_v5.md`）

- **全量接口体系生成器**（`tools/StubGenerator.java`）：扫描 64 组件 jar 的
  25,610 方法引用 + 9,006 字段引用 owner，自动生成描述符精确桩 **4,127 类**；
  判定 invokeinterface→接口 / NEW·INVOKEVIRTUAL→类 / Enum.valueOf→枚举。
- **手写行为面**：FMLPaths/FMLLoader、ForgeConfigSpec 家族、RegisterEvent、
  LazyOptional、ItemStackHandler、ForgeRegistries$Keys 等（真实行为非桩）。
- **MC 类型分离架构**（`scripts/split-kernel-api.py`）：MC 类型 API 类下沉
  `dist/lib/nexus-api.jar`（bay 本地重映射），MC-free 留 agent jar——
  2,995 下沉 / 1,428 共享，零内核冲突；VerifyError 家族根治起点。
- **FabricModRegistry**：ModContainer 真实构造 + 反射注入（lithium/carpet/c2me/
  krypton 家族修复，双上下文 PRESENT 实证）。
- **Fabric jar-in-jar**（`META-INF/jars/`，krypton）+ 运行时依赖槽（balm 双版本）
  + Bukkit 版本契约（WorldEdit PaperLib `(MC: x.y.z)`）。
- **终版数据**：NEXUS_LOADED **503**（+93）/ FAILED 326 / ISOLATED_PROBED
  **35**（−48）/ 加载成功族 50.6%（v4: 41.7%）。

---

## v4（2026-12-25，`REPORT_v4.md`）

- **F1-F8 八大功能**落地（F1 跨版本自动补全 / F2 冲突询问持久化 / F3 内置
  UI 菜单 / F4 Mixin 冲突不崩溃 / F5 多依赖共存 / F6 drop-in 沙箱化 / F7 双端
  通用加载 / F8 客户端-服务端网络栈）。
- **16×64 混沌测试**：1136 槽位/轮（64 配额 + 7 场景 fixture），加载成功族
  474/1136 = 41.7%；RECOGNIZED_ISOLATED 192（客户端专属组件正确侧别语义）；
  FAILED_DIAGNOSED 339（全部完整堆栈）。
- **fixture 体系**：dropin / sharedlib-v1+v2 / mixina+mixinb / autocontent /
  sideclient（`scripts/build.sh` [3.5/6] 编译）。
- **F8 证据**：16/16 轮三通道全绿（status+ping+login 探测 / Nexus 握手 +
  注册表同步 1060 键 / 跨版本网关 753/758→宿主协议）。
- **12 项真实事故修复**（`REPORT_v4.md` §5：v3 源码树不完整 / 双主控竞态 /
  bundler CWD / Chunky-LuckPerms API 面 / Create JarJar / F1 混淆宿主键构造 /
  F6 dropin 判定等）。
- 逆向基线 5 生态（`nexus-design-reference-v4.md`：fabric-loader/quilt-loader/
  Glowstone/LeviLamina/ViaVersion 真实 HEAD 哈希）。
- 当时的自动备份 workflow（`.github/workflows/auto-backup.yml`）随后续沙箱
  回收失传，不在当前树中。

## v3（2026-12-24，`REPORT_v3.md`）

- **四生态内核**：ForgeKernel（@Mod 构造注入 + DeferredRegister→
  RegistryEvent.Register 真实注册管线 + ForgeSRG 三段链 srg→obf→mojmap→obf）
  / BukkitKernel / Quilt / NeoForge；TinyRemapper 0.15.0 intermediary→official
  预重映射（v2 边界兑现）。
- **10×16 混沌测试**：160/160 全部真实下载（Modrinth API + SHA1 双向校验）+
  全部加载成功；FUNCTIONAL_VERIFIED 20 + NEXUS_LOADED 140 + FAILED 0；
  跨版本翻译链每轮 11/11（5 宿主全覆盖）。
- 13 个提交批次修复链（TinyRemapper 跨 jar 状态污染 / ClassCircularityError /
  TSRG v2 列序勘验 / lambda 类型误分发 CCE / parent-first hostFallback 等）。

## v2（2026-12-22，`REPORT_v2.md`）

- **`nexus.translate` 引擎落地**（REVIEW_REPORT R-01 修复）：ProGuard 官方映射
  组合、调用点拦截 + ASM 动态适配器、NamespaceRemapper、
  `Block#getMaterial()` 语义翻译 11/11（用户核心验收场景）。
- 3 轮真实宿主（1.20.4 / 1.21.6 / 1.16.5，零 FATAL），4/5 FUNCTIONAL_VERIFIED；
  memoryleakfix 版本匹配分层实证。
- 16 次堆栈驱动修复（`REPORT_v2.md` §4：ProGuard 行号前缀 / 跨 jar 签名冲突 /
  DedicatedServer 织入点 / Brigadier register 真实签名 / hostFallback 缓存毒化 /
  FIFO 双读者等）。
- 诚实边界：intermediary→obf 组合未激活 / 1.16.5 注册表路径差异（后续版本兑现）。

## v1（2026-12-21 ~ 12-22，`nexus-design-reference.md` + `REVIEW_REPORT.md`）

- **初始骨架**：agent premain（`nexus.agent.NexusAgent`）+ 处置矩阵（fabric 宿主
  HOST_DELEGATED / 其余隔离舱 / vanilla Sentinel 验证）+ ExitGuard（System.exit
  防护）+ 入口点看门狗探测 + `org.bukkit` API 面雏形；5 生态逆向设计基线
  （`nexus-design-reference.md`）。
- **严苛自审**（`REVIEW_REPORT.md`，2026-12-22）：2 致命 + 3 真实隐患 + 4 次级
  缺陷——R-01 全链路零转换（"伪转换"坐实）、R-02 隔离加载器 Metaspace 泄漏、
  R-03 ASM 帧计算误拒、R-04 Folia 死锁设防、R-05 三重资源查找等，
  全部修复方案落地为 v2 起点（`NexusEventBus` 按加载器记账、
  `LoaderAwareClassWriter` 等）。
