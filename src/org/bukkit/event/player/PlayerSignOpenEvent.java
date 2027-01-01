// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.event.player.PlayerSignOpenEvent
// 引用面：EssentialsX（成员级：getPlayer/getSign/getCause/setCancelled + Cause.INTERACT）。
package org.bukkit.event.player;

import nexus.runtime.BehaviorProbe;

/**
 * 玩家打开告示牌事件。真实 API：PlayerSignOpenEvent extends PlayerEvent implements
 * Cancellable——告示牌与动因为自有面，取消态为真状态。
 */
public class PlayerSignOpenEvent extends org.bukkit.event.player.PlayerEvent
        implements org.bukkit.event.Cancellable {

    private final org.bukkit.block.Sign __nexus_sign;
    private final org.bukkit.event.player.PlayerSignOpenEvent$Cause __nexus_cause;
    private boolean __nexus_cancelled;

    public PlayerSignOpenEvent(org.bukkit.entity.Player player, org.bukkit.block.Sign sign,
                               org.bukkit.event.player.PlayerSignOpenEvent$Cause cause) {
        super(player);
        __nexus_sign = sign;
        __nexus_cause = cause;
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.<init>",
                "<init>(Player,Sign,Cause)");
    }

    /** 被打开的告示牌；构造期未携带时为 null（可空语义）。 */
    public org.bukkit.block.Sign getSign() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.getSign",
                "getSign()");
        return __nexus_sign;
    }

    /** 打开动因（真实枚举面见 PlayerSignOpenEvent$Cause）。 */
    public org.bukkit.event.player.PlayerSignOpenEvent$Cause getCause() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.getCause",
                "getCause()");
        return __nexus_cause;
    }

    @Override
    public boolean isCancelled() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.isCancelled",
                "isCancelled()");
        return __nexus_cancelled;
    }

    @Override
    public void setCancelled(boolean p0) {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.setCancelled",
                "setCancelled(boolean)");
        __nexus_cancelled = p0;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent.getHandlers",
                "getHandlers()");
        return null;
    }
}
