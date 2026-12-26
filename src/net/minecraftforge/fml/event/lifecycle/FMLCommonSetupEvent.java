package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;

/**
 * FMLCommonSetupEvent（内核 API 面）：mod 生命周期事件（MOD 总线）。
 * ForgeKernel 在 mod 实例化并完成订阅注册后真实投递——mod 的
 * FMLCommonSetupEvent 处理器（真实 mod 代码）被真实反射调用。
 */
public final class FMLCommonSetupEvent extends Event {

    private final String modId;

    public FMLCommonSetupEvent(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }
}
