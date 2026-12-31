// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public enum EquipmentSlot {
    BODY,
    CHEST,
    FEET,
    HAND,
    HEAD,
    LEGS,
    OFF_HAND,
    SADDLE;


    public org.bukkit.inventory.EquipmentSlotGroup getGroup() {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlot.getGroup", "getGroup()");
        switch (this) {
            case HAND:
                return org.bukkit.inventory.EquipmentSlotGroup.MAINHAND;
            case OFF_HAND:
                return org.bukkit.inventory.EquipmentSlotGroup.OFFHAND;
            case HEAD:
                return org.bukkit.inventory.EquipmentSlotGroup.HEAD;
            case CHEST:
                return org.bukkit.inventory.EquipmentSlotGroup.CHEST;
            case LEGS:
                return org.bukkit.inventory.EquipmentSlotGroup.LEGS;
            case FEET:
                return org.bukkit.inventory.EquipmentSlotGroup.FEET;
            case BODY:
                return org.bukkit.inventory.EquipmentSlotGroup.BODY;
            case SADDLE:
                return org.bukkit.inventory.EquipmentSlotGroup.SADDLE;
            default:
                return org.bukkit.inventory.EquipmentSlotGroup.ANY;
        }
    }
}
