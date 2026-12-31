// T3-E 行为化深化：extends ItemMeta；hasDamage 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class Damageable extends org.bukkit.inventory.meta.ItemMeta {
    private int __nexus_damage;

    public int getDamage() {
        BehaviorProbe.record("org.bukkit.inventory.meta.Damageable.getDamage", "getDamage()");
        return __nexus_damage;
    }

    public boolean hasDamage() {
        BehaviorProbe.record("org.bukkit.inventory.meta.Damageable.hasDamage", "hasDamage()");
        return __nexus_damage != 0;
    }

    public void setDamage(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.Damageable.setDamage", "setDamage(int)");
        __nexus_damage = p0;
    }
}
