package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.fml.ModContainer;

/**
 * Forge FMLDedicatedServerSetupEvent（内核 API 面）：专用服务端 SIDED_SETUP 阶段的 MOD 总线事件。
 *
 * 真实 Forge 1.20.1 层次：{@code extends ParallelDispatchEvent implements IModBusEvent}，
 * 构造 {@code FMLDedicatedServerSetupEvent(ModContainer)}——SA-6.10 对齐（原 {@code final extends Event}
 * 无 enqueueWork）。enqueueWork 两重载由基类继承可见，本类不重复声明。
 * 注：ForgeKernel 目前尚未在服务端路径投递本事件（见 SA-6.10 REQUESTS），本类先行对齐真实层次。
 */
public class FMLDedicatedServerSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：按 ModContainer 构造。 */
    public FMLDedicatedServerSetupEvent(ModContainer container) {
        super(container);
    }

    /** 内核投递形态：携带 modId（服务端 SIDED_SETUP 阶段逐 mod 投递用）。 */
    public FMLDedicatedServerSetupEvent(String modId) {
        super(modId);
    }

    @Override
    public String toString() {
        return "FMLDedicatedServerSetupEvent";
    }
}
