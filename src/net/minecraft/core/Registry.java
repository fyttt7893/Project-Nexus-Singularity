package net.minecraft.core;
import nexus.runtime.BehaviorProbe;

/**
 * Registry（内核桥接面，最后手段兜底类；宿主优先解析）。
 * 不透明标记接口：真实注册行为由宿主（宿主加载器命中时）或
 * nexus.translate.ContentInjector（F1 注入）承担。
 *
 * SA-7.5（Round 7）：0 方法标记接口 → 1.21.1 mojmap 全方法面（审计源 mappings `Registry -> jz` + javap jz）。
 * SA-7.1（Round 7）合并：本轮任务清单亦把 Registry.java 列入 SA-7.1 领地（SA-6.15 #7/#8：Jade 引用 Registry.byNameCodec /
 * getKey / get(ResourceLocation) / get(ResourceKey) / getOptional / asHolderIdMap），SA-7.1 首版写入时覆盖了 SA-7.5 已落地的
 * 全方法面版本 —— 本文件按 SA-7.5 编译产物（/tmp/sa7_5_classes…/Registry.class，javap 逐成员）**完整复原其 39 default +
 * 5 static + getIdOrThrow + 36 个 1.20.1 SRG 别名**，并仅替换 byNameCodec() 为行为级实现（见下）。
 *
 * 设计口径（SA-7.5）：全 default 而非真实 abstract/default 混合——JVM invokeinterface 解析只要求方法存在于接口，
 * abstract/default 链接等价（NSME 同消）；若按真实拆分声明 abstract，`-sourcepath` 隐式编译会把 WritableRegistry /
 * DefaultedRegistry 等既有实现类拉进来报「未实现抽象方法」。空语义取值按真实可空性（get→null、getOptional/getHolder→
 * Optional.empty()、keySet/entrySet→emptySet、containsKey→false、getOrThrow/getHolderOrThrow→IllegalStateException、
 * registryLifecycle→stable()、freeze→this）。真实实现类 MappedRegistry<T>（SA-7.5 行为化）按擦除等价覆写值面方法。
 * getId 不在此声明：存根 IdMap 为非泛型接口且已有 default int getId(Object)，重复声明 name-clash；invokeinterface
 * Registry.getId(Object) 沿超接口解析到 IdMap.getId，描述符与真实 getId(T) 擦除一致。
 */
public interface Registry<T> extends com.mojang.serialization.Keyable, net.minecraft.core.IdMap, net.minecraft.core.RegistryLoaderMarker {

    // ------------------------------------------------------------------ 1.21.1 实例方法面

    /** NeoForge Registry.key()（vanilla registryKey()）。空注册表 → null（MappedRegistry 返回 ctor 注入值）。 */
    default net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<T>> key() {
        BehaviorProbe.record("net.minecraft.core.Registry.key", "key()");
        return null;
    }

    /**
     * 真实 jz.r()（default）：以注册名（ResourceLocation）编解码条目的 Codec——解码经 get(ResourceLocation)，编码经 getKey(T)。
     * SA-7.1 行为级实现：ResourceLocation.CODEC 为名称骨架、本接口 get/getKey 多态映射——在 MappedRegistry 上即为真实行为，
     * 空注册表上返回 DataResult.error（非 null）。Jade WailaCommonRegistration 引用 DefaultedRegistry.byNameCodec()。
     */
    default com.mojang.serialization.Codec<T> byNameCodec() {
        return net.minecraft.resources.ResourceLocation.CODEC.flatXmap(
                (java.util.function.Function<net.minecraft.resources.ResourceLocation, com.mojang.serialization.DataResult<T>>) (location) -> {
                    T value = this.get(location);
                    return value == null
                            ? com.mojang.serialization.DataResult.error(() -> "Unknown registry key: " + location)
                            : com.mojang.serialization.DataResult.success(value);
                },
                (java.util.function.Function<T, com.mojang.serialization.DataResult<net.minecraft.resources.ResourceLocation>>) (value) -> {
                    net.minecraft.resources.ResourceLocation key = this.getKey(value);
                    return key == null
                            ? com.mojang.serialization.DataResult.error(() -> "Unknown registry value: " + value)
                            : com.mojang.serialization.DataResult.success(key);
                });
    }

    /** 真实 jz.s()：Codec<Holder<T>>（ReferenceHolderByIdCodec）。桩 Holder$Reference 无构造路径 → null。 */
    default com.mojang.serialization.Codec<net.minecraft.core.Holder> holderByNameCodec() {
        BehaviorProbe.record("net.minecraft.core.Registry.holderByNameCodec", "holderByNameCodec()");
        return null;
    }

    /** 真实 Keyable.keys(DynamicOps)：keySet().stream().map(ops::createString)。 */
    @Override
    default <U> java.util.stream.Stream<U> keys(com.mojang.serialization.DynamicOps<U> p0) {
        return this.keySet().stream().map(p_123016_ -> p0.createString(p_123016_.toString()));
    }

    /** 真实 jz.b(Object)：条目 → 注册名（未注册 → null）。 */
    default net.minecraft.resources.ResourceLocation getKey(T p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.getKey", "getKey()");
        return null;
    }

    /** 真实 jz.d(Object)：条目 → 注册表键（未注册 → Optional.empty()）。 */
    default java.util.Optional<net.minecraft.resources.ResourceKey<T>> getResourceKey(T p0) {
        return java.util.Optional.empty();
    }

    /** 真实 jz.a(ResourceKey)：按注册表键取条目 = get(key.location())。 */
    default T get(net.minecraft.resources.ResourceKey<T> p0) {
        return p0 == null ? null : this.get(p0.location());
    }

    /** 真实 jz.a(ResourceLocation)：按注册名取条目（未知 → null）。 */
    default T get(net.minecraft.resources.ResourceLocation p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.get", "get()");
        return null;
    }

    default java.util.Optional<net.minecraft.core.RegistrationInfo> registrationInfo(net.minecraft.resources.ResourceKey<T> p0) {
        return java.util.Optional.empty();
    }

    default com.mojang.serialization.Lifecycle registryLifecycle() {
        return com.mojang.serialization.Lifecycle.stable();
    }

    /** 真实 jz.b(ResourceLocation)：Optional 形态的 get（非 null）。 */
    default java.util.Optional<T> getOptional(net.minecraft.resources.ResourceLocation p0) {
        return java.util.Optional.ofNullable(this.get(p0));
    }

    default java.util.Optional<T> getOptional(net.minecraft.resources.ResourceKey<T> p0) {
        return java.util.Optional.ofNullable(this.get(p0));
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getAny() {
        return java.util.Optional.empty();
    }

    /** 真实 jz.f(ResourceKey)：缺失时 IllegalStateException("Missing key in ...")。 */
    default T getOrThrow(net.minecraft.resources.ResourceKey<T> p0) {
        T t = this.get(p0);
        if (t == null) {
            throw new IllegalStateException("Missing key in " + this + ": " + p0);
        }
        return t;
    }

    public default java.util.Set<net.minecraft.resources.ResourceLocation> keySet() {
        return java.util.Collections.emptySet();
    }

    public default java.util.Set<java.util.Map.Entry<net.minecraft.resources.ResourceKey<T>, T>> entrySet() {
        return java.util.Collections.emptySet();
    }

    public default java.util.Set<net.minecraft.resources.ResourceKey<T>> registryKeySet() {
        return java.util.Collections.emptySet();
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getRandom(net.minecraft.util.RandomSource p0) {
        return java.util.Optional.empty();
    }

    /** 真实 jz.t()：StreamSupport.stream(spliterator(), false)——经 MappedRegistry 的 iterator 即为真实条目流。 */
    public default java.util.stream.Stream<T> stream() {
        return java.util.stream.StreamSupport.stream(java.util.Spliterators.spliteratorUnknownSize(this.iterator(), 0), false);
    }

    public default boolean containsKey(net.minecraft.resources.ResourceLocation p0) {
        return this.keySet().contains(p0);
    }

    public default boolean containsKey(net.minecraft.resources.ResourceKey<T> p0) {
        return this.containsKey(p0.location());
    }

    public default net.minecraft.core.Registry<T> freeze() {
        return this;
    }

    default net.minecraft.core.Holder$Reference createIntrusiveHolder(T p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.createIntrusiveHolder", "createIntrusiveHolder()");
        return null;
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getHolder(int p0) {
        return java.util.Optional.empty();
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getHolder(net.minecraft.resources.ResourceLocation p0) {
        return java.util.Optional.empty();
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getHolder(net.minecraft.resources.ResourceKey<T> p0) {
        return java.util.Optional.empty();
    }

    default net.minecraft.core.Holder wrapAsHolder(T p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.wrapAsHolder", "wrapAsHolder()");
        return null;
    }

    /** 真实 jz.getHolderOrThrow：缺失时 IllegalStateException。 */
    default net.minecraft.core.Holder$Reference getHolderOrThrow(net.minecraft.resources.ResourceKey<T> p0) {
        throw new IllegalStateException("Missing key in " + this + ": " + p0);
    }

    public default java.util.stream.Stream<net.minecraft.core.Holder$Reference> holders() {
        return java.util.stream.Stream.empty();
    }

    default java.util.Optional<net.minecraft.core.HolderSet$Named> getTag(net.minecraft.tags.TagKey p0) {
        return java.util.Optional.empty();
    }

    public default java.lang.Iterable<net.minecraft.core.Holder> getTagOrEmpty(net.minecraft.tags.TagKey p0) {
        return java.util.Collections.emptyList();
    }

    default java.util.Optional<net.minecraft.core.Holder$Reference> getRandomElementOf(net.minecraft.tags.TagKey p0, net.minecraft.util.RandomSource p1) {
        return java.util.Optional.empty();
    }

    default net.minecraft.core.HolderSet$Named getOrCreateTag(net.minecraft.tags.TagKey p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.getOrCreateTag", "getOrCreateTag()");
        return null;
    }

    public default java.util.stream.Stream<com.mojang.datafixers.util.Pair<net.minecraft.tags.TagKey, java.util.List<net.minecraft.core.Holder>>> getTags() {
        return java.util.stream.Stream.empty();
    }

    public default java.util.stream.Stream<net.minecraft.tags.TagKey> getTagNames() {
        return java.util.stream.Stream.empty();
    }

    public default void resetTags() {
        BehaviorProbe.record("net.minecraft.core.Registry.resetTags", "resetTags()");
    }

    public default void bindTags(java.util.Map<net.minecraft.tags.TagKey, java.util.List<net.minecraft.core.Holder>> p0) {
        BehaviorProbe.record("net.minecraft.core.Registry.bindTags", "bindTags()");
    }

    /** 真实 jz.v()：Holder 视图的 IdMap（本桩 Holder$Reference 无构造路径，按本注册表的 id/value 面投影）。 */
    public default net.minecraft.core.IdMap asHolderIdMap() {
        final Registry<T> registry = this;
        return new net.minecraft.core.IdMap() {
            @Override
            public java.lang.Object byId(int p0) {
                return registry.byId(p0);
            }

            @Override
            public int getId(java.lang.Object p0) {
                return registry.getId(p0);
            }

            @Override
            public java.util.Iterator iterator() {
                return registry.iterator();
            }
        };
    }

    default net.minecraft.core.HolderOwner holderOwner() {
        BehaviorProbe.record("net.minecraft.core.Registry.holderOwner", "holderOwner()");
        return null;
    }

    default net.minecraft.core.HolderLookup$RegistryLookup asLookup() {
        BehaviorProbe.record("net.minecraft.core.Registry.asLookup", "asLookup()");
        return null;
    }

    default net.minecraft.core.HolderLookup$RegistryLookup asTagAddingLookup() {
        BehaviorProbe.record("net.minecraft.core.Registry.asTagAddingLookup", "asTagAddingLookup()");
        return null;
    }

    // ------------------------------------------------------------------ 1.21.1 静态注册辅助
    // 真实：registry.registerMapping(key, value, RegistrationInfo.BUILT_IN)；桩经 WritableRegistry.register（MappedRegistry 真实登记）。

    public static <T> T register(net.minecraft.core.Registry<? super T> p0, java.lang.String p1, T p2) {
        net.minecraft.core.Registry registry = p0;
        return (T) register(registry, net.minecraft.resources.ResourceLocation.withDefaultNamespace(p1), p2);
    }

    public static <V, T extends V> T register(net.minecraft.core.Registry<V> p0, net.minecraft.resources.ResourceLocation p1, T p2) {
        // 桩 ResourceKey.create 的通配上界为 <? extends T>（真实为 <? extends Registry<T>>），需 raw 过渡。
        net.minecraft.resources.ResourceKey resourcekey = net.minecraft.resources.ResourceKey.create(p0.key(), p1);
        return (T) register(p0, resourcekey, p2);
    }

    public static <V, T extends V> T register(net.minecraft.core.Registry<V> p0, net.minecraft.resources.ResourceKey<V> p1, T p2) {
        if (p0 instanceof net.minecraft.core.WritableRegistry writableregistry) {
            writableregistry.register(p1, p2, net.minecraft.core.RegistrationInfo.BUILT_IN);
        }
        return p2;
    }

    public static <T> net.minecraft.core.Holder$Reference registerForHolder(net.minecraft.core.Registry<T> p0, net.minecraft.resources.ResourceKey<T> p1, T p2) {
        if (p0 instanceof net.minecraft.core.WritableRegistry writableregistry) {
            return writableregistry.register(p1, p2, net.minecraft.core.RegistrationInfo.BUILT_IN);
        }
        return null;
    }

    public static <T> net.minecraft.core.Holder$Reference registerForHolder(net.minecraft.core.Registry<T> p0, net.minecraft.resources.ResourceLocation p1, T p2) {
        net.minecraft.resources.ResourceKey resourcekey = net.minecraft.resources.ResourceKey.create(p0.key(), p1);
        return registerForHolder(p0, resourcekey, p2);
    }

    /** 真实 jr.getIdOrThrow(T)：-1 时 IllegalStateException（存根 IdMap 缺席，兜底保链接）。 */
    public default int getIdOrThrow(T p0) {
        int i = this.getId(p0);
        if (i == -1) {
            throw new IllegalStateException("Missing id for " + p0 + " in " + this);
        }
        return i;
    }

    // ------------------------------------------------------------------ 1.20.1 Forge SRG 别名（委托同语义 mojmap 方法）

    public default net.minecraft.resources.ResourceKey m_123023_() {
        return key();
    }

    public default com.mojang.serialization.Codec m_194605_() {
        return byNameCodec();
    }

    public default com.mojang.serialization.Codec m_206110_() {
        return holderByNameCodec();
    }

    public default net.minecraft.resources.ResourceLocation m_7981_(java.lang.Object p0) {
        return getKey((T) p0);
    }

    public default java.util.Optional m_7854_(java.lang.Object p0) {
        return getResourceKey((T) p0);
    }

    public default int m_7447_(java.lang.Object p0) {
        return getId(p0);
    }

    public default java.lang.Object m_6246_(net.minecraft.resources.ResourceKey p0) {
        return get(p0);
    }

    public default java.lang.Object m_7745_(net.minecraft.resources.ResourceLocation p0) {
        return get(p0);
    }

    public default com.mojang.serialization.Lifecycle m_203658_() {
        return registryLifecycle();
    }

    /** 1.20.1 专有 Registry.lifecycle(Object)。 */
    public default com.mojang.serialization.Lifecycle m_6228_(java.lang.Object p0) {
        return registryLifecycle();
    }

    public default java.util.Optional m_6612_(net.minecraft.resources.ResourceLocation p0) {
        return getOptional(p0);
    }

    public default java.util.Optional m_123009_(net.minecraft.resources.ResourceKey p0) {
        return getOptional(p0);
    }

    public default java.lang.Object m_123013_(net.minecraft.resources.ResourceKey p0) {
        return getOrThrow(p0);
    }

    public default java.util.Set m_6566_() {
        return keySet();
    }

    public default java.util.Set m_6579_() {
        return entrySet();
    }

    public default java.util.Set m_214010_() {
        return registryKeySet();
    }

    public default java.util.Optional m_213642_(net.minecraft.util.RandomSource p0) {
        return getRandom(p0);
    }

    public default java.util.stream.Stream m_123024_() {
        return stream();
    }

    public default boolean m_7804_(net.minecraft.resources.ResourceLocation p0) {
        return containsKey(p0);
    }

    public default boolean m_142003_(net.minecraft.resources.ResourceKey p0) {
        return containsKey(p0);
    }

    public default net.minecraft.core.Registry m_203521_() {
        return freeze();
    }

    public default net.minecraft.core.Holder$Reference m_203693_(java.lang.Object p0) {
        return createIntrusiveHolder((T) p0);
    }

    public default java.util.Optional m_203300_(int p0) {
        return getHolder(p0);
    }

    public default java.util.Optional m_203636_(net.minecraft.resources.ResourceKey p0) {
        return getHolder(p0);
    }

    public default net.minecraft.core.Holder m_263177_(java.lang.Object p0) {
        return wrapAsHolder((T) p0);
    }

    public default net.minecraft.core.Holder$Reference m_246971_(net.minecraft.resources.ResourceKey p0) {
        return getHolderOrThrow(p0);
    }

    public default java.util.stream.Stream m_203611_() {
        return holders();
    }

    public default java.util.Optional m_203431_(net.minecraft.tags.TagKey p0) {
        return getTag(p0);
    }

    public default java.lang.Iterable m_206058_(net.minecraft.tags.TagKey p0) {
        return getTagOrEmpty(p0);
    }

    public default net.minecraft.core.HolderSet$Named m_203561_(net.minecraft.tags.TagKey p0) {
        return getOrCreateTag(p0);
    }

    public default java.util.stream.Stream m_203612_() {
        return getTags();
    }

    public default java.util.stream.Stream m_203613_() {
        return getTagNames();
    }

    public default void m_203635_() {
        resetTags();
    }

    public default net.minecraft.core.IdMap m_206115_() {
        return asHolderIdMap();
    }

    public default net.minecraft.core.HolderOwner m_255331_() {
        return holderOwner();
    }

    public default net.minecraft.core.HolderLookup$RegistryLookup m_255303_() {
        return asLookup();
    }

    public default net.minecraft.core.HolderLookup$RegistryLookup m_255014_() {
        return asTagAddingLookup();
    }

    public static <T> java.lang.Object m_122961_(net.minecraft.core.Registry<? super T> p0, java.lang.String p1, T p2) {
        return register(p0, p1, p2);
    }

    public static <V, T extends V> java.lang.Object m_194579_(net.minecraft.core.Registry<V> p0, net.minecraft.resources.ResourceLocation p1, T p2) {
        return register(p0, p1, p2);
    }

    public static <V, T extends V> java.lang.Object m_122965_(net.minecraft.core.Registry<V> p0, net.minecraft.resources.ResourceKey<V> p1, T p2) {
        return register(p0, p1, p2);
    }

    public static <T> net.minecraft.core.Holder$Reference m_263175_(net.minecraft.core.Registry<T> p0, net.minecraft.resources.ResourceKey<T> p1, T p2) {
        return registerForHolder(p0, p1, p2);
    }

    public static <T> net.minecraft.core.Holder$Reference m_263174_(net.minecraft.core.Registry<T> p0, net.minecraft.resources.ResourceLocation p1, T p2) {
        return registerForHolder(p0, p1, p2);
    }
}
