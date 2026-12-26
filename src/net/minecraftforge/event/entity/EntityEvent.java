package net.minecraftforge.event.entity;

import net.minecraftforge.eventbus.api.Event;

/** Forge EntityEvent 基类（内核 API 面，v3 生态补全）。 */
public abstract class EntityEvent extends Event {

    private final Object entity;

    protected EntityEvent(Object entity) {
        this.entity = entity;
    }

    /** 宿主真实实体（obf 类，Object 装载）。 */
    public final Object getEntityRaw() {
        return entity;
    }
}
