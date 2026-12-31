// T3-E 行为化深化：getItemMeta 按 Material 名称启发式产生 meta 子类（cast/instanceof
// 链路可用）；getSpawnEgg 由实体类型名派生；equals/isSame 真实比较。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class ItemFactory {

    public net.kyori.adventure.text.Component displayName(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.displayName", "displayName(org.bukkit.inventory.ItemStack)");
        return p0 == null ? null : p0.displayName();
    }

    public org.bukkit.Color getDefaultLeatherColor() {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.getDefaultLeatherColor", "getDefaultLeatherColor()");
        return BehaviorProbe.typedDefault(org.bukkit.Color.class);
    }

    public org.bukkit.inventory.meta.ItemMeta getItemMeta(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.getItemMeta", "getItemMeta(org.bukkit.Material)");
        return createMetaFor(p0);
    }

    public org.bukkit.Material getSpawnEgg(org.bukkit.entity.EntityType p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.getSpawnEgg", "getSpawnEgg(org.bukkit.entity.EntityType)");
        if (p0 == null) {
            return null;
        }
        try {
            return org.bukkit.Material.valueOf(p0.name() + "_SPAWN_EGG");
        } catch (IllegalArgumentException absent) {
            return null;
        }
    }

    public boolean equals(org.bukkit.inventory.ItemStack p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.equals", "equals(org.bukkit.inventory.ItemStack,org.bukkit.inventory.ItemStack)");
        return p0 == p1 || (p0 != null && p0.equals(p1));
    }

    public boolean isSame(org.bukkit.inventory.ItemStack p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.isSame", "isSame(org.bukkit.inventory.ItemStack,org.bukkit.inventory.ItemStack)");
        return p0 == p1 || (p0 != null && p0.isSimilar(p1));
    }

    static org.bukkit.inventory.meta.ItemMeta createMetaFor(org.bukkit.Material type) {
        BehaviorProbe.record("org.bukkit.inventory.ItemFactory.createMetaFor", "createMetaFor(org.bukkit.Material)");
        if (type == null) {
            return new org.bukkit.inventory.meta.ItemMeta();
        }
        String n = type.name();
        if (n.contains("SKULL") || n.contains("_HEAD") || n.equals("HEAD")) {
            return new org.bukkit.inventory.meta.SkullMeta();
        }
        if (n.equals("ENCHANTED_BOOK")) {
            return new org.bukkit.inventory.meta.EnchantmentStorageMeta();
        }
        if (n.equals("WRITABLE_BOOK") || n.equals("WRITTEN_BOOK") || n.equals("BOOK") || n.equals("BOOK_AND_QUILL")) {
            return new org.bukkit.inventory.meta.BookMeta();
        }
        if (n.equals("POTION") || n.equals("SPLASH_POTION") || n.equals("LINGERING_POTION") || n.contains("POTION")) {
            return new org.bukkit.inventory.meta.PotionMeta();
        }
        if (n.contains("BANNER")) {
            return new org.bukkit.inventory.meta.BannerMeta();
        }
        if (n.contains("LEATHER_")) {
            return new org.bukkit.inventory.meta.LeatherArmorMeta();
        }
        if (n.contains("SPAWN_EGG")) {
            return new org.bukkit.inventory.meta.SpawnEggMeta();
        }
        if (n.equals("FIREWORK_ROCKET")) {
            return new org.bukkit.inventory.meta.FireworkMeta();
        }
        if (n.equals("FIREWORK_STAR")) {
            return new org.bukkit.inventory.meta.FireworkEffectMeta();
        }
        if (n.equals("MAP") || n.equals("FILLED_MAP")) {
            return new org.bukkit.inventory.meta.MapMeta();
        }
        if (n.contains("COMPASS") || n.equals("RECOVERY_COMPASS")) {
            return new org.bukkit.inventory.meta.CompassMeta();
        }
        if (n.equals("CROSSBOW")) {
            return new org.bukkit.inventory.meta.CrossbowMeta();
        }
        if (n.equals("SHIELD")) {
            return new org.bukkit.inventory.meta.BlockStateMeta();
        }
        if (n.equals("BUNDLE")) {
            return new org.bukkit.inventory.meta.BundleMeta();
        }
        if (n.equals("AXOLOTL_BUCKET")) {
            return new org.bukkit.inventory.meta.AxolotlBucketMeta();
        }
        if (n.equals("TROPICAL_FISH_BUCKET")) {
            return new org.bukkit.inventory.meta.TropicalFishBucketMeta();
        }
        if (n.equals("SUSPICIOUS_STEW")) {
            return new org.bukkit.inventory.meta.SuspiciousStewMeta();
        }
        if (n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_PICKAXE")
                || n.endsWith("_SHOVEL") || n.endsWith("_HOE") || n.endsWith("_HELMET")
                || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")
                || n.contains("FISHING_ROD") || n.equals("BOW")
                || n.equals("TRIDENT") || n.contains("ELYTRA")) {
            return new org.bukkit.inventory.meta.Damageable();
        }
        return new org.bukkit.inventory.meta.ItemMeta();
    }
}
