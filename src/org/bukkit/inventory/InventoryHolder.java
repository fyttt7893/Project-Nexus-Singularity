// R3-7 重构：InventoryHolder 收敛为真实 Bukkit API 形态（仅 getInventory 契约）。
// 历史生成版的“extends Entity, Player + 全量实体默认方法面”造成与 R3-7 Entity/
// Player 真实接口面的菱形冲突（同一签名双默认体不兼容），按真实 API 形状收敛：
// 唯一成员 getInventory 为默认方法，经嵌套登记表返回每持有者稳定真容器
//（Inventory.__NexusSlots 槽位真存储——非探针假值）。BlockState/HumanEntity 等
// 既有子型自持的同名覆盖不受影响。
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface InventoryHolder {

    /** 每持有者稳定容器登记表（WeakHashMap——持有者回收即释放）。 */
    final class __NexusHolderInventories {
        private static final java.util.Map<InventoryHolder, Inventory> REG =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static Inventory of(InventoryHolder holder) {
            Inventory inv = REG.get(holder);
            if (inv == null) {
                inv = new Inventory() {
                };
                REG.put(holder, inv);
            }
            return inv;
        }
    }

    default Inventory getInventory() {
        BehaviorProbe.record("org.bukkit.inventory.InventoryHolder.getInventory",
                "getInventory()");
        return __NexusHolderInventories.of(this);
    }
}
