# V9.7 真实客户端 GUI 证明链（设计文档，SA-1.16 入档 2027-01-02；§8.1–8.5 实测记录由 SA-2.15 Round 2 补录；§8.6 PASS 终态由 SA-3.13 Round 3 补录；§8.7 多版本验证由 SA-4.13 Round 4 补录；§8.7.1 1.20.4 证据分级 (C)→(A) 升级与 §8.7.2 09:32Z 复跑由 SA-6.16 Round 6 补录）

> **口径**：本文只陈述仓库内存世的事实——脚本/工具逐行核对、`lib/sponge-mixin.jar`
> （fabric fork `0.17.5+mixin.0.8.7`）javap 字节码实测、`resources/` 配置实查、
> `results/real_gui/` 真跑产物实查。
> §1–§7 为 Round 1 入档时点的设计与判定契约（当时树内**没有** `real_client_gui.json`
> 真跑产物，**不宣称 PASS**）；§8.1–8.5 为 Round 2 真跑前两轮的实录（首启引导界面、
> 修复后复跑 `REAL-CLIENT-GUI: FAIL`，两个真实缺陷与根因）；**§8.6 为 Round 2 终态：
> 2027-01-02 06:41Z 复跑 `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof,
> no crash)`，六条红线全部满足**——真实 1.21.1 标题界面截图可见 "Nexus Loader" 按钮
> （左上 4,4 / 120×20），`[NEXUS-GUI-PROOF] Children count` 8→9，`Mixin applied to fof`，
> 零崩溃。§8.5 的 R2-1（脚本 `--work` 绝对化）已落地。**§8.7 为 Round 4 多版本验证**：1.20.4
> （fdg / `aN_()V`）真实客户端 PASS（Round 4 入档时仅树外截图 + 调度口径；**Round 5 SA-5.13 已将
> `--work` 目录落至树内 `results/real_gui_1204/`——截图 524,651 B、`real_client_gui.json` PASS、MD5 在树，
> 证据分级已升 (A)，见 §8.7.1**）+ 1.21.1 四次复跑 PASS（dual_end 主轨 07:33Z 469,358 B / 主代理 r1
> 479,410 B / r2 476,973 B / dual_end 新 dist 复测 09:32Z 477,177 B）。

## 1. 背景与边界

v9.6 的 GUI 证据链（`scripts/dual_end_test_runner.sh` GUI 段）以 **ClientHarness 桩
TitleScreen**（mojmap 宿主 1.21.1）为被测对象，截图走 scrot → xwd → Java AWT Robot
兜底链（>10240 字节判 `GUI_SHOT=OK`，截图面 `tools/ScreenCapture.java`）；四个
obf 宿主按 `plan.json` 无头跑并如实记 `guiProofOk=false`
（`results/dual_end/summary.json` 的 `guiProofMissingHosts`）。
`ANALYSIS_REPORT.md` §6.1 亦明示："真实 MC 客户端渲染栈（LWJGL/GLFW 帧循环、
纹理上传、着色器）未验证"。

V9.7 的目标即关闭该边界：**启动真实 Mojang 客户端**（piston-meta `client.jar` +
全量 libraries + assets），经 `-javaagent` 挂 NexusLoader，等真实混淆
`TitleScreen(fof).init()` 真被执行，以 **Xvfb 帧缓冲真实截图 + `[NEXUS-GUI-PROOF]`
特征日志** 双证，并对崩溃面零容忍。

## 2. 三件套与职责

| 组件 | 职责（实测） | 关键契约 |
|---|---|---|
| `scripts/fetch_real_client.py` | 真实客户端资产拉取（幂等，SHA1 校验） | 读 `data/version_details/<ver>.json`（piston-meta 版本清单）→ `real_client/<ver>/client-<ver>.jar`、`real_client/<ver>/libraries/...`（按 `rules` 过滤 linux + `natives-linux`，LWJGL natives 解压到 `natives/`）、`real_client/assets/indexes/<idx>.json` + `real_client/assets/objects/<2>/<hash>`（全量，标题界面贴图必需）→ 写 `real_client/<ver>/classpath.txt`（client jar + libraries，换行分隔）与 `real_client/<ver>/launch.properties`（`version/assetIndex/mainClass/natives/assetsDir/javaVersion`）。`--assets-limit N` 可只拉前 N 个对象（0=全量）。版本 json 缺失退出码 2 |
| `scripts/real_client_gui_test.sh` | 真实客户端 GUI 注入验证主脚本（红线 1/2） | 用法 `bash scripts/real_client_gui_test.sh --version 1.21.1 --work <dir> [--timeout 420]`；环境变量 `JDK`（默认 `/home/z/my-project/tools/jdk21`）、`REAL_CLIENT_XMX`（默认 1400M）、`REAL_CLIENT_DISPLAY`（默认 97）。退出码 0=PASS / 1=FAILED / 2=资产缺失 / 64=用法错误 |
| `tools/xwd2png.py` | Xvfb 帧缓冲（XWD1）→ PNG，零外部工具依赖 | `python3 tools/xwd2png.py <in.xwd> <out.png>`；大端 25 字头（100 字节）解析，`file_version` 必须 7、`bits_per_pixel` 必须 32，像素偏移 = `header_size + ncolors*12`，BGRX → PIL `RGBX` → `RGB` → PNG（optimize）；另算 64×64 缩略的非纯色像素占比 `nonblank`（**仅打印**，不参与判定）。依赖 Pillow（沙箱实测 PIL 13.0.0 在位） |

## 3. 执行流水线（脚本阶段 `[1/5]`..`[5/5]`）

1. **资产硬门禁**：`classpath.txt` 缺失 → FATAL 退出 2（提示先跑
   `fetch_real_client.py`）；JDK `bin/java` 缺失 → 退出 2；`launch.properties`
   的 `assetIndex/mainClass/natives` 任一缺失 → FAILED。
2. **虚拟显示**：无可用 `DISPLAY` 时 `Xvfb :97 -screen 0 1024x768x24 -fbdir <work>/fb`，
   轮询（40 × 0.5s）等待 `fb/Xvfb_screen0` 帧缓冲文件就位（截图零外部工具的
   关键——不依赖 scrot/xwd/ImageMagick）。
3. **启动真实客户端 + javaagent**（Round 2 补：启动前预置 `<work>/game/options.txt`
   `onboardAccessibility:false`，跳过首启无障碍引导界面——见 §8.3 缺陷 1；Round 2 终态补：
   `--work` 已在解析参数后绝对化 `WORK="$(cd "$WORK" && pwd)"`（脚本第 42 行，R2-1 落地），
   预置文件现落在真实游戏目录，§8.6 实证引导界面已被跳过）：
   `java -Xmx1400M -Xms512M -XX:MaxMetaspaceSize=384m -Djava.awt.headless=false
   -Dmixin.env.remapRefMap=true -Dnexus.side=client -Dnexus.home=<work>/game
   -Djava.library.path=<natives> -Dorg.lwjgl.librarypath=<natives>
   -javaagent:dist/nexus-loader.jar=nexus.home=<work>/game -cp <classpath.txt>
   <mainClass> --username NexusProof --version <ver> --gameDir ... --assetsDir ...
   --assetIndex ... --accessToken 0 --userType legacy --width 1024 --height 768`，
   stdout/stderr 全量落 `real_client_gui.out`。
4. **轮询（5s 步进，默认 420s 上限）**：命中 `[NEXUS-GUI-PROOF]` 即判 PROOF；
   否则命中 `VerifyError|APPLICATION_ERROR|MixinApplyError|Exception in thread
   "main"` 任一即 FATAL 早停；客户端进程先退出亦早停。
5. **截图 + 断言**：PROOF 后再等 8s（按钮/贴图完成绘制）→
   `tools/xwd2png.py fb/Xvfb_screen0 real_client_screenshot.png` → 字节数 > 50000
   判 `SHOT_OK=1`；随后统计 `crash-reports/` 非空、`VerifyError|APPLICATION_ERROR`
   计数、`Mixin applied to fof` 计数、`was not found` 计数，落
   `real_client_gui.json` 后逐条硬断言（§5）。

## 4. 目标重映射机制（`mixin.env.remapRefMap` → refmap JSON → RemapperChain）

以下调用链为 `lib/sponge-mixin.jar` **javap 实测**（非引述 Mixin 文档）：

| 期 | 环节 | 实测锚点 |
|---|---|---|
| 配置期 | `-Dmixin.env.remapRefMap=true` 对应 `MixinEnvironment$Option.REFMAP_REMAP`（属性名常量 `remapRefMap`，前缀 `mixin.env.`） | `Option` 静态初始化 `ldc "remapRefMap"` / `ldc "env"` |
| 配置期 | `MixinConfig` 初始化：`refMapperConfig` = 插件 `getRefMapperConfig()`，为 null 则取 `mixin.refmap.json` → `ReferenceMapper.read(name)` 载入 **refmap JSON**；非默认 mapper 且 `REFMAP_REMAP` 为真 → `RemappingReferenceMapper.of(env, refMapper)` 包装，构造时绑定 `env.getRemappers()`（`RemapperChain`） | `MixinConfig.<init>` 偏移 97–209 |
| PREPARE 期 | `MixinInfo.readDeclaredTargets` → `DeclaredTarget.of(String 目标, MixinInfo)` → `MixinInfo.remapClassName` → `MixinConfig.remapClassName(classRef, name)` → `RemappingReferenceMapper.remapClassNameWithContext` → `MemberInfo.remapUsing(IRemapper)` → **`RemapperChain.map`** → `NexusIRemapper.map` | `MixinInfo$DeclaredTarget.of` 偏移 12；`MixinInfo.remapClassName` 偏移 9；`MixinConfig.remapClassName` 偏移 27 |
| 兜底层 | `MixinConfig.remapClassName` 对非 `IClassReferenceMapper` 走 `IReferenceMapper.remap(ctx, name)`；默认 mapper（无 refmap JSON 时 `ReferenceMapper.read` 回落 `DEFAULT_MAPPER`）**不会**被包装，目标名不经 RemapperChain | `RemappingReferenceMapper.of`：`isDefault()` 为真即原样返回 |

**NexusLoader 侧挂载**（`src/nexus/mixin/MixinSupport.java`）：
`MixinBootstrap.init()` 之后、任何 `addConfig` 之前，仅 `host.obfuscated()`
为真时调用 `NexusIRemapper.activate(host.version)`——
`MixinEnvironment.getCurrentEnvironment().getRemappers().add(r)`，成功打印
`[NEXUS] Runtime IRemapper active: <N> mappings, host=<版本>`；非混淆宿主绝不挂载。

**数据源与方向**（`src/nexus/translate/NexusIRemapper.java`）：
`-Dmixin.env.refMapRemappingFile=<tiny>` 外部表优先，否则内置
`resources/nexus/obf/runtime_mappings.tiny`（tiny v1：`c\t<obf>\t<mojmap>` /
`m|f` 成员行，`# version <v>` 标记行；实查 203 条类+成员，TitleScreen 五宿主
obf 名 `doy/eeb/fdg/fof/fhk` 按宿主版本消歧）。`map*/mapDesc` = mojmap → obf
（`net.minecraft.client.gui.screens.TitleScreen` → `fof`，`init()V` → `aT_()V`），
`unmap*/unmapDesc` 反向；未知名一律原名直通，任何输入不抛异常。纯 JVM 自检
`NexusIRemapper.selfTest()` 断言 `fof ↔ TitleScreen` 往返、`(Lfof;)V` 描述符双向、
owner 作用域成员消歧。另有资源别名兜底：`NexusMixinService.getResourceAsStream/
getClassBytes` 在 mojmap 资源名不可见时经 `NexusIRemapper.openAliasResource`
返回宿主 obf 字节码（`TitleScreen.class → fof.class`，消灭 PREPARE 期
"target was not found"）。

**入档时点注记（如实）**：树内 `resources/nexus-title-obf.mixins.json` 的五个版本化
mixin 为 `@Mixin(targets = "fof", remap = false)` 形态的**硬 obf 目标**
（`src/nexus/mixin/client/titlescreen/`），配置 JSON 无 `refmap` 键、
`TitleScreenConfigPlugin.getRefMapperConfig()` 返回 null——即现网混淆宿主证据来自
硬 obf 目标 + IRemapper 自检/别名兜底层，§4 的 refmap 重映射链是
`remapRefMap=true` 下 **refmap JSON 在位即生效** 的通道（无 refmap JSON 时回落
默认 mapper，链路不参与目标名解析）。真实客户端脚本已显式带该属性，为后续
refmap JSON 接入预留运行时开关；版本化 mixin 处理器另打印
`[NEXUS-TITLE-MIXIN] <mixin 类名> init TAIL reached` 作处理器级旁证。

**Round 2 更新（refmap 通道已接入，资源与源码实查）**：Round 1 集成后主代理实测期
落码——`resources/nexus-title-mojmap.refmap.json`（内容 `{"mappings": {}}`：空表但为
**非默认** mapper，`RemappingReferenceMapper.of` 的 `isDefault()` 判定为假即包装，
从而让 §4 链路对 `remap = true` 目标生效）；`resources/nexus-title-mojmap.mixins.json`
增 `"refmap": "nexus-title-mojmap.refmap.json"` 键且仅含 `MixinTitleScreen`；
`src/nexus/mixin/client/MixinTitleScreen.java` 改为
`@Mixin(targets = "net.minecraft.client.gui.screens.TitleScreen", remap = true)` +
`@Inject(method = "init()V", at = @At("TAIL"), remap = true)`；`src/nexus/mixin/MixinSupport.java`
title 分片改为**三态决策**（混淆宿主 + `NexusIRemapper.active() != null` + refmap 资源
可见 → 仅注册 mojmap 分片、obf 分片不注册，"单注入不变量"；混淆宿主但前置缺失 →
obf 分片兜底；mojmap 桩宿主 → mojmap 分片）。内置映射表同轮由 SA-1.1 扩为 119,771 条
（`tools/gen_runtime_mappings.py`）。真实客户端日志已实证该链路（§8.4）：
`Remapping refMap nexus-title-mojmap.refmap.json using remapper chain` → `Mixin applied to fof`。

**Round 2 终态更新（PASS 跑的三重根修，源码/资源实查，SA-3.13 入档）**：
（a）**RemapperChain 全相位挂载**——`src/nexus/translate/NexusIRemapper.java` 的 `activate()` 原先只挂
`getCurrentEnvironment()`（boot 期 = PREINIT 相位），而 Mixin 的 `RemapperChain` 是
`MixinEnvironment` **实例级**（PREINIT / INIT / DEFAULT 各一份），配置与注入器在 DEFAULT 相位
读链 → DEFAULT 链为空，目标类名与注入成员名全部不重映射（SA-2.1 自检实证：PREINIT size=1 /
INIT size=0 / DEFAULT size=0）。现对三相位逐一 `MixinEnvironment.getEnvironment(phase).
getRemappers().add(r)`（按实例 identity 去重，幂等；单相位失败仅 WARN）。
（b）**版本化 refmap JSON ×5**——`resources/nexus-title-mojmap-{1.16.5,1.18.2,1.20.4,1.21.1,
24w06a}.refmap.json`，各含 `nexus/mixin/client/MixinTitleScreen` 的 `init()V` → `b()V` /
`b()V` / `aN_()V` / `aT_()V` / `aO_()V`（按宿主 obf init 名）；`src/nexus/mixin/
TitleScreenConfigPlugin.getRefMapperConfig()` 在混淆宿主 + `remapPathActive()` 时按版本返回
对应文件名（mojmap/桩宿主回落空表 `nexus-title-mojmap.refmap.json`）。`nexus-title-mojmap.
mixins.json` 现为 `{"required": false, "minVersion": "0.8", "package": "nexus.mixin.client",
"plugin": "nexus.mixin.TitleScreenConfigPlugin", "compatibilityLevel": "JAVA_17",
"mixins": ["MixinTitleScreen"], "injectors": {"defaultRequire": 1}}`——**不再写死 `refmap` 键**
（MixinConfig 在 JSON 无该键时以插件 `getRefMapperConfig()` 为准，javap 实测初始化序）。
（c）**`injectors.defaultRequire = 1`**——注入点解析失败由"静默跳过"变为显式报错，杜绝
"Mixin applied 但注入点丢失"的假阳性。真实客户端日志实证（§8.6）：
`TitleScreenConfigPlugin: versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json
(init()V -> aT_ ()V)` → `Remapping refMap nexus-title-mojmap-1.21.1.refmap.json using remapper
chain` → `Mixin applied to fof` → `[NEXUS-GUI-PROOF] ... Children count: 8` → `9`。

**按钮注入三修（Round 2 终态，`src/nexus/hooks/NexusHooks.java` / `src/nexus/gui/TitleScreenHook.java`）**：
（a）**trampoline 内核加载器优先**——`MixinSupport.boot` 反射调用 `NexusHooks.setKernelLoader`
注入 nexus-kernel URLClassLoader 引用（日志 `TitleScreen trampoline kernel loader armed
(nexus-kernel)`）；`onTitleScreenInit` 委托 `TitleScreenHook.onInit` 时先经内核加载器
`Class.forName("nexus.gui.TitleScreenHook", true, kernel)`，screen 加载器兜底（实测教训：
app 加载器能看见 agent-jar 副本却看不见 `lib/asm.jar` → NCDFE）。
（b）**Button Builder API 兜底**——`newButton` 先 `getDeclaredConstructor(int,int,int,int,
Component,OnPress,Narration)+setAccessible`（7 参构造器在混淆宿主上非 public，真实 1.21.1
实证 `NoSuchMethodException`），再兜底 `Button$Builder`：`builder(Component, OnPress)` →
`bounds(4, 4, 120, 20)` → `build()`（obf 名取系统属性 `nexus.obf.builder/bounds/build`，缺省按
1.20.4+ 家族约定 `a`/`a`/`a`；`resources/nexus/obf/titlescreen.properties` 现无该三键）。
（c）**`findAdd` protected 上溯**——`addRenderableOnly` 在 1.21.1 为 protected（`fod.a(fjp)`），
`getMethod` 只返回 public 必 miss；改 `getDeclaredMethod + setAccessible` 沿类层次逐层上溯。

## 5. 红线断言清单（`scripts/real_client_gui_test.sh` 第 175–181 行——Round 4 实查，脚本现 185 行；Round 2 终态为第 169–175 行/179 行；缺一即 FAILED）

| # | 断言 | 判定 | 失败原因串 |
|---|---|---|---|
| 1 | 特征日志 PROOF | `real_client_gui.out` 含 `[NEXUS-GUI-PROOF]`（`NexusHooks.onTitleScreenInit` 打印，`Children count` 纯反射计数） | `no [NEXUS-GUI-PROOF] in real client log` |
| 2 | 真实截图 | `real_client_screenshot.png` 存在且 **> 50000 字节**（Xvfb 帧缓冲，非 AWT Robot 模拟帧） | `real screenshot missing or <=50000 bytes` |
| 3 | 崩溃报告 | `<work>/game/crash-reports/` 不存在或为空 | `crash-reports/ non-empty` |
| 4 | 致命标记 | `VerifyError\|APPLICATION_ERROR` 命中数 = 0 | `VerifyError/APPLICATION_ERROR markers present` |
| 5 | 目标缺失 | `was not found` 命中数 = 0（Mixin 目标解析失败零容忍） | `@Mixin target ... was not found (runtime remap broken)` |
| 6 | 织入证据 | `Mixin applied to <期望 obf 名>` 命中数 ≥ 1（第 161 行 `grep -c "Mixin applied to $EXPECTED_OBF"`；`EXPECTED_OBF` 第 62–66 行按版本自 `resources/nexus/obf/titlescreen.properties` 的 `<ver>.target` 解析：1.21.1=fof / 1.20.4=fdg / 1.18.2=eeb / 1.16.5=doy / 24w06a=fhk，缺省 fof——V9.7 R3 修正，此前硬编码 fof 在 1.20.4 上假阴性，见 §8.7.1） | `Mixin applied to fof evidence missing`（文案仍写死 fof，R4-2） |

字面量与 `scripts/gate_literals.py` 共享契约同义（`GUI_PROOF` = `[NEXUS-GUI-PROOF]`，
`NEGATIVE_MARKERS` = `VerifyError`/`APPLICATION_ERROR`），但脚本内为独立 grep
常量，**未**接入单一来源（见 §7 REQUEST）。

## 6. 产物与结构化判定（`--work` 目录）

| 文件 | 内容 |
|---|---|
| `real_client_gui.out` | 真实客户端全量 stdout/stderr（含 `[NEXUS-GUI-PROOF]`、`Mixin applied to fof`、Nexus 内核日志） |
| `real_client_screenshot.png` | 真实标题界面截图（Xvfb 帧缓冲 → PNG） |
| `real_client_gui.json` | `{"verdict":"PASS|FAILED","proof":0|1,"screenshot":0|1,"shotBytes":N,"crashReports":0|1,"fatalMarkers":N,"mixinAppliedFoF":N,"targetMissing":N,"elapsedSec":N}` |
| `xvfb.out` / `shot.log` / `fb/Xvfb_screen0` / `game/` | Xvfb 日志 / 截图转换日志 / 原始帧缓冲 / 客户端游戏目录（含 `crash-reports/`） |

成功终态行：`REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)`；
失败终态行：`REAL-CLIENT-GUI: FAIL (<原因>)`。

## 7. 状态、诚实边界与 REQUEST

> Round 2 补注：本节为 Round 1 入档时点状态；真跑进展与两个真实缺陷见 §8.1–8.5，
> **Round 2 终态 `REAL-CLIENT-GUI: PASS` 见 §8.6**。
> `classpath.txt`/`launch.properties` 已由 `scripts/fetch_real_client.py` 生成
> （`real_client/1.21.1/`，56 行 classpath = client jar + 55 库）。REQUEST #1（有显示
> 环境截图分支跳过）与 REQUEST #3（字面量单一来源）仍开放；REQUEST #2 的 nonblank
> 判定在 §8 中作为人工复核指标使用（引导界面 0.887 / 标题界面 0.753——再次证明它不能区分
> 画面内容，标题界面判别以 `[NEXUS-GUI-PROOF]` 为准）；REQUEST #4（refmap JSON）已落地
> 并在 Round 2 终态升级为版本化 refmap ×5（§4 更新）。

- **状态（Round 1 入档时点；Round 2 终态 PASS 见 §8.6）**：三件套已入树（脚本/工具逐行核对），`real_client/1.21.1/` 已有
  `client-1.21.1.jar` + `libraries/` + `natives/`；`classpath.txt` 与
  `launch.properties` 由 `fetch_real_client.py` 生成（入档时未在树）。
  入档时树内**无** `real_client_gui.json` / `real_client_screenshot.png`，
  **不宣称 PASS**；真跑前置：`bash scripts/build.sh` 产出 `dist/nexus-loader.jar`、
  Xvfb（沙箱 `/usr/bin/Xvfb` 在位）、Pillow（在位）。
- **设计缺口（如实）**：脚本在已有可用 `DISPLAY`（`xdpyinfo` 成功）时复用该显示并
  置 `FB_DIR=""`——第 5 阶段截图分支随之跳过，`SHOT_OK` 必为 0 → 必 FAILED。
  无头 CI 环境不受影响；有显示环境需改走 xwd/`tools/ScreenCapture.java` 兜底
  （REQUEST #1）。
- `tools/xwd2png.py` 的 `nonblank` 占比只打印不判定；"空白大截图"盲区由 50000
  字节阈值部分覆盖（REQUEST #2：评估把 nonblank 纳入判定）。
- REQUEST #3：脚本字面量接入 `scripts/gate_literals.py` 单一来源（与
  master/judge/modpack runner 三消费方同契约）。
- REQUEST #4：混淆宿主 refmap JSON（配置 `refmap` 键或插件 `getRefMapperConfig`）
  若需让 §4 链路对 `remap = true` 目标生效，必须提供非默认 refmap JSON；是否
  接入由主代理裁定（当前硬 obf 目标路径不依赖它）。**→ 已落地并升级**：Round 2
  终态为版本化 refmap ×5，由插件 `getRefMapperConfig()` 按宿主版本返回（§4 更新）。

## 8. 实测记录（Round 2 三轮真跑：首启引导界面 → 修复后 FAIL → 终态 PASS；§8.1–8.5 由 SA-2.15 入档 2027-01-02，§8.6 PASS 终态由 SA-3.13 Round 3 入档；全部取自树内真实产物）

> 口径：本节数字均可在当前沙箱复算——截图 PNG 字节数/尺寸/nonblank/MD5 以
> `tools/xwd2png.py` 同一算法与 `md5sum` 复算；日志行以 `results/real_gui/real_client_gui.out`
> 原文为据；源码/资源以树内实查为据。**§8.1–8.5 为中间态实录（当时终态
> `REAL-CLIENT-GUI: FAIL (no [NEXUS-GUI-PROOF] in real client log)`）；§8.6 为
> Round 2 终态 `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)`，
> 六条红线全部满足——以 §8.6 为准。**

### 8.1 环境

| 项 | 实测值 |
|---|---|
| 被测客户端 | 真实 Mojang 1.21.1（piston-meta）：`real_client/1.21.1/client-1.21.1.jar`（26,836,906 B）+ `real_client/1.21.1/libraries/`（55 库）+ `natives/`；`classpath.txt` 56 行（client jar + 55 库）、`launch.properties`（`assetIndex=17`、`mainClass=net.minecraft.client.main.Main`、`javaVersion=21`）由 `scripts/fetch_real_client.py` 生成；`real_client/assets/` 索引 17 对象全量 |
| JDK | `/home/z/my-project/tools/jdk21`，运行时日志 `java=OpenJDK 64-Bit Server VM 21.0.13.1` |
| 显示 | `Xvfb :97 -screen 0 1024x768x24 -fbdir <work>/fb`（无头沙箱，无既有 `DISPLAY`）；帧缓冲 `fb/Xvfb_screen0` 3,148,960 B（= 1024×768×4 + 3,232 B XWD 头） |
| GL | Mesa gallium 25.0.7 软件光栅（`/usr/lib/x86_64-linux-gnu/dri/swrast_dri.so` llvmpipe；沙箱无 GPU）。客户端日志 `Backend library: LWJGL version 3.3.3+5`，GL 上下文在 Xvfb 上建立并真实出帧（纹理图集 `Created: 1024x512x4 minecraft:textures/atlas/blocks.png-atlas` 等 14 行）。渲染器字串未进入日志，"llvmpipe"为环境推断（唯一可用 DRI 驱动）而非日志实证 |
| 挂载 | `-javaagent:dist/nexus-loader.jar=nexus.home=<work>/game`，`-Dmixin.env.remapRefMap=true -Dnexus.side=client`，`-Xmx1400M -Xms512M`；`--width 1024 --height 768` |
| 脚本调用 | `bash scripts/real_client_gui_test.sh --version 1.21.1 --work results/real_gui --timeout 600`（`--work` 为**相对路径**——见 8.5 根因） |

### 8.2 首次渲染证据（引导界面）

Round 1 集成后首跑（2027-01-02 05:39Z / 05:46Z 两次，Xvfb 帧缓冲 → `tools/xwd2png.py`
→ PNG）：

| 项 | 实测值 |
|---|---|
| PNG | 1024×768 RGB，**215,721 字节**（两次产物 `/tmp/preview.png` / `/tmp/preview2.png` 字节数相同，MD5 `0c0613ad3315e727da114271f1e851cc`——引导界面为静态画面，帧间稳定） |
| nonblank | **0.887**（`tools/xwd2png.py` 64×64 缩略非纯色像素占比；本档以同一函数对 PNG 复算 = 0.887，一致） |
| 画面判读 | **首次启动无障碍引导界面**——本档以 VLM（`z-ai vision`，glm-5.3-flash）对 PNG 判读：可见 MINECRAFT / JAVA EDITION 标志、"Welcome to Minecraft!"、"Would you like to enable the Narrator or visit the Accessibility Settings?"，按钮 `Narrator: OFF` / `Accessibility Settings...` / `Language...` / `Continue`；**不是**标题界面（无 Singleplayer/Multiplayer）。旁证：脚本预置 `options.txt` 的注释原文"客户端停在 'Welcome to Minecraft!' 引导界面" |
| 内核侧 | `BASE-VERSION: 1.21.1 (from L3)`、`MIXIN-PIPELINE ONLINE`、`Mixin applied to nexus.core.Sentinel`；**无** `[NEXUS-GUI-PROOF]`，**无** `Mixin applied to fof`（门控 skip，见 8.3 缺陷 2） |

结论：真实客户端在 NexusLoader javaagent 挂载下**可启动、可建窗、可真实渲染**（崩溃面
零：无 `crash-reports/`、无 `VerifyError`/`APPLICATION_ERROR`）；但证据对象不是
`TitleScreen`，红线 ①/⑥ 不满足，故不构成 PASS。

### 8.3 发现的真实缺陷与修复状态（Round 2 中段时点；终态两缺陷均已闭环——见 §8.5 状态与 §8.6）

| # | 缺陷（现象 → 根因） | 修复（树内实查） | 复跑后状态 |
|---|---|---|---|
| 1 | **引导界面阻塞 TitleScreen**：首次启动客户端进入无障碍引导界面而非标题界面，`TitleScreen.init()` 永不执行 → 红线 ① 不可能满足（截图正常但无 PROOF） | `scripts/real_client_gui_test.sh` [3/5] 段在启动前写 `<work>/game/options.txt`：`onboardAccessibility:false`（脚本第 84–89 行，带实测注释） | **未生效**——被脚本路径缺陷击穿（根因见 8.5 R2-1）：客户端实际游戏目录是 `<work>/game/results/real_gui/game/`（无 options.txt），预置文件从未被读取；复跑终帧 MD5 与首跑完全相同，VLM 判读仍为引导界面 |
| 2 | **`TitleScreenConfigPlugin` 可见性门控 skip 重映射路径**：`src/nexus/mixin/TitleScreenConfigPlugin.java` `shouldApplyMixin` 旧逻辑在混淆宿主上 `obfTarget != null` 即对 mojmap `MixinTitleScreen` 返回 skip（"仅当 mojmap 类可见且无混淆映射生效时应用"）——但 V9.7 IRemapper 主路径恰恰是在混淆宿主上把 mojmap 目标名重映射为 fof，插件 skip 使 fof `changed=false`、按钮/菜单缺失（源码注释原文："真实客户端菜单缺失的直接根因"） | 新增 `remapPathActive()`：`System.getProperty("mixin.env.remapRefMap")` 为 true **且** `nexus.translate.NexusIRemapper.active() != null`（与 `MixinSupport.boot` 三态决策同一前置条件，"单一事实源"）；`obfTarget != null` 分支改为 `return remapPath`，日志二分 `APPLY (V9.7 IRemapper remap path: ...)` / `skip (obf host, IRemapper path inactive)` | **已生效**——复跑日志 `F3 GUI mixin gate: nexus.mixin.client.MixinTitleScreen target=net.minecraft.client.gui.screens.TitleScreen -> APPLY (V9.7 IRemapper remap path: ... -> fof)` → `Mixin applied to fof` / `Mixin transform fof: 12492B -> 13055B (changed=true)` |

### 8.4 修复后复跑实测（05:50Z 起跑，`--work results/real_gui --timeout 600`，06:00:52Z 终态）

日志 `results/real_gui/real_client_gui.out`（22,606 B）关键行时序（原文）：

| 时刻 (UTC) | 日志行 | 意义 |
|---|---|---|
| 05:50:43.394 | `F3 GUI target registered: fof.aT_() for 1.21.1 (applied by MixinTitleScreen_* via TitleScreenConfigPlugin)` | 宿主探测：TitleScreen=fof，init=aT_ |
| 05:50:44.079 | `[NEXUS] Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.21.1` | §4 IRemapper 挂载（SA-1.1 全量表） |
| 05:50:44.118 | `title shard registered: nexus-title-mojmap.mixins.json (V9.7 IRemapper path: targets remapped net.minecraft.client.gui.screens.TitleScreen -> fof, init -> 1.21.1; obf shard NOT registered — single-injection invariant)` | `MixinSupport` 三态决策走 ① 分支 |
| 05:50:44.290 | `F3 GUI mixin gate: nexus.mixin.client.MixinTitleScreen target=net.minecraft.client.gui.screens.TitleScreen -> APPLY (V9.7 IRemapper remap path: ... -> fof)` | 缺陷 2 修复生效 |
| 05:50:44.291 | `[NEXUS] Runtime IRemapper alias: net/minecraft/client/gui/screens/TitleScreen.class -> fof.class (mojmap name transparently resolved to obf host class)` | 别名兜底层命中 |
| 05:50:44.430 | `nexus-report.json written to .../results/real_gui/game/results/real_gui/game/nexus-report.json` | **路径二次解析的日志实证**（实际 cwd=gameDir 相对路径叠加） |
| 05:50:50 | `Remapping refMap nexus-title-mojmap.refmap.json using remapper chain`（Mixin DEBUG） | §4 refmap 通道实证（非默认 mapper 被包装） |
| 05:50:50 | `Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fof` | Mixin 以重映射后的 fof 为目标 |
| 05:50:50.588 | `[NEXUS] Mixin applied to fof` + `Mixin transform fof: 12492B -> 13055B (changed=true)` | **红线 ⑥ 满足**，fof 字节码真实变更 |
| 05:50:56 | 纹理图集 14 行 `Created: ...-atlas`；随后 ALSA `cannot find card '0'` / `Unknown PCM default`（无声卡，预期） | 资源重载完成；此后至进程被杀**再无日志行** |
| 06:00:50 | `== [5/5] capturing screenshot` → `screenshot: results/real_gui/real_client_screenshot.png (215721 bytes)` → `PROOF=0 SHOT_OK=1 crashReports=0 fatalMarkers=0 mixinAppliedFoF=1 targetMissing=0` | 600s 轮询超时后截图 + 断言 |
| 06:00:52 | `REAL-CLIENT-GUI: FAIL (no [NEXUS-GUI-PROOF] in real client log)` | **终态 FAILED** |

红线对照（终态，`results/real_gui/real_client_gui.json` = `{"verdict":"FAILED","reason":"no [NEXUS-GUI-PROOF] in real client log"}`）：

| # | 断言 | 实测 | 判定 |
|---|---|---|---|
| ① | `[NEXUS-GUI-PROOF]` | 命中 0 | **FAIL**（客户端停在引导界面，`TitleScreen.init()` 未执行） |
| ② | 截图 > 50000 B | `real_client_screenshot.png` 215,721 B，1024×768，nonblank 0.887 | 满足（但画面为引导界面——字节阈值无法区分，见 R2-3） |
| ③ | `crash-reports/` 空 | 目录不存在 | 满足 |
| ④ | `VerifyError\|APPLICATION_ERROR` = 0 | 0 | 满足 |
| ⑤ | `was not found` = 0 | 0 | 满足 |
| ⑥ | `Mixin applied to fof` ≥ 1 | 1 | **满足** |

终帧判读：`results/real_gui/real_client_screenshot.png` **MD5 `0c0613ad…` 与 8.2 的首跑截图
完全相同**；VLM 判读为无障碍引导界面（"Welcome to Minecraft!" + Narrator: OFF /
Accessibility Settings... / Language... / Continue）。即缺陷 1 的修复（预置
`options.txt`）在复跑中**未生效**。

**根因（树内实证，非推测）**：`scripts/real_client_gui_test.sh` 在 [3/5] 段执行
`( cd "$GAME_DIR" && exec java ... --gameDir "$GAME_DIR" -Dnexus.home=$GAME_DIR ...)`，
而 `GAME_DIR="$WORK/game"` 随 `--work results/real_gui` 为相对路径——`cd` 之后相对的
`--gameDir` / `nexus.home` 被二次解析为 `<work>/game/results/real_gui/game/`。实证：
该目录下有客户端真实写出的 `logs/`、`saves/`、`resourcepacks/`、`downloads/` 与内核的
`nexus-report.json`/`nexus-loader.log`，**没有 `options.txt`**；预置的
`<work>/game/options.txt`（27 B，`onboardAccessibility:false`）在真实游戏目录之外从未
被读取 → 客户端以默认 `onboardAccessibility=true` 进入引导界面。

如实附注：Mixin DEBUG 行 `Class version 65 required is higher than ... (JAVA_17 supports
class version 61)`（compatLevel 提示，未阻断注入）；轮询 600s 内进程存活、CPU 高位、
RSS ≈ 1.2 GB（`-Xmx1400M`），帧缓冲持续刷新——画面为静态引导界面，不代表卡死。

### 8.5 REQUEST（Round 2 新增，按优先级；状态由 SA-3.13 按 Round 2 终态补注）

- **R2-1（阻断级，一行修法）**：`scripts/real_client_gui_test.sh` 对 `--work` 取绝对路径
  （`WORK="$(realpath "$WORK")"`，在解析参数后、派生 `GAME_DIR` 前），消除 `cd
  "$GAME_DIR"` + 相对 `--gameDir`/`nexus.home` 的二次解析。修复后预置 `options.txt`
  才会落在真实游戏目录，引导界面才会被跳过——这是当前 `[NEXUS-GUI-PROOF]` 缺失的
  **直接根因**（本代理无该脚本写权限，不改）。**→ 已落地**：脚本第 42 行
  `WORK="$(cd "$WORK" && pwd)"`，§8.6 实证 `home=/home/z/my-project/nexus-main/results/real_gui/game`
  与 `<work>/game/options.txt` 在位，引导界面被跳过。
- R2-2：R2-1 修复后复跑；若 PROOF 仍缺失，再按 8.4 的日志断点（资源重载完成后无新行）
  排查 `setScreen(TitleScreen)` 之前的路径（OpenAL/无声卡、GC 压力等为候选，均未验证）。
  **→ 已消解**：R2-1 修复后复跑直接 PASS（§8.6）；无声卡仅产生 `Error starting SoundSystem`
  ERROR 行，客户端继续进入标题界面，不阻断。
- R2-3：`tools/xwd2png.py` 的 nonblank 对非标题界面同样给出高占比（引导界面 0.887），
  只能证明"画面非空"、不能证明"到达标题界面"；不建议把它升级为 PASS 判定
  （§7 REQUEST #2 的结论），标题界面判别应依赖 `[NEXUS-GUI-PROOF]`。**→ 维持**：标题界面
  截图 nonblank=0.753，与引导界面同量级，再次印证不可作判据。
- R2-4：`real_client_gui.json` 建议补 `screenshotMd5` 字段，使"帧未变化"可直接机检
  （本次靠人工 `md5sum` 比对才发现引导界面仍在）。**→ 仍开放**：终态 JSON 仍无该字段。

### 8.6 Round 2 终态：`REAL-CLIENT-GUI: PASS`（2027-01-02 06:41Z；SA-3.13 Round 3 入档）

> 证据全部取自树内 `results/real_gui/` 产物（06:41Z 跑，三件套原样落盘）与源码/资源实查；
> 本节入档时未启动任何游戏进程。

**终态产物**：`results/real_gui/real_client_gui.json` =
`{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":478338,"crashReports":0,"fatalMarkers":0,
"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":15}`——起跑到命中 PROOF **15s**
（此前复跑 600s 超时 FAIL），随后 8s 截图 + 断言全部通过，脚本退出码 0、终态行
`REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)`。

**红线对照（终态）**：

| # | 断言 | 实测（`results/real_gui/`） | 判定 |
|---|---|---|---|
| ① | `[NEXUS-GUI-PROOF]` | 命中 **4** 行（两个 init 轮次 × [trampoline 先计 / Hook 注入后复计]）：`Children count: 8` → `9`，再 `8` → `9`（06:41:27） | **PASS** |
| ② | 截图 > 50000 B | `real_client_screenshot.png` **478,338 B**，1024×768 RGB，nonblank 0.753，MD5 `5f68fc2a654cf0f10be0ec58159929de`（`shot.log`：`XWD2PNG OK ... 1024x768 478338 bytes nonblank=0.753`） | **PASS** |
| ③ | `crash-reports/` 空 | `<work>/game/crash-reports/` 不存在 | **PASS** |
| ④ | `VerifyError\|APPLICATION_ERROR` = 0 | 0 | **PASS** |
| ⑤ | `was not found` = 0 | 0 | **PASS** |
| ⑥ | `Mixin applied to fof` ≥ 1 | 1（`Mixin transform fof: 12492B -> 13070B (changed=true)`） | **PASS** |

**截图判读（`results/real_gui/real_client_screenshot.png`）**：本档以 VLM（`z-ai vision`，
glm-5.3-flash）对 PNG 实判——**"Nexus Loader" 按钮位于标题界面左上角**（独立灰色按钮，
非原版元素；对应 `TitleScreenHook.newButton` 的 `bounds(4, 4, 120, 20)`）；**Singleplayer /
Multiplayer / Minecraft Realms 三主按钮与全景背景正常渲染**，底行 Options... / Quit Game 与
左右两个图标按钮、MINECRAFT / JAVA EDITION 标志、青色闪烁标语、左下 "Minecraft 1.21.1"、
右下 Mojang 版权行均在；**不是**无障碍引导界面（无 "Welcome to Minecraft!"）。像素旁证
（Pillow 抽样）：按钮区（GUI 4,4 / 120×20，GUI scale 2 ≈ 像素 8,8–248,48）中心灰
`(118,118,118)`，其右侧 `(52,55,57)` / 下方 `(37,40,43)` 为暗色全景区——按钮独立于全景绘制。
与 §8.2/§8.4 引导界面截图（215,721 B，MD5 `0c0613ad…`）为**不同帧**。

**日志时序（`results/real_gui/real_client_gui.out`，23,247 B，原文）**：

| 时刻 (UTC) | 日志行 | 意义 |
|---|---|---|
| 06:41:13.937 | `BASE-VERSION: 1.21.1 (from L3)` | 宿主版本探测 |
| 06:41:14.071 | `NexusLoader 2.0.0 booting: home=/home/z/my-project/nexus-main/results/real_gui/game` | **R2-1 生效**：`--work` 已绝对化，游戏目录不再嵌套 |
| 06:41:14.816 | `[NEXUS] Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.21.1` | §4 IRemapper（全相位挂载） |
| — | `[NexusLoader] TitleScreen trampoline kernel loader armed (nexus-kernel)` | 按钮三修（a）：内核加载器注入 |
| 06:41:14.908 | `title shard registered: nexus-title-mojmap.mixins.json (V9.7 IRemapper path: targets remapped ... -> fof, init -> 1.21.1; obf shard NOT registered — single-injection invariant)` | 三态决策走 IRemapper 分支 |
| 06:41:15.010 | `TitleScreenConfigPlugin: versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` | 三重根修（b）：版本化 refmap 选中 |
| 06:41:15 | `Remapping refMap nexus-title-mojmap-1.21.1.refmap.json using remapper chain`（Mixin DEBUG） | refmap 经 RemapperChain 重映射 |
| 06:41:15.110 | `F3 GUI mixin gate: nexus.mixin.client.MixinTitleScreen target=net.minecraft.client.gui.screens.TitleScreen -> APPLY (V9.7 IRemapper remap path: ... -> fof)` | 门控放行（§8.3 缺陷 2 修复） |
| 06:41:15.304 | `nexus-report.json written to /home/z/my-project/nexus-main/results/real_gui/game/nexus-report.json` | 路径不再嵌套（对照 §8.4 的 `.../game/results/real_gui/game/`） |
| 06:41:21 | `Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fof` | Mixin 以 fof 为目标 |
| 06:41:21.321 | `[NEXUS] Mixin applied to fof` + `Mixin transform fof: 12492B -> 13070B (changed=true)` | 红线 ⑥ |
| 06:41:21 | `Environment: ... name=PROD` / `Setting user: NexusProof` / `Backend library: LWJGL version 3.3.3+5` | 客户端进入渲染初始化 |
| 06:41:22 | `Reloading ResourceManager: vanilla` → 06:41:26–27 纹理图集 `Created: ...-atlas` ×14 | 资源重载完成 |
| 06:41:26 | ALSA `cannot find card '0'` ×2 → `Error starting SoundSystem. Turning off sounds & music`（`IllegalStateException: Failed to open OpenAL device`） | 沙箱无声卡，客户端关闭声音后**继续**进入标题界面（不在致命标记契约内） |
| 06:41:27 | `[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 8` → `F3 GUI: TitleScreen init() injected successfully. Nexus button added.` → `[NEXUS-GUI-PROOF] ... Children count: 9`；随后第二个 init 轮次重复 `8` → `9` | **红线 ①**：trampoline 在 init 尾先计 children=8，`TitleScreenHook` 注入按钮后复计=9——按钮真实加入 Screen children |
| — | 脚本 `[5/5]`：`shot.log` = `XWD2PNG OK /home/z/my-project/nexus-main/results/real_gui/real_client_screenshot.png 1024x768 478338 bytes nonblank=0.753`；断言落盘 `real_client_gui.json` verdict=PASS | **终态 PASS**（脚本 stdout 未落盘，以 JSON 与 shot.log 为据） |

**达成路径（三重根修 + 按钮三修 + 脚本修复，详见 §4 / §3）**：① `NexusIRemapper` 的 `activate()`
对 PREINIT / INIT / DEFAULT 三相位全部挂载（原只挂 PREINIT → DEFAULT 链空，注入成员名不重映射）；
② 版本化 refmap JSON ×5 + 插件按版本返回（`init()V → aT_()V`）；③ `injectors.defaultRequire=1`；
④ trampoline 内核加载器优先；⑤ Button Builder API 兜底；⑥ `findAdd` protected 上溯；
⑦ 脚本 `--work` 绝对化（R2-1）。

**诚实边界（如实）**：
- 本次仅 **1.21.1** 一个真实混淆宿主跑通；1.16.5 / 1.18.2 / 1.20.4 / 24w06a 的版本化 refmap
  已入树但**未在真实客户端上实证**。**→ Round 4 更新**：1.20.4（fdg）已实证，见 §8.7；1.16.5 /
  1.18.2 / 24w06a 仍未实证。
- 按钮证明到"**渲染入 Screen children + 截图可见**"为止；**点击**回调
  （`NexusHooks.onNexusButtonPressed` → `[NexusLoader] Nexus button pressed on TitleScreen (real client)`）
  未在真实客户端上实证（脚本无输入注入）。
- 两个 init 轮次各注入一次（children 8→9 两次）：Minecraft 在窗口尺寸确定后会重建 Screen
  并再次 `init()`，与日志时序一致，但本档未单独验证其成因（若为同一实例二次 init，则两按钮
  同位 `4,4` 重叠、视觉不可区分；若为重建的新实例则旧实例随之丢弃）；VLM 判读左上角可见
  "Nexus Loader" 按钮，未报告第二个。
- 日志中的 `TranslationEngine unavailable (mappings missing for 1.21.1): cross-version rewrite
  DISABLED`（WARN）、compatLevel DEBUG 提示、ALSA/OpenAL 无声卡 ERROR 均未阻断本次证明链，
  但属如实存世的非绿项。
- 截图判定仍以 VLM 人工复核为准（nonblank 不作判据，R2-3）；`real_client_gui.json` 仍无
  `screenshotMd5`（R2-4 开放）。

### 8.7 多版本验证（Round 4：1.20.4 fdg 实证 + 1.21.1 复跑；SA-4.13 入档 2027-01-02；Round 6 SA-6.16 补录 §8.7.1 升级与 §8.7.2 第四跑）

> 口径：本节按**证据分级**陈述——**(A)** 树内产物可复算；**(B)** 树内资源/脚本实查；**(C)** 主代理
> 调度口径、树内无产物。本节入档**未启动任何游戏进程**，VLM 判读与 Pillow 抽样均对既有 PNG
> 只读执行。

#### 8.7.1 1.20.4（fdg / aN_）

| 项 | 实测 / 实查 | 级别 |
|---|---|---|
| 资产 | `real_client/1.20.4/client-1.20.4.jar` 24,445,539 B；`libraries/` 52 库（SA-3.16：59,280,537 B，SHA1 全对）；`classpath.txt` 53 项（52 行，末行无换行）；`launch.properties` = `version=1.20.4` / `assetIndex=12` / `mainClass=net.minecraft.client.main.Main` / `natives=.../real_client/1.20.4/natives` / `assetsDir=.../real_client/assets` / `javaVersion=17`；`real_client/assets/indexes/12.json` 438,086 B（3813 对象全量，index 12 独有 14 个 / 5,418,330 B，含标题全景 `textures/gui/title/background/panorama_0..5.png`） | A |
| 重映射路径 | 目标 `TitleScreen → fdg`，注入成员 `init()V → aN_()V`：`resources/nexus-title-mojmap-1.20.4.refmap.json` = `{"mappings": {"nexus/mixin/client/MixinTitleScreen": {"init()V": "aN_()V"}}}`；`resources/nexus/obf/titlescreen.properties` 含 `1.20.4.target=fdg` / `1.20.4.init=aN_` / `1.20.4.button=exg` / `1.20.4.add=a` / `1.20.4.renderable=eyj` / `1.20.4.component=vf` / `1.20.4.onPress=exg$c` 等 10 键（与 1.21.1 的 fof / aT_ / fim 同构；1.16.5 与 1.18.2 仅 5 键）；内置映射表 `resources/nexus/obf/runtime_mappings.tiny` 第 97 行 `# version 1.20.4` 块首行即 `c\tfdg\tnet.minecraft.client.gui.screens.TitleScreen`（`tools/gen_runtime_mappings.py` 生成） | B |
| 脚本 R3 修正 | `scripts/real_client_gui_test.sh` 第 62–66 行：`EXPECTED_OBF` 按 `$VERSION.target` 从上述 properties 解析（1.21.1=fof / 1.20.4=fdg / 1.18.2=eeb / 1.16.5=doy / 24w06a=fhk，缺省 fof），第 66 行打印 `expectedObfTitle=<obf>`；第 161 行 `MIXIN_APPLIED` 改为 `grep -c "Mixin applied to $EXPECTED_OBF"`。脚本注释原文记录动机："dual_end 默认 CLIENT_HOST=1.20.4，硬编码 fof 会误判（fdg 注入成功却 FAIL 实证）"——即修正前 1.20.4 跑曾因红线 ⑥ 的 fof 字面量产生**假阴性**。残留（仅文案，不影响判定）：第 181 行失败原因串与第 184 行 PASS 终态行仍写死 "fof"，JSON 键名沿用 `mixinAppliedFoF`（对 1.20.4 实为 fdg 命中数）——R4-2 | B |
| 截图（Round 4 入档时点，历史） | `/tmp/fdg_check.png`（主代理 07:21Z 产物，**仓库树外**）：1024×768 RGB，**528,701 B**，MD5 `56febe1fc415c01d367c7d52d5cb52a2`，`tools/xwd2png.py` 同一算法 nonblank=**0.972**（三张标题界面截图中最高）。VLM（`z-ai vision`，glm-5.3-flash）实判：**主标题界面**（非无障碍引导）；"Nexus Loader" 按钮**左上角**（非原版元素）；Singleplayer / Multiplayer / Minecraft Realms / Options… / Quit Game、地球（语言）与无障碍两个图标按钮、青色斜体标语（右缘裁切，长标语常态）、MINECRAFT 标志、全景背景；**左下 "Minecraft 1.20.4"**，右下 "Copyright Mojang AB. Do not distribute!"；无明显渲染破损（全景地平线附近一小块亮斑，判读为全景素材）。Pillow 实测：按钮亮灰体 `(111,111,111)` + 1px 高亮边 `(171,171,171)` 的像素包围盒 (15,15)–(368,68)，≈ GUI scale 3 下 `bounds(4, 4, 120, 20)` 的 (12,12)–(372,72)；文字区白色字形 `(255,255,255)` + 暗阴影 `(63,63,63)` 位于 x≈87–305；按钮右侧 x≥372 为暗色全景 `(35,15,40)`。三张截图（本张 / 1.21.1 dual_end / 1.21.1 `results/real_gui/`）的按钮几何**逐像素同构**（§8.6 所写 "scale 2 ≈ 8,8–248,48" 为当时估算，以本节实测为准；"按钮独立于全景"的结论不变） | A（文件在树外，已被下行树内产物取代） |
| **截图（树内，SA-5.13 Round 5 落盘 2027-01-02 08:56Z；R4-1 关闭）** | **`results/real_gui_1204/real_client_screenshot.png`**：1024×768 RGB，**524,651 B**，**MD5 `7a2d4f4a3fb73973f761c7961e28ca79`**（`results/real_gui_1204/MD5SUMS` 可 `md5sum -c` 复算，本档入档时 `md5sum` 实查一致）；`shot.log` = `XWD2PNG OK … 1024x768 524651 bytes nonBlank=0.976`。像素面（Pillow 13.0 实算，SA-5.13）：与上行 07:21Z 树外截图在按钮包围盒 (15,15)–(368,68) 区域 **diff>24 = 0 / 19,116 像素 = 0.00%**（两次独立运行按钮区逐像素相同），探针像素 (100,40)=(255,255,255) / (200,40)=(111,111,111) / (500,384)=(117,117,117) / (500,100)=(190,195,206) 两图一致；全图 diff>24 = 22.49%，集中于全景采样区 (400,200)–(624,400) 的 16.10%（标题全景帧间动画，非渲染异常）。VLM（`z-ai vision`，glm-5.3-flash，只读）实判：主标题界面、版本串 **"Minecraft 1.20.4"**、左上角 **"Nexus Loader"** 模组按钮、完整渲染（全景 / Logo / splash），非引导界面、非黑屏 | **A** |
| **PROOF 日志 / 结构化判定（树内，SA-5.13）** | **`results/real_gui_1204/real_client_gui.json`**（151 B，MD5 `a5c6cb8240ada40ff232581124dabdee`）= `{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":524651,"crashReports":0,"fatalMarkers":0,"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":25}`——六条红线全部满足（`mixinAppliedFoF` 键名沿用，对 1.20.4 实为 `Mixin applied to fdg` 命中数，R4-2）。`real_client_gui.out`（26,384 B / 212 行）时序：08:56:51.377Z `BASE-VERSION: 1.20.4 (from L3)` → `NexusLoader 2.0.0 booting: … baseGameVersion=1.20.4` → `F3 GUI target registered: fdg.aN_() for 1.20.4` → `Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.20.4` → `TitleScreenConfigPlugin: versioned refmap for 1.20.4 -> nexus-title-mojmap-1.20.4.refmap.json (init()V -> aN_ ()V)` → `F3 GUI mixin gate … -> APPLY (V9.7 IRemapper remap path: … TitleScreen -> fdg)` → 08:57:02 **`[NEXUS] Mixin applied to fdg`** / `Mixin transform fdg: 13013B -> 13584B (changed=true)` → 08:57:11 **`[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 8`** → `9`（两个 init 轮次各 8→9）；客户端自身 `game/logs/latest.log` 另含 log4j DEBUG `Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fdg` 与 4 条 `[NEXUS-GUI-PROOF]`（独立于 stdout 的第二来源）。`run.log` 末行 `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)`，脚本退出码 0；`game/crash-reports/` 不存在、宿主级 `VerifyError\|APPLICATION_ERROR` 0、`was not found` 0。证据绑定 `dist/nexus-loader.jar`（3,697,696 B，08:50Z 构建，MD5 `3d04218228e4e816307b59feca8f8d9c`，运行前二次 stat 确认未被并行落码改写）。非致命环境噪声（不在红线集合，如实记录）：authlib 401 / realms JWT 解析失败（`--accessToken 0` 离线，预期）、OpenAL 无声卡、LWJGL 3.3.2 对 JNI 21 告警、`[WARN] TranslationEngine unavailable (mappings missing for 1.20.4): cross-version rewrite DISABLED`（1.20.4 宿主无跨版本映射，与 TitleScreen 注入路径无关，属 1.20.4 跨版本能力边界） | **A** |
| PROOF 日志 / 结构化判定（Round 4 入档时点，历史） | 主代理调度口径：`[NEXUS-GUI-PROOF]` children **8 → 9**、`REAL-CLIENT-GUI: PASS`；当时**树内与 `/tmp` 均未找到** 1.20.4 跑的 `--work` 目录（R4-1 由此提出，**已由 SA-5.13 关闭**——见上两行） | C（已被树内 (A) 级证据取代） |

#### 8.7.2 1.21.1（fof / aT_）复跑（树内产物）

| 跑 | 时刻 (UTC) | 结构化判定 | 截图 | 终态 |
|---|---|---|---|---|
| dual_end 主轨 `[2b-A]`（`--hosts 1.21.1 --slots 14`） | 07:32–07:33Z | `results/dual_end/work/1.21.1/gui_real/real_client_gui.json` = PASS：proof=1 / screenshot=1 / **shotBytes=469358** / crashReports=0 / fatalMarkers=0 / mixinAppliedFoF=1 / targetMissing=0 / **elapsedSec=20**；judge 侧 `realClientGui.assertOk=true`、`guiProof.assertOk=true`、`negativeGate.tripped=false`（`results/dual_end/dual_1.21.1.json`） | 469,358 B，MD5 `93124ea42c80ba9c6f0a5917abc6be52`，nonblank 0.848 | `REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)`，runnerRc=0 |
| 主代理复跑 r1 | 07:40Z | `results/master_v8/real_gui_r1/real_client_gui.json` = PASS：shotBytes=479410 / elapsedSec=30，其余字段全绿 | 479,410 B，MD5 `d6ba828aa3c1b7e5b3b424a7e5144932`，nonblank 0.757 | PASS |
| 主代理复跑 r2 | 07:44Z | `results/master_v8/real_gui_r2/real_client_gui.json` = PASS：shotBytes=476973 / elapsedSec=70，其余字段全绿 | 476,973 B，MD5 `fe3aae57495e46f5bae1692da3bc2f7f`，nonblank 0.749 | PASS |
| dual_end 主轨 `[2b-A]`，**Round 5 集成后新 dist 复测**（SA-6.16 Round 6 补录） | 09:31–09:32Z（被测 `dist/nexus-loader.jar` 09:17Z 重建） | `results/dual_end/work/1.21.1/gui_real/real_client_gui.json` = PASS：proof=1 / screenshot=1 / **shotBytes=477177** / crashReports=0 / fatalMarkers=0 / mixinAppliedFoF=1 / targetMissing=0 / **elapsedSec=15**；judge 侧 `realClientGui.assertOk=true`、`guiProof.assertOk=true`、`negativeGate.tripped=false`、`probeCompleteness.incomplete=false`（`results/dual_end/dual_1.21.1.json`，generatedAt 09:32:45Z） | 477,177 B，MD5 `583a67b6dbc70076cbbb0bdd00197441` | `REAL-CLIENT-GUI: PASS (version=1.21.1 proof+screenshot+mixin-applied-to-fof, no crash)`（SA-5.11 文案已带 `version=`），runnerRc=0。日志：09:32:08 `Runtime IRemapper active: 119771 mappings …, host=1.21.1` → `versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` → 09:32:14 `Mixin applied to fof` → 09:32:21 `[NEXUS-GUI-PROOF] … Children count: 8` → `9` |

dual_end 跑日志关键行（`results/dual_end/work/1.21.1/gui_real/real_client_gui.out`，24,087 B，原文时序）：07:32:33.701 `BASE-VERSION: 1.21.1 (from L3)` → 07:32:34.511 `[NEXUS] Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.21.1` → 07:32:34.597 `title shard registered: nexus-title-mojmap.mixins.json (V9.7 IRemapper path: ... -> fof ...)` → 07:32:34.739 `TitleScreenConfigPlugin: versioned refmap for 1.21.1 -> nexus-title-mojmap-1.21.1.refmap.json (init()V -> aT_ ()V)` → `Remapping refMap nexus-title-mojmap-1.21.1.refmap.json using remapper chain` → 07:32:34.795 `F3 GUI mixin gate ... -> APPLY` → 07:32:41 `Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fof` → `[NEXUS] Mixin applied to fof` / `Mixin transform fof: 12492B -> 13070B (changed=true)` → 07:32:41 `Setting user: NexusProof` / `Backend library: LWJGL version 3.3.3+5` → 07:32:47 `Error starting SoundSystem. Turning off sounds & music`（无声卡，不阻断）→ 07:32:48 `[NEXUS-GUI-PROOF] ... Children count: 8` → `9`（两个 init 轮次）。与 §8.6 同一链路，证明**可重复**：三跑三 PASS，起跑到 PROOF 20s / 30s / 70s 随负载波动；截图字节数 469,358 / 479,410 / 476,973 与 MD5 互异（全景与闪烁标语帧间变化），按钮几何一致。

同一次 dual_end 跑的宿主级判定（`results/dual_end/dual_1.21.1.json` / `summary.json`，generatedAt 2027-01-02T07:33:16Z）如实附注：14 槽 **DUAL_OK 6 / CLIENT_FAIL 3 / BOTH_FAIL 2 / SERVER_ONLY 1 / CLIENT_ONLY 2**，`BASE-VERSION: 1.21.1 (from L4)` assert=PASS，`negativeGate.tripped=false`；但 `hostVerdict=HOST_CLIENT_FAILURES`、runner `DUAL_EXIT=1`——3 个 CLIENT_FAIL 槽（Botania / Jade / EssentialsX）`clientCrashed=true` + `negativeGateHit=[VerifyError]` 使整宿主判 FAILED。`summary.json` 的 `realClientGuiFailedHosts` 仍列 1.16.5 / 1.18.2 / **1.20.4** / 24w06a：本次仅重跑 1.21.1，其余四行沿用 04:55Z 结果（当时脚本仍硬编码 fof，且无 1.20.4 资产），与 8.7.1 的 1.20.4 PASS 不矛盾但**尚未回填**（R4-3）。

**Round 6 补注（SA-6.16）**：09:31–09:32Z 的 dual_end 新 dist 复测同样仅跑 1.21.1，宿主级仍 `HOST_CLIENT_FAILURES`（14 槽 DUAL_OK 7 / CLIENT_FAIL 3 / CLIENT_ONLY 3 / BOTH_FAIL 1——与调度口径 "9/14" 的对账见 `CHANGELOG.md` v9.7「dual_end 1.21.1 新 dist 复测」段 ④），而真实客户端 GUI 主轨四跑四 PASS；`summary.json` 的 1.20.4 行**仍**为 04:55Z 旧值（`realClientGui=FAIL`），与本节 8.7.1 的树内 PASS 不一致——R4-3 继续开放。

#### 8.7.3 多版本矩阵（如实）

| 宿主 | obf TitleScreen / init | 版本化 refmap | 真实客户端资产 | 真实客户端 GUI | 证据级别 |
|---|---|---|---|---|---|
| 1.20.4 | `fdg` / `aN_()V` | `nexus-title-mojmap-1.20.4.refmap.json` | ✓（SA-3.16） | PASS（树内 `results/real_gui_1204/`：截图 524,651 B / `real_client_gui.json` PASS / MD5 在树，SA-5.13） | **A**（Round 6 升级；此前为 B + C） |
| 1.21.1 | `fof` / `aT_()V` | `nexus-title-mojmap-1.21.1.refmap.json` | ✓ | PASS ×4（§8.6 + 本节，含 09:32Z 新 dist 复测） | A |
| 1.18.2 | `eeb` / `b()V` | ✓ | ✗ | 未实证 | — |
| 1.16.5 | `doy` / `b()V` | ✓ | ✗ | 未实证 | — |
| 24w06a | `fhk` / `aO_()V` | ✓ | ✗ | 未实证 | — |

#### 8.7.4 REQUEST（Round 4 新增）

- **R4-1（证据落盘，优先）——已关闭（SA-5.13，Round 5）**：1.20.4 跑的 `--work` 目录已落至 `results/real_gui_1204/`（632 KB：`real_client_screenshot.png` 524,651 B / `real_client_gui.json` PASS / `real_client_gui.out` / `run.log` / `shot.log` / `xvfb.out` / `MD5SUMS` / `game/`），命令 `bash scripts/real_client_gui_test.sh --version 1.20.4 --work results/real_gui_1204 --timeout 600`，2027-01-02 08:56Z 起跑、25s 到 PROOF、脚本退出码 0；8.7.1 证据分级已由 (C) 升为 (A)（Round 6 SA-6.16 入档）。`/tmp/fdg_check.png`（528,701 B）不再是唯一副本，作为历史对照保留记录。
- R4-2（脚本文案）——**部分落地（SA-5.11，Round 5）**：PASS 终态行已改为 `REAL-CLIENT-GUI: PASS (version=<v> proof+screenshot+mixin-applied-to-<EXPECTED_OBF>, no crash)`，FAIL 文案与摘要行 `mixinAppliedObf=<n>(obf=<EXPECTED_OBF>)` 同步按版本；JSON 键 `mixinAppliedFoF` **保留**（`dual_end_judge.py real_client_gui_assert` 按此键读取，1.21.1 分支仍逐字满足 `gate_literals.sh LIT_MIXIN_APPLIED_FOF` 与 `code_review.sh [8/8] G2` 的契约整串）。若后续希望契约改为"前缀 `Mixin applied to ` + 按版本派生"，需同步修改三个门禁文件及其 ANCHORS（SA-5.11 REQUESTS #3）。
- R4-3（summary 回填）——**仍开放（Round 6 复核）**：`results/dual_end/summary.json` 的 1.20.4 行仍为 04:55Z `realClientGui=FAIL` 旧值，`realClientGuiFailedHosts` 仍含 1.20.4，与 8.7.1 树内 PASS 不一致；需 dual_end 属主以 `--hosts 1.20.4` 复跑或手工回填（须先满足 dual_end 的 1.20.4 服务端前置）。
- R4-4：1.18.2 / 24w06a / 1.16.5 三宿主资产拉取（`python3 scripts/fetch_real_client.py --version <ver>`；1.16.5 的 vanilla 清单标 Java 8，沙箱仅 JDK 21 在位，需先核对 `launch.properties` 的 `javaVersion` 可用性）+ 复跑，补齐矩阵；按钮**点击**回调（R2 边界）仍待 xdotool 注入。
