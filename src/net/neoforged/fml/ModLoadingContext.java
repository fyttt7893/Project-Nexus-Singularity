package net.neoforged.fml;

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
        // 扩展点注册记录
    }
}
