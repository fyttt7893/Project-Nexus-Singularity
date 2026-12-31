// T3-E 行为化深化：外层 ItemMeta 回指，setUnbreakable 真实落字段。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class ItemMeta$Spigot {
    private final org.bukkit.inventory.meta.ItemMeta __nexus_outer;

    public ItemMeta$Spigot() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta$Spigot.<init>", "<init>()");
        __nexus_outer = null;
    }

    ItemMeta$Spigot(org.bukkit.inventory.meta.ItemMeta outer) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta$Spigot.<init>", "<init>(org.bukkit.inventory.meta.ItemMeta)");
        __nexus_outer = outer;
    }

    public void setUnbreakable(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta$Spigot.setUnbreakable", "setUnbreakable(boolean)");
        if (__nexus_outer != null) {
            __nexus_outer.setUnbreakable(p0);
        }
    }
}
