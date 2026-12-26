package net.neoforged.fml;

import java.util.function.Supplier;

/** NeoForge IExtensionPoint（内核 API 面）。 */
public interface IExtensionPoint {

    interface DisplayTest extends IExtensionPoint {

        String compatTest();

        Supplier<String> suppliedVersion();

        Status getStatus();
    }

    enum Status {
        OK,
        WARNING,
        ERROR
    }
}
