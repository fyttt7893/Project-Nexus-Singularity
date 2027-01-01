// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.event.entity.ItemMergeEvent
// 引用面：EssentialsX（成员级：getEntity()Item + setCancelled(Z)V）。
package org.bukkit.event.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 掉落物合并事件。真实 API：ItemMergeEvent extends EntityEvent implements
 * Cancellable——getEntity 协变收紧为 Item，合并目标为自有面。
 */
public class ItemMergeEvent extends org.bukkit.event.entity.EntityEvent
        implements org.bukkit.event.Cancellable {

    private org.bukkit.entity.Item __nexus_target;
    private boolean __nexus_cancelled;

    public ItemMergeEvent(org.bukkit.entity.Item entity, org.bukkit.entity.Item target) {
        super(entity);
        __nexus_target = target;
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.<init>",
                "<init>(Item,Item)");
    }

    /** 合并中的掉落物（协变收紧 Item）；无实体状态，返回 null。 */
    @Override
    public org.bukkit.entity.Item getEntity() {
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.getEntity", "getEntity()");
        return null;
    }

    /** 合并目标掉落物；构造期未携带时为 null（可空语义）。 */
    public org.bukkit.entity.Item getTarget() {
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.getTarget", "getTarget()");
        return __nexus_target;
    }

    @Override
    public boolean isCancelled() {
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.isCancelled",
                "isCancelled()");
        return __nexus_cancelled;
    }

    @Override
    public void setCancelled(boolean p0) {
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.setCancelled",
                "setCancelled(boolean)");
        __nexus_cancelled = p0;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.entity.ItemMergeEvent.getHandlers",
                "getHandlers()");
        return null;
    }
}
