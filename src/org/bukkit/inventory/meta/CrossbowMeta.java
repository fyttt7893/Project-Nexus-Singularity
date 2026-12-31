// T3-E 行为化深化：extends ItemMeta；charged projectiles 真实 List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class CrossbowMeta extends org.bukkit.inventory.meta.ItemMeta {
    private final java.util.List __nexus_chargedProjectiles = new java.util.ArrayList();

    public void addChargedProjectile(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.CrossbowMeta.addChargedProjectile", "addChargedProjectile(org.bukkit.inventory.ItemStack)");
        if (p0 != null) {
            __nexus_chargedProjectiles.add(p0);
        }
    }

    public boolean hasChargedProjectiles() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CrossbowMeta.hasChargedProjectiles", "hasChargedProjectiles()");
        return !__nexus_chargedProjectiles.isEmpty();
    }

    public java.util.List getChargedProjectiles() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CrossbowMeta.getChargedProjectiles", "getChargedProjectiles()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_chargedProjectiles));
    }

    public void setChargedProjectiles(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.CrossbowMeta.setChargedProjectiles", "setChargedProjectiles(java.util.List)");
        __nexus_chargedProjectiles.clear();
        if (p0 != null) {
            __nexus_chargedProjectiles.addAll(p0);
        }
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.CrossbowMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (!__nexus_chargedProjectiles.isEmpty()) {
            m.put("charged-projectiles", new java.util.ArrayList(__nexus_chargedProjectiles));
        }
        return m;
    }
}
