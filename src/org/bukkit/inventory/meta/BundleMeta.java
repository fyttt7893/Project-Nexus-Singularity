// T3-E 行为化深化：extends ItemMeta；items 真实 List 存取 + hasItems 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BundleMeta extends org.bukkit.inventory.meta.ItemMeta {
    private final java.util.List __nexus_items = new java.util.ArrayList();

    public void addItem(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BundleMeta.addItem", "addItem(org.bukkit.inventory.ItemStack)");
        if (p0 != null) {
            __nexus_items.add(p0);
        }
    }

    public boolean hasItems() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BundleMeta.hasItems", "hasItems()");
        return !__nexus_items.isEmpty();
    }

    public java.util.List getItems() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BundleMeta.getItems", "getItems()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_items));
    }

    public void setItems(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BundleMeta.setItems", "setItems(java.util.List)");
        __nexus_items.clear();
        if (p0 != null) {
            __nexus_items.addAll(p0);
        }
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BundleMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (!__nexus_items.isEmpty()) {
            m.put("items", new java.util.ArrayList(__nexus_items));
        }
        return m;
    }
}
