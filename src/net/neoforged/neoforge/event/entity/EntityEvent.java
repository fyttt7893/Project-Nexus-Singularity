package net.neoforged.neoforge.event.entity;

import net.neoforged.bus.api.Event;

/** NeoForge EntityEvent 基类（内核 API 面，v3 生态补全）。 */
public abstract class EntityEvent extends Event {

    private final Object entity;

    protected EntityEvent(Object entity) {
        this.entity = entity;
    }

    public final Object getEntityRaw() {
        return entity;
    }
}
