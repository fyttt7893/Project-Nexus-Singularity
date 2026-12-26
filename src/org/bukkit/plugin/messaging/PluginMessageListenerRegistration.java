package org.bukkit.plugin.messaging;

import org.bukkit.plugin.Plugin;

/** 注册凭据（真实语义：通道登记）。 */
public final class PluginMessageListenerRegistration {

    private final Plugin plugin;
    private final String channel;
    private final PluginMessageListener listener;

    public PluginMessageListenerRegistration(Plugin plugin, String channel, PluginMessageListener listener) {
        this.plugin = plugin;
        this.channel = channel;
        this.listener = listener;
    }

    public Plugin getPlugin() {
        return plugin;
    }

    public String getChannel() {
        return channel;
    }

    public PluginMessageListener getListener() {
        return listener;
    }
}
