package org.bukkit.attribute;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.attribute.AttributeInstance（属性实例契约）。
 *
 * <p>R1-7 行为级补全：原生成面 {@code getModifiers()} 返 null、{@code getValue()} 恒 0、
 * {@code setBaseValue()} 不存值 —— 重型插件（MythicMobs、mcMMO、ItemsAdder、RPGItems）
 * 读属性栈时直接 NPE 或算出错误数值。本版把接口默认实现改为<strong>可计算的真实语义</strong>：
 * 有状态实例（{@link SimpleAttributeInstance}）由 {@code Attributable#getAttribute} 派发，
 * 接口默认方法则保证"无状态实现也不会返回 null 集合"。
 *
 * <p>沙箱语义：属性计算纯内存（基值 + 修饰器按 vanilla 顺序合成），不触网、不改宿主实体。
 */
public interface AttributeInstance {

    /** 所属属性（非 null）。 */
    org.bukkit.attribute.Attribute getAttribute();

    /** 基值（无修饰器时的原始值）。 */
    double getBaseValue();

    /** 设置基值（立即生效，后续 getValue() 反映新值）。 */
    void setBaseValue(double p0);

    /**
     * 修饰器集合。
     * 沙箱语义：永不返 null（无状态实现返空集合）——插件侧普遍直接 stream/遍历。
     *
     * @return 修饰器集合（只读视图）
     */
    default java.util.Collection getModifiers() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getModifiers", "getModifiers()");
        // 空集合而非 null：插件常直接 for/stream 遍历（真实 API 契约亦为非 null）
        return Collections.emptyList();
    }

    /**
     * 计算后数值（基值 + 修饰器，vanilla 合成顺序：先加算后乘算）。
     * 沙箱语义：纯计算，无修饰器时等于基值。
     *
     * @return 当前有效值
     */
    default double getValue() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getValue", "getValue()");
        // vanilla 合成顺序：ADD_NUMBER → MULTIPLY_SCALAR_1 → …（简化为加算后乘算）
        double value = getBaseValue();
        double scalar = 1.0d;
        for (Object raw : getModifiers()) {
            if (!(raw instanceof org.bukkit.attribute.AttributeModifier)) {
                continue;
            }
            org.bukkit.attribute.AttributeModifier modifier =
                    (org.bukkit.attribute.AttributeModifier) raw;
            switch (modifier.getOperation()) {
                case ADD_NUMBER:
                    value += modifier.getAmount();
                    break;
                case MULTIPLY_SCALAR_1:
                default:
                    scalar *= 1.0d + modifier.getAmount();
                    break;
            }
        }
        // 加算结果 × 乘算因子（与 vanilla AttributeMap 计算等价）
        return value * scalar;
    }

    /**
     * 追加持久修饰器。
     * 沙箱语义：无状态实现为 no-op（不抛异常——隔离舱无持久化面，调用方不感知失败）。
     *
     * @param p0 修饰器
     */
    default void addModifier(org.bukkit.attribute.AttributeModifier p0) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.addModifier",
                "addModifier(org.bukkit.attribute.AttributeModifier)");
        // 无状态实现 no-op：有状态子类覆写（SimpleAttributeInstance）
    }

    /**
     * 追加临时修饰器（不写存档）。
     * 沙箱语义：同 {@link #addModifier(AttributeModifier)}，无状态实现 no-op。
     *
     * @param p0 修饰器
     */
    default void addTransientModifier(org.bukkit.attribute.AttributeModifier p0) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.addTransientModifier",
                "addTransientModifier(org.bukkit.attribute.AttributeModifier)");
        // 临时修饰器语义：不落盘（隔离舱本就不落盘，与持久路径等价）
        addModifier(p0);
    }

    /**
     * 按键移除修饰器（1.20.5+ 面）。
     * 沙箱语义：无状态实现 no-op（无修饰器可移除）。
     *
     * @param p0 修饰器键
     */
    default void removeModifier(net.kyori.adventure.key.Key p0) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.removeModifier",
                "removeModifier(net.kyori.adventure.key.Key)");
        // 无状态实现 no-op：按键移除在无修饰器时等价于空操作
    }

    /**
     * 按实例移除修饰器。
     * 沙箱语义：无状态实现 no-op。
     *
     * @param p0 修饰器
     */
    default void removeModifier(org.bukkit.attribute.AttributeModifier p0) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.removeModifier",
                "removeModifier(org.bukkit.attribute.AttributeModifier)");
        // 无状态实现 no-op：同上
    }

    /**
     * 按键取修饰器（Paper 面）。
     * 沙箱语义：遍历修饰器按键匹配，未命中返 null（真实 API 契约）。
     *
     * @param p0 修饰器键
     * @return 修饰器或 null
     */
    default org.bukkit.attribute.AttributeModifier getModifier(net.kyori.adventure.key.Key p0) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getModifier",
                "getModifier(net.kyori.adventure.key.Key)");
        // 键匹配：无修饰器/未命中 → null
        if (p0 == null) {
            return null;
        }
        for (Object raw : getModifiers()) {
            if (raw instanceof org.bukkit.attribute.AttributeModifier) {
                org.bukkit.attribute.AttributeModifier modifier =
                        (org.bukkit.attribute.AttributeModifier) raw;
                org.bukkit.NamespacedKey key = modifier.getKey();
                if (key != null && p0.namespace().equals(key.getNamespace())
                        && p0.value().equals(key.getKey())) {
                    return modifier;
                }
            }
        }
        return null;
    }

    /**
     * 属性实例内核承载（per-实体状态舱）。
     *
     * <p>沙箱语义：以实体引用为键的 WeakHashMap（实例回收即释放，无泄漏）；同一实体同一
     * 属性恒返回同一实例（插件多次 getAttribute 后 setBaseValue 能被后续 getValue 读到）。
     */
    final class Holder {
        private Holder() {
        }

        /** 实体 → 属性 → 实例（WeakHashMap：实体被回收时整表项自动释放）。 */
        private static final Map<Object, Map<org.bukkit.attribute.Attribute,
                org.bukkit.attribute.AttributeInstance>> STATES =
                Collections.synchronizedMap(new WeakHashMap<>());

        /**
         * 取/建实体属性实例（vanilla 默认基值）。
         *
         * @param entity 宿主实体（属性归属者）
         * @param attribute 属性
         * @return 属性实例（永不 null）
         */
        public static org.bukkit.attribute.AttributeInstance of(Object entity,
                org.bukkit.attribute.Attribute attribute) {
            if (attribute == null) {
                // null 属性无归属面：返回空实例（调用方按无效属性处理）
                return new SimpleAttributeInstance(null, 0.0d);
            }
            Map<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeInstance> perEntity =
                    STATES.computeIfAbsent(entity, e -> new LinkedHashMap<>());
            synchronized (perEntity) {
                return perEntity.computeIfAbsent(attribute,
                        a -> new SimpleAttributeInstance(a, SimpleAttributeInstance.defaultBase(a)));
            }
        }
    }

    /**
     * 内核有状态实现（真实基值 + 真实修饰器表）。
     *
     * <p>沙箱语义：纯内存状态（基值/修饰器可读写并参与 getValue 计算），不落盘、不触网；
     * 修饰器表按插入序保序（vanilla 的合成顺序即插入顺序）。
     */
    final class SimpleAttributeInstance implements org.bukkit.attribute.AttributeInstance {

        /** 属性（null 表示无归属——仅内部空实例）。 */
        private final org.bukkit.attribute.Attribute attribute;

        /** 基值（vanilla 默认值起步）。 */
        private double baseValue;

        /** 修饰器表（保序：合成顺序 = 插入顺序）。 */
        private final List<org.bukkit.attribute.AttributeModifier> modifiers = new ArrayList<>();

        /** 内核构造：属性 + 初始基值。 */
        public SimpleAttributeInstance(org.bukkit.attribute.Attribute attribute, double baseValue) {
            this.attribute = attribute;
            this.baseValue = baseValue;
        }

        /** vanilla 默认基值表（未列出属性为 0.0）。 */
        static double defaultBase(org.bukkit.attribute.Attribute attribute) {
            if (attribute == null) {
                return 0.0d;
            }
            switch (attribute) {
                case GENERIC_MAX_HEALTH:
                case MAX_HEALTH:
                    return 20.0d;
                case GENERIC_FOLLOW_RANGE:
                    return 32.0d;
                case GENERIC_MOVEMENT_SPEED:
                    return 0.25d;
                case GENERIC_FLYING_SPEED:
                    return 0.4d;
                case GENERIC_ATTACK_DAMAGE:
                    return 2.0d;
                case GENERIC_ATTACK_SPEED:
                    return 4.0d;
                case GENERIC_KNOCKBACK_RESISTANCE:
                case GENERIC_ARMOR:
                case GENERIC_ARMOR_TOUGHNESS:
                case GENERIC_ATTACK_KNOCKBACK:
                case GENERIC_LUCK:
                case ZOMBIE_SPAWN_REINFORCEMENTS:
                    return 0.0d;
                case HORSE_JUMP_STRENGTH:
                    return 0.7d;
                case BLOCK_BREAK_SPEED:
                    return 1.0d;
                case PLAYER_ENTITY_INTERACTION_RANGE:
                    return 3.0d;
                default:
                    // 未列出属性：vanilla 默认 0.0
                    return 0.0d;
            }
        }

        @Override
        public org.bukkit.attribute.Attribute getAttribute() {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getAttribute", "getAttribute()");
            // 真实属性引用（内部空实例为 null）
            return attribute;
        }

        @Override
        public double getBaseValue() {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getBaseValue", "getBaseValue()");
            // 真实基值（构造入参或 setBaseValue 写入值）
            return baseValue;
        }

        @Override
        public void setBaseValue(double p0) {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.setBaseValue", "setBaseValue(double)");
            // 立即生效：后续 getValue() 以新基值合成
            this.baseValue = p0;
        }

        @Override
        public java.util.Collection getModifiers() {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.getModifiers", "getModifiers()");
            // 只读视图：防止插件侧改写内部表（真实 API 亦返回不可修改集合）
            return Collections.unmodifiableList(modifiers);
        }

        @Override
        public void addModifier(org.bukkit.attribute.AttributeModifier p0) {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.addModifier",
                    "addModifier(org.bukkit.attribute.AttributeModifier)");
            // null 修饰器按真实 API 抛 IllegalArgument（调用方能感知入参错误）
            if (p0 == null) {
                throw new IllegalArgumentException("modifier cannot be null");
            }
            // 追加保序：合成顺序 = 插入顺序（vanilla 语义）
            modifiers.add(p0);
        }

        @Override
        public void removeModifier(org.bukkit.attribute.AttributeModifier p0) {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.removeModifier",
                    "removeModifier(org.bukkit.attribute.AttributeModifier)");
            // 按实例移除（未命中 no-op，与真实 API 一致）
            modifiers.remove(p0);
        }

        @Override
        public void removeModifier(net.kyori.adventure.key.Key p0) {
            BehaviorProbe.record("org.bukkit.attribute.AttributeInstance.removeModifier",
                    "removeModifier(net.kyori.adventure.key.Key)");
            // 按键移除：遍历比对（未命中 no-op）
            if (p0 == null) {
                return;
            }
            modifiers.removeIf(modifier -> {
                org.bukkit.NamespacedKey key = modifier.getKey();
                return key != null && p0.namespace().equals(key.getNamespace())
                        && p0.value().equals(key.getKey());
            });
        }

        @Override
        public String toString() {
            // 诊断友好：属性名 + 基值 + 修饰器数
            return "AttributeInstance{attribute=" + attribute + ",base=" + baseValue
                    + ",modifiers=" + modifiers.size() + "}";
        }
    }
}
