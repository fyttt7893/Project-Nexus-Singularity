// R6-12 继承链归一联动：LivingEntity 已定形为接口（extends Entity, Damageable），
// 本类 class 形态改 implements（真实 API：interface ArmorStand extends LivingEntity，
// 桩面保留 class 实现形态承载 per-instance 真状态）。
// 剔除历史生成版 Player 伪面覆盖（getDisplayName/isOnline/hasPermission 等——
// LivingEntity 已不携带，池内 ArmorStand 型接收面零证据）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

public class ArmorStand implements org.bukkit.entity.LivingEntity, org.bukkit.entity.Entity {
    private boolean __nexus_visible;

    public org.bukkit.inventory.EntityEquipment getEquipment() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getEquipment", "getEquipment()");
        return null;
    }

    public double getHealth() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getHealth", "getHealth()");
        return 0.0d;
    }

    public boolean isVisible() {
        return __nexus_visible;
    }

    public void setArms(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.setArms", "setArms(boolean)");
    }

    public void setBasePlate(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.setBasePlate", "setBasePlate(boolean)");
    }

    public void setMarker(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.setMarker", "setMarker(boolean)");
    }

    public void setVisible(boolean p0) {
        __nexus_visible = p0;
    }

    @Override
    public org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getLocation", "getLocation()");
        return null;
    }

    @Override
    public org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getWorld", "getWorld()");
        return null;
    }

    @Override
    public java.util.UUID getUniqueId() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getUniqueId", "getUniqueId()");
        return null;
    }

    @Override
    public String getName() {
        BehaviorProbe.record("org.bukkit.entity.ArmorStand.getName", "getName()");
        return null;
    }
}
