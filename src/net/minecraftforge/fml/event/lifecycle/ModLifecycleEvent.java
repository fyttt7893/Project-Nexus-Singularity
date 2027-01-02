package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.event.IModBusEvent;

/**
 * Forge ModLifecycleEvent（内核 API 面，SA-6.10）：MOD 总线全部生命周期事件的抽象基类。
 *
 * 真实 Forge 1.20.1 同构：{@code public abstract class ModLifecycleEvent extends Event}
 * （构造 {@code ModLifecycleEvent(ModContainer)}，公开 {@code description()}，抽象
 * {@code toString()}）。其下两组：可入队工作项的 setup 家族基类 {@link ParallelDispatchEvent}
 * （FMLCommonSetupEvent / FMLClientSetupEvent / FMLDedicatedServerSetupEvent / FMLLoadCompleteEvent）
 * 与 IMC / 数据生成事件（InterModEnqueueEvent / InterModProcessEvent / GatherDataEvent）。
 * 真实 1.19.3+ 的各生命周期事件均实现 {@code net.minecraftforge.fml.event.IModBusEvent}
 * （本树 {@code net/minecraftforge/fml/event/IModBusEvent.java}），此处统一由基类实现。
 *
 * 内核扩展（真实 API 之外的附加面，不破坏真实签名）：modId 记账——ForgeKernel 以
 * {@code new XxxSetupEvent(modId)} 投递，{@link #getModId()} 供诊断/证据面消费
 * （此前四个事件各自声明，现收敛到基类，继承可见、调用面不变）。
 *
 * SA-5.15 REQUEST #2 根因：本包此前无 ModLifecycleEvent / ParallelDispatchEvent，四个
 * setup 事件为 {@code final extends Event}，Forge 1.17+ 生态 mod 的
 * {@code invokevirtual XxxSetupEvent.enqueueWork(Runnable)} 必然 NoSuchMethodError
 * （Botania-1.20.1-457 ForgeCommonInitializer.commonSetup / ForgeClientInitializer.clientInit、
 * ImmersiveEngineering-1.20.1 ClientProxy.clientSetup 均为该调用形态）。
 */
public abstract class ModLifecycleEvent extends Event implements IModBusEvent {

    private final String modId;
    private final ModContainer container;

    /** 子类便利形态：无归属（真实 Forge 无此构造；供内核/测试直接构造事件时使用）。 */
    protected ModLifecycleEvent() {
        this((ModContainer) null);
    }

    /** 内核投递形态：携带 modId（ForgeKernel 逐 mod / 批次投递用）。 */
    protected ModLifecycleEvent(String modId) {
        this.modId = modId;
        this.container = null;
    }

    /**
     * 真实签名形态：按 ModContainer 构造（真实 Forge 各生命周期事件均由
     * {@code ModContainer.acceptEvent(new XxxEvent(this))} 投递）。
     */
    public ModLifecycleEvent(ModContainer container) {
        this.container = container;
        this.modId = container == null ? null : container.getModId();
    }

    /** 内核扩展面：本事件归属的 mod（真实 Forge 无此方法，诊断专用；容器构造时取容器 modId）。 */
    public String getModId() {
        return modId;
    }

    /** 构造时传入的容器（内核以 modId 形态投递时为 null——ABSENT，不反射伪造容器）。 */
    protected final ModContainer container() {
        return container;
    }

    /**
     * 真实 Forge 面：事件的诊断描述串（真实 FML 用于加载失败报告的条目文案）。
     * 行为级近似：{@code "事件类全名 (modId)"}——无 mod 依赖其精确格式。
     */
    public String description() {
        return getClass().getName() + " (" + modId + ")";
    }

    /** 真实 Forge 面：各事件以简名作为 toString（如 "FMLCommonSetupEvent"）。 */
    @Override
    public abstract String toString();
}
