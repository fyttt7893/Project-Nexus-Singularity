// T3-E 行为化深化：extends ItemMeta；trim 真实存取 + hasTrim 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class ArmorMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.inventory.meta.trim.ArmorTrim __nexus_trim;

    public org.bukkit.inventory.meta.trim.ArmorTrim getTrim() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ArmorMeta.getTrim", "getTrim()");
        return __nexus_trim;
    }

    public boolean hasTrim() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ArmorMeta.hasTrim", "hasTrim()");
        return __nexus_trim != null;
    }

    public void setTrim(org.bukkit.inventory.meta.trim.ArmorTrim p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ArmorMeta.setTrim", "setTrim(org.bukkit.inventory.meta.trim.ArmorTrim)");
        __nexus_trim = p0;
    }
}
