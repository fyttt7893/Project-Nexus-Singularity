package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;

/** Forge FMLClientSetupEvent（内核 API 面，热修复 #11：spark-forge 构造器真实引用）。 */
public final class FMLClientSetupEvent extends Event {

    private final String modId;

    public FMLClientSetupEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
