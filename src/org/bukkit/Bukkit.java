package org.bukkit;

import java.util.logging.Logger;

import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.World;

/** Bukkit 静态门面（转发到当前 Server 实例）。 */
public final class Bukkit {

    private static Server server;

    private Bukkit() {
    }

    public static void setServer(Server s) {
        if (server != null && s != null) {
            throw new UnsupportedOperationException("Cannot redefine server implementation");
        }
        server = s;
    }

    public static Server getServer() {
        return server;
    }

    public static String getName() {
        return server.getName();
    }

    public static String getVersion() {
        return server.getVersion();
    }

    public static String getBukkitVersion() {
        return server.getBukkitVersion();
    }

    public static Logger getLogger() {
        return server.getLogger();
    }

    public static PluginManager getPluginManager() {
        return server.getPluginManager();
    }

    public static BukkitScheduler getScheduler() {
        return server.getScheduler();
    }

    public static Messenger getMessenger() {
        return server.getMessenger();
    }

    public static java.util.Collection<? extends Player> getOnlinePlayers() {
        return server.getOnlinePlayers();
    }

    public static Player getPlayer(String name) {
        return server.getPlayer(name);
    }

    public static Player getPlayer(java.util.UUID uuid) {
        return server.getPlayer(uuid);
    }

    public static ConsoleCommandSender getConsoleSender() {
        return server.getConsoleSender();
    }

    public static int broadcastMessage(String message) {
        return server.broadcastMessage(message);
    }

    public static java.util.List<World> getWorlds() {
        return server.getWorlds();
    }
}
