package net.neoforged.neoforge.event.server;

import net.neoforged.bus.api.Event;

/**
 * NeoForge ServerAboutToStartEvent（内核 API 面：与 Forge 命名空间同构镜像，
 * mod 按编译目标消费各自面）。
 */
public final class ServerAboutToStartEvent extends Event {

    private final Object server;

    public ServerAboutToStartEvent(Object server) {
        this.server = server;
    }

    public Object getServer() {
        return server;
    }
}
