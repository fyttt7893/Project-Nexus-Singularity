package net.neoforged.bus.api;

import java.util.function.Consumer;

/**
 * NeoForge IEventBus（内核 API 面，v3 生态补全）。
 * 热修复 #10（Round 1 真实案例：spark-neoforge 的类引用 IEventBus 接口）。
 */
public interface IEventBus {

    void register(Object target);

    void post(Event event);

    /** 热修复 #12（Round 3：spark-neoforge 调 IEventBus.addListener(Consumer)）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(Consumer<T> handler) {
        if (this instanceof EventBus) {
            ((EventBus) this).addListenerRaw((Consumer<?>) handler);
        }
    }
}
