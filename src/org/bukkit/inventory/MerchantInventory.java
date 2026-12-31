// T3-E 行为化深化：implements Inventory；selectedRecipe 真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class MerchantInventory implements org.bukkit.inventory.Inventory {
    private org.bukkit.inventory.Merchant __nexus_merchant;
    private org.bukkit.inventory.MerchantRecipe __nexus_selectedRecipe;

    public MerchantInventory() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantInventory.<init>", "<init>()");
    }

    public org.bukkit.inventory.Merchant getMerchant() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantInventory.getMerchant", "getMerchant()");
        return __nexus_merchant;
    }

    public org.bukkit.inventory.MerchantRecipe getSelectedRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantInventory.getSelectedRecipe", "getSelectedRecipe()");
        return __nexus_selectedRecipe;
    }

    public void setMerchant(org.bukkit.inventory.Merchant p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantInventory.setMerchant", "setMerchant(org.bukkit.inventory.Merchant)");
        __nexus_merchant = p0;
    }

    public void setSelectedRecipe(org.bukkit.inventory.MerchantRecipe p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantInventory.setSelectedRecipe", "setSelectedRecipe(org.bukkit.inventory.MerchantRecipe)");
        __nexus_selectedRecipe = p0;
    }
}
