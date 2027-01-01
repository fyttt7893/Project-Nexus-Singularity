package org.bukkit;

import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.World;

/**
 * Bukkit API 内核（NexusLoader BukkitKernel）。
 *
 * 提供真实 org.bukkit.* 运行时：vanilla 宿主 JVM 内加载 Bukkit 插件
 * （跨版本：插件编译期 API 与宿主版本完全解耦，本内核即稳定 API 层）。
 * 实现的每个成员均由池内真实插件的字节码引用面驱动（scripts/scan_bukkit_refs.sh）。
 */
public interface Server {

    String getName();

    String getVersion();

    /** v5：真实 Bukkit API 面（LuckPerms BukkitAudiencesImpl 真实调用，v4 轮 NSME）。 */
    ConsoleCommandSender getConsoleSender();

    /** V9.2：WorldEdit CommandRegistration 真实调用（getHelpMap 缺失根因）。 */
    default org.bukkit.help.HelpMap getHelpMap() {
        return new org.bukkit.help.HelpMap() {
        };
    }

    String getBukkitVersion();

    Logger getLogger();

    PluginManager getPluginManager();

    /** v6：真实 Bukkit 面（LuckPerms BukkitConnectionListener.<init> 真实调用，v6 冒烟 NSME）。 */
    boolean getOnlineMode();

    BukkitScheduler getScheduler();

    Messenger getMessenger();

    Collection<? extends Player> getOnlinePlayers();

    Player getPlayer(String name);

    Player getPlayer(UUID uuid);

    java.util.List<World> getWorlds();

    int broadcastMessage(String message);

    // ==================== R3-7：SlimeFun 重型引用面 ====================

    default org.bukkit.inventory.ItemFactory getItemFactory() {
        return new org.bukkit.inventory.ItemFactory();
    }

    /** R6-12 继承链归一：OfflinePlayer 已定形为接口（纯查找语义——同 R3 集成模式）。 */
    default org.bukkit.OfflinePlayer getOfflinePlayer(UUID id) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOfflinePlayer",
                "getOfflinePlayer(java.util.UUID)");
        // 查找语义：隔离桩无玩家档案注册表，未命中返 null（Bukkit API 契约；
        // OfflinePlayer 为接口不可实例化，历史 new 已按查找语义收敛）
        return null;
    }

    /** R7-12 回归新发现（bukkit_gap_report.md §4 之外：LuckPerms LPBukkitBootstrap
     *  + 池内 8 jar 引用面）：真实 Bukkit 面——按名取离线玩家（真实 API 已
     *  deprecated 但仍在全池引用面，描述符 (Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;）。 */
    @Deprecated
    default org.bukkit.OfflinePlayer getOfflinePlayer(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOfflinePlayer",
                "getOfflinePlayer(java.lang.String)");
        // 查找语义：隔离桩无玩家档案注册表，未命中返 null（与 UUID 形同构）
        return null;
    }

    default org.bukkit.entity.Entity getEntity(UUID uuid) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getEntity",
                "getEntity(java.util.UUID)");
        // 查找语义：隔离桩无实体注册表，未命中返 null（Bukkit API 契约）
        return null;
    }

    default String getUpdateFolder() {
        return "update";
    }

    default int getMaxChainedNeighborUpdates() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getMaxChainedNeighborUpdates",
                "getMaxChainedNeighborUpdates()");
        // Spigot 默认值 1000000（server.properties 默认）
        return 1000000;
    }

    default java.util.Iterator<org.bukkit.inventory.Recipe> recipeIterator() {
        return java.util.Collections.emptyIterator();
    }

    default org.bukkit.profile.PlayerProfile createPlayerProfile(UUID uniqueId, String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.createPlayerProfile",
                "createPlayerProfile(java.util.UUID,java.lang.String)");
        // 桩环境无 Mojang profile 服务，返 null（调用方按可选语义处理）
        return null;
    }

    default org.bukkit.command.PluginCommand getPluginCommand(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getPluginCommand",
                "getPluginCommand(java.lang.String)");
        // 查找语义：按名取插件命令，桩无注册表未命中返 null
        return null;
    }


    /** 热修复 #21（Round 5：Chunky 真实调用）。 */
    org.bukkit.plugin.ServicesManager getServicesManager();

    // ==================== R7-12：LuckPerms P2 server/Folia 杂项（bukkit_gap_report.md §4-17~22） ====================

    /** R7-12：真实 Bukkit 面——实体选择器求值（#17，BukkitCommandExecutor）。 */
    default java.util.List<org.bukkit.entity.Entity> selectEntities(
            org.bukkit.command.CommandSender sender, String selector) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.selectEntities",
                "selectEntities(CommandSender,String)");
        // 隔离桩无选择器引擎：无命中（空集语义，调用方按空列表处理）
        return new java.util.ArrayList<>(0);
    }

    /** R7-12：真实 Bukkit 面——精确名取在线玩家（#18，LuckPermsVaultPermission）。 */
    default org.bukkit.entity.Player getPlayerExact(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getPlayerExact",
                "getPlayerExact(String)");
        // 查找语义：无玩家注册表面未命中返 null（与 getPlayer 同构）
        return null;
    }

    /** R7-12：真实 Bukkit 面——命令行派发（#19，BukkitSenderFactory）。 */
    default boolean dispatchCommand(org.bukkit.command.CommandSender sender, String commandLine)
            throws org.bukkit.command.CommandException {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.dispatchCommand",
                "dispatchCommand(CommandSender,String)");
        // 隔离桩无命令派发面：未派发（false，调用方按失败处理）
        return false;
    }

    /** R7-12：真实 Bukkit 面——当前线程是否主服务器线程
     *  （#20，LuckPermsVaultPermission/FoliaSchedulerAdapter）。 */
    default boolean isPrimaryThread() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.isPrimaryThread",
                "isPrimaryThread()");
        // 隔离桩单线程驱动：恒为主线程（无区域化多线程面）
        return true;
    }

    /** R7-12：Folia 面（真实 API 为 @ApiStatus.Experimental，按引用证据定形）——
     *  全局区调度器（#21，FoliaSchedulerAdapter；目标接口已在树）。 */
    default io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getGlobalRegionScheduler",
                "getGlobalRegionScheduler()");
        // 接口全 default 成员：匿名承载（无全局区状态面）
        return new io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler() {
        };
    }

    /** R7-12：Folia 面（真实 API 为 @ApiStatus.Experimental，按引用证据定形）——
     *  区域调度器（#22，FoliaSchedulerAdapter；目标接口已在树）。 */
    default io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getRegionScheduler",
                "getRegionScheduler()");
        return new io.papermc.paper.threadedregions.scheduler.RegionScheduler() {
        };
    }

    // ==================== R8-3：P0 permissions 运行时族补齐（bukkit_gap_report.md §4-11） ====================

    /** R8-3（P0 #11）：真实 Bukkit 面——OP 集合（描述符
     *  {@code ()Ljava/util/Set;}，元素 OfflinePlayer；LuckPerms LPBukkitPlugin
     *  performFinalSetup 真实调用，performFinalSetup 链 v9.5-R2 之后的下一级缺口）。
     *  javap 证据（luckperms-bukkit.jarinjar LPBukkitPlugin 常量池）：
     *  // Method org/bukkit/Server.getOperators:()Ljava/util/Set; */
    default java.util.Set<org.bukkit.OfflinePlayer> getOperators() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOperators",
                "getOperators()");
        // 查找语义：隔离桩无 op 状态注册表，空集（LuckPerms 按集合遍历处理）
        return new java.util.HashSet<>();
    }
}
