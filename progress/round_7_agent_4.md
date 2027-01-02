# Round 7 · SA-7.4 — EssentialsX 剩余两层缺口收尾（CraftServer / ChatColor）

## STATUS

DONE（两层缺口核实/修复落地 + 同文件后续缺口 `ChatColor.getByChar` 一并收口；EssentialsX
`onEnable` 推进到下一缺口 `Material.isTransparent`，属他人文件，已出具精确请求）。

- 仅改 `src/org/bukkit/ChatColor.java`（76 → 112 行）。**`src/org/bukkit/craftbukkit/CraftServer.java`
  一字未动**——核实结论：它不是"缺失"，而是被 split-kernel 有意下沉到 `dist/lib/nexus-api.jar`
  （见 ROOT-CAUSE 第 2 层），无需修改。
- 编译：任务指定命令 `EXIT=0`。回归 `BukkitApiSelfTest` → `PASS (263 assertions)`（与 SA-3.6/SA-6.4 基线一致）。
- 冒烟：纯 JVM（不启动游戏/服务端）`SA74-SMOKE: ALL PASS (27/27)`，真实 `EssentialsX-2.20.1.jar`
  走完整 `BukkitKernel.loadPlugin` 链，舱按生产同构构造（modJar + `dist/lib/nexus-api.jar` extras）。
- 未 git 操作、未启动游戏、未手写 ASM 触碰 net/minecraft 类、未触碰他人文件。

## ROOT-CAUSE / 核实结论

### 第 2 层：`org.bukkit.craftbukkit.CraftServer` —— 不缺失，位置在 api jar（SA-6.4 REQUEST #1 的前提需修正）

SA-6.4 用 `jar tf dist/nexus-loader.jar | rg CraftServer` 得 0 命中就判"不在 dist"——**查错了 jar**。实测：

| 产物 | `org/bukkit/craftbukkit/CraftServer.class` |
|---|---|
| `dist/nexus-loader.jar`（agent/kernel jar） | **无**（有意） |
| `dist/lib/nexus-api.jar`（split-kernel api 侧） | **有**（`javap` 复核：`implements org.bukkit.Server`，`getServer()` → `DedicatedServer`） |
| `dist/nexus-loader-fat.jar` / `-universal.jar` | 有（fat 打包合并了 api 面） |

原因：`scripts/split-kernel-api.py` 规则 1——`org/bukkit/` 属可动域，常量池含 `net/minecraft` 引用的类
（`CraftServer.getServer()` 返回 `net.minecraft.server.dedicated.DedicatedServer`）下沉 `build/api-classes`
→ 打包为 `dist/lib/nexus-api.jar`。这是 v5 VerifyError 根治架构的设计，不是打包事故。

**运行期可达性（生产路径，纯 JVM 复刻验证）**：`NexusKernel.buildLoader` 把 `nexus-api.jar` 挂进每个舱的
extras（`NexusKernel.java:1187-1190`），随后 `BukkitKernel.loadPlugin(a, loader)`（`NexusKernel.java:428`）。
EssentialsX `ReflUtil.getNmsVersionObject()` 在 `getNMSVersion()` 得空串 → `NMSVersion.fromString("")` IAE 后
`Class.forName("org.bukkit.craftbukkit.CraftServer")`，该调用经 EssentialsX 自身类所在的舱加载器解析：
`org.bukkit.*` 是 parent-first 前缀 → 先问内核链（`nexus-loader.jar` + `KERNEL_LIBS`，无此类 → CNFE）→
`NexusClassLoader.loadClass` **第二定义路径**从舱 URL（`nexus-api.jar`）读字节经管线定义。
冒烟 B4-B8 以"系统 classpath 不含 CraftServer"为前置条件复刻了这条路径：解析成功、
`getClassLoader() == 舱`、`ReflUtil.getNmsVersionObject()` 返回 `v99_99_R99` 哨兵（fallback 生效，无 IAE）。

结论：**只要 dist 是用同一 `build.sh` 产出的，第 2 层在运行期本就是满足的**；SA-6.4 冒烟当时用
`new NexusClassLoader(jar)`（无 extras）才需要 `/tmp/sa64_extra` 补偿。后续排查请查 `dist/lib/nexus-api.jar`，
不要只查 `dist/nexus-loader.jar`。

### 第 3 层：`org.bukkit.ChatColor` 缺 `MAGIC`（本代理修复）

`src/org/bukkit/ChatColor.java` 原只有 `OBFUSCATED('k', true)`，真实 Bukkit 常量名是 `MAGIC`。补
`MAGIC('k', true)` 并保留 `OBFUSCATED` 为同值别名。实现约束：Java 枚举体内**不允许**再声明一个本枚举类型的
静态字段（JLS 8.9.3，`public static final ChatColor MAGIC = OBFUSCATED;` 编译不过），所以别名只能以独立枚举
常量形态并存——`values()` 由 22 变 23。核查过树内无 `ChatColor.values()` 长度依赖；EssentialsX `FormatUtil`
遍历 `values()` 建"名字→替换串"表，多一个 `obfuscated` 键是良性别名。

### 续：同文件下一缺口 `ChatColor.getByChar(String)`（本代理顺手收口）

MAGIC 修掉后首轮冒烟（`smoke.run1_magic_only.out`）立刻暴露下一条：`Settings._getOperatorColor(Settings.java:519)`
→ `NoSuchMethodError: org.bukkit.ChatColor.getByChar(String)`。对 EssentialsX 全 jar 常量池扫描
`org/bukkit/ChatColor` 成员引用面：字段 21 个（全部已有）+ 方法 `getByChar(String)` / `getChar` / `name` /
`stripColor` / `toString` / `valueOf` / `values`——**仅 `getByChar` 缺失**，且在我拥有的文件内，一并补齐：

- `getByChar(char)`：`BY_CHAR.get(code)`，未知码返回 `null`（真实 Bukkit 契约；EssentialsX 调用点就是 `ifnull` 分支）。
- `getByChar(String)`：取首字符；空串 `IllegalArgumentException`（Preconditions 语义）；未知返回 `null`。
- `BY_CHAR` 以 `values()` + `putIfAbsent` 建立：`MAGIC` 声明序在 `OBFUSCATED` 之前 → `getByChar('k').name()`
  是 `"MAGIC"`（与真实服务器一致，而非本树别名）。

## CHANGES（全部在 `src/org/bukkit/ChatColor.java`）

1. 枚举常量 `MAGIC('k', true)` 置于 `OBFUSCATED('k', true)` 之前（真实 Bukkit 形态 `MAGIC('k', 0x10, true)`
   的 intCode 在本树两参构造下无外部可见差异）；附注释说明为何别名只能是独立常量。
2. 新增 `private static final Map<Character, ChatColor> BY_CHAR` + `static {}` 初始化（`putIfAbsent`，MAGIC 优先）。
3. 新增 `public static ChatColor getByChar(char)` 与 `public static ChatColor getByChar(String)`。

`src/org/bukkit/craftbukkit/CraftServer.java`：**无改动**（核实见上）。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "lib/*" -sourcepath src -d /tmp/sa7_4_classes \
    src/org/bukkit/ChatColor.java src/org/bukkit/craftbukkit/CraftServer.java
COMPILE_EXIT=0        # -sourcepath 传递编译 1501 类（含 CraftServer 依赖面）
```

`javap -cp /tmp/sa7_4_classes org.bukkit.ChatColor` 复核：`public static final org.bukkit.ChatColor MAGIC;`
（与 `OBFUSCATED` 同描述符）、`getByChar(char)` / `getByChar(String)` 均在位。

> 观察（非本代理范围、未触碰）：全树 `-sourcepath src` 编译当前在 `src/net/minecraft/core/Registry.java:77-78`
> 中止（`getId(T)` 与 `IdMap.getId(Object)` 同擦除的 name clash；该文件 10:24 刚被他人并行修改，属在途落码）。
> SA-6.4 提到的 `HostCommandBridge.java:469` 已不再报错。主代理重建 dist 前需等该在途改动收敛。

## SMOKE（纯 JVM，不启动游戏/服务端）

夹具与证据：`results/sa74_smoke/`（`harness/Smoke.java`、`smoke.out`、`smoke.run1_magic_only.out`、
`selftest.out`）。运行：

```
# /tmp/sa7_4_cp 只含新编译的 org/bukkit/ChatColor.class（前置遮蔽 dist 旧版，模拟重建后的 dist）
java -Dnexus.home=results/sa74_smoke/home \
  -cp "/tmp/sa7_4_cp:results/sa74_smoke/harness:dist/nexus-loader.jar:lib/*" Smoke
== SMOKE SUMMARY: PASS=27 FAIL=0 ==
SA74-SMOKE: ALL PASS        RUN_EXIT=0
```

舱构造与生产同构：`new NexusClassLoader(essentialsJar, dist/lib/nexus-api.jar)`（= `buildLoader` 的 extras 序），
EssentialsX 与 CraftServer 都**不在**系统 classpath（B4 断言前置条件）。

| 断言 | 结果 |
|---|---|
| A1-A3 `ChatColor.MAGIC` 公有字段、类型 `Lorg/bukkit/ChatColor;`、真实枚举常量 `public static final` | PASS |
| A4-A5 `MAGIC('k', true)`：char/format/`§k`；`OBFUSCATED` 别名同值保留 | PASS |
| A6-A9 `values()` 23 常量、`valueOf("MAGIC")`、`stripColor` 去 `§k`、`translateAlternateColorCodes` | PASS |
| A10-A13 `getByChar('k')==MAGIC`、`getByChar(String)` 取首字符、未知码 `null`、空串 IAE | PASS |
| B1-B2 CraftServer **在** `nexus-api.jar`、**不在** `nexus-loader.jar`（split-kernel 设计） | PASS |
| B3-B4 源码在树；系统 classpath 不含 CraftServer（保证 B5-B6 验证的是舱内路径） | PASS |
| B5-B6 `Class.forName("org.bukkit.craftbukkit.CraftServer")` 在生产同构舱内解析成功，且由舱自身定义 | PASS |
| B7 `ReflUtil.getNmsVersionObject()` → `v99_99_R99`（fallback 探针满足，无 IAE） | PASS |
| B8 舱 `getResource(CraftServer.class)` 非 null（api jar 已挂 extras） | PASS |
| C1 / C1b EssentialsX 链诊断中 `ChatColor.MAGIC` NSFE 与 `ChatColor.getByChar` NSME 均消失 | PASS |
| C2 / C3 版本串 IAE 与 CraftServer/空版本 IAE 均未重演（第 1/2 层成立） | PASS |
| C4-C6 阶段 `ON_ENABLE`、插件名来自自身 jar、下一缺口被抽出 | PASS |

EssentialsX 推进实证（同一真实 jar）：

| 轮次 | `onEnable` 失败点 | 主因 |
|---|---|---|
| SA-6.4 前 | `Essentials.onEnable:266` → `VersionUtil.<clinit>` | `IllegalArgumentException: 1.20.4-nexus is not in valid version format` |
| SA-6.4 冒烟（补 CraftServer cp） | `Essentials.onEnable` 早期 | `NoSuchFieldError: ChatColor.MAGIC` |
| 本轮 run1（仅补 MAGIC） | `Settings.reloadConfig:732` → `Settings._getOperatorColor:519` | `NoSuchMethodError: ChatColor.getByChar(String)` |
| **本轮终态**（MAGIC + getByChar） | `Settings.reloadConfig:772` → `Settings._isWaterSafe:1852` → `LocationUtil.<clinit>:46` | **`NoSuchMethodError: boolean org.bukkit.Material.isTransparent()`** |

终态诊断里 EssentialsX 已走过配置模板创建（`Creating config from template: plugins/Essentials/config.yml`）、
注册 151 条命令（失败后 `[BUKKIT] stage=CLEANUP ... 151 command(s) unregistered`），说明前三层缺口
（版本串 / CraftServer 探针 / ChatColor）均已不再是阻断点。`onDisable` 的 `ServerStateProvider.isStopping()`
NPE 仍会出现——它是 `handleCrash → setEnabled(false) → onDisable:561` 的次生异常（SA-6.4 已解释），主因在
`plugin log tail` 末尾。

## REQUESTS

1. **R7-4-1（`src/org/bukkit/Material.java` 属主，EssentialsX 当前实际卡点）补 `Material.isTransparent()`**：
   `LocationUtil.<clinit>(LocationUtil.java:46)` 引用 `boolean org.bukkit.Material.isTransparent()`，当前
   `Material.java`（2337-2395 行方法区）无此方法。对 EssentialsX 全 jar 常量池扫描的 `Material` 引用面共 17 个方法，
   当前缺 3 个：`isTransparent()Z`（LocationUtil，**当前卡点**）、`getData()Ljava/lang/Class;`（Worth）、
   `getId()I`（Commanditemdb/Commandrepair/LegacyItemDb/MaterialUtil，deprecated 但被硬引用）。建议一次补齐，
   语义可沿用该文件既有的 `BehaviorProbe.record + 默认值` 风格（`isTransparent` 默认 `false`、`getData` 默认
   `null`、`getId` 默认 `0`）。
2. **R7-4-2（主代理，流程）修正 SA-6.4 REQUEST #1 的前提**：`org.bukkit.craftbukkit.CraftServer` 并未缺失，
   在 `dist/lib/nexus-api.jar`，运行期经舱 extras 可达（本轮 B5-B7 实证）。排查 Bukkit 面类是否在产物中时，
   请同时查 `dist/nexus-loader.jar` 与 `dist/lib/nexus-api.jar`（或直接 `build_fatjar` 产物）。
3. **R7-4-3（主代理，重建 dist）**：本轮 `ChatColor` 修复需随下次 `scripts/build.sh` 重建进入
   `dist/nexus-loader.jar`（`ChatColor` 无 MC 引用，留在 agent jar 侧，不会被 split-kernel 下沉）。重建前请确认
   `src/net/minecraft/core/Registry.java:77-78` 的在途 name-clash 编译错已由其属主收敛（见 COMPILE 观察）。
4. **R7-4-4（后续排查口径）**：`[BUKKIT]` 诊断末尾的 `ServerStateProvider.isStopping()` NPE 恒为次生异常，
   EssentialsX 的真实主因请看 `(plugin log tail: ...)` 的最后一条 `*Error`/`*Exception`——本轮即据此两跳定位到
   `getByChar` 与 `isTransparent`。
