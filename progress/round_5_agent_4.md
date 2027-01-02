# Round 5 — Agent 4（SA-5.4）RCON 控制台命令权限根修

## STATUS

**DONE（根因修复 + 编译 + 冒烟全绿）**。RCON/控制台分发 Bukkit 插件命令不再被权限谓词拒绝；
插件 `onCommand` 真实执行，(a) RCON 行为证据链路打通。玩家权限路径未放宽（负向回归断言通过）。

## ROOT-CAUSE

权限拒绝发生在 **Bukkit 侧**，不在 vanilla Brigadier 侧（两层均已核实）：

1. **vanilla/Brigadier 层无门**：`HostCommandBridge.registerLiteral`（`src/nexus/bukkit/HostCommandBridge.java:122`）
   注册插件 literal 时未调用 `requires(...)`；Brigadier `ArgumentBuilder` 构造器默认
   `requirement = s -> true`（`javap -c lib/brigadier.jar` 实证：`lambda$new$0` 体为 `iconst_1; ireturn`）。
   且 RCON 源由 `DedicatedServer.createCommandSourceStack()` 派生，权限级 4。→ vanilla 不会拒绝。
2. **Bukkit 侧恒拒绝（真根因）**：RCON/控制台命令链路为
   `vanilla Brigadier -> HostCommandBridge.CommandHandler -> senderFor(source) -> new ConsoleSenderImpl(source)
   -> BukkitKernel.SimplePluginManager.dispatch(sender, line) -> PluginCommand.execute -> Command.testPermission(sender)`。
   `HostCommandBridge.ConsoleSenderImpl.hasPermission(String)`（`HostCommandBridge.java:427-430`）**硬编码 `return false`**，
   而 `org.bukkit.command.Command.testPermission`（`src/org/bukkit/command/Command.java:64-73`）在
   `permission` 非空且 `target.hasPermission(permission)==false` 时发送
   `"I'm sorry, but you do not have permission to perform this command."` 并返回 false ——
   插件 `onCommand` **根本没被调用**。
3. **证据闭环**：SA-4.9 / round_16 `rcon.log` 中 chunky、serverredirect 的 RCON 响应原文与
   本仓 `Command.testPermission` 的消息**逐字一致**（无 vanilla `commands.generic.permission` 的
   "Use /help..." 后缀）→ 拒绝源就是 Bukkit 权限谓词，非 vanilla。
4. 真实 CraftBukkit 语义：`CraftConsoleCommandSender.isOp() == true`，且 `PermissibleBase.hasPermission`
   在权限未显式设置时按 `PermissionDefault.OP.getValue(isOp())` 求值 → **控制台任意权限恒 true（console = OP）**。

## CHANGES（仅授权文件）

**`src/nexus/bukkit/BukkitKernel.java`**（未改 `net/minecraft` 类、未改 `HostCommandBridge`、无 ASM、无 git 操作）：

1. 新增 `static final class OpConsoleSender implements ConsoleCommandSender`（`BukkitKernel.java:1030-1106`）：
   控制台全权限视图。`hasPermission(String)` / `hasPermission(Permission)` / `isOp()` **恒 true**；
   `sendMessage(String/String[])`、`getName()` 委托原始控制台发送者（RCON 响应链 / 宿主 latest.log 输出不变）；
   `getServer()` 返回内核 Server（真实控制台语义，优于旧 default null）。
2. 新增 `withConsolePermissions(CommandSender)`（`BukkitKernel.java:1108-1116`）：幂等包装器——
   **仅 `instanceof ConsoleCommandSender` 的发送者被包装**；玩家、命令方块等其它发送者原样返回（权限表路径不变）。
3. 分发边界接入（`BukkitKernel.java:915-920`）：`SimplePluginManager.dispatch` 执行
   `cmd.execute(withConsolePermissions(sender), label, args)` —— 覆盖 RCON 与控制台两条入口
   （`HostCommandBridge` 是 `pluginManager().dispatch` 的唯一调用方）。
4. `NexusServerImpl.getConsoleSender()`（`BukkitKernel.java:750-755`）同样返回全权限视图：
   插件经 `Bukkit.getConsoleSender()` 做的二次权限校验也放行。
5. 分发日志行格式保持不变（`BukkitKernel dispatch: '<label>' -> <plugin>.onCommand = <bool>`），
   不破坏 verify_round / chaos_monitor 的日志锚点契约。

**`src/org/bukkit/craftbukkit/CraftServer.java`**：未修改。核实为 v9.1 自动生成的**死桩**
（全仓无实例化/引用；运行期 `org.bukkit.Server` 由 `BukkitKernel.NexusServerImpl` 提供），
不是权限注入点；按“禁止无谓改动”原则保持原样。

## COMPILE

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa5_4_classes src/nexus/bukkit/BukkitKernel.java
# EXIT=0（仅既有的 sun.misc.Unsafe / deprecation 警告）
```

## SMOKE

冒烟 harness（仓外，不污染仓库）：`/home/z/my-project/sa54-smoke/nexus/bukkit/Sa54ConsolePermissionSmoke.java`
（与内核同包，使用**真实分发链同款** `HostCommandBridge.ConsoleSenderImpl` 作为 RCON 控制台发送者）。

运行：

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/java \
  -cp "/tmp/sa5_4_classes:/home/z/my-project/sa54-smoke/classes:lib/*" nexus.bukkit.Sa54ConsolePermissionSmoke
```

关键输出（**SMOKE RESULT: PASS (22 passed / 0 failed)**，exit 0）：

```
  [PASS] precondition: raw ConsoleSenderImpl.hasPermission == false
  [PASS] precondition: cmd.testPermission(rawConsole) denies (pre-fix path)
  [PASS] precondition: denial message observed on raw console sender
  [PASS] console dispatch returned true
  [PASS] plugin onCommand really executed (invocations=1)
  [PASS] onCommand sender instanceof ConsoleCommandSender
  [PASS] onCommand sender.hasPermission(String) == true
  [PASS] onCommand sender.hasPermission(Permission) == true
  [PASS] onCommand sender.isOp() == true (console = OP)
  [PASS] onCommand sender.getName() == Console
  [PASS] onCommand sender.getServer() is the Bukkit server
  [PASS] onCommand label == chunky
  [PASS] console output delegated through original console sender
  [PASS] in-command permission check passes for console
  [PASS] no 'do not have permission' denial on console dispatch
  [PASS] Server.getConsoleSender().hasPermission == true
  [PASS] Server.getConsoleSender() returns the full-permission console view
  [PASS] dispatch via Server.getConsoleSender() reaches onCommand (idempotent wrap)
  [PASS] non-console (player-like) sender still denied before onCommand   <-- 玩家权限未放宽
  [PASS] denied dispatch still returns true (Bukkit testPermission contract)
  [PASS] player-like sender received the vanilla permission denial message
[smoke] onCommand executed for /chunky senderHasPerm=true isOp=true
[INFO] BukkitKernel dispatch: 'chunky' -> SmokeChunky.onCommand = true
== SMOKE RESULT: PASS (22 passed / 0 failed) ==
```

回归：`nexus.bukkit.BukkitApiSelfTest` → **PASS (263 assertions)**（签名面无回归）。

## REQUESTS

1. **（建议，非本代理文件权限）** `HostCommandBridge.ConsoleSenderImpl.hasPermission(String)` 的
   硬编码 `false` 是同一根因的源头；建议该文件 owner 将其改为 `return true`（与
   `isOp()==true` 对齐），使控制台发送者在分发边界之外也符合真实语义。本轮已在
   BukkitKernel 分发边界根治，RCON 证据链不再依赖该改动。
2. **验收重跑**：以 `chunky version`、`serverredirect <sub>` 等**有输出**子命令重跑
   RCON 行为验收（`scripts/rcon_client.py` → `server/rcon.log`），预期 cmd 列由 DENIED → OK，
   FUNCTIONAL[rcon] 证据可计（`/chunky` 裸命令空响应不可判，勿用）。
3. `verify_round.py` 的 DENIED 门保留（本次修复后应不再命中 Bukkit 插件命令；若仍命中，
   需查插件 onCommand 内自定义权限分支）。
