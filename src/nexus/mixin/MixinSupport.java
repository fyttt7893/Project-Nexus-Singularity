package nexus.mixin;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.ProtectionDomain;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import nexus.core.NexusLogger;
import nexus.core.Sentinel;
import nexus.load.NexusClassLoader;

/**
 * Mixin 子系统门面。
 *
 * 引导序列与 FabricMixinBootstrap.init 逐字对应
 * （nexus-design-reference.md §1.1）：
 *   System.setProperty("mixin.bootstrapService", ...)   // NexusServiceBootstrap
 *   System.setProperty("mixin.service", ...)            // NexusMixinService
 *   MixinBootstrap.init()
 *   Mixins.addConfiguration("nexus.mixins.json")
 */
public final class MixinSupport {

    private static volatile IMixinTransformer transformer;
    private static volatile boolean active;
    private static volatile boolean booted;

    /**
     * 本加载器声明织入目标的白名单：
     *  - 自有验证类（Sentinel：端到端织入验证）
     *  - v8 F7 宿主 presence 目标（net.minecraft.client.Minecraft /
     *    net.minecraft.server.dedicated.DedicatedServer）：仅当宿主以
     *    mojmap 类名定义这些类时命中（现代未混淆宿主）；混淆宿主上类名
     *    不匹配 -> 不适用（defaultRequire=0 容忍，HostWeaver 兜底）。
     */
    private static final Set<String> TRANSFORM_TARGETS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** V9.3：混淆宿主 TitleScreen 的类名与 init() 名（按宿主版本解析）。 */
    private static volatile String obfTitleScreen;
    private static volatile String obfInit;

    static {
        TRANSFORM_TARGETS.add(nexus.core.Sentinel.class.getName());
        TRANSFORM_TARGETS.add("net.minecraft.client.Minecraft");
        TRANSFORM_TARGETS.add("net.minecraft.server.dedicated.DedicatedServer");
        // V9.2 F3 GUI：mojmap 宿主 TitleScreen init() 注入目标（MixinTitleScreen）
        TRANSFORM_TARGETS.add("net.minecraft.client.gui.screens.TitleScreen");
    }

    private MixinSupport() {
    }

    /** 引导 Mixin（幂等；失败降级为仅隔离模式，绝不抛出）。 */
    public static synchronized void boot() {
        if (booted) {
            return;
        }
        booted = true;
        registerObfuscatedTitleScreen();
        // v9 真实修复（fat-jar selftest 两次运行真实堆栈驱动）：
        // MixinEnvironment 的「当前环境兼容级别」在 mixin.env.compatLevel 未显式
        // 设置时默认 JAVA_13，而内核自有配置 nexus.mixins.json 声明 JAVA_17 ->
        // MixinConfig 直接抛 MixinInitialisationError: Error initialising mixin
        // config nexus.mixins.json（DEBUG 行："Compatibility level JAVA_17 ... is
        // higher than the maximum level supported ... (JAVA_13)"）。
        // 修复：内核启动前显式钉住当前环境级别为 JAVA_17（sponge-mixin 0.8.7
        // 枚举面上限 JAVA_25，JAVA_17 为字节码层面的安全下限）；用户显式配置优先。
        if (System.getProperty("mixin.env.compatLevel") == null) {
            System.setProperty("mixin.env.compatLevel", "JAVA_17");
            NexusLogger.info("mixin.env.compatLevel pinned to JAVA_17 "
                    + "(kernel boot requirement, user override respected)");
        }
        try {
            System.setProperty("mixin.bootstrapService", "nexus.mixin.NexusServiceBootstrap");
            System.setProperty("mixin.service", "nexus.mixin.NexusMixinService");

            // 热修复(真实堆栈驱动)：fabric sponge-mixin fork 的 GlobalProperties 硬连到
            // FabricGlobalPropertyService -> FabricLauncherBase.getProperties()，
            // 非 Fabric launcher 环境下该 map 为 null -> MixinBootstrap.start NPE。
            // 修复：先经反射调用 protected static setProperties 预置空映射
            // （javap -p 实测确认的钩子，见 FabricLauncherBase 字节码）。
            try {
                Class<?> flb = Class.forName("net.fabricmc.loader.impl.launch.FabricLauncherBase");
                java.lang.reflect.Method setProps = flb.getDeclaredMethod("setProperties", java.util.Map.class);
                setProps.setAccessible(true);
                setProps.invoke(null, new java.util.concurrent.ConcurrentHashMap<String, Object>());
                NexusLogger.info("FabricLauncherBase properties pre-initialized for fork GlobalProperties bridge");
            } catch (Throwable t) {
                NexusLogger.warn("FabricLauncherBase.setProperties unavailable: " + t
                        + " (may be a non-fork Mixin build, continuing)");
            }

            MixinBootstrap.init();
            Mixins.addConfiguration("nexus.mixins.json");
            // v8 F7：presence 配置（双端被动确认；defaultRequire=0 ->
            // 混淆宿主上目标类名不匹配时静默容忍，HostWeaver 兜底）
            Mixins.addConfiguration("nexus-presence.mixins.json");
            NexusLogger.info("presence mixins INSTALLED (nexus-presence.mixins.json: "
                    + "client.MixinClientPresence / server.MixinDedicatedServerPresence; "
                    + "absent targets tolerated on obfuscated hosts, "
                    + "HostWeaver fallback active)");

            // 热修复(真实源码驱动)：fabric-loader 的 FabricLauncherBase.finishMixinBootstrapping
            // 在注册配置后反射调用包私有 gotoPhase(INIT) -> gotoPhase(DEFAULT)，
            // PREINIT 注册的配置只有在相位推进后才会被织入管线应用。逐字复刻该真实序列。
            try {
                java.lang.reflect.Method m = org.spongepowered.asm.mixin.MixinEnvironment.class
                        .getDeclaredMethod("gotoPhase", org.spongepowered.asm.mixin.MixinEnvironment.Phase.class);
                m.setAccessible(true);
                m.invoke(null, org.spongepowered.asm.mixin.MixinEnvironment.Phase.INIT);
                m.invoke(null, org.spongepowered.asm.mixin.MixinEnvironment.Phase.DEFAULT);
                NexusLogger.info("Mixin phases advanced INIT -> DEFAULT (FabricLauncherBase.finishMixinBootstrapping pattern)");
            } catch (Throwable t) {
                NexusLogger.warn("gotoPhase advance failed: " + t);
            }

            active = true;
            NexusLogger.info("Mixin subsystem BOOTED via NexusServiceBootstrap/NexusMixinService "
                    + "(standalone service, config nexus.mixins.json)");
        } catch (Throwable t) {
            active = false;
            NexusLogger.error("Mixin subsystem boot FAILED (degraded to isolation-only mode)", t);
            // v9.1：全链堆栈直印（历史该处只留一行 ExceptionInInitializerError: null，
            // 真实根因被吞——回归定位必须看到完整 cause chain）
            Throwable root = t;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            System.err.println("[MIXIN-BOOT-ROOT] " + root);
            root.printStackTrace(System.err);
        }
    }

    /** 由 NexusMixinService.offer(IMixinTransformerFactory) 捕获（与 MixinServiceKnot 相同）。 */
    static void onTransformerReady(IMixinTransformer t) {
        transformer = t;
        NexusLogger.info("Mixin transformer captured: " + t.getClass().getName());
    }

    public static boolean isActive() {
        return active && transformer != null;
    }

    public static boolean isTransformTarget(String binaryClassName) {
        return TRANSFORM_TARGETS.contains(binaryClassName);
    }

    /**
     * V9.3：解析当前宿主版本对应的混淆 TitleScreen 类名/init() 名并加入白名单。
     * 映射来源：仓库内嵌 Mojang client mappings 摘要（nexus/obf/titlescreen.properties）。
     */
    private static void registerObfuscatedTitleScreen() {
        try {
            String version = System.getProperty("nexus.baseGameVersion");
            if (version == null || version.isEmpty()) {
                version = nexus.core.VersionDetector.detect();
            }
            java.util.Properties props = new java.util.Properties();
            try (java.io.InputStream in = MixinSupport.class
                    .getResourceAsStream("/nexus/obf/titlescreen.properties")) {
                if (in != null) {
                    props.load(in);
                }
            }
            String target = props.getProperty(version + ".target");
            String init = props.getProperty(version + ".init");
            if (target != null && init != null) {
                obfTitleScreen = target;
                obfInit = init;
                TRANSFORM_TARGETS.add(obfTitleScreen);
                NexusLogger.info("F3 GUI obfuscated target registered: " + obfTitleScreen
                        + "." + obfInit + "() for " + version);
            }
        } catch (Throwable t) {
            NexusLogger.warn("F3 GUI obfuscated target resolution failed: " + t);
        }
    }

    /**
     * V9.3：混淆宿主 TitleScreen 直注入（ASM，TAIL 调用 TitleScreenHook.onInit）。
     * Mixin 的 mojmap 目标名在混淆宿主不存在，故绕过 Mixin 直接织入。
     */
    private static byte[] injectObfuscatedTitleScreen(byte[] bytes, String initName) {
        if (initName == null) {
            return bytes;
        }
        ClassReader cr = new ClassReader(bytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        boolean injected = false;
        for (MethodNode mn : cn.methods) {
            if (!initName.equals(mn.name) || !"()V".equals(mn.desc)) {
                continue;
            }
            InsnList call = new InsnList();
            call.add(new VarInsnNode(Opcodes.ALOAD, 0));
            call.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                    "nexus/gui/TitleScreenHook", "onInit",
                    "(Ljava/lang/Object;)V", false));
            AbstractInsnNode last = mn.instructions.getLast();
            if (last != null && last.getOpcode() == Opcodes.RETURN) {
                mn.instructions.insertBefore(last, call);
            } else {
                mn.instructions.add(call);
            }
            injected = true;
            break;
        }
        if (!injected) {
            NexusLogger.warn("F3 GUI target init " + initName
                    + "() not found; original bytes kept");
            return bytes;
        }
        // V9.4：必须重算 StackMapTable。旧实现仅 COMPUTE_MAXS，向已有
        // StackMapTable 的方法插入 ALOAD/INVOKESTATIC 后帧失配，真实客户端启动
        // 即 VerifyError: Expecting a stack map frame（12:05 崩溃根因）。
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String type1, String type2) {
                try {
                    return super.getCommonSuperClass(type1, type2);
                } catch (Throwable t) {
                    // 混淆宿主类不在 agent 加载器可见范围：退化为 Object（本方法仅
                    // 引用类型局部变量，Object 作为公共父类足以生成合法帧）
                    return "java/lang/Object";
                }
            }
        };
        cn.accept(cw);
        NexusLogger.info("F3 GUI obfuscated injection applied: " + obfTitleScreen
                + "." + initName + "() -> TitleScreenHook.onInit");
        return cw.toByteArray();
    }

    /**
     * 织入（含降级语义：非目标类直通；织入异常回退原始字节码，
     * 对应 MixinApplicatorStandard 对非 required mixin 的 suppress 处理）。
     */
    public static byte[] transform(String className, byte[] bytes) {
        if (!isActive() || !isTransformTarget(className)) {
            return bytes;
        }
        try {
            if (className.equals(obfTitleScreen)) {
                return injectObfuscatedTitleScreen(bytes, obfInit);
            }
            // V9.4：mojmap 宿主同样走 ASM 直注入（不再注册 MixinTitleScreen，
            // 其目标缺失会在混淆宿主触发 FATAL prepare 并毒化整个 transformer）
            if ("net.minecraft.client.gui.screens.TitleScreen".equals(className)) {
                return injectObfuscatedTitleScreen(bytes, "init");
            }
            byte[] out = transformer.transformClassBytes(className, className, bytes);
            byte[] result = out != null ? out : bytes;
            NexusLogger.info("Mixin transform " + className + ": " + bytes.length + "B -> " + result.length
                    + "B (changed=" + (result.length != bytes.length) + ")");
            return result;
        } catch (Throwable t) {
            NexusLogger.error("Mixin transform failed for " + className + " (degraded: original bytes kept)", t);
            return bytes;
        }
    }

    /** vanilla 环境经 javaagent Instrumentation 挂全局桥（仅作用于白名单目标）。 */
    public static void installBridge(Instrumentation inst) {
        if (inst == null || !isActive()) {
            return;
        }
        inst.addTransformer(new MixinBridge(), true);
        NexusLogger.info("Instrumentation bridge installed (whitelist: " + TRANSFORM_TARGETS + ")");
    }

    /** NexusLoader 自身 jar 路径。 */
    public static Path selfJarPath() {
        try {
            return Paths.get(MixinSupport.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception e) {
            throw new IllegalStateException("cannot locate nexus-loader jar", e);
        }
    }

    /**
     * 端到端验证：在全新隔离舱类加载器中加载 Sentinel（其字节码经 IMixinTransformer 织入），
     * 调用 beat()，检查注入标记是否经由共享 NexusLogger 写出。
     */
    public static boolean verifySentinel() {
        try {
            NexusClassLoader loader = new NexusClassLoader("nexus-sentinel-verify", selfJarPath(), null);
            Class<?> sentinelClass = loader.loadClass(Sentinel.class.getName());
            Object instance = sentinelClass.getDeclaredConstructor().newInstance();
            sentinelClass.getMethod("beat").invoke(instance);
            boolean live = NexusLogger.containsMarker(Sentinel.INJECTED_MARKER);
            if (!live) {
                NexusLogger.warn("Sentinel beat executed but injected marker MISSING: "
                        + "Mixin transform was not applied (plain beat only)");
            }
            return live;
        } catch (Throwable t) {
            NexusLogger.error("Sentinel verification failed", t);
            return false;
        }
    }

    /**
     * V9.2 F3 GUI 端到端验证：在全新隔离舱类加载器中加载桩 TitleScreen（其字节码经
     * IMixinTransformer 织入 MixinTitleScreen），调用 init()，检查强制注入标记是否
     * 经由共享 NexusLogger 写出。标记缺失即代表 Mixin 未真正应用。
     */
    public static boolean verifyTitleScreen() {
        try {
            NexusClassLoader loader = new NexusClassLoader("nexus-titlescreen-verify", selfJarPath(), null);
            Class<?> titleScreen = loader.loadClass("net.minecraft.client.gui.screens.TitleScreen");
            Object instance = titleScreen.getDeclaredConstructor().newInstance();
            titleScreen.getMethod("init").invoke(instance);
            boolean live = NexusLogger.containsMarker(
                    "F3 GUI: TitleScreen init() injected successfully. Nexus button added.");
            if (!live) {
                NexusLogger.warn("TitleScreen init() executed but injected F3 GUI marker MISSING: "
                        + "MixinTitleScreen transform was not applied");
            }
            return live;
        } catch (Throwable t) {
            NexusLogger.error("TitleScreen verification failed", t);
            return false;
        }
    }

    /** Instrumentation 桥：仅放行白名单目标类。 */
    static final class MixinBridge implements ClassFileTransformer {
        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                ProtectionDomain protectionDomain, byte[] classfileBuffer) {
            if (className == null || classfileBuffer == null) {
                return null;
            }
            String binary = className.replace('/', '.');
            if (!isActive() || !isTransformTarget(binary)) {
                return null;
            }
            try {
                return MixinSupport.transform(binary, classfileBuffer);
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
