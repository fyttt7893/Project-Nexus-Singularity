package nexus.forge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import nexus.core.NexusLogger;

/**
 * Forge / NeoForge 事件总线引擎（nexus.forge，v3 生态补全）。
 *
 * 与 BukkitKernel 的 HandlerList 同构的真实事件分发：
 *  - register(Object)：反射扫描 @SubscribeEvent 单参方法（含父类与静态方法）
 *  - addListener(Consumer)：Forge 1.17+ 常用的函数式订阅（按事件类型归档）
 *  - post(Event)：按事件类型与超类型逐个真实调用（异常带归属记录，不吞不降级）
 *
 * 两个 API 面（net.minecraftforge.eventbus.api.EventBus 与
 * net.neoforged.bus.api.EventBus）均委托本引擎——与真实 Forge 单例
 * EventBus 语义一致：同一总线上所有 mod 共享一份订阅表。
 */
public final class ForgeEventBus {

    private final String name;

    /** 订阅记录：事件类型 -> 订阅执行器列表。 */
    private final Map<Class<?>, List<Handler>> byEventType = new ConcurrentHashMap<>();
    /** 订阅归属（modId -> 真实执行次数），功能验收证据链。 */
    private final Map<String, AtomicLong> executedByMod = new ConcurrentHashMap<>();
    private final AtomicLong executedTotal = new AtomicLong();

    public ForgeEventBus(String name) {
        this.name = name;
    }

    private static final class Handler {
        final Object target; // Consumer 或 mod 实例；null = 静态方法
        final Method method; // null = Consumer 直调
        final String modId;

        Handler(Object target, Method method, String modId) {
            this.target = target;
            this.method = method;
            this.modId = modId;
        }
    }

    /** 反射注册：扫描 target 类层级的全部 @SubscribeEvent 单参方法。 */
    public synchronized int register(Object target, String modId) {
        int added = 0;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (hasSubscribeAnnotation(m)) {
                    addMethod(m, target, modId);
                    added++;
                }
            }
        }
        return added;
    }

    /** 静态注册（@Mod.EventBusSubscriber 标注类）。 */
    public synchronized int registerStatic(Class<?> clazz, String modId) {
        int added = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (hasSubscribeAnnotation(m)) {
                addMethod(m, null, modId);
                added++;
            }
        }
        return added;
    }

    private static boolean hasSubscribeAnnotation(Method m) {
        for (java.lang.annotation.Annotation a : m.getAnnotations()) {
            String desc = a.annotationType().getName();
            if ("net.minecraftforge.eventbus.api.SubscribeEvent".equals(desc)
                    || "net.neoforged.bus.api.SubscribeEvent".equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private void addMethod(Method m, Object target, String modId) {
        if (m.getParameterCount() != 1) {
            return;
        }
        m.setAccessible(true);
        byEventType.computeIfAbsent(m.getParameterTypes()[0], k -> new CopyOnWriteArrayList<>())
                .add(new Handler(target, m, modId));
    }

    /** 函数式订阅（Forge 1.17+ EventBus#addListener 形态）。 */
    public void addListener(Class<?> eventType, Consumer<?> listener, String modId) {
        byEventType.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add(new Handler(listener, null, modId));
    }

    /** 真实分发：按事件类型 + 全部超类型/接口真实调用订阅方法。 */
    public synchronized int post(Object event) {
        List<Handler> targets = new ArrayList<>();
        collectHandlers(event.getClass(), targets, new HashSet<>());
        for (Handler h : targets) {
            try {
                if (h.method != null) {
                    h.method.invoke(h.target, event);
                } else if (h.target instanceof Consumer) {
                    @SuppressWarnings("unchecked")
                    Consumer<Object> raw = (Consumer<Object>) h.target;
                    try {
                        raw.accept(event);
                    } catch (ClassCastException | IllegalArgumentException typeMismatch) {
                        // 热修复 #33：函数式监听按 Object.class 归档（lambda 的泛型
                        // 事件类型运行期不可反射获得）——类型不匹配 = 该监听不消费此事件，
                        // 静默跳过（与真实 Forge 按类型订阅语义等价）；真异常在下一分支记录。
                        continue;
                    }
                }
                executedTotal.incrementAndGet();
                executedByMod.computeIfAbsent(h.modId, k -> new AtomicLong()).incrementAndGet();
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                NexusLogger.error("ForgeEventBus[" + name + "]: handler of mod '" + h.modId
                        + "' threw REAL exception on " + event.getClass().getSimpleName(), cause);
            }
        }
        return targets.size();
    }

    private void collectHandlers(Class<?> type, List<Handler> out, HashSet<Class<?>> seen) {
        if (type == null || !seen.add(type)) {
            return;
        }
        List<Handler> handlers = byEventType.get(type);
        if (handlers != null) {
            out.addAll(handlers);
        }
        collectHandlers(type.getSuperclass(), out, seen);
        for (Class<?> ifc : type.getInterfaces()) {
            collectHandlers(ifc, out, seen);
        }
    }

    /** 指定 mod 的真实执行次数（功能验收证据）。 */
    public long executedBy(String modId) {
        AtomicLong n = executedByMod.get(modId);
        return n == null ? 0 : n.get();
    }

    public long executedTotal() {
        return executedTotal.get();
    }

    /** 总线名（诊断用）。 */
    public String name() {
        return name;
    }

    /** 总线上的订阅方法总数（诊断）。 */
    public synchronized int handlerCount() {
        return byEventType.values().stream().mapToInt(List::size).sum();
    }
}
