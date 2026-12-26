package net.minecraftforge.fml.client.registry;

/** Forge RenderingRegistry（内核 API 面；客户端渲染注册，专用服务端不消费）。 */
public final class RenderingRegistry {

    private RenderingRegistry() {
    }

    public static <T> void registerEntityRenderingHandler(Class<T> entityClass,
            IRenderFactory<? super T> renderFactory) {
        // 专用服务端真实语义：客户端渲染注册不生效（记录由调用方日志呈现）
    }
}
