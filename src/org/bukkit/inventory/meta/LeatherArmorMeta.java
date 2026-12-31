// T3-E 行为化深化：extends ItemMeta；serialize 返回真实状态 Map。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class LeatherArmorMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.Color __nexus_color;

    public org.bukkit.Color getColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.LeatherArmorMeta.getColor", "getColor()");
        return __nexus_color;
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.LeatherArmorMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (__nexus_color != null) {
            m.put("color", __nexus_color);
        }
        return m;
    }

    public void setColor(org.bukkit.Color p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.LeatherArmorMeta.setColor", "setColor(org.bukkit.Color)");
        __nexus_color = p0;
    }

    public boolean hasColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.LeatherArmorMeta.hasColor", "hasColor()");
        return __nexus_color != null;
    }
}
