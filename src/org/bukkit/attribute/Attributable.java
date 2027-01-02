package org.bukkit.attribute;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.attribute.Attributable（可持有属性的实体契约）。
 *
 * <p>R1-7 形态修正：原为 class（StubGenerator 生成），真实 Bukkit 中为<strong>接口</strong>
 * （{@code LivingEntity extends Entity, Damageable, Attributable}）——插件字节码对
 * {@code getAttribute} 的调用为 {@code invokeinterface}，类形态会 ICCE。
 *
 * <p>沙箱语义：{@link #getAttribute} 返回 per-实体、per-属性的状态实例（真实基值 +
 * 可增删修饰器，参与 getValue 计算）；同一实体多次取同一属性得到同一实例（写入可读回）。
 */
public interface Attributable {

    /**
     * 取属性实例。
     * 沙箱语义：per-实体状态舱（WeakHashMap，实体回收即释放），未访问过的属性按 vanilla
     * 默认基值新建；null 属性返回空实例（不返 null，避免调用方 NPE）。
     *
     * @param p0 属性
     * @return 属性实例（永不 null）
     */
    default org.bukkit.attribute.AttributeInstance getAttribute(org.bukkit.attribute.Attribute p0) {
        BehaviorProbe.record("org.bukkit.attribute.Attributable.getAttribute",
                "getAttribute(org.bukkit.attribute.Attribute)");
        // 状态舱派发：同实体同属性恒同一实例（setBaseValue 后 getValue 可读回）
        return org.bukkit.attribute.AttributeInstance.Holder.of(this, p0);
    }
}
