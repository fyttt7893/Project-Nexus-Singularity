// T3-E 行为化深化：构造器落字段，material/pattern 真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta.trim;

import nexus.runtime.BehaviorProbe;

public class ArmorTrim {
    private org.bukkit.inventory.meta.trim.TrimMaterial __nexus_material;
    private org.bukkit.inventory.meta.trim.TrimPattern __nexus_pattern;

    public ArmorTrim(org.bukkit.inventory.meta.trim.TrimMaterial p0, org.bukkit.inventory.meta.trim.TrimPattern p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.trim.ArmorTrim.<init>", "<init>(org.bukkit.inventory.meta.trim.TrimMaterial,org.bukkit.inventory.meta.trim.TrimPattern)");
        __nexus_material = p0;
        __nexus_pattern = p1;
    }

    public ArmorTrim() {
        BehaviorProbe.record("org.bukkit.inventory.meta.trim.ArmorTrim.<init>", "<init>()");
    }

    public org.bukkit.inventory.meta.trim.TrimMaterial getMaterial() {
        BehaviorProbe.record("org.bukkit.inventory.meta.trim.ArmorTrim.getMaterial", "getMaterial()");
        return __nexus_material;
    }

    public org.bukkit.inventory.meta.trim.TrimPattern getPattern() {
        BehaviorProbe.record("org.bukkit.inventory.meta.trim.ArmorTrim.getPattern", "getPattern()");
        return __nexus_pattern;
    }
}
