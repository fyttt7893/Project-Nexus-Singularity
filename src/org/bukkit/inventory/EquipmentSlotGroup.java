// T3-E 行为化深化：真实常量实例（getfield 非空）+ 名称/判定/查询真实行为。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class EquipmentSlotGroup {
    public static final org.bukkit.inventory.EquipmentSlotGroup ANY = new org.bukkit.inventory.EquipmentSlotGroup("ANY");
    public static final org.bukkit.inventory.EquipmentSlotGroup MAINHAND = new org.bukkit.inventory.EquipmentSlotGroup("MAINHAND");
    public static final org.bukkit.inventory.EquipmentSlotGroup OFFHAND = new org.bukkit.inventory.EquipmentSlotGroup("OFFHAND");
    public static final org.bukkit.inventory.EquipmentSlotGroup HAND = new org.bukkit.inventory.EquipmentSlotGroup("HAND");
    public static final org.bukkit.inventory.EquipmentSlotGroup ARMOR = new org.bukkit.inventory.EquipmentSlotGroup("ARMOR");
    public static final org.bukkit.inventory.EquipmentSlotGroup HEAD = new org.bukkit.inventory.EquipmentSlotGroup("HEAD");
    public static final org.bukkit.inventory.EquipmentSlotGroup CHEST = new org.bukkit.inventory.EquipmentSlotGroup("CHEST");
    public static final org.bukkit.inventory.EquipmentSlotGroup LEGS = new org.bukkit.inventory.EquipmentSlotGroup("LEGS");
    public static final org.bukkit.inventory.EquipmentSlotGroup FEET = new org.bukkit.inventory.EquipmentSlotGroup("FEET");
    public static final org.bukkit.inventory.EquipmentSlotGroup BODY = new org.bukkit.inventory.EquipmentSlotGroup("BODY");
    public static final org.bukkit.inventory.EquipmentSlotGroup SADDLE = new org.bukkit.inventory.EquipmentSlotGroup("SADDLE");

    private final java.lang.String __nexus_name;

    private EquipmentSlotGroup(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlotGroup.<init>", "<init>(java.lang.String)");
        __nexus_name = name;
    }

    public java.lang.String toString() {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlotGroup.toString", "toString()");
        return __nexus_name == null ? "ANY" : __nexus_name.toLowerCase(java.util.Locale.ROOT);
    }

    public java.lang.String getTranslationKey() {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlotGroup.getTranslationKey", "getTranslationKey()");
        return "equipment.slot.group." + toString();
    }

    public static org.bukkit.inventory.EquipmentSlotGroup getByName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlotGroup.getByName", "getByName(java.lang.String)");
        if (p0 == null) {
            return null;
        }
        org.bukkit.inventory.EquipmentSlotGroup[] all = {
                ANY, MAINHAND, OFFHAND, HAND, ARMOR, HEAD, CHEST, LEGS, FEET, BODY, SADDLE
        };
        for (int i = 0; i < all.length; i++) {
            if (all[i].toString().equalsIgnoreCase(p0)) {
                return all[i];
            }
        }
        return null;
    }

    public boolean test(org.bukkit.inventory.EquipmentSlot p0) {
        BehaviorProbe.record("org.bukkit.inventory.EquipmentSlotGroup.test", "test(org.bukkit.inventory.EquipmentSlot)");
        if (p0 == null) {
            return false;
        }
        if (this == ANY || this == ARMOR) {
            return true;
        }
        if (this == HAND) {
            return p0 == org.bukkit.inventory.EquipmentSlot.HAND || p0 == org.bukkit.inventory.EquipmentSlot.OFF_HAND;
        }
        return p0.getGroup() == this;
    }
}
