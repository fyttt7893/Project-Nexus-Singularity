// T3-E 行为化深化：implements AbstractHorseInventory（继承真实槽位行为）；decor 真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class LlamaInventory implements org.bukkit.inventory.AbstractHorseInventory {
    private org.bukkit.inventory.ItemStack __nexus_decor;

    public LlamaInventory() {
        BehaviorProbe.record("org.bukkit.inventory.LlamaInventory.<init>", "<init>()");
    }

    public org.bukkit.inventory.ItemStack getDecor() {
        BehaviorProbe.record("org.bukkit.inventory.LlamaInventory.getDecor", "getDecor()");
        return __nexus_decor;
    }

    public void setDecor(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.LlamaInventory.setDecor", "setDecor(org.bukkit.inventory.ItemStack)");
        __nexus_decor = p0;
    }
}
