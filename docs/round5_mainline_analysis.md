# V9.7 Round 5 主线分析引用（索引文档，SA-5.16 入档 2027-01-02；Round 6 SA-6.16 回填 §1 表状态与 §5 复测结果）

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
| 2 | `results/analysis/round5_loaded_uplift.md` | **在树**（SA-5.12，19 KB，09:04Z；Round 6 回填） | **输出分析**：round_16 的 58 个 LOADED 槽逐槽核对三类运行期证据——(a) 命令已注册 Brigadier 但 RCON 未探针 / 负结果 **9**、(b) 有监听 / 注册回调但无真实触发 **20**、(c) 无可观测行为面 **29**；RCON 真实到达 executor 3 次全被判负（控制台权限恒 false / adventure 输出不入 RCON）；升级表 +1 / +5 / +9 |
| 3 | `CHANGELOG.md` v9.7「Round 4 完成」段 | 在树（SA-5.16） | Round 4 逐子代理成果 + commit `7479027` 集成侧说明 |
| 4 | `CHANGELOG.md` v9.7「FUNCTIONAL 判定收紧」段 | 在树（SA-5.16） | SA-4.9 行为级证据三选一规则（R4-9） |
| 5 | `CHANGELOG.md` v9.7「混沌主线 16 轮完成（旧 dist 基线）」段 | 在树（SA-5.16） | 槽位基线 / REAL-CLIENT-GUI 15 轮 PASS / NSME 分布（调度口径与复算口径并列） |
| 6 | `docs/real_client_gui_proof.md` §8.7 | 在树（SA-4.13；§8.7.1 1.20.4 证据 (A) 级由 SA-6.16 Round 6 升级） | 多版本真实客户端 GUI 实证（1.20.4 fdg 树内 `results/real_gui_1204/` + 1.21.1 四跑） |
| 7 | `CHANGELOG.md` v9.7「Round 5 完成」+「dual_end 1.21.1 新 dist 复测」段 | 在树（SA-6.16） | SA-5.1..SA-5.16 逐条成果 + 09:32Z 新 dist 单宿主复测（DUAL_OK 7/14，与调度口径 9/14 并列存证） |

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

- 本文件 Round 5 入档时复测尚未执行，**不宣称任何提升**；提升面以
  `results/analysis/round5_loaded_uplift.md` 落地后的数字为准。
- `round3_bothfail_taxonomy.md` 的 dual_end 快照早于 Round 4 修复，其"30 槽源码已修、双端未复测"
  的判断是 Round 5 的待验证假设，不是结论。
- **Round 6 补注**：`round5_loaded_uplift.md` 是对**旧 dist** round_16 的分析（不是新 dist 复测结果），
  其 (a)/(b)/(c) 分类与升级表是 Round 5 修复（SA-5.4 控制台权限 / SA-5.10 plugins/ 归档）的输入；
  新 dist 下的提升尚未在混沌跑中读出（见 §5）。

## 5. Round 5 复测结果回填（Round 6，SA-6.16；全部取自树内产物，不启动游戏）

| 复测面 | 结果 | 出处 |
|---|---|---|
| dual_end 1.21.1 新 dist（09:31–09:32Z，14 槽显式 modset） | **DUAL_OK 7 / CLIENT_FAIL 3 / CLIENT_ONLY 3 / BOTH_FAIL 1**（dualOkRate 0.5；旧 dist 07:33Z 为 6/3/2/1/2）；Mekanism SERVER_ONLY → DUAL_OK，EssentialsX CLIENT_FAIL → CLIENT_ONLY；真实失败队列 7 件 = FarmersDelight / IE / Jade / Botania / EssentialsX / GriefPrevention / Dynmap；宿主级 `HOST_CLIENT_FAILURES`（3 槽 per-slot `[NEG-GATE HIT: VerifyError]`），BASE-VERSION / realClientGui（PASS 477,177 B）/ guiProof / negativeGate / probeCompleteness 均 OK | `results/dual_end/dual_1.21.1.json` / `summary.json`；`CHANGELOG.md` v9.7 对应段 |
| "DUAL_OK 9/14" 调度口径 | **树内未复现**：HEAD judge 对同一 stage 只读回放仍 7/14（round5b 过滤只改宿主级扫描，per-slot `neg_hit` 仍裸匹配）；两套并列存证，REQUEST R6-16-1 | `/tmp/sa6_16_rejudge` 回放（不改树）；commit `7a12db6` 说明 vs 其提交的 JSON |
| 混沌 Top-3 NSME（SA-5.1 / SA-5.2） | 新 dist 服务端日志 `ModList.get()` / `DeferredHolder.create` / `ForgeConfigSpec$Builder.define(` NSME 均 0 条（旧 dist 每轮 14 个 unresolved 中占 8 个） | `results/dual_end/work/1.21.1/nexus-loader.log` |
| §3 观察点逐槽 | GriefPrevention：`Server.getDefaultGameMode` NSME 消失（同舱 `BehaviorProbe … getDefaultGameMode()` ×3 真实调用留痕，SA-4.1 生效），新缺口 `FileConfiguration.isBoolean`；EssentialsX：PluginLogger VerifyError 消失（客户端 NEXUS_LOADED），服务端 onEnable NPE（根因被 handleCrash 掩盖）；Jade：服务端 NEXUS_LOADED，客户端 `BlockHitResult → HitResult` VerifyError；Botania：ICCE/NCDFE 误报 → 形态槽 VerifyError（SA-5.6 预告）；IE：`IModFileInfo.versionString()` NSME；Mekanism：SERVER_ONLY → DUAL_OK（残余 `ModContainer.getModInfo` / `RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `RegisterLayerDefinitions`）；Dynmap：解析面 RESOLVED，运行期 NSFE 仍在（desc 改写未接线） | `results/dual_end/work/1.21.1/nexus-report.json` + 客户端 harness diagnostic |
| 轮 3 / 轮 4 宿主 FATAL、混沌 FUNCTIONAL / LOADED / FAILED 基线、`NSME-ROUND` 行 | **尚未以新 dist 重跑**（dual_end 不产出 RCON / plugins 归档 / NSME-ROUND），SA-5.4 / SA-5.10 / SA-4.12 的效果待下一次混沌跑 | `results/master_v8.log` 仍为 07:40–08:24Z 旧 dist 跑 |
| 1.20.4 真实客户端 GUI | 树内 PASS（`results/real_gui_1204/`，524,651 B），但 `summary.json` 1.20.4 行仍为 04:55Z 旧值（R4-3 开放） | `docs/real_client_gui_proof.md` §8.7.1 / §8.7.2 |

## 6. Round 6 处置指针（Round 7，SA-7.13）

§5 逐槽观察到的 7 槽缺口已由 Round 6（SA-6.1..SA-6.16，集成 commit `262963f`，累计 96 子代理）做源码级根修：
Botania 形态槽 VerifyError → SA-6.1 值转换桥；IE `IModFileInfo.versionString` → SA-6.2；GriefPrevention `isBoolean` → SA-6.3；
EssentialsX onEnable NPE 真因（`getBukkitVersion` 契约）→ SA-6.4；Dynmap `dfy.q` 翻译期 desc 改写 → SA-6.5；
FarmersDelight `PLACEMENT_MODIFIER_TYPE` → SA-6.6；Jade → SA-6.15 十项诊断清单（未修）。
**槽位 → 修法 → 残余的完整映射、R6-16-3 八项对账与 Round 7 复测观察点见 `docs/round6_rootfix_map.md`**；
逐条成果全文见 `CHANGELOG.md` v9.7「Round 6 完成」段。边界不变：Round 6 全部为纯 JVM 冒烟级，双端 / 混沌
均未以 10:12Z 重建的 dist 复测，本文件 §5 的 7/14 仍是最新双端数字。**（Round 8 补注，SA-8.14）**：Round 7 亦已完成 15/16（集成 commit `9b45f65`，索引 `docs/round7_rootfix_map.md`），双端 / 混沌仍未以 Round 6 / Round 7 集成后的 dist 复测，7/14 维持为最新双端数字。
