package net.minecraftforge.event.entity;

/** Forge EntityJoinWorldEvent（内核 API 面，热修复 #31：Clumps 1.16.5 真实订阅目标）。 */
public class EntityJoinWorldEvent extends EntityEvent {

    private final Object level;

    public EntityJoinWorldEvent(Object entity, Object level) {
        super(entity);
        this.level = level;
    }

    public final Object getLevelRaw() {
        return level;
    }
}
