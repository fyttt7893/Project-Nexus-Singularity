# Round 5 · SA-5.16 — 文档同步（混沌 16 轮完成 + FUNCTIONAL 收紧 + Round 4 成果）

## STATUS
DONE（文档面）——`python3 tools/verify_docs.py --fix` 终跑 `updated 4 metrics, missing=0`，随即只读复核
`checked=342 references, missing=0`（入档前只读基线 `checked=335, missing=0`；新增 7 个文件引用全部在树）。
只改 `CHANGELOG.md` / `DOCUMENTATION.md` / `ANALYSIS_REPORT.md` + 新建 `docs/round5_mainline_analysis.md`；
未触碰 src / scripts / tools / results，未 git 操作，未启动游戏。并行子代理落码仍在进行，后续指标漂移由
verify_docs 如实报 missing（属预期，再跑 `--fix` 即回填）。

## CHANGES
1. **CHANGELOG.md v9.7**
   - 标题：`Round 1/2/3 完成 … Round 4 进行中` → `Round 1/2/3/4 完成 … 混沌主线 16 轮完成（旧 dist 基线）· Round 5 进行中`。
   - 新增 **Round 4 完成段**（15/16，SA-4.5 超时 Round 5 重派，commit `7479027`，门禁 8/8）：SA-4.1..SA-4.16
     逐条（Bukkit Server/World 42 缺口 / MC 桩层次 LevelReader·LivingEntity / NeoForge FML 事件族 / Botania 26 类
     + 跨版 ArmorMaterial ICCE 结论 / obf 字段桥 / PluginLogger 根因 / Forge 客户端生命周期 / verify_round 收紧 /
     real_client_gui_slot / 多版本资产 / NSME-ROUND 接线 / 文档 / static_selfcheck / build.sh selftest / modpack preflight）
     + 集成侧说明（BehaviorProbe 40 桩体、FORCE_KEEP、MOVABLE_PREFIXES、内核域零 MC 引用）。证据来源 =
     `progress/round_4_agent_*.md` STATUS 段 + commit 说明，全部标注为"编译 + 纯 JVM 冒烟级，新 dist 复测待 Round 5"。
   - 新增 **FUNCTIONAL 判定收紧段**（SA-4.9）：审计前零行为断言的实测反例（round_16 rcon.log：权限拒绝 / 空响应占位 /
     无回显均判 FUNCTIONAL）→ 收紧后行为级证据三选一 (a) RCON 分发 / (b) 事件真实触发双源交叉 / (c) 可验证数据文件；
     三者皆无降级 LOADED `[NO-BEHAVIOR]`；`--dir` / `--selftest` 16 checks；Bukkit 路径不产出 (b) 的边界。
   - 新增 **混沌主线 16 轮完成段（旧 dist 基线）**：① 轮 5–16 每轮 FUNCTIONAL 3 / LOADED 58 / FAILED 12 / TOTAL 73，
     BEHAVIOR-EVIDENCE rcon=0/event=0/data=0，DOWNGRADED 9；**如实注记 FUNCTIONAL 3 = 3 个 SANDBOXED（drop-in 通过态
     自 v9.4 计入 functional），行为级 FUNCTIONAL 实为 0**；轮 1–2 收紧前口径 FUNCTIONAL 12（9 标签 + 3 SANDBOXED）/
     LOADED 49；轮 3 `rcon-session-failed`（ABSENT 43）与轮 4 `no-done` 两处宿主 FATAL 如实记。② REAL-CLIENT-GUI
     15/15 轮 PASS（`results/master_v8/real_gui_r{1,2,3,5..16}/` 全部 verdict=PASS / crash=0 / fatal=0，472,090–479,905 B）。
     ③ NSME 分布：调度口径 84 缺口 Top-3（DeferredHolder.create ×24 / ForgeConfigSpec.define ×12 / ModList.get ×12）
     **与树内复算并列存证**——`scripts/nsme_report.py` 对 15 份 round 日志复算 unresolved=146 / unique=20，Top-3 =
     ForgeConfigSpec$Builder.define ×20 / ModList.get ×20 / DeferredHolder.create ×16；84 窗口未能复现（REQUEST #1）。
   - 新增 **Round 5 主线分析引用段**：指向 `results/analysis/round3_bothfail_taxonomy.md`（输入基线）与
     `results/analysis/round5_loaded_uplift.md`（并行代理产出，入档时点**生成中**）。
2. **docs/round5_mainline_analysis.md（新建）**：Round 5 主线索引——六份文档指针表 + 比对口径四条（FUNCTIONAL 必须用
   收紧后口径与轮 5–16 基线比、被测 dist 须晚于 Round 4 集成、GUI 以零崩溃 PASS 为不变量、NSME-ROUND 首次可按轮读）
   + 复测观察点（轮 3/4 宿主 FATAL；GriefPrevention / EssentialsX / Jade / Botania / IE / Mekanism / Dynmap 对应槽；
   9 个 `[NO-BEHAVIOR]` 降级槽）+ 诚实边界（不宣称任何提升）。
3. **DOCUMENTATION.md**：§5.5 末新增"Round 5 更新"指针段；终态指标"锚点口径"更新为 Round 5 快照
   （Round 4 在途红项已归零；Round 5 在途红项 empty=3 / LITERAL_BODY=3 / 99.990% 如实记，`src/nexus/bukkit/BukkitKernel.java`
   `OpConsoleSender.isOp/hasPermission`，属并行落码中间态）；历史快照序列补 Round 4 行。
4. **ANALYSIS_REPORT.md**：§6 第 5 条改 Round 5 口径；新增第 7 条"混沌主线 16 轮基线为旧 dist 口径"（含轮 3/4 FATAL
   与 NSME 两套口径待对账）；§7 语料 `docs/` 行补 round5_mainline_analysis.md；终态指标注更新为 Round 5 快照。

## VERIFY
- `python3 tools/verify_docs.py --fix`：09:00Z `updated 13 metrics, missing=0`（Round 4 集成后首次复算）→ 09:02Z / 09:03Z
  各 `updated 6 metrics` → 终跑 `updated 4 metrics, missing=0`（methods.total 31152→31307 / handwritten 3966→4061 /
  files 7823→7824 / coverage 99.990 / empty 3 / LITERAL_BODY 3——并行落码在途值，文档只回填）。
- 只读复核：`checked=342 references, missing=0`。
- 混沌数字实查：`results/round_{5..16}/summary.txt` 汇总行逐轮一致（FUNCTIONAL 3 / LOADED 58 / FAILED 12），
  `awk` 行级计数 58 LOADED + 3 SANDBOXED + 12 FAILED = 73；`scripts/verify_round.py` L404-406 实读确认 SANDBOXED 计入 functional。
- GUI：`results/master_v8.log` 15 个不同 `evidence: results/master_v8/real_gui_rN`；15 份 `real_client_gui.json` 全 PASS。
- NSME 复算：`python3 scripts/nsme_report.py results/round_{1,2,3,5..16}/nexus-loader.log --top 5`（只读，产物写 /tmp）。
- 工作树核对：`git status` 显示本代理改动仅三文档 + 新建 docs 文件；其余修改属并行子代理。

## REQUESTS
1. **R5-16-1（主代理对账）NSME 分布口径**：调度口径"84 缺口 / Top-3 DeferredHolder.create ×24 / ForgeConfigSpec.define ×12 /
   ModList.get ×12"未能由树内日志复现（15 份 round 日志合计 unresolved=146，Top-3 为 define ×20 / ModList.get ×20 /
   DeferredHolder.create ×16；dual_end 1.21.1 日志为 7）。已两套并列写入 CHANGELOG，请主代理确认 84 的统计窗口
   （或在新 dist 复测后以 `NSME-ROUND` 行 / `nsme_report.json` 为准刷新）。
2. `results/analysis/round5_loaded_uplift.md` 落地后，请其属主同步把 `docs/round5_mainline_analysis.md` §1 的"生成中"改为在树，
   并在 CHANGELOG v9.7 Round 5 段回填提升面数字（本代理不改他人产出）。
3. Round 5 在途红项（`src/nexus/bukkit/BukkitKernel.java` OpConsoleSender 3 处 LITERAL_BODY）请文件属主收尾归零，
   否则门禁 [1/8]/[3/8]/[7/8] 在集成时会 FAIL。
