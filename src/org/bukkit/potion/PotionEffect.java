package org.bukkit.potion;

import java.util.LinkedHashMap;
import java.util.Map;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.PotionEffect（药水效果实例）。
 *
 * <p>R1-7 行为级补全：原生成面构造器只记探针不存状态，{@code getType()/getDuration()/
 * getAmplifier()} 恒返 null/0 —— 重型插件（MythicMobs、mcMMO、Essentials）读取效果时
 * 直接 NPE。本版把构造入参<strong>真实持久化</strong>到实例字段，getter 与入参一致。
 *
 * <p>沙箱语义：效果实例是纯值对象（不绑定宿主实体状态，不触网、不写存档）；
 * {@link #serialize()} 输出真实键值表（供配置落盘/读回），{@link #apply} 不修改宿主实体
 * （隔离舱无实体药水状态面，返 false 表示"未应用"）。
 */
public class PotionEffect {

    /** 效果类型（非 null）。 */
    private final PotionEffectType type;

    /** 时长（tick；-1 表示无限）。 */
    private final int duration;

    /** 倍率（0 起，对应等级 I）。 */
    private final int amplifier;

    /** 是否环境效果（粒子更淡）。 */
    private final boolean ambient;

    /** 是否产生粒子。 */
    private final boolean particles;

    /** 是否显示图标。 */
    private final boolean icon;

    /** 生成面兼容构造：空形态（type=null，仅反射 newInstance 场景）。 */
    public PotionEffect() {
        this(null, 0, 0, false, true, true);
    }

    /**
     * 序列化构造（ConfigurationSerializable 契约）：从 {@link #serialize()} 的键值表还原。
     * 沙箱语义：容错解析（缺键取默认值，不抛异常——配置缺项在真实 Bukkit 亦常见）。
     *
     * @param map 效果键值表（type/duration/amplifier/ambient/particles/icon）
     */
    public PotionEffect(java.util.Map map) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.<init>", "<init>(java.util.Map)");
        // 容错解析：缺键/类型不符时取默认值（真实 Bukkit 对 map 构造同样宽松）
        Object rawType = map == null ? null : map.get("type");
        PotionEffectType parsedType = null;
        if (rawType instanceof PotionEffectType) {
            parsedType = (PotionEffectType) rawType;
        } else if (rawType instanceof String) {
            parsedType = PotionEffectType.getByName((String) rawType);
        } else if (rawType instanceof Number) {
            parsedType = PotionEffectType.getById(((Number) rawType).intValue());
        }
        this.type = parsedType;
        this.duration = intValue(map == null ? null : map.get("duration"), 0);
        this.amplifier = intValue(map == null ? null : map.get("amplifier"), 0);
        this.ambient = boolValue(map == null ? null : map.get("ambient"), false);
        this.particles = boolValue(map == null ? null : map.get("particles"), true);
        this.icon = boolValue(map == null ? null : map.get("icon"), true);
    }

    /** 基础构造：类型 + 时长 + 倍率。 */
    public PotionEffect(org.bukkit.potion.PotionEffectType p0, int p1, int p2) {
        this(p0, p1, p2, false, true, true);
    }

    /** 带环境标记的构造。 */
    public PotionEffect(org.bukkit.potion.PotionEffectType p0, int p1, int p2, boolean p3) {
        this(p0, p1, p2, p3, true, true);
    }

    /** 全参构造。 */
    public PotionEffect(org.bukkit.potion.PotionEffectType p0, int p1, int p2, boolean p3,
            boolean p4, boolean p5) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.<init>",
                "<init>(org.bukkit.potion.PotionEffectType,int,int,boolean,boolean,boolean)");
        // 入参真实持久化：getter 与入参一致（值对象，无宿主状态）
        this.type = p0;
        this.duration = p1;
        this.amplifier = p2;
        this.ambient = p3;
        this.particles = p4;
        this.icon = p5;
    }

    /** 数值容错解析（非数值/缺失取默认）。 */
    private static int intValue(Object raw, int fallback) {
        // Number 或可解析字符串均接受，其余取默认（配置容错）
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        if (raw instanceof String) {
            try {
                return Integer.parseInt((String) raw);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /** 布尔容错解析（非布尔/缺失取默认）。 */
    private static boolean boolValue(Object raw, boolean fallback) {
        // Boolean 或字符串形式均接受
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof String) {
            return Boolean.parseBoolean((String) raw);
        }
        return fallback;
    }

    /** 倍率（0 起）。 */
    public int getAmplifier() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.getAmplifier", "getAmplifier()");
        // 真实倍率：与构造入参一致（等级 = amplifier + 1）
        return amplifier;
    }

    /** 时长（tick；-1 为无限）。 */
    public int getDuration() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.getDuration", "getDuration()");
        // 真实时长：与构造入参一致
        return duration;
    }

    /** 效果类型。 */
    public org.bukkit.potion.PotionEffectType getType() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.getType", "getType()");
        // 真实类型（空形态构造为 null——仅反射 newInstance 场景）
        return type;
    }

    /** 是否环境效果。 */
    public boolean isAmbient() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.isAmbient", "isAmbient()");
        // 环境标记：与构造入参一致
        return ambient;
    }

    /** 是否产生粒子。 */
    public boolean hasParticles() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.hasParticles", "hasParticles()");
        // 粒子标记：与构造入参一致
        return particles;
    }

    /** 是否显示图标。 */
    public boolean isShowIcon() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.isShowIcon", "isShowIcon()");
        // 图标标记：与构造入参一致
        return icon;
    }

    /**
     * 序列化（ConfigurationSerializable 契约）。
     * 沙箱语义：输出真实键值表（与真实 Bukkit 键名一致，可落盘/读回）。
     *
     * @return 键值表（永不 null）
     */
    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.serialize", "serialize()");
        // 真实键名（type/duration/amplifier/ambient/particles/icon）：可直接写配置
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", type == null ? null : type.getName());
        out.put("duration", duration);
        out.put("amplifier", amplifier);
        out.put("ambient", ambient);
        out.put("particles", particles);
        out.put("icon", icon);
        return out;
    }

    /**
     * 应用到实体（真实语义：交给实体药水状态机）。
     * 沙箱语义：隔离舱无实体药水状态面，返 false（未应用）——不伪造成功，调用方按
     * "效果未生效"处理，避免后续读取不存在的状态。
     *
     * @param entity 目标实体
     * @return false（未应用）
     */
    public boolean apply(org.bukkit.entity.LivingEntity entity) {
        BehaviorProbe.record("org.bukkit.potion.PotionEffect.apply", "apply(org.bukkit.entity.LivingEntity)");
        // 未应用：不伪造成功（无实体药水状态面）
        return false;
    }

    /** 相等判定：全字段比对（真实 Bukkit 语义）。 */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PotionEffect)) {
            return false;
        }
        PotionEffect other = (PotionEffect) obj;
        return duration == other.duration && amplifier == other.amplifier
                && ambient == other.ambient && particles == other.particles
                && icon == other.icon && java.util.Objects.equals(type, other.type);
    }

    /** 哈希：全字段。 */
    @Override
    public int hashCode() {
        // 与 equals 同步（全字段）
        return java.util.Objects.hash(type, duration, amplifier, ambient, particles, icon);
    }

    /** 诊断友好：类型 + 时长 + 倍率。 */
    @Override
    public String toString() {
        // 与真实 Bukkit 输出形态接近（便于日志比对）
        return "PotionEffect{type=" + type + ",duration=" + duration + ",amplifier=" + amplifier + "}";
    }
}
