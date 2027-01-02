# Round 8 · SA-8.15 · ConsoleCommandSender 全面审计（SA-6.8 REQUEST OpConsoleSender 委托补全）

- 代理：SA-8.15（Round 8）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（javac 21.0.13.1）
- 拥有文件（仅改这些）：`src/nexus/bukkit/BukkitKernel.java`（仅 `OpConsoleSender` 段，+87 行：1749→1836）、
  `src/org/bukkit/command/CommandSender.java`（仅注释 +11 行，**未落 default**——原因见 STATUS/REQUESTS #1）+ 本进度文件
- 约束遵守：**零 git 操作、未启动游戏、未手写 ASM 修改 net/minecraft 类、未改 src 下非拥有文件**；冒烟脚本在仓库外
  `/home/z/sa815_smoke/src/nexus/bukkit/SA815Smoke.java`（编译到 `/home/z/sa815_smoke/classes`，产物在 `/tmp/sa8_15_full`）。
- 入档时点：2027-01-02 11:1xZ

## STATUS

**DONE（要求 1 委托补全 + 冒烟 19/19）／要求 2 被编译器阻断 → 转 REQUEST（附 javac 实证）**

- 要求 1 ✅：`OpConsoleSender` 新增 `sendMessage(Component)` / `sendMessage(ComponentLike)` /
  `sendMessage(BaseComponent)` / `sendMessage(BaseComponent...)`，全部归流 `HostCommandBridge.sendComponent(delegate, …)`
  → `delegate.sendMessage(String)` → 宿主命令源通道（RCON 响应缓冲 / latest.log 与 String 面同源）。
  冒烟：Component 经 `CommandSender` 静态类型 **与 ASM 生成的 `invokeinterface` 字节码形状** 均到达 RCON 缓冲（修复前同形对照为零字节）。
- 要求 2 ⚠ **不能单方落地**：`CommandSender.sendMessage(ComponentLike)` default 会让 `org.bukkit.entity.Player`
  （`Player extends HumanEntity, CommandSender, net.kyori.adventure.audience.Audience`，Player.java:47）报
  `inherits unrelated defaults for sendMessage(ComponentLike) from types CommandSender and Audience`（Audience 自带同签名 default），
  连带 `ProjectileSource.java:12` / `CraftPlayer.java:14` 共 3 处编译失败；改为 abstract 则 `BlockCommandSender`
  等仅实现 String 面的类缺实现、Player 侧同样不兼容。**已回退为注释**（CommandSender.java:22-31），给出需与 `Player.java`
  同步的 2 文件改法（REQUESTS #1，javac 实证 A/B/C/D 见 COMPILE）。

## CHANGES

### `src/nexus/bukkit/BukkitKernel.java`（仅 `OpConsoleSender` 段）

1. 类 javadoc 补一段（:1253-1255）：组件消息面同样归流 delegate，不再落接口默认实现被吞。
2. 新增「SA-8.15：组件消息面委托补全」段（:1281-1362）：
   - `sendMessage(net.kyori.adventure.text.Component)` `@Override`：留痕 `nexus.bukkit.OpConsoleSender.sendMessage :: sendMessage(Component)`
     → `HostCommandBridge.sendComponent(delegate, message)`（SA-6.8 public static：legacy（§）序列化 → `delegate.sendMessage(String)`）。
   - `sendMessage(net.kyori.adventure.text.ComponentLike)`：**先 `asComponent()` 归流再桥接**（ComponentBuilder 等非 Component 实现没有
     content()/children() 面，直接 duck-typing 会丢消息；冒烟 S3 用 `TextComponent.Builder` 验证）。无 `@Override`
     （接口桩未声明，见 REQUESTS #1；接口面补齐后自动成为覆写）。
   - `sendMessage(net.md_5.bungee.api.chat.BaseComponent)` + `(BaseComponent...)`：私有 `sendBaseComponent` 依次 duck-typing 反射调用
     真实 API `toLegacyText()`（§ 码）→ `toPlainText()`，得到文本即 `delegate.sendMessage(text)`；两者皆无则回退
     `HostCommandBridge.sendComponent(delegate, component)`（adventure/异构组件 duck-typing）。null 入参零输出、不抛。
     （任务书要求"委托到 sendComponent"；`componentToLegacy` 不识别 bungee `BaseComponent`——直接委托会得 null 而静默丢弃，
     故先按 bungee 真实 API 抽文本再委托，抽取失败仍回退 sendComponent。）
3. String 面 / 权限面 / `getName` / `getServer` / `toString` 零改动（冒烟 S9/S10 回归）。

### `src/org/bukkit/command/CommandSender.java`

- 仅新增审计结论注释（:22-31）：为何此处不能单方补 `sendMessage(ComponentLike)` default（Player×Audience unrelated defaults /
  abstract 形态则 BlockCommandSender 缺实现），以及与 Player.java 同步的改法。**无字节级变化**（接口仍声明 String×2 + `sendMessage(Component)` default + `spigot()`）。

## COMPILE

| 检查 | 结果 |
|---|---|
| 任务书形态（`-sourcepath src` 懒编译两文件 + 依赖，`-cp "lib/*"`，产物 `/tmp/sa8_15_lazy`） | **EXIT=0**，1703 class（含 `BukkitKernel$OpConsoleSender`、`HostCommandBridge$*`、`org/bukkit/command/CommandSender`）；javap：`OpConsoleSender` 含 `sendMessage(Component)` / `(ComponentLike)` / `(BaseComponent)` / `(BaseComponent...)` |
| 全量 7824 文件（build.sh [2/6] 同款 CP） | 退出 1，**仅 3 个错误且全部来自 SA-8.3 在途文件**：`net/minecraft/util/RandomSource.java` 11:01:34 由 class 改 interface，而 `LegacyRandomSource` / `WorldgenRandom` / `XoroshiroRandomSource`（mtime 04:55）仍 `extends RandomSource` → `no interface expected here`。本代理两文件 0 error |
| 全量 + 仓库外 overlay（三文件 `extends`→`implements` 垫片放 `/tmp/sa8_15_overlay`，`-sourcepath overlay:src`） | **EXIT=0**（0 error，8292 class；产物 `/tmp/sa8_15_full` 作为冒烟编译面） |
| 形态实证 A：`CommandSender` 带 default `sendMessage(ComponentLike)`（本轮首版）× `interface P1 extends CommandSender, Audience`（Player 同形，含 `sendMessage(Component)` 覆写） | `error: types CommandSender and Audience are incompatible … inherits unrelated defaults for sendMessage(ComponentLike)`；全量编译同时报 Player.java:47 / ProjectileSource.java:12 / CraftPlayer.java:14 |
| 形态实证 B：P1 自行加 `@Override default void sendMessage(ComponentLike)` | P1 自身可编译，但全量编译仍在 `Player.java:47` 失败 → **必须同步改 Player.java** |
| 形态实证 C：`CommandSender` 改 abstract `sendMessage(ComponentLike)` × 仅实现 String 面的类（BlockCommandSender 同形） | `error: B1 is not abstract and does not override abstract method sendMessage(ComponentLike) in CommandSender` |
| 形态实证 D：abstract 形态 × Player 同形接口 | `error: types Audience and CommandSender are incompatible` |
| 形态实证 0：基线（dist/nexus-loader.jar 内旧 CommandSender）× Player 同形接口 | EXIT=0（证明冲突确由新增 default 引入，而非既有状态） |
| `python3 tools/stub_eraser.py --check` | OK（files=0 … not_found=0） |
| `python3 scripts/gate_literals.py --check` | OK（49 literals） |
| `bash scripts/code_review.sh` | 门 1-5、7-11 **PASS**；**[6/8] FAIL = 文档指标漂移**（`methods.total` 文档 31849 / 复算 31850，`handwritten` 4438/4439）：ANALYSIS_REPORT.md / DOCUMENTATION.md 11:09:01 重算（晚于本代理最后改动 11:04:21，已含本代理 +5 方法），+1 来自 11:09 之后的在途编辑（NeoForgeRegistries 11:11:01 / V8SelfTest 11:11:05 / ModelResourceLocation 11:11:59），**非本代理引入**；终态由主代理统一重算 |

## SMOKE

脚本：`/home/z/sa815_smoke/src/nexus/bukkit/SA815Smoke.java`（同包，触达 package-private `OpConsoleSender` / `ConsoleSenderImpl` / `awaitLateOutput`）。
运行：`java -cp "/home/z/sa815_smoke/classes:/tmp/sa8_15_full:lib/*" nexus.bukkit.SA815Smoke` → **exit 0**，日志 `/home/z/sa815_smoke/run.log`。

RCON 缓冲建模：`FakeRconConsole implements ConsoleCommandSender`——vanilla `RconConsoleSource` 形状（`public StringBuffer getBuffer()`），
`sendMessage(String)` 直写缓冲（宿主真实链路里 `ConsoleSenderImpl.sendMessage(String)` 经 `CommandSourceStack.sendSystemMessage` 落同一缓冲）；
S11 另用**真实** `HostCommandBridge.ConsoleSenderImpl` 作 delegate 走通 `OpConsoleSender → HostCommandBridge.sendComponent → ConsoleSenderImpl(String)`。

```
[PASS] C0 String-only console sender (pre-fix OpConsoleSender shape) drops Component output      ← 修复前形态对照：缓冲 0 字节
[PASS] S1 sendMessage(Component) via CommandSender-typed reference reaches RCON buffer
[PASS] S2 sendMessage(Component) via ConsoleCommandSender-typed reference reaches RCON buffer
[PASS] S3 sendMessage(ComponentLike) with TextComponent.Builder (non-Component) reaches RCON buffer
[PASS] S4 styled Component keeps legacy section codes in RCON buffer
[PASS] S5a sendMessage(BaseComponent) -> toLegacyText() text reaches RCON buffer
[PASS] S5b sendMessage(BaseComponent) -> toPlainText() fallback reaches RCON buffer
[PASS] S6 sendMessage(BaseComponent...) delivers each component
[PASS] S7 hollow stub TextComponent (no stored text) -> no exception, buffer unchanged           ← 桩限制，REQUESTS #3
[PASS] S8 null arguments never throw and write nothing
[PASS] S9 String face unchanged (sendMessage(String)/(String[]) reach delegate verbatim)
[PASS] S10 permission face unchanged (isOp/hasPermission(String/Permission) true, name delegates)
[PASS] S11 OpConsoleSender -> HostCommandBridge.sendComponent -> ConsoleSenderImpl(String) channel
[PASS] S12 RCON source with synchronous component output -> awaitLateOutput returns immediately
[PASS] B1 invokeinterface CommandSender.sendMessage(Component) on OpConsoleSender reaches RCON buffer   ← 插件字节码形状（ASM 生成 caller）
[GAP-CONFIRMED] G1 invokeinterface CommandSender.sendMessage(ComponentLike) -> java.lang.NoSuchMethodError: 'void org.bukkit.command.CommandSender.sendMessage(net.kyori.adventure.text.ComponentLike)'
[PASS] G1b ComponentLike invokeinterface gap writes nothing and leaves buffer intact
[GAP-CONFIRMED] G2 invokeinterface ConsoleCommandSender.sendMessage(BaseComponent) -> java.lang.NoSuchMethodError: 'void org.bukkit.command.ConsoleCommandSender.sendMessage(net.md_5.bungee.api.chat.BaseComponent)'
[PASS] B3 same invokeinterface on String-only sender resolves to interface default (no output, no throw)
[PASS] P1 BehaviorProbe records OpConsoleSender.sendMessage(Component/ComponentLike/BaseComponent)
[PASS] P1b BehaviorProbe records the C0 black hole as CommandSender.sendMessage(Component) default
SA815-SMOKE 19 pass / 0 fail / 2 gap-confirmed
```

要点：C0/B3 是修复前行为的两级复现（源码级 + 字节码级 invokeinterface 都落接口默认实现、零输出）；S1/S2/B1 是修复后同通道非空
（`Running LuckPerms v5.5.95.` 原样进缓冲，B1 证明插件对 `CommandSender` 静态类型发出的 `invokeinterface … sendMessage(Component)`
解析到 OpConsoleSender 的覆写）；S4 § 码逐字等于 `LegacyComponentSerializer.legacySection()`；S12 证明组件输出同步落缓冲后
SA-6.8 的 `awaitLateOutput` 零等待（异步插件输出才需要等待）。G1/G2 为**预期缺口实证**（非失败）：接口桩未声明的重载在 JVM
解析期即 NSME，根本到不了 OpConsoleSender——这是 REQUESTS #1/#2 的字节码级依据。

## REQUESTS

1. **`src/org/bukkit/entity/Player.java`（非本代理文件）+ `CommandSender.java` 两文件同步**（要求 2 的落地路径，javac 实证 A/B）：
   Player.java 在现有 `sendMessage(Component)` 覆写（:411）旁追加
   `@Override default void sendMessage(net.kyori.adventure.text.ComponentLike m) { BehaviorProbe.record("org.bukkit.entity.Player.sendMessage", "sendMessage(ComponentLike)"); sendMessage(m == null ? null : m.asComponent()); }`，
   随后 `CommandSender` 即可补 default `sendMessage(ComponentLike)`（留痕 + `sendMessage(message == null ? null : message.asComponent())`，
   本轮首版已写好并回退，见 CommandSender.java:22-31 注记）。落地后 `OpConsoleSender` / `ConsoleSenderImpl` 的 `sendMessage(ComponentLike)`
   自动成为覆写，G1 缺口关闭。影响面：Paper 编译的插件对 `CommandSender`/`ConsoleCommandSender` 静态类型发 `invokeinterface … sendMessage(ComponentLike)`
   （实参静态类型为 ComponentBuilder 等 ComponentLike 时）当前必 NSME。
2. **`CommandSender.java`（本代理文件，但属接口面扩展，待主代理裁定）**：补 Spigot 真实 API 的
   `default void sendMessage(net.md_5.bungee.api.chat.BaseComponent)` / `(BaseComponent...)`（G2 实证：插件对 `CommandSender` /
   `ConsoleCommandSender` 静态类型发 `invokeinterface … sendMessage(BaseComponent)` 当前 NSME，OpConsoleSender 的同名方法到不了）。
   建议 default 体 = `toLegacyText()`→`toPlainText()` duck-typing → `sendMessage(String)`（与本轮 OpConsoleSender 实现同构，
   可抽到 `HostCommandBridge` 复用）；真实 Bukkit 的 `spigot().sendMessage(BaseComponent)` 对非玩家发送者是 `UnsupportedOperationException`，不建议照抄。
   落地后 OpConsoleSender 两个 BaseComponent 方法自动成为覆写（可补 `@Override`）。
3. **`src/net/md_5/bungee/api/chat/{BaseComponent,TextComponent}.java` 桩（非本代理文件）**：空壳——`TextComponent(String)` / `setText`
   只记探针不存文本，`toLegacyText()` / `toPlainText()` 恒 null → 插件用桩 `BaseComponent` 发的消息**在任何 sender 上都无文本可取**
   （冒烟 S7：无异常、无输出）。建议行为化：构造器/`setText` 存 text，`addExtra` 存 extras，`toPlainText`/`toLegacyText` 返回
   text + extras（`Color`+`bold` 等 → § 码），`ComponentBuilder`/`fromLegacyText` 同步；这样 REQUESTS #2 的 default 才有真实文本可桥。
4. **`HostCommandBridge.ConsoleSenderImpl.sendMessage(ComponentLike)`（非本代理文件）**：REQUESTS #1 落地后可加 `@Override`（SA-6.8 预留注释）。
5. **可选（SA-6.8 REQUEST #2b，本轮未做、超范围）**：`CommandSender.sendMessage(Component)` 接口默认实现仍为「仅留痕」——
   未经 `OpConsoleSender` 包装的 String-only sender（如 `BlockCommandSender` 桩）仍会吞掉组件消息；可改为 legacy 序列化 + `sendMessage(String)`
   （需与 Player.java 的同名覆写协调，同类 unrelated-defaults 约束不适用——Player 已覆写）。
6. **文档指标漂移**：`code_review.sh [6/8]` 当前 FAIL（+1 方法）系 Round 8 在途编辑所致，终态请主代理统一重算
   `ANALYSIS_REPORT.md` / `DOCUMENTATION.md` 的 `methods.total` / `methods.handwritten`。
