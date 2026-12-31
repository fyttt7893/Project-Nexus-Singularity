package net.minecraftforge.fml.network;

/**
 * Forge PacketDistributor$PacketTarget（V9.1 行为级，历史空类）。
 *
 * 行为化：真实持有源分发器与 with() 传入的目标选择器（仅持有，不调用用户
 * 代码），供 send(PacketTarget, ...) 留痕与诊断；实例只经 PacketDistributor.with()
 * 获得（与真实 Forge 一致）。全链 no-throw。
 */
public class PacketDistributor$PacketTarget {

    /** 源分发器（诊断用）。 */
    private final net.minecraftforge.fml.network.PacketDistributor __nexus_distributor;

    /** with() 传入的目标选择器（真实持有，不调用）。 */
    private final java.util.function.Supplier __nexus_supplier;

    PacketDistributor$PacketTarget(net.minecraftforge.fml.network.PacketDistributor distributor,
            java.util.function.Supplier supplier) {
        this.__nexus_distributor = distributor;
        this.__nexus_supplier = supplier;
    }

    /** 行为级自检：持有的目标选择器（诊断/冒烟用）。 */
    public Object __nexus_supplier() {
        return __nexus_supplier;
    }
}
