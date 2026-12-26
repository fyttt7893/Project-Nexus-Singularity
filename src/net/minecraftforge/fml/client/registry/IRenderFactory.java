package net.minecraftforge.fml.client.registry;

/** Forge IRenderFactory（内核 API 面；纯客户端渲染面，专用服务端不执行）。 */
public interface IRenderFactory<T> {

    Object createRenderFor(Object dispatch);
}
