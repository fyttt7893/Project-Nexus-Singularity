# Round 6 · SA-6.8 · adventure Component 输出桥到 RCON（LuckPerms EMPTY 根修）

- 代理：SA-6.8（Round 6）
- 拥有文件：`src/nexus/bukkit/HostCommandBridge.java`（唯一改动）；`src/org/bukkit/craftbukkit/entity/CraftConsoleCommandSender.java` **不存在**（仓库 entity/ 下仅 CraftEntity/CraftHumanEntity/CraftLivingEntity/CraftPlayer/CraftVillager），未新建——运行期控制台发送者是 `HostCommandBridge.ConsoleSenderImpl`，新建该桩类无调用方、无行为面。
- 约束遵守：零 git 操作、未启动游戏、未手写 ASM、未改 `src` 下任何非拥有文件。
- 冒烟脚本放仓库外：`/home/z/sa68_smoke/src/nexus/bukkit/SA68Smoke.java`（编译到 `/home/z/sa68_smoke/classes`）。
- 入档时点：2027-01-02 09:5xZ

## STATUS

**DONE** — Component 输出面已桥到命令源通道；并定位到 LuckPerms EMPTY 的**第二根因**（异步 executor 晚到输出），已在同一文件内修复并冒烟验证（15/15 pass）。

## ROOT-CAUSE

两条独立缺口，共同导致 `lp`/`luckperms` 的 RCON 响应为 `(empty response)`，而 `Running LuckPerms v5.5.95.` 只出现在 latest.log：

**RC-1（任务书指定）：Component 面无输出通道。**
`org.bukkit.command.CommandSender`（本仓 API 桩）的 `default void sendMessage(net.kyori.adventure.text.Component)` 只调
`BehaviorProbe.record(...)`，不写任何通道；`HostCommandBridge.ConsoleSenderImpl` 只覆写了 `sendMessage(String)`/`sendMessage(String[])`，
故任何 adventure 组件消息落到接口默认实现后**彻底蒸发**（RCON 缓冲、控制台、latest.log 三处皆无）。
冒烟 S1 用「仅实现 String 面的 console sender」（`BukkitKernel.OpConsoleSender` 同形）复现该黑洞：`sendMessage(Component)` 捕获输出为空。

**RC-2（实证发现，LuckPerms EMPTY 的直接原因）：异步 executor 的输出晚于 RCON 响应组装。**
LuckPerms 字节码（`data/components/LuckPerms-Bukkit-5.5.95.jar` → 内层 `luckperms-bukkit.jarinjar`，javap 实证）：

- `BukkitCommandExecutor.onCommand` → `executeCommand(...)` 返回 `CompletableFuture` 后直接 `pop; iconst_1; ireturn`（**提交即返回 true**）；
- `BukkitSenderFactory.sendMessage(sender, Component)` → `sendMessage0` → `BukkitAudiences.sender(sender).sendMessage(Component)`
  （`PaperAdventureBridge` 分支不可用：其静态初始化要求 `CommandSender` 可赋值给 `net.kyori.adventure.audience.Audience`，
  本仓桩不满足 → 抛 `IllegalStateException("CommandSender does not implement Audience")` → 回退 adventure-platform-bukkit 分支，
  控制台路径经 legacy 序列化落 `sendMessage(String)`）。

于是输出行写在 `luckperms-command-executor` 线程；而 vanilla `ServerInterface.runCommand` 是在
`performPrefixedCommand(...)` **同步返回后**才读 `RconConsoleSource.getBuffer()` 组装响应 —— 异步行永远赶不上。
round_16 日志佐证：`08:24:12.816 console dispatched 'luckperms'` → `.860 BukkitKernel dispatch: ... onCommand = true`
→ 同毫秒 `[luckperms-command-executor/INFO]: §7[§b§lL§3§lP§7]§r §2Running §bLuckPerms§2 §bv5.5.95§2.`（线程名即异步 executor），
RCON 侧仍为空响应。

## CHANGES（`src/nexus/bukkit/HostCommandBridge.java`，+约 230 行，无删除行为）

1. **`ConsoleSenderImpl.sendMessage(net.kyori.adventure.text.Component)`**（新增 `@Override`）：`componentToLegacy()` → legacy（§）文本 → 复用既有 `sendMessage(String)` → 宿主 `CommandSourceStack.sendSystemMessage`（1.19+ 面）/ `CommandSource.sendMessage(Component, UUID)`（1.16.5/1.18.2 legacy 面）。与真实 Paper 语义一致：RCON source 响应缓冲 / 宿主控制台 / latest.log 同源。
2. **`ConsoleSenderImpl.sendMessage(net.kyori.adventure.text.ComponentLike)`**（新增）：`asComponent()` 归流到 ①。桩接口未声明该重载，故暂不加 `@Override`（见 REQUESTS #2）。
3. **`public static String componentToLegacy(Object)`**：`LegacyComponentSerializer.legacySection()` → 降级 `PlainTextComponentSerializer.plainText()` → 异构（shade/relocate，如 `me.lucko.luckperms.lib.adventure.text.Component`）组件按接口名推导 relocate 前缀做 duck-typing 反射序列化 → 再降级 `content()`/`children()` 递归抽文本（丢格式不丢消息）。**供 `BukkitKernel.OpConsoleSender` 直接复用**（REQUESTS #1）。
4. **`public static void sendComponent(CommandSender, Object)`**：一次调用完成桥接的便捷门面。
5. **`awaitLateOutput(Object)` + `RconBuffer`**（RC-2 修复）：在 `CommandHandler.invoke` 的 dispatch 之后、`return ok ? 1 : 0` 之前调用。
   - 判据：命令源链上存在 `getBuffer()`（vanilla `RconConsoleSource`）。**缓冲不在 `CommandSourceStack` 本身**，而在其内层 `source` 字段（运行期已混淆改名）→ 按「公开字段优先 / 无参 getter 兜底」一跳搜索，不依赖任何混淆名。
   - 语义：缓冲非空（同步输出已就位）→ **零等待**返回；为空 → 20ms 轮询、上限 1200ms；捕获首行后再给 60ms 宽限收齐同批后续行，并打 `HostCommandBridge: captured late async output for RCON source <class>` 证据行。
   - 非 RCON 源（控制台/玩家）/ 反射异常：零开销返回。无异步输出时最坏 +1.2s（verifier rcon socket 超时 30s，余量充足）。

## COMPILE

```
# 1) 任务书命令（-sourcepath src）
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa6_8_classes src/nexus/bukkit/HostCommandBridge.java
→ 本文件 0 error，5 个 class 全部落盘（HostCommandBridge / $1 / $CommandHandler / $ConsoleSenderImpl / $RconBuffer）
```

⚠ **外部阻塞（非本代理文件）**：该命令整体退出码为 1，错误**全部**来自 **`src/nexus/translate/TranslationEngine.java`** —— 并行代理正在编辑该文件（本人会话内观察到 mtime 09:47:10 → 09:51:17、体积 77KB → 127KB 持续变化，错误行号 394 → 1319/1329/1434/1745 → 1800 同步漂移）：
`cannot find symbol: ArmedRecordRecipe / armedRecordRecipes() / scanMaxLocals(byte[]) / ValueConversionBridge`、`unreported exception IllegalAccessException`（`rg` 全 src 仅 TranslationEngine.java 引用这些符号、无定义处）。第一次（对方编辑前）同一命令对本人改动**已退出 0**。

确定性替代验证（把依赖固定为已构建产物，绕开对方在途源文件）：

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "dist/nexus-loader.jar:lib/*" -d /tmp/sa6_8_classes_jar src/nexus/bukkit/HostCommandBridge.java
→ EXIT=0（0 error），产物含 HostCommandBridge$RconBuffer.class
```

## SMOKE

脚本：`/home/z/sa68_smoke/src/nexus/bukkit/SA68Smoke.java`（同包，故可触达 package-private 的 `ConsoleSenderImpl` / `awaitLateOutput`）。
运行：`java -cp "/home/z/sa68_smoke/classes:/tmp/sa6_8_classes_jar:dist/nexus-loader.jar:lib/*:src" nexus.bukkit.SA68Smoke`

```
[PASS] S1 old String-only console sender drops Component output (root cause)
[PASS] S2 sendMessage(Component) -> legacy text reaches command source channel
[PASS] S3 sendMessage(ComponentLike) -> non-empty output
[PASS] S2b dispatch through CommandSender-typed reference reaches the bridge
[PASS] S4 styled Component keeps legacy section codes
[PASS] S4b componentToLegacy(Object) reusable helper
[INFO] HostCommandBridge: captured late async output for RCON source nexus.bukkit.SA68Smoke$FakeRconSource
[PASS] S5 awaitLateOutput captures async RCON output (buffer non-empty)
[PASS] S5b awaitLateOutput actually waited for the late writer      (elapsed>=180ms, 实测 ~260ms)
[PASS] S6 non-RCON source returns immediately                        (elapsed<80ms)
[PASS] S7 prefilled RCON source returns immediately                  (elapsed<80ms)
[PASS] S8 silent RCON source bounded wait (<= 2000ms)               (实测 ~1260ms = 1200+60 宽限)
[PASS] S9 RCON discriminator = public no-arg getBuffer()
[PASS] S10 buffer found via inner public field (CommandSourceStack.source shape)
[PASS] S10b inner-source drain waited for late writer
[PASS] S11 buffer found via no-arg getter (obfuscated stack shape)
SA68-SMOKE 15 pass / 0 fail   (exit 0)
```

要点：S1 是**修复前**行为的对照复现（Component 输出 0 字节）；S2/S2b/S3 是修复后同通道非空；S5/S10/S11 证明「异步线程 200ms 后写入 RCON 缓冲」被 `awaitLateOutput` 在回调返回前收集到 → 宿主随后组装的响应必然非空；S6/S7/S8 证明零回归（非 RCON 零等待、已有同步输出零等待、静默源有界）。

## REQUESTS

1. **src（`nexus/bukkit/BukkitKernel.java` 的 `OpConsoleSender`，~1052-1113）**：dispatch 实际递给插件的是该包装，它未覆写 Component 面，故 RC-1 在「插件直接调 `sender.sendMessage(Component)`」时仍被接口默认实现吞掉。补 4 行即可（同包，无需 import）：
   ```java
   @Override
   public void sendMessage(net.kyori.adventure.text.Component message) {
       nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.sendMessage", "sendMessage(Component)");
       HostCommandBridge.sendComponent(delegate, message);   // 已就绪：legacy 序列化 + delegate 通道
   }
   ```
   （`HostCommandBridge.sendComponent` / `componentToLegacy` 已 public static，本轮已冒烟。）
2. **src（`org/bukkit/command/CommandSender.java` 桩面）**：追加 `default void sendMessage(net.kyori.adventure.text.ComponentLike message) { sendMessage(message == null ? null : message.asComponent()); }`，并把现有 `sendMessage(Component)` 默认实现改为可被下游覆写的「legacy 序列化 + sendMessage(String)」语义——这样任何仅实现 String 面的新 sender（含 OpConsoleSender）默认就不再黑洞。
3. **harness/verifier**：`lp info` 类异步输出命令的判定应允许「响应在 ≤1.3s 内到达」；本轮已把等待收敛在服务端回调内，客户端无需改动，但建议 rcon_client 单命令超时保持 ≥5s。
4. **观察项（未改，非本轮范围）**：`HostCommandBridge.senders` 是按 `CommandSourceStack` 实例键的 `ConcurrentHashMap`，vanilla 每条 RCON 命令新建一个 stack → 长会话下条目只增不减（每条目极小，但建议后续改为 WeakHashMap 或按命令复用 sender）。
5. **LuckPerms 全量功能**：`SEVERE: Exception occurred whilst injecting LuckPerms Permission Subscription map / Permission map`（round_16 08:23:56/08:24:12）仍在——本轮只解决「输出面」，权限注入失败属独立缺口（需 Bukkit `PermissibleBase`/`PluginManager.subscribeToDefaultPerms` 真实面）。
