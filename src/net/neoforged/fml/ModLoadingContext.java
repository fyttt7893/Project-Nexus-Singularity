package net.neoforged.fml;

import nexus.runtime.BehaviorProbe;

import java.util.function.Supplier;

/** NeoForge ModLoadingContext（内核 API 面）。 */
public final class ModLoadingContext {

    private static final ModLoadingContext INSTANCE = new ModLoadingContext();

    private ModLoadingContext() {
    }

    public static ModLoadingContext get() {
        return INSTANCE;
    }

    public void registerExtensionPoint(Class<? extends IExtensionPoint> point,
            Supplier<?> extension) {
        BehaviorProbe.record("net.neoforged.fml.ModLoadingContext.registerExtensionPoint", "registerExtensionPoint(Class,Supplier)");
    }
}
