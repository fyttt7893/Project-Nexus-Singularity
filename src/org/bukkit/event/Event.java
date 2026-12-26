package org.bukkit.event;

/**
 * Bukkit 事件模型（真实签名）。
 */
public abstract class Event {

    private final boolean async;

    protected Event() {
        this(false);
    }

    protected Event(boolean async) {
        this.async = async;
    }

    public abstract HandlerList getHandlers();

    public boolean isAsynchronous() {
        return async;
    }

    public String getEventName() {
        return getClass().getSimpleName();
    }

    /** 真实 Bukkit API 面：事件三态结果（InventoryClickEvent 等消费；v5 手写面补全）。 */
    public enum Result {
        DEFAULT, ALLOW, DENY
    }
}
