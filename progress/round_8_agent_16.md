# Round 8 · SA-8.16 — V8SelfTest 统一入口扩充（Round 5-7 新 selfTest 纳入）

- 代理：SA-8.16（Round 8）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（Temurin 21.0.13.1）
- 拥有文件（仅改这些）：`src/nexus/selftest/V8SelfTest.java` + 本进度文件
- 约束遵守：**未手写 ASM 改 net/minecraft 类、零 git 操作、未启动游戏**；其它 src 文件零触碰

## STATUS

**DONE** — 全树 `public static String selfTest()` 盘点 13 处（已纳入 1 处 + 本轮补齐 12 处）+ 等价 main 入口 1 处（ResourceLocationBridgeSelfTest）纳入 V8SelfTest 统一门禁；门禁项 **5 → 18**，全部走「失败不阻断」路径（12 处 selfTest() 经新增的**子 JVM 反射直调**模式 `V8SelfTest call <class> <repo>`，1 处 main 走既有 `runChildMain`）。

`V8SELFTEST: PASS (18/18)`，exit 0（见 RUN）。新增项零 SKIP（data/mappings 与 real_client 均在位，全部真实运行）。

## 盘点（grep `public static \w+ selfTest\(` + `class \w*SelfTest` + `SELFTEST:` 结论行）

| 入口 | 形态 | 既有状态 | 本轮 |
|---|---|---|---|
| `nexus.translate.ForgeSrgRemapper.selfTest()` | 单行 `[SRG] selftest PASS\|FAIL\|WARN` | 已纳入（进程内反射，SA-3.10） | 不变 |
| `nexus.selftest.IRemapperTargetRemapSelfTest` main | `IREMAPPER-TARGET-REMAP SELFTEST:` | 已纳入（子 JVM，SKIP 语义保留） | 不变 |
| `nexus.translate.NexusIRemapper.selfTest()` | `[NEXUS] IRemapper selftest PASS\|FAIL: ...` | 缺 | **纳入** `iremapper-table` |
| `nexus.translate.nsme.NsmeBridgeRegistry.selfTest()` | `NsmeBridgeRegistry self-test: PASS (bridges=N)` | 缺 | **纳入** `nsme-bridge-registry` |
| `nexus.translate.nsme.NsmeTopPatternResolver.selfTest(Path)` | 多行日志 + 末行 `[NSME-RESOLVE] self-test: PASS\|FAIL` | 缺（Round 5-7 新增） | **纳入** `nsme-top-pattern-resolver`（home=仓库根 → 真实映射断言全跑） |
| `nexus.translate.nsme.NsmeBridgeSrgMember` / `NsmeBridgeFabricMember` / `NsmeBridgeConfigSpec` / `NsmeBridgeForgeLazy` / `NsmeBridgeForgeNetwork` / `NsmeBridgeConsumption` / `ForgePatchMemberBridge` `.selfTest()` | `X self-test: PASS\|FAIL (...)` | 缺 | **纳入** 7 项 `nsme-bridge-*` / `forge-patch-member-bridge` |
| `nexus.translate.nsme.SrgGapReport.selfTest()` | `SrgGapReport self-test: PASS (N checks)\|FAIL`（另有 `--selftest` main） | 缺 | **纳入** `srg-gap-report` |
| `nexus.mixin.MixinConflictHandler.selfTest()` | 多行报告，末行 `SELFTEST PASS n/n\|FAIL n/m` | 缺 | **纳入** `mixin-conflict-handler` |
| `nexus.selftest.ResourceLocationBridgeSelfTest` main | `== RL-BRIDGE SELFTEST SUMMARY (host): PASS (failures=N) ==`，参数 `<mappings> <host> <expectArmed>` | 缺（TranslationEngine 重写链静态自检；TranslationEngine 本身无 selfTest） | **纳入** `rl-ctor-bridge`（`data/mappings/1.21.1_server_mappings.txt 1.21.1 true`；映射缺失 → 门禁直接 SKIP，因其 main 无参 exit 2 无 SKIP 自报） |
| `nexus.translate.ContentInjector.selfTestDonorScan(Path)` → int | 返回 donor 路径长度/计数，非结论 | V4SelfTest 消费 | **有意不纳入** |
| `nexus.net.HeadlessClient.selfTest()` | 包私有 `static void`，拉起客户端 | — | **有意不纳入**（禁启游戏） |
| `nexus.selftest.SelfTest`/`SelfTestRunner`（V4/V9/T3G）、`EngineSelfTest`（需真实服务端 jar 参数） | 另立门禁/需外部资产 | — | **有意不纳入**（避免双重门禁与资产耦合） |

## CHANGES（仅 `src/nexus/selftest/V8SelfTest.java`，+211 行）

1. **新增子 JVM 反射直调模式** `V8SelfTest call <class> [home]`（`callSelfTest`）：反射调 `<class>.selfTest()`（无参形；无则取唯一 `Path` 参数形，home 作实参），原样透传返回报告（可多行），末尾打印规范结论行 `[V8SELFTEST-CALL] <class> SELFTEST: PASS|FAIL|SKIP (detail)`，退出码 0=PASS/SKIP、1=FAIL；任何 Throwable（含 LinkageError/CNFE）在子进程内收敛为 FAIL。
2. **结论解析** `verdictOfReport`：取报告末个非空行为结论行，行内 **FAIL 优先** → 其次 `SKIP|WARN`（WARN=ForgeSrgRemapper 的环境缺口约定）→ 再次 PASS → 均无 FAIL（无法识别）。覆盖现有全部结论形（`X self-test: PASS (...)` / `[NEXUS] IRemapper selftest PASS: ...` / `SELFTEST PASS 60/60` / `SrgGapReport self-test: FAIL (14 pass/1 fail)`）。约定写入 javadoc：结论行为 PASS 时不得含大写 FAIL 字样。
3. **父进程判定** `runSelfTest`：复用 `runChild`（实时透传 + `<work>/<name>.log` + 单项超时），判定只看**退出码 + 末个规范结论行**（`lastVerdict`），不用 `contains`——被调方报告正文里出现 `SELFTEST: FAIL` 字样不会误判；超时/无结论行 → FAIL，后续项照常。
4. **为何子 JVM 而非进程内直调**：12 处 selfTest() 中 NsmeTopPatternResolver 会挂载 tiny 映射、NsmeBridgeFabricMember/Consumption 读写静态表与临时目录、MixinConflictHandler 改写 `-Dnexus.mixin.conflict` 与 MixinConflictGuard 矩阵（ConflictResolver 未 init → `persist()` 不落盘，已核实 `config/nexus-conflicts.json` 时间戳未变）；每项独立 JVM 使静态状态/系统属性/临时目录互不串扰，且任一项 `System.exit`/卡死只红自己。
5. `runChildMain` 的命令行拼装抽为 `childCommand(...)`（行为不变，供两类子项复用）；`SELFTEST_PREFIX` 兼容 `XXX SELFTEST SUMMARY (host): PASS` 形 + `detailOf` 去掉 `== ... ==` 包裹（rl-ctor-bridge 详情由 `== RL-BRIDGE SELFTEST SUMMARY (1.21.1): PASS (failures=0) ==` 收敛为 `failures=0`；其余项详情不变）。
6. `runRlBridge`：映射在位 → `runChildMain(rl-ctor-bridge, ResourceLocationBridgeSelfTest, <mappings> 1.21.1 true)`；缺失 → 直接报 SKIP（不派子进程）。
7. 类 javadoc：门禁清单补齐 13 新项 + 「有意未纳入」清单 + `call` 用法行。

**不变**：`selftest`/`f11` 两种既有模式语义、既有 5 项的判定逻辑（`runChildMain` 的 exit/contains 规则原样）、总计行格式 `V8SELFTEST: PASS|FAIL (N/M)[ skipped=K]`。

## RUN

### 编译
- 全树 javac（`find src -name '*.java'` = 7824 文件，`-J-Xmx4g -cp lib/* -d <private>`）**三次尝试均 EXIT=1，错误全部在他人 Round 8 进行中的文件**（非本代理所有，未触碰）：
  - 11:00：`TranslationEngine.java:103/390/392/514/668`（spigotContext/SPIGOT_CONTEXT_NAMES_FILE 符号缺失，SA-8.x Spigot 链进行中）+ `org/bukkit/entity/Player.java:47`、`ProjectileSource.java:12`、`CraftPlayer.java:14`（CommandSender/Audience 默认方法冲突）共 9 errors；
  - 11:06 / 11:09：`net/minecraft/world/level/levelgen/{LegacyRandomSource,WorldgenRandom,XoroshiroRandomSource}.java:8: no interface expected here` 共 3 errors。
- `build/classes` 在本沙箱为**争用目录**：本轮期间被其它代理反复 `rm -rf`（我创建后两次在子项运行中被清空——门禁如实报 `FAIL (2/18)` / `FAIL (0/18)`，每项 CNFE 独立红、总计正确 FAIL、exit 1，顺带实证了「失败不阻断」）。
- 因此本代理改动以**等价类路径**编译/验证：`V8SelfTest.java` 单独 `javac -cp "dist/nexus-loader.jar:dist/lib/nexus-api.jar:lib/*"` → **EXIT=0**（dist 为 10:49 最近一次成功全树构建的产物，即 build/classes 的打包形态，含 Round 5-7 全部 selfTest 类）；运行类路径 `/tmp/sa8_16/patch:dist/nexus-loader.jar:dist/lib/nexus-api.jar:lib/*`（= build/classes 内容 + 新 V8SelfTest 优先）。**全树可编译后请主代理按字面命令 `java -cp "build/classes:lib/*" nexus.selftest.V8SelfTest` 复跑一次**（见 REQUESTS 1）。

### 门禁（最终源码 sha1 2c5cc3869291，work=/tmp/sa8_16/work_final，逐项日志 `<name>.log` 同目录）
```
[V8SELFTEST] srg-remapper: PASS (checks=15)
[V8SELFTEST] bukkit-api: PASS (263 assertions)
[V8SELFTEST] iremapper-target-remap: PASS (checks=31, mappings=119771, host=1.21.1)
[V8SELFTEST] jarjar-real-corpus: PASS (130 jars, 140 entries)
[V8SELFTEST] f11-transpile-roundtrip: PASS (controlRejected=true pipelineLoaded=true)
[V8SELFTEST] iremapper-table: PASS (entries=119771, fof<->TitleScreen roundtrip ok, desc map/unmap ok (fof/apn), unknown passthrough ok ...)
[V8SELFTEST] nsme-bridge-registry: PASS (bridges=3)
[V8SELFTEST] nsme-bridge-srg-member: PASS (exit=0)
[V8SELFTEST] nsme-bridge-fabric-member: PASS (exit=0)
[V8SELFTEST] nsme-bridge-config-spec: PASS (spec=true detector=true behavior=true; exercised (real Builder + commons-lang3 Pair))
[V8SELFTEST] nsme-bridge-forge-lazy: PASS (spec=true detector=true behavior=true; exercised (real Lazy stub))
[V8SELFTEST] nsme-bridge-forge-network: PASS (exit=0)
[V8SELFTEST] nsme-bridge-consumption: PASS (dispatch=true registered=true generation=true persistence=true defineListDispatch=true defineListBehavior=true defineListShadow=true seedGate=true; exercised ...)
[V8SELFTEST] forge-patch-member-bridge: PASS (descShape=true/true/true/true/true/true; owner=true/true/true/true)
[V8SELFTEST] nsme-top-pattern-resolver: PASS (exit=0)        # 子进程末行 [NSME-RESOLVE] self-test: PASS（真实 1.21.1 映射 + TSRG 链 + tiny 断言全跑，~15s）
[V8SELFTEST] srg-gap-report: PASS (15 checks)
[V8SELFTEST] mixin-conflict-handler: PASS (60/60)
[V8SELFTEST] rl-ctor-bridge: PASS (failures=0)                # GATE/BRIDGE/KEPT/OBF-BRIDGE 四面 PASS，armed=true
V8SELFTEST: PASS (18/18)                                      # exit=0，墙钟 17s–1m22s（iremapper-target-remap 为主）
```
三次完整运行（work/work3/work_final）均 `PASS (18/18)`、exit 0；单独 `call` 模式逐项 12/12 exit 0。

### 负向验证（FAIL 路径）
- `V8SelfTest call java.lang.Object <repo>` → `[V8SELFTEST-CALL] java.lang.Object SELFTEST: FAIL (selfTest() threw java.lang.NoSuchMethodException: ...)`，exit 1；`call no.such.Class` → CNFE 收敛为 FAIL，exit 1。
- 子项 `iremapper-target-remap` 真实 client jar 路径仍在位时运行 PASS；`-Dnexus.selftest.clientJar=` 空串强制 SKIP 语义未动。
- 副作用核验：`config/nexus-conflicts.json` mtime 10:53:17（早于本轮全部运行）未变；MixinConflictHandler 日志中的「persisted」字样仅为其日志文案，`ConflictResolver.persist()` 在未 init 时为 no-op（源码 L368 核实）。

## REQUESTS

1. **【主代理 · 全树可编译后复跑】** 待 TranslationEngine / org.bukkit / net.minecraft stubs 的 Round 8 进行中改动收敛、全树 javac 通过后，按字面命令 `java -cp "build/classes:lib/*" nexus.selftest.V8SelfTest` 复跑一次以固化 `build/classes` 口径证据（本轮因 build/ 争用 + 他人半成品编译失败，只能用 dist 等价类路径验证）。预计 `PASS (18/18)`。
2. **【可选 · selfTest 作者】** 新增 `selfTest()` 时请遵守结论行约定：末行 `X self-test: PASS|FAIL|SKIP (...)`，PASS 行不要含大写 `FAIL` 字样（解析器 FAIL 优先），即可零改动纳入——只需在 `runAll` 加一行 `runSelfTest("<name>", <CLASS>, repo, work)`。
3. **【信息 · 用时】** 门禁全量 17s–1m22s；新增 13 项合计约 25s（nsme-top-pattern-resolver ~15s 为大头，真实映射链），其余各 <3s。如需加速可对 top-pattern-resolver 传 `home=null`（退化为无映射检查），但会失去 Round 5-7 的真实映射回归面，不建议。
