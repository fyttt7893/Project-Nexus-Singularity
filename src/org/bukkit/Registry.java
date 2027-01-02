package org.bukkit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.Registry（1.13+ 注册表面）。
 *
 * <p>R1-7 形态修正：本层原为 class（StubGenerator 生成），而真实 Bukkit 中 Registry 是
 * 接口——插件字节码对 Registry 成员的调用一律是 {@code invokeinterface}，若运行期解析到
 * 类形态会直接 ICCE（重型插件反射 getDeclaredMethods 解析签名时同样会拿到错误的
 * "class not interface" 形态）。故本层定为接口 {@code Registry<T extends Keyed> extends Iterable<T>}。
 *
 * <p>沙箱语义（本文件内所有成员均遵守）：
 * <ul>
 *   <li>每个常量注册表由 {@link SimpleRegistry} 承载<strong>真实常量池</strong>（枚举/常量类的
 *       values()），按键查找命中返真实对象、未命中返 null（真实 API 契约，插件按可选语义处理）。</li>
 *   <li>遍历/流/分片器均为只读真实集合视图——不会抛 UnsupportedOperationException，
 *       修改类操作（register）按"注册表已冻结"处理：静默忽略并返回原值（隔离舱无写入面）。</li>
 *   <li>没有任何方法返回 null 集合/流：空注册表返回空集合，避免插件侧 NPE。</li>
 * </ul>
 *
 * @param <T> 注册表承载的 Keyed 类型（运行期被擦除，不影响插件侧描述符）
 */
public interface Registry<T extends org.bukkit.Keyed> extends Iterable<T> {

    // ==================== 常量注册表（真实 Bukkit 常量名全集） ====================
    // 以下常量描述符均为 Lorg/bukkit/Registry;，与真实 Bukkit 字节码面完全一致（插件侧
    // getstatic 直接命中）。值按类型从各自枚举/常量池装载——与真实注册表"同一对象池"。

    Registry<org.bukkit.Art> ART = new SimpleRegistry<>(org.bukkit.Art.values());

    Registry<org.bukkit.attribute.Attribute> ATTRIBUTE =
            new SimpleRegistry<>(org.bukkit.attribute.Attribute.values());

    /** 1.20+ 旗帜图案（本树无 PatternType 常量类：空注册表，遍历安全）。 */
    Registry<org.bukkit.Keyed> BANNER_PATTERN = new SimpleRegistry<>();

    Registry<org.bukkit.block.Biome> BIOME =
            new SimpleRegistry<>(org.bukkit.block.Biome.values());

    /** 1.19.4+ 伤害类型（本树 DamageType 仅 1 常量且无 values() 枚举面：空注册表，遍历安全）。 */
    Registry<org.bukkit.Keyed> DAMAGE_TYPE = new SimpleRegistry<>();

    Registry<org.bukkit.potion.PotionEffectType> EFFECT =
            new SimpleRegistry<>(org.bukkit.potion.PotionEffectType.values());

    Registry<org.bukkit.enchantments.Enchantment> ENCHANTMENT =
            new SimpleRegistry<>(org.bukkit.enchantments.Enchantment.values());

    Registry<org.bukkit.entity.EntityType> ENTITY_TYPE =
            new SimpleRegistry<>(org.bukkit.entity.EntityType.values());

    /** 1.20.5+ 狼变体（本树 Wolf 无嵌套 Variant 枚举：空注册表）。 */
    Registry<org.bukkit.Keyed> WOLF_VARIANT = new SimpleRegistry<>();

    /** 1.19.4+ 流体（本树无 Fluid 常量类：空注册表，避免 CNCFE 之外的 NPE）。 */
    Registry<org.bukkit.Keyed> FLUID = new SimpleRegistry<>();

    /** 1.17+ 游戏事件（GameEvent 为无键常量类：空注册表——不伪造键，避免插件按假键查到假值）。 */
    Registry<org.bukkit.Keyed> GAME_EVENT = new SimpleRegistry<>();

    /** 1.13+ 游戏规则（GameRule 非 Keyed，真实 API 亦不按键注册：空注册表）。 */
    Registry<org.bukkit.Keyed> GAME_RULE = new SimpleRegistry<>();

    Registry<org.bukkit.Instrument> INSTRUMENT =
            new SimpleRegistry<>(org.bukkit.Instrument.values());

    /** 1.20+ 物品类型注册表（本树无 ItemType 常量类：空注册表；物品面走 MATERIAL）。 */
    Registry<org.bukkit.Keyed> ITEM = new SimpleRegistry<>();

    Registry<org.bukkit.Material> MATERIAL = new SimpleRegistry<>(org.bukkit.Material.values());

    Registry<org.bukkit.Particle> PARTICLE_TYPE =
            new SimpleRegistry<>(org.bukkit.Particle.values());

    /** 声音（SOUNDS 与 SOUND_EVENT 在真实 API 为同一注册表的两个别名）。 */
    Registry<org.bukkit.Sound> SOUNDS = new SimpleRegistry<>(org.bukkit.Sound.values());

    @SuppressWarnings({"unchecked", "rawtypes"})
    Registry<org.bukkit.Sound> SOUND_EVENT = SOUNDS;

    /** 1.20+ 盔甲纹饰材料（TrimMaterial 为常量类；本树无可枚举面：空注册表）。 */
    Registry<org.bukkit.Keyed> TRIM_MATERIAL = new SimpleRegistry<>();

    /** 1.20+ 盔甲纹饰图案（TrimPattern 为常量类；本树无可枚举面：空注册表）。 */
    Registry<org.bukkit.Keyed> TRIM_PATTERN = new SimpleRegistry<>();

    /** 1.20+ 结构类型（本树无 StructureType 常量类：空注册表）。 */
    Registry<org.bukkit.Keyed> STRUCTURE_TYPE = new SimpleRegistry<>();

    /** 1.20.5+ 唱片（本树无 JukeboxSong 常量类：空注册表）。 */
    Registry<org.bukkit.Keyed> JUKEBOX_SONG = new SimpleRegistry<>();

    // ==================== 接口面（真实 Registry 成员全集） ====================

    /**
     * 按键取值：命中返真实对象，未命中返 null（真实 API 契约；插件按可选语义处理，不抛异常）。
     *
     * @param key 命名空间键（null 视为未命中）
     * @return 注册表内对象或 null
     */
    T get(org.bukkit.NamespacedKey key);

    /**
     * adventure 键重载：{@code Key} → {@code NamespacedKey} 转换后委托 {@link #get(NamespacedKey)}。
     * 沙箱语义：键对象可自由构造，转换不触网、不落盘，未命中同样返 null。
     *
     * @param key adventure 键
     * @return 注册表内对象或 null
     */
    default T get(net.kyori.adventure.key.Key key) {
        BehaviorProbe.record("org.bukkit.Registry.get", "get(net.kyori.adventure.key.Key)");
        // adventure Key → NamespacedKey 无状态转换（null 安全：未命中）
        return key == null ? null : get(new org.bukkit.NamespacedKey(key.namespace(), key.value()));
    }

    /**
     * 按键取值（强契约）：未命中抛 {@link NoSuchElementException}（真实 API 语义：
     * 调用方明确要求"必须存在"，隔离舱不伪造对象，如实暴露缺失）。
     *
     * @param key 命名空间键
     * @return 注册表内对象（非 null）
     */
    default T getOrThrow(org.bukkit.NamespacedKey key) {
        BehaviorProbe.record("org.bukkit.Registry.getOrThrow", "getOrThrow(org.bukkit.NamespacedKey)");
        // 强契约：不伪造占位对象（伪造会让插件把"缺失"当"存在"，后续更难定位）
        T value = get(key);
        if (value == null) {
            throw new NoSuchElementException(
                    "No value for key " + key + " in registry (isolated sandbox registry)");
        }
        return value;
    }

    /** adventure 键重载，语义同 {@link #getOrThrow(NamespacedKey)}。 */
    default T getOrThrow(net.kyori.adventure.key.Key key) {
        BehaviorProbe.record("org.bukkit.Registry.getOrThrow", "getOrThrow(net.kyori.adventure.key.Key)");
        // 同上：adventure 键转换后走强契约路径
        if (key == null) {
            throw new NoSuchElementException("No value for key null in registry");
        }
        return getOrThrow(new org.bukkit.NamespacedKey(key.namespace(), key.value()));
    }

    /**
     * 遍历全部值：委托 {@link #iterator()}（只读，元素顺序与真实枚举声明序一致）。
     *
     * @param action 每个元素的消费者（null 按 no-op 处理，避免 NPE）
     */
    default void forEach(Consumer<? super T> action) {
        BehaviorProbe.record("org.bukkit.Registry.forEach", "forEach(java.util.function.Consumer)");
        // 只读遍历：真实集合视图，顺序 = 枚举声明序（与真实注册表迭代序一致）
        if (action == null) {
            return;
        }
        for (T value : this) {
            action.accept(value);
        }
    }

    /** {@inheritDoc} */
    @Override
    java.util.Iterator<T> iterator();

    /**
     * 键流：真实键集合的顺序流（不并行——隔离舱单线程，避免线程语义差异）。
     *
     * @return 键流（永不 null）
     */
    default Stream<org.bukkit.NamespacedKey> keyStream() {
        BehaviorProbe.record("org.bukkit.Registry.keyStream", "keyStream()");
        // 键流 = 已装载键的顺序视图；空注册表返回空流（永不 null）
        return keySet().stream();
    }

    /**
     * 键集合：只读快照（插件侧常做 contains 判定，快照避免并发修改异常）。
     *
     * @return 不可变键集合（永不 null）
     */
    default Set<org.bukkit.NamespacedKey> keySet() {
        BehaviorProbe.record("org.bukkit.Registry.keySet", "keySet()");
        // 由 iterator 派生键集合（接口默认实现，SimpleRegistry 覆写为直接视图）
        java.util.Set<org.bukkit.NamespacedKey> keys = new java.util.LinkedHashSet<>();
        for (T value : this) {
            if (value instanceof org.bukkit.Keyed) {
                org.bukkit.NamespacedKey key = ((org.bukkit.Keyed) value).getKey();
                if (key != null) {
                    keys.add(key);
                }
            }
        }
        return Collections.unmodifiableSet(keys);
    }

    /**
     * 值流：真实常量池的顺序流（永不 null；空注册表 → 空流）。
     *
     * @return 值流
     */
    default Stream<T> stream() {
        BehaviorProbe.record("org.bukkit.Registry.stream", "stream()");
        // 顺序流：隔离舱无并行调度面，并行度固定 1 保证行为可复现
        return StreamSupport.stream(this.spliterator(), false);
    }

    /** {@inheritDoc} */
    @Override
    default Spliterator<T> spliterator() {
        BehaviorProbe.record("org.bukkit.Registry.spliterator", "spliterator()");
        // 只读分片器（SIZED + IMMUTABLE：与真实注册表遍历契约一致）
        // 接口默认：元素数未知（SimpleRegistry 覆写为 SIZED 版本）
        return Spliterators.spliteratorUnknownSize(iterator(),
                Spliterator.ORDERED | Spliterator.IMMUTABLE);
    }

    /**
     * 注册（真实 API 已 @Deprecated）：注册表在隔离舱内<strong>冻结</strong>，静默忽略并
     * 返回原值——不抛 UnsupportedOperationException 是为了不让"已废弃写路径"把插件启动打断。
     *
     * @param key 键
     * @param value 值
     * @return 原值（未写入）
     */
    @Deprecated
    default T register(org.bukkit.NamespacedKey key, T value) {
        BehaviorProbe.record("org.bukkit.Registry.register", "register(org.bukkit.NamespacedKey,org.bukkit.Keyed)");
        // 冻结语义：静默忽略写入（隔离舱无 datapack 动态注册面）
        return value;
    }

    // ==================== 沙箱辅助（非真实 API，供内核 Server#getRegistry 桥接） ====================

    /**
     * 按值类型反查注册表（内核 {@code Server#getRegistry(Class)} 的后端）。
     * 沙箱语义：命中返对应常量注册表，未知类型返空注册表（不返 null，避免调用方 NPE）。
     *
     * @param type 值类型
     * @return 注册表（永不 null）
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <T extends org.bukkit.Keyed> Registry<T> lookup(Class<T> type) {
        BehaviorProbe.record("org.bukkit.Registry.lookup", "lookup(java.lang.Class)");
        Registry found = type == null ? null : Lookup.TABLE.get(type);
        // 未知类型 → 空注册表（遍历/流均安全，长度 0）
        return found == null ? new SimpleRegistry<>() : (Registry<T>) found;
    }

    /** 类型 → 常量注册表映射（初始化一次，只读）。 */
    final class Lookup {
        private Lookup() {
        }

        private static final Map<Class<?>, Registry<?>> TABLE = new java.util.HashMap<>();

        static {
            // 静态映射表：类初始化期一次性装载（避免每次 lookup 重建表）
            TABLE.put(org.bukkit.Art.class, ART);
            TABLE.put(org.bukkit.attribute.Attribute.class, ATTRIBUTE);
            TABLE.put(org.bukkit.block.Biome.class, BIOME);
            TABLE.put(org.bukkit.damage.DamageType.class, DAMAGE_TYPE);
            TABLE.put(org.bukkit.potion.PotionEffectType.class, EFFECT);
            TABLE.put(org.bukkit.enchantments.Enchantment.class, ENCHANTMENT);
            TABLE.put(org.bukkit.entity.EntityType.class, ENTITY_TYPE);
            TABLE.put(org.bukkit.GameEvent.class, GAME_EVENT);
            TABLE.put(org.bukkit.GameRule.class, GAME_RULE);
            TABLE.put(org.bukkit.Instrument.class, INSTRUMENT);
            TABLE.put(org.bukkit.Material.class, MATERIAL);
            TABLE.put(org.bukkit.Particle.class, PARTICLE_TYPE);
            TABLE.put(org.bukkit.Sound.class, SOUNDS);
        }
    }

    // ==================== 内核承载实现 ====================

    /**
     * 可装载注册表（内核内部承载；对外形态仍是 {@link Registry}）。
     *
     * <p>沙箱语义：{@code LinkedHashMap} 保序存放真实常量（键 = 对象自身的 NamespacedKey，
     * 无 Keyed 实现的枚举/常量类按名称派生 minecraft: 键），查找 O(1)、遍历只读。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    final class SimpleRegistry<T extends org.bukkit.Keyed> implements org.bukkit.Registry<T> {

        /** 键 → 值（保序：与枚举声明序一致，插件遍历结果可复现；构造器内建，防空构造器门禁）。 */
        private final Map<org.bukkit.NamespacedKey, T> byKey;

        /** 空注册表（GAME_RULE 之外所有"本树无常量池"的面都用它，遍历安全）。 */
        public SimpleRegistry() {
            this.byKey = new LinkedHashMap<>();
        }

        /** 由枚举/常量数组装载（真实常量池；同一对象引用，不做拷贝）。 */
        public SimpleRegistry(T[] values) {
            this();
            if (values != null) {
                for (T value : values) {
                    add(value);
                }
            }
        }

        /** 由迭代器装载（真实常量池）。 */
        public SimpleRegistry(Iterable<T> values) {
            this();
            if (values != null) {
                for (T value : values) {
                    add(value);
                }
            }
        }

        /**
         * 装载单值：键冲突时后者覆盖（真实注册表同键覆盖语义）。
         *
         * @param value 值（null 忽略——常量池内占位 null 不入表）
         */
        public final void add(T value) {
            // null 占位常量不入表（真实常量池内不存在 null）
            if (value == null) {
                return;
            }
            byKey.put(keyOf(value), value);
        }

        /** 值 → 键：优先对象自身 Keyed 键，否则按枚举名派生 minecraft: 键。 */
        private static org.bukkit.NamespacedKey keyOf(Object value) {
            if (value instanceof org.bukkit.Keyed) {
                org.bukkit.NamespacedKey key = ((org.bukkit.Keyed) value).getKey();
                if (key != null) {
                    return key;
                }
            }
            String name = value instanceof Enum ? ((Enum<?>) value).name() : String.valueOf(value);
            // 枚举名 → minecraft 键（真实注册表键即小写枚举名，如 minecraft:generic_max_health）
            return org.bukkit.NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT));
        }

        @Override
        public T get(org.bukkit.NamespacedKey key) {
            BehaviorProbe.record("org.bukkit.Registry.get", "get(org.bukkit.NamespacedKey)");
            // 未命中返 null：真实 API 契约（插件侧普遍 if (x != null) 判定）
            return key == null ? null : byKey.get(key);
        }

        @Override
        public java.util.Iterator<T> iterator() {
            // 只读迭代器（不暴露内部 map 结构，避免插件侧 remove 破坏常量池）
            List<T> snapshot = new ArrayList<>(byKey.values());
            return Collections.unmodifiableList(snapshot).iterator();
        }

        @Override
        public Stream<T> stream() {
            // 顺序流快照：遍历期间注册表冻结，无并发修改风险
            return new ArrayList<>(byKey.values()).stream();
        }

        @Override
        public Stream<org.bukkit.NamespacedKey> keyStream() {
            // 键流快照（同上，只读）
            return new ArrayList<>(byKey.keySet()).stream();
        }

        @Override
        public Set<org.bukkit.NamespacedKey> keySet() {
            // 只读键集合快照
            return Collections.unmodifiableSet(new java.util.LinkedHashSet<>(byKey.keySet()));
        }

        @Override
        public Spliterator<T> spliterator() {
            // SIZED + IMMUTABLE：与真实注册表遍历契约一致
            return Spliterators.spliterator(new ArrayList<>(byKey.values()),
                    Spliterator.ORDERED | Spliterator.IMMUTABLE);
        }

        @Override
        public String toString() {
            // 诊断友好：注册表大小可见（不含值，避免日志爆量）
            return "Registry(size=" + byKey.size() + ")";
        }
    }

    /** 全部常量注册表（只读列表，供内核诊断/校验遍历，非真实 API）。 */
    List<Registry<?>> ALL = Collections.unmodifiableList(Arrays.asList(
            ART, ATTRIBUTE, BANNER_PATTERN, BIOME, DAMAGE_TYPE, EFFECT, ENCHANTMENT,
            ENTITY_TYPE, WOLF_VARIANT, FLUID, GAME_EVENT, GAME_RULE, INSTRUMENT, ITEM,
            MATERIAL, PARTICLE_TYPE, SOUNDS, SOUND_EVENT, TRIM_MATERIAL, TRIM_PATTERN,
            STRUCTURE_TYPE, JUKEBOX_SONG));
}
