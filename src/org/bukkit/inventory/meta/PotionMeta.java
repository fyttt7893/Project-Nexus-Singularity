// T3-E 行为化深化：extends ItemMeta；custom effects 真实 List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class PotionMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.potion.PotionData __nexus_basePotionData;
    private org.bukkit.potion.PotionType __nexus_basePotionType;
    private org.bukkit.Color __nexus_color;
    private final java.util.List __nexus_customEffects = new java.util.ArrayList();

    public boolean addCustomEffect(org.bukkit.potion.PotionEffect p0, boolean p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.addCustomEffect", "addCustomEffect(org.bukkit.potion.PotionEffect,boolean)");
        if (p0 == null) {
            return false;
        }
        if (p1 && __nexus_customEffects.contains(p0)) {
            __nexus_customEffects.remove(p0);
        }
        if (!__nexus_customEffects.contains(p0)) {
            __nexus_customEffects.add(p0);
        }
        return true;
    }

    public boolean clearCustomEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.clearCustomEffects", "clearCustomEffects()");
        boolean had = !__nexus_customEffects.isEmpty();
        __nexus_customEffects.clear();
        return had;
    }

    public org.bukkit.potion.PotionData getBasePotionData() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.getBasePotionData", "getBasePotionData()");
        return __nexus_basePotionData;
    }

    public org.bukkit.potion.PotionType getBasePotionType() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.getBasePotionType", "getBasePotionType()");
        return __nexus_basePotionType;
    }

    public org.bukkit.Color getColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.getColor", "getColor()");
        return __nexus_color;
    }

    public java.util.List getCustomEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.getCustomEffects", "getCustomEffects()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_customEffects));
    }

    public boolean hasBasePotionType() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.hasBasePotionType", "hasBasePotionType()");
        return __nexus_basePotionType != null || __nexus_basePotionData != null;
    }

    public boolean hasColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.hasColor", "hasColor()");
        return __nexus_color != null;
    }

    public boolean hasCustomEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.hasCustomEffects", "hasCustomEffects()");
        return !__nexus_customEffects.isEmpty();
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (__nexus_basePotionData != null) {
            m.put("potion-type", __nexus_basePotionData);
        }
        if (__nexus_basePotionType != null) {
            m.put("base-potion-type", __nexus_basePotionType);
        }
        if (__nexus_color != null) {
            m.put("custom-color", __nexus_color);
        }
        if (!__nexus_customEffects.isEmpty()) {
            m.put("custom-effects", new java.util.ArrayList(__nexus_customEffects));
        }
        return m;
    }

    public void setBasePotionData(org.bukkit.potion.PotionData p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.setBasePotionData", "setBasePotionData(org.bukkit.potion.PotionData)");
        __nexus_basePotionData = p0;
    }

    public void setBasePotionType(org.bukkit.potion.PotionType p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.setBasePotionType", "setBasePotionType(org.bukkit.potion.PotionType)");
        __nexus_basePotionType = p0;
    }

    public void setColor(org.bukkit.Color p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.setColor", "setColor(org.bukkit.Color)");
        __nexus_color = p0;
    }

    public void setDisplayName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.PotionMeta.setDisplayName", "setDisplayName(java.lang.String)");
        super.setDisplayName(p0);
    }
}
