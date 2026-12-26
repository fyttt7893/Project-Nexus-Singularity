package net.minecraftforge.event;

import net.minecraftforge.eventbus.api.Event;

/** Forge TickEvent 家族（内核 API 面，热修复 #31：Clumps 1.16.5 真实订阅目标）。 */
public abstract class TickEvent extends Event {

    private final Phase phase;

    protected TickEvent(Phase phase) {
        this.phase = phase;
    }

    public final Phase phase() {
        return phase;
    }

    public enum Phase {
        START,
        END
    }

    public static class WorldTickEvent extends TickEvent {

        private final Object level;

        public WorldTickEvent(Phase phase, Object level) {
            super(phase);
            this.level = level;
        }

        public final Object getLevelRaw() {
            return level;
        }
    }

    public static class ServerTickEvent extends TickEvent {

        private final Object server;

        public ServerTickEvent(Phase phase, Object server) {
            super(phase);
            this.server = server;
        }

        public final Object getServerRaw() {
            return server;
        }
    }
}
