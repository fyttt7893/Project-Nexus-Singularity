package net.neoforged.neoforge.event.entity;

/** NeoForge EntityJoinLevelEvent（内核 API 面）。 */
public class EntityJoinLevelEvent extends EntityEvent {

    private final Object level;

    public EntityJoinLevelEvent(Object entity, Object level) {
        super(entity);
        this.level = level;
    }

    public final Object getLevelRaw() {
        return level;
    }
}
