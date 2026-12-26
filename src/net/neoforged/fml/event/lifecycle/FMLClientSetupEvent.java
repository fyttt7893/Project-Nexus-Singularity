package net.neoforged.fml.event.lifecycle;

import net.neoforged.bus.api.Event;

/** NeoForge FMLClientSetupEvent（内核 API 面）。 */
public final class FMLClientSetupEvent extends Event {

    private final String modId;

    public FMLClientSetupEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
