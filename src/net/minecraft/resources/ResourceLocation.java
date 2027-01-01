package net.minecraft.resources;

/**
 * ResourceLocation（内核桥接面，最后手段兜底类）。
 *
 * 解析顺序（NexusClassLoader）：mod 舱 -> 宿主 -> 内核。宿主存在真实
 * ResourceLocation（未混淆宿主）时永远使用宿主类；本桥仅在宿主缺失
 * （混淆宿主上重映射链外引用 / 1.19.3+ 新类）时被解析。
 * 方法体对宿主实例保持不透明语义（Object 级操作，不触发跨加载器成员解析）。
 */
public class ResourceLocation {

    private final String namespace;
    private final String path;

    public ResourceLocation(String namespace, String path) {
        this.namespace = namespace == null ? "minecraft" : namespace;
        this.path = path;
    }

    public ResourceLocation(String combined) {
        int colon = combined == null ? -1 : combined.indexOf(':');
        if (colon >= 0) {
            this.namespace = combined.substring(0, colon);
            this.path = combined.substring(colon + 1);
        } else {
            this.namespace = "minecraft";
            this.path = combined;
        }
    }

    public static ResourceLocation fromNamespaceAndPath(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    /**
     * v9.6 R9-6 补充：真实 MC 1.21.1 API 面（moonlight ConfigBuilder.inferFeatureIcon
     * 等真实调用面）。语义：非法分量返回 null；本桥构造器不校验——恒返回实例。
     */
    public static ResourceLocation tryBuild(String namespace, String path) {
        if (namespace == null || path == null) {
            return null;
        }
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation parse(String combined) {
        return new ResourceLocation(combined);
    }

    public String getNamespace() {
        return namespace;
    }

    public String getPath() {
        return path;
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ResourceLocation other)) {
            return String.valueOf(o).equals(toString());
        }
        return namespace.equals(other.namespace) && path.equals(other.path);
    }

    @Override
    public int hashCode() {
        return toString().hashCode();
    }
}
