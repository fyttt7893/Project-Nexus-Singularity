// T3-E 行为化深化：extends ItemMeta；patterns 真实 List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BannerMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.DyeColor __nexus_baseColor;
    private final java.util.List __nexus_patterns = new java.util.ArrayList();

    public void addPattern(org.bukkit.block.banner.Pattern p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.addPattern", "addPattern(org.bukkit.block.banner.Pattern)");
        if (p0 != null) {
            __nexus_patterns.add(p0);
        }
    }

    public org.bukkit.DyeColor getBaseColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.getBaseColor", "getBaseColor()");
        return __nexus_baseColor;
    }

    public java.util.List getPatterns() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.getPatterns", "getPatterns()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_patterns));
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (__nexus_baseColor != null) {
            m.put("base-color", __nexus_baseColor);
        }
        if (!__nexus_patterns.isEmpty()) {
            m.put("patterns", new java.util.ArrayList(__nexus_patterns));
        }
        return m;
    }

    public void setBaseColor(org.bukkit.DyeColor p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.setBaseColor", "setBaseColor(org.bukkit.DyeColor)");
        __nexus_baseColor = p0;
    }

    public void setPatterns(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.setPatterns", "setPatterns(java.util.List)");
        __nexus_patterns.clear();
        if (p0 != null) {
            __nexus_patterns.addAll(p0);
        }
    }

    public int numberOfPatterns() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.numberOfPatterns", "numberOfPatterns()");
        return __nexus_patterns.size();
    }

    public void removePattern(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BannerMeta.removePattern", "removePattern(int)");
        if (p0 >= 0 && p0 < __nexus_patterns.size()) {
            __nexus_patterns.remove(p0);
        }
    }
}
