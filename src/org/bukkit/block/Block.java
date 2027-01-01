package org.bukkit.block;

import java.util.Collections;

import nexus.runtime.BehaviorProbe;
import org.bukkit.Location;
import org.bukkit.Material;

/** org.bukkit.block.Block（内核 API 面 + R3-7 SlimeFun 重型面全量落位）。 */
public interface Block {

    Material getType();

    Location getLocation();

    default void setType(Material type) {
        BehaviorProbe.record("org.bukkit.block.Block.setType", "setType(Material)");
    }

    default void setType(Material type, boolean applyPhysics) {
        BehaviorProbe.record("org.bukkit.block.Block.setType", "setType(Material,boolean)");
        setType(type);
    }

    default org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.block.Block.getWorld", "getWorld()");
        return null;
    }

    default int getX() {
        BehaviorProbe.record("org.bukkit.block.Block.getX", "getX()");
        return 0;
    }

    default int getY() {
        BehaviorProbe.record("org.bukkit.block.Block.getY", "getY()");
        return 0;
    }

    default int getZ() {
        BehaviorProbe.record("org.bukkit.block.Block.getZ", "getZ()");
        return 0;
    }

    default Block getRelative(int modX, int modY, int modZ) {
        BehaviorProbe.record("org.bukkit.block.Block.getRelative", "getRelative(int,int,int)");
        return null;
    }

    default Block getRelative(BlockFace face) {
        BehaviorProbe.record("org.bukkit.block.Block.getRelative", "getRelative(BlockFace)");
        return face == null ? null : getRelative(face.getModX(), face.getModY(), face.getModZ());
    }

    default org.bukkit.Chunk getChunk() {
        BehaviorProbe.record("org.bukkit.block.Block.getChunk", "getChunk()");
        return null;
    }

    default org.bukkit.block.data.BlockData getBlockData() {
        BehaviorProbe.record("org.bukkit.block.Block.getBlockData", "getBlockData()");
        return null;
    }

    default void setBlockData(org.bukkit.block.data.BlockData data) {
        BehaviorProbe.record("org.bukkit.block.Block.setBlockData", "setBlockData(BlockData)");
    }

    default void setBlockData(org.bukkit.block.data.BlockData data, boolean applyPhysics) {
        BehaviorProbe.record("org.bukkit.block.Block.setBlockData",
                "setBlockData(BlockData,boolean)");
        setBlockData(data);
    }

    default BlockState getState() {
        BehaviorProbe.record("org.bukkit.block.Block.getState", "getState()");
        return null;
    }

    default BlockState getState(boolean useSnapshot) {
        BehaviorProbe.record("org.bukkit.block.Block.getState", "getState(boolean)");
        return getState();
    }

    default Biome getBiome() {
        BehaviorProbe.record("org.bukkit.block.Block.getBiome", "getBiome()");
        return null;
    }

    default boolean isEmpty() {
        BehaviorProbe.record("org.bukkit.block.Block.isEmpty", "isEmpty()");
        return false;
    }

    default boolean isLiquid() {
        BehaviorProbe.record("org.bukkit.block.Block.isLiquid", "isLiquid()");
        return false;
    }

    default boolean isPassable() {
        BehaviorProbe.record("org.bukkit.block.Block.isPassable", "isPassable()");
        return false;
    }

    default byte getLightFromSky() {
        BehaviorProbe.record("org.bukkit.block.Block.getLightFromSky", "getLightFromSky()");
        return 15;
    }

    default java.util.Collection<org.bukkit.inventory.ItemStack> getDrops() {
        BehaviorProbe.record("org.bukkit.block.Block.getDrops", "getDrops()");
        return Collections.emptyList();
    }

    default java.util.Collection<org.bukkit.inventory.ItemStack> getDrops(
            org.bukkit.inventory.ItemStack tool) {
        BehaviorProbe.record("org.bukkit.block.Block.getDrops", "getDrops(ItemStack)");
        return Collections.emptyList();
    }

    default boolean breakNaturally() {
        BehaviorProbe.record("org.bukkit.block.Block.breakNaturally", "breakNaturally()");
        return false;
    }

    default boolean breakNaturally(org.bukkit.inventory.ItemStack tool) {
        BehaviorProbe.record("org.bukkit.block.Block.breakNaturally",
                "breakNaturally(ItemStack)");
        return false;
    }

    default boolean applyBoneMeal(BlockFace face) {
        BehaviorProbe.record("org.bukkit.block.Block.applyBoneMeal", "applyBoneMeal(BlockFace)");
        return false;
    }
}
