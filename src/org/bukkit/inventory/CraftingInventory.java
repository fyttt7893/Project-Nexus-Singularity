// T3-E 行为化深化：implements Inventory；matrix=槽0-8 真实读写，result 真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class CraftingInventory implements org.bukkit.inventory.Inventory {
    private org.bukkit.inventory.ItemStack __nexus_result;

    public CraftingInventory() {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.<init>", "<init>()");
    }

    public org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.getContents", "getContents()");
        org.bukkit.inventory.ItemStack[] matrix = getMatrix();
        org.bukkit.inventory.ItemStack[] all = new org.bukkit.inventory.ItemStack[matrix.length + 1];
        all[0] = __nexus_result;
        for (int i = 0; i < matrix.length; i++) {
            all[i + 1] = matrix[i];
        }
        return all;
    }

    public org.bukkit.inventory.ItemStack[] getMatrix() {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.getMatrix", "getMatrix()");
        org.bukkit.inventory.ItemStack[] out = new org.bukkit.inventory.ItemStack[9];
        for (int i = 0; i < 9; i++) {
            out[i] = getItem(i);
        }
        return out;
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.getResult", "getResult()");
        return __nexus_result;
    }

    public void setResult(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.setResult", "setResult(org.bukkit.inventory.ItemStack)");
        __nexus_result = p0;
    }

    public void setMatrix(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.CraftingInventory.setMatrix", "setMatrix(org.bukkit.inventory.ItemStack[])");
        for (int i = 0; i < 9; i++) {
            setItem(i, p0 != null && i < p0.length ? p0[i] : null);
        }
    }
}
