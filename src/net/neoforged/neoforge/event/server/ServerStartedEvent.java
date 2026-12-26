package net.neoforged.neoforge.event.server;

import net.neoforged.bus.api.Event;

/**
 * NeoForge ServerStartedEvent（内核 API 面：与 Forge 命名空间同构镜像）。
 */
public final class ServerStartedEvent extends Event {

    private final Object server;

    public ServerStartedEvent(Object server) {
        this.server = server;
    }

    public Object getServer() {
        return server;
    }
}
