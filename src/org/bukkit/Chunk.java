package org.bukkit;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.Chunk（内核 API 面 + R3-7 SlimeFun 重型面）。
 */
public interface Chunk {

    int getX();

    int getZ();

    World getWorld();

    default org.bukkit.block.Block getBlock(int x, int y, int z) {
        BehaviorProbe.record("org.bukkit.Chunk.getBlock", "getBlock(int,int,int)");
        return null;
    }

    default org.bukkit.entity.Entity[] getEntities() {
        BehaviorProbe.record("org.bukkit.Chunk.getEntities", "getEntities()");
        return new org.bukkit.entity.Entity[0];
    }

    default boolean isLoaded() {
        BehaviorProbe.record("org.bukkit.Chunk.isLoaded", "isLoaded()");
        return false;
    }
}
