package org.bukkit.event;

/** 可取消事件标记接口（真实 API：ServerRedirect / legacyfreecam 引用面所需）。 */
public interface Cancellable {

    boolean isCancelled();

    void setCancelled(boolean cancel);
}
