package net.neoforged.fml.event.lifecycle;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import nexus.runtime.BehaviorProbe;

/**
 * NeoForge ParallelDispatchEvent（内核 API 面）：允许工作项入队的生命周期事件抽象基类。
 *
 * 真实 NeoForge 1.21.1 同构：{@code public abstract class ParallelDispatchEvent
 * extends ModLifecycleEvent}，FMLCommonSetupEvent / FMLClientSetupEvent /
 * FMLDedicatedServerSetupEvent / FMLLoadCompleteEvent 均继承本类。
 *
 * SA-4.3 真实根因：ImmersiveEngineering 服务端
 * {@code NoClassDefFoundError: net/neoforged/fml/event/lifecycle/ParallelDispatchEvent}
 * ——IE 的 {@code IEContent.commonSetup(ParallelDispatchEvent)} 与
 * {@code ClientProxy} 直接以 invokevirtual 调用本类 enqueueWork，类缺失即链接期崩溃。
 *
 * 行为级实现（真实 FML 语义的串行退化形态）：enqueueWork 同步执行入队工作项
 * （Runnable 直接 run / Supplier 直接 get），返回已完成 CompletableFuture——
 * 调用方后续 join/get 立即得到结果，不引入真实 FML 的并行执行器与屏障等待。
 */
public abstract class ParallelDispatchEvent extends ModLifecycleEvent {

    /** 真实签名形态：无参构造。 */
    protected ParallelDispatchEvent() {
        super();
    }

    /** 内核投递形态：携带 modId（ForgeKernel 批次投递用）。 */
    protected ParallelDispatchEvent(String modId) {
        super(modId);
    }

    /**
     * 真实 NeoForge 面：{@code CompletableFuture<Void> enqueueWork(Runnable)}。
     * 行为级实现：直接 run，返回已完成 future。
     */
    public CompletableFuture<Void> enqueueWork(Runnable runnable) {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork",
                "enqueueWork(java.lang.Runnable)");
        runnable.run();
        return CompletableFuture.completedFuture(null);
    }

    /**
     * 真实 NeoForge 面：泛型重载 {@code <T> CompletableFuture<T> enqueueWork(Supplier<T>)}。
     * 行为级实现：直接 get，返回已完成 future。
     */
    public <T> CompletableFuture<T> enqueueWork(Supplier<T> supplier) {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork",
                "enqueueWork(java.util.function.Supplier)");
        return CompletableFuture.completedFuture(supplier.get());
    }
}
