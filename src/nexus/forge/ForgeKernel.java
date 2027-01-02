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
import nexus.load.SideDetector;
import nexus.translate.TranslationEngine;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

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
 * SA-3.5（Round 3：Forge 服务端入口加载链加固）——与真实 FML 的阶段序对齐：
 *   CLASS_LOAD -> CONSTRUCT（无参构造器 = FMLModContainer.constructMod 主路径，
 *   注入式构造器逐尝试）-> STATIC_SUBSCRIBE -> COMMON_SETUP（逐 mod）
 *   -> LOAD_REGISTRIES（批次级：ForgeRegistries 全表 RegistryEvent.Register +
 *   RegisterEvent.fireAll，DeferredRegister 的 Supplier 在此真实懒加载）
 *   -> LOAD_COMPLETE（批次级 FMLLoadCompleteEvent）-> 宿主生命周期（server 事件）。
 *   每一阶段、每一 mod 的异常单独分类记录（{@code [FORGE] mod=.. stage=.. verdict=..}，
 *   ForgeDiagnostics），不阻断同批其它 mod——与 ModLoader 的 ModLoadingStage
 *   容器级隔离同构。DeferredRegister 的 Supplier 懒加载失败只在总线层逐 handler 记录，
 *   不阻断后续 handler。
 *
 * 诚实边界：Forge 1.20.1- 生产 mod 的 MC 方法调用为 SRG 名（func_XXXX），
 * 类名为官方 obf 名（短名，宿主可直接解析）；SRG -> 宿主成员名映射由
 * SrgRemapper 按宿主版本 MCPConfig tsrg 提供，缺失成员将得到真实
 * NoSuchMethodError（完整堆栈诊断，不掩盖）。
 *
 * SA-4.8（Round 4：Mekanism SERVER_ONLY 根修——NeoForge 客户端入口未执行）：
 * 客户端环境（ClientHarness，-Dnexus.side=client）此前只走 EntrypointInvoker 的
 * 「无参构造浅实例化」路径——注入式构造器形态（MekanismClient(ModContainer)、
 * Mekanism(ModContainer, IEventBus)）恒 NoSuchMethodException，静态订阅 / 生命周期
 * 事件分发全部缺席，客户端 verdict 恒 ISOLATED_PROBED -> 双端判 SERVER_ONLY。
 * 现 {@link #loadModClient} 在客户端环境执行与真实 FML 同序的完整客户端生命周期：
 *   @Mod 类按 dist 选类（显式 dist=CLIENT 优先、无 dist 次之、dist=DEDICATED_SERVER 跳过，
 *   与 FMLJavaModLanguageProvider 的 dist 过滤同义）-> FMLEnvironment.dist = CLIENT
 *   （DistExecutor *WhenOn(Dist.CLIENT) / mod 自检 FMLEnvironment.dist 取 client 分支）
 *   -> CLASS_LOAD -> CONSTRUCT -> STATIC_SUBSCRIBE -> COMMON_SETUP（MOD 总线
 *   FMLCommonSetupEvent）-> CLIENT_SETUP（MOD 总线 FMLClientSetupEvent，两代事件类）
 *   -> 批次级 LOAD_REGISTRIES / LOAD_COMPLETE。逐 @Mod 类容器级隔离（一个类失败不阻断
 *   同 mod 其余 @Mod 类，与 ModLoader 容器隔离同构）。
 * 证据行：{@code [FORGE] mod=.. side=client FMLEnvironment dist applied ..}、
 * {@code [FORGE] mod=.. stage=CLIENT_SETUP ..}、
 * {@code [FORGE] mod=.. stages=...,CLIENT_SETUP verdict=OK ..}；
 * EntrypointInvoker 据此落 {@code [ENTRYPOINT] side=client .. client lifecycle executed}。
 *
 * SA-6.7（Round 6：RegisterCommandsEvent 派发时机根修——spark/Jade/Mekanism 命令注册解锁）：
 * SA-5.12 发现旧实现唯一派发点在宿主生命周期等待器（fireLifecycle），而 runProbes 逐舱
 * finally 在每个 forge 舱 loadMod 后立即 unload——共享总线订阅被 unregisterAll 清空之后
 * 才派发（日志 {@code mods registered 0 real command(s)}），mod 的命令注册回调永无触发
 * 机会。真实 FML 在服务端启动时派发 RegisterCommandsEvent，mod 的 game-bus 监听器此时
 * 全部存活。现抽为批次级幂等阶段 {@link #fireRegisterCommandsStage}：所有舱 buildLoader
 * 完成后、任何 unload 前派发（NexusKernel 批次收尾段 / fireLifecycle / 纯 JVM 冒烟三路
 * 同一份代码，只投一份），事件携带宿主真实 Brigadier dispatcher，派发后以根节点快照收集
 * 真实注册的命令并落 {@code [FORGE] stage=REGISTER_COMMANDS mod=.. commands=N [names]}
 * 证据行。{@link #awaitLifecycle} 同步驱动宿主生命周期（不再仅依赖 waiter 轮询线程），
 * 派发确定性地先于批次收尾的卸舱。
 */
public final class ForgeKernel {

    /** SA-4.8：客户端生命周期阶段名（ForgeDiagnostics 常量表在别文件，本地定义避免越权改动）。 */
    public static final String STAGE_CLIENT_SETUP = "CLIENT_SETUP";

    /** SA-6.7：批次级命令注册阶段名（RegisterCommandsEvent 派发，真实 FML 服务端启动序）。 */
    public static final String STAGE_REGISTER_COMMANDS = "REGISTER_COMMANDS";

    private static final ForgeKernel INSTANCE = new ForgeKernel();

    /** mod 归属线程上下文（EventBus.register 记账）。 */
    private static final ThreadLocal<String> CURRENT_MOD = new ThreadLocal<>();

    /** SA-3.5：当前线程正在加载的 mod 舱（函数式订阅 addListener 的归属加载器——lambda 声明类
     *  可能是内核 API 桩（如 DeferredRegister.register 的监听 lambda，声明类在 AppClassLoader），
     *  按声明类判归属会把 mod 的监听记到内核头上，卸舱后成为泄漏面）。 */
    private static final ThreadLocal<ClassLoader> CURRENT_BAY = new ThreadLocal<>();

    private final AtomicInteger expectedMods = new AtomicInteger(-1);
    private final AtomicInteger loadedMods = new AtomicInteger();
    private final CountDownLatch lifecycleFired = new CountDownLatch(1);
    private volatile boolean lifecycleDone;
    private volatile List<String> commandsRegistered = new ArrayList<>();
    private final long batchStart = System.currentTimeMillis();

    /** SA-3.5：批次级阶段幂等标记（LOAD_REGISTRIES / LOAD_COMPLETE 各一次）。 */
    private final java.util.concurrent.atomic.AtomicBoolean registryStageFired =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicBoolean loadCompleteStageFired =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final Object batchStageLock = new Object();
    /** SA-6.7：REGISTER_COMMANDS 批次级阶段幂等标记（批次收尾 / waiter / 冒烟三路竞争只投一份）。 */
    private final java.util.concurrent.atomic.AtomicBoolean registerCommandsStageFired =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** SA-3.5：最近一次加载舱（批次级阶段投递时作 TCCL，与逐 mod 投递的 v6 修复同构）。 */
    private volatile NexusClassLoader lastLoader;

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

    /** SA-3.5：当前线程正在加载的 mod 舱（无 mod 上下文时 null）。 */
    public static ClassLoader currentBayLoader() {
        return CURRENT_BAY.get();
    }

    /**
     * SA-3.5：四面总线（FORGE game/MOD + NEOFORGE game/MOD）反注册同一 target——
     * {@code IEventBus.register(Object)} 的对称面（mod 自行 bus.unregister(obj) 的内核入口；
     * 单面不可达静默跳过）。返回四面合计滴除的处理器数。
     */
    public static int unregisterEverywhere(Object target) {
        if (target == null) {
            return 0;
        }
        int removed = 0;
        removed += unregisterOn(net.minecraftforge.common.MinecraftForge.EVENT_BUS, target);
        removed += unregisterOn(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus(), target);
        removed += unregisterOn(net.neoforged.neoforge.common.NeoForge.EVENT_BUS, target);
        removed += unregisterOn(net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus(), target);
        if (removed > 0) {
            NexusLogger.info(ForgeDiagnostics.PREFIX + " unregisterEverywhere target="
                    + target.getClass().getName() + " -> " + removed + " handler(s) removed across 4 buses");
        }
        return removed;
    }

    private static int unregisterOn(Object bus, Object target) {
        try {
            Object eng = bus.getClass().getMethod("engine").invoke(bus);
            return eng instanceof ForgeEventBus feb ? feb.unregister(target) : 0;
        } catch (Throwable t) {
            return 0;
        }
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
        /** SA-4.8：加载侧别（"server-dedicated" / "client"）。 */
        public final String side;
        /** SA-4.8：MOD 总线 FMLClientSetupEvent 真实执行的处理器数（服务端路径恒 0）。 */
        public final int clientSetupHandlers;
        /** SA-4.8：多 @Mod 类形态——尝试 / 成功构造的类数（服务端路径 1/1 或 1/0）。 */
        public final int classesAttempted;
        public final int classesConstructed;

        ModLoadResult(String modId, String mainClass, Object instance,
                int busSubscribers, int setupHandlers, String diagnostic) {
            this(modId, mainClass, instance, busSubscribers, setupHandlers, diagnostic,
                    "server-dedicated", 0, 1, instance != null ? 1 : 0);
        }

        ModLoadResult(String modId, String mainClass, Object instance,
                int busSubscribers, int setupHandlers, String diagnostic, String side,
                int clientSetupHandlers, int classesAttempted, int classesConstructed) {
            this.modId = modId;
            this.mainClass = mainClass;
            this.instance = instance;
            this.busSubscribers = busSubscribers;
            this.setupHandlers = setupHandlers;
            this.diagnostic = diagnostic;
            this.side = side;
            this.clientSetupHandlers = clientSetupHandlers;
            this.classesAttempted = classesAttempted;
            this.classesConstructed = classesConstructed;
        }

        public boolean constructed() {
            return instance != null;
        }
    }

    /**
     * 真实加载一个 Forge / NeoForge mod（NexusKernel.runProbes 调用，服务端路径：首个 @Mod 类，
     * 行为与 SA-3.5 一致）。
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
        return loadClasses(artifact, loader, entries.subList(0, 1), null);
    }

    /**
     * SA-4.8：客户端环境完整客户端生命周期（ClientHarness / EntrypointInvoker 客户端分支调用）。
     *
     * <p>与 {@link #loadMod} 的差异仅三点：① @Mod 类按 dist 选类（{@link #selectModClassesForSide}，
     * 显式 client 类优先、对侧类剔除）；② 构造前把两代 {@code FMLEnvironment.dist} 置为 CLIENT
     * （{@link #applyDist}）；③ COMMON_SETUP 之后追加 CLIENT_SETUP（MOD 总线投递
     * FMLClientSetupEvent，两代事件类）。批次级阶段（LOAD_REGISTRIES / LOAD_COMPLETE）与
     * TCCL / ThreadLocal / 容器隔离语义与服务端路径同一份代码（{@link #loadClasses}）。</p>
     */
    public ModLoadResult loadModClient(ModArtifact artifact, NexusClassLoader loader) {
        return loadModClient(artifact, loader, selectModClassesForSide(artifact, SideDetector.Env.CLIENT));
    }

    /** SA-4.8：指定已选 @Mod 类集的客户端生命周期入口（EntrypointInvoker 的选择证据行与执行同一份类序）。 */
    public ModLoadResult loadModClient(ModArtifact artifact, NexusClassLoader loader,
            List<String> selectedClasses) {
        List<String> entries = selectedClasses == null || selectedClasses.isEmpty()
                ? selectModClassesForSide(artifact, SideDetector.Env.CLIENT) : selectedClasses;
        if (entries.isEmpty()) {
            beginBatch(0);
            loadedMods.incrementAndGet();
            ModLoadResult r = new ModLoadResult(artifact.modId, "", null, 0, 0,
                    "no @Mod annotated class found for side=client (mods.toml parsed, but no entry class)",
                    "client", 0, 0, 0);
            resultsByMod.put(artifact.modId, r);
            return r;
        }
        if (expectedMods.get() < 0) {
            // ClientHarness 单 mod JVM：客户端入口即批次入口，声明 1 个容器的批次使收尾
            // 触发 LOAD_REGISTRIES / LOAD_COMPLETE（服务端由 NexusKernel.beginBatch 声明）
            beginBatch(1);
        }
        return loadClasses(artifact, loader, entries, applyDist(SideDetector.Env.CLIENT));
    }

    /**
     * SA-4.8：@Mod 类按 dist 选类（真实 FMLJavaModLanguageProvider 语义：注解 dist 元素与当前
     * 环境不符的类不装载）。顺序：显式匹配当前侧的类优先，再是未声明 dist 的类（common 主类），
     * 对侧类剔除。dist 读失败（嵌套 jar / 非 ASM 可读）按未声明处理。非 client / 非
     * server-dedicated 环境不过滤，仅保持原序。
     */
    public static List<String> selectModClassesForSide(ModArtifact artifact, SideDetector.Env env) {
        String want = env == SideDetector.Env.CLIENT ? "CLIENT"
                : env == SideDetector.Env.SERVER_DEDICATED ? "DEDICATED_SERVER" : null;
        String opposite = env == SideDetector.Env.CLIENT ? "DEDICATED_SERVER"
                : env == SideDetector.Env.SERVER_DEDICATED ? "CLIENT" : null;
        List<String> explicit = new ArrayList<>();
        List<String> distless = new ArrayList<>();
        for (String cls : artifact.modAnnotatedClasses) {
            String dist = modDistAttribute(artifact, cls);
            if (opposite != null && opposite.equals(dist)) {
                continue;
            }
            if (want != null && want.equals(dist)) {
                explicit.add(cls);
            } else {
                distless.add(cls);
            }
        }
        List<String> out = new ArrayList<>(explicit);
        out.addAll(distless);
        return out;
    }

    /**
     * SA-4.8：读 @Mod 注解的 dist 元素（"CLIENT" / "DEDICATED_SERVER"；null = 未声明或不可读）。
     * 内核 @Mod 桩注解接口未声明 dist 元素，反射面拿不到，按 jar 字节码 ASM 读取（两代注解
     * 描述符：net/neoforged/fml/common/Mod 与 net/minecraftforge/fml/common/Mod）。绝不抛。
     */
    public static String modDistAttribute(ModArtifact artifact, String className) {
        if (artifact == null || className == null || artifact.file == null) {
            return null;
        }
        java.util.jar.JarFile jar = null;
        try {
            jar = new java.util.jar.JarFile(artifact.file.toFile());
            java.util.jar.JarEntry entry = jar.getJarEntry(className.replace('.', '/') + ".class");
            if (entry == null) {
                return null;
            }
            byte[] bytes;
            try (java.io.InputStream in = jar.getInputStream(entry)) {
                bytes = in.readAllBytes();
            }
            final String[] found = new String[1];
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (!("Lnet/neoforged/fml/common/Mod;".equals(descriptor)
                            || "Lnet/minecraftforge/fml/common/Mod;".equals(descriptor))) {
                        return null;
                    }
                    return new org.objectweb.asm.AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(String name, Object value) {
                            // 非枚举形态兜底（注解接口若为 Class/String 等）
                            if ("dist".equals(name) && value != null) {
                                found[0] = enumName(value);
                            }
                        }

                        @Override
                        public void visitEnum(String name, String descriptor, String value) {
                            // 单值形态（dist=Dist.CLIENT 若注解接口为单值）：ASM 以 visitEnum 投递枚举常量
                            if ("dist".equals(name) && value != null) {
                                found[0] = value;
                            }
                        }

                        @Override
                        public org.objectweb.asm.AnnotationVisitor visitArray(String name) {
                            // 数组形态（真实 @Mod：Dist[] dist()，javap 实证 dist=[Dist.CLIENT]）：
                            // ASM AnnotationReader 对枚举数组元素逐项调 visitEnum，不经 visit(name, value)
                            if (!"dist".equals(name)) {
                                return null;
                            }
                            return new org.objectweb.asm.AnnotationVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitEnum(String elementName, String descriptor, String value) {
                                    if (value != null) {
                                        found[0] = found[0] == null ? value : found[0] + "," + value;
                                    }
                                }

                                @Override
                                public void visit(String elementName, Object value) {
                                    if (value != null) {
                                        String n = enumName(value);
                                        found[0] = found[0] == null ? n : found[0] + "," + n;
                                    }
                                }
                            };
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return found[0];
        } catch (Throwable t) {
            return null;
        } finally {
            if (jar != null) {
                try {
                    jar.close();
                } catch (java.io.IOException ignored) {
                    // 关闭失败不影响结果
                }
            }
        }
    }

    /** ASM 枚举常量表示（String[]{描述符, 常量名}）-> 常量名；其它形态按 toString 兜底。 */
    private static String enumName(Object asmValue) {
        if (asmValue instanceof String[] enumPair && enumPair.length == 2) {
            return enumPair[1];
        }
        return String.valueOf(asmValue).replace("[", "").replace("]", "");
    }

    /**
     * SA-4.8：两代 {@code FMLEnvironment.dist} 置为环境侧别的 Dist（客户端入口必调）。
     * 字段是 static final 且非编译期常量（枚举初始化），mod 字节码以 getstatic 读取——JDK 17+
     * 反射 Field.set 对 static final 抛 IllegalAccessException，走
     * {@code sun.misc.Unsafe.staticFieldOffset/putObject}（内核 ConfigTracker 同一 JDK 面）。
     * 返回证据片段（"FMLEnvironment{FMLEnvironment.dist=CLIENT(unsafe),...}"），绝不抛。
     */
    private static String applyDist(SideDetector.Env env) {
        String want = env == SideDetector.Env.CLIENT ? "CLIENT" : "DEDICATED_SERVER";
        StringBuilder note = new StringBuilder();
        for (String holder : new String[] {"net.neoforged.fml.loading.FMLEnvironment",
                "net.minecraftforge.fml.loading.FMLEnvironment"}) {
            String shortName = holder.substring(0, holder.indexOf(".fml.") + 4) + "/FMLEnvironment";
            try {
                Class<?> envClass = Class.forName(holder);
                Class<?> distClass = Class.forName(holder.startsWith("net.neoforged")
                        ? "net.neoforged.api.distmarker.Dist" : "net.minecraftforge.api.distmarker.Dist");
                Object distValue = distClass.getField(want).get(null);
                java.lang.reflect.Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
                uf.setAccessible(true);
                sun.misc.Unsafe unsafe = (sun.misc.Unsafe) uf.get(null);
                java.lang.reflect.Field f = envClass.getField("dist");
                unsafe.putObject(unsafe.staticFieldBase(f), unsafe.staticFieldOffset(f), distValue);
                note.append(note.length() == 0 ? "" : ",").append(shortName).append(".dist=")
                        .append(f.get(null)).append("(unsafe)");
            } catch (Throwable t) {
                note.append(note.length() == 0 ? "" : ",").append(shortName)
                        .append(".dist=set-failed:").append(t.getClass().getSimpleName());
            }
        }
        String evidence = "FMLEnvironment{" + note + "}";
        NexusLogger.info(ForgeDiagnostics.PREFIX + " side=" + env.label + " FMLEnvironment dist applied: "
                + evidence);
        return evidence;
    }

    /**
     * 服务端 / 客户端共用的逐类加载主体（distNote = null 为服务端路径；非 null 为客户端路径：
     * 追加 CLIENT_SETUP 阶段并以 side=client 记账）。多 @Mod 类形态逐类容器级隔离——单类失败
     * 不阻断同 mod 其余 @Mod 类（与 ModLoader 容器隔离同构）；单类批次下与旧语义一致：
     * 构造失败即 instance 保持 null（constructed()=false）。首个成功构造的实例为代表实例
     * （客户端类序已保证显式 client 类优先）。
     */
    private ModLoadResult loadClasses(ModArtifact artifact, NexusClassLoader loader,
            List<String> classes, String distNote) {
        boolean client = distNote != null;
        String modId = artifact.modId;
        Object instance = null;
        String mainClass = classes.isEmpty() ? "" : classes.get(0);
        StringBuilder diag = new StringBuilder();
        int busSubs = 0;
        int setupRan = 0;
        int clientSetupRan = 0;
        int constructed = 0;
        // SA-3.5：阶段游标（与 FML ModLoadingStage 同名），失败时按阶段分类记录
        String stage = ForgeDiagnostics.STAGE_CLASS_LOAD;
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        try {
            CURRENT_MOD.set(modId);
            CURRENT_BAY.set(loader);
            lastLoader = loader;
            // v6 修复：TCCL = mod 舱（balm/waystones 的 ServiceLoader 在 kernel TCCL 下
            // 永远空 -> NoSuchElementException，v5 16 轮 + v6 冒烟真实根因）。
            Thread.currentThread().setContextClassLoader(loader);
            if (client) {
                diag.append("side=client;").append(distNote);
            }
            for (String entry : classes) {
                try {
                    stage = ForgeDiagnostics.STAGE_CLASS_LOAD;
                    Class<?> clazz = Class.forName(entry, true, loader);
                    stage = ForgeDiagnostics.STAGE_CONSTRUCT;
                    Object one = constructMod(clazz, diag, modId);
                    constructed++;
                    if (instance == null) {
                        instance = one;
                        mainClass = entry;
                    }
                } catch (Throwable t) {
                    // SA-3.5：ModContainer 构造链异常分类（[FORGE] 前缀，阶段 + 类别 + 根因 + mod 帧）
                    String category = ForgeDiagnostics.STAGE_CONSTRUCT.equals(stage)
                            ? ForgeDiagnostics.classifyConstruct(t) : ForgeDiagnostics.classify(t);
                    String line = ForgeDiagnostics.lineWith(stage, modId, entry, t, category);
                    Throwable root = ForgeDiagnostics.rootCause(t);
                    // SA-4.8：逐 @Mod 类容器级隔离（单类批次 = 旧语义：instance 保持 null）
                    NexusLogger.error(line + " (mod class isolated, batch continues)", root);
                    diag.append("; load failed at ").append(stage).append(" [").append(category).append("]: ")
                            .append(nexus.load.EntrypointInvoker.diagnosticOf(t)).append(" | ").append(line);
                }
            }
            // @Mod.EventBusSubscriber 静态订阅自动注册（真实 Forge 语义）
            stage = ForgeDiagnostics.STAGE_STATIC_SUBSCRIBE;
            for (String sub : artifact.eventBusSubscriberClasses) {
                try {
                    Class<?> subClass = Class.forName(sub, true, loader);
                    busSubs += registerStaticSubscriber(subClass, artifact.ecosystem);
                } catch (Throwable t) {
                    // SA-3.5：单个订阅类失败不阻断（分类行 + 诊断拼接），继续其余订阅类
                    String line = ForgeDiagnostics.line(ForgeDiagnostics.STAGE_STATIC_SUBSCRIBE, modId, sub, t);
                    NexusLogger.warn(line + " (subscriber skipped, loading continues)");
                    diag.append("; ").append(line);
                }
            }
            // MOD 总线投递 FMLCommonSetupEvent（两代事件类都投递，mod 按需消费；
            // SA-3.5：仅本生态总线投递零 handler 才告警——另一代总线无该 mod 处理器是常态）
            stage = ForgeDiagnostics.STAGE_COMMON_SETUP;
            boolean forgeMod = artifact.ecosystem != Ecosystem.NEOFORGE;
            setupRan += postSetup(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext
                    .get().getModEventBus(), new net.minecraftforge.fml.event.lifecycle
                    .FMLCommonSetupEvent(modId), modId, forgeMod);
            setupRan += postSetup(net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext
                    .get().getModEventBus(), new net.neoforged.fml.event.lifecycle
                    .FMLCommonSetupEvent(modId), modId, !forgeMod);
            String stages = "CLASS_LOAD,CONSTRUCT," + ForgeDiagnostics.STAGE_STATIC_SUBSCRIBE + ","
                    + ForgeDiagnostics.STAGE_COMMON_SETUP;
            if (client) {
                // SA-4.8：CLIENT_SETUP——真实 FML SIDED_SETUP 阶段在 COMMON_SETUP 之后；MOD 总线
                // 投递 FMLClientSetupEvent（两代事件类，本生态总线零 handler 才告警）
                stage = STAGE_CLIENT_SETUP;
                long clientHandlersBefore = clientBusExecuted();
                clientSetupRan += postSetup(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext
                        .get().getModEventBus(), new net.minecraftforge.fml.event.lifecycle
                        .FMLClientSetupEvent(modId), modId, forgeMod);
                clientSetupRan += postSetup(net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext
                        .get().getModEventBus(), new net.neoforged.fml.event.lifecycle
                        .FMLClientSetupEvent(modId), modId, !forgeMod);
                long clientHandlers = clientBusExecuted() - clientHandlersBefore;
                NexusLogger.info(ForgeDiagnostics.PREFIX + " mod=" + modId + " side=" + SideDetector.env().label
                        + " stage=" + STAGE_CLIENT_SETUP + " handlersExecuted=" + clientHandlers
                        + " verdict=" + (clientHandlers > 0 ? "OK" : "NO_HANDLERS"));
                stages += "," + STAGE_CLIENT_SETUP;
            }
            diag.append("@Mod constructed: ").append(mainClass);
            if (instance != null) {
                diag.append(" (instance real)");
            }
            diag.append("; EventBusSubscriber classes=").append(artifact.eventBusSubscriberClasses.size());
            diag.append("; setup handlers invoked=").append(setupRan);
            if (client) {
                diag.append("; client setup handlers invoked=").append(clientSetupRan);
                diag.append("; classes constructed=").append(constructed).append("/").append(classes.size());
            }
            // SA-3.5：成功路径证据行（各阶段 OK，可 grep）；SA-4.8：客户端附 side 与 clientSetup 计数
            NexusLogger.info(ForgeDiagnostics.PREFIX + " mod=" + modId
                    + (client ? " side=" + SideDetector.env().label : "")
                    + " stages=" + stages
                    + " verdict=" + (instance != null ? "OK" : "CONSTRUCT_FAILED")
                    + " class=" + mainClass + " staticSubscribers=" + busSubs
                    + " setupHandlers=" + setupRan
                    + (client ? " clientSetupHandlers=" + clientSetupRan
                            + " classesConstructed=" + constructed + "/" + classes.size() : ""));
        } catch (Throwable t) {
            // SA-3.5：构造链之外（订阅/总线投递）的意外异常同样分类记录，舱隔离
            String category = ForgeDiagnostics.classify(t);
            String entry = ForgeDiagnostics.STAGE_COMMON_SETUP.equals(stage)
                    || STAGE_CLIENT_SETUP.equals(stage) ? null : mainClass;
            String line = ForgeDiagnostics.lineWith(stage, modId, entry, t, category);
            Throwable root = ForgeDiagnostics.rootCause(t);
            NexusLogger.error(line + " (mod isolated, batch continues)", root);
            diag.insert(0, "load failed at " + stage + " [" + category + "]: "
                    + nexus.load.EntrypointInvoker.diagnosticOf(t) + " | " + line + " | ");
            instance = null;
        } finally {
            Thread.currentThread().setContextClassLoader(prevTccl);
            CURRENT_MOD.remove();
            CURRENT_BAY.remove();
            loadedMods.incrementAndGet();
            // SA-3.5：声明批次收尾 -> 批次级阶段（LOAD_REGISTRIES / LOAD_COMPLETE），
            // 与真实 FML "全部容器构造完成后再进入注册表阶段"同构；未声明批次由
            // fireLifecycle / awaitLifecycle 兜底触发（幂等）
            if (expectedMods.get() >= 0 && loadedMods.get() >= expectedMods.get()) {
                runBatchStages();
            }
        }
        ModLoadResult r = client
                ? new ModLoadResult(modId, mainClass, instance, busSubs, setupRan, diag.toString(),
                        "client", clientSetupRan, classes.size(), constructed)
                : new ModLoadResult(modId, mainClass, instance, busSubs, setupRan, diag.toString());
        resultsByMod.put(modId, r);
        return r;
    }

    /** SA-4.8：两代 MOD 总线累计执行计数（CLIENT_SETUP 阶段前后差值 = 该阶段真实执行数）。 */
    private static long clientBusExecuted() {
        ForgeKernel k = get();
        long total = 0;
        try {
            total += k.modEngineForge().executedTotal();
        } catch (Throwable ignored) {
            // 总线不可用：按 0 计
        }
        try {
            total += k.modEngineNeo().executedTotal();
        } catch (Throwable ignored) {
            // 总线不可用：按 0 计
        }
        return total;
    }

    /**
     * 构造器选择（真实 Forge/NeoForge 语义；热修复 #4：spark-neoforge 的
     * NeoForgeSparkMod(IEventBus, ModContainer)）：无参优先（FMLModContainer.constructMod
     * 真实主路径）；否则逐构造器按参数类型注入内核提供的 API 实参（IEventBus /
     * FMLJavaModLoadingContext / ModContainer），不可注入的构造器跳过。
     *
     * SA-3.5 加固：每个构造尝试的失败单独以 {@code [FORGE] ... stage=CONSTRUCT verdict=..}
     * 分类（InvocationTargetException / ExceptionInInitializerError 解包至 mod 真实异常；
     * 静态初始化失败、链接断链、访问拒绝、抽象类实例化各自归类），无参构造器真实抛出
     * 不再被"尝试下一个构造器"掩盖；注入式构造器全部失败时以首个真实异常为根因抛出，
     * 而非泛化的 "no usable constructor"。
     */
    private Object constructMod(Class<?> clazz, StringBuilder diag, String modId) throws Exception {
        // 阶段 1：真实 FML 主路径——无参构造器
        try {
            Constructor<?> noArg = clazz.getDeclaredConstructor();
            noArg.setAccessible(true);
            Object inst = noArg.newInstance();
            diag.append("; ctor=no-arg");
            return inst;
        } catch (NoSuchMethodException noNoArg) {
            diag.append("; ctor=no-arg absent -> context-injected forms");
        } catch (IllegalAccessException | InstantiationException unrecoverable) {
            // 访问拒绝 / 抽象类等：真实原因不可由注入式构造器修复，立即分类记录并抛出
            diag.append("; ").append(ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_CONSTRUCT,
                    modId, clazz.getName(), unrecoverable, ForgeDiagnostics.classify(unrecoverable)));
            throw unrecoverable;
        } catch (Throwable t) {
            Throwable real = ForgeDiagnostics.unwrapInvocation(t);
            String category = ForgeDiagnostics.classifyConstruct(real);
            diag.append("; ").append(ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_CONSTRUCT,
                    modId, clazz.getName(), real, category)).append(" (ctor=no-arg)");
            throw real instanceof Exception ex ? ex : new IllegalStateException(
                    "no-arg constructor failed: " + ForgeDiagnostics.shortCause(real), real);
        }
        // 阶段 2：注入式构造器逐尝试（每个尝试独立分类记录；首个真实异常保留为根因）
        Throwable firstThrown = null;
        int attempt = 0;
        int injectable = 0;
        for (Constructor<?> c : clazz.getDeclaredConstructors()) {
            attempt++;
            Class<?>[] params = c.getParameterTypes();
            StringBuilder signature = new StringBuilder("(");
            for (int i = 0; i < params.length; i++) {
                signature.append(i > 0 ? "," : "").append(params[i].getSimpleName());
            }
            signature.append(")");
            try {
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
                if (!usable) {
                    diag.append("; ctor#").append(attempt).append(signature).append(" skipped (uninjectable)");
                    continue;
                }
                injectable++;
                c.setAccessible(true);
                Object inst = c.newInstance(args);
                diag.append("; ctor#").append(attempt).append(signature).append(" constructed");
                return inst;
            } catch (Throwable t) {
                Throwable real = ForgeDiagnostics.unwrapInvocation(t);
                String category = ForgeDiagnostics.classifyConstruct(real);
                String line = ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_CONSTRUCT, modId,
                        clazz.getName(), real, category);
                NexusLogger.error(line + " (ctor#" + attempt + signature
                        + " failed, trying next injectable constructor)", ForgeDiagnostics.rootCause(real));
                diag.append("; ").append(line).append(" (ctor#").append(attempt).append(signature).append(")");
                if (firstThrown == null) {
                    firstThrown = real;
                }
            }
        }
        if (firstThrown != null) {
            // 全部注入式构造器均真实抛出：以首个真实异常为根因（保留类别可判定性）
            throw firstThrown instanceof Exception ex ? ex : new IllegalStateException(
                    "all " + injectable + " injectable constructor(s) threw; first failure: "
                    + ForgeDiagnostics.shortCause(firstThrown), firstThrown);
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

    /**
     * SA-7.3：ForgeEventBus 单方法静态订阅入口（{@code private void addMethod(Method, Object, String)}）。
     *
     * <p>本代理仅拥有 ForgeKernel（无 ForgeEventBus 改动权），而 {@link ForgeEventBus#registerStatic}
     * 只能整类注册到一条总线。逐处理器路由须经单方法通道才能产出与 registerStatic **同构**的
     * Handler 记录（target=null / method 非 null / 归属 modId / 归属加载器 = 声明类加载器）：
     * unregister(Class) 对称面、重复注册去重（isRegistered）、handler 异常行的
     * {@code handler=Class#method} 身份、卸舱泄漏守卫全部与整类通道一致。函数式 addListener(Consumer)
     * 通道仅作解析失败时的回退（其 Handler 无 method 身份，且 CCE/IAE 会被当作类型不匹配静默跳过，
     * 不适合承载 mod 处理器）。REQUESTS：ForgeEventBus 公开 registerStaticMethod(Method, String) 后移除本反射。</p>
     */
    private static final Method EVENT_BUS_ADD_METHOD = resolveEventBusAddMethod();

    private static Method resolveEventBusAddMethod() {
        try {
            Method m = ForgeEventBus.class.getDeclaredMethod("addMethod", Method.class, Object.class, String.class);
            m.setAccessible(true);
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 静态订阅类注册到对应总线——SA-7.3：逐处理器按事件参数类型路由（SA-6.11 REQUEST #2 根修）。
     *
     * <p>旧实现按注解 bus 给整类选一条总线：{@code @EventBusSubscriber} 省略 bus 时
     * {@link #usesModBus} 为 false，整类走 GAME 总线。Mekanism / Create 1.21.1 省略 bus 的处理器
     * 全是 Mod 总线事件（{@code IModBusEvent} 子类），路由到 GAME 后 CLIENT_SETUP 向 MOD 总线投递
     * {@code FMLClientSetupEvent} 恒 0 handler（clientSetupHandlers 恒 0）。实证：Mekanism 1.21.1
     * 全部 9 个 @EventBusSubscriber 类均只写 modid / value=Dist.CLIENT，无一显式 bus，且
     * MOD 事件类（ClientRegistration）与 GAME 事件类（PlayerExposure 等）并存——真实 NeoForge
     * 1.21.1 对该形态只能按事件类型路由。</p>
     *
     * <p>现路由规则：
     * ① 注解显式 {@code bus=MOD}（两代注解：{@code Mod$EventBusSubscriber.value()} 含 MOD /
     *    顶级 {@code EventBusSubscriber.bus()==MOD}）→ 整类 MOD 总线（显式声明优先，真实 Forge 语义）；
     * ② 否则（省略 / GAME / FORGE——注解缺省值与显式 GAME 在 class 文件中不可区分，语义同为"非 MOD"）
     *    逐 {@code @SubscribeEvent} 静态单参方法判定：事件参数类型实现两代 {@code IModBusEvent}
     *    （{@code net.minecraftforge.fml.event.IModBusEvent} / {@code net.neoforged.fml.event.IModBusEvent}，
     *    Forge 侧 lifecycle.IModBusEvent 继承前者）→ MOD 总线，否则 GAME 总线。同一类可拆分到两条总线
     *    （Create 1.21.1 ClientEvents 混订 Mod 总线 RegisterGuiLayersEvent / FMLLoadCompleteEvent 与
     *    GAME 总线 ClientTickEvent / ViewportEvent 的形态）。</p>
     *
     * <p>证据行（逐处理器）：
     * {@code [FORGE] static-subscriber route mod=<id> handler=<method> event=<type> bus=MOD|GAME}；
     * 类级汇总行 {@code ForgeKernel: @EventBusSubscriber <class> -> MOD bus (+N handlers) [+ GAME bus (+M handlers)] eco=.. route=..}。</p>
     *
     * @return 两条总线合计新增的处理器数
     */
    private int registerStaticSubscriber(Class<?> subClass, Ecosystem eco) {
        String modId = currentModId();
        try {
            boolean declaredModBus = usesModBus(subClass);
            List<Method> modHandlers = new ArrayList<>();
            List<Method> gameHandlers = new ArrayList<>();
            for (Method m : subClass.getDeclaredMethods()) {
                if (!isStaticSubscriberHandler(m)) {
                    continue;
                }
                boolean mod = declaredModBus || isModBusEvent(m.getParameterTypes()[0]);
                (mod ? modHandlers : gameHandlers).add(m);
                NexusLogger.info(ForgeDiagnostics.PREFIX + " static-subscriber route mod=" + modId
                        + " handler=" + m.getName() + " event=" + m.getParameterTypes()[0].getName()
                        + " bus=" + (mod ? "MOD" : "GAME"));
            }
            int added = 0;
            StringBuilder route = new StringBuilder();
            if (!modHandlers.isEmpty()) {
                int n = registerStaticMethods(subscriberBus(eco, true), subClass, modHandlers, modId);
                added += n;
                route.append("MOD bus (+").append(n).append(" handlers)");
            }
            if (!gameHandlers.isEmpty()) {
                int n = registerStaticMethods(subscriberBus(eco, false), subClass, gameHandlers, modId);
                added += n;
                if (route.length() > 0) {
                    route.append(" + ");
                }
                route.append("GAME bus (+").append(n).append(" handlers)");
            }
            if (route.length() == 0) {
                route.append("no static @SubscribeEvent handler");
            }
            NexusLogger.info("ForgeKernel: @EventBusSubscriber " + subClass.getName()
                    + " -> " + route + " eco=" + eco
                    + " route=" + (declaredModBus ? "declared(MOD)" : "per-handler"));
            return added;
        } catch (Throwable t) {
            // SA-3.5：静态订阅注册失败分类行（不阻断，继续其余订阅类/阶段）
            NexusLogger.warn(ForgeDiagnostics.line(ForgeDiagnostics.STAGE_STATIC_SUBSCRIBE, modId,
                    subClass.getName(), t) + " (static subscriber registration failed)");
            return 0;
        }
    }

    /** SA-7.3：生态 × 总线种类的总线对象（API 包装类，{@code engine()} 解包为 ForgeEventBus）。 */
    private static Object subscriberBus(Ecosystem eco, boolean mod) {
        if (eco == Ecosystem.NEOFORGE) {
            return mod ? net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()
                    : net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        }
        return mod ? net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus()
                : net.minecraftforge.common.MinecraftForge.EVENT_BUS;
    }

    /** SA-7.3：事件类型是否 Mod 总线事件（两代 IModBusEvent 标记；API 面由内核 parent-first 提供，Class 身份同一）。 */
    static boolean isModBusEvent(Class<?> event) {
        return event != null
                && (net.minecraftforge.fml.event.IModBusEvent.class.isAssignableFrom(event)
                || net.neoforged.fml.event.IModBusEvent.class.isAssignableFrom(event));
    }

    /** SA-7.3：{@code @SubscribeEvent} 静态单参处理器（两代注解；真实 EventBus.register(Class) 仅收静态方法）。 */
    static boolean isStaticSubscriberHandler(Method m) {
        if (!java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 1) {
            return false;
        }
        for (java.lang.annotation.Annotation a : m.getAnnotations()) {
            String n = a.annotationType().getName();
            if ("net.minecraftforge.eventbus.api.SubscribeEvent".equals(n)
                    || "net.neoforged.bus.api.SubscribeEvent".equals(n)) {
                return true;
            }
        }
        return false;
    }

    /**
     * SA-7.3：一组同路由的静态处理器注册到指定总线（单方法通道，与 ForgeEventBus.registerStatic
     * 同构的 Handler 记录；同一订阅类在本总线已有处理器 -> 整组按真实 Forge listeners.containsKey 语义忽略）。
     * 非内核引擎（理论形态）退回整类 register(Class)；addMethod 不可用时逐方法回退 addListener(Consumer)。
     */
    private int registerStaticMethods(Object bus, Class<?> subClass, List<Method> methods, String modId) {
        Object eng;
        try {
            eng = bus.getClass().getMethod("engine").invoke(bus);
        } catch (Throwable t) {
            throw new IllegalStateException("bus engine not reachable on " + bus.getClass().getName(), t);
        }
        if (!(eng instanceof ForgeEventBus feb)) {
            try {
                int before = totalHandlers();
                bus.getClass().getMethod("register", Object.class).invoke(bus, subClass);
                int n = totalHandlers() - before;
                NexusLogger.info("ForgeKernel: @EventBusSubscriber " + subClass.getName()
                        + " registered whole-class on non-kernel bus " + bus.getClass().getName()
                        + " (+" + n + " handlers)");
                return n;
            } catch (Throwable t) {
                throw new IllegalStateException("whole-class register failed on " + bus.getClass().getName(), t);
            }
        }
        synchronized (feb) {
            if (feb.isRegistered(subClass)) {
                NexusLogger.info("ForgeKernel: @EventBusSubscriber " + subClass.getName()
                        + " already registered on ForgeEventBus[" + feb.name() + "] (mod '" + modId
                        + "'), duplicate ignored (real Forge semantics)");
                return 0;
            }
            int added = 0;
            for (Method m : methods) {
                if (EVENT_BUS_ADD_METHOD != null) {
                    try {
                        EVENT_BUS_ADD_METHOD.invoke(feb, m, null, modId);
                        added++;
                        continue;
                    } catch (Throwable t) {
                        NexusLogger.warn("ForgeKernel: ForgeEventBus.addMethod invoke failed for "
                                + subClass.getName() + "#" + m.getName() + " (" + t
                                + ") - falling back to addListener(Consumer)");
                    }
                }
                feb.addListener(m.getParameterTypes()[0], staticInvoker(m), modId);
                added++;
            }
            return added;
        }
    }

    /**
     * SA-7.3：静态处理器的 Consumer 包装（仅 addMethod 不可用时的回退通道）。处理器真实异常包成
     * IllegalStateException 上抛——不能让 mod 处理器抛出的 CCE/IAE 被 ForgeEventBus 函数式通道当作
     * "监听类型不匹配" 静默跳过（post 的 attempted-- 分支）。
     */
    private static java.util.function.Consumer<Object> staticInvoker(Method m) {
        m.setAccessible(true);
        return event -> {
            try {
                m.invoke(null, event);
            } catch (IllegalAccessException ill) {
                throw new IllegalStateException("static subscriber " + m + " inaccessible", ill);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw new IllegalStateException("static subscriber " + m + " threw",
                        ite.getTargetException());
            }
        };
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
        return postSetup(bus, event, modId, true);
    }

    /** SA-3.5：warnZero=false 时静默零 handler（注册表逐表投递等预期无监听的场景）。 */
    private int postSetup(Object bus, Object event, String modId, boolean warnZero) {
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
            if (executed <= 0 && warnZero) {
                NexusLogger.warn("ForgeKernel: " + event.getClass().getSimpleName()
                        + " posted for " + modId + " but 0 handlers executed");
            }
            return executed > 0 ? 1 : 0;
        } catch (Throwable t) {
            // SA-3.5：总线投递失败分类行（阶段=COMMON_SETUP；总线自身故障，非 mod 异常）
            NexusLogger.error(ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_COMMON_SETUP, modId, null, t,
                    ForgeDiagnostics.classify(t)) + " (MOD bus post failed, mod isolated)", t);
            return 0;
        }
    }

    // ================= SA-3.5 批次级阶段（真实 FML ModLoader.finishModLoading 同序） =================

    /**
     * SA-3.5：批次级阶段（幂等，线程安全）：LOAD_REGISTRIES -> LOAD_COMPLETE。
     * 真实 FML 在全部 ModContainer 构造完成后才进入注册表阶段（DeferredRegister 在
     * 构造器里 register(bus) 挂监听，注册表事件分发时才真实执行 Supplier）；旧内核从未
     * 分发 RegistryEvent.Register / RegisterEvent，RegistryObject 永远为空。触发点：声明
     * 批次的最后一个 loadMod 收尾 / fireLifecycle 前 / awaitLifecycle 入口（三处幂等）。
     */
    public void runBatchStages() {
        synchronized (batchStageLock) {
            fireRegistryStage();
            fireLoadCompleteStage();
        }
    }

    /**
     * LOAD_REGISTRIES：ForgeRegistries 全表各投一份 RegistryEvent.Register 到 Forge MOD 总线
     * （DeferredRegister.register(bus) 的监听按 getRegistry()==registry 身份匹配），随后
     * RegisterEvent.fireAll()（1.19.3+ 零注册表形态 DeferredRegister 绑定）。每个 handler /
     * Supplier 懒加载的真实异常由 ForgeEventBus 逐条 [FORGE] 记录，总线继续；
     * fireAll 自身异常同样记录后不阻断。返回本阶段真实执行的 handler 数。
     */
    public int fireRegistryStage() {
        if (!registryStageFired.compareAndSet(false, true)) {
            return 0;
        }
        String batchId = "batch(" + Math.max(expectedMods.get(), 0) + ")";
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        NexusClassLoader bay = lastLoader;
        int registries = 0;
        try {
            if (bay != null) {
                Thread.currentThread().setContextClassLoader(bay);
            }
            CURRENT_MOD.set(batchId);
            Object modBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
            long before = executedByBus(modBus);
            for (net.minecraftforge.registries.IForgeRegistry<?> registry
                    : net.minecraftforge.registries.ForgeRegistries.allRegistries()) {
                registries++;
                @SuppressWarnings({"rawtypes", "unchecked"})
                Object event = new net.minecraftforge.registries.RegistryEvent.Register(registry);
                try {
                    postSetup(modBus, event, batchId + "/" + registry.getRegistryName(), false);
                } catch (Throwable t) {
                    NexusLogger.error(ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_LOAD_REGISTRIES, batchId,
                            registry.getRegistryName(), t, ForgeDiagnostics.classify(t))
                            + " (registry dispatch failed, continuing)", t);
                }
            }
            try {
                net.minecraftforge.registries.RegisterEvent.fireAll();
            } catch (Throwable t) {
                NexusLogger.error(ForgeDiagnostics.lineWith(ForgeDiagnostics.STAGE_LOAD_REGISTRIES, batchId,
                        "net.minecraftforge.registries.RegisterEvent", t, ForgeDiagnostics.classify(t))
                        + " (RegisterEvent.fireAll failed, stage continues)", t);
            }
            long handlers = executedByBus(modBus) - before;
            NexusLogger.info(ForgeDiagnostics.PREFIX + " stage=" + ForgeDiagnostics.STAGE_LOAD_REGISTRIES
                    + " mod=" + batchId + " registries=" + registries
                    + " handlersExecuted=" + handlers + " verdict=" + (handlers > 0 ? "OK" : "NO_HANDLERS"));
            return (int) handlers;
        } finally {
            CURRENT_MOD.remove();
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    /** LOAD_COMPLETE：Forge MOD 总线投递 FMLLoadCompleteEvent（NeoForge 侧同名类非 Event，不可投递——见 REQUESTS）。 */
    public int fireLoadCompleteStage() {
        if (!loadCompleteStageFired.compareAndSet(false, true)) {
            return 0;
        }
        String batchId = "batch(" + Math.max(expectedMods.get(), 0) + ")";
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        NexusClassLoader bay = lastLoader;
        try {
            if (bay != null) {
                Thread.currentThread().setContextClassLoader(bay);
            }
            CURRENT_MOD.set(batchId);
            Object modBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
            long before = executedByBus(modBus);
            postSetup(modBus, new net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent(batchId), batchId, false);
            long executed = executedByBus(modBus) - before;
            NexusLogger.info(ForgeDiagnostics.PREFIX + " stage=" + ForgeDiagnostics.STAGE_LOAD_COMPLETE
                    + " mod=" + batchId + " handlersExecuted=" + executed + " verdict="
                    + (executed > 0 ? "OK" : "NO_HANDLERS"));
            return (int) executed;
        } finally {
            CURRENT_MOD.remove();
            Thread.currentThread().setContextClassLoader(prevTccl);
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

    // ================= SA-6.7 批次级命令注册阶段（RegisterCommandsEvent 派发时机根修） =================

    /**
     * SA-6.7：REGISTER_COMMANDS——批次级 {@code RegisterCommandsEvent} 派发（真实 FML 服务端启动时序）。
     *
     * <p>时机契约：所有舱 buildLoader 完成后、任何 unload 前（旧实现唯一派发点在宿主生命周期
     * 等待器，晚于 runProbes 逐舱卸舱——共享总线订阅已被 unregisterAll 清空，spark/Jade/
     * Mekanism 的命令注册回调永无触发机会，SA-5.12 根因）。三处触发点同一份代码：
     * NexusKernel 批次收尾段（awaitLifecycle 主动驱动）、fireLifecycle（宿主序内）、
     * 纯 JVM 冒烟（显式 dispatcher）；{@link java.util.concurrent.atomic.AtomicBoolean}
     * 幂等——事件只投一份，命令不重复注册。</p>
     *
     * <p>事件携带宿主真实 Brigadier {@code CommandDispatcher}（brigadier 单副本加载，宿主/
     * 内核/mod 三面同一 Class 身份），mod 在处理器内 {@code getDispatcher().register(...)}
     * 注册的命令进入宿主真实分发链。派发前后对 dispatcher 根节点快照，新增 literal 即 mod
     * 真实注册的命令；证据行：
     * {@code [FORGE] stage=REGISTER_COMMANDS mod=batch(N) commands=N [names] handlersExecuted=H verdict=OK}
     * + 逐 mod 归属行（game-bus 执行增量 > 0 的 mod）。</p>
     *
     * @return 新注册命令数（已派发过或 dispatcher 缺席返回 0）
     */
    public int fireRegisterCommandsStage(Object dispatcher) {
        if (dispatcher == null || !registerCommandsStageFired.compareAndSet(false, true)) {
            return 0;
        }
        String batchId = "batch(" + Math.max(expectedMods.get(), 0) + ")";
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        NexusClassLoader bay = lastLoader;
        java.util.Map<String, Long> handlersBefore = new java.util.LinkedHashMap<>();
        for (String modId : resultsByMod.keySet()) {
            handlersBefore.put(modId, gameHandlersBy(modId));
        }
        long gameBefore = gameEngine(net.minecraftforge.common.MinecraftForge.EVENT_BUS).executedTotal()
                + gameEngineNeo().executedTotal();
        try {
            if (bay != null) {
                // 与其他批次级阶段同构：TCCL = 最近加载舱（handler 惰性类装载经舱解析）
                Thread.currentThread().setContextClassLoader(bay);
            }
            CURRENT_MOD.set(batchId);
            Set<String> labelsBefore = dispatcherLabels(dispatcher);
            // 两代事件面各投一份（mod 按自己编译目标的 API 消费）
            postForgeGame(new net.minecraftforge.event.RegisterCommandsEvent(dispatcher));
            postNeoGame(new net.neoforged.neoforge.event.RegisterCommandsEvent(dispatcher));
            Set<String> added = new LinkedHashSet<>(dispatcherLabels(dispatcher));
            added.removeAll(labelsBefore);
            commandsRegistered = new ArrayList<>(added);
            long handlers = gameEngine(net.minecraftforge.common.MinecraftForge.EVENT_BUS).executedTotal()
                    + gameEngineNeo().executedTotal() - gameBefore;
            NexusLogger.result("ForgeKernel: RegisterCommandsEvent fired — mods registered "
                    + commandsRegistered.size() + " real command(s) into host dispatcher: "
                    + commandsRegistered);
            NexusLogger.info(ForgeDiagnostics.PREFIX + " stage=" + STAGE_REGISTER_COMMANDS
                    + " mod=" + batchId + " commands=" + commandsRegistered.size()
                    + " " + commandsRegistered + " handlersExecuted=" + handlers
                    + " verdict=" + (handlers > 0 ? "OK" : "NO_HANDLERS"));
            for (java.util.Map.Entry<String, Long> e : handlersBefore.entrySet()) {
                long delta = gameHandlersBy(e.getKey()) - e.getValue();
                if (delta > 0) {
                    NexusLogger.info(ForgeDiagnostics.PREFIX + " stage=" + STAGE_REGISTER_COMMANDS
                            + " mod=" + e.getKey() + " handlers=" + delta + " verdict=OK");
                }
            }
            return commandsRegistered.size();
        } finally {
            CURRENT_MOD.remove();
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    /** SA-6.7：指定 mod 在两面 game bus（FORGE + NEOFORGE）的累计真实执行次数（命令注册阶段归属证据）。 */
    private long gameHandlersBy(String modId) {
        return gameEngine(net.minecraftforge.common.MinecraftForge.EVENT_BUS).executedBy(modId)
                + gameEngineNeo().executedBy(modId);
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
            // SA-3.5：未声明批次兑底——注册表/加载完成阶段必须先于服务端生命周期（真实 FML 同序）
            try {
                runBatchStages();
            } catch (Throwable t) {
                NexusLogger.error(ForgeDiagnostics.PREFIX + " batch stages before lifecycle failed", t);
            }
            // 两代事件面各投一份（mod 按自己编译目标的 API 消费）
            postForgeGame(new net.minecraftforge.event.server.ServerAboutToStartEvent(server));
            postNeoGame(new net.neoforged.neoforge.event.server.ServerAboutToStartEvent(server));
            postForgeGame(new net.minecraftforge.event.server.ServerStartingEvent(server));
            postNeoGame(new net.neoforged.neoforge.event.server.ServerStartingEvent(server));
            // SA-6.7：REGISTER_COMMANDS 抽为批次级幂等阶段（批次收尾路径可能已先行派发——
            // 事件只投一份，命令不重复注册；见 fireRegisterCommandsStage）
            fireRegisterCommandsStage(dispatcher);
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
            NexusLogger.error(ForgeDiagnostics.lineWith("SERVER_" + event.getClass().getSimpleName(), null, null, t,
                    ForgeDiagnostics.classify(t)) + " (FORGE game bus post failed)", t);
        }
    }

    private void postNeoGame(net.neoforged.bus.api.Event event) {
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        } catch (Throwable t) {
            NexusLogger.error(ForgeDiagnostics.lineWith("SERVER_" + event.getClass().getSimpleName(), null, null, t,
                    ForgeDiagnostics.classify(t)) + " (NEOFORGE game bus post failed)", t);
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

    /** 等待生命周期投递完成（NexusKernel 在 forge 批次加载完后调用，随后计算最终 verdict）。
     *  SA-6.7：不再仅被动等 waiter——宿主就绪（server + dispatcher）即在本线程同步投递
     *  {@link #fireLifecycle}（幂等，与 waiter 竞争只投一份），使 RegisterCommandsEvent
     *  确定性地先于批次收尾的任何卸舱（mod 监听器存活期）。宿主永不到位时保持旧语义：
     *  等待窗口耗尽返回 false，批次级注册表/加载完成阶段仍已发生（下方 runBatchStages）。 */
    public boolean awaitLifecycle(long timeoutMs) {
        // SA-3.5：宿主永不到位（5 分钟超时）时注册表/加载完成阶段仍应发生（真实 FML 不依赖服务端）
        try {
            runBatchStages();
        } catch (Throwable t) {
            NexusLogger.error(ForgeDiagnostics.PREFIX + " batch stages before await failed", t);
        }
        // SA-6.7：主动驱动宿主生命周期——批次收尾路径不再依赖 waiter 轮询时机
        long deadline = System.currentTimeMillis() + Math.max(timeoutMs, 0L);
        while (!lifecycleDone) {
            TranslationEngine engine = TranslationEngine.get();
            Object server = engine == null ? null : engine.bridge().dedicatedServer();
            Object dispatcher = engine == null ? null : engine.bridge().dispatcher();
            if (server != null && dispatcher != null) {
                fireLifecycle(engine, server, dispatcher);
                break;
            }
            if (System.currentTimeMillis() >= deadline) {
                break;
            }
            try {
                Thread.sleep(500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        try {
            return lifecycleFired.await(Math.max(deadline - System.currentTimeMillis(), 0L),
                    TimeUnit.MILLISECONDS) || lifecycleDone;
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
