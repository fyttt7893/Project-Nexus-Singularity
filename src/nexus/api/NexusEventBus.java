package nexus.api;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Nexus Shim 事件总线（R-02 修复版）。
 *
 * 旧版 Registration 持有强引用 Consumer，订阅方 lambda 类由隔离加载器定义、
 * 被宿主静态列表永久引用 -> 加载器永不回收（Review 报告泄漏链 A）。
 *
 * 修复：Registration 记账订阅方 ClassLoader；unregisterAll(ClassLoader) 随
 * NexusClassLoader.unload() 反注册；fire 语义不变（单订阅者异常不外抛）。
 */
public final class NexusEventBus {

    public static final class Registration {
        final Class<?> type;
        final Consumer<Object> handler;
        final ClassLoader ownerLoader;

        Registration(Class<?> type, Consumer<Object> handler, ClassLoader ownerLoader) {
            this.type = type;
            this.handler = handler;
            this.ownerLoader = ownerLoader;
        }

        public void cancel() {
            remove(type, handler);
        }
    }

    private static final Map<Class<?>, List<Consumer<Object>>> subscribers = new ConcurrentHashMap<>();
    private static final List<Registration> registrations = new CopyOnWriteArrayList<>();

    /** 订阅指定事件类型（记账订阅方加载器）。返回可用于取消的 Registration 句柄。 */
    public Registration subscribe(Class<?> type, Consumer<Object> handler) {
        subscribers.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(handler);
        Registration reg = new Registration(type, handler,
                Thread.currentThread().getContextClassLoader());
        registrations.add(reg);
        return reg;
    }

    /** 派发：单订阅者异常不阻断其余订阅者。 */
    public void fire(Object event) {
        if (event == null) {
            return;
        }
        List<Consumer<Object>> handlers = subscribers.get(event.getClass());
        if (handlers == null) {
            return;
        }
        for (Consumer<Object> h : handlers) {
            try {
                h.accept(event);
            } catch (Throwable t) {
                // 事件总线永不击穿宿主
                System.err.println("[NexusEventBus] subscriber failed on " + event.getClass().getName()
                        + ": " + t);
            }
        }
    }

    /** R-02：按订阅方加载器反注册（隔离舱卸载时调用）。 */
    public static void unregisterAll(ClassLoader owner) {
        if (owner == null) {
            return;
        }
        int removed = 0;
        for (Registration reg : registrations) {
            if (reg.ownerLoader == owner) {
                remove(reg.type, reg.handler);
                registrations.remove(reg);
                removed++;
            }
        }
    }

    private static void remove(Class<?> type, Consumer<Object> handler) {
        List<Consumer<Object>> list = subscribers.get(type);
        if (list != null) {
            list.remove(handler);
            if (list.isEmpty()) {
                subscribers.remove(type, list);
            }
        }
    }

    public int subscriberCount() {
        int n = 0;
        for (List<Consumer<Object>> l : subscribers.values()) {
            n += l.size();
        }
        return n;
    }

    public void clear() {
        subscribers.clear();
        registrations.clear();
    }
}
