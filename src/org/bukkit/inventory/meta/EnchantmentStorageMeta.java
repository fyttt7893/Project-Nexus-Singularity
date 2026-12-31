// T3-E 行为化深化：extends ItemMeta；stored enchants 真实 Map 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class EnchantmentStorageMeta extends org.bukkit.inventory.meta.ItemMeta {
    private final java.util.Map __nexus_storedEnchants = new java.util.LinkedHashMap();

    public boolean addStoredEnchant(org.bukkit.enchantments.Enchantment p0, int p1, boolean p2) {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.addStoredEnchant", "addStoredEnchant(org.bukkit.enchantments.Enchantment,int,boolean)");
        if (p0 == null) {
            return false;
        }
        __nexus_storedEnchants.put(p0, Integer.valueOf(p1));
        return true;
    }

    public int getStoredEnchantLevel(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.getStoredEnchantLevel", "getStoredEnchantLevel(org.bukkit.enchantments.Enchantment)");
        if (p0 == null) {
            return 0;
        }
        Object lvl = __nexus_storedEnchants.get(p0);
        return lvl instanceof Integer ? ((Integer) lvl).intValue() : 0;
    }

    public java.util.Map getStoredEnchants() {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.getStoredEnchants", "getStoredEnchants()");
        return java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap(__nexus_storedEnchants));
    }

    public boolean hasEnchant(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.hasEnchant", "hasEnchant(org.bukkit.enchantments.Enchantment)");
        return p0 != null && __nexus_storedEnchants.containsKey(p0);
    }

    public boolean removeStoredEnchant(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.removeStoredEnchant", "removeStoredEnchant(org.bukkit.enchantments.Enchantment)");
        return p0 != null && __nexus_storedEnchants.remove(p0) != null;
    }

    public boolean hasStoredEnchants() {
        BehaviorProbe.record("org.bukkit.inventory.meta.EnchantmentStorageMeta.hasStoredEnchants", "hasStoredEnchants()");
        return !__nexus_storedEnchants.isEmpty();
    }
}
