// T3-E 行为化深化：嵌套状态舱按实例挂弱引用注册表；装备槽/掉落概率真实键值读写。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface EntityEquipment {

    final class __NexusEquip {
        private static final java.util.Map SLOTS =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap());
        private static final java.util.Map CHANCES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap());

        private static java.util.Map slots(EntityEquipment eq) {
            java.util.Map m = (java.util.Map) SLOTS.get(eq);
            if (m == null) {
                m = new java.util.HashMap();
                SLOTS.put(eq, m);
            }
            return m;
        }

        private static java.util.Map chances(EntityEquipment eq) {
            java.util.Map m = (java.util.Map) CHANCES.get(eq);
            if (m == null) {
                m = new java.util.HashMap();
                CHANCES.put(eq, m);
            }
            return m;
        }

        private static void setChance(EntityEquipment eq, org.bukkit.inventory.EquipmentSlot slot, float chance) {
            if (slot != null) {
                chances(eq).put(slot, Float.valueOf(chance));
            }
        }
    }

    default void clear() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.clear", "clear()");
        __NexusEquip.slots(this).clear();
    }

    default org.bukkit.inventory.ItemStack[] getArmorContents() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getArmorContents", "getArmorContents()");
        return new org.bukkit.inventory.ItemStack[]{
                getItem(org.bukkit.inventory.EquipmentSlot.FEET),
                getItem(org.bukkit.inventory.EquipmentSlot.LEGS),
                getItem(org.bukkit.inventory.EquipmentSlot.CHEST),
                getItem(org.bukkit.inventory.EquipmentSlot.HEAD)
        };
    }

    default org.bukkit.inventory.ItemStack getBoots() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getBoots", "getBoots()");
        return getItem(org.bukkit.inventory.EquipmentSlot.FEET);
    }

    default org.bukkit.inventory.ItemStack getChestplate() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getChestplate", "getChestplate()");
        return getItem(org.bukkit.inventory.EquipmentSlot.CHEST);
    }

    default org.bukkit.inventory.ItemStack getHelmet() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getHelmet", "getHelmet()");
        return getItem(org.bukkit.inventory.EquipmentSlot.HEAD);
    }

    default org.bukkit.entity.Entity getHolder() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getHolder", "getHolder()");
        return BehaviorProbe.typedDefault(org.bukkit.entity.Entity.class);
    }

    default org.bukkit.inventory.ItemStack getItem(org.bukkit.inventory.EquipmentSlot p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getItem", "getItem(org.bukkit.inventory.EquipmentSlot)");
        if (p0 == null) {
            return null;
        }
        return (org.bukkit.inventory.ItemStack) __NexusEquip.slots(this).get(p0);
    }

    default org.bukkit.inventory.ItemStack getItemInMainHand() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getItemInMainHand", "getItemInMainHand()");
        return getItem(org.bukkit.inventory.EquipmentSlot.HAND);
    }

    default org.bukkit.inventory.ItemStack getItemInOffHand() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getItemInOffHand", "getItemInOffHand()");
        return getItem(org.bukkit.inventory.EquipmentSlot.OFF_HAND);
    }

    default org.bukkit.inventory.ItemStack getLeggings() {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.getLeggings", "getLeggings()");
        return getItem(org.bukkit.inventory.EquipmentSlot.LEGS);
    }

    default void setArmorContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setArmorContents", "setArmorContents(org.bukkit.inventory.ItemStack[])");
        setItem(org.bukkit.inventory.EquipmentSlot.FEET, p0 != null && p0.length > 0 ? p0[0] : null);
        setItem(org.bukkit.inventory.EquipmentSlot.LEGS, p0 != null && p0.length > 1 ? p0[1] : null);
        setItem(org.bukkit.inventory.EquipmentSlot.CHEST, p0 != null && p0.length > 2 ? p0[2] : null);
        setItem(org.bukkit.inventory.EquipmentSlot.HEAD, p0 != null && p0.length > 3 ? p0[3] : null);
    }

    default void setBoots(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setBoots", "setBoots(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.FEET, p0);
    }

    default void setBootsDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setBootsDropChance", "setBootsDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.FEET, p0);
    }

    default void setChestplate(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setChestplate", "setChestplate(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.CHEST, p0);
    }

    default void setChestplateDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setChestplateDropChance", "setChestplateDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.CHEST, p0);
    }

    default void setHelmet(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setHelmet", "setHelmet(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.HEAD, p0);
    }

    default void setHelmetDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setHelmetDropChance", "setHelmetDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.HEAD, p0);
    }

    default void setItem(org.bukkit.inventory.EquipmentSlot p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItem", "setItem(org.bukkit.inventory.EquipmentSlot,org.bukkit.inventory.ItemStack)");
        java.util.Map slots = __NexusEquip.slots(this);
        if (p0 == null) {
            return;
        }
        if (p1 == null) {
            slots.remove(p0);
        } else {
            slots.put(p0, p1);
        }
    }

    default void setItemInHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInHand", "setItemInHand(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.HAND, p0);
    }

    default void setItemInHandDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInHandDropChance", "setItemInHandDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.HAND, p0);
    }

    default void setItemInMainHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInMainHand", "setItemInMainHand(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.HAND, p0);
    }

    default void setItemInMainHandDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInMainHandDropChance", "setItemInMainHandDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.HAND, p0);
    }

    default void setItemInOffHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInOffHand", "setItemInOffHand(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.OFF_HAND, p0);
    }

    default void setItemInOffHandDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setItemInOffHandDropChance", "setItemInOffHandDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.OFF_HAND, p0);
    }

    default void setLeggings(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setLeggings", "setLeggings(org.bukkit.inventory.ItemStack)");
        setItem(org.bukkit.inventory.EquipmentSlot.LEGS, p0);
    }

    default void setLeggingsDropChance(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.EntityEquipment.setLeggingsDropChance", "setLeggingsDropChance(float)");
        __NexusEquip.setChance(this, org.bukkit.inventory.EquipmentSlot.LEGS, p0);
    }
}
