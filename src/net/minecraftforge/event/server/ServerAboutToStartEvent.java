package net.minecraftforge.event.server;

import net.minecraftforge.eventbus.api.Event;

/**
 * ServerAboutToStartEvent（内核 API 面：宿主 DedicatedServer 捕获后投递）。
 */
public final class ServerAboutToStartEvent extends Event {

    private final Object server;

    public ServerAboutToStartEvent(Object server) {
        this.server = server;
    }

    /** V9.5：JEI 生命周期处理器真实签名（Object 导致 NSMD 描述符失配）。 */
    public net.minecraft.server.MinecraftServer getServer() {
        return (net.minecraft.server.MinecraftServer) server;
    }
}
