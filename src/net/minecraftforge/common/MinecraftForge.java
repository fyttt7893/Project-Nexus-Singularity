package net.minecraftforge.common;

import net.minecraftforge.eventbus.api.EventBus;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Forge MinecraftForge（内核 API 面）：游戏全局事件总线（FORGE 总线）。
 * 字段类型 EventBus 与真实 Forge 1.16.5-1.20.1 的
 * {@code MinecraftForge.EVENT_BUS} 声明一致。
 */
public final class MinecraftForge {

    public static final IEventBus EVENT_BUS = new EventBus("minecraftforge.EVENT_BUS");

    private MinecraftForge() {
    }
}
