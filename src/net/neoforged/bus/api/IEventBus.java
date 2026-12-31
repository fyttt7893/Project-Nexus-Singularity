package net.neoforged.bus.api;

import nexus.runtime.BehaviorProbe;

import java.util.function.Consumer;

/**
 * NeoForge IEventBus（内核 API 面，v3 生态补全）。
 * 热修复 #10（Round 1 真实案例：spark-neoforge 的类引用 IEventBus 接口）。
 * v6 补全：addListener 全量重载（与 Forge 侧同构——appleskin-neoforge /
 * curios-neoforge 等真实调用面）。
 */
public interface IEventBus {

    void register(Object target);

    void post(Event event);

    default boolean postCancellable(Event event) {
        post(event);
        return event.isCanceled();
    }

    /** 热修复 #12（Round 3：spark-neoforge 调 IEventBus.addListener(Consumer)）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：EventPriority 形态。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(EventPriority priority, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：EventPriority + receiveCancelled 形态。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(EventPriority priority, boolean receiveCancelled,
            Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：显式事件类型形态。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(Class<T> eventType, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：EventPriority + receiveCancelled + 显式事件类型（完整 NeoForge 面）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(EventPriority priority, boolean receiveCancelled,
            Class<T> eventType, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    default void unregister(Object target) {
        BehaviorProbe.record("net.neoforged.bus.api.IEventBus.unregister", "unregister(Object)");
    }

    default boolean isRegistered(Object target) {
        BehaviorProbe.record("net.neoforged.bus.api.IEventBus.isRegistered", "isRegistered(Object)");
        return false;
    }

    /** 内核真实入口：EventBus.addListenerRaw 消费（各 default 重载收敛于此）。 */
    void addListenerRaw(Consumer<?> handler);
}
