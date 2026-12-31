// T3-E 行为化深化：extends Inventory；saddle=槽0 真实读写。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface AbstractHorseInventory extends org.bukkit.inventory.Inventory {

    default org.bukkit.inventory.ItemStack getItem(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.AbstractHorseInventory.getItem", "getItem(int)");
        return org.bukkit.inventory.Inventory.super.getItem(p0);
    }

    default org.bukkit.inventory.ItemStack getSaddle() {
        BehaviorProbe.record("org.bukkit.inventory.AbstractHorseInventory.getSaddle", "getSaddle()");
        return org.bukkit.inventory.Inventory.super.getItem(0);
    }

    default org.bukkit.inventory.ItemStack[] getStorageContents() {
        BehaviorProbe.record("org.bukkit.inventory.AbstractHorseInventory.getStorageContents", "getStorageContents()");
        return org.bukkit.inventory.Inventory.super.getStorageContents();
    }

    default void setSaddle(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.AbstractHorseInventory.setSaddle", "setSaddle(org.bukkit.inventory.ItemStack)");
        org.bukkit.inventory.Inventory.super.setItem(0, p0);
    }
}
