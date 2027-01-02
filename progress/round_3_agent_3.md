# Round 3 · SA-3.3 服务端 ABSENT_FROM_REPORT 根因修复（报告链 + 内核扫描/探测队列）

- 代理：SA-3.3（Round 3）
- 拥有文件（仅改这些）：`src/nexus/report/JsonReport.java`、`src/nexus/report/ReportState.java`（新建）、`src/nexus/core/NexusKernel.java`
- JDK：`/home/z/my-project/tools/jdk21`；未启动游戏/服务端；无 git 写操作；未手写 ASM 修改 net/minecraft 类
- 验证面：规定命令编译 EXIT=0 + 纯 JVM 冒烟（33 项，报告账本生命周期）+ JVM 退出钩子子进程测试

## STATUS

**DONE** — 报告链改为「判定即入账、原子落盘、中止/退出兜底」，扫描队列对 `.JAR` 大小写与一层子目录兼容且 scanDeep 崩溃不再丢工件，宿主就绪等待有界化；编译通过；纯 JVM 验证全绿。双端真跑未做（禁止启动游戏），需主代理重建 dist 后复跑 dual-end 验收。

## ROOT-CAUSE

### 0. 前提核验（归档结果）
- `results/dual_end/dual_{1.16.5,1.18.2,1.20.4,24w06a}.json` 的「9 BOTH_FAIL」在服务端报告里**都有判定**：`FAILED_DIAGNOSED`（Lazy.of ICDFE / ichunutil NSME / InvocationTargetException 等，见 `server.artifacts[].diagnostic`），客户端侧为 `ISOLATED_PROBED`。这 9 槽是真实服务端失败，不是报告缺席。
- 归档中真实 ABSENT 的实例是 `dual_1.21.1.json`：4/4 `serverVerdict=ABSENT_FROM_REPORT`，对应 R6-13「bundler 宿主 DedicatedServer 捕获不发生 → 每个 fabric/forge/bukkit 舱探测前空等 180s → 探测相超过 harness 900s 窗口 → 停服 → 报告一份不落盘」。
- 若新一轮仍有 9 槽 ABSENT：新报告顶层 `complete` / `probePhase` / `probeError` 与 `unprobedArtifacts[].reason` 会直接给出缺席原因（本轮新增的自描述面）。

### 1. 报告写入时机（主因）：整份报告只在探测环**完全走完**后写一次
旧链：`runProbes` 把判定攒进局部 `entries` → 返回 Map → 探测线程 `JsonReport.write` 一次性落盘。任一环节中断即**零报告**：
- 探测环任意未捕获抛出（`annotateNsmeSubfamily`、`artifactEntry/a.toMap()`、forge 批次 `awaitLifecycle/commandsRegistered/handlersExecutedBy`、尾部六个 `describeMap()` 任一抛出）→ `catch (Throwable)` 只记 `probe thread died`，**不写报告**；
- harness 等待 `NEXUS-ROUND-SUMMARY` 最多 900s，超时即 `kill` 服务端 → 守护探测线程随 JVM 死亡，报告未写；
- 时序竞态：`NEXUS-ROUND-SUMMARY` 在 `runProbes` 内**先**打日志，报告在**其后**才写——harness grep 命中即走停服流程，理论上可在写入前杀进程。

### 2. 写入非原子
`Files.write` 直接覆盖终态路径：JVM 在写入中途被 kill 留下截断 JSON → `dual_end_judge.load_json` 解析失败 → 整轮 ABSENT（与服务端崩溃不可区分）。

### 3. 扫描过滤漏扫
`Files.newDirectoryStream(dir, "*.{jar,litemod}")`：Java glob **大小写敏感** → `Foo.JAR` 静默不入队；只看顶层 → `mods/<sub>/x.jar` 不入队；`scanDeep` 抛出时仅记 `scan crashed` 日志、工件**被丢弃**（无判定）。`.jar.disabled` 不入队属禁用语义，保持。

### 4. 探测超时与宿主就绪等待
- 入口点探测看门狗实际为 **8000ms**（`EntrypointInvoker.probe(..., 8000L, ...)`，非 20s），超时返回 `TIMEOUT`（标签 `ISOLATED_TIMEOUT`）——判定本身正确，问题只在「攒到最后才落盘」。
- 真正拖垮探测相的是探测**前**的两段无界等待：`awaitWorldsReady(180s)` 与 DedicatedServer 捕获等待 `180×1s`，逐舱重复；引擎为 null（mappings 缺失）或捕获不发生时，16 舱 × 180s ≫ 900s 窗口（R6-13 实证形态）。

## CHANGES

### `src/nexus/report/JsonReport.java`（原子写协议）
- 同目录临时文件 `nexus-report.json.tmp`（CREATE/TRUNCATE）→ `FileChannel.force(true)` → `ATOMIC_MOVE + REPLACE_EXISTING`；不支持原子移动的文件系统退化为同目录 move（仍是 rename）。写入/替换失败时清理临时文件并抛出，终态文件保持上一份完整快照。读者永远只见完整 JSON。

### `src/nexus/report/ReportState.java`（新建：判定账本）
- `expect(artifact, reason)`：分流后登记全部待探工件；`record(artifact, verdict, diagnostic)`：判定即入账（条目结构 = 旧 `artifactEntry`：`toMap()` + verdict/diagnostic/quarantined）；`persist(phase, complete, error)`：快照 + 原子写；`persistQuietly`：写失败只记日志不击穿探测环。
- 快照结构：旧键全部保留（`generatedAt`/`nexusLoaderVersion`/`baseGameVersion`/`hostMode`/`mixinPipeline`/`javaVersion`/六个子系统维度/`dropInSandboxed`/`summary`/`artifacts`），新增顶层 `complete`、`probePhase`（triage/probing/done/aborted/jvm-shutdown）、`probeError`、`unprobedArtifacts`（file/ecosystem/modId/reason）；`summary` 新增 `unprobed`。
- **harness 语义不变**：`artifacts` 只含真实判定，未探工件不进 `artifacts`——`dual_end_judge.server_artifacts` / `verify_round` 对其仍得 `ABSENT_FROM_REPORT`（HOST_HANG / HARNESS-WIPEOUT 分级不受扰动），但报告自述「为什么没有判定」。
- `finish(rich)`：终态 complete=true（子系统维度供给器抛出降级为 `sectionsError`，报告仍写）；`abort(t)`：探测环异常 → 未探工件标注原因、已完成判定照常落盘；`shutdownFlush(reason)`：JVM 退出钩子兜底，已完成则零操作。
- `summary` 计数从 verdict 标签推导（口径与旧计数一致：FUNCTIONAL→nexusLoaded，FAILED/ISOLATED→isolatedProbed）；`summaryLine()` 输出与旧 `NEXUS-ROUND-SUMMARY` 键值段逐字一致。

### `src/nexus/core/NexusKernel.java`
1. **账本接线**：分流完成即建账本（host 委托在分流时即为终态、直接入账；隔离舱/不可读登记待探）并落第一份 triage 快照；注册 JVM 退出钩子 `nexus-report-shutdown-flush`。
2. **探测环**：`runProbes` 返回 void；UNREADABLE / 主循环 / forge 批次收尾的每个判定 `record + persistQuietly(PROBING)`；forge 待定舱登记「批次等待」原因；判定链尾部（亚族标注）、forge 批次等待与逐舱收尾全部逐项 try/catch（单舱异常 → 该舱 `FAILED_DIAGNOSED` 带真实异常，环继续）。
3. **时序**：终态 `report.finish` **先落盘再**打 `nexus-report.json written ... (judged/expected, writes/failed)` 与 `NEXUS-ROUND-SUMMARY`；探测环抛出 → `report.abort(t)` 后沿用既有 `NEXUS-ROUND-SUMMARY: ERROR=...` 终态行。
4. **子系统维度**：`richSections()` + `putSection` 逐项容错（抛出项写 `unavailable: ...`）。
5. **扫描队列** `scanDirectory`：`collectModFiles` 手工过滤（`isModFile`：小写比较 `.jar`/`.litemod`），下探一层子目录；`scanDeep` 抛出 → 构造 UNKNOWN/0 class 兜底工件（分流归 unreadable → 报告落 UNREADABLE）。
6. **宿主就绪等待有界化**：`awaitHostCapture()`——引擎为 null 时直接跳过（捕获面不存在，日志一次）；首次等待保持 180s 完整上限；某次耗尽后 `hostReadinessWaitExpired` 置位，后续舱（含 `awaitWorldsReady`）只给 15s 宽限。最坏情况从 N×180s 降为 180s + (N−1)×15s，16 舱在 900s 窗口内可收尾。
7. 删除已无引用的 `artifactEntry`、`TS` 常量及对应 import；`runProbes` 去掉无用的 `host` 形参。

## COMPILE

规定命令（最终一次，EXIT=0）：
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa3_3_classes $(find src/nexus/report -name '*.java') src/nexus/core/NexusKernel.java
→ EXIT=0（仅原有 deprecation/unchecked Note；产物 nexus/report/{JsonReport,ReportState,ReportState$RichSections}.class + nexus/core/NexusKernel.class）
```
备注：中途一次编译因**并行代理正在改写** `src/nexus/bukkit/BukkitKernel.java`（引用了当时尚不存在的 `PendingAwareScheduler`，06:55–06:56 处于半成品状态）而失败；等待其落定后规定命令通过。期间用 `-cp "lib/*:build/classes"`（不带的 sourcepath，基于上一致构建产物）单独验证了我的三份文件 EXIT=0。

## TEST（纯 JVM，不启动游戏；源码在 `/home/z/sa33_scratch/`，不入库）

1. `Sa33Smoke`（33 项 ALL PASS）：临时 mods/ 含 `alpha.jar`、`Upper.JAR`、`sub/nested.Jar`、`disabled.jar.disabled`、`garbage.jar`（非 zip）
   - 扫描队列 = {alpha.jar, Upper.JAR, sub/nested.Jar, garbage.jar}，disabled 不入队；garbage → classCount 0（归 UNREADABLE，不丢）。
   - 账本：triage 快照 `complete=false`、`artifacts=[]`、`unprobedArtifacts=4`、`summary.total=4/unprobed=4`；逐舱 record 后 NEXUS_LOADED / ISOLATED_TIMEOUT / FAILED_DIAGNOSED 三态均即时在磁盘上，summary 计数正确；无 `.tmp` 残留。
   - `abort`：phase=aborted、`probeError` 记录、3 条已完成判定保留、未探工件 reason 含 `probe loop aborted before this artifact`；`summaryLine()` 与旧格式逐字一致。
   - `finish`：complete=true/phase=done，子系统供给器抛出降级为 `sectionsError` 且报告仍写；完成后 `shutdownFlush` 零操作；`persistStats=5 writes, 0 failed`。
   - harness 语义：已判槽在 `artifacts` 以 file 为键可取；未探槽不在 `artifacts` → judge 仍按 ABSENT_FROM_REPORT 处理。
2. `Sa33ShutdownHook`（子进程）：triage 落盘 → record 1 舱 → `System.exit(0)` 模拟 harness 停服 → 磁盘报告 `complete=false`、`probePhase=jvm-shutdown`、1 条判定保留、未探工件 reason=`JVM shutdown before this artifact was probed ...`。
3. 静态门禁：`python3 tools/ast_analyzer.py src` → 六类空壳 0 发现（中途一次 MARKER 命中为变量名 `placeholder`，已改名 `fallbackArtifact`）；`TODO|FIXME|XXX|STUB|placeholder` 注释感知扫描在自有文件零命中（`SSSXXX` 为门禁 2 明示豁免的日期模式）。

## REQUESTS

1. **【验收】重建后复跑双端**：修复需 `scripts/build.sh` 重建 `dist/nexus-loader.jar` 后才进入 harness。复跑后若仍有服务端 ABSENT：先看 `nexus-report.json` 的 `probePhase`/`probeError`/`unprobedArtifacts[].reason`——`jvm-shutdown` = harness 停服早于探测收尾（看 `awaitHostCapture` 超时 warn 行判断是否捕获仍未发生，属 R4 capture 域）；`aborted` = 探测环异常（`probeError` 给出栈首）。
2. **【harness 建议，非拥有文件】** `dual_end_judge.py` / `verify_round.py` / `aggregate_v8.py` 可消费新键：`complete=false` 或 `summary.unprobed>0` 时把未探槽标为独立类别（如 `PROBE_INCOMPLETE`）而非与模组失败混计；`summary` 多了 `unprobed` 键，现有脚本按键取值不受影响。
3. **【疑似潜在缺陷，ForgeKernel 属主复核，本轮按原语义保留】** 主循环 forge 分支 `continue` 时 `finally` 仍执行：此时 `verdict` 仍为默认 `ISOLATED_PROBED`，于是 **待定舱的 loader 立即被 `unload()`**（jar 句柄关闭 + 共享 EventBus/Forge 总线订阅反注册），随后批次收尾才等待宿主生命周期投递——惰性装载与 handler 执行都在已关舱上进行，疑似压制 forge 舱的 `lifecycle handlers real-executed` 计数（verdict 封顶 NEXUS_LOADED）。修法方向：forge 待定舱在 finally 中跳过 unload，由批次收尾统一处置。
4. **【文档指标回填】** 新增 `ReportState`（方法数变化）会使 `tools/verify_docs.py` 的方法总数/覆盖率锚点失配，build 前请主代理跑 `python3 tools/verify_docs.py --fix`。
5. **【边界说明】** 一层子目录内与顶层同名 jar（`mods/a.jar` 与 `mods/sub/a.jar`）在报告中以 file 名为键会相互覆盖（harness 亦按 file 名取值；`ModArtifact.toMap` 用 `getFileName()`，非拥有文件）。真实 stage 无此形态；如需支持，建议 `toMap` 增加相对路径键。
6. **【观察】** 入口点看门狗实际为 8000ms（非任务描述的 20s）；超时判定 `ISOLATED_TIMEOUT` 现已即时落盘。`awaitWorldsReady` 对 bukkit 舱在引擎为 null 时本就直接返回，不受本轮宽限策略影响。
