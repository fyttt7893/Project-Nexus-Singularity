// R6-12 继承链归一：Damageable 收敛为真实 Bukkit API 接口形态
// （真实 API：interface Damageable extends Entity；LivingEntity extends
// Entity, Damageable——历史生成版为孤立 class，不入链）。
// 池内零引用（javap 扫描无 Damageable 形成员引用），形态定形纯按真实层次。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 可承伤实体契约（真实 Bukkit API：org.bukkit.entity.Damageable extends Entity）。
 */
public interface Damageable extends org.bukkit.entity.Entity {

    default double getMaxHealth() {
        BehaviorProbe.record("org.bukkit.entity.Damageable.getMaxHealth", "getMaxHealth()");
        return 0.0d;
    }

    default void setHealth(double health) {
        BehaviorProbe.record("org.bukkit.entity.Damageable.setHealth", "setHealth(double)");
    }
}
