package net.minecraftforge.fml.event.lifecycle;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import net.minecraftforge.fml.ModContainer;
import nexus.runtime.BehaviorProbe;

/**
 * Forge ParallelDispatchEvent（内核 API 面，SA-6.10）：允许入队工作项的 MOD 总线生命周期事件抽象基类。
 *
 * 真实 Forge 1.20.1 同构：{@code public abstract class ParallelDispatchEvent extends ModLifecycleEvent}，
 * 公开 {@code CompletableFuture<Void> enqueueWork(Runnable)}、
 * {@code <T> CompletableFuture<T> enqueueWork(Supplier<T>)}（真实实现委托
 * {@code ModContainer.getEventDispatcher().enqueueWork(work)}，内部为
 * {@code CompletableFuture.runAsync/supplyAsync(work, ModWorkManager.syncExecutor())}——mod 加载线程
 * 上调用即内联执行，异常捕获为异常完成的 future，不同步抛出）与 {@code ModContainer getContainer()}。
 * 继承者：FMLCommonSetupEvent / FMLClientSetupEvent / FMLDedicatedServerSetupEvent / FMLLoadCompleteEvent
 * （ImmersiveEngineering-1.20.1 IEContent.commonSetup 直接以本类型为处理器参数并以 invokevirtual
 * 调用本类 enqueueWork——类缺失即链接期 NoClassDefFoundError；Botania 则在叶类上 invokevirtual，
 * 由 JVM 沿超类链解析到本类）。
 *
 * 行为级实现（真实 FML 的串行退化形态，SA-5.15 REQUEST #3 的异常形态）：
 *  - 执行线程：调用线程内联（真实 ModWorkManager.syncExecutor 在 mod 加载线程上同样内联执行；
 *    内核事件在加载线程投递，故等价）——Runnable 直接 run / Supplier 直接 get，返回**已完成**的
 *    CompletableFuture，调用方随后 join/get 立即得到结果；
 *  - 异常形态：工作项抛出不同步反噬，而是捕获为异常完成的 future（与真实 runAsync/supplyAsync
 *    一致，{@code exceptionally/whenComplete} 的 mod 可正常接管），同时 BehaviorProbe 留痕一行
 *    （内核无 FML 工作屏障，留痕保证失败不静默）；
 *  - null 工作项：返回以 NullPointerException 异常完成的 future（真实 CompletableFuture 同样 NPE）。
 */
public abstract class ParallelDispatchEvent extends ModLifecycleEvent {

    private static final String API = "net.minecraftforge.fml.event.lifecycle.ParallelDispatchEvent.enqueueWork";

    /** 行为级串行执行器：调用线程内联。 */
    private static final Executor INLINE = Runnable::run;

    /** 子类便利形态：无归属。 */
    protected ParallelDispatchEvent() {
        super();
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod / 批次投递用）。 */
    protected ParallelDispatchEvent(String modId) {
        super(modId);
    }

    /** 真实签名形态：按 ModContainer 构造。 */
    public ParallelDispatchEvent(ModContainer container) {
        super(container);
    }

    /** 真实 Forge 面：事件归属容器（内核以 modId 形态投递时为 null——ABSENT）。 */
    public ModContainer getContainer() {
        return container();
    }

    /**
     * 真实 Forge 面：{@code CompletableFuture<Void> enqueueWork(Runnable)}。
     * 行为级：调用线程内联执行，返回已完成 future（异常捕获为异常完成）。
     */
    public CompletableFuture<Void> enqueueWork(final Runnable work) {
        BehaviorProbe.record(API, "enqueueWork(java.lang.Runnable) :: inline on calling thread (real FML: runAsync on sync executor)");
        if (work == null) {
            return failed(new NullPointerException("work"));
        }
        return CompletableFuture.runAsync(work, INLINE)
                .whenComplete((r, ex) -> {
                    if (ex != null) {
                        BehaviorProbe.record(API, "runnable failed: " + ex.getClass().getName()
                                + (ex.getMessage() == null ? "" : ": " + ex.getMessage()));
                    }
                });
    }

    /**
     * 真实 Forge 面：泛型重载 {@code <T> CompletableFuture<T> enqueueWork(Supplier<T>)}。
     * 行为级：调用线程内联求值，返回携带结果的已完成 future（异常捕获为异常完成）。
     */
    public <T> CompletableFuture<T> enqueueWork(final Supplier<T> work) {
        BehaviorProbe.record(API, "enqueueWork(java.util.function.Supplier) :: inline on calling thread (real FML: supplyAsync on sync executor)");
        if (work == null) {
            return failed(new NullPointerException("work"));
        }
        return CompletableFuture.supplyAsync(work, INLINE)
                .whenComplete((r, ex) -> {
                    if (ex != null) {
                        BehaviorProbe.record(API, "supplier failed: " + ex.getClass().getName()
                                + (ex.getMessage() == null ? "" : ": " + ex.getMessage()));
                    }
                });
    }

    /** Java 8 API 形态的异常完成 future（等价 CompletableFuture.failedFuture）。 */
    private static <U> CompletableFuture<U> failed(Throwable t) {
        CompletableFuture<U> f = new CompletableFuture<>();
        f.completeExceptionally(t);
        return f;
    }
}
