package org.bukkit.event.player;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * PlayerTeleportEvent（内核 Bukkit API 面；Chunky 1.4 注册的真实事件形态）。
 */
public class PlayerTeleportEvent extends Event implements Cancellable {

    /** 真实 Bukkit 的 TeleportCause 枚举（子集形态与语义一致）。 */
    public enum TeleportCause {
        COMMAND, ENDER_PEARL, END_PORTAL, NETHER_PORTAL, PLUGIN, SPECTATE, UNKNOWN, EXIT_BED, DISMOUNT
    }

    private static final HandlerList handlerList = new HandlerList();

    private final Object player;
    private boolean cancelled;

    public PlayerTeleportEvent(Object player, Object from, Object to, TeleportCause cause) {
        this.player = player;
    }

    public Object getPlayer() {
        return player;
    }

    public TeleportCause getCause() {
        return TeleportCause.UNKNOWN;
    }

    @Override
    public HandlerList getHandlers() {
        return handlerList;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }
}
