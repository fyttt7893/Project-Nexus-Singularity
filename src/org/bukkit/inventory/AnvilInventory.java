// T3-E 行为化深化：extends Inventory（继承真实槽位行为）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface AnvilInventory extends org.bukkit.inventory.Inventory {

    default org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.AnvilInventory.getContents", "getContents()");
        return org.bukkit.inventory.Inventory.super.getContents();
    }

    default int getSize() {
        BehaviorProbe.record("org.bukkit.inventory.AnvilInventory.getSize", "getSize()");
        return org.bukkit.inventory.Inventory.super.getSize();
    }

    default org.bukkit.event.inventory.InventoryType getType() {
        BehaviorProbe.record("org.bukkit.inventory.AnvilInventory.getType", "getType()");
        return org.bukkit.event.inventory.InventoryType.ANVIL;
    }
}
