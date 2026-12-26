package net.minecraftforge.fml.javafmlmod;

import net.minecraftforge.eventbus.api.EventBus;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * FMLJavaModLoadingContext（内核 API 面）：mod 生命周期总线（MOD 总线）
 * 的获取入口。真实 Forge 语义：mod 构造器可通过 get().getModEventBus()
 * 订阅 FMLCommonSetupEvent 等生命周期事件。ForgeKernel 在实例化 mod 前
 * 把当前 mod 绑定到线程上下文，本类原样返回共享 MOD 总线。
 *
 * 热修复 #3（Round 2 真实案例：spark-forge 期望 getModEventBus() 的
 * 描述符为 ()Lnet/minecraftforge/eventbus/api/IEventBus;）。
 */
public final class FMLJavaModLoadingContext {

    private static final EventBus MOD_BUS = new EventBus("FMLModContainer.MOD_BUS");

    private FMLJavaModLoadingContext() {
    }

    public static FMLJavaModLoadingContext get() {
        return new FMLJavaModLoadingContext();
    }

    public IEventBus getModEventBus() {
        return MOD_BUS;
    }
}
