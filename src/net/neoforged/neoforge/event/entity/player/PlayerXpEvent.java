package net.neoforged.neoforge.event.entity.player;

/** NeoForge PlayerXpEvent（内核 API 面，v3 生态补全：Clumps NeoForge 真实订阅目标）。 */
public class PlayerXpEvent extends PlayerEvent {

    protected PlayerXpEvent(Object player) {
        super(player);
    }

    /** XP 球拾取（Clumps 的核心事件）。 */
    public static final class PickupXp extends PlayerXpEvent {

        private final Object experienceOrb;

        public PickupXp(Object player, Object experienceOrb) {
            super(player);
            this.experienceOrb = experienceOrb;
        }

        public Object getOrbRaw() {
            return experienceOrb;
        }
    }
}
