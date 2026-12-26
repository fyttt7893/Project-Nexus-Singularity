package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;

/** FMLLoadCompleteEvent（内核 API 面）：MOD 总线生命周期尾部事件。 */
public final class FMLLoadCompleteEvent extends Event {

    private final String modId;

    public FMLLoadCompleteEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
