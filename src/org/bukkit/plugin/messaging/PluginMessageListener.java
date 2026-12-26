package org.bukkit.plugin.messaging;

import org.bukkit.plugin.Plugin;

@FunctionalInterface
public interface PluginMessageListener {

    void onPluginMessageReceived(String channel, org.bukkit.entity.Player player, byte[] message);
}
