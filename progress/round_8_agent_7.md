# Round 8 · SA-8.7 · HostCommandBridge 子命令参数注册（SA-7.8 REQUEST #1 落地）

- 代理：SA-8.7（Round 8）
- 拥有文件：`src/nexus/bukkit/HostCommandBridge.java`（788→867 行：`registerLiteral` 树构造 + 新私有 `attachGreedyArgs` + 类 Javadoc 段；其余方法未动）、本进度文件
- 约束遵守：**零 git 操作、未改 net/minecraft 类（无 ASM）、未启动游戏**；冒烟在无宿主 JVM 内用真实 `BukkitKernel.boot()` + 真实 brigadier（`lib/brigadier.jar`）完成
- 入档时点：2027-01-02

## STATUS

**DONE** — `registerLiteral` 现在在每个插件命令 literal 的 bare `executes` 之外，再挂 `then(argument("args", StringArgumentType.greedyString()).executes(同一 CommandHandler 代理))`。`<cmd> <任意尾随输入>` 由 Brigadier 解析到 `args` 子节点 → 同一 executor → `CommandContext.getInput()` 取整行 → `BukkitKernel.dispatch` 按空格拆分 → `PluginCommand.execute(sender, label, String[] args)`。bare 形态（`chunky` / `luckperms` / `co`）行为不变（args=[]）。冒烟 **16/16 PASS**：`chunky version` → onCommand 收到 `args=["version"]`；旧 bare 树负对照复现 SA-7.8 F2（`Incorrect argument for command`，executor 不被调用）。

### 参数注册效果（Brigadier 树）

```
改前：LiteralCommandNode:chunky                                              （bare 空参唯一形态）
改后：LiteralCommandNode:chunky -> ArgumentCommandNode:args type=string()/GREEDY_PHRASE   （bare + <任意尾随输入>）
```

日志锚点（每次注册）：`HostCommandBridge: '/chunky' registered into host Brigadier dispatcher (plugin command) args-node=greedyString`；挂接失败降级为 bare 并记 `args-node=ABSENT` + error 栈（**不阻断 bare 注册**）。

| 输入 | 改前 | 改后 onCommand 收到 |
|---|---|---|
| `chunky` | 到达 executor，args=[] | **不变**：args=[] |
| `chunky version` | SYNTAX（executor 不被调用） | **args=["version"]** |
| `chunky  radius   10`（多空格） | SYNTAX | args=["radius","10"]（dispatch `" +"` 拆分） |
| `chunkyx version`（未注册） | Unknown command | **不变**：Unknown command，onCommand 不被调用 |
| `/chunky version`（带斜杠直喂 Brigadier） | Unknown command | 同左——斜杠由宿主 `performPrefixedCommand` 剥除，桥不处理（真实控制台/RCON 链路无斜杠进入 dispatcher） |

## CHANGES（`src/nexus/bukkit/HostCommandBridge.java`）

1. 类 Javadoc 新增 `<h2>SA-8.7（Round 8）</h2>` 段（根因 + 树形 + 日志锚点）。
2. `registerLiteral(label, pluginCommand)`：在 `executes.invoke(builder, command)` 之后、`dispatcher.register(builder)` 之前调用 `attachGreedyArgs(builder, command)`；独立 try/catch，失败只 `NexusLogger.error(... args attach failed ...)` 并继续 bare 注册；注册成功日志追加 ` args-node=greedyString|ABSENT`。
3. 新私有方法 `attachGreedyArgs(Object literalBuilder, Object command)`：
   - `Class.forName("com.mojang.brigadier.builder.RequiredArgumentBuilder", true, hostLoader)` / `StringArgumentType.greedyString()`（经 **hostLoader** 解析，与现有 `LiteralArgumentBuilder` 同一原则——免疫跨类加载器 brigadier 副本身份分裂）；
   - 按方法名 + 参数数找静态 `argument(String, ArgumentType)` → `argument("args", greedyString())`；
   - 参数节点 `executes(Command)` **复用 literal 节点的同一代理**（"空执行器"：不解析参数，仅让带参形态可达 executor，整行透传）；
   - literal 上 `then` 有 `then(ArgumentBuilder)` / `then(CommandNode)` 两个单参重载，用 `paramTypes[0].isInstance(argsBuilder)` 选前者（CommandNode 对 RequiredArgumentBuilder 实例为 false）；
   - 任一步未命中抛 `IllegalStateException`（由调用方降级）。
4. `CommandHandler` / `BukkitKernel.dispatch` 未改：`getInput()` 整行 + `" +"` 拆分即真实 Bukkit `PluginCommand` 的 args 透传语义。

未动：`registerNexusMenu`（`/nexus`，非插件命令，见 REQUESTS #2）、别名注册（REQUESTS #3）。

## COMPILE

JDK：`/home/z/my-project/tools/jdk21`。

| 检查 | 结果 |
|---|---|
| 任务指定命令 `javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa8_7_classes src/nexus/bukkit/HostCommandBridge.java`（改后首次，~10:59） | **rc=0**（仅 2 条既有 `ForgeKernel` `sun.misc.Unsafe` warning + deprecation/unchecked Note） |
| 同命令 11:02 / 11:05 复跑 | **rc=1，errors 全部不在本文件**（SA-8.15 并行编辑进行中，错误集随其改动变化）：11:02 → `types CommandSender and Audience are incompatible` @ `org/bukkit/entity/Player.java:47`、`org/bukkit/projectiles/ProjectileSource.java:12`、`org/craftbukkit/entity/CraftPlayer.java:14`；11:05 → `method does not override or implement a method from a supertype` @ `nexus/bukkit/BukkitKernel.java:1304`。根因均为 **SA-8.15 于 10:58:45 起改 `src/org/bukkit/command/CommandSender.java`**（`default sendMessage(ComponentLike)` 与 `Audience` 默认方法冲突，及其后续调整）。`HostCommandBridge.java` 自身每次 0 error。见 REQUESTS #1 |
| 隔离编译（本文件 vs 基线字节码，排除并行中编辑）：`javac -encoding UTF-8 -nowarn -proc:none -cp "dist/nexus-loader.jar:lib/*" -d /tmp/sa8_7_classes src/nexus/bukkit/HostCommandBridge.java`（基线 jar 构建于 10:49，早于 SA-8.15 编辑） | **rc=0**，产出 `HostCommandBridge.class` + `HostCommandBridge$CommandHandler.class` 等 5 个类 |
| `bash scripts/static_selfcheck.sh` | **STATIC-SELFCHECK: PASS (3/3)**（SELFCHECK 22/22） |
| `python3 scripts/gate_literals.py --check` | **OK**（49 literals, anchors=11） |
| 注册日志字面量消费方 | `rg "registered into host Brigadier dispatcher"` 仅命中源文件自身（scripts/ 无消费者）；追加 ` args-node=` 后缀不破坏任何契约 |

## SMOKE（无游戏）

源：`/home/z/my-project/.sa87_scratch/src/nexus/bukkit/HostCommandBridgeArgsSmoke.java`（包 `nexus.bukkit`，以便访问包私有 `SimplePluginManager.registerCommand`）；输出：`/home/z/my-project/.sa87_scratch/smoke.out`。

链路（全部真实组件）：`BukkitKernel.boot()` → 真实 `SimplePluginManager` 注册 `PluginCommand.create("chunky", ChunkyLikePlugin)`（JavaPlugin 子类，onCommand 记录 label/args）→ 反射取真实 `HostCommandBridge` 实例 → 反射调用 **private `registerLiteral("chunky", true)`**（现行实现）→ 真实 brigadier `CommandDispatcher.execute(input, source)` → 真实 `CommandHandler` → 真实 `dispatch` → 真实 `PluginCommand.execute` → onCommand。

两种宿主类加载形态 × (新树 + 旧 bare 树负对照)：
- **A shared-copy**：`hostLoader` = 应用加载器（brigadier 与内核同一副本，parent-first 宿主）；
- **B child-first-copy**：`hostLoader` = 仅对 `com.mojang.brigadier.*` child-first 的 `URLClassLoader`（宿主持有**独立** brigadier 副本；`Command.class` 身份与内核副本不同 = true）——验证 `registerLiteral`/`attachGreedyArgs` 全反射链在跨加载器身份下成立；
- 负对照：复刻旧树（`literal + executes(真实 CommandHandler) + register`，无参数节点）。

```
run: java -cp ".sa87_scratch/classes:/tmp/sa8_7_classes:dist/nexus-loader.jar:lib/*" nexus.bukkit.HostCommandBridgeArgsSmoke  → rc=0
[INFO] HostCommandBridge: '/chunky' registered into host Brigadier dispatcher (plugin command) args-node=greedyString
INFO A-shared-copy tree: [LiteralCommandNode:chunky -> ArgumentCommandNode:args type=string()/GREEDY_PHRASE]
PASS A-shared-copy tree has greedy args child under 'chunky'
PASS A-shared-copy bare 'chunky' -> onCommand args=[] :: rc=1 calls=1 args=[]
[INFO] HostCommandBridge: console dispatched 'chunky version'
[chunky-echo] label=chunky args=[version]
[INFO] BukkitKernel dispatch: 'chunky' -> Chunky.onCommand = true
PASS A-shared-copy 'chunky version' -> onCommand args=[version] :: rc=1 calls=1 label=chunky args=[version]
PASS A-shared-copy 'chunky  radius   10' -> onCommand args=[radius, 10] :: rc=1 calls=1 args=[radius, 10]
PASS A-shared-copy '/chunky version' (Brigadier 斜杠形态) -> ... SYNTAX(pre-slash) :: rc=-1 calls=0
PASS A-shared-copy 'chunkyx version' (unregistered literal) -> SYNTAX, onCommand not called :: rc=-1 calls=0
INFO A-shared-copy OLD bare tree: [LiteralCommandNode:chunky]
PASS A1 OLD bare tree 'chunky' -> onCommand args=[] (旧行为) :: rc=1 calls=1
INFO brigadier rejected 'chunky version' -> CommandSyntaxException: Incorrect argument for command at position 7: chunky <--[HERE]
PASS A1 OLD bare tree 'chunky version' -> SYNTAX, onCommand NOT called (SA-7.8 F2 复现) :: rc=-1 calls=0
INFO B host brigadier Command loader = ...$1@233c0b17 (distinct from kernel copy: true)
[INFO] HostCommandBridge: '/chunky' registered into host Brigadier dispatcher (plugin command) args-node=greedyString
INFO B-child-first-copy tree: [LiteralCommandNode:chunky -> ArgumentCommandNode:args type=string()/GREEDY_PHRASE]
PASS B-child-first-copy tree has greedy args child under 'chunky'
PASS B-child-first-copy bare 'chunky' -> onCommand args=[] :: rc=1 calls=1 args=[]
[INFO] HostCommandBridge: console dispatched 'chunky version'
[chunky-echo] label=chunky args=[version]
PASS B-child-first-copy 'chunky version' -> onCommand args=[version] :: rc=1 calls=1 label=chunky args=[version]
PASS B-child-first-copy 'chunky  radius   10' -> onCommand args=[radius, 10] :: rc=1 calls=1 args=[radius, 10]
PASS B-child-first-copy '/chunky version' ... SYNTAX(pre-slash) :: rc=-1 calls=0
PASS B-child-first-copy 'chunkyx version' (unregistered literal) -> SYNTAX, onCommand not called :: rc=-1 calls=0
INFO B-child-first-copy OLD bare tree: [LiteralCommandNode:chunky]
PASS B1 OLD bare tree 'chunky' -> onCommand args=[] (旧行为) :: rc=1 calls=1
INFO brigadier rejected 'chunky version' -> CommandSyntaxException: Incorrect argument for command at position 7: chunky <--[HERE]
PASS B1 OLD bare tree 'chunky version' -> SYNTAX, onCommand NOT called (SA-7.8 F2 复现) :: rc=-1 calls=0
SMOKE RESULT: ALL PASS            （16/16；smoke.out 全文 59 行，无 SEVERE / 非预期异常）
```

复现：
```
cd /home/z/my-project/nexus-main
javac -encoding UTF-8 -nowarn -proc:none -cp "dist/nexus-loader.jar:lib/*" -d /tmp/sa8_7_classes src/nexus/bukkit/HostCommandBridge.java
javac -encoding UTF-8 -nowarn -proc:none -cp "/tmp/sa8_7_classes:lib/*" -d /home/z/my-project/.sa87_scratch/classes /home/z/my-project/.sa87_scratch/src/nexus/bukkit/HostCommandBridgeArgsSmoke.java
java -cp "/home/z/my-project/.sa87_scratch/classes:/tmp/sa8_7_classes:dist/nexus-loader.jar:lib/*" nexus.bukkit.HostCommandBridgeArgsSmoke
```
（首次冒烟亦在 `-sourcepath src` 全量编译产物上通过，结论一致。）

## REQUESTS

1. **SA-8.15（`src/org/bukkit/command/CommandSender.java`，非本代理文件，10:58:45 并行编辑）**：新增的 `default void sendMessage(ComponentLike)` 与 adventure `Audience.sendMessage(ComponentLike)` 默认方法在同时实现两接口的类型上冲突 → **任务指定 javac 命令当前树级 rc=1**（`Player.java:47` / `ProjectileSource.java:12` / `CraftPlayer.java:14` `types CommandSender and Audience are incompatible`）。建议在 `org.bukkit.entity.Player` 声明一个覆写版 `default sendMessage(ComponentLike)`（归流 `sendMessage(message.asComponent())`）——`CraftPlayer`（经 Player）与 `ProjectileSource`（implements Player）随之解冲突；或三处分别覆写。本文件对该编辑无依赖（基线 jar 隔离编译 rc=0）。
2. **`/nexus` 菜单命令同症（本文件 `registerNexusMenu`，非插件命令，按任务范围未动）**：`/nexus` 仍是 bare literal → `/nexus mods` / `nexus diag` 等 SYNTAX（SA-6.12 round_16 同症），其 `getInput()` 剥前缀取子命令的代码实际不可达。修复只需在 `registerNexusMenu` 的 `executes.invoke(builder, command)` 之后加一行 `attachGreedyArgs(builder, command);`（`attachGreedyArgs` 已是可复用私有方法）。请主代理指派或下一轮并入本代理。
3. **别名未注册（SA-7.8 F1 延续）**：`tryRegisterPending` 只 `registerLiteral(cmd.getName(), true)`，`lp` / `co` 等别名不在 Brigadier 面。建议同一循环追加 `for (String alias : cmd.getAliases()) registerLiteral(alias, true);`——参数节点已就位，`lp info` 形态将随之可达。
4. **SA-7.8 runner/judge 联动验证**：`chunky version` / `lp info` 现已到达 executor，`dual_end_test_runner.sh` 的三形态探针会把子命令形态自动计为 (a) 证据（无需改 runner）。建议下一轮真实双端跑一次，在 `nexus-loader.log` 核对 `args-node=greedyString` 锚点、`rcon.log` 中 `chunky version` 为真实版本输出而非 `Incorrect argument for command`。
5. **Tab 补全（可选后续）**：greedy 参数节点无 `SuggestionProvider`，`/chunky <Tab>` 无建议；真实 Paper 把 `onTabComplete` 接到 `suggests(...)`。非本任务范围。
6. **`ConsoleSenderImpl.sendMessage(ComponentLike)` 注释过期（本文件， cosmetic）**：其 Javadoc 写"接口面尚未声明该重载（REQUESTS #2）"，SA-8.15 已在接口面声明——待 SA-8.15 的冲突修复合入后，该方法自动成为真实覆写，注释可顺手更新。
