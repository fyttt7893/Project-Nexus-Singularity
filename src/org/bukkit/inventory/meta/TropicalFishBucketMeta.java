// T3-E 行为化深化：extends ItemMeta；三组颜色/纹样真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class TropicalFishBucketMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.DyeColor __nexus_bodyColor;
    private org.bukkit.entity.TropicalFish$Pattern __nexus_pattern;
    private org.bukkit.DyeColor __nexus_patternColor;

    public org.bukkit.DyeColor getBodyColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.getBodyColor", "getBodyColor()");
        return __nexus_bodyColor;
    }

    public org.bukkit.entity.TropicalFish$Pattern getPattern() {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.getPattern", "getPattern()");
        return __nexus_pattern;
    }

    public org.bukkit.DyeColor getPatternColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.getPatternColor", "getPatternColor()");
        return __nexus_patternColor;
    }

    public boolean hasVariant() {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.hasVariant", "hasVariant()");
        return __nexus_bodyColor != null || __nexus_pattern != null || __nexus_patternColor != null;
    }

    public void setBodyColor(org.bukkit.DyeColor p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.setBodyColor", "setBodyColor(org.bukkit.DyeColor)");
        __nexus_bodyColor = p0;
    }

    public void setPattern(org.bukkit.entity.TropicalFish$Pattern p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.setPattern", "setPattern(org.bukkit.entity.TropicalFish$Pattern)");
        __nexus_pattern = p0;
    }

    public void setPatternColor(org.bukkit.DyeColor p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.TropicalFishBucketMeta.setPatternColor", "setPatternColor(org.bukkit.DyeColor)");
        __nexus_patternColor = p0;
    }
}
