package net.minecraftforge.eventbus.api;

import nexus.runtime.BehaviorProbe;

import java.util.function.Consumer;

/**
 * Forge IEventBus（内核 API 面，v3 生态补全）。
 * 热修复 #3（Round 2 真实案例：spark-forge 期望 getModEventBus() 返回 IEventBus）。
 * v6 补全：addListener 全量重载（jei JustEnoughItems.<init> 真实调用形态——
 * v6 冒烟 NSME 'addListener(EventPriority, boolean, ...)'）。
 */
public interface IEventBus {

    void register(Object target);

    void post(Event event);

    default boolean postCancellable(Event event) {
        post(event);
        return event.isCanceled();
    }

    /** Forge 函数式订阅面（spark 等真实调用形态）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：EventPriority 形态。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(EventPriority priority, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：EventPriority + receiveCancelled 形态（jei 真实调用）。 */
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

    /** v6：EventPriority + receiveCancelled + 显式事件类型（完整 Forge 面）。 */
    @SuppressWarnings("unchecked")
    default <T extends Event> void addListener(EventPriority priority, boolean receiveCancelled,
            Class<T> eventType, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** 泛型事件订阅面（真实 Forge GenericEvent 消费者）。 */
    @SuppressWarnings("unchecked")
    default <T extends GenericEvent>
            void addGenericListener(Class<?> eventClass, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    /** v6：GenericEvent + EventPriority 完整形态。 */
    @SuppressWarnings("unchecked")
    default <T extends GenericEvent>
            void addGenericListener(Class<?> eventClass, EventPriority priority,
            boolean receiveCancelled, Consumer<T> handler) {
        addListenerRaw((Consumer<?>) handler);
    }

    default void unregister(Object target) {
        BehaviorProbe.record("net.minecraftforge.eventbus.api.IEventBus.unregister", "unregister(Object)");
    }

    default boolean isRegistered(Object target) {
        BehaviorProbe.record("net.minecraftforge.eventbus.api.IEventBus.isRegistered", "isRegistered(Object)");
        return false;
    }

    /**
     * 内核真实入口：事件总线实现消费（EventBus.addListenerRaw）。
     * 各 default 重载最终收敛于此，签名变化不再击穿链接面。
     */
    void addListenerRaw(Consumer<?> handler);
}
