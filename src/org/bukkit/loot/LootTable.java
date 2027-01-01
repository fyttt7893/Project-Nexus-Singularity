// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.loot.LootTable
// 引用面：CoreProtect-CE（类级引用——Lootable.getLootTable 返回类型面）。
package org.bukkit.loot;

import nexus.runtime.BehaviorProbe;

/**
 * 战利品表。真实 API：interface LootTable——getKey 为唯一轻量自有面
 * （populateLoot/fillInventory 依赖 LootContext，不在缺口面，缺省略）。
 * 接口 default 方法承载行为探针。
 */
public interface LootTable {

    /** 战利品表标识；查找失败语义：无注册表宿主时返回 null。 */
    default org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.loot.LootTable.getKey", "getKey()");
        return null;
    }
}
