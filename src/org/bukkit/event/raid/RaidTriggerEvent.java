// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.event.raid.RaidTriggerEvent
// 引用面：GriefPrevention（成员级：getPlayer()Player + setCancelled(Z)V）。
// 真实 API 基类 RaidEvent（依赖 org.bukkit.raid.Raid 面）不在 R3-8 缺口清单内，
// 本轮直接继承 Event（getPlayer/setCancelled 成员级面完整）。
package org.bukkit.event.raid;

import nexus.runtime.BehaviorProbe;

/**
 * 玩家触发袭击事件。真实 API：RaidTriggerEvent extends RaidEvent implements
 * Cancellable——触发玩家为自有面，取消态为真状态。
 */
public class RaidTriggerEvent extends org.bukkit.event.Event
        implements org.bukkit.event.Cancellable {

    private final org.bukkit.entity.Player __nexus_player;
    private boolean __nexus_cancelled;

    public RaidTriggerEvent(org.bukkit.entity.Player player) {
        __nexus_player = player;
        BehaviorProbe.record("org.bukkit.event.raid.RaidTriggerEvent.<init>",
                "<init>(Player)");
    }

    /** 触发袭击的玩家；构造期未携带时为 null（可空语义）。 */
    public org.bukkit.entity.Player getPlayer() {
        BehaviorProbe.record("org.bukkit.event.raid.RaidTriggerEvent.getPlayer",
                "getPlayer()");
        return __nexus_player;
    }

    @Override
    public boolean isCancelled() {
        BehaviorProbe.record("org.bukkit.event.raid.RaidTriggerEvent.isCancelled",
                "isCancelled()");
        return __nexus_cancelled;
    }

    @Override
    public void setCancelled(boolean p0) {
        BehaviorProbe.record("org.bukkit.event.raid.RaidTriggerEvent.setCancelled",
                "setCancelled(boolean)");
        __nexus_cancelled = p0;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.raid.RaidTriggerEvent.getHandlers",
                "getHandlers()");
        return null;
    }
}
