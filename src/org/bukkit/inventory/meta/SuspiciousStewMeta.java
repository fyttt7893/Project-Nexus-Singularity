// T3-E 行为化深化：extends ItemMeta；custom effects 真实 List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class SuspiciousStewMeta extends org.bukkit.inventory.meta.ItemMeta {
    private final java.util.List __nexus_customEffects = new java.util.ArrayList();

    public boolean addCustomEffect(org.bukkit.potion.PotionEffect p0, boolean p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SuspiciousStewMeta.addCustomEffect", "addCustomEffect(org.bukkit.potion.PotionEffect,boolean)");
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
        BehaviorProbe.record("org.bukkit.inventory.meta.SuspiciousStewMeta.clearCustomEffects", "clearCustomEffects()");
        boolean had = !__nexus_customEffects.isEmpty();
        __nexus_customEffects.clear();
        return had;
    }

    public boolean hasCustomEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SuspiciousStewMeta.hasCustomEffects", "hasCustomEffects()");
        return !__nexus_customEffects.isEmpty();
    }

    public java.util.List getCustomEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SuspiciousStewMeta.getCustomEffects", "getCustomEffects()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_customEffects));
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SuspiciousStewMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (!__nexus_customEffects.isEmpty()) {
            m.put("effects", new java.util.ArrayList(__nexus_customEffects));
        }
        return m;
    }
}
