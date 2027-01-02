# Round 5 · SA-5.13 · 1.20.4 真实客户端 GUI 证据树内落盘（SA-4.13 REQUEST R4-1）

- 代理：SA-5.13（Round 5）
- 拥有文件（仅新建这些）：`results/real_gui_1204/**`（测试产物）+ 本进度文件
- 约束遵守：**零 git 操作、零 `src/`/`scripts/` 修改、真实客户端仅启动一次**（08:56:51Z，pid 25808，运行结束已由脚本 trap 回收）
- JDK：`/home/z/my-project/tools/jdk21`（Temurin 21.0.13.1+2-LTS）
- 入档时点：2027-01-02 09:00Z

## STATUS

**DONE — `REAL-CLIENT-GUI: PASS`**（1.20.4 真实 Mojang 客户端，Xvfb :97 帧缓冲截图 + `[NEXUS-GUI-PROOF]` 特征日志 + `Mixin applied to fdg` 三面证据齐全，无崩溃）。

R4-1 关闭：1.20.4 的 `--work` 目录已完整落至 `results/real_gui_1204/`（632 KB），`real_client_screenshot.png` / `real_client_gui.json` / `real_client_gui.out` / `run.log` / `shot.log` / `xvfb.out` / `game/`（含客户端自身 `logs/latest.log` 与 `nexus-report.json`）全部在树内，并附 `MD5SUMS`。`docs/real_client_gui_proof.md` §8.7.1 的 (C) 级口径可由文档属主升为 (A)。

## RUN

### 运行前检查（2027-01-02 08:56Z）

| 项 | 结果 |
|---|---|
| `ps` 查 java/Xvfb/真实客户端 | 无真实客户端、无 Xvfb（仅见另一子代理的只读 `javap -cp client-1.21.1.jar`，非游戏进程，无冲突） |
| 内存 | `free -m`：total 4041 / available 3294 MB；客户端 `-Xmx1400M -Xms512M`，独占 |
| `DISPLAY` | 未设置 → 脚本自建 Xvfb :97（1024x768x24，`-fbdir results/real_gui_1204/fb`） |
| 资产 | `real_client/1.20.4/{client-1.20.4.jar 24,445,539 B, classpath.txt 53 项, launch.properties assetIndex=12 javaVersion=17, natives/}`；`real_client/assets/` |
| 期望 obf TitleScreen | `resources/nexus/obf/titlescreen.properties` `1.20.4.target=fdg`（脚本 R3 按版本解析，避免"fdg 注入成功却 FAIL"假阴性） |
| 宿主 jar | `dist/nexus-loader.jar` 3,697,696 B，mtime 08:50:29Z，**MD5 `3d04218228e4e816307b59feca8f8d9c`**（本次证据绑定该构建；运行前 3s 二次 stat 确认未被并行落码改写） |

### 命令（唯一一次启动）

```
cd /home/z/my-project/nexus-main && bash scripts/real_client_gui_test.sh --version 1.20.4 --work results/real_gui_1204 --timeout 600
```

### run.log 全文（`results/real_gui_1204/run.log`，762 B，MD5 `3956299507cd48903b52dedc0ddfa332`）

```
== [1/5] real client assets: version=1.20.4 assetIndex=12 natives=/home/z/my-project/nexus-main/real_client/1.20.4/natives expectedObfTitle=fdg
== [2/5] Xvfb started (display=:97, fbdir=/home/z/my-project/nexus-main/results/real_gui_1204/fb)
== [3/5] launching REAL Minecraft client 1.20.4 (javaagent=nexus-loader, Xmx=1400M)
   client pid=25808
== [4/5] polling for [NEXUS-GUI-PROOF] / crash markers (timeout 600s)
   [25s] GUI PROOF detected
== [5/5] capturing screenshot from Xvfb framebuffer
   screenshot: /home/z/my-project/nexus-main/results/real_gui_1204/real_client_screenshot.png (524651 bytes)
   PROOF=1 SHOT_OK=1 crashReports=0 fatalMarkers=0 mixinAppliedFoF=1 targetMissing=0
REAL-CLIENT-GUI: PASS (proof+screenshot+mixin-applied-to-fof, no crash)
```

脚本退出码 0；结束后复核 `ps`：java/Xvfb 均已回收，`/tmp/.X97-lock` 不存在。

### real_client_gui.json 全文（151 B，MD5 `a5c6cb8240ada40ff232581124dabdee`）

```json
{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":524651,"crashReports":0,"fatalMarkers":0,"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":25}
```

### 客户端时间线（`real_client_gui.out`，26,384 B / 212 行）

| 时刻 | 行 | 事件 |
|---|---|---|
| 08:56:51.377Z | L3 | `BASE-VERSION: 1.20.4 (from L3)`（L4 classpath `client-1.20.4.jar` 亦命中） |
| 08:56:51.519Z | L35 | `NexusLoader 2.0.0 booting: home=…/real_gui_1204/game baseGameVersion=1.20.4 hostMode=vanilla java=21.0.13.1` |
| 08:56:51.530Z | L36 | `F3 GUI target registered: fdg.aN_() for 1.20.4` |
| 08:56:52.310Z | L60 | `[NEXUS] Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.20.4` |
| 08:56:52.524Z | L74 | `TitleScreenConfigPlugin: versioned refmap for 1.20.4 -> nexus-title-mojmap-1.20.4.refmap.json (init()V -> aN_ ()V)` |
| 08:56:52.591Z | L82 | `F3 GUI mixin gate: …MixinTitleScreen target=net.minecraft.client.gui.screens.TitleScreen -> APPLY (V9.7 IRemapper remap path: …TitleScreen -> fdg)` |
| 08:57:02.120Z | L123 | **`[NEXUS] Mixin applied to fdg`** |
| 08:57:02.121Z | L124 | `Mixin transform fdg: 13013B -> 13584B (changed=true)` |
| 08:57:11 | L197 | **`[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 8`** |
| 08:57:11.510Z | L198 | `F3 GUI: TitleScreen init() injected successfully. Nexus button added.` |
| 08:57:11 | L199 | **`[NEXUS-GUI-PROOF] … Children count: 9`** |
| 08:57:11.515Z | L200–202 | 第二次 init 同样 8→9（与 SA-4.13 记录的 1.21.1 时序同构） |

客户端自身 `game/logs/latest.log` 亦含 `Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fdg`（log4j DEBUG）与 4 条 `[NEXUS-GUI-PROOF]`，为独立于 stdout 的第二来源。

### 宿主级红线断言（脚本 [5/5]）

| 断言 | 值 | 结果 |
|---|---|---|
| `[NEXUS-GUI-PROOF]` 出现 | proof=1 | ✅ |
| 截图存在且 >50,000 B | 524,651 B | ✅ |
| `game/crash-reports/` 非空 | 目录不存在 → 0 | ✅ |
| 宿主级 `VerifyError`/`APPLICATION_ERROR`（过滤 per-mod 诊断行后） | 0 | ✅ |
| `@Mixin target … was not found` | 0 | ✅ |
| `Mixin applied to fdg` ≥1 | 1 | ✅ |

### 非致命环境噪声（如实记录，均不在脚本红线集合内，未影响判定）

- `Download-2/ERROR: Failed to fetch user properties` — authlib `InvalidCredentialsException: Status: 401`（`--accessToken 0` 离线启动，预期）
- `IO-Worker-1/ERROR: Couldn't connect to realms` — `Failed to parse into SignedJWT: 0`（同上，预期）
- `Render thread/ERROR: Error starting SoundSystem` — `Failed to open OpenAL device`（沙箱无 ALSA 设备，预期）
- `[LWJGL] Unsupported JNI version detected` — LWJGL 3.3.2 对 JNI 21 的告警，未致崩溃
- `[WARN] TranslationEngine unavailable (mappings missing for 1.20.4): cross-version rewrite DISABLED` — 跨版本重写引擎在 1.20.4 无映射，与本次 TitleScreen 注入路径（IRemapper + 版本化 refmap）无关；属已知的 1.20.4 跨版本能力边界，建议属主确认是否需单列

## EVIDENCE

### 树内产物（`results/real_gui_1204/`，合计 632 KB）

| 文件 | 字节 | MD5 | 说明 |
|---|---|---|---|
| **`real_client_screenshot.png`** | **524,651** | **`7a2d4f4a3fb73973f761c7961e28ca79`** | 1024×768 真实标题界面截图（Xvfb 帧缓冲 → `tools/xwd2png.py`） |
| **`real_client_gui.json`** | **151** | **`a5c6cb8240ada40ff232581124dabdee`** | 结构化判定 PASS（全文见上） |
| `real_client_gui.out` | 26,384 | `f971bba399a4a5767188680bb96760bd` | 客户端全量 stdout/stderr（212 行，92 行 `[NexusLoader]`） |
| `run.log` | 762 | `3956299507cd48903b52dedc0ddfa332` | 脚本五阶段输出 + 最终 PASS 行 |
| `shot.log` | 359 | `7342f53bca987783fd4dd16dd221147d` | `XWD2PNG OK … 1024x768 524651 bytes nonBlank=0.976` |
| `xvfb.out` | 64 | `9020f58ad422d2171a056a6b2afa91d4` | 仅 `_XSERVTransmkdir` 属主告警 |
| `MD5SUMS` | — | — | 上述 6 文件的 `md5sum` 清单（`md5sum -c MD5SUMS` 可校验） |
| `game/options.txt` | 19 | — | `onboardAccessibility:false`（脚本预置，跳过首启引导） |
| `game/logs/latest.log` | — | — | 客户端自身 log4j 日志（含 `Mixing … into fdg`） |
| `game/nexus-report.json` | — | — | `baseGameVersion=1.20.4 mixinPipeline=ONLINE complete=true` |
| `game/nexus-loader.log`、`game/downloads/log.json` | — | — | 宿主副产物 |
| `fb/` | 空目录 | — | `Xvfb_screen0` 为 Xvfb 退出时自动删除的瞬态文件（见 REQUESTS 3） |

### 截图实证（三重）

1. **工具面**：`shot.log` `nonBlank=0.976`（`tools/xwd2png.py` 64×64 降采样口径），远高于空白阈值。
2. **像素面（Pillow 13.0，本次实算）**：与 SA-4.13 记录的上一轮 1.20.4 PASS 截图 `/tmp/fdg_check.png`（528,701 B，MD5 `56febe1fc415c01d367c7d52d5cb52a2`）对比——
   - SA-4.13 标定的 Nexus 按钮包围盒 (15,15)–(368,68) 区域：**diff>24 = 0 / 19,116 像素 = 0.00%**（两次独立运行按钮区域逐像素相同）；
   - 探针像素 (100,40)=(255,255,255)、(200,40)=(111,111,111)、(500,384)=(117,117,117)、(500,100)=(190,195,206) 两图完全一致（静态 UI）；
   - 全图 diff>24 = 22.49%，集中在全景背景采样区 (400,200)–(624,400) 的 16.10%——属标题界面全景动画的预期帧间差异，非渲染异常。
3. **VLM 面（`z-ai vision`，glm-5.3-flash，只读）**：实判"主标题界面（Singleplayer/Multiplayer/Realms/Options/Quit Game）"、"版本串 **Minecraft 1.20.4**"、"左上角存在标签为 **Nexus Loader** 的模组按钮"、"完整渲染（全景背景、Logo、splash 文本），非引导界面、非黑屏"。

## REQUESTS

1. **（文档回填，属主：`docs/real_client_gui_proof.md` / `CHANGELOG.md`）** R4-1 已闭合：1.20.4 `--work` 目录在树内。请把 §8.7.1 的证据分级由 (C) 升为 (A)，并引用 `results/real_gui_1204/real_client_gui.json`（MD5 `a5c6cb82…`）与截图（MD5 `7a2d4f4a…`，524,651 B）；`elapsedSec=25`。`/tmp/fdg_check.png` 不再是唯一副本。
2. **（R4-2 仍开放，脚本属主）** 本宿主为 fdg，但 JSON 键仍为 `mixinAppliedFoF`、PASS 文案仍为 `mixin-applied-to-fof`（脚本 L171/L181/L184）。建议改为 `mixinAppliedObf` / `mixin-applied-to-<obf>`，并同步 `scripts/gate_literals.py` 的 `MIXIN_APPLIED_FOF` 锚点与 `scripts/code_review.sh` G2。本代理未改脚本。
3. **（低优先，脚本属主）** `fb/Xvfb_screen0` 在 Xvfb 退出时被自动删除，树内 `fb/` 为空；若需保留原始 XWD 帧缓冲作为 PNG 的上游证据，可在 `[5/5]` 截图后、`kill $XVFB_PID` 前 `cp` 一份到 `$WORK`。当前 PNG + `shot.log` 已满足判定需要。
4. **（R4-3 仍开放，dual_end 属主）** `results/dual_end/summary.json` 的 1.20.4 行仍为 04:55Z 的 `realClientGui=FAIL` 旧值；本次单宿主 PASS 可作为回填依据，但 summary 本身需由 dual_end 属主以 `--hosts 1.20.4` 复跑或手工回填。`realClientGuiFailedHosts` 中的 `1.20.4` 应移除。
5. **（口径确认，TranslationEngine 属主）** 日志 `[WARN] TranslationEngine unavailable (mappings missing for 1.20.4): cross-version rewrite DISABLED` 表明 1.20.4 宿主上跨版本重写不可用；与本次 TitleScreen 注入无关，但若 1.20.4 在支持矩阵内，建议在 ANALYSIS_REPORT 能力边界中明示。
6. **（并行提示）** 运行期间观察到另一子代理的只读 `javap` 进程（分析 1.21.1 jar），非真实客户端，未与本任务冲突；记录以供主代理核对"单客户端独占"口径。
