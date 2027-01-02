package net.minecraft.resources;

/**
 * ResourceKey（内核桥接面，最后手段兜底类；宿主优先解析，见 ResourceLocation 注释）。
 * 真实语义：注册表键（registryKey + location）。1.21.1 真实类 akq<T>（字段：registry ResourceKey<? extends Registry<T>>、
 * location ResourceLocation；静态 ConcurrentMap 内部缓存（同 registry+location 恒同实例），无 equals/hashCode 覆写）。
 *
 * SA-8.12（Round 8）：补 static createRegistryKey(ResourceLocation)（SA-7.11 REQUEST #1；Mekanism SoundHandler
 *   MekanismAPI.registryKey NSME 同根）。javap 核对（akq.a(akr)，descriptor (Lakr;)Lakq，Signature
 *   <T:Ljava/lang/Object;>(Lakr;)Lakq<Ljz<TT;>;>;）：public static <T> ResourceKey<Registry<T>> createRegistryKey(ResourceLocation)
 *   = create(lu.a, location)，lu.a = new ResourceLocation("root") → registry() == minecraft:root。
 *   行为级：new ResourceKey（不做内部缓存 / 不覆写 equals，与真实方法面一致）。
 *   create(ResourceKey<? extends Registry<T>>, ResourceLocation) 泛型按真实 Signature 同步收紧（擦除面不变：
 *   (Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/resources/ResourceKey;）。
 */
public final class ResourceKey<T> {

    /** 真实 lu.a（Registries 根键名）：new ResourceLocation("root")。 */
    private static final ResourceLocation ROOT_REGISTRY_NAME = new ResourceLocation("root");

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

    /** 真实 akq.a(akq, akr)：<T> ResourceKey<T> create(ResourceKey<? extends Registry<T>> registryKey, ResourceLocation location)。 */
    public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registryKey,
            ResourceLocation location) {
        return new ResourceKey<>(registryKey.location(), location);
    }

    /**
     * 真实 akq.a(akr)：<T> ResourceKey<Registry<T>> createRegistryKey(ResourceLocation location)
     * = create(ROOT_REGISTRY_NAME, location)；Registries.X 常量即由此产生（registry() == minecraft:root）。
     */
    public static <T> ResourceKey<net.minecraft.core.Registry<T>> createRegistryKey(ResourceLocation location) {
        return new ResourceKey<>(ROOT_REGISTRY_NAME, location);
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
