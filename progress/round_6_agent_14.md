# Round 6 Agent 14 (SA-6.14) — Task R6-14 BUKKIT_API 亚族 12 例证据预研

STATUS: DONE（收工 2027-01-01 14:2x UTC）

## 任务
v95 历史混沌面 BUKKIT_API×12 例证据预研：缺口面定性 + 树内已补对照 + Round 7 派发建议。
analysis only：未改任何源码；产出 results/bukkit_gap_report.md。

## 交付物
results/bukkit_gap_report.md（完整证据链 + 12 例表 + 30 项仍缺符号清单 + 派发切分）。

## 结论摘要
1. **缺口面定性**：12 例全为 LuckPerms-Bukkit-5.5.95.jar（paper 槽，v95 混沌矩阵唯一
   NSME/bukkit 生态），缺失符号 = `org.bukkit.permissions.Permission.<init>(String,PermissionDefault)`
   （LPBukkitPlugin.performFinalSetup 链）。org.bukkit 公共 API 链接期符号缺口，与双端
   BOTH_FAIL 面（36 槽全 forge）零交集——R5-13 空轴结论成立。
2. **12 例证据面已闭**：v9.5-R2 落树（Permission.java:46 注释即证据）。前置代际链
   （getConsoleSender→scheduleSyncDelayedTask→Permission ctor）三代分别由 v5/v9.4/v9.5-R2
   闭账；R3-7/R4-4/R2-7 三波（SlimeFun/39 类/config-PDC）与其正交、未覆盖此链。
3. **证据链如实注记**：v95 自有 per-round 归档（results/round_N）已被 13:58 起的 R6
   混沌复跑覆写，slot 级 12/18 精确名单不可再现；monitor 计数 12（R4-8/R5-13 实测）+
   log 内 18 行 LuckPerms FAILED 已双源固化。v4/v8.0 两代归档（results_v4_16rounds/
   results_v8_0）的 LuckPerms NSME ×16+×16 为幸存的一手证据。
4. **Round 7 缺口（新发现，30 项）**：LuckPerms jarinjar（709 类）javap 全量扫描 vs
   src/org/bukkit——P0 permissions 运行时族 11 项（PermissibleBase.clearPermissions/
   hasPermission(Permission)、PermissionAttachment.getPlugin/getPermissions、
   PermissionAttachmentInfo 4 参 ctor、PermissionRemovedExecutor.**attachmentRemoved**
   （⚠树内错名 removeAttachment）、Permissible.isPermissionSet×2、PluginDescriptionFile.
   getFullName、Server.getOperators）；P1 login 事件族 5 项（PlayerLoginEvent$Result 空类
   需 enum 化 + disallow/getResult、AsyncPreLogin getLoginResult/disallow）；P2 server/
   plugin/Folia 杂项 14 项（selectEntities/getPlayerExact/dispatchCommand/isPrimaryThread/
   getGlobalRegionScheduler/getRegionScheduler/Entity.getScheduler/getProvidingPlugin/
   ServicesManager.unregister/getProvides/RemoteConsoleCommandSender 类缺/
   World.getEnvironment/Player.getLocale/RemoteServerCommandEvent 继承修复）。

## REQUESTS
1. 主代理 Round 7 按本报告 §4 切分派发：P0 permissions 族 / P1 login 族 / P2 杂项族
   三任务；P0 为 LuckPerms 复跑第一落锤点（performFinalSetup 后注入链）。
2. 派发须与 SA-6.12 继承链定形**对齐排序**（成员补齐在其后或同波合流）：接口形态按
   真实 Bukkit——PlayerLoginEvent$Result=enum、RemoteConsoleCommandSender=interface
   extends ConsoleCommandSender、RemoteServerCommandEvent extends ServerCommandEvent、
   PermissibleBase=class 不可 final。勿并行改继承链。
3. R6-13 盯梢的 R6 复跑 LuckPerms 槽 NSME 实测结果请回填本报告 §4 优先级（预研↔实测互证）；
   chaos_monitor 亚族计数 12/18 口径若需 slot 级精确化，需主控在覆写前归档 results/round_N
   （本轮教训：v95 归档已失）。
4. PermissionRemovedExecutor.removeAttachment→attachmentRemoved 系错名成员（非缺失），
   建议随 P0 一并改名并 grep 全树消费方（nexus 侧若有引用需同步）。
