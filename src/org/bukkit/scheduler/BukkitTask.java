package org.bukkit.scheduler;

public interface BukkitTask {

    int getTaskId();

    org.bukkit.plugin.Plugin getOwner();

    void cancel();
}
