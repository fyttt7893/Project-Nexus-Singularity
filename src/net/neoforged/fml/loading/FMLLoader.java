package net.neoforged.fml.loading;

import nexus.runtime.BehaviorProbe;

import net.neoforged.api.distmarker.Dist;

/** NeoForge FMLLoader（内核 API 面；真实侧别/状态语义）。 */
public final class FMLLoader {

    public enum LoadingState {
        LOADING, CONSTRUCTING, COMMON_SETUP, SIDED_SETUP, COMPLETE
    }

    private static volatile LoadingState state = LoadingState.LOADING;
    private static volatile Dist dist = detectDist();

    private FMLLoader() {
    }

    private static Dist detectDist() {
        String side = System.getProperty("nexus.side");
        if ("client".equals(side)) {
            return Dist.CLIENT;
        }
        try {
            Class.forName("net.minecraft.server.dedicated.DedicatedServer", false,
                    FMLLoader.class.getClassLoader());
            return Dist.DEDICATED_SERVER;
        } catch (ClassNotFoundException notServer) {
            try {
                Class.forName("net.minecraft.client.main.Main", false,
                        FMLLoader.class.getClassLoader());
                return Dist.CLIENT;
            } catch (ClassNotFoundException unknown) {
                return Dist.DEDICATED_SERVER;
            }
        }
    }

    public static Dist getDist() {
        return dist;
    }

    public static boolean isProduction() {
        BehaviorProbe.record("net.neoforged.fml.loading.FMLLoader.isProduction", "isProduction()");
        return true;
    }

    public static LoadingState getLoadingState() {
        return state;
    }

    public static String getLauncherInfo() {
        return "nexus-bootstrap";
    }

    public static String getVersionInfo() {
        return "NexusLoader (NeoForge-compat surface)";
    }

    public static void advanceState(LoadingState next) {
        if (next != null && next.ordinal() >= state.ordinal()) {
            state = next;
        }
    }
}
