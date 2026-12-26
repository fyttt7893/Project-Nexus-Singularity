package net.minecraftforge.event.entity;

/** Forge EntityLeaveWorldEvent（内核 API 面）。 */
public class EntityLeaveWorldEvent extends EntityEvent {

    public EntityLeaveWorldEvent(Object entity) {
        super(entity);
    }
}
