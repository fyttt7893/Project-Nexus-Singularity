package net.neoforged.neoforge.registries;

import nexus.runtime.BehaviorProbe;

/**
 * NeoForgeRegistries（内核 API 面）：1.21 系注册表键集合（supplementaries
 * 平台层 <clinit> 真实引用——v5）。
 */
public final class NeoForgeRegistries {

    private NeoForgeRegistries() {
    }

    /** 真实 NeoForge 1.21+ 面：注册表键（ResourceKey 类型）。 */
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
        public static final net.minecraft.resources.ResourceKey<?> DATA_COMPONENT_TYPES =
                keyOf("data_component_types");

                public static final net.minecraft.resources.ResourceKey<?> GLOBAL_LOOT_MODIFIER_SERIALIZERS =
                keyOf("global_loot_modifiers");

                public static final net.minecraft.resources.ResourceKey<?> ATTACHMENT_TYPES =
                keyOf("attachment_types");

                public static final net.minecraft.resources.ResourceKey<?> RECIPE_SERIALIZERS =
                keyOf("recipe_serializers");

                public static final net.minecraft.resources.ResourceKey<?> RECIPE_TYPES =
                keyOf("recipe_types");

                public static final net.minecraft.resources.ResourceKey<?> DATA_SERIALIZERS =
                keyOf("data_serializers");

                public static final net.minecraft.resources.ResourceKey<?> GAME_EVENTS =
                keyOf("game_events");

                public static final net.minecraft.resources.ResourceKey<?> ATTRIBUTES =
                keyOf("attributes");

                public static final net.minecraft.resources.ResourceKey<?> PAINTING_VARIANTS =
                keyOf("painting_variants");

                public static final net.minecraft.resources.ResourceKey<?> VILLAGER_PROFESSIONS =
                keyOf("villager_professions");

                public static final net.minecraft.resources.ResourceKey<?> DIMENSION_TYPES =
                keyOf("dimension_types");

                public static final net.minecraft.resources.ResourceKey<?> DAMAGE_TYPES =
                keyOf("damage_types");

                public static final net.minecraft.resources.ResourceKey<?> COMMAND_ARGUMENTS =
                keyOf("command_arguments");

        private static net.minecraft.resources.ResourceKey<?> keyOf(String path) {
            BehaviorProbe.record("net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.keyOf", "keyOf(String)");
            return BehaviorProbe.typedDefault(net.minecraft.resources.ResourceKey.class);
        }
    }
}
