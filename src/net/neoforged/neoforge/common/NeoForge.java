package net.neoforged.neoforge.common;

import net.neoforged.bus.api.EventBus;

/** NeoForge 全局游戏事件总线（内核 API 面）。 */
public final class NeoForge {

    public static final net.neoforged.bus.api.IEventBus EVENT_BUS = new EventBus("neoforge.EVENT_BUS");

    private NeoForge() {
    }
}
