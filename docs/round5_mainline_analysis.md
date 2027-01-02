# V9.7 Round 5 主线分析引用（索引文档，SA-5.16 入档 2027-01-02）

> 性质：**纯文档**——本文件只做指针与口径索引，不含新数字；所有数字均标注出处
> （`results/` 产物或 `CHANGELOG.md` v9.7 对应段）。未修改 `src/`、未 git 操作、未启动游戏。

---

## 1. 定位

Round 5（SA-5.1..SA-5.16）的主线 = **对 Round 4 修复做新 dist 复测**，回答一个问题：
Round 4 的 Bukkit 42 方法 / PluginLogger / MC 桩层次 / NeoForge FML / Forge 客户端生命周期 /
Botania 26 类 / obf 字段桥落码之后，混沌基线（旧 dist：每轮 FUNCTIONAL 3 / LOADED 58 /
FAILED 12，行为级 FUNCTIONAL 实为 0）能提升多少。

| # | 文档 | 状态（入档时点） | 作用 |
|---|---|---|---|
| 1 | `results/analysis/round3_bothfail_taxonomy.md` | 在树（Round 3 / SA-3.1，27 KB） | **输入基线**：5 宿主 68 槽复核，36 个 BOTH_FAIL 槽六类根因（C1 依赖缺失 16 / C2 Forge 桩 API 缺员 12 / C4 跨版 SRG 漂移 6 / C3 桩类型形态 2 / C5 客户端 JarJar 未装配 4 / C6 = 0），30 槽属"源码已修、双端未复测"，仅 C4 的 6 槽真开放 |
| 2 | `results/analysis/round5_loaded_uplift.md` | **生成中**（并行代理产出，入档时点树内不存在） | **输出分析**：Round 5 新 dist 复测的 LOADED→FUNCTIONAL 提升面（对照 §2 的收紧后口径） |
| 3 | `CHANGELOG.md` v9.7「Round 4 完成」段 | 在树（SA-5.16） | Round 4 逐子代理成果 + commit `7479027` 集成侧说明 |
| 4 | `CHANGELOG.md` v9.7「FUNCTIONAL 判定收紧」段 | 在树（SA-5.16） | SA-4.9 行为级证据三选一规则（R4-9） |
| 5 | `CHANGELOG.md` v9.7「混沌主线 16 轮完成（旧 dist 基线）」段 | 在树（SA-5.16） | 槽位基线 / REAL-CLIENT-GUI 15 轮 PASS / NSME 分布（调度口径与复算口径并列） |
| 6 | `docs/real_client_gui_proof.md` §8.7 | 在树（SA-4.13） | 多版本真实客户端 GUI 实证（1.20.4 fdg + 1.21.1 复跑） |

## 2. 比对口径（复测前后必须同一把尺）

1. **FUNCTIONAL 口径已收紧（R4-9）**：报告标签 `FUNCTIONAL_VERIFIED` 不再直接兑换 FUNCTIONAL，
   必须叠加行为级证据三选一——(a) RCON 真实分发（精确回显 + 非空且无否定文案）/
   (b) 事件真实触发（`real-executed N x` 与 `posted -> N handlers invoked` 双源交叉）/
   (c) 可验证数据文件（`plugins/<pluginId>/` 下非空、非 jar、mtime ≥ 启动锚点）；
   否则降级 LOADED（`[NO-BEHAVIOR]`）。因此 Round 5 的 FUNCTIONAL 数字**只能**与轮 5–16 基线
   （FUNCTIONAL 3 / LOADED 58 / FAILED 12，其中 FUNCTIONAL 3 全部是 SANDBOXED）对比，
   不能与轮 1–2 的收紧前口径（FUNCTIONAL 12）对比。
2. **被测对象**：基线 = Round 4 修复前的旧 dist；Round 5 = 集成 commit `7479027` 后重建的 dist。
   复测前先确认 `dist/nexus-loader.jar` 的构建时间晚于 Round 4 集成。
3. **REAL-CLIENT-GUI**：基线 15/15 轮 PASS（`results/master_v8/real_gui_r{1,2,3,5..16}/`），
   轮 4 因宿主 `no-done` 无钩子产物——复测以"零崩溃 + 每轮 PASS"为不变量，不作为提升指标。
4. **NSME**：`NSME-ROUND` 行与 `results/round_N/nsme_report.json` 自 SA-4.12 起接线，
   基线日志中尚无该行；Round 5 复测是首次可按轮读 `nsmeResolved/nsmeUnresolved` 的跑。
   基线 NSME 分布两套口径见 `CHANGELOG.md` v9.7 混沌段 ③（调度口径 84 / 树内复算 146，
   待对账 REQUEST R5-16-1）。

## 3. 复测观察点（Round 5）

- 轮 3（1.16.5）`rcon-session-failed` 与轮 4（1.18.2）`no-done` 两处宿主 FATAL 是否复现
  （`results/failures.txt`）。
- Round 4 根修的对应槽位是否由 FAILED_DIAGNOSED / CLIENT_FAIL / SERVER_ONLY 翻转：
  GriefPrevention（`Server.getDefaultGameMode`）、EssentialsX（PluginLogger VerifyError）、
  Jade / Botania（桩层次 VerifyError；Botania 另有跨版 `ArmorMaterial` ICCE 开放项）、
  ImmersiveEngineering（`ParallelDispatchEvent` NCDFE）、Mekanism（客户端生命周期 SERVER_ONLY）、
  Dynmap（`dfy.q` NSFE）。
- 9 个 `[NO-BEHAVIOR]` 降级槽中，哪些能在新 dist 下取得 (a)/(b)/(c) 证据回到 FUNCTIONAL。

## 4. 诚实边界

- 本文件入档时 Round 5 复测尚未执行，**不宣称任何提升**；提升面以
  `results/analysis/round5_loaded_uplift.md` 落地后的数字为准。
- `round3_bothfail_taxonomy.md` 的 dual_end 快照早于 Round 4 修复，其"30 槽源码已修、双端未复测"
  的判断是 Round 5 的待验证假设，不是结论。
