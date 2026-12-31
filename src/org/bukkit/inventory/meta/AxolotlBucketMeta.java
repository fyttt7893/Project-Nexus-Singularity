// T3-E 行为化深化：extends ItemMeta；hasVariant 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class AxolotlBucketMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.entity.Axolotl$Variant __nexus_variant;

    public org.bukkit.entity.Axolotl$Variant getVariant() {
        BehaviorProbe.record("org.bukkit.inventory.meta.AxolotlBucketMeta.getVariant", "getVariant()");
        return __nexus_variant;
    }

    public boolean hasVariant() {
        BehaviorProbe.record("org.bukkit.inventory.meta.AxolotlBucketMeta.hasVariant", "hasVariant()");
        return __nexus_variant != null;
    }

    public void setVariant(org.bukkit.entity.Axolotl$Variant p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.AxolotlBucketMeta.setVariant", "setVariant(org.bukkit.entity.Axolotl$Variant)");
        __nexus_variant = p0;
    }
}
