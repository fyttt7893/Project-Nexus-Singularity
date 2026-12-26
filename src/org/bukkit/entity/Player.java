package org.bukkit.entity;

import java.util.UUID;

import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

/** Bukkit Player 抽象（跨宿主版本经 HostBridge 映射驱动实现）。 */
public interface Player extends CommandSender {

    String getDisplayName();

    void setDisplayName(String name);

    boolean isOnline();

    UUID getUniqueId();

    boolean hasPlayedBefore();

    void sendPluginMessage(Plugin source, String channel, byte[] message);

    /** Spigot 扩展面（Chunky 引用；bungeecord-chat 组件面不在内核内）。 */
    class Spigot {
    }
}
