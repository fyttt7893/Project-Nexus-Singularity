# V9.7 真实客户端 GUI 证明链（设计文档，SA-1.16 入档 2027-01-02）

> **口径**：本文只陈述仓库内存世的事实——脚本/工具逐行核对、`lib/sponge-mixin.jar`
> （fabric fork `0.17.5+mixin.0.8.7`）javap 字节码实测、`resources/` 配置实查。
> 入档时树内**没有** `real_client_gui.json` 真跑产物，故本文**不宣称 PASS**，
> 只固化设计与判定契约；真跑结果以产物为准（见 §7）。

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
3. **启动真实客户端 + javaagent**：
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

## 5. 红线断言清单（`real_client_gui_test.sh` 第 158–164 行，缺一即 FAILED）

| # | 断言 | 判定 | 失败原因串 |
|---|---|---|---|
| 1 | 特征日志 PROOF | `real_client_gui.out` 含 `[NEXUS-GUI-PROOF]`（`NexusHooks.onTitleScreenInit` 打印，`Children count` 纯反射计数） | `no [NEXUS-GUI-PROOF] in real client log` |
| 2 | 真实截图 | `real_client_screenshot.png` 存在且 **> 50000 字节**（Xvfb 帧缓冲，非 AWT Robot 模拟帧） | `real screenshot missing or <=50000 bytes` |
| 3 | 崩溃报告 | `<work>/game/crash-reports/` 不存在或为空 | `crash-reports/ non-empty` |
| 4 | 致命标记 | `VerifyError\|APPLICATION_ERROR` 命中数 = 0 | `VerifyError/APPLICATION_ERROR markers present` |
| 5 | 目标缺失 | `was not found` 命中数 = 0（Mixin 目标解析失败零容忍） | `@Mixin target ... was not found (runtime remap broken)` |
| 6 | 织入证据 | `Mixin applied to fof` 命中数 ≥ 1 | `Mixin applied to fof evidence missing` |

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

- **状态**：三件套已入树（脚本/工具逐行核对），`real_client/1.21.1/` 已有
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
  接入由主代理裁定（当前硬 obf 目标路径不依赖它）。
