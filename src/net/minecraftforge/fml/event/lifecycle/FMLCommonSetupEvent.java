package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.fml.ModContainer;

/**
 * FMLCommonSetupEvent（内核 API 面）：MOD 总线通用 setup 生命周期事件。
 *
 * 真实 Forge 1.20.1 层次：{@code extends ParallelDispatchEvent implements IModBusEvent}，
 * 构造 {@code FMLCommonSetupEvent(ModContainer)}——SA-6.10 对齐（原 {@code final extends Event}
 * 无 enqueueWork，Forge 1.17+ 生态 mod 的 {@code invokevirtual FMLCommonSetupEvent.enqueueWork}
 * 必 NoSuchMethodError；Botania-1.20.1 ForgeCommonInitializer.commonSetup 共 3 处该调用形态）。
 * enqueueWork 两重载由基类 {@link ParallelDispatchEvent} 以 public 继承可见（JVM 方法解析沿
 * 超类链；反射 getMethod 可见、getDeclaredMethod 不在本类），本类不重复声明。
 *
 * ForgeKernel 在 mod 实例化并完成订阅注册后以 {@code (modId)} 形态真实投递——mod 的
 * FMLCommonSetupEvent 处理器（真实 mod 代码）被真实反射调用。
 */
public class FMLCommonSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：按 ModContainer 构造。 */
    public FMLCommonSetupEvent(ModContainer container) {
        super(container);
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod 投递用）。 */
    public FMLCommonSetupEvent(String modId) {
        super(modId);
    }

    @Override
    public String toString() {
        return "FMLCommonSetupEvent";
    }
}
