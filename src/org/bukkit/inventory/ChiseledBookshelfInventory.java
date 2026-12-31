// T3-E 行为化深化：extends Inventory（继承真实槽位行为）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface ChiseledBookshelfInventory extends org.bukkit.inventory.Inventory {

    default org.bukkit.inventory.ItemStack getItem(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.ChiseledBookshelfInventory.getItem", "getItem(int)");
        return org.bukkit.inventory.Inventory.super.getItem(p0);
    }
}
