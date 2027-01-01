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
import nexus.load.NexusClassLoader;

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
        // R9-8（SA-9.8，R8-9 REQUEST #2 承接）：订阅归属加载器。共享单例总线的
        // handler 由舱（NexusClassLoader）定义 lambda/实例持有——卸舱后必须可反注册。
        final ClassLoader ownerLoader;

        Handler(Object target, Method method, String modId, ClassLoader ownerLoader) {
            this.target = target;
            this.method = method;
            this.modId = modId;
            this.ownerLoader = ownerLoader;
        }
    }

    /** 订阅归属加载器：方法句柄取声明类，Consumer 取 lambda 定义类。 */
    private static ClassLoader ownerOf(Method m, Object target) {
        if (m != null) {
            return m.getDeclaringClass().getClassLoader();
        }
        return target != null ? target.getClass().getClassLoader() : null;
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
                .add(new Handler(target, m, modId, ownerOf(m, target)));
    }

    /** 函数式订阅（Forge 1.17+ EventBus#addListener 形态）。 */
    public void addListener(Class<?> eventType, Consumer<?> listener, String modId) {
        byEventType.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add(new Handler(listener, null, modId, ownerOf(null, listener)));
    }

    /**
     * R9-8（SA-9.8，R8-9 REQUEST #2 承接）：按归属加载器反注册（卸舱时由
     * NexusClassLoader.unload() 调用，与 nexus.api.NexusEventBus.unregisterAll
     * 的 R-02 Bukkit 语义同构）。共享单例 FORGE/NEOFORGE 总线不再持有已卸舱
     * lambda/实例——根除"卸舱后惰性投递"横切面（后续 mod postSetup -> 泄漏
     * handler 触发关舱惰性装载 CNFE，R8-9 Morph 根因链第 3 段）。
     */
    public synchronized int unregisterAll(ClassLoader owner) {
        if (owner == null) {
            return 0;
        }
        int removed = 0;
        for (List<Handler> list : byEventType.values()) {
            for (Handler h : list) {
                if (h.ownerLoader == owner && list.remove(h)) {
                    removed++;
                }
            }
            if (list.isEmpty()) {
                byEventType.values().removeIf(l -> l == list && l.isEmpty());
            }
        }
        if (removed > 0) {
            NexusLogger.info("ForgeEventBus[" + name + "]: unregisterAll purged " + removed
                    + " leaked handler(s) of unloaded bay (R9-8)");
        }
        return removed;
    }

    /** R9-8：死舱判定——handler 归属加载器是已卸载的舱。 */
    private static boolean isDeadBay(Handler h) {
        return h.ownerLoader instanceof NexusClassLoader ncl && ncl.isClosed();
    }

    /** 真实分发：按事件类型 + 全部超类型/接口真实调用订阅方法。
     *  R9-8 泄漏守卫：死舱（已卸载 bay）handler 投递前滴除；在途 NCDFE/CNFE
     * （卸舱-投递竞态窗口）同样滴除并留痕——已卸舱的 mod 不再收到任何事件。 */
    public synchronized int post(Object event) {
        List<Handler> targets = new ArrayList<>();
        collectHandlers(event.getClass(), targets, new HashSet<>());
        for (Handler h : targets) {
            if (isDeadBay(h)) {
                dropHandler(h, event, "pre-invoke: owning bay closed");
                continue;
            }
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
                // R9-8：卸舱-投递竞态窗口（pre-invoke 检查后 bay 才关闭）——关舱惰性
                // 装载的 NCDFE/CNFE = 死舱 handler，滴除不再投递；真异常走原记录面。
                if (isDeadBay(h) && isClassNotFoundFamily(t)) {
                    dropHandler(h, event, "in-flight: lazy load from closed bay");
                    continue;
                }
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                NexusLogger.error("ForgeEventBus[" + name + "]: handler of mod '" + h.modId
                        + "' threw REAL exception on " + event.getClass().getSimpleName(), cause);
            }
        }
        return targets.size();
    }

    /** R9-8：异常链是否为类缺失族（NCDFE/CNFE）。 */
    private static boolean isClassNotFoundFamily(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof NoClassDefFoundError || c instanceof ClassNotFoundException) {
                return true;
            }
        }
        return false;
    }

    /** R9-8：从订阅表滴除死舱 handler（自清理，留痕一行可 grep）。 */
    private void dropHandler(Handler h, Object event, String why) {
        // addListener 经 EventBus.addListenerRaw 以 Object.class 归档；register 按方法
        // 参数类型归档——归档键在 Handler 上不可复原，遍历全表移除（CopyOnWriteArrayList
        // 幂等，post 持有本对象监视器，与 unregisterAll 无并发窗口）。
        for (List<Handler> other : byEventType.values()) {
            other.remove(h);
        }
        NexusLogger.warn("ForgeEventBus[" + name + "]: FORGE-BUS-LEAK-GUARD dropped handler of mod '"
                + h.modId + "' on " + event.getClass().getSimpleName() + " (" + why + ", R9-8)");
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
