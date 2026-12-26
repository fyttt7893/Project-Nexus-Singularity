package net.neoforged.bus.api;

import nexus.core.NexusLogger;
import nexus.forge.ForgeEventBus;

/**
 * NeoForge EventBus（内核 API 面）。
 * 分发引擎 nexus.forge.ForgeEventBus（真实反射分发），与 Forge 侧同构。
 */
public class EventBus implements IEventBus {

    private final ForgeEventBus engine;

    public EventBus(String name) {
        this.engine = new ForgeEventBus(name);
    }

    public ForgeEventBus engine() {
        return engine;
    }

    /** IEventBus.addListener 的直调实现（raw Consumer）。 */
    public void addListenerRaw(java.util.function.Consumer<?> handler) {
        String modId = nexus.forge.ForgeKernel.currentModId();
        engine.addListener(Object.class, handler, modId);
    }

    @Override
    public void register(Object target) {
        String modId = nexus.forge.ForgeKernel.currentModId();
        int n = engine.register(target, modId);
        NexusLogger.info("NeoForgeEventBus[" + engine.name() + "]: " + n
                + " @SubscribeEvent methods registered by mod '" + modId + "' (from "
                + target.getClass().getName() + ")");
    }

    @Override
    public void post(Event event) {
        int fired = engine.post(event);
        NexusLogger.info("NeoForgeEventBus[" + engine.name() + "]: " + event.getClass().getSimpleName()
                + " posted -> " + fired + " handlers invoked (real dispatch)");
    }
}
