# SA-2.12（Round 2）：GuiNexusConfig AWT 配置界面截图验证链（Xvfb -fbdir + Robot 真实窗口）

## STATUS: DONE（真实窗口截图链落地 + 编译 0 错 + Xvfb 实测：Robot 截图 88828B nonblank=0.504 / fbdir 转换 95708B nonblank=0.644；未启动游戏、无 git 操作）

- 开工 / 收工：Round 2
- 改动文件（仅拥有的两个）：`src/nexus/gui/GuiNexusConfig.java`、`src/nexus/gui/AwtGuiRenderer.java`
- 未动：`tools/xwd2png.py`（只读消费）、`AwtGuiRenderer` 以外的任何 gui 包文件、任何脚本/构建文件。
- **并行编辑提示**：同一工作树内 SA-2.9 同轮改了 `GuiNexusConfig.java` 的 Mixin Conflicts 页
  （`[locked]` 内核分片只读行 + `isKernelShard` + `setMixinEnabled` 二次拒绝，见该文件 L64-71 /
  L132-154 / L583-612 / L734-790 / L1263-1272）。本方编辑区间与之零重叠（imports、L797-1206 新增
  「真实窗口截图链入口」节（L799-1062）、`ConfigCanvas` 嵌套类（L1064-1206）），`git diff` 中两方 hunk 并存，最终源一起编译通过。

## CHANGES

### src/nexus/gui/AwtGuiRenderer.java（142 -> 248 行，纯叠加，既有 API 行为不变）

| 位置 | 改动 |
|---|---|
| imports | `GraphicsDevice` / `GraphicsEnvironment` / `HeadlessException` / `Toolkit` |
| `begin(int,int)` | 改为委托 `begin(w, h, 1.0)`；**scale=1 路径字节级等价**（见 COMPILE 回归项） |
| `begin(int,int,double)` 新增 | 高分辨率帧：帧缓冲 `round(w*scale) × round(h*scale)`，`Graphics2D.scale(scale)` 保持 480x300 控件坐标系不变、文字按 scale 倍原生栅格化；scale 校验 `[1, 8]` |
| `isHeadless()` 新增 | 纯查询 `GraphicsEnvironment.isHeadless()`，异常时按 headless 处理，绝不抛 |
| `isDisplayAvailable()` 新增 | **唯一显示环境触碰点**：headless → `DEGRADED headless=true`；`Toolkit.getDefaultToolkit()`（真正连 X server + 装载 XAWT 本地库，libXtst 缺失在此暴露）；无屏幕设备 / `HeadlessException` / `UnsatisfiedLinkError` / `AWTError`(连不上 X) 各打印 `GUI-CONFIG-AWT: DEGRADED ...` 降级行并返回 false，**不抛异常** |
| `frameImage()` 新增 | 最近一帧 `BufferedImage` 只读访问（真实窗口 Canvas 贴图用；无帧 null） |
| 类 javadoc | 补「真实窗口桥」说明；无头安全边界表述修正为「像素路径不触碰 Display」 |

### src/nexus/gui/GuiNexusConfig.java（本方新增约 420 行；SA-2.9 另 +118 行）

新增节「真实窗口截图链入口（V9.7）」（L799-1062）+ `ConfigCanvas` 嵌套类（L1064-1206）：

| 成员 | 说明 |
|---|---|
| `main(String[])` | `System.exit(runScreenshotEntry(args))` |
| `runScreenshotEntry` | 参数 `--screenshot <png>` `--work <dir>` `--hold <ms=10000>` `--tab <0..3=0>` `--help`；退出码 **0**=真实窗口已显示并保持 / **2**=参数错误 / **3**=显示环境不可用（降级，不伪造截图） / **1**=其他异常 |
| 流程 | ① `isDisplayAvailable()` 探测先行 → ② `build()` 组装四页 + `renderEachTab(<work>/gui-config-tabs)` 四页离屏 PNG（headless 时也执行作旁证）→ ③ 探测失败 `DEGRADED exit=3` → ④ `Frame` 1024x768（`BorderLayout`：`ConfigCanvas` 居中 + `Label` 状态栏）→ 首帧 EDT 绘制后打印 **`GUI-CONFIG-AWT: SHOWN (1024x768, tabs=4)`** → ⑤ 沉降 3s 后 `java.awt.Robot().createScreenCapture(frame.getBounds())` 写 `--screenshot`（失败打印 `HINT ... Xvfb -fbdir + tools/xwd2png.py` + `SHOT-SOURCE=none`，**不写假截图**）→ ⑥ 自 SHOWN 起保持 `--hold`（缺省 10s）后 dispose 退出 0 |
| 摘要行 | 每步 `GUI-CONFIG-AWT: ...` 同时打印并写入 `<work>/gui-config-awt.txt`（BUILD/OFFSCREEN/SHOWN/SHOT-SOURCE|HINT/CLOSED） |
| `ConfigCanvas extends Canvas` | `rerender()`：按画布尺寸整数缩放（1024x747 画布 → **2x，帧 960x600**）用 `AwtGuiRenderer.begin(480,300,scale)` 重绘当前页；`paint()`：窗口底色 + 标题行 + 居中贴图 + 1px 边框；鼠标点击按 `(x-offset)/scale` 逆映射到 `screen.onMouseClick`（TabBar 真实切页）、滚轮到 `screen.onScroll`（ScrollList 真实滚动）；`awaitFirstPaint()` 供 SHOWN 判定 |
| `nonblankRatio(BufferedImage)` | 与 `tools/xwd2png.py` 同口径（64x64 采样、与首像素色差 >24 计非空白） |
| 修复的陷阱 | `ConfigCanvas` 继承 `Component implements ImageObserver`，**`WIDTH=1/HEIGHT=2` 常量遮蔽外围类同名常量**（首版帧被建成 4x8 像素空帧 → 窗口只有底色）；已改为 `GuiNexusConfig.WIDTH/HEIGHT` 全限定并在 javadoc 记录 |

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
    -d /tmp/sa2_12_classes src/nexus/gui/GuiNexusConfig.java src/nexus/gui/AwtGuiRenderer.java
  -> exit 0（仅预存 Note: MiniJson unchecked）；隐式编译 25 个 class（含 SA-2.9 同轮改动）
$ javac -Xlint:all 同命令 -> 本方两文件 0 warning（Canvas 字段已 transient）
$ rg "net\.minecraft" src/nexus/gui/{GuiNexusConfig,AwtGuiRenderer}.java -> 无命中（gui 包独立性保持）
```

离屏渲染回归（同 cwd、headless、旧 class vs 新 class 的 `renderEachTab` 输出 `cmp`）：
`mod-list` / `resource-porting` / `diagnostics` 三张 PNG **字节级相同**（16305 / 20269 / 41057 B），
证明 `begin(w,h)` → `begin(w,h,1.0)` 委托零像素影响；`mixin-conflicts` 差异来自 SA-2.9 同轮新增的
`[locked]` 说明行（VLM 转写确认），非渲染器变化。

## SMOKE（Xvfb 非游戏，允许项）

环境事实：沙箱 **缺 `libXtst.so.6`**（XAWT `libawt_xawt.so` 硬链接依赖），`-Djava.awt.headless=false`
下 `Toolkit` 初始化即 `UnsatisfiedLinkError`。处置：`apt-get download libxtst6` + `dpkg -x` 解压到
`/tmp/sa2_12_xlib`（无 root、不装系统），运行时 `LD_LIBRARY_PATH=/tmp/sa2_12_xlib/usr/lib/x86_64-linux-gnu`
注入。Xvfb 自带 XTEST，JDK21 `Robot.createScreenCapture` 不依赖 XTEST（`-extension XTEST` 下仍成功）。

| # | 场景 | 命令要点 | 结果 |
|---|---|---|---|
| D1 | 纯无头（`env -u DISPLAY`，默认 headless） | `--hold 500` | `DEGRADED headless=true ...` → `OFFSCREEN pages=4 bytes=111000` → `DEGRADED exit=3`，**exit=3**，无截图文件，无异常栈 |
| D2 | `headless=false` + 无 DISPLAY + 无 libXtst | 同上 | `DEGRADED AWT native libraries unavailable: ... libXtst.so.6 ... (install libxtst6/libxi6 or fix LD_LIBRARY_PATH)` → `exit=3`，**无异常栈**（改前为 `FAIL UnsatisfiedLinkError exit=1`） |
| S1 | **Xvfb :96 -screen 0 1024x768x24 -fbdir** + libXtst 注入 + `DISPLAY=:96 java -Djava.awt.headless=false -cp /tmp/sa2_12_classes:lib/* nexus.gui.GuiNexusConfig --screenshot /tmp/sa2_12_w96/gui_test.png --work /tmp/sa2_12_w96`（缺省 hold） | SHOWN 后 5s `cp Xvfb_screen0` 快照 | `SHOWN (1024x768, tabs=4)` 约 1s 内打印；`SHOT-SOURCE=robot ... bytes=88828 region=1024x768 nonblank=0.504`；`CLOSED heldMs=10003 tab=0 exit=0`；**java exit=0** |
| S1-fb | 同上帧缓冲 → `python3 tools/xwd2png.py Xvfb_screen0.snap fbdir_shot.png` | — | `XWD2PNG OK 1024x768 95708 bytes nonblank=0.644`；界面区（960x600）distinct colors=1122、标签栏区=260（非空白、含文字） |
| S2 | Xvfb `-extension XTEST` + `--tab 2 --hold 8000` | 同 S1 | Robot 仍成功（109939B nonblank=0.488），fbdir 转换 137270B nonblank=0.611，`CLOSED heldMs=8003 tab=2 exit=0` |

截图内容复核（z-ai VLM 转写 `gui_test.png`）：标签栏依次 **Mod List / Resource Porting / Diagnostics /
Mixin Conflicts**，选中 Mod List；面板标题 `NexusLoader F3 · Mod List`、副标题 `来源: nexus-report.json
(回退源) · 共 72 行`（工作目录放置了 `results_v8_0/round_10/nexus-report.json` 真实报告作数据源）；
窗口顶行 `NexusLoader Config GUI · java.awt real window 1024x768 · DISPLAY=:96 · tab: Mod List`；
底部状态栏 `Mod List · tab 1/4 · frame 960x600 · click a tab / scroll a list -- real GuiNexusConfig widgets`。

产物（沙箱 /tmp，非仓库）：`/tmp/sa2_12_w96/gui_test.png`（sha256 `3173f8c0…3773`）、
`/tmp/sa2_12_w96/fbdir_shot.png`（sha256 `1d021c68…d645`）、`/tmp/sa2_12_w96/Xvfb_screen0.snap`（3148960B）、
`/tmp/sa2_12_w96/gui-config-awt.txt`、`/tmp/sa2_12_w96/gui-config-tabs/*.png`（4 张 132003B）。

## REQUESTS

1. **沙箱/集成机需提供 `libXtst.so.6`**（Debian 包 `libxtst6`；本沙箱以 `apt-get download` + `dpkg -x` +
   `LD_LIBRARY_PATH` 无 root 注入）。缺它时真实窗口路径根本无法加载 XAWT，入口会以 `DEGRADED ... exit=3`
   如实降级（不会误报 SHOWN）。建议脚本侧 `scripts/real_client_gui_test.sh` / dual_end 链同样检查该库。
2. **`tools/xwd2png.py` 通道顺序疑似颠倒**（非本方文件，未改）：fbdir 像素为 B,G,R,X，脚本用
   `Image.frombytes("RGBX", …)` 按 R,G,B,X 解读，转换结果 R/B 互换（窗口底色 (20,22,26) 变 (26,22,20)，
   Robot 截图与 fbdir 转换逐像素对照确认）。nonblank 判定不受影响；建议改为
   `Image.frombytes("RGB", (w,h), bytes(raw), "raw", "BGRX")`。
3. **Robot 回退路径（`HINT` + `SHOT-SOURCE=none`）在本沙箱无法触发**：JDK21 Robot 截屏走 XGetImage/
   XShmGetImage，Xvfb `-extension XTEST` 下仍成功；该分支仅代码审查覆盖。集成脚本应以 `SHOT-SOURCE`
   行区分来源，并在 `none` 时依赖 fbdir 链（本入口保持窗口 10s 供抓帧）。
4. 入口默认保持 10s 与任务描述一致；harness 可用 `--hold` 缩短/延长、`--tab` 指定首屏页。退出码 3 专用于
   「显示环境不可用」，便于 judge 与「真实窗口已显示」区分（fail-closed）。
5. 点击/滚轮映射到真实控件链已实现但无 xdotool 做端到端点击验证（沙箱无该工具）；如需可在集成机用
   `xdotool click` 在标签坐标（画布偏移 32,73 + 2x）上验证 `CLOSED ... tab=N` 变化。
