package net.minecraftforge.fml.network;

import nexus.runtime.BehaviorProbe;

/**
 * Forge PacketDistributor（V9.1 行为级）。
 *
 * 历史空壳：静态分发器字段全 null（模组 send 链路 PLAYER.with(...) 在
 * getstatic 后直接 NPE 瞬崩）、with() 返回 null。行为化：静态字段初始化为
 * 真实实例；with() 留痕并返回真实 PacketTarget（真实持有目标选择器，不调用
 * 用户代码）。全链 no-throw。
 */
public class PacketDistributor {

    /** 分发器名（诊断用）。 */
    private final String __nexus_name;

    public static net.minecraftforge.fml.network.PacketDistributor PLAYER =
            new PacketDistributor("PLAYER");
    public static net.minecraftforge.fml.network.PacketDistributor TRACKING_ENTITY =
            new PacketDistributor("TRACKING_ENTITY");
    public static net.minecraftforge.fml.network.PacketDistributor TRACKING_ENTITY_AND_SELF =
            new PacketDistributor("TRACKING_ENTITY_AND_SELF");

    public PacketDistributor() {
        this.__nexus_name = "unnamed";
    }

    private PacketDistributor(String name) {
        this.__nexus_name = name;
    }

    /** 按目标选择器构造 PacketTarget（真实实例 + 留痕；不调用选择器本身）。 */
    public net.minecraftforge.fml.network.PacketDistributor$PacketTarget with(java.util.function.Supplier p0) {
        BehaviorProbe.record("net.minecraftforge.fml.network.PacketDistributor.with",
                "(Ljava/util/function/Supplier;)"
                + "Lnet/minecraftforge/fml/network/PacketDistributor$PacketTarget;"
                + " :: distributor=" + __nexus_name);
        return new net.minecraftforge.fml.network.PacketDistributor$PacketTarget(this, p0);
    }
}
