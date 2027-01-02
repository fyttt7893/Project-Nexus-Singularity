package org.bukkit;
import nexus.runtime.BehaviorProbe;

/** org.bukkit.Sound（内核 API 面，Chunky 引用）。 */
public enum Sound implements org.bukkit.Keyed {
    ENTITY_EXPERIENCE_ORB_PICKUP,
    BLOCK_NOTE_BLOCK_PLING,
    UI_BUTTON_CLICK,
    BLOCK_ANVIL_LAND,
    BLOCK_ANVIL_USE,
    BLOCK_BAMBOO_PLACE,
    BLOCK_BEACON_ACTIVATE,
    BLOCK_BEACON_AMBIENT,
    BLOCK_FIRE_EXTINGUISH,
    BLOCK_HONEY_BLOCK_FALL,
    BLOCK_LAVA_EXTINGUISH,
    BLOCK_LAVA_POP,
    BLOCK_METAL_BREAK,
    BLOCK_NOTE_BLOCK_HARP,
    BLOCK_NOTE_BLOCK_HAT,
    BLOCK_PISTON_CONTRACT,
    BLOCK_PISTON_EXTEND,
    BLOCK_SLIME_BLOCK_FALL,
    BLOCK_STONE_HIT,
    BLOCK_WOODEN_BUTTON_CLICK_ON,
    ENTITY_ARMOR_STAND_BREAK,
    ENTITY_ARROW_HIT_PLAYER,
    ENTITY_BAT_TAKEOFF,
    ENTITY_ENDERMAN_TELEPORT,
    ENTITY_GENERIC_DRINK,
    ENTITY_GENERIC_EAT,
    ENTITY_GENERIC_EXPLODE,
    ENTITY_HORSE_ARMOR,
    ENTITY_ILLUSIONER_PREPARE_MIRROR,
    ENTITY_IRON_GOLEM_REPAIR,
    ENTITY_ITEM_BREAK,
    ENTITY_ITEM_PICKUP,
    ENTITY_PLAYER_LEVELUP,
    ENTITY_PLAYER_SPLASH,
    ENTITY_SKELETON_HURT,
    ENTITY_TNT_PRIMED,
    ENTITY_VILLAGER_CELEBRATE,
    ENTITY_ZOMBIE_ATTACK_IRON_DOOR,
    ENTITY_ZOMBIE_BREAK_WOODEN_DOOR,
    ENTITY_ZOMBIE_VILLAGER_CONVERTED,
    ENTITY_ZOMBIE_VILLAGER_CURE,
    ITEM_AXE_STRIP,
    ITEM_BOOK_PAGE_TURN,
    ITEM_BOOK_PUT;

    /**
     * 声音键（minecraft:<小写常量名>）。
     * 沙箱语义：编译期常量名派生（真实 Bukkit 同形），插件以它做配置键/比较，不再返 null。
     *
     * @return 键（永不 null）
     */
    @Override
    public org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.Sound.getKey", "getKey()");
        // 常量名 → minecraft 键（与 vanilla 声音事件键一致）
        return org.bukkit.NamespacedKey.minecraft(name().toLowerCase(java.util.Locale.ROOT));
    }
}
