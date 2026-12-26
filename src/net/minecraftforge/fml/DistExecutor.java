package net.minecraftforge.fml;

import java.util.function.Function;
import java.util.function.Supplier;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;

/**
 * Forge DistExecutor（内核 API 面）。
 *
 * 真实语义：按运行分布执行分支。内核运行于专用服务端（dist =
 * DEDICATED_SERVER），server 分支真实执行、client 分支不执行——
 * 与真实 Forge 在 dedicated server 上的行为完全一致。
 */
public final class DistExecutor {

    private DistExecutor() {
    }

    public static void safeRunWhenOn(Dist dist, Supplier<SafeRunnable> toRun) {
        if (FMLEnvironment.dist == dist) {
            toRun.get().run();
        }
    }

    public static void safeRunForDist(Supplier<SafeRunnable> client, Supplier<SafeRunnable> server) {
        server.get().run(); // 专用服务端恒走 server 分支（真实语义）
    }

    public static <T> T safeRunForDistT(Supplier<SafeSupplier<T>> client, Supplier<SafeSupplier<T>> server) {
        return server.get().get();
    }

    public static <T> T callWhenOn(Dist dist, Supplier<SafeSupplier<T>> toRun) {
        if (FMLEnvironment.dist == dist) {
            return toRun.get().get();
        }
        return null;
    }

    public static <T> T unsafeCallWhenOn(Dist dist, Supplier<Supplier<T>> toRun) {
        if (FMLEnvironment.dist == dist) {
            return toRun.get().get();
        }
        return null;
    }

    public static void runWhenOn(Dist dist, Supplier<SafeRunnable> toRun) {
        if (FMLEnvironment.dist == dist) {
            toRun.get().run();
        }
    }

    public static void unsafeRunWhenOn(Dist dist, Supplier<Runnable> toRun) {
        if (FMLEnvironment.dist == dist) {
            toRun.get().run();
        }
    }

    public static void runForDist(Supplier<SafeRunnable> client, Supplier<SafeRunnable> server) {
        server.get().run(); // 专用服务端：恒走 server 分支（真实语义）
    }

    public static <T> T callForDist(Supplier<SafeSupplier<T>> client, Supplier<SafeSupplier<T>> server) {
        return server.get().get();
    }

    public static <T> T unsafeRunForDist(Supplier<Supplier<T>> client, Supplier<Supplier<T>> server) {
        return server.get().get();
    }

    public interface SafeSupplier<T> {
        T get();
    }

    public interface SafeRunnable {
        void run();
    }
}
