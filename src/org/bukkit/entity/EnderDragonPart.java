// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.EnderDragonPart
// 引用面：worldedit-bukkit×2（2j 类级引用——龙碰撞分段）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 末影龙分段实体（头/颈/尾碰撞部件）。真实 API：EnderDragonPart extends
 * ComplexEntityPart；受击伤害值为自有面。
 */
public class EnderDragonPart extends org.bukkit.entity.ComplexEntityPart {
    private float __nexus_damage;

    public float getDamage() {
        BehaviorProbe.record("org.bukkit.entity.EnderDragonPart.getDamage", "getDamage()");
        return __nexus_damage;
    }

    public void setDamage(float p0) {
        BehaviorProbe.record("org.bukkit.entity.EnderDragonPart.setDamage", "setDamage(float)");
        __nexus_damage = p0;
    }

    @Override
    public org.bukkit.entity.EnderDragon getParent() {
        BehaviorProbe.record("org.bukkit.entity.EnderDragonPart.getParent", "getParent()");
        return null;
    }
}
