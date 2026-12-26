package org.bukkit.event.world;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * WorldInitEvent（内核 Bukkit API 面；Chunky 1.3/1.4 onEnable 注册的真实事件形态，
 * Round 1 v4 真实案例：NoClassDefFoundError org/bukkit/event/world/WorldInitEvent）。
 */
public final class WorldInitEvent extends Event {

    private static final HandlerList handlerList = new HandlerList();

    private final Object world;

    public WorldInitEvent(Object world) {
        this.world = world;
    }

    public Object getWorld() {
        return world;
    }

    @Override
    public HandlerList getHandlers() {
        return handlerList;
    }
}
