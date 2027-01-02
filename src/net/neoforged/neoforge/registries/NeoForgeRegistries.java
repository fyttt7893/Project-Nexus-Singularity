package net.neoforged.neoforge.registries;

import nexus.runtime.BehaviorProbe;

/**
 * NeoForgeRegistries（内核 API 面）——1.21.1 真实形态（SA-8.6 补齐，承接 SA-7.5 REQUEST #2）。
 *
 * <h2>形态（与真实 NeoForge 1.21.1 同构）</h2>
 * <ul>
 *   <li>外层：{@code Registry} 实例字段（描述符 {@code Lnet/minecraft/core/Registry;}）。真实 NeoForge 为
 *       {@code NeoForgeRegistry extends MappedRegistry}；存根用 {@link net.minecraft.core.MappedRegistry} 实例承载
 *       （SA-7.5 已验证：{@code registry.key()} 返回真实 ResourceKey → {@code DeferredRegister.create(Registry, String)} 链可用）。</li>
 *   <li>{@link Keys}：{@code ResourceKey<Registry<T>>} 键集合（描述符 {@code Lnet/minecraft/resources/ResourceKey;}），
 *       真实名 {@code neoforge:<snake_case>}，值为真实 ResourceKey（非 null），供
 *       {@code DeferredRegister.create(Keys.X, modid)} / {@code ResourceKey.create(Keys.X, id)} 使用。</li>
 * </ul>
 *
 * <h2>审计源（无真实 NeoForge jar）</h2>
 * data/component_pool + data/components + data/external + modpacks（两个整合包的 mods 目录）共 256 个 jar 的字节码引用面
 * （ASM 扫描 GETSTATIC/PUTSTATIC/INVOKE*，工具 /home/z/sa8_6_scratch/RegRefScan.java）：
 * <pre>
 *   NeoForgeRegistries        Registry : ATTACHMENT_TYPES BIOME_MODIFIER_SERIALIZERS CONDITION_SERIALIZERS
 *                                       FLUID_INGREDIENT_TYPES FLUID_TYPES GLOBAL_LOOT_MODIFIER_SERIALIZERS
 *                                       INGREDIENT_TYPES ENTITY_DATA_SERIALIZERS(Pixelmon)
 *   NeoForgeRegistries$Keys   ResourceKey : ATTACHMENT_TYPES BIOME_MODIFIERS BIOME_MODIFIER_SERIALIZERS CONDITION_CODECS
 *                                       ENTITY_DATA_SERIALIZERS FLUID_TYPES GLOBAL_LOOT_MODIFIER_SERIALIZERS
 *                                       INGREDIENT_TYPES STRUCTURE_MODIFIERS STRUCTURE_MODIFIER_SERIALIZERS
 * </pre>
 * 源头缺口：FarmersDelight-1.21.1 ModBiomeModifiers.&lt;clinit&gt;:33 →
 * {@code NoSuchFieldError NeoForgeRegistries 'net.minecraft.core.Registry BIOME_MODIFIER_SERIALIZERS'}。
 * 同一 &lt;clinit&gt; 紧随引用 {@code Keys.BIOME_MODIFIERS}（ResourceKey），故两者必须同时在场。
 * 字段名后标 [src] 的为真实 NeoForge 1.21.1 源码面（mojmap 知识）补充、池内暂无引用；[legacy] 为 v5 生成面原样保留。
 *
 * <h2>口径</h2>
 * 字段一律 {@code public static}（非 final）：链接只看名+描述符；HostFieldBridge.putStatic 反射写路径对 final static 不可写
 * （同 SA-6.6 BuiltInRegistries 口径）。真实类中字段为 final，此处差异不影响 JVM 解析。
 */
public final class NeoForgeRegistries {

    private NeoForgeRegistries() {
    }

    // ------------------------------------------------------------------
    // Registry 实例字段（真实 NeoForge：new NeoForgeRegistry<>(Keys.X, Lifecycle.stable())）
    // 描述符一律 Lnet/minecraft/core/Registry;（池内 1.21.1 mod 的 getstatic 描述符实证）。
    // ------------------------------------------------------------------
    /** FD ModBiomeModifiers / Mekanism BiomeModifierSerializerDeferredRegister / balm：DeferredRegister.create(Registry, modid)。 */
    public static net.minecraft.core.Registry BIOME_MODIFIER_SERIALIZERS = registry(Keys.BIOME_MODIFIER_SERIALIZERS);
    /** FD ModLootModifiers / balm / sophisticatedbackpacks。 */
    public static net.minecraft.core.Registry GLOBAL_LOOT_MODIFIER_SERIALIZERS = registry(Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS);
    /** BiomesOPlenty / sophisticatedcore：FluidType 注册表实例。 */
    public static net.minecraft.core.Registry FLUID_TYPES = registry(Keys.FLUID_TYPES);
    /** CraftTweaker / ae2wtlib / AE2 / balm / create：AttachmentType 注册表实例。 */
    public static net.minecraft.core.Registry ATTACHMENT_TYPES = registry(Keys.ATTACHMENT_TYPES);
    /** FD ModIngredientTypes / create / moonlight。 */
    public static net.minecraft.core.Registry INGREDIENT_TYPES = registry(Keys.INGREDIENT_TYPES);
    /** create CreateCodecs。 */
    public static net.minecraft.core.Registry FLUID_INGREDIENT_TYPES = registry(Keys.FLUID_INGREDIENT_TYPES);
    /** FD ModConditionCodecs / Zeta / balm：ICondition.Serializer 注册表实例。 */
    public static net.minecraft.core.Registry CONDITION_SERIALIZERS = registry(Keys.CONDITION_SERIALIZERS);
    /** Pixelmon PixelmonDataSerializers / [src]。 */
    public static net.minecraft.core.Registry ENTITY_DATA_SERIALIZERS = registry(Keys.ENTITY_DATA_SERIALIZERS);
    /** [src] 1.21 新增 StructureModifierSerializer 注册表实例（池内仅引用 Keys 面）。 */
    public static net.minecraft.core.Registry STRUCTURE_MODIFIER_SERIALIZERS = registry(Keys.STRUCTURE_MODIFIER_SERIALIZERS);

    private static net.minecraft.core.Registry registry(net.minecraft.resources.ResourceKey key) {
        BehaviorProbe.record("net.neoforged.neoforge.registries.NeoForgeRegistries.registry", "registry(ResourceKey)");
        // 真实 NeoForgeRegistry 构造：(ResourceKey<? extends Registry<T>>, Lifecycle)；存根以 MappedRegistry 承载值面
        // （SA-7.5：key()/get/containsKey 等由 ctor 注入值派生；Holder 返回面空语义）。
        return new net.minecraft.core.MappedRegistry(key, com.mojang.serialization.Lifecycle.stable());
    }

    /** 注册表键集合（ResourceKey&lt;Registry&lt;T&gt;&gt;）。 */
    public static final class Keys {

        // ---- 游戏注册表（代码注册）：池内实证键 + [src] 真实源码面补充 ----
        public static net.minecraft.resources.ResourceKey FLUID_TYPES =
                keyOf("fluid_types");
        public static net.minecraft.resources.ResourceKey GLOBAL_LOOT_MODIFIER_SERIALIZERS =
                keyOf("global_loot_modifier_serializers");
        public static net.minecraft.resources.ResourceKey BIOME_MODIFIER_SERIALIZERS =
                keyOf("biome_modifier_serializers");
        public static net.minecraft.resources.ResourceKey STRUCTURE_MODIFIER_SERIALIZERS =
                keyOf("structure_modifier_serializers");
        public static net.minecraft.resources.ResourceKey ENTITY_DATA_SERIALIZERS =
                keyOf("entity_data_serializers");
        public static net.minecraft.resources.ResourceKey ATTACHMENT_TYPES =
                keyOf("attachment_types");
        public static net.minecraft.resources.ResourceKey INGREDIENT_TYPES =
                keyOf("ingredient_types");
        public static net.minecraft.resources.ResourceKey FLUID_INGREDIENT_TYPES =
                keyOf("fluid_ingredient_types");
        /** Mekanism/Terralith/moonlight/sophisticatedcore（1.21 起被 CONDITION_SERIALIZERS 取代，仍保留）。 */
        public static net.minecraft.resources.ResourceKey CONDITION_CODECS =
                keyOf("condition_codecs");
        /** [src] 1.21 新名（与外层 CONDITION_SERIALIZERS 配对）。 */
        public static net.minecraft.resources.ResourceKey CONDITION_SERIALIZERS =
                keyOf("condition_serializers");
        /** [src] CustomStats 注册表键（ForgeRegistries.Keys.STATS 同源）。 */
        public static net.minecraft.resources.ResourceKey STATS =
                keyOf("stats");
        /** [src] ComposableArgumentType 注册表键（NeoForge 参数类型注册）。 */
        public static net.minecraft.resources.ResourceKey COMMAND_ARGUMENT_TYPES =
                keyOf("command_argument_types");

        // ---- 数据驱动注册表（Codec 条目；mod 以 DatapackBuiltinEntriesProvider / RegistrySetBuilder 挂接） ----
        /** FD ModBiomeModifiers WILD_* / DataGenerators、Mekanism、create、Zeta、balm：Codec<? extends BiomeModifier> 注册表键。 */
        public static net.minecraft.resources.ResourceKey BIOME_MODIFIERS =
                keyOf("biome_modifiers");
        /** Mekanism DatapackDeferredRegister：Codec<? extends StructureModifier> 注册表键。 */
        public static net.minecraft.resources.ResourceKey STRUCTURE_MODIFIERS =
                keyOf("structure_modifiers");

        // ---- [legacy] v5 生成面原样保留：真实 NeoForgeRegistries.Keys 无此键（原版键在 net.minecraft.core.registries.Registries），
        //      仅作存根域兼容；命名空间按原版取 minecraft。 ----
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
        public static net.minecraft.resources.ResourceKey DATA_COMPONENT_TYPES =
                vanilla("data_component_types");
        public static net.minecraft.resources.ResourceKey RECIPE_SERIALIZERS =
                vanilla("recipe_serializers");
        public static net.minecraft.resources.ResourceKey RECIPE_TYPES =
                vanilla("recipe_types");
        public static net.minecraft.resources.ResourceKey DATA_SERIALIZERS =
                keyOf("data_serializers");
        public static net.minecraft.resources.ResourceKey GAME_EVENTS =
                vanilla("game_events");
        public static net.minecraft.resources.ResourceKey ATTRIBUTES =
                vanilla("attributes");
        public static net.minecraft.resources.ResourceKey PAINTING_VARIANTS =
                vanilla("painting_variants");
        public static net.minecraft.resources.ResourceKey VILLAGER_PROFESSIONS =
                vanilla("villager_professions");
        public static net.minecraft.resources.ResourceKey DIMENSION_TYPES =
                vanilla("dimension_types");
        public static net.minecraft.resources.ResourceKey DAMAGE_TYPES =
                vanilla("damage_types");
        public static net.minecraft.resources.ResourceKey COMMAND_ARGUMENTS =
                keyOf("command_arguments");

        /** 真实 ResourceKey.createRegistryKey 同义：注册表名 = 位置 = neoforge:&lt;path&gt;（ROOT_REGISTRY_NAME 存根域省略）。 */
        private static net.minecraft.resources.ResourceKey keyOf(String path) {
            BehaviorProbe.record("net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.keyOf", "keyOf(String)");
            net.minecraft.resources.ResourceLocation name =
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("neoforge", path);
            return net.minecraft.resources.ResourceKey.of(name, name);
        }

        private static net.minecraft.resources.ResourceKey vanilla(String path) {
            BehaviorProbe.record("net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.vanilla", "vanilla(String)");
            net.minecraft.resources.ResourceLocation name =
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", path);
            return net.minecraft.resources.ResourceKey.of(name, name);
        }
    }
}
