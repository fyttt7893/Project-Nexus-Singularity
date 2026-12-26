package net.neoforged.neoforge.registries;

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

        private static net.minecraft.resources.ResourceKey<?> keyOf(String path) {
            return net.minecraft.resources.ResourceKey.of(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "root"),
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", path));
        }
    }
}
