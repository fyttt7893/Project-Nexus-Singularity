package net.minecraftforge.fml.network;

/** Forge NetworkHooks（内核 API 面；网络会话不在内核面内——调用得到真实可诊断异常）。 */
public final class NetworkHooks {

    private NetworkHooks() {
    }

    public static Object newSimpleChannel(Object... args) {
        throw new UnsupportedOperationException("NetworkHooks: Forge network layer not provided "
                + "by NexusKernel (real diagnostic, not silently degraded)");
    }
}
