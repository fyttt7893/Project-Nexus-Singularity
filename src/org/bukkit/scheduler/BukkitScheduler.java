package org.bukkit.scheduler;

import org.bukkit.plugin.Plugin;

/** Bukkit 调度器（R-04 三铁律：runTask 永不阻塞调用方；无锁任务泵；带看门狗）。 */
public interface BukkitScheduler {

    BukkitTask runTask(Plugin plugin, Runnable task);

    BukkitTask runTaskLater(Plugin plugin, Runnable task, long delayTicks);

    /** V9.4：LuckPerms 真实调用（缺失导致 NoSuchMethodError）。 */
    int scheduleSyncDelayedTask(Plugin plugin, Runnable task);

    int scheduleSyncDelayedTask(Plugin plugin, Runnable task, long delayTicks);

    BukkitTask runTaskTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks);

    BukkitTask runTaskAsynchronously(Plugin plugin, Runnable task);

    BukkitTask runTaskLaterAsynchronously(Plugin plugin, Runnable task, long delayTicks);

    void cancelTasks(Plugin plugin);

    void cancelTask(int taskId);

    boolean isQueued(int taskId);

    boolean isCurrentlyRunning(int taskId);
}
