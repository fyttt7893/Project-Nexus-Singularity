// T3-E 行为化深化：extends Inventory；result=槽3 真实读取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface SmithingInventory extends org.bukkit.inventory.Inventory {

    default org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.SmithingInventory.getContents", "getContents()");
        return org.bukkit.inventory.Inventory.super.getContents();
    }

    default org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.SmithingInventory.getResult", "getResult()");
        return org.bukkit.inventory.Inventory.super.getItem(3);
    }
}
