package net.neoforged.fml.javafmlmod;

import net.neoforged.bus.api.EventBus;

/** NeoForge FMLJavaModLoadingContext（内核 API 面）：MOD 生命周期总线。 */
public final class FMLJavaModLoadingContext {

    private static final EventBus MOD_BUS = new EventBus("NeoForgeModContainer.MOD_BUS");

    private FMLJavaModLoadingContext() {
    }

    public static FMLJavaModLoadingContext get() {
        return new FMLJavaModLoadingContext();
    }

    public EventBus getModEventBus() {
        return MOD_BUS;
    }
}
