// T3-E 行为化深化：extends AbstractHorseInventory；armor=槽1 真实读写。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface HorseInventory extends org.bukkit.inventory.AbstractHorseInventory {

    default org.bukkit.inventory.ItemStack getArmor() {
        BehaviorProbe.record("org.bukkit.inventory.HorseInventory.getArmor", "getArmor()");
        return getItem(1);
    }

    default org.bukkit.inventory.ItemStack getSaddle() {
        BehaviorProbe.record("org.bukkit.inventory.HorseInventory.getSaddle", "getSaddle()");
        return getItem(0);
    }

    default void setArmor(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.HorseInventory.setArmor", "setArmor(org.bukkit.inventory.ItemStack)");
        setItem(1, p0);
    }

    default void setSaddle(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.HorseInventory.setSaddle", "setSaddle(org.bukkit.inventory.ItemStack)");
        setItem(0, p0);
    }
}
