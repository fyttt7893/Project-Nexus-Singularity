package net.minecraftforge.registries;

import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Forge ForgeRegistries（内核 API 面）：内核注册表实例集合。
 * mod 的 DeferredRegister 注册真实写入这里（RegistryEvent.Register 分发驱动）。
 */
public final class ForgeRegistries {

    private static final java.util.Set<IForgeRegistry<?>> ALL =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static final IForgeRegistry<net.minecraft.util.ResourceLocationMarker> BLOCKS = create("blocks");
    public static final IForgeRegistry<Object> FLUIDS = create("fluids");
    public static final IForgeRegistry<Object> ITEMS = create("items");
    public static final IForgeRegistry<Object> EFFECTS = create("mob_effects");
    public static final IForgeRegistry<Object> SOUNDS = create("sound_events");
    /** V9.5：1.16.x 真实字段名（Morph-1.16.5 引用 IForgeRegistry SOUND_EVENTS）。 */
    public static final IForgeRegistry<Object> SOUND_EVENTS = create("sound_events");
    public static final IForgeRegistry<Object> POTIONS = create("potions");
    public static final IForgeRegistry<Object> ENCHANTMENTS = create("enchantments");
    public static final IForgeRegistry<Object> ENTITY_TYPES = create("entity_types");
    /** 1.16.x 真实字段名（热修复 #26：Clumps 1.16.5 引用 ForgeRegistries.ENTITIES）。 */
    public static final IForgeRegistry<Object> ENTITIES = create("entities");
    public static final IForgeRegistry<Object> PARTICLE_TYPES = create("particle_types");
    public static final IForgeRegistry<Object> TILE_ENTITY_TYPES = create("block_entities");
    public static final IForgeRegistry<Object> CONTAINER_TYPES = create("menus");
    public static final IForgeRegistry<Object> RECIPE_SERIALIZERS = create("recipe_serializers");
    public static final IForgeRegistry<Object> ATTRIBUTES = create("attributes");
    public static final IForgeRegistry<Object> BIOMES = create("biomes");

    private static final class NexusRegistry<T> implements IForgeRegistry<T> {

        private final String name;

        NexusRegistry(String name) {
            this.name = name;
        }

        @Override
        public String getRegistryName() {
            return "nexus:" + name;
        }

        @Override
        public String toString() {
            return getRegistryName();
        }
    }

    private static <T> IForgeRegistry<T> create(String name) {
        IForgeRegistry<T> reg = new NexusRegistry<>(name);
        ALL.add(reg);
        return reg;
    }

    /** 内核已知的全部注册表（ForgeKernel 分发 RegistryEvent 用）。 */
    @SuppressWarnings("unchecked")
    public static Set<IForgeRegistry<?>> allRegistries() {
        return ALL;
    }

    /** 真实 Forge 1.19.3+ 面：注册表键集合（ResourceKey 类型——supplementaries 真实字段形态）。 */
    public static final class Keys {

        public static final net.minecraft.resources.ResourceKey<?> BLOCKS =
                keyOf("blocks");
        public static final net.minecraft.resources.ResourceKey<?> ITEMS =
                keyOf("items");
        public static final net.minecraft.resources.ResourceKey<?> ENTITY_TYPES =
                keyOf("entity_types");
        public static final net.minecraft.resources.ResourceKey<?> FLUIDS =
                keyOf("fluids");
        public static final net.minecraft.resources.ResourceKey<?> SOUND_EVENTS =
                keyOf("sound_events");
        public static final net.minecraft.resources.ResourceKey<?> MOB_EFFECTS =
                keyOf("mob_effects");
        public static final net.minecraft.resources.ResourceKey<?> BIOMES =
                keyOf("biomes");
        public static final net.minecraft.resources.ResourceKey<?> ENCHANTMENTS =
                keyOf("enchantments");

                public static final net.minecraft.resources.ResourceKey<?> GLOBAL_LOOT_MODIFIER_SERIALIZERS =
                keyOf("global_loot_modifiers");

                public static final net.minecraft.resources.ResourceKey<?> RECIPE_TYPES =
                keyOf("recipe_types");

                public static final net.minecraft.resources.ResourceKey<?> DATA_SERIALIZERS =
                keyOf("data_serializers");

                public static final net.minecraft.resources.ResourceKey<?> GAME_EVENTS =
                keyOf("game_events");

                public static final net.minecraft.resources.ResourceKey<?> PAINTING_VARIANTS =
                keyOf("painting_variants");

                public static final net.minecraft.resources.ResourceKey<?> VILLAGER_PROFESSIONS =
                keyOf("villager_professions");

                public static final net.minecraft.resources.ResourceKey<?> DIMENSION_TYPES =
                keyOf("dimension_types");

                public static final net.minecraft.resources.ResourceKey<?> DAMAGE_TYPES =
                keyOf("damage_types");

        private static net.minecraft.resources.ResourceKey<?> keyOf(String path) {
            BehaviorProbe.record("net.minecraftforge.registries.ForgeRegistries.Keys.keyOf", "keyOf(String)");
            return BehaviorProbe.typedDefault(net.minecraft.resources.ResourceKey.class);
        }
    }
}
