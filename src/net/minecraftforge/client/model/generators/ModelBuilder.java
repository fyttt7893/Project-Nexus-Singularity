package net.minecraftforge.client.model.generators;

/**
 * ModelBuilder（内核 API 面，真实 Forge 语义面）：模型构建器
 * （parent/texture/renderType 链式；泛型自类型模式与真实 Forge 一致）。
 */
public class ModelBuilder<T extends ModelBuilder<T>> extends ModelFile {

    private ModelFile parent;
    private final java.util.Map<String, String> textures = new java.util.LinkedHashMap<>();
    private String renderType;

    public ModelBuilder(net.minecraft.resources.ResourceLocation location) {
        super(location);
    }

    public T parent(ModelFile parent) {
        this.parent = parent;
        return (T) this;
    }

    public T texture(String key, String texture) {
        textures.put(key, texture);
        return (T) this;
    }

    public T texture(String key, net.minecraft.resources.ResourceLocation texture) {
        textures.put(key, String.valueOf(texture));
        return (T) this;
    }

    public T renderType(String renderType) {
        this.renderType = renderType;
        return (T) this;
    }

    public ModelFile getParent() {
        return parent;
    }

    public java.util.Map<String, String> getTextures() {
        return textures;
    }

    /** 真实 Forge 面：元素构建器（BlockModelBuilder.element() 返回；v5 手写面补全）。 */
    public static class ElementBuilder {

        private final java.util.Map<String, String> faces = new java.util.LinkedHashMap<>();
        private final ModelBuilder<?> owner;

        public ElementBuilder(ModelBuilder<?> owner) {
            this.owner = owner;
        }

        public ElementBuilder face(String dir, java.util.function.Consumer<FaceBuilder> face) {
            faces.put(dir, String.valueOf(dir));
            return this;
        }

        public ModelBuilder<?> end() {
            return owner;
        }

        public static class FaceBuilder {

            public FaceBuilder texture(String texture) {
                return this;
            }

            public FaceBuilder cullface(String cullface) {
                return this;
            }

            public ElementBuilder end() {
                return new ElementBuilder(null);
            }
        }
    }
}
