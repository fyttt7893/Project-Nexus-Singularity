package net.neoforged.fml.event.lifecycle;
import nexus.runtime.BehaviorProbe;

/**
 * NeoForge FMLCommonSetupEvent（内核 API 面）：MOD 总线通用 setup 生命周期事件。
 *
 * SA-4.3：真实 NeoForge 1.21.1 层次为 {@code extends ParallelDispatchEvent}
 * （原实现直接 extends Event，导致 ImmersiveEngineering
 * {@code IEContent.commonSetup(ParallelDispatchEvent)} 传参 + enqueueWork
 * 调用点 NoClassDefFoundError/VerifyError）。ForgeKernel 以 (modId) 构造投递，
 * mod 的 setup 处理器（真实 mod 代码）被真实反射调用。
 */
public class FMLCommonSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：无参构造（真实 NeoForge 同签名）。 */
    public FMLCommonSetupEvent() {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.FMLCommonSetupEvent", "FMLCommonSetupEvent()");
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod 投递用）。 */
    public FMLCommonSetupEvent(String modId) {
        super(modId);
    }
}
