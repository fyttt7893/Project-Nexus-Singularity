package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;

/** Forge FMLDedicatedServerSetupEvent（内核 API 面）。 */
public final class FMLDedicatedServerSetupEvent extends Event {

    private final String modId;

    public FMLDedicatedServerSetupEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
