# Round 3 — Agent 4（SA-3.4）CLIENT_ONLY 4 模组服务端入口失败攻坚

- 日期：2027-01-02（Round 3）
- 名下文件：`src/nexus/load/EntrypointInvoker.java`（唯一改动文件；未做任何 git 操作；未启动游戏；未手写 ASM 改 net/minecraft 类）
- JDK：`/home/z/my-project/tools/jdk21`
- 输入：`results/dual_end/dual_1.21.1.json`（CLIENT_ONLY × 4）

## STATUS

DONE（根因定位 + EntrypointInvoker 加固 + 规定命令编译 OK + 纯 JVM 服务端冒烟 PASS 20/20 断言）。
**注意**：根因不在本代理名下文件——4 槽服务端判定缺失是 `NexusKernel.runProbes` forge 路径的时间预算超出 harness 窗口（报告从未落盘），EntrypointInvoker 加固解决的是"入口异常/选择不可观测"这一层；NexusKernel 侧修复见 REQUESTS #1。

## ROOT-CAUSE

### 证据（dual_1.21.1.json，generatedAt 2027-01-01T11:59:52Z）

| 槽 | 文件 | eco | serverVerdict | server diagnostic | clientVerdict | client diagnostic |
|---|---|---|---|---|---|---|
| 01 | Clumps-6.0.0.28.jar | forge | ABSENT_FROM_REPORT | （空） | NEXUS_LOADED | `com.blamejared.clumps.Clumps -> instantiated (no onInitialize method)` |
| 02 | spark-1.10.37-forge.jar | forge | ABSENT_FROM_REPORT | （空） | NEXUS_LOADED | `me.lucko.spark.forge.ForgeSparkMod -> instantiated (no onInitialize method)` |
| 03 | Clumps-forge-1.20.1-12.0.0.4.jar | forge | ABSENT_FROM_REPORT | （空） | NEXUS_LOADED | 同 01 |
| 04 | spark-1.10.58-forge.jar | forge | ABSENT_FROM_REPORT | （空） | NEXUS_LOADED | 同 02 |

关键信号：`server.reachedDone=true`、`server.stoppedClean=true`、**`server.roundSummary=false`**、`server.verdictCounts={ABSENT_FROM_REPORT:4}`、`negativeGate.tripped=false`、`verdict=HOST_OK`。

### 根因链

1. **服务端不是"探测失败"，而是"从未产出判定"**：`dual_end_judge.server_artifacts()` 按 file 名读 `stage/nexus-report.json`；该文件由 `NexusKernel` 探测线程在 `runProbes()` **全部完成后**一次性写出（NexusKernel.java:274-277）。`roundSummary=false` 说明 `runProbes` 在 runner 的 `--timeout-probe 900s` 窗口内没有结束，服务端被 runner 按优雅停止杀掉（daemon 探测线程随 JVM 消亡）→ 报告缺失 → 4 槽全部 ABSENT_FROM_REPORT、diagnostic 为空 → judge 按 rank(-1) 判 CLIENT_ONLY。
2. **为什么跑不完**：4 个模组全是 `eco=forge`，服务端 `NexusKernel.runProbes` 对 forge-like 工件**不经过 `EntrypointInvoker.probe`**，而是：① `needsHostCapture` 循环逐工件等待 DedicatedServer 捕获，上限 180s（NexusKernel.java:379-385；bundler 宿主上 R1-1 删除 HostWeaver 后捕获不再发生，runner 自身注释 dual_end_test_runner.sh:655-658 已记载"forge/fabric/bukkit 系每 mod 空等 180s"）→ 4 × 180s = 720s；② `ForgeKernel.loadMod`；③ 批次尾 `fk.awaitLifecycle(240_000L)`（NexusKernel.java:532）→ 再 240s。合计 ≥ 960s > 900s 窗口。
3. **对照**：同一 4 槽在 2026-12-31 的 dual 轮（run_all.log）`roundSummary=true`（Done 后 2-4s）且服务端有判定（Clumps-6.0.0.28=FAILED_DIAGNOSED，spark ×2 + Clumps-1.20.1=NEXUS_LOADED → DUAL_OK/BOTH_FAIL）。回归点在捕获/生命周期等待路径（R1-1/R4 capture 域），与模组本身无关。
4. **客户端为什么"能载"**：`ClientHarness` 对所有生态直调 `EntrypointInvoker.probe`；forge-like 入口 = `@Mod` 注解类，`invoke()` 仅无参构造 → note `instantiated (no onInitialize method)` → invoked=1 → NEXUS_LOADED。这是**浅层构造判定**，不是 Forge 生命周期装载。因此双端不对称的真实含义是"客户端浅层实例化 vs 服务端 ForgeKernel 路径超窗未出报告"，而非"服务端入口抛异常被吞"。
5. **judge 缺口**：`dual_end_judge.py` 对 `roundSummary=false` + 服务端全 ABSENT_FROM_REPORT 仍给 HOST_OK，ABSENT_FROM_REPORT（rank -1）被静默折叠进 CLIENT_ONLY。

### EntrypointInvoker 服务端入口路径实查缺陷（本文件内，全部已修）

| # | 缺陷 | 位置（改前） | 影响 |
|---|---|---|---|
| A | 无入口选择证据：选中/跳过集合不可观测 | `entriesFor()` | 服务端 diagnostic 为空时无法区分"入口被门控跳过"与"入口执行失败" |
| B | main+server **双键同类**在专用服务端只调 `onInitialize`，`onInitializeServer` 从不执行（旧实现仅在"无 onInitialize"分支查找） | `invoke()` L273-288 | 真实 Fabric Loader 两键各调一次；服务端初始化缺失 |
| C | `NexusMod` 垫片入口无 try/catch：`onNexusLoad` 抛出即中止整个 probe，其余入口不再评估、不知是哪个入口抛的 | `invoke()` L250-256 | 异常虽经看门狗落诊断，但归因与剩余入口证据丢失 |
| D | mixin plugin 预载失败在入口路径被吞（`preloadMixinPlugins` 返回值被忽略，仅 mixin-only 路径消费 failures） | `invoke()` L155 | 同一异常两条路径两种口径 |
| E | `FabricModRegistry` 注入失败仅 WARN | `prepareFabricRegistry()` | 报告面不可见 |
| F | 看门狗：`InterruptedException` 被通用 catch 吞且不恢复中断位；`ExecutionException` 诊断无分类无入口归因；超时诊断不写卡在哪些入口 | `runWatchdog()` | 未得到判定的三种出口证据不足 |
| G | `ClassNotFoundException`/`NoClassDefFoundError` 无分类标签，混在裸堆栈文本中 | 各 note | 无法按家族聚合 |
| H | 本侧零选中（如服务端视角下仅 client 键）误报 `no entrypoint in metadata` | `probe()` | 诊断失真 |

## CHANGES（`src/nexus/load/EntrypointInvoker.java`，行号为改后，789 → 1036 行）

| 行号 | 内容 |
|---|---|
| 8-9 | 新增 import `java.util.concurrent.ExecutionException` |
| 52-91 | `probe()`：改为 `selectEntries()` 产出 `EntrySelection`，先落 **`[ENTRYPOINT] side=<env> file=<jar> selected=[...] skipped=[...] reason=...`** 证据行（`NexusLogger.result` → stdout + nexus-loader.log，与 NEXUS-MOD 判定行同面；不被 `countProbedFromSnapshot` 误计）。零选中 + 有侧别跳过时诊断改为 `no entrypoint selected for side=... (side-gated [client:x.Y])`（verdict 仍 RECOGNIZED_ISOLATED，行为不变） |
| 93-99 | 新增 `lastSelectionEvidence()`（最近一次证据行，冒烟/报告面读取） |
| 101-148 | `runWatchdog()` 加固：超时诊断附 `[ENTRYPOINT side= selected= skipped=]` 后缀；`InterruptedException` 单独捕获并 `Thread.currentThread().interrupt()`；`ExecutionException` → 落 `[ENTRYPOINT-ABORT] side= file= class=<TAG> :: <全链诊断>` 日志行 + 诊断 `[ENTRYPOINT-ABORTED <TAG>] ...`；提交面异常同样不吞 |
| 150-187 | 新增 `EntrySelection` 结果面（selected 有序去重 / skipped "键:类名" / rule） |
| 189-265 | `entriesFor()` → `selectEntries()`：生态规则文案化（fabric-like main+server 合并 / bukkit plugin.yml / forge-like @Mod 注解类 / unknown+legacy 扫描）；skipped 按"侧别账中存在但未进入选中集"如实记账；reason 含 `SideDetector.evidence()`；去重保序语义不变 |
| 267-282 | `invoke()`：`prepareFabricRegistry` 返回附注落 notes（#E）；`preloadMixinPlugins` 的 failures 并入 notes（#D，含 "failed" → 按既有 anyFailure 规则判 ISOLATED_PROBED） |
| 371-376 | classload failed 带 `classified(t)` 标签（#G） |
| 378-392 | `NexusMod` 入口按入口 try/catch：`NexusMod.onNexusLoad failed: [TAG] ...`，继续评估其余入口（#C） |
| 405-417 | 双键类：`onInitialize OK` 后，若 env=SERVER_DEDICATED 且 `serverEntrypoints.contains(entry)` → 调 `invokeServerInitializer`（#B） |
| 418-429 | 无 `onInitialize` 的 server 键类走 `invokeServerInitializer`；抛出时保持 V9.5-R2 原语义（不走 quilt/实例化回退） |
| 456-464 | forge-like 入口 `instantiated (no onInitialize method)` 追加 `[forge-like @Mod entry: construction only, no Forge lifecycle bus on entrypoint path]`（标明客户端 NEXUS_LOADED 的浅层语义） |
| 469-476 | `invoked==0` 诊断附 `[ENTRYPOINT side= selected= invoked=0]` |
| 482-503 | 新增 `invokeServerInitializer()`（onInitializeServer 真实调用，失败记 `onInitializeServer failed: [TAG] ...`） |
| 523-546 | `prepareFabricRegistry()` 返回 String 附注（null = 正常） |
| 899-963 | 新增 `classify(Throwable)`（链上最具体：CNFE / NCDFE / NSFE / NSME / VERIFY / EXIT_BLOCKED；否则 STATIC_INIT / TIMEOUT / INTERRUPTED / ERROR / EXCEPTION；恒非 null）与 `classified(t)` = `[TAG] <diagnosticOf(t)>` |

语义边界：verdict 规则未改（`invoked==0` → ISOLATED_PROBED；notes 含 "failed" → ISOLATED_PROBED；否则 NEXUS_LOADED）；唯一判定面变化是 #D（mixin plugin 预载失败现在计入 failed，与 mixin-only 路径同口径）。客户端入口选择语义未改（fabric server 键在 CLIENT 仍经合并主列表执行；证据行如实标注，见 REQUESTS #4）。

## COMPILE

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa3_4_classes src/nexus/load/EntrypointInvoker.java
→ rc=0（产物 /tmp/sa3_4_classes/nexus/load/EntrypointInvoker{,$EntrySelection,$MixinPluginPreload,$ProbeResult}.class）
```
改前基线同命令亦 rc=0（产物留存 /tmp/sa3_4_base，用于下方 A/B 对照）。

## SMOKE（纯 JVM，未启动游戏）

- 工作目录：`/home/z/sa3_4_smoke/`（仓库外）；最小 mod jar `sa34-smoke-mod.jar`：`fabric.mod.json` entrypoints `main=[smoke.Common, smoke.DoesNotExist]`、`client=[smoke.ClientOnly]`（静态初始化即抛，服务端若加载必可见）、`server=[smoke.Common, smoke.ServerOnly, smoke.BrokenLink]`（ServerOnly.onInitializeServer 抛 `IllegalStateException("server-init-boom")`；BrokenLink 静态初始化引用 jar 内不存在的类 → NCDFE；DoesNotExist 不在 jar 内 → CNFE）。
- 驱动：`java -Dnexus.side=server SmokeServerEntry <home> <jar>`（`SideDetector.detect()` → SERVER_DEDICATED；`ModScanner.scanDeep` → `NexusClassLoader` → `EntrypointInvoker.probe(..., 20000ms, null)`）。
- **结果：`SMOKE PASS`，20/20 断言，rc=0**（`run/smoke-server.out`）。核心证据：

```
[RESULT] [NexusLoader] [ENTRYPOINT] side=server-dedicated file=sa34-smoke-mod.jar selected=[smoke.Common, smoke.DoesNotExist, smoke.ServerOnly, smoke.BrokenLink] skipped=[client:smoke.ClientOnly] reason=eco=fabric (fabric-like: main+server keys merged in entrypoints list); env=server-dedicated evidence=forced by -Dnexus.side=server; server key selected; client key gated off on server-dedicated
[SMOKE-MOD] Common.onInitialize ran
[SMOKE-MOD] Common.onInitializeServer ran          ← 双键类服务端初始化（#B 修复后才会出现）
SMOKE verdict=ISOLATED_PROBED
SMOKE diagnostic=
  smoke.Common -> onInitialize OK
  smoke.Common -> onInitializeServer OK (dedicated env)
  smoke.DoesNotExist -> classload failed: [CNFE] java.lang.ClassNotFoundException: smoke.DoesNotExist (nexus bay sa34-smoke: not in own jars, kernel chain, or host loader) | ...
  smoke.ServerOnly -> onInitializeServer failed: [EXCEPTION] java.lang.reflect.InvocationTargetException: null <- java.lang.IllegalStateException: server-init-boom | ...
  smoke.BrokenLink -> classload failed: [NCDFE] java.lang.NoClassDefFoundError: smoke/missing/NotThere ...
```
- 落盘（`run/home/`）：`smoke-diagnostic.txt`（= ProbeResult.diagnostic）、`smoke-verdict.txt`（ISOLATED_PROBED）、`smoke-entrypoint-evidence.txt`（= 证据行）、`nexus-loader.log` 第 2 行即 `[ENTRYPOINT]` 证据行。断言含：client 入口未在服务端加载（diagnostic 不含 `client-entry-must-not-load`）、失败入口未被 `instantiated` 回退掩盖、异常消息 `server-init-boom` 保留。
- A/B 对照（同 jar、同驱动 `BaselineProbe`，仅 classpath 切换改前/改后类）：
  - BEFORE（/tmp/sa3_4_base）：无 `[ENTRYPOINT]` 行；**无** `Common.onInitializeServer ran`；diagnostic 无 `[TAG]`；`smoke.ServerOnly -> init failed: java.lang.reflect.InvocationTargetException: null`（`run/ab-old.out`）。
  - AFTER（/tmp/sa3_4_classes）：见上（`run/ab-new.out`）。
- 回归面：① 同 jar `-Dnexus.side=client` → `[ENTRYPOINT] side=client ... selected=[Common, DoesNotExist, ServerOnly, BrokenLink, ClientOnly] skipped=[]`，客户端行为与改前一致（server 键类仍 `instantiated`，legacy 语义保留；`run/ab-client.out`）；② 仅 client 键 jar 在 `-Dnexus.side=server` → `selected=[] skipped=[client:smoke.co.ClientInit]`，verdict RECOGNIZED_ISOLATED 不变，诊断改为 `no entrypoint selected for side=server-dedicated (side-gated [client:smoke.co.ClientInit]) ...`（`run/ab-clientonly.out`）。

## REQUESTS

1. **NexusKernel owner（根因修复，非本代理名下）**：`runProbes` 对 forge/fabric/bukkit 工件的 DedicatedServer 捕获等待按工件串行各等 180s，forge 批次尾再 `awaitLifecycle(240s)`；4 个 forge 槽即 ≥960s，超出 dual_end `--timeout-probe 900s`，`nexus-report.json` 从未落盘 → ABSENT_FROM_REPORT ×4 → CLIENT_ONLY。建议：(a) 捕获等待改为**批次共享**一次预算（而非每工件 180s）；(b) `nexus-report.json` **逐工件增量写**或 shutdown hook 写部分报告，harness 超窗杀进程时判定不再全丢；(c) 重跑 `dual_end_test_runner.sh --hosts 1.21.1` 验证 roundSummary=true 且 4 槽服务端有判定。
2. **dual_end_judge.py owner**：`--round-summary 0` 或服务端 ABSENT_FROM_REPORT 占多数时应判 `HOST_PROBE_INCOMPLETE`（非 HOST_OK）；ABSENT_FROM_REPORT 不应静默折叠为 CLIENT_ONLY。
3. **语义确认**：mixin plugin 预载失败现在在入口路径计入 failed（ISOLATED_PROBED），与 mixin-only 路径同口径。若希望仅信息性记录，改一行 note 文案即可（去掉 "failed" 字样）。
4. **客户端入口选择**：fabric `server` 键入口在 CLIENT 环境仍执行（ModScanner 并入主列表；`SideDetector.filterForEnv` 却日志为 SKIPPED——既有不一致，本代理未改以免客户端判定漂移，证据行已如实标注 `server-key entries stay via merged main list`）。若要对齐真实 Fabric 语义（客户端跳过 server 键），仅 server 键的模组在客户端会从 NEXUS_LOADED 变为 ISOLATED_PROBED，请确认后再做。
5. **forge-like 客户端判定含金量**：ClientHarness 对 forge 模组的 NEXUS_LOADED 仅是无参构造（已在诊断追加标注）。建议双端统一走 `ForgeKernel.loadMod` 路径，或为浅层实例化设独立 verdict，避免 CLIENT_ONLY/DUAL_OK 被浅层判定误导。
