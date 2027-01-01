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
}
