package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.fml.ModContainer;

/**
 * Forge FMLClientSetupEvent（内核 API 面，热修复 #11：spark-forge 构造器真实引用）。
 *
 * 真实 Forge 1.20.1 层次：{@code extends ParallelDispatchEvent implements IModBusEvent}，
 * 构造 {@code FMLClientSetupEvent(ModContainer)}——SA-6.10 对齐（原 {@code final extends Event}
 * 无 enqueueWork）。真实调用形态：
 * Botania-1.20.1 ForgeClientInitializer.clientInit 与 ImmersiveEngineering-1.20.1 ClientProxy.clientSetup
 * 的 {@code invokevirtual FMLClientSetupEvent.enqueueWork:(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;}
 * ——由 JVM 沿超类链解析到基类 {@link ParallelDispatchEvent} 的两个 public 行为级实现，
 * 本类不重复声明（与真实 Forge 类形一致）。
 */
public class FMLClientSetupEvent extends ParallelDispatchEvent {

    /** 真实签名形态：按 ModContainer 构造。 */
    public FMLClientSetupEvent(ModContainer container) {
        super(container);
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod 投递用，SA-4.8 客户端 CLIENT_SETUP 阶段）。 */
    public FMLClientSetupEvent(String modId) {
        super(modId);
    }

    @Override
    public String toString() {
        return "FMLClientSetupEvent";
    }
}
