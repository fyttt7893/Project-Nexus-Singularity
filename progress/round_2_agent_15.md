# Round 2 · SA-2.15 · 文档同步（真实客户端实测进展 + Round 1 成果）

- 代理：SA-2.15（Round 2）
- 拥有文件（仅改这些；零 git 操作、零 src 改动、未启动任何游戏/客户端进程——仅在途观察主代理 05:50Z 起跑的 `results/real_gui`）：
  `CHANGELOG.md`、`DOCUMENTATION.md`、`ANALYSIS_REPORT.md`、`docs/real_client_gui_proof.md`
  （`tools/verify_docs.py` 零改动）
- 入档时点：2027-01-02 06:03Z

## STATUS

DONE（文档面；`tools/verify_docs.py` missing=0）

## CHANGES

1. `CHANGELOG.md` v9.7 条目
   - 标题改"Round 1 完成 / Round 2 进行中"；映射表口径 203 → 119,771 条（SA-1.1 +
     `tools/gen_runtime_mappings.py`）；"如实注记"补 Round 1 集成后 refmap 通道接入
     （`resources/nexus-title-mojmap.refmap.json` + `"refmap"` 键 + `MixinSupport` 三态决策 +
     `MixinTitleScreen` remap=true）。
   - 新增 **Round 1 完成段**：SA-1.1..SA-1.16 逐项一行摘要（取自 `progress/round_1_agent_*.md`）。
   - 新增 **真实客户端实测进展段**：环境（Xvfb :97 1024x768x24 -fbdir + Mesa llvmpipe +
     JDK 21.0.13.1 + 真实 1.21.1 client/55 库/assets 17）、首启证据（1024×768 PNG 215,721 B、
     nonblank 0.887，VLM 判读为无障碍引导界面）、两个缺陷与修复、复跑终态 FAIL 与根因（见下）。
2. `docs/real_client_gui_proof.md`
   - 头部口径 + §3 步骤 3（options.txt 预置）+ §4 "Round 2 更新"（refmap 通道实查）+ §5 断言行号
     （165–170）+ §7 补注。
   - 新增 **§8 实测记录**：8.1 环境表 / 8.2 首启证据（含 VLM 判读与 MD5）/ 8.3 两个缺陷与修复
     状态 / 8.4 复跑时序表 + 红线对照 + 根因 / 8.5 REQUEST。
3. `DOCUMENTATION.md`
   - §2 mixin 段补 Round 2 refmap 口径；§5.5 状态改为实测终态；§6.1 门禁表 5 → 8/8
     （按 `scripts/code_review.sh` 头注释实查，附加门禁 [9]/[10]/[11]）；§6.3 "至 5/5" → "至 8/8"；
     终态指标锚点回填为 06:03Z 复算值。
4. `ANALYSIS_REPORT.md`
   - §6.1 "v9.7 补齐"改为实测进展；§6.5 "终态指标未回填"（已过时）改为"已回填但在途快照"；
     终态指标锚点回填。

### 关键发现（主代理请读）

- 复跑终态（06:00:52Z）：`REAL-CLIENT-GUI: FAIL (no [NEXUS-GUI-PROOF] in real client log)`；
  `results/real_gui/real_client_gui.json` = `{"verdict":"FAILED",...}`。红线 ③④⑤⑥ 满足，① 未满足。
- 缺陷 2（`TitleScreenConfigPlugin` 门控）修复**已生效**：`F3 GUI mixin gate ... APPLY (V9.7
  IRemapper remap path ...)` → `Mixin applied to fof` / `Mixin transform fof: 12492B -> 13055B (changed=true)`。
- 缺陷 1（引导界面）修复**未生效**，根因树内实证：`results/real_gui/real_client_screenshot.png`
  MD5 `0c0613ad…` 与首跑引导界面截图（`/tmp/preview.png`、`/tmp/preview2.png`）**完全相同**，
  VLM 判读仍为 "Welcome to Minecraft!" 引导界面。脚本 [3/5] 段 `( cd "$GAME_DIR" && exec java
  ... --gameDir "$GAME_DIR" -Dnexus.home=$GAME_DIR )` 中 `GAME_DIR="$WORK/game"` 随相对 `--work`
  为相对路径 → 客户端真实游戏目录 = `results/real_gui/game/results/real_gui/game/`（内含 logs/、
  saves/、resourcepacks/、nexus-report.json，**无 options.txt**）；预置的 `<work>/game/options.txt`
  从未被读取 → `onboardAccessibility` 仍为默认 true → 引导界面照常 → `TitleScreen.init()` 不执行。

## VERIFY

`python3 tools/verify_docs.py`（2027-01-02 06:03:52Z；期间并行子代理在途落码致指标两次漂移
30676→30744→30767，均按"以运行时点复算为准"回填）：

```
checked=310 references, missing=0
```

回填值（06:03Z）：methods.total 30767 / stateful 1585 / recorded 25508 / handwritten 3673 /
coverage 99.997 / empty 1 / files 7791 / 六类：EMPTY_BODY 0、LITERAL_BODY 0、**UOE 1**、NOT_IMPL 0、
MARKER 0、EMPTY_CTOR 0。两项在途红项非文档属主文件：`bodies.empty=1`（coverage_checker）、
`findings.UOE=1` = `src/nexus/bukkit/BukkitApiSelfTest.java:852`（`proxy` 方法，`tools/ast_report.json`）。

## REQUESTS

1. **R2-1（阻断级，一行）**：`scripts/real_client_gui_test.sh` 解析参数后 `WORK="$(realpath "$WORK")"`
   （或调用方传绝对 `--work`）。这是 `[NEXUS-GUI-PROOF]` 缺失的直接根因——不修则 options.txt
   预置永远落在真实游戏目录之外，复跑必 FAIL。
2. R2-2：R2-1 修复后复跑；若仍无 PROOF，再沿日志断点（资源重载完成后无新行）排查
   `setScreen(TitleScreen)` 之前的路径。
3. R2-3：`real_client_gui.json` 建议补 `screenshotMd5`，使"帧未变化"可机检（本次靠人工 md5sum
   才发现引导界面仍在）；`tools/xwd2png.py` nonblank 不宜升级为 PASS 判定（引导界面亦 0.887）。
4. 门禁在途红项归属：`src/nexus/bukkit/BukkitApiSelfTest.java` UOE（:852）与 1 处空方法体
   ——请对应属主收口；文档已按复算值如实回填（非 0），集成时需重算。
5. `DOCUMENTATION.md` / `ANALYSIS_REPORT.md` 在本代理编辑期间被并行修改（05:48Z / 05:54Z 各一次），
   本代理所有编辑均为精确串匹配、未覆盖他人改动；建议集成时 `git diff` 复核这两个文件。
