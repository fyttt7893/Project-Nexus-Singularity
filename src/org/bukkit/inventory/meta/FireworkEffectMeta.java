// T3-E 行为化深化：extends ItemMeta；effect 真实存取 + hasEffect 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class FireworkEffectMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.FireworkEffect __nexus_effect;

    public org.bukkit.FireworkEffect getEffect() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkEffectMeta.getEffect", "getEffect()");
        return __nexus_effect;
    }

    public boolean hasEffect() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkEffectMeta.hasEffect", "hasEffect()");
        return __nexus_effect != null;
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkEffectMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (__nexus_effect != null) {
            m.put("explosion", __nexus_effect);
        }
        return m;
    }

    public void setEffect(org.bukkit.FireworkEffect p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.FireworkEffectMeta.setEffect", "setEffect(org.bukkit.FireworkEffect)");
        __nexus_effect = p0;
    }
}
