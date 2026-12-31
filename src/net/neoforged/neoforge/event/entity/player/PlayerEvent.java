// v6 补全：嵌套事件家族（jade-neoforge 等真实引用面——链接期类存在 + 真实继承链）。
package net.neoforged.neoforge.event.entity.player;

import nexus.runtime.BehaviorProbe;

public class PlayerEvent extends net.neoforged.bus.api.Event {

    protected PlayerEvent(Object player) {
        super();
    }

    public Object getEntity() {
        BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.getEntity", "getEntity()");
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
            BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent.getAnchor", "getAnchor()");
            return null;
        }
    }

    public static class PlayerCloneEvent extends PlayerEvent {

        public PlayerCloneEvent(Object original, Object newPlayer) {
            super(newPlayer);
        }

        public Object getOriginal() {
            BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerCloneEvent.getOriginal", "getOriginal()");
            return null;
        }

        public boolean isWasDeath() {
            BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerCloneEvent.isWasDeath", "isWasDeath()");
            return false;
        }
    }

    public static class PlayerChangedDimensionEvent extends PlayerEvent {

        public PlayerChangedDimensionEvent(Object player, Object from, Object to) {
            super(player);
        }

        public Object getFrom() {
            BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent.getFrom", "getFrom()");
            return null;
        }

        public Object getTo() {
            BehaviorProbe.record("net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent.getTo", "getTo()");
            return null;
        }
    }
}
