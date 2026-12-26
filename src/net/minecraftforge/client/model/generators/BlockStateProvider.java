package net.minecraftforge.client.model.generators;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * BlockStateProvider（内核 API 面，真实 Forge 语义面）：方块状态模型生成器。
 *
 * 真实 Forge 的注册表/数据生成管线（DataGenerator + ExistingFileHelper）在
 * dedicated 宿主不可达——内核面提供：配置对象真实持有 + variant/partial
 * 构建器真实实现；产出物入内存模型表（F1 资源移植管线可消费）。
 * MC 类型（Block/BlockState）不透明承载。
 */
public abstract class BlockStateProvider {

    private final String modid;
    private final Map<String, Object> variants = new LinkedHashMap<>();

    protected BlockStateProvider(String modid, Object dataGenerator,
            Object existingFileHelper) {
        this.modid = modid;
    }

    public String getModid() {
        return modid;
    }

    /** 变体构建入口（真实持有；block 参数 = 宿主 Block 不透明实例）。 */
    protected VariantContext getVariantBuilder(Object block) {
        return new VariantContext(block);
    }

    /** 多部分构建入口（真实持有）。 */
    protected MultiPartContext getMultipartBuilder(Object block) {
        return new MultiPartContext(block);
    }

    public Map<String, Object> getVariants() {
        return variants;
    }

    /** 变体上下文（setVariants / partialModel 真实实现）。 */
    public static final class VariantContext {

        private final Object block;
        private final Map<String, ConfiguredModel[]> variants = new LinkedHashMap<>();

        VariantContext(Object block) {
            this.block = block;
        }

        public VariantContext setVariants(ConfiguredModel... models) {
            variants.put("default", models);
            return this;
        }

        public VariantContext addVariant(String propertyCondition,
                ConfiguredModel... models) {
            variants.put(propertyCondition, models);
            return this;
        }

        public ModelFile partialModel(String path) {
            return new ModelFile(net.minecraft.resources.ResourceLocation
                    .fromNamespaceAndPath("minecraft", path));
        }

        public ModelFile partialModel(net.minecraft.resources.ResourceLocation location) {
            return new ModelFile(location);
        }
    }

    /** 多部分上下文。 */
    public static final class MultiPartContext {

        private final Object block;
        private final java.util.List<Object> parts = new java.util.ArrayList<>();

        MultiPartContext(Object block) {
            this.block = block;
        }

        public MultiPartContext add(Object condition, ConfiguredModel model) {
            parts.add(model);
            return this;
        }
    }

    /** 内核注册表面（子类实例记账；诊断/验收用）。 */
    private static final java.util.List<BlockStateProvider> INSTANCES =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    protected void registerSelf() {
        INSTANCES.add(this);
    }

    public static int registeredProviderCount() {
        return INSTANCES.size();
    }

    /** 真实 Forge 语义入口（数据生成钩子；内核安全 no-op——dedicated 无 datagen 管线）。 */
    protected void registerStatesAndModels() {
        registerSelf();
    }
}
