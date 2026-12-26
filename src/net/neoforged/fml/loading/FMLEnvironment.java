package net.neoforged.fml.loading;

import net.neoforged.api.distmarker.Dist;

/** NeoForge FMLEnvironment（内核 API 面）。 */
public final class FMLEnvironment {

    public static final Dist dist = Dist.DEDICATED_SERVER;

    private FMLEnvironment() {
    }

    public static Dist getDist() {
        return dist;
    }
}
