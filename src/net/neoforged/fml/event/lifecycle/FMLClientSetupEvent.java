package net.neoforged.fml.event.lifecycle;
import nexus.runtime.BehaviorProbe;

/**
 * NeoForge FMLClientSetupEvent（内核 API 面）：MOD 总线客户端 setup 生命周期事件。
 *
 * SA-4.3：真实 NeoForge 1.21.1 层次为 {@code extends ParallelDispatchEvent}
 * ——ImmersiveEngineering ClientProxy 直接 invokevirtual
 * {@code FMLClientSetupEvent.enqueueWork(Runnable)}，须由基类继承提供。
 */
public class FMLClientSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：无参构造（真实 NeoForge 同签名）。 */
    public FMLClientSetupEvent() {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.FMLClientSetupEvent", "FMLClientSetupEvent()");
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod 投递用）。 */
    public FMLClientSetupEvent(String modId) {
        super(modId);
    }
}
