// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.spigotmc.event.entity.EntityMountEvent
// 引用面：EssentialsX（成员级：getEntity/getMount/setCancelled）。
// 注：org.bukkit.event.entity.EntityMountEvent（Bukkit 官方面）R3-8 前已存在，
// 本文件为 Spigot 生态独立命名空间 org.spigotmc.event.entity 的同形面。
package org.spigotmc.event.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 实体骑乘事件（Spigot 生态）。真实 API：EntityMountEvent extends EntityEvent
 * implements Cancellable——骑乘目标为自有面，取消态为真状态。
 */
public class EntityMountEvent extends org.bukkit.event.entity.EntityEvent
        implements org.bukkit.event.Cancellable {

    private final org.bukkit.entity.Entity __nexus_mount;
    private boolean __nexus_cancelled;

    public EntityMountEvent(org.bukkit.entity.Entity entity, org.bukkit.entity.Entity mount) {
        super(entity);
        __nexus_mount = mount;
        BehaviorProbe.record("org.spigotmc.event.entity.EntityMountEvent.<init>",
                "<init>(Entity,Entity)");
    }

    /** 被骑乘的坐骑；构造期未携带时为 null（可空语义）。 */
    public org.bukkit.entity.Entity getMount() {
        BehaviorProbe.record("org.spigotmc.event.entity.EntityMountEvent.getMount",
                "getMount()");
        return __nexus_mount;
    }

    @Override
    public boolean isCancelled() {
        BehaviorProbe.record("org.spigotmc.event.entity.EntityMountEvent.isCancelled",
                "isCancelled()");
        return __nexus_cancelled;
    }

    @Override
    public void setCancelled(boolean p0) {
        BehaviorProbe.record("org.spigotmc.event.entity.EntityMountEvent.setCancelled",
                "setCancelled(boolean)");
        __nexus_cancelled = p0;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        BehaviorProbe.record("org.spigotmc.event.entity.EntityMountEvent.getHandlers",
                "getHandlers()");
        return null;
    }
}
