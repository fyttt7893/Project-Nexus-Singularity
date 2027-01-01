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

    /** 热修复 #21（Round 5：Chunky 真实调用）。 */
    org.bukkit.plugin.ServicesManager getServicesManager();
}
