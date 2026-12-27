// v6 补全：嵌套事件家族（jade-neoforge 等真实引用面——链接期类存在 + 真实继承链）。
package net.neoforged.neoforge.event.entity.player;

public class PlayerEvent extends net.neoforged.bus.api.Event {

    protected PlayerEvent(Object player) {
        super();
    }

    public Object getEntity() {
        return null;
    }

    public static class PlayerLoggedInEvent extends PlayerEvent {

        public PlayerLoggedInEvent(Object player) {
            super(player);
        }
    }

    public static class PlayerLoggedOutEvent extends PlayerEvent {

        public PlayerLoggedOutEvent(Object player) {
            super(player);
        }
    }

    public static class PlayerRespawnEvent extends PlayerEvent {

        public PlayerRespawnEvent(Object player) {
            super(player);
        }

        public Object getAnchor() {
            return null;
        }
    }

    public static class PlayerCloneEvent extends PlayerEvent {

        public PlayerCloneEvent(Object original, Object newPlayer) {
            super(newPlayer);
        }

        public Object getOriginal() {
            return null;
        }

        public boolean isWasDeath() {
            return false;
        }
    }

    public static class PlayerChangedDimensionEvent extends PlayerEvent {

        public PlayerChangedDimensionEvent(Object player, Object from, Object to) {
            super(player);
        }

        public Object getFrom() {
            return null;
        }

        public Object getTo() {
            return null;
        }
    }
}
