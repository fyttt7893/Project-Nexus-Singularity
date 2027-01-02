package net.minecraftforge.registries;

import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Forge ForgeRegistries（内核 API 面）：内核注册表实例集合。
 * mod 的 DeferredRegister 注册真实写入这里（RegistryEvent.Register 分发驱动）。
 *
 * <p>SA-8.6 对称补齐（1.20.1 / 1.18.2 / 1.16.5 reobf 链；审计源同 NeoForgeRegistries——256 jar 字节码 GETSTATIC 面，
 * 工具 /home/z/sa8_6_scratch/RegRefScan.java）。原桩外层缺 12 个被真实引用的 IForgeRegistry 字段，Keys 缺 6 个被真实引用的键：
 * <pre>
 *   ForgeRegistries       IForgeRegistry : BLOCK_ENTITY_TYPES(FD/IE/Mekanism/AE2 20 处) TILE_ENTITIES(TConstruct-1.16.5)
 *                                        BLOCK_ENTITIES(create-1.18.2) BLOCK_STATE_PROVIDER_TYPES(TConstruct-1.16.5)
 *                                        FEATURES(FD/IE/Mekanism/TConstruct/balm/create-1.20.1) LOOT_MODIFIER_SERIALIZERS(TConstruct-1.16.5)
 *                                        MENU_TYPES(FD/IE/Mekanism/AE2/balm) MOB_EFFECTS(FD/IE/Mekanism/cofh) POI_TYPES(IE/AE2/balm)
 *                                        RECIPE_TYPES(FD/Mekanism/AE2/balm/create) STRUCTURE_FEATURES(TConstruct-1.16.5)
 *                                        VILLAGER_PROFESSIONS(FD/IE/Jade/AE2)
 *   ForgeRegistries$Keys  ResourceKey   : BIOME_MODIFIERS(FD/Mekanism/create/thermal) BIOME_MODIFIER_SERIALIZERS(FD/Mekanism/balm)
 *                                        ENTITY_DATA_SERIALIZERS(IE/Mekanism/cofh/create) FLUID_TYPES(IE/Mekanism/cofh)
 *                                        STRUCTURE_MODIFIERS / STRUCTURE_MODIFIER_SERIALIZERS(Mekanism)
 * </pre>
 * 实证：FarmersDelight-1.20.1 ModBiomeModifiers.&lt;clinit&gt; 首条指令即
 * {@code getstatic ForgeRegistries$Keys.BIOME_MODIFIER_SERIALIZERS:Lnet/minecraft/resources/ResourceKey;}
 * → {@code DeferredRegister.create(ResourceKey, String)}（Forge 侧缺该重载 = SA-7.5 REQUEST #3）→ 同 &lt;clinit&gt; 后续引用 Keys.BIOME_MODIFIERS。
 * Keys 值改为真实 ResourceKey（Forge 专有键 forge:&lt;path&gt;，原版键 minecraft:&lt;path&gt;；原 keyOf 恒为反射兜底实例）。
 * 字段口径同 SA-6.6：{@code public static}（非 final），链接只看名+描述符，HostFieldBridge.putStatic 可写。</p>
 */
public final class ForgeRegistries {

    private static final java.util.Set<IForgeRegistry<?>> ALL =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static IForgeRegistry<net.minecraft.util.ResourceLocationMarker> BLOCKS = create("blocks");
    public static IForgeRegistry<Object> FLUIDS = create("fluids");
    public static IForgeRegistry<Object> ITEMS = create("items");
    public static IForgeRegistry<Object> EFFECTS = create("mob_effects");
    public static IForgeRegistry<Object> SOUNDS = create("sound_events");
    /** V9.5：1.16.x 真实字段名（Morph-1.16.5 引用 IForgeRegistry SOUND_EVENTS）。 */
    public static IForgeRegistry<Object> SOUND_EVENTS = create("sound_events");
    public static IForgeRegistry<Object> POTIONS = create("potions");
    public static IForgeRegistry<Object> ENCHANTMENTS = create("enchantments");
    public static IForgeRegistry<Object> ENTITY_TYPES = create("entity_types");
    /** 1.16.x 真实字段名（热修复 #26：Clumps 1.16.5 引用 ForgeRegistries.ENTITIES）。 */
    public static IForgeRegistry<Object> ENTITIES = create("entities");
    public static IForgeRegistry<Object> PARTICLE_TYPES = create("particle_types");
    public static IForgeRegistry<Object> TILE_ENTITY_TYPES = create("block_entities");
    public static IForgeRegistry<Object> CONTAINER_TYPES = create("menus");
    public static IForgeRegistry<Object> RECIPE_SERIALIZERS = create("recipe_serializers");
    public static IForgeRegistry<Object> ATTRIBUTES = create("attributes");
    public static IForgeRegistry<Object> BIOMES = create("biomes");

    // ---- SA-8.6 补齐：池内真实引用、原桩缺席的外层 IForgeRegistry 字段（与既有字段同构：create(name)；别名共享同一实例） ----
    /** 1.18.2+ 真实字段名（FD ModBlockEntityTypes / IEBlockEntities / Mekanism / AE2，池内 20 处引用）；与 TILE_ENTITY_TYPES 同一实例。 */
    public static IForgeRegistry<Object> BLOCK_ENTITY_TYPES = TILE_ENTITY_TYPES;
    /** 1.16.5 真实字段名（TConstruct TinkerTags / BlockContainerOpenedTrigger）。 */
    public static IForgeRegistry<Object> TILE_ENTITIES = TILE_ENTITY_TYPES;
    /** 1.18.2 真实字段名（create-1.18.2 AllDisplayBehaviours / RegisteredObjects）；1.20.1 起改名 BLOCK_ENTITY_TYPES，同一注册表实例。 */
    public static IForgeRegistry<Object> BLOCK_ENTITIES = TILE_ENTITY_TYPES;
    /** 1.16.5 真实字段名（TConstruct TinkerModule）。 */
    public static IForgeRegistry<Object> BLOCK_STATE_PROVIDER_TYPES = create("block_state_provider_types");
    /** 1.18.2+ 真实字段名（FD ModBiomeFeatures / IEWorldGen / Mekanism FeatureDeferredRegister / balm / create AllFeatures）。 */
    public static IForgeRegistry<Object> FEATURES = create("features");
    /** 1.16.5 真实字段名（TConstruct TinkerModule；1.18.2+ 为 GLOBAL_LOOT_MODIFIER_SERIALIZERS，走 Keys）。 */
    public static IForgeRegistry<Object> LOOT_MODIFIER_SERIALIZERS = create("loot_modifier_serializers");
    /** 1.18.2+ 真实字段名（FD ModMenuTypes / IE Menus / Mekanism ContainerTypeDeferredRegister / AE2 / balm）；与 CONTAINER_TYPES 同一实例。 */
    public static IForgeRegistry<Object> MENU_TYPES = CONTAINER_TYPES;
    /** 1.18.2+ 真实字段名（FD ModEffects / IE Potions / Mekanism / cofh）；与 EFFECTS 同一实例。 */
    public static IForgeRegistry<Object> MOB_EFFECTS = EFFECTS;
    /** 1.18.2+ 真实字段名（IE Villages / AE2 InitVillager / balm）。 */
    public static IForgeRegistry<Object> POI_TYPES = create("points_of_interest");
    /** 1.18.2+ 真实字段名（FD ModRecipeTypes / Mekanism / AE2 / balm / create）。 */
    public static IForgeRegistry<Object> RECIPE_TYPES = create("recipe_types");
    /** 1.16.5 真实字段名（TConstruct TinkerModule）。 */
    public static IForgeRegistry<Object> STRUCTURE_FEATURES = create("structure_features");
    /** 1.18.2+ 真实字段名（FD VillagerEvents / IE Villages / Jade / AE2）。 */
    public static IForgeRegistry<Object> VILLAGER_PROFESSIONS = create("villager_professions");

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

    /** 真实 Forge 1.19.3+ 面：注册表键集合（ResourceKey 类型——supplementaries / FD / Mekanism 真实字段形态）。 */
    public static final class Keys {

        public static net.minecraft.resources.ResourceKey BLOCKS =
                vanilla("blocks");
        public static net.minecraft.resources.ResourceKey ITEMS =
                vanilla("items");
        public static net.minecraft.resources.ResourceKey ENTITY_TYPES =
                vanilla("entity_types");
        public static net.minecraft.resources.ResourceKey FLUIDS =
                vanilla("fluids");
        public static net.minecraft.resources.ResourceKey SOUND_EVENTS =
                vanilla("sound_events");
        public static net.minecraft.resources.ResourceKey MOB_EFFECTS =
                vanilla("mob_effects");
        public static net.minecraft.resources.ResourceKey BIOMES =
                vanilla("biomes");
        public static net.minecraft.resources.ResourceKey ENCHANTMENTS =
                vanilla("enchantments");
        public static net.minecraft.resources.ResourceKey RECIPE_SERIALIZERS =
                vanilla("recipe_serializers");
        public static net.minecraft.resources.ResourceKey RECIPE_TYPES =
                vanilla("recipe_types");
        /** 1.18.2 真实键名（create AllEntityDataSerializers）；1.19.3+ 为 ENTITY_DATA_SERIALIZERS。 */
        public static net.minecraft.resources.ResourceKey DATA_SERIALIZERS =
                forge("entity_data_serializers");

        // ---- SA-8.6 补齐：Forge 专有键（forge:<path>） ----
        /** FD ModLootModifiers / IE GrassDropModifier / cofh：GlobalLootModifier.Serializer 注册表键（原桩路径 global_loot_modifiers 修正）。 */
        public static net.minecraft.resources.ResourceKey GLOBAL_LOOT_MODIFIER_SERIALIZERS =
                forge("global_loot_modifier_serializers");
        /** FD-1.20.1 ModBiomeModifiers 首条引用：BiomeModifierSerializer 注册表键 → DeferredRegister.create(ResourceKey, String)。 */
        public static net.minecraft.resources.ResourceKey BIOME_MODIFIER_SERIALIZERS =
                forge("biome_modifier_serializers");
        /** FD-1.20.1 ModBiomeModifiers WILD_* / Mekanism / create / thermal：Codec<? extends BiomeModifier> 数据驱动注册表键。 */
        public static net.minecraft.resources.ResourceKey BIOME_MODIFIERS =
                forge("biome_modifiers");
        /** IE EntityDataSerializers / Mekanism DataSerializerDeferredRegister / cofh / create。 */
        public static net.minecraft.resources.ResourceKey ENTITY_DATA_SERIALIZERS =
                forge("entity_data_serializers");
        /** IE Fluids / Mekanism FluidDeferredRegister / cofh。 */
        public static net.minecraft.resources.ResourceKey FLUID_TYPES =
                forge("fluid_types");
        /** Mekanism-1.20.1 StructureModifierSerializerDeferredRegister。 */
        public static net.minecraft.resources.ResourceKey STRUCTURE_MODIFIERS =
                forge("structure_modifiers");
        public static net.minecraft.resources.ResourceKey STRUCTURE_MODIFIER_SERIALIZERS =
                forge("structure_modifier_serializers");
        /** [src] Forge 1.19.3+ ICondition.Serializer 注册表键（mojmap 知识，池内暂无引用）。 */
        public static net.minecraft.resources.ResourceKey CONDITION_CODECS =
                forge("condition_codecs");
        /** [src] Forge 1.19.3+ ComposableArgumentType 注册表键。 */
        public static net.minecraft.resources.ResourceKey COMMAND_ARGUMENT_TYPES =
                forge("command_argument_types");
        /** [src] Forge 1.19.3+ CustomStats 注册表键。 */
        public static net.minecraft.resources.ResourceKey STATS =
                forge("stats");

        private static net.minecraft.resources.ResourceKey forge(String path) {
            BehaviorProbe.record("net.minecraftforge.registries.ForgeRegistries.Keys.forge", "forge(String)");
            net.minecraft.resources.ResourceLocation name =
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("forge", path);
            return net.minecraft.resources.ResourceKey.of(name, name);
        }

        private static net.minecraft.resources.ResourceKey vanilla(String path) {
            BehaviorProbe.record("net.minecraftforge.registries.ForgeRegistries.Keys.vanilla", "vanilla(String)");
            net.minecraft.resources.ResourceLocation name =
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", path);
            return net.minecraft.resources.ResourceKey.of(name, name);
        }

        /** 兼容保留：原 keyOf(String) 入口（v5 生成面可能反射/源码引用），语义同 forge(String)。 */
        private static net.minecraft.resources.ResourceKey keyOf(String path) {
            return forge(path);
        }
    }
}
