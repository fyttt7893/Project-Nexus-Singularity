package net.minecraftforge.eventbus.api;

import java.util.function.Consumer;

/**
 * Forge IEventBus（内核 API 面，v3 生态补全）。
 * 热修复 #3（Round 2 真实案例：spark-forge 期望 getModEventBus() 返回 IEventBus）。
 */
public interface IEventBus {

    void register(Object target);

    void post(Event event);

    default boolean postCancellable(Event event) {
        post(event);
        return event.isCanceled();
    }

    /** Forge 1.16.5+ 函数式订阅面（spark 等真实调用形态）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(Consumer<T> handler) {
        if (this instanceof EventBus) {
            ((EventBus) this).addListenerRaw((Consumer<?>) handler);
        }
    }
}
