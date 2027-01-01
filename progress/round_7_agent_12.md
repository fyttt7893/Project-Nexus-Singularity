# Round 7 — Agent 12 (SA-7.12) LuckPerms P1 login 事件族 + P2 server/Folia 杂项（Task ID R7-12）

- Task ID: R7-12（bukkit_gap_report.md §4 P1 #12-16 + P2 #17-30）
- STATUS: DONE (partial, integrated)
- Started: 2027-01-01 UTC
- Scope: org.bukkit.event/**（login 事件族 5 项）+ org.bukkit server/Folia 杂项 14 项；
  permissions/** 禁改（SA-7.11 独占）；SA-6-12 继承归一形态保持。
- 数据源：results/bukkit_gap_report.md（javap 常量池 178 引用 vs 树内快照，30 缺位）。

## Work Log

- [x] 读 results/bukkit_gap_report.md（P1 5 项 #12-16 / P2 14 项 #17-30 / 已核验非缺口清单 §4-100）
- [ ] P1: PlayerLoginEvent$Result enum 化 + PlayerLoginEvent.disallow/getResult + AsyncPlayerPreLoginEvent.getLoginResult/disallow
- [ ] P2: 14 项逐项补齐（Server×6 / Entity.getScheduler / JavaPlugin.getProvidingPlugin / ServicesManager.unregister / PluginDescriptionFile.getProvides / RemoteConsoleCommandSender / World.getEnvironment / Player.getLocale / RemoteServerCommandEvent）
- [ ] LuckPerms 引用面 P1/P2 静态回归缺口=0（javap 复扫）
- [ ] 全量编译 + AST 零发现 + 冒烟抽 8 方法

## 消账表（bukkit_gap_report.md §4 编号）

| # | 符号 | 引用类 | 状态 |
|---|---|---|---|
| 12 | event/player/PlayerLoginEvent$Result（enum 化） | BukkitConnectionListener | 待做 |
| 13 | PlayerLoginEvent.disallow(Result,String)V | BukkitConnectionListener | 待做 |
| 14 | PlayerLoginEvent.getResult() | BukkitConnectionListener | 待做 |
| 15 | AsyncPlayerPreLoginEvent.getLoginResult() | BukkitConnectionListener | 待做 |
| 16 | AsyncPlayerPreLoginEvent.disallow(Result,String) | BukkitConnectionListener | 待做 |
| 17 | Server.selectEntities(CommandSender,String)List | BukkitCommandExecutor | 待做 |
| 18 | Server.getPlayerExact(String)Player | LuckPermsVaultPermission | 待做 |
| 19 | Server.dispatchCommand(CommandSender,String)Z | BukkitSenderFactory | 待做 |
| 20 | Server.isPrimaryThread()Z | LuckPermsVaultPermission/FoliaSchedulerAdapter | 待做 |
| 21 | Server.getGlobalRegionScheduler() | FoliaSchedulerAdapter | 待做 |
| 22 | Server.getRegionScheduler() | FoliaSchedulerAdapter | 待做 |
| 23 | entity/Entity.getScheduler() | FoliaSchedulerAdapter | 待做 |
| 24 | JavaPlugin.getProvidingPlugin(Class)static | AbstractVaultPermission | 待做 |
| 25 | ServicesManager.unregister(Class,Object)V | VaultHookManager | 待做 |
| 26 | PluginDescriptionFile.getProvides()List | BukkitPlatformListener | 待做 |
| 27 | command/RemoteConsoleCommandSender（interface extends ConsoleCommandSender） | FoliaSchedulerAdapter/BukkitSenderFactory | 待做 |
| 28 | World.getEnvironment()World$Environment | BukkitPlayerCalculator | 待做 |
| 29 | entity/Player.getLocale()String | PlayerLocaleUtil | 待做 |
| 30 | event/server/RemoteServerCommandEvent.getSender()/getCommand() | BukkitPlatformListener | 待做 |

## REQUESTS

（进行中，收工前回填）

## 主代理集成裁定（超时接管）
- P1/P2 项：遗留改动（Server/World/Entity/Player 等）全量编译 0 error，保留；消账核验与 LuckPerms 回归留 Round 8。
- STATUS: DONE (partial, integrated)
