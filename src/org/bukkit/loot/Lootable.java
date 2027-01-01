// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.loot.Lootable
// 引用面：CoreProtect-CE（成员级：invokeinterface Lootable.getLootTable()LootTable）。
package org.bukkit.loot;

import nexus.runtime.BehaviorProbe;

/**
 * 可持有战利品表的对象面。真实 API：interface Lootable——四成员真实签名。
 * 成员级证据为 InterfaceMethodref（invokeinterface）——保持接口形态，default
 * 方法承载行为探针（getLootTable null 语义）。
 */
public interface Lootable {

    /** 当前战利品表；查找失败语义：无宿主注册时返回 null。 */
    default org.bukkit.loot.LootTable getLootTable() {
        BehaviorProbe.record("org.bukkit.loot.Lootable.getLootTable", "getLootTable()");
        return null;
    }

    default void setLootTable(org.bukkit.loot.LootTable p0) {
        BehaviorProbe.record("org.bukkit.loot.Lootable.setLootTable",
                "setLootTable(LootTable)");
    }

    default void setLootTable(org.bukkit.loot.LootTable p0, long p1) {
        BehaviorProbe.record("org.bukkit.loot.Lootable.setLootTable",
                "setLootTable(LootTable,long)");
    }

    /** 战利品随机种子；无状态层，默认 0（留痕调用事实）。 */
    default long getSeed() {
        BehaviorProbe.record("org.bukkit.loot.Lootable.getSeed", "getSeed()");
        return 0L;
    }

    default void setSeed(long p0) {
        BehaviorProbe.record("org.bukkit.loot.Lootable.setSeed", "setSeed(long)");
    }
}
