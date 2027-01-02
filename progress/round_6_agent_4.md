# Round 6 · SA-6.4 — EssentialsX `ServerStateProvider` NPE 根修

## STATUS

PARTIAL-DONE（根因定位完成 + 首层根修落地 + 诊断能力根修；剩余两层属他人文件，已出具精确请求）。

- 仅改 `src/nexus/bukkit/BukkitKernel.java`（1548 → 1747 行）。**未新建 `src/com/earth2me/essentials/**`**——
  `find src/com -maxdepth 2` 只有 `com/destroystokyo/paper/**` 与 `com/mojang/**`，Essentials 域**不是我们的桩**：
  `EssentialsX-2.20.1.jar`（`data/component_pool/`，3.07 MB，1088 类）自带全部 provider 类，
  `net/ess3/provider/ServerStateProvider.class` 与 `net/ess3/provider/providers/PaperServerStateProvider.class`、
  `net/ess3/nms/refl/providers/ReflServerStateProvider.class` 都在 jar 内。**没有"Provider 注册表返回 null"这回事**。
- 编译：`BukkitKernel.java` 单文件对 `dist/nexus-loader.jar` 编译 EXIT=0；回归 `BukkitApiSelfTest` PASS (263 assertions)。
- 冒烟：纯 JVM（不启动游戏/服务端）`SA64-SMOKE: ALL PASS (17/17)`，含**真实 EssentialsX jar** 走完整
  `BukkitKernel.loadPlugin` 链。
- 未 git 操作、未启动游戏、未手写 ASM 触碰 net/minecraft 类。

## ROOT-CAUSE

任务书给的 NPE **是次生异常，不是根因**。证据链（`results/dual_end/work/1.21.1/server/run.out:1134-1148`，
这是唯一记录了首发异常的地方——`nexus-loader.log`/`dual_1.21.1.json` 里只有被顶替后的 NPE）：

```
[STDERR]: java.lang.ExceptionInInitializerError
    at nexus-probe-Essentials//com.earth2me.essentials.Essentials.onEnable(Essentials.java:266)
    ...
Caused by: java.lang.IllegalArgumentException: 1.20.4-nexus is not in valid version format. e.g. 1.8.8-R0.1
    at ...VersionUtil$BukkitVersion.fromString(VersionUtil.java:196)
    at ...VersionUtil.getServerBukkitVersion(VersionUtil.java:105)
    at ...VersionUtil.<clinit>(VersionUtil.java:44)
```

### 第 1 层（本代理修复）：`Server#getBukkitVersion()` 违反 Bukkit 契约

`NexusServerImpl.getBukkitVersion()` 返回硬编码字面 `"1.20.4-nexus"`（旧 L678）。真实 Bukkit 契约是
`"<mcVersion>-R<apiRev>[-SNAPSHOT]"`（Paper 实例 `"1.21.1-R0.1-SNAPSHOT"`；EssentialsX 自己的版本常量
`VersionUtil.<clinit>` 也全是这个形态，如 `"1.14-R0.1-SNAPSHOT"`）。EssentialsX 用常量池正则**严解析**：

```
^(\d+)\.(\d+)\.?([0-9]*)?(?:-pre(\d))?(?:-rc(\d+))?(?:-?R?([\d.]+))?(?:-SNAPSHOT)?
```

`"-nexus"` 不匹配任何可选组 → `IllegalArgumentException` → `VersionUtil.<clinit>` 抛 `ExceptionInInitializerError`
→ `Essentials.onEnable:266` 进入 `handleCrash(ex)`。

### 为什么诊断里只剩 NPE（掩盖机制）

`Essentials.handleCrash`（字节码 offset 0-90）顺序是：`LOGGER.log(SEVERE, ex)` + `ex.printStackTrace()` →
`registerEvents(Essentials$1)` → `setEnabled(false)`。而 `serverStateProvider` 字段在 `onEnable` 的
**Essentials.java:391-396**（字节码 offset 1064-1129）才赋值，行 266 就已经失败 → 字段仍为 null →
`setEnabled(false)` 触发 `onDisable:561` 的 `getServerStateProvider().isStopping()` → **NPE 从 handleCrash 内抛出，
顶替了首发 `ExceptionInInitializerError`**。`BukkitKernel` 捕获到的就是这个 NPE。

结论：**不是 provider 注册时机问题，也不是 BukkitKernel 生命周期没触发**——`onEnable` 确实被调用了，
是插件自己在 onEnable 早期因版本串不合法崩掉，随后 onDisable 的 NPE 把主因吃掉。

### 第 2 层（他人文件/待重建 dist，已定位）：`org.bukkit.craftbukkit.CraftServer` 不在当前 dist

修掉第 1 层后，`VersionUtil.<clinit>:82` 继续走到 `ReflUtil.getNmsVersionObject()`：
`getNMSVersion()` 取 `Bukkit.getServer().getClass().getName()` 按 `.` 切分取第 4 段——我们的实现类是
`nexus.bukkit.BukkitKernel$NexusServerImpl`（3 段）→ 得空串 → `NMSVersion.fromString("")` IAE；
其 fallback 是 `Class.forName("org.bukkit.craftbukkit.CraftServer")`，成功则用 v99_99_99（"无 NMS 版本"哨兵）。
该类**源码已在树**（`src/org/bukkit/craftbukkit/CraftServer.java`，实现 `org.bukkit.Server`），但
**当前 `dist/nexus-loader.jar` 里没有它**（`jar tf | rg craftbukkit/CraftServer` = 0 命中；dist 共 2517 类 vs
src 7829 个 .java，属并行落码未重建的陈旧 dist）。

### 第 3 层（他人文件，已定位）：`org.bukkit.ChatColor` 缺 `MAGIC`

第 1/2 层解除后（冒烟以补充 classpath 模拟重建后的 dist），EssentialsX 继续推进到下一条缺口：
`java.lang.NoSuchFieldError: Class org.bukkit.ChatColor does not have member field 'org.bukkit.ChatColor MAGIC'`。
`src/org/bukkit/ChatColor.java`（enum）有 `OBFUSCATED('k', true)` 但**没有 `MAGIC`**（真实 Bukkit 的常量名是
`MAGIC('k', 0x10, true)`）。`javap -cp dist org.bukkit.ChatColor` 确认 dist 里同样只有 `OBFUSCATED`。

### 修复前后对照（同一真实 jar、同一解析器）

| 场景 | `Bukkit.getBukkitVersion()` | EssentialsX `VersionUtil` 结果 |
|---|---|---|
| 旧 dist（未含本轮修复） | `1.20.4-nexus` | `ExceptionInInitializerError <- IllegalArgumentException: 1.20.4-nexus is not in valid version format` |
| 本轮修复（`/tmp/sa64_classes` 前置） | `1.20.4-R0.1-SNAPSHOT` | 初始化成功，`getServerBukkitVersion()=1.20.4-R0.1` |

## CHANGES（全部在 `src/nexus/bukkit/BukkitKernel.java`）

1. **`NexusServerImpl.getBukkitVersion()` 根修（L866-878）+ 新 `static String bukkitVersionSurface()`（L796-819）**
   - 返回真实契约形态 `<宿主发布版>-R0.1-SNAPSHOT`；发布版与 `getVersion()` 同源（快照经既有
     `snapshotToRelease` 映射，24w06a → 1.20.5），只取前导数字/点（宿主带 `-pre1`/`rc1` 后缀时按发布版截断）；
     引擎不可得（纯 JVM）回落 `1.20.4-R0.1-SNAPSHOT`（仍是合法形态）。
   - 版本串随宿主走：1.21.1 宿主 → `1.21.1-R0.1-SNAPSHOT`。旧值对所有 Bukkit 版本解析器都是非法输入，
     等于每个 EssentialsX 版本都会重现该 NPE。
2. **诊断根修：识别"主因被插件 crash handler 吞掉"（L295-339 `maskedPrimaryNote` / `thrownInsideOnDisable`）**
   - ON_ENABLE/ON_LOAD 失败且异常链任一帧方法名为 `onDisable` 时，在诊断尾追加
     `note: reported exception was thrown inside onDisable while the plugin crash handler was already processing
     an earlier failure - that earlier exception is the primary cause and is not in this chain`。
   - 这是把"看起来像 provider 注册问题"的 NPE 明确标记为次生异常，避免下一轮再被误派单。
3. **诊断根修：被吞主因日志回捞（L341-426 `SwallowedCauseCapture` + L137/L196/L242/L249 接线）**
   - `plugin.init(desc)` 后往 `plugin.getLogger()` 挂一个 `java.util.logging.Handler`，旁路记录最近 4 条
     WARNING+ 记录（含 `LogRecord.getThrown()`），`finally` 恒 `removeHandler`，不改变任何日志输出。
   - catch 里**先取快照再 cleanup**（否则 onDisable 的日志会挤掉真正的主因行），拼进
     `(plugin log tail: ...)`。
   - **关键收益**：本轮冒烟里它直接把原本只能翻服务端 stderr 才能看到的第 3 层根因
     （`ChatColor.MAGIC` NSFE）带回了 `[BUKKIT]` 诊断行。
   - **净化（`sanitize`，L414-426）**：回捞行替换 `'`→`` ` ``、`Class `→`class `、换行→空格、截断 240 字符。
     原因：`NsmeBridgeRegistry.parse` 会扫整条诊断（形态 A 取首对单引号、形态 B 取 `Class ... does not have
     member field '`），不净化就会把 Bukkit API 桩缺口误登记成 NSME 桥接符号、污染 `nsmeFamilyCounts`
     与轮次指标（`NexusKernel.annotateNsmeSubfamily` 对含 `NoSuchFieldError` 的诊断会调用 parse）。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "dist/nexus-loader.jar:lib/*" -d /tmp/sa64_classes src/nexus/bukkit/BukkitKernel.java
KERNEL_COMPILE_EXIT=0
```

- 用 `-cp dist/nexus-loader.jar`（而非 `-sourcepath src`）编译：`src/nexus/bukkit/HostCommandBridge.java:469`
  有**他人并行落码在途的编译错**（`@Override sendMessage(Component)`，注释自述"接口面补齐后即自动成为覆写"），
  全树 `-sourcepath src` 会在该文件中止。该错误与本代理无关、本代理未触碰该文件。
- 回归：`nexus.bukkit.BukkitApiSelfTest` → `BUKKIT-API SELFTEST: PASS (263 assertions)`（与 SA-3.6 基线一致）。

## SMOKE（纯 JVM，不启动游戏/服务端）

夹具与证据：`results/sa64_smoke/`（`harness/Smoke.java`、`harness/Baseline.java`、`harness/Probe.java`、
`src/smoke/MaskingPlugin.java`、`smoke.out`）。运行：

```
java -Dnexus.home=<smoke>/home -cp "/tmp/sa64_classes:/tmp/sa64_extra:harness:dist/nexus-loader.jar:lib/*" Smoke
== SMOKE SUMMARY: PASS=17 FAIL=0 ==
SA64-SMOKE: ALL PASS        RUN_EXIT=0
```

`/tmp/sa64_extra` = 单独编译的 `src/org/bukkit/craftbukkit/CraftServer.java`（`javac -sourcepath src`，EXIT=0），
用于**模拟"下一次 dist 重建后"**的状态（该桩已在 src，只是当前 dist 没有）。

| 断言 | 结果 |
|---|---|
| A1-A3 `getBukkitVersion()` 匹配 EssentialsX 常量池正则 / 形态 `<mc>-R0.1-SNAPSHOT` / 无 `-nexus` | PASS |
| A4 `getVersion()` 仍保留 `(MC: x)`（WorldEdit/PaperLib 契约不回退） | PASS |
| B1-B2 真实 `VersionUtil` 初始化 + 解析成功，major/minor 与上报发布版一致 | PASS |
| B3 反证：旧字面 `1.20.4-nexus` 被同一解析器以 IllegalArgumentException 拒绝 | PASS |
| C1-C3 真实 EssentialsX 走完整 `loadPlugin` 链：次生 NPE 被显式标记 + 被吞主因回捞 + 首层根因（版本串）消失 | PASS |
| C4（信息项）EssentialsX `onDisable` 仍会 NPE —— 因为第 2/3 层缺口未落地；主因现在已写在诊断里 | INFO |
| D1-D2 夹具（复刻 `handleCrash` 形态）：note 注入 + 主因 `primary-cause-marker` 从插件日志回捞 | PASS |
| D3-D4 阶段仍为 ON_ENABLE；插件名来自自身 jar（不被 parent-first `plugin.yml` 劫持） | PASS |
| D5-D7 回捞行净化：无 `'`、无大写 `Class `、`NsmeBridgeRegistry.parse(诊断) == null` | PASS |

补充实证（C 段实际回捞到的行，可直接作为下一轮派单输入）：

```
plugin log tail: You are running a server that does not properly support Bukkit plugins. ... ;
java.lang.NoSuchFieldError: class org.bukkit.ChatColor does not have member field `org.bukkit.ChatColor MAGIC`
```

冒烟踩坑记录（避免后续代理重复）：首轮把 EssentialsX jar 放进 JVM `-cp`，导致夹具插件的
`getResourceAsStream("plugin.yml")` 被 parent-first 解析到 Essentials（诊断里出现 `plugin=Essentials`）。
真实 jar 必须只经舱/独立 loader 加载（`NexusClassLoader(jar)` / `URLClassLoader(parent=system)`）。

## REQUESTS

1. **R6-4-1（主代理，阻断复测）重建 dist 后再复测 EssentialsX**：`org.bukkit.craftbukkit.CraftServer`
   已在 `src/`（`org.bukkit.Server` 实现，含 `getServer()` → `DedicatedServer`），但不在当前
   `dist/nexus-loader.jar`。它是 EssentialsX `ReflUtil.getNmsVersionObject()` 的 fallback 探针
   （`Class.forName("org.bukkit.craftbukkit.CraftServer")`），缺了就会在 `VersionUtil.<clinit>:82`
   以 `IllegalArgumentException:  is not in valid version format. e.g. v1_10_R1`（注意版本串为空）重演同一个
   掩盖型 NPE。`src` 7829 个 .java vs dist 2517 类，建议先解决 `HostCommandBridge.java:469` 的在途编译错再全量构建。
2. **R6-4-2（`src/org/bukkit/ChatColor.java` 属主）补 `MAGIC` 常量**：真实 Bukkit 为
   `MAGIC('k', 0x10, true)`（与现有 `OBFUSCATED('k', true)` 同义），当前 enum 只有 `OBFUSCATED` →
   EssentialsX `onEnable` 在 `ChatColor.MAGIC` 处 `NoSuchFieldError`。这是第 3 层、也是本代理冒烟里
   EssentialsX 当前实际卡点（证据见上）。加常量后建议重跑 `results/sa64_smoke` 的 C 段确认推进到下一层。
3. **R6-4-3（可选，`NexusServerImpl` 契约面）**：`getVersion()` 现为 `"NexusLoader (MC: <release>)"`，
   而 EssentialsX `VersionUtil.getServerSupportStatus()` 会因此判为"unknown server"并打
   "You are running a server that does not properly support Bukkit plugins"（仅告警，不致失败）。
   若后续要让 fork 探测类插件（EssentialsX/Jetlinks 等）安静，可考虑按真实 Paper 形态补 `git-...` 前缀；
   本代理未改（超出 NPE 根修范围，且 WorldEdit/PaperLib 依赖现有 `(MC: x)` 形态）。
4. **R6-4-4（流程）**：`[BUKKIT]` 诊断现在自带 `plugin log tail`，后续排查 EssentialsX 类"onDisable NPE"
   请先看该尾段，不要直接按 NPE 字面派单——本次根因（版本串）与 NPE 字面（provider）毫无关系。
