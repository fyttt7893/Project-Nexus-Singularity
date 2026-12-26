package org.bukkit.plugin;

import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.Listener;

/**
 * Bukkit EventExecutor（内核 API 面，真实 Bukkit API 契约）：
 * 事件执行器（LuckPerms BukkitAudiencesImpl 真实调用——v5 Round 1 真实 CNFE）。
 */
@FunctionalInterface
public interface EventExecutor {

    void execute(Listener listener, Event event) throws EventException;
}
