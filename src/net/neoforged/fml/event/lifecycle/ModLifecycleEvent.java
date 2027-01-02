package net.neoforged.fml.event.lifecycle;

import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;

/**
 * NeoForge ModLifecycleEvent（内核 API 面）：全部 MOD 总线生命周期事件的抽象基类。
 *
 * 真实 NeoForge 1.21.1 同构：{@code public abstract class ModLifecycleEvent
 * extends Event implements IModBusEvent}（Forge 侧 net.minecraftforge 同名类同构）。
 * 内核扩展（真实 API 之外的附加面，不破坏真实签名）：modId 记账——ForgeKernel
 * 以 {@code new FMLCommonSetupEvent(modId)} 投递，getModId() 供诊断/证据面消费。
 */
public abstract class ModLifecycleEvent extends Event implements IModBusEvent {

    private final String modId;

    /** 真实签名形态：无参构造（真实 NeoForge 各生命周期事件均无参构造）。 */
    protected ModLifecycleEvent() {
        this(null);
    }

    /** 内核投递形态：携带 modId（ForgeKernel 批次投递用）。 */
    protected ModLifecycleEvent(String modId) {
        this.modId = modId;
    }

    /** 内核扩展面：本事件归属的 mod（真实 NeoForge 无此方法，诊断专用）。 */
    public String getModId() {
        return modId;
    }
}
