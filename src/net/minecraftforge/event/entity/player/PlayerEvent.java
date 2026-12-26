package net.minecraftforge.event.entity.player;

import net.minecraftforge.event.entity.EntityEvent;

/** Forge PlayerEvent 基类（内核 API 面，v3 生态补全）。 */
public abstract class PlayerEvent extends EntityEvent {

    protected PlayerEvent(Object player) {
        super(player);
    }
}
