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
 *  - register(Object)：反射扫描 @SubscribeEvent 单参方法（含父类与静态方法）；
 *    实参为 {@code Class} 时走静态订阅通道（真实 Forge {@code EventBus.register(Class)} 语义）
 *  - addListener(Consumer)：Forge 1.17+ 常用的函数式订阅（按事件类型归档）
 *  - post(Event)：按事件类型与超类型逐个真实调用（异常带归属记录，不吞不降级）
 *
 * 两个 API 面（net.minecraftforge.eventbus.api.EventBus 与
 * net.neoforged.bus.api.EventBus）均委托本引擎——与真实 Forge 单例
 * EventBus 语义一致：同一总线上所有 mod 共享一份订阅表。
 *
 * SA-3.5（Round 3，Forge 服务端入口加载链加固）：
 *  1. register/unregister 对称：新增 {@link #unregister(Object)} / {@link #isRegistered(Object)}
 *     / {@link #unregisterMod(String)}，与 register 同一归属口径（实例按恒等、静态类按声明类）
 *     滴除；register 增加真实 Forge {@code listeners.containsKey(target)} 去重语义——同一
 *     target 重复注册不翻倍（R6/R9-8 的 unregisterAll(ClassLoader) 覆盖卸舱面，本处补齐
 *     mod 自行 unregister 的对称面）。
 *  2. 生命周期事件（{@code *.fml.event.lifecycle.*}）对每个 handler **只投递一次**：
 *     真实 FML 的 MOD 总线按容器独立，每容器每阶段事件恰好投递一次；本内核 MOD 总线为
 *     共享单例且 ForgeKernel 逐 mod 投递 FMLCommonSetupEvent，旧实现使先加载 mod 的 setup
 *     处理器被后续每个 mod 的投递重复触发（N 个 mod -> N 次 enqueueWork/注册副作用）。
 *     现按 handler×事件类去重，与每容器一次的真实语义等价；注册表事件（RegisterEvent /
 *     RegistryEvent.Register，按注册表多次分发）不在此列。
 *  3. handler 真实异常（含 DeferredRegister Supplier 懒加载抛出）逐条以 {@code [FORGE]}
 *     分类行记录（ForgeDiagnostics），总线继续分发其余 handler——不阻断。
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
        /** SA-3.5：已投递过的生命周期事件类（每 handler 一次；仅在总线监视器内读写）。 */
        java.util.Set<Class<?>> lifecycleDelivered;

        Handler(Object target, Method method, String modId, ClassLoader ownerLoader) {
            this.target = target;
            this.method = method;
            this.modId = modId;
            this.ownerLoader = ownerLoader;
        }

        String describe() {
            return method != null ? method.getDeclaringClass().getName() + "#" + method.getName()
                    : String.valueOf(target == null ? "?" : target.getClass().getName());
        }
    }

    /** 订阅归属加载器：方法句柄取声明类，Consumer 取 lambda 定义类。 */
    private static ClassLoader ownerOf(Method m, Object target) {
        if (m != null) {
            return m.getDeclaringClass().getClassLoader();
        }
        return target != null ? target.getClass().getClassLoader() : null;
    }

    /**
     * 反射注册：扫描 target 类层级的全部 @SubscribeEvent 单参方法。
     * SA-3.5：实参为 {@code Class} 时走静态通道（真实 Forge EventBus.register(Class) 语义，
     * 旧实现扫描 java.lang.Class 自身方法 -> 恒 0 handler）；同一 target 恒等重复注册按真实
     * Forge {@code listeners.containsKey(target)} 语义忽略（返回 0）。
     */
    public synchronized int register(Object target, String modId) {
        if (target == null) {
            return 0;
        }
        if (target instanceof Class<?> clazz) {
            return registerStatic(clazz, modId);
        }
        if (isRegistered(target)) {
            NexusLogger.info("ForgeEventBus[" + name + "]: target already registered, duplicate register ignored (real Forge semantics): "
                    + target.getClass().getName() + " (mod '" + modId + "')");
            return 0;
        }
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

    /** 静态注册（@Mod.EventBusSubscriber 标注类）。SA-3.5：同一订阅类重复注册忽略。 */
    public synchronized int registerStatic(Class<?> clazz, String modId) {
        if (clazz == null) {
            return 0;
        }
        if (isRegistered(clazz)) {
            NexusLogger.info("ForgeEventBus[" + name + "]: static subscriber already registered, duplicate ignored: "
                    + clazz.getName() + " (mod '" + modId + "')");
            return 0;
        }
        int added = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (hasSubscribeAnnotation(m)) {
                addMethod(m, null, modId);
                added++;
            }
        }
        return added;
    }

    /**
     * SA-3.5：反注册（与 register 对称）。实例 target 按恒等滴除其全部 @SubscribeEvent
     * 处理器；{@code Class} target 滴除以该类声明的静态处理器（registerStatic 对称面）。
     * 返回滴除的处理器数。
     */
    public synchronized int unregister(Object target) {
        if (target == null) {
            return 0;
        }
        int removed;
        if (target instanceof Class<?> clazz) {
            removed = removeMatching(h -> h.target == null && h.method != null
                    && clazz.equals(h.method.getDeclaringClass()));
        } else {
            removed = removeMatching(h -> h.target == target);
        }
        NexusLogger.info("ForgeEventBus[" + name + "]: unregister " + describeTarget(target)
                + " -> " + removed + " handler(s) removed (register/unregister symmetric, SA-3.5)");
        return removed;
    }

    /** SA-3.5：按 modId 滴除全部处理器（内核侧失败舱/重载清理的对称面）。 */
    public synchronized int unregisterMod(String modId) {
        if (modId == null) {
            return 0;
        }
        int removed = removeMatching(h -> modId.equals(h.modId));
        if (removed > 0) {
            NexusLogger.info("ForgeEventBus[" + name + "]: unregisterMod '" + modId + "' -> "
                    + removed + " handler(s) removed (SA-3.5)");
        }
        return removed;
    }

    /** SA-3.5：是否已注册（与 unregister 同一口径）。 */
    public synchronized boolean isRegistered(Object target) {
        if (target == null) {
            return false;
        }
        if (target instanceof Class<?> clazz) {
            return hasHandler(h -> h.target == null && h.method != null
                    && clazz.equals(h.method.getDeclaringClass()));
        }
        return hasHandler(h -> h.target == target);
    }

    private interface HandlerPredicate {
        boolean test(Handler h);
    }

    private boolean hasHandler(HandlerPredicate p) {
        for (List<Handler> list : byEventType.values()) {
            for (Handler h : list) {
                if (p.test(h)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int removeMatching(HandlerPredicate p) {
        int removed = 0;
        for (List<Handler> list : byEventType.values()) {
            for (Handler h : list) {
                if (p.test(h) && list.remove(h)) {
                    removed++;
                }
            }
        }
        pruneEmpty();
        return removed;
    }

    private void pruneEmpty() {
        byEventType.values().removeIf(List::isEmpty);
    }

    private static String describeTarget(Object target) {
        return target instanceof Class<?> c ? c.getName() : target.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(target));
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

    /** 函数式订阅（Forge 1.17+ EventBus#addListener 形态）。
     *  SA-3.5 泄漏面修复：lambda 的声明类可能是内核 API 桩（典型：DeferredRegister.register(bus)
     *  的监听 lambda 声明类为 net.minecraftforge.registries.DeferredRegister，AppClassLoader 加载）——
     *  按声明类判归属会把 mod 的监听记到内核头上，NexusClassLoader.unload() 的
     *  unregisterAll(bay) 永远清不掉 -> 卸舱后仍被后续投递触发（关舱惰性装载 CNFE）。现优先取
     *  ForgeKernel 的当前 mod 舱线程上下文（loadMod 期间 = 正在加载的舱），无上下文再回退声明类。 */
    public void addListener(Class<?> eventType, Consumer<?> listener, String modId) {
        ClassLoader bay = ForgeKernel.currentBayLoader();
        ClassLoader owner = bay != null ? bay : ownerOf(null, listener);
        byEventType.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add(new Handler(listener, null, modId, owner));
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
        }
        pruneEmpty();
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

    /**
     * SA-3.5：生命周期事件（{@code net.minecraftforge.fml.event.lifecycle.*} /
     * {@code net.neoforged.fml.event.lifecycle.*}）对每个 handler 只投递一次——
     * 等价于真实 FML 每容器独立 MOD 总线的"每容器每阶段一次"语义（见类注释第 2 条）。
     * 注册表事件（RegisterEvent / RegistryEvent.*）按注册表多次分发，不在此列。
     */
    static boolean isLifecycleOnce(Class<?> eventClass) {
        String n = eventClass.getName();
        return n.startsWith("net.minecraftforge.fml.event.lifecycle.")
                || n.startsWith("net.neoforged.fml.event.lifecycle.");
    }

    /** 首次投递返回 true；已投递过返回 false（仅总线监视器内调用）。 */
    private static boolean markLifecycleDelivered(Handler h, Class<?> eventClass) {
        if (h.lifecycleDelivered == null) {
            h.lifecycleDelivered = new HashSet<>(4);
        }
        return h.lifecycleDelivered.add(eventClass);
    }

    /** 真实分发：按事件类型 + 全部超类型/接口真实调用订阅方法。
     *  R9-8 泄漏守卫：死舱（已卸载 bay）handler 投递前滴除；在途 NCDFE/CNFE
     *  （卸舱-投递竞态窗口）同样滴除并留痕——已卸舱的 mod 不再收到任何事件。
     *  SA-3.5：单个 handler 的真实异常（含 DeferredRegister Supplier 懒加载）以 [FORGE]
     *  分类行记录后继续其余 handler——总线不因一个 handler 阻断。
     *  返回实际尝试调用的 handler 数。 */
    public synchronized int post(Object event) {
        if (event == null) {
            return 0;
        }
        List<Handler> targets = new ArrayList<>();
        collectHandlers(event.getClass(), targets, new HashSet<>());
        boolean once = isLifecycleOnce(event.getClass());
        int attempted = 0;
        for (Handler h : targets) {
            if (isDeadBay(h)) {
                dropHandler(h, event, "pre-invoke: owning bay closed");
                continue;
            }
            if (once && !markLifecycleDelivered(h, event.getClass())) {
                // 共享 MOD 总线上的"每容器一次"语义：该 handler 已消费过本阶段事件
                continue;
            }
            attempted++;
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
                        attempted--;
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
                // SA-3.5：[FORGE] 分类行（阶段=事件类，verdict=类别，handler=归属方法，根因+帧）
                NexusLogger.error(ForgeDiagnostics.handlerLine(name, h.modId,
                        event.getClass().getSimpleName(), h.describe(), cause)
                        + " (REAL exception recorded, bus continues with remaining handlers)", cause);
            }
        }
        return attempted;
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
        pruneEmpty();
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

    /** SA-3.5：指定 mod 在本总线上的订阅处理器数（泄漏面诊断）。 */
    public synchronized int handlersOf(String modId) {
        int n = 0;
        for (List<Handler> list : byEventType.values()) {
            for (Handler h : list) {
                if (modId.equals(h.modId)) {
                    n++;
                }
            }
        }
        return n;
    }
}
