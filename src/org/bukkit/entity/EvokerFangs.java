// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.EvokerFangs
// 引用面：CoreProtect-CE（成员级：invokeinterface EvokerFangs.getOwner()LivingEntity）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 唤魔者尖牙。真实 API：interface EvokerFangs extends Entity；施法者为自有面。
 * 成员级证据为 InterfaceMethodref（invokeinterface）——按真实 API 保持接口形态，
 * default 方法承载行为探针。
 */
public interface EvokerFangs extends org.bukkit.entity.Entity {

    /** 施法者（唤魔者）；查找失败语义：无宿主施法者时返回 null。 */
    default org.bukkit.entity.LivingEntity getOwner() {
        BehaviorProbe.record("org.bukkit.entity.EvokerFangs.getOwner", "getOwner()");
        return null;
    }

    default void setOwner(org.bukkit.entity.LivingEntity p0) {
        BehaviorProbe.record("org.bukkit.entity.EvokerFangs.setOwner",
                "setOwner(LivingEntity)");
    }
}
