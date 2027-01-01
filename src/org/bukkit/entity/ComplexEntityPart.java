// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.ComplexEntityPart
// 引用面：worldedit-bukkit×3（3j 类级引用——龙分段实体判定）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 复合实体分段。真实 API：ComplexEntityPart extends Entity；getParent 唯一自有面，
 * 查找失败语义：无宿主龙对象可挂接时返回 null。
 */
public class ComplexEntityPart implements org.bukkit.entity.Entity {

    /** 所属复合实体（末影龙）；桩面无宿主，返回 null（调用方按可空处理）。 */
    public org.bukkit.entity.EnderDragon getParent() {
        BehaviorProbe.record("org.bukkit.entity.ComplexEntityPart.getParent", "getParent()");
        return null;
    }

    @Override
    public org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.entity.ComplexEntityPart.getLocation", "getLocation()");
        return null;
    }

    @Override
    public org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.entity.ComplexEntityPart.getWorld", "getWorld()");
        return null;
    }

    @Override
    public java.util.UUID getUniqueId() {
        BehaviorProbe.record("org.bukkit.entity.ComplexEntityPart.getUniqueId", "getUniqueId()");
        return null;
    }

    @Override
    public String getName() {
        BehaviorProbe.record("org.bukkit.entity.ComplexEntityPart.getName", "getName()");
        return null;
    }
}
