package net.minecraft.resources;

/**
 * ResourceKey（内核桥接面，最后手段兜底类；宿主优先解析，见 ResourceLocation 注释）。
 * 真实语义：注册表键（registryKey + location）。
 */
public final class ResourceKey<T> {

    private final ResourceLocation registryName;
    private final ResourceLocation location;

    private ResourceKey(ResourceLocation registryName, ResourceLocation location) {
        this.registryName = registryName;
        this.location = location;
    }

    public static ResourceKey<?> of(ResourceLocation registryName,
            ResourceLocation location) {
        return new ResourceKey<>(registryName, location);
    }

    public static <T> ResourceKey<T> create(ResourceKey<? extends T> registryKey,
            ResourceLocation location) {
        return new ResourceKey<>(registryKey.location(), location);
    }

    public ResourceLocation location() {
        return location;
    }

    public ResourceLocation registry() {
        return registryName;
    }

    @Override
    public String toString() {
        return registryName + "/" + location;
    }
}
