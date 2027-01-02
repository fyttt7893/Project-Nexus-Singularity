# Round 1 Agent 2 (SA-1.2 / R1-2) Progress

STATUS: DONE

Task: GUI 特征日志 + 真实截图双重验证（NexusLoader v9.6 R1-2）

## 改动清单

| 文件 | 改动 |
|---|---|
| `src/nexus/gui/TitleScreenHook.java` | 重写 onInit 为双路径注入：obf 映射路径（原逻辑，提取为 `injectButton`）+ **mojmap 兜底路径**（映射缺失/映射类不可见时用规范名；桩宿主 `--verify-gui` 与未混淆真实客户端）。两条成功路径都强制打印 `System.out.println("[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: " + count)`。count 三级优先：(1) `childrenCountByReflection` 反射遍历 screen 类层次 `java.util.List` 字段取最大 size；(2) 反射失败回退本次成功 addWidget 计数；(3) -1。logGuiProof 用 try/catch 包裹（System.out 失效走 stderr），任何情况绝不静默。生成类名按接口唯一化（`NexusOnPressImpl$<hash>`）——obf 失败后同 JVM 内 mojmap 兜底再生成实现类时固定名会 LinkageError（自测 B 实测修复）。旧版映射不全面且 mojmap 类不可见时保留 V9.5 marker-only 语义；obf 尝试后两条都失败保留 ERROR 级失败可见性。 |
| `tools/ScreenCapture.java` | 新建（无包名单文件）。main(args[0]=输出路径，默认 /tmp/nexus_screen.png)：`GraphicsEnvironment.isHeadless()` 直接 FAILED 路径；`Robot.createScreenCapture(Toolkit.getScreenSize())` 全屏捕获 + `ImageIO.write` PNG；成功打印 `[NEXUS-SCREENSHOT] saved <path> <bytes>` 退出 0；任何 Throwable（HeadlessException/AWTException/IOException/无 DISPLAY 的 AWTError/缺 libXtst 的 UnsatisfiedLinkError）打印 `[NEXUS-SCREENSHOT] FAILED: <原因>` 退出 2。同文件附带 `DisplayProbe`（纯 AWT 显示活跃性探针窗口，非游戏桩）：被测 GUI 验证 JVM 跑在桩 TitleScreen 上无像素输出，裸 Xvfb 根窗口实测仅 2.4KB（不足 10240 证据线）；探针绘制 Java2D 渐变+文本+图形，令截图成为真实渲染证据；300s 自退出兜底。 |
| `scripts/dual_end_test_runner.sh` | (1) 新增一次性 prep 段：javac 编译 ScreenCapture/DisplayProbe 到 /tmp/r1a2；检测 `ldd libawt_xawt.so` 缺 libXtst 且 gcc 可用时构建最小 libXtst shim（sandbox 无 root、缺 libXtst.so.6——OpenJDK Robot 构造要求 XTEST 2.2 在场；截图走 libX11 XGetImage 不受空注入桩影响）；显示包装层选择（xvfb-run 实测可启动优先；沙箱实测 xvfb-run 缺 xauth 损坏 → 降级直启 Xvfb :99..:90）。(2) GUI 段重写：内嵌脚本 `gui_inner.sh`（探针 -> 被测 JVM `-Djava.awt.headless=false` + 原 JVM 参数 + timeout 180 -> sleep 10 -> scrot -> xwd -root -> java-robot 依次截图首个成功即止 -> wait JVM -> trap 清理）；截图断言 >10240 字节 → `GUI_SHOT=OK (N bytes)` / `GUI_SHOT=FAILED`；包装层全无 → 原方式回退 + `GUI_SHOT=SKIP`（其余断言照常）；日志断言：原 Env=CLIENT + F3 GUI 注入标记保留，新增 `[NEXUS-GUI-PROOF]` 与 `Mixin applied to`；红线 3 负面断言：VerifyError/APPLICATION_ERROR/crash-reports 非空 → 立即 FAILED 行 + exit 1。截图证据留存 stage `gui/screen-capture.png|.xwd`。幂等清理防残留。 |

未改动：MixinTitleScreen*.java（SA-1.1 名下，禁改）、其他 src 文件。

## 验证结果（全部真实执行）

### 任务 B 编译验证
`javac -d /tmp/r1a2 tools/ScreenCapture.java` → OK（ScreenCapture.class + DisplayProbe.class）。

### 任务 A 自测（修改后 TitleScreenHook 以 /tmp/r1a2_hook 优先于 fat jar 载入）
- **A: mojmap 兜底路径**（桩 TitleScreen，版本未解析）：
  `[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 1`（桩 Screen 无 List 字段 → addWidget 计数兜底）✓
- **B: obf 路径**（-Dnexus.baseGameVersion=1.21.1 + fof/fim/wz/fjp 混淆桩，children List=3 元素）：
  `[NEXUS-GUI-PROOF] ... Children count: 3`（children 反射优先于 addWidget 计数）✓；同 JVM 再跑 mojmap 兜底 → `Children count: 1`，无 LinkageError（生成类名唯一化生效）✓
- **D: 隔离舱集成模拟**（jar 内替换新版 TitleScreenHook，NexusClassLoader 隔离加载，verifyTitleScreen 同构拓扑）：
  `[NEXUS-GUI-PROOF] ... Children count: 1` ✓（证明 SA-1.1 路由 mojmap mixin → TitleScreenHook.onInit + fat jar 重建后 GUI 段断言即通）

### 任务 C 截图链路自测（xvfb-run/Xvfb + AWT 桩，非游戏）
- 裸 headless：`[NEXUS-SCREENSHOT] FAILED: headless environment` exit 2 ✓
- 无 DISPLAY：`[NEXUS-SCREENSHOT] FAILED: ...libXtst.so.6: cannot open shared object file` exit 2（→ 触发 shim 方案）✓
- 裸 Xvfb 根窗口 + shim：`[NEXUS-SCREENSHOT] saved ... 2367`（2367 字节 < 10240 → 证明需要 DisplayProbe 探针内容）✓
- **Xvfb + DisplayProbe + Robot 全链路：`[NEXUS-SCREENSHOT] saved ... 54079`（54079 字节）；PNG 解码像素验证 green=6717 red=4000 blue=7847 gradient=63427（探针真实渲染像素在捕获中）PASS** ✓

### 任务 C 脚本 GUI 段隔离实测（从最终脚本逐字提取 prep+GUI 段，真实 ClientHarness --verify-gui，非真实 MC）
- 显示包装层：xvfb-run 探测损坏（缺 xauth）→ 自动 `direct`（直启 Xvfb）✓；xvfb-run 分支用可用 shim 实测亦通过（`GUI_SHOT=OK [tool=java-robot display=xvfb-run]`）✓
- `GUI_SHOT=OK (54079 bytes) [tool=java-robot display=direct]` + 证据留存 `gui/screen-capture.png` + `shot.result`（java-robot/路径/GUI_JVM_EXIT=0）✓
- 原断言 Env=CLIENT + `F3 GUI: TitleScreen init() injected successfully` PASS（预构建 fat jar）✓
- `[NEXUS-GUI-PROOF]` / `Mixin applied to` FAIL —— **预期跨代理缺口**（见 REQUESTS）
- SKIP 分支实测：`GUI_SHOT=SKIP ... 其余断言照常执行` ✓
- 负面断言实测：gui.out 含 VerifyError + crash-reports 非空 → `FATAL: ... FAILED` + exit 1 ✓；干净输出 → 继续 exit 0 ✓
- 幂等实测：重复运行无死进程（Xvfb/DisplayProbe/被测 JVM 均清理；占用 :99 时自动换 :98）✓
- `bash -n` 语法通过；`--help`/`--dry-run`（资产门禁 exit 2 前路径）正常 ✓

## REQUESTS（跨代理依赖，主代理请协调）

1. **SA-1.1**：`MixinTitleScreen.java`（mojmap）当前内联注入，未调用 `TitleScreenHook.onInit`——请路由到 `TitleScreenHook.onInit(this)`（obf 的 MixinTitleScreen_V* 已路由）。TitleScreenHook 现已支持 mojmap 兜底路径并强制打 [NEXUS-GUI-PROOF]（隔离舱拓扑已实测，见自测 D）。
2. **SA-1.1**：GUI 段断言 `grep "Mixin applied to"` 依赖 mixin 应用日志行（现格式为 `F3 GUI mixin applied: X -> Y`，不匹配）——请在 mixin 应用成功处输出含 `Mixin applied to <target>` 的日志。
3. **主代理**：`dist/nexus-loader-fat.jar` 为预构建产物，GUI 段用之；需在本轮两位代理改动合入后重建 fat jar，否则 [NEXUS-GUI-PROOF]/Mixin applied to 断言必 FAIL（我方禁 build.sh 未重建）。
4. 环境事实修正：沙箱 xvfb-run 存在但**缺 xauth 损坏**（runner 已自动降级直启 Xvfb）；libXtst.so.6 缺失（runner 已自动构建 shim，仅本机生效）。真 VM 有 scrot/xwd/libXtst 时全部自动优先系统工具。
