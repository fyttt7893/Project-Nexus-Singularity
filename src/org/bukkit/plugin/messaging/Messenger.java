package org.bukkit.plugin.messaging;

import org.bukkit.plugin.Plugin;

/** 插件消息通道（ServerRedirect 等插件注册 BungeeCord 通道）。 */
public interface Messenger {

    void registerOutgoingPluginChannel(Plugin plugin, String channel);

    PluginMessageListenerRegistration registerIncomingPluginChannel(Plugin plugin, String channel, PluginMessageListener listener);

    void unregisterOutgoingPluginChannel(Plugin plugin, String channel);

    void unregisterIncomingPluginChannel(Plugin plugin, String channel);

    boolean isOutgoingChannelRegistered(Plugin plugin, String channel);

    boolean isIncomingChannelRegistered(Plugin plugin, String channel);

    void dispatchIncomingMessage(org.bukkit.entity.Player source, String channel, byte[] message);

    java.util.Set<String> getOutgoingChannels();

    java.util.Set<String> getIncomingChannels();
}
