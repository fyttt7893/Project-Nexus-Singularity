package net.minecraftforge.fml.network;

import nexus.runtime.BehaviorProbe;

/**
 * Forge NetworkHooks（V9.1 行为级——UOE 消灭三连之 2）。
 *
 * 历史：newSimpleChannel 抛 UnsupportedOperationException（"Forge network
 * layer not provided"）——Forge 网络模组构造期直接瞬崩。V9.1 起返回真实可用的
 * 行为级 SimpleChannel（真实登记 / 留痕 / 全链 no-throw），网络会话面从"可诊断
 * 异常"升级为"行为级 API 面"。
 */
public final class NetworkHooks {

    private NetworkHooks() {
    }

    /**
     * 创建 SimpleChannel（真实实例，非 UOE、非 null）。
     *
     * 返回类型由 Object 收紧为 SimpleChannel（源码级向上兼容 Object 赋值；
     * 反射调用不受影响）；首参作为信道名进入诊断留痕与实例状态。
     */
    public static net.minecraftforge.fml.network.simple.SimpleChannel newSimpleChannel(Object... args) {
        Object name = (args != null && args.length > 0) ? args[0] : null;
        BehaviorProbe.record("net.minecraftforge.fml.network.NetworkHooks.newSimpleChannel",
                "([Ljava/lang/Object;)Lnet/minecraftforge/fml/network/simple/SimpleChannel;"
                + " :: args=" + (args == null ? 0 : args.length)
                + ", name=" + (name instanceof String ? "\"" + name + "\""
                : (name == null ? "null" : name.getClass().getName())));
        return new net.minecraftforge.fml.network.simple.SimpleChannel(name);
    }
}
