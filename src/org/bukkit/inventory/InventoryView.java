// T3-E 行为化深化：槽位 Map 真实读写 + title/cursor 字段，countSlots 真实派生。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class InventoryView {
    private org.bukkit.inventory.ItemStack __nexus_cursor;
    private java.lang.String __nexus_title;
    private final java.util.Map __nexus_slots = new java.util.TreeMap();

    public InventoryView() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.<init>", "<init>()");
    }

    public void close() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.close", "close()");
        __nexus_slots.clear();
    }

    public int convertSlot(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.convertSlot", "convertSlot(int)");
        if (p0 < 0) {
            return p0;
        }
        if (p0 < countSlots()) {
            return p0;
        }
        return p0 - countSlots() + 9;
    }

    public int countSlots() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.countSlots", "countSlots()");
        if (__nexus_slots.isEmpty()) {
            return 0;
        }
        int max = 0;
        for (java.util.Iterator it = __nexus_slots.keySet().iterator(); it.hasNext(); ) {
            int idx = ((Integer) it.next()).intValue();
            if (idx > max) {
                max = idx;
            }
        }
        return max + 1;
    }

    public org.bukkit.inventory.Inventory getBottomInventory() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getBottomInventory", "getBottomInventory()");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.Inventory.class);
    }

    public org.bukkit.inventory.ItemStack getCursor() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getCursor", "getCursor()");
        return __nexus_cursor;
    }

    public org.bukkit.inventory.Inventory getInventory(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getInventory", "getInventory(int)");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.Inventory.class);
    }

    public org.bukkit.inventory.ItemStack getItem(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getItem", "getItem(int)");
        return (org.bukkit.inventory.ItemStack) __nexus_slots.get(Integer.valueOf(p0));
    }

    public org.bukkit.entity.HumanEntity getPlayer() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getPlayer", "getPlayer()");
        return BehaviorProbe.typedDefault(org.bukkit.entity.HumanEntity.class);
    }

    public java.lang.String getTitle() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getTitle", "getTitle()");
        return __nexus_title;
    }

    public org.bukkit.inventory.Inventory getTopInventory() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getTopInventory", "getTopInventory()");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.Inventory.class);
    }

    public org.bukkit.event.inventory.InventoryType getType() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.getType", "getType()");
        return BehaviorProbe.typedDefault(org.bukkit.event.inventory.InventoryType.class);
    }

    public void setCursor(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.setCursor", "setCursor(org.bukkit.inventory.ItemStack)");
        __nexus_cursor = p0;
    }

    public void setItem(int p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.setItem", "setItem(int,org.bukkit.inventory.ItemStack)");
        if (p1 == null) {
            __nexus_slots.remove(Integer.valueOf(p0));
        } else {
            __nexus_slots.put(Integer.valueOf(p0), p1);
        }
    }

    public void setTitle(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.InventoryView.setTitle", "setTitle(java.lang.String)");
        __nexus_title = p0;
    }
}
