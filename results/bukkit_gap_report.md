# BUKKIT_API 亚族 12 例证据预研（Task R6-14 / SA-6.14）

生成：2027-01-01 · analysis only（未改任何源码）· 数据源均为只读

## 1. 结论（缺口面定性）

BUKKIT_API 亚族 12 例 = **全部 LuckPerms-Bukkit-5.5.95.jar**（paper 槽），缺失面为
**org.bukkit 运行时公共 API 的链接期符号**（NSME 形态），非 net.minecraft 桥面、
非 SRG/mojmap 转译面。与双端 BOTH_FAIL 面（36 槽全 forge 生态 mod）完全不相交
（R5-13 空轴结论成立）。v95 时代的缺口符号 **`Permission.<init>(String, PermissionDefault)`**
已于 v9.5-R2 落树（`src/org/bukkit/permissions/Permission.java:46`，注释即"V9.5-R2：LuckPerms
performFinalSetup 真实签名"）——**12 例证据面本体已闭**；但 LuckPerms 5.5.95 全引用面
静态扫描（javap 常量池，本报告 §3）显示**仍有 30 项 org.bukkit 符号缺位**，构成
Round 7 的下一层缺口（v95 时代被 performFinalSetup NSME 遮蔽、未及触达）。

## 2. 数据源与证据链（如实边界）

| 源 | 内容 | 状态 |
|---|---|---|
| `download/NexusLoader/evidence/rounds_logs/*.log`（round_01~10） | v95 时代 bukkit 生态失败仅 **NCDFE `org/bukkit/plugin/java/JavaPlugin`**（AdminBan/InstaRestock/TrustMeBroBundle 沙箱探测），无 NSME/NSFE org.bukkit 形态 | 存活 ✓ |
| `results/master_v95_full.log`（806 行，v9.5 引擎 06:38 起跑） | LuckPerms FAILED_DIAGNOSED **18 行**（R01/R02/R05/R06/R11/R12 × paper@{1.20.4, 1.21.1, 1.18.2}）；7 轮出表 210 FAILED | 存活 ✓ |
| chaos_monitor `--dispatch` 亚族计数（R4-8/R5-13/R6 派发表 4 处文档） | NSME×36 = SRG×8/SIG_POLLUTION×4/MODLIB×9/**BUKKIT_API×12**/UNCLASSIFIED×3 | 文档级 |
| v95 自有 per-round 归档（results/round_N/nexus-report.json） | **已被 R6 混沌复跑（13:58 起）覆写**——results/round_1..3 现仅含 client/gui/net，slot 级 NSME 诊断不可再现 | 已失 ✗ |
| `results_v4_16rounds/`（v4 代） | LuckPerms NSME `Server.getConsoleSender()` ×16 轮（BUKKIT_API 祖代证据） | 存活 ✓ |
| `results_v8_0/`（v8.0 代，12-28） | LuckPerms NSME `BukkitScheduler.scheduleSyncDelayedTask(Plugin,Runnable)` ×16 轮 | 存活 ✓ |
| 树内代码注释 + CHANGELOG | v9.4 修 scheduleSyncDelayedTask；v9.5-R1 修 registerEvent/NamespacedKey(Plugin)；v9.5-R2 修 Permission(String,PermissionDefault)/removePermission/JavaPlugin.getFile | 存活 ✓ |

**12/18 口径注记**：v95 log 内 LuckPerms FAILED 行共 18；monitor 计数 BUKKIT×12 为
R4-8/R5-13 实测（归档尚存时）。推断构成 = R01/R02/R05/R06 ×3 paper 槽（4 个完整归档轮），
R11/R12 ×3=6 行未入 NSME 计数（失败形态漂移或归档未富集）。slot 级精确名单因归档覆写
不可再现——如实标注，不影响符号级结论。

## 3. 12 例证据表

12 例 mod 均为 **LuckPerms-Bukkit-5.5.95.jar**（eco=bukkit；v95 混沌矩阵中唯一
NSME/BUKKIT_API 生态——slimefun/worldedit 失败为 ICCE/操作数栈族，Chunky/CoreProtect/
ServerRedirect FUNCTIONAL）。缺失符号为 v95 代 NSME 链终点，引用类为 jarinjar
（luckperms-bukkit.jarinjar，709 类）常量池实证：

| # | v95 槽位（推断构成） | 缺失符号（org.bukkit 类+方法+desc） | 引用插件类 | 树内现状 |
|---|---|---|---|---|
| 1-4 | R01@paper 1.20.4/1.21.1/1.18.2 | `permissions/Permission.<init>(Ljava/lang/String;Lorg/bukkit/permissions/PermissionDefault;)V`（performFinalSetup 链） | `LPBukkitPlugin`（performFinalSetup） | **已补** v9.5-R2（Permission.java:46） |
| 5-8 | R02@paper 1.20.4/1.21.1/1.18.2 | 同上 | 同上 | **已补** 同上 |
| 9-12 | R05@paper 1.20.4/1.21.1/1.18.2（另 R06 同型） | 同上 | 同上 | **已补** 同上 |

**代际链（三波已闭的前置符号，非 R3-7/R4-4/R2-7 三波，而是 v9.4/v9.5-R1/R2 内核波）**：

| 代 | NSME 符号 | 引用类 | 树内现状 |
|---|---|---|---|
| v4（results_v4_16rounds ×16） | `Server.getConsoleSender()Lorg/bukkit/command/ConsoleCommandSender;` | `lib.adventure.platform.bukkit.BukkitAudiencesImpl` | 已补（Server.java:29，REPORT_v5 §G） |
| v8.0（results_v8_0 ×16） | `scheduler/BukkitScheduler.scheduleSyncDelayedTask(Plugin,Runnable)I` | `BukkitSchedulerAdapter.lambda$new$0`（BukkitSchedulerAdapter.java:40） | 已补 v9.4（BukkitScheduler.java:13） |
| v95（本 12 例） | `Permission.<init>(String,PermissionDefault)` | `LPBukkitPlugin.performFinalSetup` | 已补 v9.5-R2 |

R3-7（SlimeFun 112 文件）/R4-4（39 类 entity/loot/spigotmc）/R2-7（config/PDC/services）
三波均**未覆盖** LuckPerms 链符号——12 例缺口面由 v9.4/v9.5 内核波闭账，与三波正交。

## 4. 仍缺符号清单（Round 7 派发建议）

javap 全量扫描 luckperms-bukkit.jarinjar 178 项 org.bukkit 引用 vs 树内
src/org/bukkit（2027-01-01 快照），**30 项缺位**（引用类常量池实证）：

**P0 · enable/注入链（performFinalSetup 之后先撞，LuckPermsPermissible extends PermissibleBase）**
1. `permissions/PermissibleBase.clearPermissions()V` — PermissibleInjector
2. `permissions/PermissibleBase.hasPermission(Lorg/bukkit/permissions/Permission;)Z` — MonitoredPermissibleBase
3. `permissions/Permission.getChildren()Ljava/util/Map;` — LuckPermsPermissionMap
4. `permissions/PermissionAttachment.getPlugin()Lorg/bukkit/plugin/Plugin;` — LuckPermsPermissionAttachment
5. `permissions/PermissionAttachment.getPermissions()Ljava/util/Map;` — LuckPermsPermissionAttachment
6. `permissions/PermissionAttachmentInfo.<init>(Permissible,String,PermissionAttachment,Z)` — LuckPermsPermissible
7. `permissions/PermissionRemovedExecutor.attachmentRemoved(PermissionAttachment)V` — LuckPermsPermissionAttachment（⚠ 树内现名 `removeAttachment` 系**错名**，真实 Bukkit API 为 `attachmentRemoved`）
8. `permissions/Permissible.isPermissionSet(Ljava/lang/String;)Z` / 9. `(Lorg/bukkit/permissions/Permission;)Z`（default）——CommandSender/ConsoleCommandSender/Player 全链解析依赖
10. `plugin/PluginDescriptionFile.getFullName()Ljava/lang/String;` — LuckPermsPermissible
11. `Server.getOperators()Ljava/util/Set;`（元素 OfflinePlayer）— LPBukkitPlugin

**P1 · 玩家 join 路径（BukkitConnectionListener，插件 enable 后首次玩家事件即撞）**
12. `event/player/PlayerLoginEvent$Result` — 现为**空类**；真实 Bukkit 为 enum，缺 `ALLOWED`/`KICK_OTHER` 常量（getstatic NSFE 源）
13. `PlayerLoginEvent.disallow(LPlayerLoginEvent$Result;Ljava/lang/String;)V`
14. `PlayerLoginEvent.getResult()`
15. `AsyncPlayerPreLoginEvent.getLoginResult()`（Result enum 本体已在 ✓）
16. `AsyncPlayerPreLoginEvent.disallow(Result,String)`

**P2 · vault/Folia 分支（条件触发，不阻塞主 enable）**
17. `Server.selectEntities(CommandSender,String)Ljava/util/List;` — BukkitCommandExecutor
18. `Server.getPlayerExact(String)Lorg/bukkit/entity/Player;` — LuckPermsVaultPermission
19. `Server.dispatchCommand(CommandSender,String)Z` — BukkitSenderFactory
20. `Server.isPrimaryThread()Z` — LuckPermsVaultPermission/FoliaSchedulerAdapter
21. `Server.getGlobalRegionScheduler()` → `io.papermc…GlobalRegionScheduler`（目标类已在树 ✓）— FoliaSchedulerAdapter
22. `Server.getRegionScheduler()` → RegionScheduler（已在树 ✓）— FoliaSchedulerAdapter
23. `entity/Entity.getScheduler()` → EntityScheduler（已在树 ✓）— FoliaSchedulerAdapter
24. `plugin/java/JavaPlugin.getProvidingPlugin(Ljava/lang/Class;)Lplugin/java/JavaPlugin;`（static）— AbstractVaultPermission
25. `plugin/ServicesManager.unregister(Ljava/lang/Class;Ljava/lang/Object;)V` — VaultHookManager
26. `plugin/PluginDescriptionFile.getProvides()Ljava/util/List;` — BukkitPlatformListener
27. `command/RemoteConsoleCommandSender` — **类缺**（真实 Bukkit：interface extends ConsoleCommandSender）— FoliaSchedulerAdapter/BukkitSenderFactory
28. `World.getEnvironment()LWorld$Environment;`（Environment enum 常量已在 ✓）— BukkitPlayerCalculator
29. `entity/Player.getLocale()Ljava/lang/String;` — PlayerLocaleUtil
30. `event/server/RemoteServerCommandEvent.getSender()/getCommand()` — BukkitPlatformListener（可经 extends ServerCommandEvent 继承解决）

**与 SA-6.12 继承链定形对齐**（禁改域，仅对齐口径）：
- 接口/枚举形态按真实 Bukkit API：`PlayerLoginEvent$Result`=enum；`RemoteConsoleCommandSender`=interface extends ConsoleCommandSender；`RemoteServerCommandEvent` extends ServerCommandEvent；`PermissibleBase`=class（LuckPermsPermissible/MonitoredPermissibleBase extends 它，不可 final/接口化）；`getOperators()` 返回 `Set<OfflinePlayer>`。
- 成员补齐波次建议排在 SA-6.12 继承链定形**之后或同波合流**（§4-8/9、§4-30 均依赖接口边：CommandSender extends Permissible、RemoteServerCommandEvent extends ServerCommandEvent）。
- 已核验非缺口（勿重复派发）：scheduleSyncDelayedTask ×2 重载、getConsoleSender、Permission(String,PermissionDefault)、PluginManager.registerEvent/registerEvents/removePermission/addPermission/isPluginEnabled/getPlugin/disablePlugin、JavaPlugin.getFile/getName（PluginBase final）/getDescription/getCommand/getDataFolder、ServicesManager.register/getRegistration/unregisterAll、SimpleServicesManager、Messenger 四通道方法、YamlConfiguration/MemorySection 配置族、GameMode/ServicePriority/Environment/AsyncPreLogin$Result 枚举、EventExecutor(plugin)/EventException(event)。

**派发切分建议**：P0=1 任务（permissions 运行时族 11 项）；P1=1 任务（login 事件族 5 项）；
P2=1 任务（server/plugin 杂项 14 项，Folia 三项可挂 MODLIB 派发）。R6 复跑（R6-13 盯梢中）
LuckPerms 槽实测 NSME 将从本清单 P0 顶部落锤——预研与实测互证后定案。
