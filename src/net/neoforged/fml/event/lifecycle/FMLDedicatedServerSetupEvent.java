package net.neoforged.fml.event.lifecycle;
import nexus.runtime.BehaviorProbe;

/**
 * NeoForge FMLDedicatedServerSetupEvent（内核 API 面）：MOD 总线专用服务端 setup
 * 生命周期事件（SA-4.3 新增，此前 NeoForge 侧缺失——Forge 侧同名类已存在）。
 *
 * 真实 NeoForge 1.21.1 层次：{@code extends ParallelDispatchEvent}。
 */
public class FMLDedicatedServerSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：无参构造（真实 NeoForge 同签名）。 */
    public FMLDedicatedServerSetupEvent() {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.FMLDedicatedServerSetupEvent.FMLDedicatedServerSetupEvent", "FMLDedicatedServerSetupEvent()");
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod 投递用）。 */
    public FMLDedicatedServerSetupEvent(String modId) {
        super(modId);
    }
}
