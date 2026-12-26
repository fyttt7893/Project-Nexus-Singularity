package net.minecraftforge.event.server;

import net.minecraftforge.eventbus.api.Event;

/**
 * ServerStartingEvent（内核 API 面：宿主 DedicatedServer 捕获后投递）。
 */
public final class ServerStartingEvent extends Event {

    private final Object server;

    public ServerStartingEvent(Object server) {
        this.server = server;
    }

    public Object getServer() {
        return server;
    }
}
