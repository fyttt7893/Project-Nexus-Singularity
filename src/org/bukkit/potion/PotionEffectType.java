package org.bukkit.potion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.PotionEffectType（药水效果类型常量池 + 值缓存）。
 *
 * <p>R1-7 行为级补全：原生成面每个常量都是 {@code new PotionEffectType()}（id=0、
 * name=null、key=null），重型插件（MythicMobs、 mcMMO、Essentials）反射解析签名后调用
 * {@code getName()/getId()/getKey()} 会拿到 null → 后续 NPE。本版给每个常量装上
 * <strong>真实 id / 真实注册名 / 真实 NamespacedKey</strong>，并提供 {@link #values()}、
 * {@link #getById(int)}、{@link #getByName(String)} 三个值缓存入口（同一对象池）。
 *
 * <p>沙箱语义：常量池在类初始化期冻结（与真实 Bukkit 一致——效果类型由 vanilla 注册表
 * 提供，运行期不可增删）；所有查找均为内存查表，未命中返 null（真实 API 契约）。
 */
public class PotionEffectType implements org.bukkit.Keyed {

    // ==================== 常量池（真实 Bukkit 注册名 + legacy 数字 id） ====================
    // id 采用 vanilla 1.20.4 的 legacy 数字 id（1..33）；1.20.5+ 新增效果按声明序接续
    // 34..40（现代版本以 NamespacedKey 为身份，数字 id 仅为兼容遗留序列化）。

    public static final PotionEffectType SPEED = new PotionEffectType(1, "speed");
    public static final PotionEffectType SLOWNESS = new PotionEffectType(2, "slowness");
    public static final PotionEffectType HASTE = new PotionEffectType(3, "haste");
    public static final PotionEffectType MINING_FATIGUE = new PotionEffectType(4, "mining_fatigue");
    public static final PotionEffectType STRENGTH = new PotionEffectType(5, "strength");
    public static final PotionEffectType INSTANT_HEALTH = new PotionEffectType(6, "instant_health");
    public static final PotionEffectType INSTANT_DAMAGE = new PotionEffectType(7, "instant_damage");
    public static final PotionEffectType JUMP_BOOST = new PotionEffectType(8, "jump_boost");
    public static final PotionEffectType NAUSEA = new PotionEffectType(9, "nausea");
    public static final PotionEffectType REGENERATION = new PotionEffectType(10, "regeneration");
    public static final PotionEffectType RESISTANCE = new PotionEffectType(11, "resistance");
    public static final PotionEffectType FIRE_RESISTANCE = new PotionEffectType(12, "fire_resistance");
    public static final PotionEffectType WATER_BREATHING = new PotionEffectType(13, "water_breathing");
    public static final PotionEffectType INVISIBILITY = new PotionEffectType(14, "invisibility");
    public static final PotionEffectType BLINDNESS = new PotionEffectType(15, "blindness");
    public static final PotionEffectType NIGHT_VISION = new PotionEffectType(16, "night_vision");
    public static final PotionEffectType HUNGER = new PotionEffectType(17, "hunger");
    public static final PotionEffectType WEAKNESS = new PotionEffectType(18, "weakness");
    public static final PotionEffectType POISON = new PotionEffectType(19, "poison");
    public static final PotionEffectType WITHER = new PotionEffectType(20, "wither");
    public static final PotionEffectType HEALTH_BOOST = new PotionEffectType(21, "health_boost");
    public static final PotionEffectType ABSORPTION = new PotionEffectType(22, "absorption");
    public static final PotionEffectType SATURATION = new PotionEffectType(23, "saturation");
    public static final PotionEffectType GLOWING = new PotionEffectType(24, "glowing");
    public static final PotionEffectType LEVITATION = new PotionEffectType(25, "levitation");
    public static final PotionEffectType LUCK = new PotionEffectType(26, "luck");
    public static final PotionEffectType UNLUCK = new PotionEffectType(27, "unluck");
    public static final PotionEffectType SLOW_FALLING = new PotionEffectType(28, "slow_falling");
    public static final PotionEffectType CONDUIT_POWER = new PotionEffectType(29, "conduit_power");
    public static final PotionEffectType DOLPHINS_GRACE = new PotionEffectType(30, "dolphins_grace");
    public static final PotionEffectType BAD_OMEN = new PotionEffectType(31, "bad_omen");
    public static final PotionEffectType HERO_OF_THE_VILLAGE = new PotionEffectType(32, "hero_of_the_village");
    public static final PotionEffectType DARKNESS = new PotionEffectType(33, "darkness");
    // 1.20.5+ 新增（trial chambers 一族）
    public static final PotionEffectType WEAVING = new PotionEffectType(34, "weaving");
    public static final PotionEffectType OOZING = new PotionEffectType(35, "oozing");
    public static final PotionEffectType INFESTED = new PotionEffectType(36, "infested");
    public static final PotionEffectType TRIAL_OMEN = new PotionEffectType(37, "trial_omen");
    public static final PotionEffectType WIND_CHARGED = new PotionEffectType(38, "wind_charged");
    // 1.21.x 新增
    public static final PotionEffectType BREATH_OF_THE_NAUTILUS =
            new PotionEffectType(39, "breath_of_the_nautilus");
    public static final PotionEffectType FREEZING = new PotionEffectType(40, "freezing");

    // ==================== 实例状态（真实 id / 注册名 / 键） ====================

    /** legacy 数字 id（vanilla 注册表 id；1.20.5+ 效果按声明序接续）。 */
    private final int id;

    /** 真实注册名（如 "speed"），{@link #getName()} 直接返回。 */
    private final String name;

    /** NamespacedKey（minecraft:<注册名>），{@link #getKey()} 直接返回。 */
    private final org.bukkit.NamespacedKey key;

    /** 生成面兼容构造：无状态形态（id=0、name=null——仅在反射 newInstance 时出现）。 */
    public PotionEffectType() {
        this(0, null);
    }

    /** 真实 API 已 @Deprecated 的构造：仅 legacy id。 */
    @Deprecated
    public PotionEffectType(int id) {
        this(id, null);
    }

    /** 内核常量池构造：id + 注册名（键按注册名派生）。 */
    public PotionEffectType(int id, String name) {
        this.id = id;
        this.name = name;
        this.key = name == null ? null : org.bukkit.NamespacedKey.minecraft(name);
    }

    /** 现代构造（1.20.5+）：显式键 + legacy id。 */
    public PotionEffectType(org.bukkit.NamespacedKey key, int id) {
        this.id = id;
        this.name = key == null ? null : key.getKey();
        this.key = key;
    }

    /** 现代构造（1.20.5+）：显式键 + 注册名 + legacy id。 */
    public PotionEffectType(org.bukkit.NamespacedKey key, String name, int id) {
        this.id = id;
        this.name = name;
        this.key = key;
    }

    // ==================== 值缓存（同一对象池，内存查表） ====================

    /** 全部效果的只读列表（真实 Bukkit 常量声明序）。 */
    private static final List<PotionEffectType> VALUES;

    /** 注册名 → 效果（大小写不敏感查表；真实 getByName 即按名查）。 */
    private static final Map<String, PotionEffectType> BY_NAME = new LinkedHashMap<>();

    /** legacy id → 效果（getById 查表）。 */
    private static final Map<Integer, PotionEffectType> BY_ID = new LinkedHashMap<>();

    static {
        List<PotionEffectType> all = new ArrayList<>();
        Collections.addAll(all,
                SPEED, SLOWNESS, HASTE, MINING_FATIGUE, STRENGTH, INSTANT_HEALTH,
                INSTANT_DAMAGE, JUMP_BOOST, NAUSEA, REGENERATION, RESISTANCE,
                FIRE_RESISTANCE, WATER_BREATHING, INVISIBILITY, BLINDNESS, NIGHT_VISION,
                HUNGER, WEAKNESS, POISON, WITHER, HEALTH_BOOST, ABSORPTION, SATURATION,
                GLOWING, LEVITATION, LUCK, UNLUCK, SLOW_FALLING, CONDUIT_POWER,
                DOLPHINS_GRACE, BAD_OMEN, HERO_OF_THE_VILLAGE, DARKNESS, WEAVING, OOZING,
                INFESTED, TRIAL_OMEN, WIND_CHARGED, BREATH_OF_THE_NAUTILUS, FREEZING);
        for (PotionEffectType type : all) {
            // 常量池内 null 占位（理论上不存在）不入表，保证 values() 无 null 元素
            if (type == null) {
                continue;
            }
            if (type.name != null) {
                BY_NAME.put(type.name, type);
                BY_NAME.put(type.name.toUpperCase(Locale.ROOT), type);
            }
            if (type.id > 0) {
                BY_ID.put(type.id, type);
            }
        }
        VALUES = Collections.unmodifiableList(all);
    }

    /**
     * 全部效果类型（真实常量声明序的只读数组拷贝）。
     * 沙箱语义：每次返回新数组（防止插件侧改写常量池），元素为同一常量对象。
     *
     * @return 非空数组（40 项）
     */
    public static PotionEffectType[] values() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.values", "values()");
        // 新数组拷贝：插件侧可安全排序/裁剪，不会污染常量池
        return VALUES.toArray(new PotionEffectType[0]);
    }

    /**
     * 按 legacy 数字 id 查效果。
     * 沙箱语义：内存查表 O(1)，未命中返 null（真实 API 契约）。
     *
     * @param id legacy id
     * @return 效果类型或 null
     */
    public static PotionEffectType getById(int id) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getById", "getById(int)");
        // 未命中返 null：插件（序列化/旧存档读取）按可选语义处理
        return BY_ID.get(id);
    }

    /**
     * 按注册名查效果（大小写不敏感）。
     * 沙箱语义：注册名/大写常量名双索引查表，未命中返 null（真实 API 契约）。
     *
     * @param name 效果名（"speed" 或 "SPEED"）
     * @return 效果类型或 null
     */
    public static PotionEffectType getByName(String name) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getByName", "getByName(java.lang.String)");
        // null/未命中 → null（真实契约）；大小写不敏感匹配真实行为
        if (name == null) {
            return null;
        }
        PotionEffectType hit = BY_NAME.get(name);
        // 兜底：按小写注册名再查一次（兼容 "Speed" 这类混合大小写）
        return hit != null ? hit : BY_NAME.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * legacy 数字 id。
     * 沙箱语义：返回真实 vanilla id（1.20.5+ 新增效果按声明序接续）。
     *
     * @return 数字 id
     */
    public int getId() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getId", "getId()");
        // 真实 id：供旧版序列化（PotionEffect#serialize）与 Tab 补全使用
        return id;
    }

    /**
     * 效果注册名（如 "speed"）。
     * 沙箱语义：返回真实注册名；无状态实例返 null（仅反射 newInstance 场景）。
     *
     * @return 注册名或 null
     */
    public String getName() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getName", "getName()");
        // 真实注册名：插件常拿它做配置键/日志，绝不能返回 null（常量池内不会）
        return name;
    }

    /**
     * 效果键（minecraft:<注册名>）。
     * 沙箱语义：返回真实 NamespacedKey；无状态实例返 null。
     *
     * @return 键或 null
     */
    @Override
    public org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getKey", "getKey()");
        // 真实键：Registry.EFFECT 装载与 DataFixerUpper 序列化依赖它
        return key;
    }

    /**
     * 效果分类（1.20.5+）：按 vanilla 分类表返回。
     * 沙箱语义：静态分类表（与 vanilla 一致），不需要宿主状态。
     *
     * @return 分类（永不 null）
     */
    public Category getCategory() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getCategory", "getCategory()");
        // 静态分类表：负面效果 HARMFUL、增益类 BENEFICIAL、其余 NEUTRAL（与 vanilla 一致）
        return CATEGORY_BY_NAME.containsKey(name) ? CATEGORY_BY_NAME.get(name) : Category.NEUTRAL;
    }

    /**
     * 效果颜色（粒子/图标用，vanilla 固定色）。
     * 沙箱语义：按分类给默认色（真实颜色由宿主资源包决定，隔离舱无粒子渲染面）。
     *
     * @return 非零 ARGB 颜色
     */
    public java.awt.Color getColor() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getColor", "getColor()");
        // 分类默认色：BENEFICAL 青、HARMFUL 红、NEUTRAL 灰（隔离舱无粒子渲染面，取稳定值）
        switch (getCategory()) {
            case BENEFICIAL:
                return new java.awt.Color(0x7CAFC6);
            case HARMFUL:
                return new java.awt.Color(0xC6557C);
            default:
                return new java.awt.Color(0x9C9C9C);
        }
    }

    /**
     * 是否瞬时效果（instant_health / instant_damage）。
     * 沙箱语义：静态判定（vanilla 语义：瞬时效果不随 tick 衰减）。
     *
     * @return true 表示瞬时
     */
    public boolean isInstant() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.isInstant", "isInstant()");
        // 瞬时效果 = 治疗/伤害两类（vanilla 语义；其余均按 tick 计时）
        return this == INSTANT_HEALTH || this == INSTANT_DAMAGE;
    }

    /**
     * 持续时间倍率（vanilla：instant 类为 1.0，其余 1.0；保留扩展位）。
     * 沙箱语义：恒 1.0（隔离舱不做倍率修正，避免与真实存档时长产生偏差）。
     *
     * @return 1.0
     */
    public double getDurationModifier() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.getDurationModifier",
                "getDurationModifier()");
        // 恒 1.0：不做时长修正（真实 API 该值仅个别扩展使用）
        return 1.0d;
    }

    /**
     * 由本类型构造药水效果实例。
     * 沙箱语义：返回真实状态对象（类型/时长/倍率持久化在实例内，不触网、不改宿主实体状态）。
     *
     * @param duration 时长（tick）
     * @param amplifier 倍率（0 起）
     * @return 药水效果实例（非 null）
     */
    public PotionEffect createEffect(int duration, int amplifier) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffectType.createEffect", "createEffect(int,int)");
        // 真实实例：字段持久化，getter 与入参一致（原生成面返 null 会让插件立刻 NPE）
        return new PotionEffect(this, duration, amplifier);
    }

    /** 效果分类（1.20.5+ 真实枚举面）。 */
    public enum Category {
        /** 增益（速度、力量、再生…）。 */
        BENEFICIAL,
        /** 负面（中毒、凋零、失明…）。 */
        HARMFUL,
        /** 中性（发光、霉运等）。 */
        NEUTRAL;

        /**
         * 是否增益。
         * 沙箱语义：纯枚举判定，无宿主依赖。
         *
         * @return true 表示增益
         */
        public boolean isBeneficial() {
            // 枚举判定：BENEFICIAL 即增益
            return this == BENEFICIAL;
        }
    }

    /** 注册名 → 分类（vanilla 分类表；未列出者默认 NEUTRAL）。 */
    private static final Map<String, Category> CATEGORY_BY_NAME = new LinkedHashMap<>();

    static {
        // 负面效果（vanilla mobEffects 分类：HARMFUL）
        for (String harmful : new String[]{
                "slowness", "mining_fatigue", "instant_damage", "nausea", "blindness",
                "hunger", "weakness", "poison", "wither", "levitation", "unluck",
                "bad_omen", "darkness", "oozing", "infested", "trial_omen", "wind_charged",
                "freezing"}) {
            CATEGORY_BY_NAME.put(harmful, Category.HARMFUL);
        }
        // 增益效果（vanilla mobEffects 分类：BENEFICIAL）
        for (String beneficial : new String[]{
                "speed", "haste", "strength", "instant_health", "jump_boost", "regeneration",
                "resistance", "fire_resistance", "water_breathing", "invisibility",
                "night_vision", "health_boost", "absorption", "saturation", "luck",
                "slow_falling", "conduit_power", "dolphins_grace", "hero_of_the_village",
                "breath_of_the_nautilus", "weaving"}) {
            CATEGORY_BY_NAME.put(beneficial, Category.BENEFICIAL);
        }
    }

    /**
     * 相等判定：按 legacy id + 注册名（真实语义：同 id 即同类型）。
     * 沙箱语义：无状态实例（id=0/name=null）仅与自身相等。
     *
     * @param obj 待比较对象
     * @return 是否同一效果类型
     */
    @Override
    public boolean equals(Object obj) {
        // id + name 双判定：兼容无状态实例（避免两个 id=0 的实例被误判相等）
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PotionEffectType)) {
            return false;
        }
        PotionEffectType other = (PotionEffectType) obj;
        return this.id == other.id && java.util.Objects.equals(this.name, other.name);
    }

    /** 哈希：与 equals 一致（id + name）。 */
    @Override
    public int hashCode() {
        // 与 equals 同步：id + name
        return 31 * id + (name == null ? 0 : name.hashCode());
    }

    /** 诊断友好：注册名（或 "PotionEffectType(null)"）。 */
    @Override
    public String toString() {
        // 注册名优先（插件日志可读）
        return name != null ? name : "PotionEffectType(" + id + ")";
    }
}
