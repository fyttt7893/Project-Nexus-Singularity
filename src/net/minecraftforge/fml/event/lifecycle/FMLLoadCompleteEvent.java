package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.fml.ModContainer;

/**
 * FMLLoadCompleteEvent（内核 API 面）：MOD 总线生命周期尾部事件（真实 FML ModLoader 的
 * LOAD_COMPLETE 阶段，全部 mod 构造/注册表阶段之后投递）。
 *
 * 真实 Forge 1.20.1 层次：{@code extends ParallelDispatchEvent implements IModBusEvent}，
 * 构造 {@code FMLLoadCompleteEvent(ModContainer)}——SA-6.10 对齐（原 {@code final extends Event}
 * 无 enqueueWork）。enqueueWork 两重载由基类继承可见，本类不重复声明。
 * ForgeKernel.fireLoadCompleteStage 以批次 id 的 {@code (String)} 形态投递。
 */
public class FMLLoadCompleteEvent extends ParallelDispatchEvent {

    /** 真实签名形态：按 ModContainer 构造。 */
    public FMLLoadCompleteEvent(ModContainer container) {
        super(container);
    }

    /** 内核投递形态：携带批次/mod id（ForgeKernel.fireLoadCompleteStage 投递用）。 */
    public FMLLoadCompleteEvent(String modId) {
        super(modId);
    }

    @Override
    public String toString() {
        return "FMLLoadCompleteEvent";
    }
}
