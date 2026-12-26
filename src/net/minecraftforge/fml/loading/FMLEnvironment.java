package net.minecraftforge.fml.loading;

import net.minecraftforge.api.distmarker.Dist;

/** Forge FMLEnvironment（内核 API 面）：专用服务端环境常量。 */
public final class FMLEnvironment {

    public static final Dist dist = Dist.DEDICATED_SERVER;
    public static final boolean production = true;

    private FMLEnvironment() {
    }

    public static Dist getDist() {
        return dist;
    }
}
