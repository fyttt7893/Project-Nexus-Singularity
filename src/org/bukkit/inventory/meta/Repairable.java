// T3-E 行为化深化：extends ItemMeta；repairCost 真实存取（已有字段保留语义）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class Repairable extends org.bukkit.inventory.meta.ItemMeta {
    private int __nexus_repairCost;

    public int getRepairCost() {
        BehaviorProbe.record("org.bukkit.inventory.meta.Repairable.getRepairCost", "getRepairCost()");
        return __nexus_repairCost;
    }

    public void setRepairCost(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.Repairable.setRepairCost", "setRepairCost(int)");
        __nexus_repairCost = p0;
    }

    public boolean hasRepairCost() {
        BehaviorProbe.record("org.bukkit.inventory.meta.Repairable.hasRepairCost", "hasRepairCost()");
        return __nexus_repairCost > 0;
    }
}
