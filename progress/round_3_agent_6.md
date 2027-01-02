# Round 3 · SA-3.6 Bukkit 插件 BOTH_FAIL 攻坚（BukkitKernel 加固）

## STATUS

DONE（加固落地 + 纯 JVM 冒烟 39/39 PASS）—— 仅改 `src/nexus/bukkit/BukkitKernel.java`
（836 → 1445 行；`src/nexus/bukkit/PluginLoader.java` 不存在，按任务约定只改内核）。
未启动游戏、未 git 操作、未手写 ASM 触碰 net/minecraft 类。编译退出码 0。

**数据面如实边界（先于结论）**：`results/dual_end/*.json`（5 宿主 68 槽）中 **没有任何
Bukkit 生态条目**——`mods[].eco` 全部为 `forge`，36 个 BOTH_FAIL 槽 100% 是 Forge mod
（create / PortalGun×2 / Morph×2 / TConstruct / Mekanism / waystones / jei），
`rg -c "bukkit|BUKKIT|plugin\.yml" results/dual_end` = 0 命中。这与
`results/bukkit_gap_report.md §1`"双端 BOTH_FAIL 面与 BUKKIT_API 亚族完全不相交"一致：
**"Bukkit 插件双端 BOTH_FAIL"的前提在 dual_end 数据里不成立**，不能把 36 个 Forge 槽归因到
BukkitKernel。本代理因此把任务落点放在任务书的第 2 条（加固）上，并以 round 报告里的
**真实 Bukkit 失败诊断**作为对照基线（见下）。

### 真实 Bukkit 失败基线（results/round_*/nexus-report.json，artifacts[].diagnostic）

| 插件 | 轮次 | 旧诊断（无阶段信息） | 本次加固后应标为 |
|---|---|---|---|
| LuckPerms-Bukkit-5.5.95 | 11×FAILED / 2×FUNCTIONAL | `load failed: NoClassDefFoundError: net/kyori/adventure/text/Component \| Class.getDeclaredMethods0 …` | `stage=ON_ENABLE`（帧链 `getDeclaredMethods0` = `registerEvents` 扫描监听器方法签名时缺 adventure 类；新增 `[BUKKIT] event registration failed: getDeclaredMethods on listener <类>` 定位到具体监听器） |
| slimefun-united-4.10-alpha | 12×FAILED / 1×FUNCTIONAL | `MODLIB_API: load failed: InvocationTargetException … BukkitKernel.loadPlugin:109 <- NoSuchMethodError: Slimefun.getClassLoader()` | `stage=CONSTRUCT`（主类构造器内 Slimefun.java:227） |
| worldedit-bukkit-7.2.20 / 7.3.10-beta-01 | 2×FAILED | `load failed: ExceptionInInitializerError: null \| Class.forName0 … <- IllegalStateException:` | `stage=MAIN_CLASS`（主类 `<clinit>` 版本门 ISE；hint 明示"class 文件在舱内，失败在静态初始化/链接"） |
| Chunky / CoreProtect / ServerRedirect / Literally-Nothing | 13× | `onEnable executed; commands [...] registered` | 成功路径不变（stage=null） |

加固前后 `scripts/extract_verify_constraints.py::classify_family` 对上述三类诊断的分类
**完全一致**（均 OTHER——Bukkit 诊断的异常名无包前缀，`RE_EXN` 本就不匹配，前后一致）；
`NsmeBridgeRegistry.parse` 对 Slimefun 形态诊断 old/new 解析结果 `equal=true`
（`PARSE-PROBE` 实测）。

## CHANGES（全部在 src/nexus/bukkit/BukkitKernel.java）

1. **生命周期分段诊断，`[BUKKIT]` 前缀**（L86 `DIAG_PREFIX`，L133 `loadPlugin`）
   - 阶段常量（public，面板可用）：`DESCRIPTION → MAIN_CLASS → CONSTRUCT → ON_LOAD →
     COMMANDS → ON_ENABLE → HOST_BRIDGE`。
   - 失败诊断格式：`[BUKKIT] stage=<STAGE> plugin=<name|?> :: <detail>`；异常阶段 detail
     保持历史 `load failed: <EntrypointDiagnostics 链>`（"load failed:" token 保留）。
   - `PluginLoadResult` 新增 `public final String stage`（成功为 null；旧 3 参构造保留，
     NexusKernel 消费点零改动）。每条失败同时经 `NexusLogger.warn` 落一行 `[BUKKIT]` 日志。
   - 格式契约（防下游扰动）：前缀无单引号、无大写 `Class `、无 ` <- `——不触
     `NsmeBridgeRegistry.parse` 形态 A/B，不改 `chain_segments` 切分与家族分类。

2. **plugin.yml 解析问题分流**（L300 `describePluginYamlProblem`，L283 `isBlankScalar`）
   - `PluginYaml.parse` 对"缺失 / 缺 name|main / 空值"统一返 null；现分流为：
     `plugin.yml not found at jar root`（+ 嵌套位置提示 `found at [nested/plugin.yml]`、
     `paper-plugin.yml present` 提示、`scanner entrypoint=`、`eco=`）/
     `required key missing: name=…, main=<absent>` / `required key is empty`。
   - **新发现**：MiniYaml 对空标量返回字面 `"{}"`，`main:` 空值此前会得到 `main="{}"`
     并带进 `Class.forName("{}")` → `ClassNotFoundException: {}`（冒烟实测）；现在在
     DESCRIPTION 阶段即判无效。

3. **主类解析失败候选提示**（L349 `mainClassHints`，L406 `scanPluginBay`，L514 `parseClassHeader`）
   - 只读扫描舱加载器 URL 面（file: jar → ZipFile；file: 目录 → Files.walk；上限 20000 类），
     按 JVMS §4.1 手工解析 class 文件常量池取 `this/super/access`（不经 ASM、不加载/不定义类）。
   - 候选 = superclass 链（≤16 级，支持抽象基类间接继承）终点为
     `org/bukkit/plugin/java/JavaPlugin` 的**具体类**（排除 ACC_ABSTRACT），最多列 5 个。
   - 另给：`case mismatch - jar contains X`（大小写敏感）、`<path>.class not present in plugin bay`、
     `is present - failure is in static initializer/linkage`（WorldEdit `<clinit>` 形态）、
     `is present and loadable (type mismatch)`（非 JavaPlugin 子类形态）。

4. **onEnable/onLoad 失败后清理（真实 Paper 语义）**（L247 `cleanupAfterFailedLoad`，L870 `unregisterCommands`）
   - 旧实现：onEnable 抛错 → 仅返回 FAILED，插件对象仍 `isEnabled()==true`、命令仍在分发表、
     `runTaskTimer` 在 nexus-scheduler 泵上**永久空转**、监听器仍登记——半启用插件可被
     dispatch 命中（R9-7 的 isEnabled 守卫对其失效）。
   - 现在：`disablePlugin`（→ onDisable，与 Paper `enablePlugin` catch 分支一致）→
     `scheduler.cancelTasks(plugin)` → `HandlerList.unregisterAll(plugin)` →
     `unregisterCommands(plugin)`；每步独立 try/catch，次生异常以 `| cleanup: …` 附在诊断尾，
     不吞主因；构造阶段失败（plugin==null）无可清理对象。
   - `registerEvents`（L926）：`getDeclaredMethods()` 的 `LinkageError`（LuckPerms 形态）
     先打 `[BUKKIT] event registration failed: getDeclaredMethods on listener <类> (plugin X)
     threw <Err>` 再原样重抛，阶段仍归 ON_ENABLE。

5. **调度器 sync 任务 pending 标记门面**（L1034 `PendingAwareScheduler`；L700 `getScheduler()` 返回门面）
   - 对外唯一 `BukkitScheduler` 面，底层 `NexusScheduler` 泵不变（NexusScheduler.java 未改）。
   - `serverLoopAlive()`：`TranslationEngine.get().bridge().dedicatedServer() != null`
     （阳性缓存；阴性 1s 内不重探，防宿主桥诊断刷屏）。
   - 无服务器主循环（客户端宿主 / DedicatedServer 未捕获 / 纯 JVM）时：`runTask` /
     `runTaskLater` / `scheduleSyncDelayedTask` / `runTaskTimer` 记入 pending 台账 +
     `[BUKKIT] scheduler: sync <kind> #<id> (plugin X, delay=…, period=…) PENDING - no server
     tick loop detected on this host; executed on nexus-scheduler pool instead of the main
     thread (main-thread affinity not guaranteed)`（前 8 条逐条，之后每 50 条一条）。
     **仍投递泵执行**——不静默丢弃、不改变既有插件行为（Chunky/LuckPerms 依赖泵执行），
     但把"主线程亲和性未保证"显式化。异步任务直通不计数。
   - 证据 API：`pendingSyncTaskCount()`、`pendingSyncSummary()`（`pendingSyncTasks=N
     byPlugin={X=n} serverLoopAlive=…`）、`serverLoopAlive()`；加载结束若本次有 pending，
     打 `[BUKKIT] stage=ON_ENABLE plugin=X :: N sync scheduler task(s) marked PENDING`。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "lib/*" -sourcepath src -d /tmp/sa3_6_classes src/nexus/bukkit/BukkitKernel.java
KERNEL_COMPILE_EXIT=0        （仅 Note: deprecated/unchecked 提示，与基线一致）
```
基线对照：改前同命令 EXIT=0；改后 EXIT=0。附带回归：`nexus.bukkit.BukkitApiSelfTest`
（/tmp/sa3_6_classes 前置 classpath）`BUKKIT-API SELFTEST: PASS (263 assertions)`。

## SMOKE（纯 JVM，不启动游戏/服务端）

夹具：`/home/z/my-project/sa3_6_smoke/`（9 个插件类编译进 12 个最小 jar，plugin.yml 由
`JarOutputStream` 现场生成；插件静态态经舱 loader 反射读取——隔离舱 child-first，
harness 自身类路径看不到同一份类）。运行：

```
java -cp "harnessClasses:/tmp/sa3_6_classes:build/classes:lib/*" SmokeHarness
SA-3.6 SMOKE: PASS (39 assertions)      RUN_EXIT=0     [BUKKIT] 日志行 29 条
完整输出：/home/z/my-project/sa3_6_smoke/smoke.out
```

覆盖矩阵与证据行（节选，`grep SMOKE-LOAD`）：

| 场景 | 断言要点 | 证据 |
|---|---|---|
| 完整生命周期 | plugin≠null / stage=null / labels=ping / onLoad→onEnable 序 / `dispatch("ping")` 命中 onCommand / `callEvent(PlayerJoinEvent)` 投递到 @EventHandler / sync delayed+timer **均执行** / async 执行 / `pendingSyncTaskCount()==2` | `[BUKKIT] scheduler: sync runTaskLater #2 (plugin SmokePlugin, delay=2 ticks) PENDING …` · `[BUKKIT] scheduler: sync runTaskTimer #3 … PENDING …` · `[BUKKIT] stage=ON_ENABLE plugin=SmokePlugin :: 2 sync scheduler task(s) marked PENDING (no server tick loop detected on this host)` |
| onEnable 抛错 | plugin=null / stage=ON_ENABLE / 前缀格式 / 根因保留 / isEnabled=false / onDisable 已调 / timer `isQueued=false` / 监听器登记 0 / `/boom` 已反注册且 dispatch 返回 false | `[BUKKIT] stage=CLEANUP plugin=FailOnEnable :: 1 command(s) unregistered after failed load` · `[BUKKIT] stage=ON_ENABLE plugin=FailOnEnable :: load failed: IllegalStateException: boom-onEnable \| nexus-isolated//smoke.FailOnEnable.onEnable(…)` |
| onLoad 抛错 | stage=ON_LOAD | `[BUKKIT] stage=ON_LOAD plugin=FailOnLoad :: load failed: UnsupportedOperationException: boom-onLoad \| …` |
| 构造器抛错 | stage=CONSTRUCT（Slimefun 形态） | `[BUKKIT] stage=CONSTRUCT plugin=FailCtor :: load failed: InvocationTargetException: null \| … <- RuntimeException: boom-ctor \| nexus-isolated//smoke.FailCtor.<init>(…)` |
| 非插件主类 | stage=MAIN_CLASS + does-not-extend | `… does not extend org.bukkit.plugin.java.JavaPlugin \| hint: smoke/NotAPlugin.class is present and loadable (type mismatch, not a missing class) \| candidate main classes: none (…)` |
| 主类不存在 | CNFE 链 + 候选含具体子类、排除抽象基类 | `… ClassNotFoundException: smoke.DoesNotExist (nexus bay nexus-isolated: …) \| hint: smoke/DoesNotExist.class not present in plugin bay \| candidate main classes (extend JavaPlugin): smoke.ConcreteMain` |
| 大小写错配 | case-mismatch 提示 | `hint: case mismatch - jar contains smoke.ConcreteMain (plugin.yml main is case-sensitive)` |
| 监听器签名缺类（LuckPerms 形态） | stage=ON_ENABLE + 监听器定位日志 | `[BUKKIT] event registration failed: getDeclaredMethods on listener smoke.BadSigListener (plugin FailBadSig) threw NoClassDefFoundError: missing/MissingType …` · `[BUKKIT] stage=ON_ENABLE plugin=FailBadSig :: load failed: NoClassDefFoundError: missing/MissingType \| java.base/java.lang.Class.getDeclaredMethods0 …` |
| 无 plugin.yml | DESCRIPTION + 位置/生态 | `[BUKKIT] stage=DESCRIPTION plugin=? :: plugin.yml not found at jar root; scanner entrypoint=smoke.NotAPlugin; eco=bukkit` |
| 嵌套 plugin.yml | 位置提示 | `… not found at jar root (found at [nested/plugin.yml] - Bukkit requires plugin.yml at the jar root)` |
| 缺 main 键 / main 空值 | DESCRIPTION + 缺键 / 空值（不再 CNFE "{}"） | `… required key missing: name=NoMainKey, main=<absent>` · `… required key is empty: name=EmptyMain, main=<empty:{}> (Bukkit requires non-empty name and main)` |
| 下游解析契约 | 诊断前缀无 `'`、无 ` <- `；异常阶段保留 `load failed:` | python `classify_family` old/new 均 `(OTHER, OTHER)`；Java `NsmeBridgeRegistry.parse` old/new `equal=true` |

## REQUESTS

1. **NexusScheduler（非本代理文件）**：① `isQueued()` 对已完成的一次性任务恒返回 true
   （TASKS 只在 cancel 时移除）——建议执行完成后移除；② `runTaskTimer(period<=0)` 会从
   `scheduleAtFixedRate` 抛 IllegalArgumentException，真实 Bukkit 语义不同，建议归一为 1 tick + WARN。
2. **PluginYaml / MiniYaml（非本代理文件）**：MiniYaml 空标量返回 `"{}"`（本代理已在
   BukkitKernel 侧兜底为 DESCRIPTION 阶段错误），建议源头把空值映射为 null。
3. **org.bukkit.event（非本代理文件）**：事件类静态访问器命名为 `getHandlerListStatic`
   （真实 Bukkit 为 `getHandlerList()`，仅 4 个事件类有）；插件直接调
   `SomeEvent.getHandlerList()` 会 NSME，且与 `handlerListFor` 缓存可能分裂为两张表。
4. **PluginBase（非本代理文件）**：无"不触发 onDisable 的置灰"途径；本代理采用 Paper 语义
   （失败后 disablePlugin→onDisable），如需 Spigot 语义需在 PluginBase 加内部开关。
5. **数据面**：dual_end 结果不含 Bukkit 条目；若要验证"Bukkit 双端"结论，需在双端计划里
   加入 bukkit/paper 槽位（当前 plan 16 槽全 forge）。
