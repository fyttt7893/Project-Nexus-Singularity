package net.neoforged.fml.event.lifecycle;

import net.neoforged.bus.api.Event;

/** NeoForge FMLCommonSetupEvent（内核 API 面）。 */
public final class FMLCommonSetupEvent extends Event {

    private final String modId;

    public FMLCommonSetupEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
