// T3-E 行为化深化：extends ItemMeta；lodestone 真实字段 + hasLodestone 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class CompassMeta extends org.bukkit.inventory.meta.ItemMeta {
    private boolean __nexus_lodestoneTracked;
    private org.bukkit.Location __nexus_lodestone;

    public boolean hasLodestone() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CompassMeta.hasLodestone", "hasLodestone()");
        return __nexus_lodestone != null;
    }

    public boolean isLodestoneTracked() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CompassMeta.isLodestoneTracked", "isLodestoneTracked()");
        return __nexus_lodestoneTracked;
    }

    public void setLodestoneTracked(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.CompassMeta.setLodestoneTracked", "setLodestoneTracked(boolean)");
        __nexus_lodestoneTracked = p0;
    }

    public org.bukkit.Location getLodestone() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CompassMeta.getLodestone", "getLodestone()");
        return __nexus_lodestone;
    }

    public void setLodestone(org.bukkit.Location p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.CompassMeta.setLodestone", "setLodestone(org.bukkit.Location)");
        __nexus_lodestone = p0;
    }
}
