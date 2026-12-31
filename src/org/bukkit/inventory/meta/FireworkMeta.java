// T3-E 行为化深化：extends ItemMeta；effects 真实 List 存取、clear/hasEffects 真实语义。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class FireworkMeta extends org.bukkit.inventory.meta.ItemMeta {
    private java.lang.String __nexus_displayName;
    private int __nexus_power;
    private final java.util.List __nexus_effects = new java.util.ArrayList();

    public void addEffect(org.bukkit.FireworkEffect p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.addEffect", "addEffect(org.bukkit.FireworkEffect)");
        if (p0 != null) {
            __nexus_effects.add(p0);
        }
    }

    public void addEffects(org.bukkit.FireworkEffect[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.addEffects", "addEffects(org.bukkit.FireworkEffect[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                if (p0[i] != null) {
                    __nexus_effects.add(p0[i]);
                }
            }
        }
    }

    public void clearEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.clearEffects", "clearEffects()");
        __nexus_effects.clear();
    }

    public java.util.List getEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.getEffects", "getEffects()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_effects));
    }

    public java.lang.String getDisplayName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.getDisplayName", "getDisplayName()");
        if (__nexus_displayName != null) {
            return __nexus_displayName;
        }
        return super.getDisplayName();
    }

    public int getPower() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.getPower", "getPower()");
        return __nexus_power;
    }

    public boolean hasDisplayName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.hasDisplayName", "hasDisplayName()");
        return __nexus_displayName != null || super.hasDisplayName();
    }

    public boolean hasEffects() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.hasEffects", "hasEffects()");
        return !__nexus_effects.isEmpty();
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        m.put("power", Integer.valueOf(__nexus_power));
        if (!__nexus_effects.isEmpty()) {
            m.put("explosions", new java.util.ArrayList(__nexus_effects));
        }
        return m;
    }

    public void setDisplayName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.setDisplayName", "setDisplayName(java.lang.String)");
        __nexus_displayName = p0;
        super.setDisplayName(p0);
    }

    public void setPower(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkMeta.setPower", "setPower(int)");
        __nexus_power = p0;
    }
}
