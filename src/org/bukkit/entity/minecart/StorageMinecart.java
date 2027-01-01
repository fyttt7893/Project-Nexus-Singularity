// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.minecart.StorageMinecart
// 引用面：EssentialsX（类级引用——储物矿车判定）。
package org.bukkit.entity.minecart;

/**
 * 储物矿车。真实 API：StorageMinecart extends Minecart implements
 * InventoryHolder, Lootable——getInventory 经 InventoryHolder 默认登记表返回
 * 每持有者稳定容器；Lootable 默认面承载（getLootTable null 语义）。
 */
public class StorageMinecart extends org.bukkit.entity.Minecart
        implements org.bukkit.inventory.InventoryHolder, org.bukkit.loot.Lootable {
}
