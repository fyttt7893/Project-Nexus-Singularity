package net.minecraftforge.fml.client.registry;

import nexus.runtime.BehaviorProbe;

/** Forge RenderingRegistry（内核 API 面；客户端渲染注册，专用服务端不消费）。 */
public final class RenderingRegistry {

    private RenderingRegistry() {
    }

    public static <T> void registerEntityRenderingHandler(Class<T> entityClass,
            IRenderFactory<? super T> renderFactory) {
        BehaviorProbe.record("net.minecraftforge.fml.client.registry.RenderingRegistry.registerEntityRenderingHandler", "registerEntityRenderingHandler(Class,IRenderFactory)");
    }
}
