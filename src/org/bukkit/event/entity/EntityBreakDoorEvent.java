// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.event.entity.EntityBreakDoorEvent
// 引用面：GriefPrevention / worldguard（2j；成员级：setCancelled(Z)V）。
package org.bukkit.event.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 实体破坏门事件。真实 API：EntityBreakDoorEvent extends EntityChangeBlockEvent
 * implements Cancellable——setCancelled 经继承面解析（僵尸破门可拦截）。
 */
public class EntityBreakDoorEvent extends org.bukkit.event.entity.EntityChangeBlockEvent
        implements org.bukkit.event.Cancellable {

    public EntityBreakDoorEvent(org.bukkit.entity.Entity entity, org.bukkit.block.Block doorBlock) {
        BehaviorProbe.record("org.bukkit.event.entity.EntityBreakDoorEvent.<init>",
                "<init>(Entity,Block)");
    }

    /** 破门者（真实协变收紧：LivingEntity）；桩面无实体状态，返回 null。 */
    @Override
    public org.bukkit.entity.LivingEntity getEntity() {
        BehaviorProbe.record("org.bukkit.event.entity.EntityBreakDoorEvent.getEntity",
                "getEntity()");
        return null;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.entity.EntityBreakDoorEvent.getHandlers",
                "getHandlers()");
        return null;
    }
}
