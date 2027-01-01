package nexus.forge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import nexus.core.CompatVerdict;
import nexus.core.Ecosystem;
import nexus.core.ModArtifact;
import nexus.core.NexusLogger;
import nexus.load.NexusClassLoader;
import nexus.translate.TranslationEngine;

/**
 * ForgeKernel（v3 生态补全，根治“生态偏科”）：
 * 在 vanilla 宿主 JVM 内真实加载并驱动 Forge / NeoForge mod。
 *
 * 加载路径（全部真实执行，与 BukkitKernel 对 Bukkit 插件的处理同构）：
 *   mods.toml/neoforge.mods.toml 解析（ModScanner）+ @Mod 类内省（JarIntrospector）
 *   -> NexusClassLoader 隔离加载（net.minecraftforge.* / net.neoforged.* API 面
 *      由内核 jar parent-first 提供）
 *   -> @Mod 类实例化（真实 mod 构造器：无参 / (FMLJavaModLoadingContext)）
 *   -> @Mod.EventBusSubscriber 静态订阅自动注册（真实 Forge 语义）
 *   -> MOD 总线投递 FMLCommonSetupEvent（mod 的 setup 处理器真实执行）
 *   -> 宿主 DedicatedServer 捕获 + Brigadier dispatcher 就绪后依序投递：
 *      ServerAboutToStart -> ServerStarting -> RegisterCommands（前后对
 *      dispatcher 根节点快照，新增 literal 即 mod 真实注册的命令）
 *      -> ServerStarted；FORGE/NEOFORGE 两代事件类均投递（mod 按自己
 *      的 API 面订阅其中之一）。
 *
 * 命令真实链路：mod 在 RegisterCommandsEvent 处理器内 getDispatcher()
 * .register(...)（宿主真实 dispatcher，brigadier 单副本加载）-> 宿主
 * 控制台/RCON 分发 -> mod 命令真实执行。
 *
 * 诚实边界：Forge 1.20.1- 生产 mod 的 MC 方法调用为 SRG 名（func_XXXX），
 * 类名为官方 obf 名（短名，宿主可直接解析）；SRG -> 宿主成员名映射由
 * SrgRemapper 按宿主版本 MCPConfig tsrg 提供，缺失成员将得到真实
 * NoSuchMethodError（完整堆栈诊断，不掩盖）。
 */
public final class ForgeKernel {

    private static final ForgeKernel INSTANCE = new ForgeKernel();

    /** mod 归属线程上下文（EventBus.register 记账）。 */
    private static final ThreadLocal<String> CURRENT_MOD = new ThreadLocal<>();

    private final AtomicInteger expectedMods = new AtomicInteger(-1);
    private final AtomicInteger loadedMods = new AtomicInteger();
    private final CountDownLatch lifecycleFired = new CountDownLatch(1);
    private volatile boolean lifecycleDone;
    private volatile List<String> commandsRegistered = new ArrayList<>();
    private final long batchStart = System.currentTimeMillis();

    /** 每个 forge-like mod 的加载证据（modId -> 结果）。 */
    private final java.util.Map<String, ModLoadResult> resultsByMod =
            new java.util.concurrent.ConcurrentHashMap<>();

    private ForgeKernel() {
    }

    public static ForgeKernel get() {
        return INSTANCE;
    }

    /** 当前线程正在加载的 mod（EventBus 注册记账用）。 */
    public static String currentModId() {
        String id = CURRENT_MOD.get();
        return id == null ? "unknown" : id;
    }

    /** NexusKernel 在开始 forge-like 探测批次前声明总数（生命周期等待条件）。 */
    public void beginBatch(int expected) {
        expectedMods.set(expected);
        if (expected == 0) {
            // 无 forge mod：批次立即完成（宿主就绪后照常投递生命周期事件）
            lifecycleFired.countDown();
        }
    }

    /** 单个 mod 的加载结果（证据链）。 */
    public static final class ModLoadResult {
        public final String modId;
        public final String mainClass;
        public final Object instance;
        public final int busSubscribers;
        public final int setupHandlers;
        public final String diagnostic;

        ModLoadResult(String modId, String mainClass, Object instance,
                int busSubscribers, int setupHandlers, String diagnostic) {
            this.modId = modId;
            this.mainClass = mainClass;
            this.instance = instance;
            this.busSubscribers = busSubscribers;
            this.setupHandlers = setupHandlers;
            this.diagnostic = diagnostic;
        }

        public boolean constructed() {
            return instance != null;
        }
    }

    /**
     * 真实加载一个 Forge / NeoForge mod（NexusKernel.runProbes 调用）。
     */
    public ModLoadResult loadMod(ModArtifact artifact, NexusClassLoader loader) {
        List<String> entries = artifact.modAnnotatedClasses;
        if (entries.isEmpty()) {
            loadedMods.incrementAndGet();
            ModLoadResult r = new ModLoadResult(artifact.modId, "", null, 0, 0,
                    "no @Mod annotated class found (mods.toml parsed, but no entry class)");
            resultsByMod.put(artifact.modId, r);
            return r;
        }
        String modId = artifact.modId;
        Object instance = null;
        String mainClass = entries.get(0);
        StringBuilder diag = new StringBuilder();
        int busSubs = 0;
        int setupRan = 0;
        try {
            CURRENT_MOD.set(modId);
            // v6 修复：TCCL = mod 舱（balm/waystones 的 ServiceLoader 在 kernel TCCL 下
            // 永远空 -> NoSuchElementException，v5 16 轮 + v6 冒烟真实根因）。
            ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(loader);
            try {
            Class<?> clazz = Class.forName(mainClass, true, loader);
            instance = constructMod(clazz, diag);
            // @Mod.EventBusSubscriber 静态订阅自动注册（真实 Forge 语义）
            for (String sub : artifact.eventBusSubscriberClasses) {
                try {
                    Class<?> subClass = Class.forName(sub, true, loader);
                    busSubs += registerStaticSubscriber(subClass, artifact.ecosystem);
                } catch (Throwable t) {
                    NexusLogger.warn("ForgeKernel: @EventBusSubscriber class failed: " + sub + ": " + t);
                }
            }
            // MOD 总线投递 FMLCommonSetupEvent（两代事件类都投递，mod 按需消费）
            setupRan += postSetup(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext
                    .get().getModEventBus(), new net.minecraftforge.fml.event.lifecycle
                    .FMLCommonSetupEvent(modId), modId);
            setupRan += postSetup(net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext
                    .get().getModEventBus(), new net.neoforged.fml.event.lifecycle
                    .FMLCommonSetupEvent(modId), modId);
            diag.append("@Mod constructed: ").append(mainClass);
            if (instance != null) {
                diag.append(" (instance real)");
            }
            diag.append("; EventBusSubscriber classes=").append(artifact.eventBusSubscriberClasses.size());
            diag.append("; setup handlers invoked=").append(setupRan);
            } finally {
                Thread.currentThread().setContextClassLoader(prevTccl);
            }
        } catch (Throwable t) {
            diag.insert(0, "load failed: " + nexus.load.EntrypointInvoker.diagnosticOf(t) + " | ");
            instance = null;
        } finally {
            CURRENT_MOD.remove();
            loadedMods.incrementAndGet();
        }
        ModLoadResult r = new ModLoadResult(modId, mainClass, instance, busSubs, setupRan,
                diag.toString());
        resultsByMod.put(modId, r);
        return r;
    }

    /**
     * 构造器选择（真实 Forge/NeoForge 语义；热修复 #4：spark-neoforge 的
     * NeoForgeSparkMod(IEventBus, ModContainer)）：无参优先；否则逐构造器
     * 按参数类型注入内核提供的 API 实参（IEventBus / FMLJavaModLoadingContext /
     * ModContainer），不可注入的构造器跳过。
     */
    private Object constructMod(Class<?> clazz, StringBuilder diag) throws Exception {
        try {
            Constructor<?> noArg = clazz.getDeclaredConstructor();
            noArg.setAccessible(true);
            return noArg.newInstance();
        } catch (NoSuchMethodException noNoArg) {
            // 继续：注入式构造器
        }
        for (Constructor<?> c : clazz.getDeclaredConstructors()) {
            Class<?>[] params = c.getParameterTypes();
            Object[] args = new Object[params.length];
            boolean usable = true;
            for (int i = 0; i < params.length; i++) {
                Object arg = contextArg(params[i], clazz);
                if (arg == null) {
                    usable = false;
                    break;
                }
                args[i] = arg;
            }
            if (usable) {
                c.setAccessible(true);
                return c.newInstance(args);
            }
        }
        throw new IllegalStateException("no usable constructor on " + clazz.getName()
                + " (tried no-arg and context-injected forms)");
    }

    /** 内核可提供的构造器实参（按参数类型），不可提供返回 null。 */
    private Object contextArg(Class<?> param, Class<?> modClass) throws Exception {
        String name = param.getName();
        switch (name) {
            case "net.minecraftforge.eventbus.api.IEventBus":
                return net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
            case "net.neoforged.bus.api.IEventBus":
                return net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
            case "net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext":
                return net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get();
            case "net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext":
                return net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get();
            case "net.neoforged.fml.ModContainer":
                return modContainerProxy(modClass);
            default:
                return null;
        }
    }

    /** net.neoforged.fml.ModContainer 真实实例（v5：类形态 + modId 构造——接口形态
     * 曾致 spark IncompatibleClassChangeError）。 */
    private Object modContainerProxy(Class<?> modClass) {
        String modId = CURRENT_MOD.get() != null ? CURRENT_MOD.get()
                : modClass.getSimpleName().toLowerCase();
        return new net.neoforged.fml.ModContainer(modId);
    }

    /** 静态订阅类注册到对应总线（按注解 value 的 MOD/FORGE 语义：MOD -> 生命周期总线；FORGE/GAME -> 游戏总线）。 */
    private int registerStaticSubscriber(Class<?> subClass, Ecosystem eco) {
        int before = totalHandlers();
        try {
            boolean toModBus = usesModBus(subClass);
            Object bus = eco == Ecosystem.NEOFORGE
                    ? (toModBus ? net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()
                            : net.neoforged.neoforge.common.NeoForge.EVENT_BUS)
                    : (toModBus ? net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()
                            : net.minecraftforge.common.MinecraftForge.EVENT_BUS);
            // V9.5 修复：旧实现以 register(Object) 传 Class 对象，ForgeEventBus 扫描
            // java.lang.Class 的方法 -> 0 handlers。改走真正的 registerStatic 通道。
            int added;
            // V9.5-R2：四种总线对象均为 API 包装类（私有 engine 字段持有
            // ForgeEventBus），instanceof ForgeEventBus 永不匹配——先解包再注册。
            Object eng = bus.getClass().getMethod("engine").invoke(bus);
            if (eng instanceof ForgeEventBus feb) {
                added = feb.registerStatic(subClass, currentModId());
            } else {
                java.lang.reflect.Method register = bus.getClass()
                        .getMethod("register", Object.class);
                register.invoke(bus, subClass);
                added = totalHandlers() - before;
            }
            NexusLogger.info("ForgeKernel: @EventBusSubscriber " + subClass.getName()
                    + " -> " + (toModBus ? "MOD" : "GAME") + " bus (+"
                    + added + " handlers, eco=" + eco + ")");
            return added;
        } catch (Throwable t) {
            NexusLogger.warn("ForgeKernel: static subscriber registration failed on "
                    + subClass.getName() + ": " + t);
            return 0;
        }
    }

    /** 读 @EventBusSubscriber 的 Bus 值（缺省 = 游戏总线）。
     *  R4-5（R3-8 REQUEST #3）：NeoForge 1.20.5+ 顶级注解
     *  {@code net.neoforged.fml.common.EventBusSubscriber} 的总线选择器是 bus()（单值），
     *  与旧 Mod$EventBusSubscriber 的 value()（数组）形态不同——同步加分支。 */
    private boolean usesModBus(Class<?> clazz) {
        for (java.lang.annotation.Annotation a : clazz.getAnnotations()) {
            String name = a.annotationType().getName();
            if (name.endsWith("Mod$EventBusSubscriber")) {
                try {
                    Method value = a.annotationType().getMethod("value");
                    Object[] buses = (Object[]) value.invoke(a);
                    for (Object bus : buses) {
                        if ("MOD".equals(bus.toString())) {
                            return true;
                        }
                    }
                } catch (Exception ignored) {
                    // 注解形态差异：按缺省游戏总线
                }
            } else if (name.equals("net.neoforged.fml.common.EventBusSubscriber")) {
                try {
                    // 顶级形态：Bus bus() 单值（FORGE/GAME -> 游戏总线，MOD -> 生命周期总线）
                    Method bus = a.annotationType().getMethod("bus");
                    return "MOD".equals(bus.invoke(a).toString());
                } catch (Exception ignored) {
                    // 缺省 FORGE/GAME = 游戏总线
                }
            }
        }
        return false;
    }

    private int postSetup(Object bus, Object event, String modId) {
        try {
            // V9.5 修复：旧实现先按事件具体类做 getMethod("post", eventClass) 精确匹配，
            // 而 ForgeEventBus.post 只声明 post(Event) -> NoSuchMethodException 被
            // 静默吞掉 -> FMLCommonSetupEvent 从未投递到任何 MOD 总线（全 Forge 模组
            // "no lifecycle handlers executed" 根因）。改为直接用 findPostMethod。
            Method post = findPostMethod(bus, event);
            if (post == null) {
                NexusLogger.warn("ForgeKernel: MOD bus post method not found for "
                        + event.getClass().getName() + " (" + modId + ")");
                return 0;
            }
            long beforeExec = executedByBus(bus);
            post.invoke(bus, event);
            int executed = (int) (executedByBus(bus) - beforeExec);
            if (executed <= 0) {
                NexusLogger.warn("ForgeKernel: " + event.getClass().getSimpleName()
                        + " posted for " + modId + " but 0 handlers executed");
            }
            return executed > 0 ? 1 : 0;
        } catch (Throwable t) {
            NexusLogger.error("ForgeKernel: MOD bus post failed for "
                    + event.getClass().getName() + " (" + modId + ")", t);
            return 0;
        }
    }

    private Method findPostMethod(Object bus, Object event) {
        for (Method m : bus.getClass().getMethods()) {
            if (!"post".equals(m.getName()) || m.getParameterCount() != 1) {
                continue;
            }
            if (m.getParameterTypes()[0].isInstance(event)) {
                return m;
            }
        }
        return null;
    }

    private long executedByBus(Object bus) {
        try {
            Method engine = bus.getClass().getDeclaredMethod("engine");
            engine.setAccessible(true);
            Object e = engine.invoke(bus);
            return ((Number) e.getClass().getMethod("executedTotal").invoke(e)).longValue();
        } catch (Throwable t) {
            return 0;
        }
    }

    private int totalHandlers() {
        int total = 0;
        total += ((net.minecraftforge.eventbus.api.EventBus)
                net.minecraftforge.common.MinecraftForge.EVENT_BUS).engine().handlerCount();
        total += ((net.minecraftforge.eventbus.api.EventBus)
                net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()).engine().handlerCount();
        total += ((net.neoforged.bus.api.EventBus)
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS).engine().handlerCount();
        total += ((net.neoforged.bus.api.EventBus)
                net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()).engine().handlerCount();
        return total;
    }

    private int forgeEngine(net.minecraftforge.eventbus.api.EventBus bus) {
        try {
            return bus.engine().handlerCount();
        } catch (Throwable t) {
            return 0;
        }
    }

    private int neoEngine(net.neoforged.bus.api.EventBus bus) {
        try {
            return bus.engine().handlerCount();
        } catch (Throwable t) {
            return 0;
        }
    }

    // ================= 宿主生命周期投递 =================

    /** 后台等待：宿主 DedicatedServer + dispatcher 就绪 + forge 批次加载完成 -> 依序投递生命周期事件。 */
    public void bootLifecycleWaiter() {
        Thread waiter = new Thread(this::awaitAndFire, "nexus-forge-lifecycle");
        waiter.setDaemon(true);
        waiter.start();
    }

    private void awaitAndFire() {
        long deadline = System.currentTimeMillis() + 300_000L; // 最多等 5 分钟
        while (System.currentTimeMillis() < deadline && !lifecycleDone) {
            TranslationEngine engine = TranslationEngine.get();
            Object server = engine == null ? null : engine.bridge().dedicatedServer();
            Object dispatcher = engine == null ? null : engine.bridge().dispatcher();
            boolean batchComplete = expectedMods.get() >= 0
                    && loadedMods.get() >= expectedMods.get();
            if (server != null && dispatcher != null && batchComplete) {
                fireLifecycle(engine, server, dispatcher);
                return;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
        }
        if (!lifecycleDone) {
            NexusLogger.warn("ForgeKernel: lifecycle waiter timed out (server="
                    + (TranslationEngine.get() != null
                            && TranslationEngine.get().bridge().dedicatedServer() != null)
                    + ") — mods keep construction-level verdicts");
            lifecycleFired.countDown();
        }
    }

    private synchronized void fireLifecycle(TranslationEngine engine, Object server, Object dispatcher) {
        if (lifecycleDone) {
            return;
        }
        lifecycleDone = true;
        try {
            NexusLogger.info("ForgeKernel: host captured — firing server lifecycle "
                    + "(real DedicatedServer + real Brigadier dispatcher)");
            // 两代事件面各投一份（mod 按自己编译目标的 API 消费）
            postForgeGame(new net.minecraftforge.event.server.ServerAboutToStartEvent(server));
            postNeoGame(new net.neoforged.neoforge.event.server.ServerAboutToStartEvent(server));
            postForgeGame(new net.minecraftforge.event.server.ServerStartingEvent(server));
            postNeoGame(new net.neoforged.neoforge.event.server.ServerStartingEvent(server));
            // RegisterCommands：前后快照 -> 命令归属
            Set<String> before = dispatcherLabels(dispatcher);
            postForgeGame(new net.minecraftforge.event.RegisterCommandsEvent(dispatcher));
            postNeoGame(new net.neoforged.neoforge.event.RegisterCommandsEvent(dispatcher));
            Set<String> after = dispatcherLabels(dispatcher);
            Set<String> added = new LinkedHashSet<>(after);
            added.removeAll(before);
            commandsRegistered = new ArrayList<>(added);
            NexusLogger.result("ForgeKernel: RegisterCommandsEvent fired — mods registered "
                    + commandsRegistered.size() + " real command(s) into host dispatcher: "
                    + commandsRegistered);
            postForgeGame(new net.minecraftforge.event.server.ServerStartedEvent(server));
            postNeoGame(new net.neoforged.neoforge.event.server.ServerStartedEvent(server));
        } catch (Throwable t) {
            NexusLogger.error("ForgeKernel: lifecycle firing failed (partial events may have fired)", t);
        } finally {
            lifecycleFired.countDown();
        }
    }

    private void postForgeGame(net.minecraftforge.eventbus.api.Event event) {
        try {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(event);
        } catch (Throwable t) {
            NexusLogger.error("ForgeKernel: FORGE bus post failed on "
                    + event.getClass().getSimpleName(), t);
        }
    }

    private void postNeoGame(net.neoforged.bus.api.Event event) {
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        } catch (Throwable t) {
            NexusLogger.error("ForgeKernel: NEOFORGE bus post failed on "
                    + event.getClass().getSimpleName(), t);
        }
    }

    /** dispatcher 根节点的全部 literal（反射，无编译期 brigadier 依赖）。 */
    private Set<String> dispatcherLabels(Object dispatcher) {
        Set<String> out = new HashSet<>();
        try {
            Method getRoot = dispatcher.getClass().getMethod("getRoot");
            Object root = getRoot.invoke(dispatcher);
            Method getChildren = root.getClass().getMethod("getChildren");
            Collection<?> children = (Collection<?>) getChildren.invoke(root);
            for (Object child : children) {
                try {
                    out.add(String.valueOf(child.getClass().getMethod("getName").invoke(child)));
                } catch (Exception ignored) {
                    // 非 literal 节点：跳过
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("ForgeKernel: dispatcher snapshot failed: " + t);
        }
        return out;
    }

    /** 等待生命周期投递完成（NexusKernel 在 forge 批次加载完后调用，随后计算最终 verdict）。 */
    public boolean awaitLifecycle(long timeoutMs) {
        try {
            return lifecycleFired.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return lifecycleDone;
        }
    }

    public List<String> commandsRegistered() {
        return commandsRegistered;
    }

    /** mod 生命周期内真实执行的事件处理器次数（FORGE/NEOFORGE 游戏总线 + MOD 总线）。 */
    public long handlersExecutedBy(String modId) {
        long total = gameEngine(net.minecraftforge.common.MinecraftForge.EVENT_BUS).executedBy(modId)
                + modEngineForge().executedBy(modId)
                + gameEngineNeo().executedBy(modId)
                + modEngineNeo().executedBy(modId);
        return total;
    }

    private nexus.forge.ForgeEventBus gameEngine(net.minecraftforge.eventbus.api.IEventBus bus) {
        return ((net.minecraftforge.eventbus.api.EventBus) bus).engine();
    }

    private nexus.forge.ForgeEventBus modEngineForge() {
        return ((net.minecraftforge.eventbus.api.EventBus)
                net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()).engine();
    }

    private nexus.forge.ForgeEventBus gameEngineNeo() {
        return ((net.neoforged.bus.api.EventBus)
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS).engine();
    }

    private nexus.forge.ForgeEventBus modEngineNeo() {
        return net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().engine();
    }

    /** 批次开始至今的毫秒数（诊断）。 */
    public long elapsedMs() {
        return System.currentTimeMillis() - batchStart;
    }
}
