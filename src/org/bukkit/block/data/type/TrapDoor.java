// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.block.data.type.TrapDoor
// 引用面：worldedit-bukkit（3 refs——活板门开关面）。
package org.bukkit.block.data.type;

import nexus.runtime.BehaviorProbe;

/**
 * 活板门方块数据。真实 API：TrapDoor extends Bisected, Directional, Openable,
 * Powerable, Waterlogged——五维状态面为自有。
 */
public class TrapDoor extends org.bukkit.block.data.BlockData {
    private org.bukkit.block.BlockFace __nexus_facing;
    private org.bukkit.block.data.Bisected$Half __nexus_half;
    private boolean __nexus_open;
    private boolean __nexus_powered;
    private boolean __nexus_waterlogged;

    public org.bukkit.block.BlockFace getFacing() {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.getFacing", "getFacing()");
        return __nexus_facing;
    }

    public void setFacing(org.bukkit.block.BlockFace p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.setFacing",
                "setFacing(BlockFace)");
        __nexus_facing = p0;
    }

    public org.bukkit.block.data.Bisected$Half getHalf() {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.getHalf", "getHalf()");
        return __nexus_half;
    }

    public void setHalf(org.bukkit.block.data.Bisected$Half p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.setHalf",
                "setHalf(Bisected$Half)");
        __nexus_half = p0;
    }

    public boolean isOpen() {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.isOpen", "isOpen()");
        return __nexus_open;
    }

    public void setOpen(boolean p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.setOpen", "setOpen(boolean)");
        __nexus_open = p0;
    }

    public boolean isPowered() {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.isPowered", "isPowered()");
        return __nexus_powered;
    }

    public void setPowered(boolean p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.setPowered",
                "setPowered(boolean)");
        __nexus_powered = p0;
    }

    public boolean isWaterlogged() {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.isWaterlogged",
                "isWaterlogged()");
        return __nexus_waterlogged;
    }

    public void setWaterlogged(boolean p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.TrapDoor.setWaterlogged",
                "setWaterlogged(boolean)");
        __nexus_waterlogged = p0;
    }
}
