# Round 3 · SA-3.13 · 文档同步（Round 2 完成 + 真实客户端菜单实证 PASS 终态）

- 代理：SA-3.13（Round 3）
- 拥有文件（仅改这些；零 git 操作、零 src/scripts 改动、**未启动任何游戏/客户端进程**——
  证据全部取自树内 `results/real_gui/` 06:41Z 跑的原样产物 + 源码/资源只读实查）：
  `CHANGELOG.md`、`DOCUMENTATION.md`、`ANALYSIS_REPORT.md`、`docs/real_client_gui_proof.md`
  （`tools/verify_docs.py` 零改动，仅运行）
- 入档时点：2027-01-02 06:53Z（verify_docs 终跑 06:52:45Z）

## STATUS

DONE（文档面；`python3 tools/verify_docs.py --fix` 终跑 → `updated 6 metrics, missing=0`，06:52:45Z；并行落码仍在进行，集成时需再跑）

## CHANGES

1. `CHANGELOG.md` v9.7 条目
   - 标题：`Round 1 完成 / Round 2 进行中` → `Round 1/2 完成 · 真实客户端菜单实证 REAL-CLIENT-GUI: PASS · Round 3 进行中`。
   - 原"真实客户端实测进展（Round 2，SA-2.15 入档）"段标注为**中间态**（当时 FAIL，已被 PASS 取代），内容保留作根因存档。
   - 新增 **"Round 2 完成 + 真实客户端菜单实证达成"** 段（①–⑦），证据链全写：
     - 终态 JSON `{"verdict":"PASS","proof":1,"screenshot":1,"shotBytes":478338,"crashReports":0,"fatalMarkers":0,"mixinAppliedFoF":1,"targetMissing":0,"elapsedSec":15}`；
     - 截图 `results/real_gui/real_client_screenshot.png` 1024×768 / 478,338 B / nonblank 0.753 / MD5 `5f68fc2a…`（与引导界面帧 `0c0613ad…` 不同帧），VLM 判读 "Nexus Loader" 按钮左上角 + Singleplayer/Multiplayer/Realms + 全景/标志正常；像素旁证（按钮区灰 118 vs 全景暗 52/37）；
     - PROOF 日志 `Children count: 8 → 9`（两个 init 轮次）、`F3 GUI … Nexus button added.`、`Mixin applied to fof` / `12492B -> 13070B (changed=true)`、零崩溃；
     - 三重根修：(a) `NexusIRemapper.activate` RemapperChain PREINIT/INIT/DEFAULT 全相位挂载（根因：链为环境实例级，只挂 PREINIT 时 DEFAULT 链空）；(b) 版本化 refmap JSON ×5（`nexus-title-mojmap-{1.16.5,1.18.2,1.20.4,1.21.1,24w06a}.refmap.json`，`init()V` → `b/b/aN_/aT_/aO_`）+ 插件 `getRefMapperConfig()` 按版本返回，mixins.json 不再写死 `refmap` 键；(c) `injectors.defaultRequire=1`；
     - 按钮三修：(a) trampoline 内核加载器优先（`kernel loader armed (nexus-kernel)`）；(b) `getDeclaredConstructor+setAccessible` → `Button$Builder` API 兜底（builder/bounds(4,4,120,20)/build，obf 名走系统属性缺省 `a/a/a`——`titlescreen.properties` 现无该三键，如实注明）；(c) `findAdd` `getDeclaredMethod+setAccessible` 沿父类上溯（1.21.1 `fod.a(fjp)` 为 protected）；
     - 脚本 R2-1 落地（第 42 行 `WORK="$(cd "$WORK" && pwd)"`），日志 `home=/home/z/my-project/nexus-main/results/real_gui/game` 实证不再嵌套；
     - ⑦ 如实附注：仅 1.21.1 一个真实混淆宿主；按钮点击未实证；ALSA/OpenAL 无声卡 ERROR 与 compatLevel DEBUG 未阻断。
2. `docs/real_client_gui_proof.md`
   - 头部口径改为 PASS 终态（保留 §1–§7 为 Round 1 契约、§8.1–8.5 为中间态的说明）；§3 步骤 3 补 `--work` 绝对化（R2-1）；§4 新增"Round 2 终态更新"（三重根修 + 按钮三修的源码级描述与日志实证）；§5 断言行号 165–170/175 行 → 169–175 行/179 行（脚本现 179 行实查）；§7 状态与 REQUEST #4 标注已落地并升级。
   - §8 标题改为"三轮真跑：首启引导界面 → 修复后 FAIL → 终态 PASS"，口径块注明以 §8.6 为准；§8.3 标题注明两缺陷终态均已闭环；§8.5 四条 REQUEST 逐条补状态（R2-1 已落地 / R2-2 已消解 / R2-3 维持 / R2-4 仍开放）。
   - 新增 **§8.6 PASS 终态**：终态产物、六条红线对照表（全 PASS）、截图判读（VLM `z-ai vision` glm-5.3-flash 本轮实判 + Pillow 像素旁证）、日志时序表（06:41:13.937 → 06:41:27，14 行原文）、达成路径七步、诚实边界五条（单宿主 / 点击未实证 / 两次 init 成因未验证 / 非绿项存世 / nonblank 不作判据）。
3. `DOCUMENTATION.md`
   - §2 mixin 段新增"v9.7 Round 2 终态补注（PASS 跑的三重根修）"；(b) 的 refmap 文件名与 mixins.json 现状按树内实查（无 `refmap` 键）。
   - §5.5 状态段整体改为 PASS 终态（JSON / 截图 / PROOF / 三重根修 + 按钮三修 + R2-1 / 边界），中间态 FAIL 实录指向 §8.1–8.5。
   - 终态指标锚点口径改为 Round 3 快照（漂移序列 + Round 2 两个在途红项已归零）。
4. `ANALYSIS_REPORT.md`
   - §6 诚实边界第 1 条改为 Round 2 终态 PASS（六红线全满足 + 截图判读 + 达成路径 + 边界）；第 5 条与终态指标口径改为 Round 3 快照。

## VERIFY

`python3 tools/verify_docs.py --fix`（期间并行子代理持续落码，指标在本代理会话内漂移
methods.total **30817 → 30821 → 30853 → 30869**，files.scanned 7791 → 7792；均按"以运行时点为准"回填）：

| 时刻 (UTC) | 命令 | 结果 |
|---|---|---|
| 06:49:40Z | `verify_docs.py`（只读） | checked=316 missing=6（2 处 `src/.../X.method` 形态被当文件引用 + 4 处指标漂移） |
| 06:50:08Z | `--fix`（修引用形态后） | `updated 4 metrics, missing=0`（30821 / 3729） |
| 06:50:57Z | 只读复核 | missing=6（并行落码再漂移至 30853 / 3761 / 7792） |
| 06:51:44Z | `--fix` | `updated 6 metrics, missing=0`（30869 / 3777 / 7792） |
| 06:52:18Z | 只读复核 | missing=6（再漂移至 30904 / 3812 / 7793——全部为指标漂移，文件引用面 0 缺失） |
| **06:52:45Z** | **`--fix`（终跑，落盘终态）** | **`verify_docs --fix: updated 6 metrics, missing=0`** |

落盘终态回填值（06:52:45Z）：methods.total **30904** / stateful 1585 / recorded 25507 / handwritten **3812** /
coverage 100.000 / empty 0 / files **7793** / 六类 EMPTY_BODY、LITERAL_BODY、UOE、NOT_IMPL、
MARKER、EMPTY_CTOR 全 0（Round 2 快照的 `bodies.empty=1`、`findings.UOE=1` 已归零）。
漂移全序列（methods.total）：30817 → 30821 → 30853 → 30869 → 30904（06:49:40Z–06:52:45Z，约 3 分钟 +87 方法）。

附加核对（只读）：
- `results/real_gui/real_client_gui.json` = PASS（上列字段）；`shot.log` = `XWD2PNG OK … 1024x768 478338 bytes nonblank=0.753`；`md5sum` = `5f68fc2a654cf0f10be0ec58159929de`；`game/crash-reports/` 不存在；`rg -c "VerifyError|APPLICATION_ERROR"` / `"was not found"` 均 0；`Mixin applied to fof` = 1。
- VLM 实判截图：标题界面、"Nexus Loader" 左上角按钮、三主按钮、标志、全景、版本/版权行均在，非引导界面。
- `resources/nexus-title-mojmap.mixins.json` 实查：无 `refmap` 键、`injectors.defaultRequire=1`；五份版本化 refmap 实查；`scripts/real_client_gui_test.sh` 第 42 行绝对化 + 第 169–175 行六断言。

## REQUESTS

1. **集成时请重跑 `python3 tools/verify_docs.py --fix`**：Round 3 并行落码仍在进行，06:51:44Z 终跑后指标必然再漂移（verify_docs 会如实报 missing，属预期，非文档错误）。
2. R2-4 仍开放：`real_client_gui.json` 建议补 `screenshotMd5`，使"帧未变化"可机检（本次仍靠人工 `md5sum`）。
3. 证据边界请主代理知悉：真实客户端 PASS 仅覆盖 **1.21.1**；其余四宿主（1.16.5/1.18.2/1.20.4/24w06a）版本化 refmap 已入树但未在真实客户端上实证；按钮**点击**回调未实证（脚本无输入注入）。若需扩大证明面，可派后续轮次对 1.20.4 客户端复跑 `real_client_gui_test.sh` 并加 xdotool 点击。
4. 日志中 `TranslationEngine unavailable (mappings missing for 1.21.1): cross-version rewrite DISABLED`（WARN）与 ALSA/OpenAL 无声卡 ERROR 为存世非绿项，不在本次证明链契约内，但建议在对应属主轮次登记。
