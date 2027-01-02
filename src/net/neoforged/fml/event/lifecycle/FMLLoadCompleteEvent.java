package net.neoforged.fml.event.lifecycle;
import nexus.runtime.BehaviorProbe;

/**
 * NeoForge FMLLoadCompleteEvent（内核 API 面）：MOD 总线生命周期尾部事件。
 *
 * SA-4.3 重写：此前为 StubGenerator 生成的非 Event 桩（enqueueWork 返回 null，
 * 不可投递——ForgeKernel.fireLoadCompleteStage 因此只投 Forge 侧同名类）。
 * 现按真实 NeoForge 1.21.1 层次 {@code extends ParallelDispatchEvent}：
 * 是 net.neoforged.bus.api.Event（可投递），enqueueWork 继承基类行为级实现
 * （直接执行 + 已完成 future，不再返回 null）。Jade-1.21.1-NeoForge 真实
 * 引用 {@code loadComplete(FMLLoadCompleteEvent)} 处理器。
 */
public class FMLLoadCompleteEvent extends ParallelDispatchEvent {

    /** 真实签名形态：无参构造（真实 NeoForge 同签名）。 */
    public FMLLoadCompleteEvent() {
        BehaviorProbe.record("net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent.FMLLoadCompleteEvent", "FMLLoadCompleteEvent()");
    }

    /** 内核投递形态：携带批次/mod id（ForgeKernel.fireLoadCompleteStage 投递用）。 */
    public FMLLoadCompleteEvent(String modId) {
        super(modId);
    }
}
