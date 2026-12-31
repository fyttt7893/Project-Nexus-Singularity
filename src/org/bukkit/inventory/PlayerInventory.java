// T3-E 行为化深化：extends Inventory；玩家 41 槽真实布局（0-35 储物/36-39 盔甲/
// 40 副手）+ held slot 真实存取，槽位读写复用 Inventory 嵌套注册表。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface PlayerInventory extends org.bukkit.inventory.Inventory {

    final class __NexusPlayer {
        private static final java.util.Map HELD =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap());

        private static int heldSlot(PlayerInventory inv) {
            Object v = HELD.get(inv);
            return v instanceof Integer ? ((Integer) v).intValue() : 0;
        }
    }

    default java.util.HashMap addItem(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.addItem", "addItem(org.bukkit.inventory.ItemStack[])");
        return org.bukkit.inventory.Inventory.super.addItem(p0);
    }

    default java.util.HashMap all(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.all", "all(org.bukkit.Material)");
        java.util.HashMap found = new java.util.HashMap();
        for (int i = 0; i < getSize(); i++) {
            org.bukkit.inventory.ItemStack s = getItem(i);
            if (s != null && s.getType() == p0) {
                found.put(Integer.valueOf(i), s);
            }
        }
        return found;
    }

    default void clear() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.clear", "clear()");
        org.bukkit.inventory.Inventory.super.clear();
    }

    default void clear(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.clear", "clear(int)");
        setItem(p0, null);
    }

    default boolean contains(org.bukkit.Material p0, int p1) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.contains", "contains(org.bukkit.Material,int)");
        int count = 0;
        for (int i = 0; i < getSize(); i++) {
            org.bukkit.inventory.ItemStack s = getItem(i);
            if (s != null && s.getType() == p0) {
                count += s.getAmount();
            }
        }
        return count >= p1;
    }

    default org.bukkit.inventory.ItemStack[] getArmorContents() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getArmorContents", "getArmorContents()");
        return new org.bukkit.inventory.ItemStack[]{
                getItem(36), getItem(37), getItem(38), getItem(39)
        };
    }

    default org.bukkit.inventory.ItemStack getBoots() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getBoots", "getBoots()");
        return getItem(36);
    }

    default org.bukkit.inventory.ItemStack getChestplate() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getChestplate", "getChestplate()");
        return getItem(38);
    }

    default org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getContents", "getContents()");
        return org.bukkit.inventory.Inventory.super.getContents();
    }

    default int getHeldItemSlot() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getHeldItemSlot", "getHeldItemSlot()");
        return __NexusPlayer.heldSlot(this);
    }

    default org.bukkit.inventory.ItemStack getHelmet() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getHelmet", "getHelmet()");
        return getItem(39);
    }

    default org.bukkit.inventory.ItemStack getItem(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getItem", "getItem(int)");
        return org.bukkit.inventory.Inventory.super.getItem(p0);
    }

    default org.bukkit.inventory.ItemStack getItem(org.bukkit.inventory.EquipmentSlot p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getItem", "getItem(org.bukkit.inventory.EquipmentSlot)");
        if (p0 == null) {
            return null;
        }
        switch (p0) {
            case HAND:
                return getItemInMainHand();
            case OFF_HAND:
                return getItem(40);
            case FEET:
                return getItem(36);
            case LEGS:
                return getItem(37);
            case CHEST:
                return getItem(38);
            case HEAD:
                return getItem(39);
            default:
                return null;
        }
    }

    default org.bukkit.inventory.ItemStack getItemInHand() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getItemInHand", "getItemInHand()");
        return getItemInMainHand();
    }

    default org.bukkit.inventory.ItemStack getItemInMainHand() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getItemInMainHand", "getItemInMainHand()");
        return getItem(getHeldItemSlot());
    }

    default org.bukkit.inventory.ItemStack getItemInOffHand() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getItemInOffHand", "getItemInOffHand()");
        return getItem(40);
    }

    default org.bukkit.inventory.ItemStack getLeggings() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getLeggings", "getLeggings()");
        return getItem(37);
    }

    default int getSize() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getSize", "getSize()");
        return 41;
    }

    default org.bukkit.inventory.ItemStack[] getStorageContents() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.getStorageContents", "getStorageContents()");
        org.bukkit.inventory.ItemStack[] out = new org.bukkit.inventory.ItemStack[36];
        for (int i = 0; i < 36; i++) {
            out[i] = getItem(i);
        }
        return out;
    }

    default void remove(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.remove", "remove(org.bukkit.inventory.ItemStack)");
        if (p0 == null) {
            return;
        }
        for (int i = 0; i < getSize(); i++) {
            org.bukkit.inventory.ItemStack s = getItem(i);
            if (s != null && s.isSimilar(p0)) {
                setItem(i, null);
            }
        }
    }

    default java.util.HashMap removeItem(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.removeItem", "removeItem(org.bukkit.inventory.ItemStack[])");
        return org.bukkit.inventory.Inventory.super.removeItem(p0);
    }

    default void setArmorContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setArmorContents", "setArmorContents(org.bukkit.inventory.ItemStack[])");
        setBoots(p0 != null && p0.length > 0 ? p0[0] : null);
        setLeggings(p0 != null && p0.length > 1 ? p0[1] : null);
        setChestplate(p0 != null && p0.length > 2 ? p0[2] : null);
        setHelmet(p0 != null && p0.length > 3 ? p0[3] : null);
    }

    default void setBoots(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setBoots", "setBoots(org.bukkit.inventory.ItemStack)");
        setItem(36, p0);
    }

    default void setChestplate(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setChestplate", "setChestplate(org.bukkit.inventory.ItemStack)");
        setItem(38, p0);
    }

    default void setContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setContents", "setContents(org.bukkit.inventory.ItemStack[])");
        org.bukkit.inventory.Inventory.super.setContents(p0);
    }

    default void setExtraContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setExtraContents", "setExtraContents(org.bukkit.inventory.ItemStack[])");
        setItem(40, p0 == null || p0.length == 0 ? null : p0[0]);
    }

    default void setHeldItemSlot(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setHeldItemSlot", "setHeldItemSlot(int)");
        __NexusPlayer.HELD.put(this, Integer.valueOf(Math.max(0, Math.min(8, p0))));
    }

    default void setHelmet(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setHelmet", "setHelmet(org.bukkit.inventory.ItemStack)");
        setItem(39, p0);
    }

    default void setItem(int p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setItem", "setItem(int,org.bukkit.inventory.ItemStack)");
        org.bukkit.inventory.Inventory.super.setItem(p0, p1);
    }

    default void setItem(org.bukkit.inventory.EquipmentSlot p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setItem", "setItem(org.bukkit.inventory.EquipmentSlot,org.bukkit.inventory.ItemStack)");
        if (p0 == null) {
            return;
        }
        switch (p0) {
            case HAND:
                setItemInMainHand(p1);
                break;
            case OFF_HAND:
                setItem(40, p1);
                break;
            case FEET:
                setItem(36, p1);
                break;
            case LEGS:
                setItem(37, p1);
                break;
            case CHEST:
                setItem(38, p1);
                break;
            case HEAD:
                setItem(39, p1);
                break;
            default:
                break;
        }
    }

    default void setItemInHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setItemInHand", "setItemInHand(org.bukkit.inventory.ItemStack)");
        setItemInMainHand(p0);
    }

    default void setItemInMainHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setItemInMainHand", "setItemInMainHand(org.bukkit.inventory.ItemStack)");
        setItem(getHeldItemSlot(), p0);
    }

    default void setItemInOffHand(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setItemInOffHand", "setItemInOffHand(org.bukkit.inventory.ItemStack)");
        setItem(40, p0);
    }

    default void setLeggings(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setLeggings", "setLeggings(org.bukkit.inventory.ItemStack)");
        setItem(37, p0);
    }

    default void setStorageContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.setStorageContents", "setStorageContents(org.bukkit.inventory.ItemStack[])");
        for (int i = 0; i < 36; i++) {
            setItem(i, p0 != null && i < p0.length ? p0[i] : null);
        }
    }

    default java.util.Spliterator spliterator() {
        BehaviorProbe.record("org.bukkit.inventory.PlayerInventory.spliterator", "spliterator()");
        return java.util.Spliterators.spliterator(getContents(), java.util.Spliterator.ORDERED);
    }
}
