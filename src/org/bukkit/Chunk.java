package org.bukkit;

/**
 * org.bukkit.Chunk（内核 API 面，热修复 #10：Chunky BukkitWorld 真实引用）。
 */
public interface Chunk {

    int getX();

    int getZ();

    World getWorld();
}
