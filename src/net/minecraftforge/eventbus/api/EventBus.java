package net.minecraftforge.eventbus.api;

import nexus.forge.ForgeEventBus;

/**
 * Forge EventBus（内核 API 面，实现类）。
 *
 * 与真实 Forge 一致：每个总线实例持有独立订阅表；Forge 侧全局游戏总线为
 * MinecraftForge.EVENT_BUS（FORGE 总线），mod 生命周期总线为
 * FMLJavaModLoadingContext.get().getModEventBus()（MOD 总线）。
 * 引擎真实反射分发，异常逐条带 mod 归属记录（ForgeEventBus）。
 */
public class EventBus implements IEventBus {

    private final ForgeEventBus engine;

    public EventBus() {
        this("forge");
    }

    public EventBus(String name) {
        this.engine = new ForgeEventBus(name);
    }

    public ForgeEventBus engine() {
        return engine;
    }

    /** IEventBus.addListener 的直调实现（raw Consumer，事件类型按分发对象运行时判定）。 */
    public void addListenerRaw(java.util.function.Consumer<?> handler) {
        String modId = nexus.forge.ForgeKernel.currentModId();
        engine.addListener(Object.class, handler, modId);
    }

    @Override
    public void register(Object target) {
        String modId = nexus.forge.ForgeKernel.currentModId();
        int n = engine.register(target, modId);
        nexus.core.NexusLogger.info("ForgeEventBus[" + engine.name() + "]: " + n
                + " @SubscribeEvent methods registered by mod '" + modId + "' (from "
                + target.getClass().getName() + ")");
    }

    @Override
    public void post(Event event) {
        int fired = engine.post(event);
        nexus.core.NexusLogger.info("ForgeEventBus[" + engine.name() + "]: " + event.getClass().getSimpleName()
                + " posted -> " + fired + " handlers invoked (real dispatch)");
    }
}
