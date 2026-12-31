package net.minecraftforge.fml.loading;

import nexus.runtime.BehaviorProbe;

import net.minecraftforge.api.distmarker.Dist;

/**
 * FMLLoader（内核 API 面）：宿主形态/加载状态查询。
 *
 * 真实语义映射：本加载器始终运行于"类 PRODUCTION 环境、宿主进程内"——
 * getDist() 按运行侧返回 DEDICATED_SERVER / CLIENT（与 F7 侧别检测一致），
 * getLoadingState 返回 LOADING→COMPLETE 的真实进度标记。
 */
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
        BehaviorProbe.record("net.minecraftforge.fml.loading.FMLLoader.isProduction", "isProduction()");
        return true;
    }

    public static LoadingState getLoadingState() {
        return state;
    }

    public static String getLauncherInfo() {
        return "nexus-bootstrap";
    }

    public static String getVersionInfo() {
        return "NexusLoader (FML-compat surface)";
    }

    /** 内核进度推进（ForgeKernel 各阶段调用，真实状态机）。 */
    public static void advanceState(LoadingState next) {
        if (next != null && next.ordinal() >= state.ordinal()) {
            state = next;
        }
    }
}
