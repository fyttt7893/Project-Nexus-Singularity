// T3-E 行为化深化：extends Inventory；result=槽2 真实读写。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface GrindstoneInventory extends org.bukkit.inventory.Inventory {

    default org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.GrindstoneInventory.getContents", "getContents()");
        return org.bukkit.inventory.Inventory.super.getContents();
    }

    default void setResult(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.GrindstoneInventory.setResult", "setResult(org.bukkit.inventory.ItemStack)");
        org.bukkit.inventory.Inventory.super.setItem(2, p0);
    }
}
