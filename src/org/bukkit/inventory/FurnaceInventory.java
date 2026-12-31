// T3-E 行为化深化：implements Inventory；smelting=槽0、result=槽2 真实读取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class FurnaceInventory implements org.bukkit.inventory.Inventory {

    public FurnaceInventory() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.<init>", "<init>()");
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.getResult", "getResult()");
        return getItem(2);
    }

    public org.bukkit.inventory.ItemStack getSmelting() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.getSmelting", "getSmelting()");
        return getItem(0);
    }

    public void setSmelting(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.setSmelting", "setSmelting(org.bukkit.inventory.ItemStack)");
        setItem(0, p0);
    }

    public void setFuel(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.setFuel", "setFuel(org.bukkit.inventory.ItemStack)");
        setItem(1, p0);
    }

    public org.bukkit.inventory.ItemStack getFuel() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceInventory.getFuel", "getFuel()");
        return getItem(1);
    }
}
