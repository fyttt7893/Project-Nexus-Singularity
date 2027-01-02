package net.neoforged.fml.event.lifecycle;
import nexus.runtime.BehaviorProbe;

/**
 * NeoForge FMLClientSetupEvent（内核 API 面）：MOD 总线客户端 setup 生命周期事件。
 *
 * SA-4.3：真实 NeoForge 1.21.1 层次为 {@code extends ParallelDispatchEvent}
 * ——ImmersiveEngineering ClientProxy 直接 invokevirtual
 * {@code FMLClientSetupEvent.enqueueWork(Runnable)}，须由基类继承提供。
 *
 * SA-5.15（SA-4.8 REQUEST #3 P1 核对）：本类与真实 NeoForge 同样**不重复声明** enqueueWork，
 * 由基类 {@link ParallelDispatchEvent} 以 public 继承可见（JVM 方法解析沿超类链，
 * {@code invokevirtual FMLClientSetupEvent.enqueueWork(Runnable)} 可解析；反射
 * {@code getMethod} 可见、{@code getDeclaredMethod} 不在本类）：
 * <ul>
 *   <li>{@code public CompletableFuture<Void> enqueueWork(Runnable)}——行为级：同步 run + 已完成 future</li>
 *   <li>{@code public <T> CompletableFuture<T> enqueueWork(Supplier<T>)}——行为级：同步 get + 已完成 future</li>
 * </ul>
 * Mekanism 1.21.1 {@code mekanism.client.ClientRegistration.init(FMLClientSetupEvent)} 的真实调用形态
 * 即 {@code invokevirtual FMLClientSetupEvent.enqueueWork:(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;}。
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
