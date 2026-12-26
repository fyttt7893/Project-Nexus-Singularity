package net.minecraftforge.event;

import net.minecraftforge.eventbus.api.Event;

/**
 * Forge RegisterCommandsEvent（内核 API 面）。
 *
 * getDispatcher() 返回宿主真实 com.mojang.brigadier.CommandDispatcher
 * （vanilla 未混淆 brigadier，宿主加载器直接可见）——mod 在处理器里
 * register(...) 注册的命令进入宿主真实分发链，控制台/RCON 分发即
 * 真实功能验收。ForgeKernel 在投递前后对 dispatcher 根节点做快照，
 * 新增命令标签即为 mod 注册的真实命令。
 */
public final class RegisterCommandsEvent extends Event {

    private final Object dispatcher;

    public RegisterCommandsEvent(Object dispatcher) {
        this.dispatcher = dispatcher;
    }

    public com.mojang.brigadier.CommandDispatcher<?> getDispatcher() {
        return (com.mojang.brigadier.CommandDispatcher<?>) dispatcher;
    }
}
