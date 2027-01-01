package nexus.mixin;

import nexus.runtime.BehaviorProbe;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collection;
import java.util.Collections;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.container.ContainerHandleURI;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.logging.LoggerAdapterConsole;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.IAdviceProvider;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.IFeatureValidator;
import org.spongepowered.asm.service.IMixinAuditTrail;
import org.spongepowered.asm.service.IMixinInternal;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.ITransformer;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.util.ReEntranceLock;

/**
 * Nexus Mixin 服务：与 Fabric 的 MixinServiceKnot 同构实现
 * （nexus-design-reference.md §1.2，逐方法对照
 *  reference_src/fabric-loader/src/main/java/net/fabricmc/loader/impl/launch/knot/MixinServiceKnot.java）。
 *
 * 差异点（面向独立 agent 环境）：
 *  - findClass 走系统 app classloader（agent classpath），而非 Knot
 *  - getClassBytes 从 classpath 资源读取，经 MixinSupport 变换（等价 KnotClassDelegate 挂钩）
 *  - getSideName 按启动参数/宿主类特征判定 CLIENT/SERVER（V9.3 修复硬编码）
 */
public class NexusMixinService implements IMixinService, IClassProvider, IClassBytecodeProvider,
        ITransformerProvider, IClassTracker {

    private static final ClassLoader APP = NexusMixinService.class.getClassLoader();
    private final ReEntranceLock lock = new ReEntranceLock(1);

    // ---------------- IClassBytecodeProvider ----------------

    // getClassBytes 双重载是 Knot 同构的额外方法（fork 的 IClassBytecodeProvider 仅声明 getClassNode 系），
    // 不加 @Override —— 与 MixinServiceKnot 原始源码的注解情况完全一致
    public byte[] getClassBytes(String name, String transformedName) throws IOException {
        return readClassBytes(name);
    }

    public byte[] getClassBytes(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
        byte[] classBytes = readClassBytes(name);
        if (classBytes == null) {
            throw new ClassNotFoundException(name);
        }
        // V9.5：此处必须返回【原始字节】。MixinInfo.parseTargets -> ClassInfo.forName
        // -> getClassBytes 是 PREPARE 阶段对目标类的只读解析；若在此回环调用
        // MixinSupport.transform，即"transformer 内再次进入 transformer"——
        // ReEntrantTransformerError（真实 fof 宿主 100% 复现）。真正的织入发生在
        // 类定义路径（NexusClassLoader.defineThroughPipeline / Instrumentation 桥）。
        return classBytes;
    }

    @Override
    public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
        return getClassNode(name, true);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
        return getClassNode(name, runTransformers, 0);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags)
            throws ClassNotFoundException, IOException {
        ClassReader reader = new ClassReader(getClassBytes(name, runTransformers));
        ClassNode node = new ClassNode();
        reader.accept(node, readerFlags);
        return node;
    }

    // ---------------- IClassProvider ----------------

    @Override
    public URL[] getClassPath() {
        // 0.8.x 仅用于服务自发现；CodeSource 已正确实现，返回空（与 Knot 一致）
        return new URL[0];
    }

    @Override
    public Class<?> findClass(String name) throws ClassNotFoundException {
        return findClass(name, false);
    }

    @Override
    public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
        try {
            return Class.forName(name, initialize, APP);
        } catch (ClassNotFoundException agentMissing) {
            // V9.3：回退宿主加载器（客户端/服务端真实 MC 类不在 agent jar 内）
            ClassLoader host = hostClassLoader();
            if (host == null) {
                throw agentMissing;
            }
            return Class.forName(name, initialize, host);
        }
    }

    @Override
    public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, APP);
    }

    // ---------------- IMixinService ----------------

    @Override
    public String getName() {
        return "Nexus";
    }

    @Override
    public boolean isValid() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.isValid", "isValid()");
        return true;
    }

    @Override
    public void prepare() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.prepare", "prepare()");
    }

    @Override
    public MixinEnvironment.Phase getInitialPhase() {
        return MixinEnvironment.Phase.PREINIT;
    }

    @Override
    public void offer(IMixinInternal internal) {
        if (internal instanceof IMixinTransformerFactory) {
            // 与 MixinServiceKnot.offer 相同的工厂捕获模式
            IMixinTransformer t = ((IMixinTransformerFactory) internal).createTransformer();
            MixinSupport.onTransformerReady(t);
        }
    }

    @Override
    public void init() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.init", "init()");
    }

    @Override
    public void beginPhase() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.beginPhase", "beginPhase()");
    }

    @Override
    public void checkEnv(Object bootSource) {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.checkEnv", "checkEnv(Object)");
    }

    @Override
    public ReEntranceLock getReEntranceLock() {
        return this.lock;
    }

    @Override
    public IClassProvider getClassProvider() {
        return this;
    }

    @Override
    public IClassBytecodeProvider getBytecodeProvider() {
        return this;
    }

    @Override
    public ITransformerProvider getTransformerProvider() {
        return this;
    }

    @Override
    public IClassTracker getClassTracker() {
        return this;
    }

    @Override
    public IMixinAuditTrail getAuditTrail() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.getAuditTrail", "getAuditTrail()");
        return null;
    }

    @Override
    public Collection<String> getPlatformAgents() {
        return Collections.singletonList("org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault");
    }

    @Override
    public IContainerHandle getPrimaryContainer() {
        try {
            URL source = NexusMixinService.class.getProtectionDomain().getCodeSource().getLocation();
            return new ContainerHandleURI(source.toURI());
        } catch (Exception e) {
            return new ContainerHandleURI(null);
        }
    }

    @Override
    public Collection<IContainerHandle> getMixinContainers() {
        return Collections.emptyList();
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        InputStream in = APP.getResourceAsStream(name);
        if (in != null) {
            return in;
        }
        // V9.3：宿主类（真实 MC）位于 app/context 加载器，agent 加载器不可见；
        // 旧实现只查 APP，导致客户端 TitleScreen 等目标类字节码读取为 null。
        ClassLoader host = hostClassLoader();
        if (host != null) {
            in = host.getResourceAsStream(name);
            if (in != null) {
                return in;
            }
        }
        // R1-1（任务 B 兜底层）：mojmap 资源名原生不可见 → 经 NexusIRemapper
        // 透明映射到当前宿主 obf 类（如 net/minecraft/client/gui/screens/
        // TitleScreen.class -> fof.class）——PREPARE 期 "target was not found"
        // 在此消灭。反向（obf -> mojmap，unmapDesc 同族语义）仅在已挂载时生效；
        // openAliasResource 直接走原生加载器读取，绝不回环本方法（无递归）。
        return nexus.translate.NexusIRemapper.openAliasResource(name);
    }

    /**
     * V9.3：Mixin 环境侧别必须与真实启动侧别一致。旧实现硬编码 "SERVER"，
     * 客户端启动时 Mixin 以 SERVER 环境准备/应用，客户端目标类与 client 配置
     * 被跳过（用户实测 Env=SERVER + TitleScreen 未注入）。判定顺序：
     * 显式 -Dnexus.side -> 启动命令行特征 -> 宿主类存在性 -> SERVER 兜底。
     */
    @Override
    public String getSideName() {
        String forced = System.getProperty("nexus.side");
        if (forced != null && forced.toLowerCase(java.util.Locale.ROOT).contains("client")) {
            return "CLIENT";
        }
        if (forced != null && forced.toLowerCase(java.util.Locale.ROOT).contains("server")) {
            return "SERVER";
        }
        String cmd = System.getProperty("sun.java.command", "");
        String lower = cmd.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("net.minecraft.client.main.main") || lower.contains("--assetindex")
                || lower.contains("--accesstoken") || lower.contains("--userType".toLowerCase())) {
            return "CLIENT";
        }
        if (lower.contains("nogui") || lower.contains("server.jar")
                || lower.contains("--universe") || lower.contains("dedicatedserver")) {
            return "SERVER";
        }
        ClassLoader host = hostClassLoader();
        if (host != null) {
            try {
                Class.forName("net.minecraft.client.main.Main", false, host);
                return "CLIENT";
            } catch (Throwable ignored) {
                // 非客户端宿主
            }
            try {
                Class.forName("net.minecraft.server.dedicated.DedicatedServer", false, host);
                return "SERVER";
            } catch (Throwable ignored) {
                // 无服务端类
            }
        }
        return "SERVER";
    }

    /** 宿主（app/context）类加载器；agent 加载器不可见宿主类。 */
    private static ClassLoader hostClassLoader() {
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx != APP) {
            return ctx;
        }
        ClassLoader sys = ClassLoader.getSystemClassLoader();
        return sys == APP ? null : sys;
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_8;
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.getMaxCompatibilityLevel", "getMaxCompatibilityLevel()");
        return BehaviorProbe.typedDefault(MixinEnvironment.CompatibilityLevel.class);
    }

    @Override
    public ILogger getLogger(String name) {
        return new LoggerAdapterConsole(name).setDebugStream(System.err);
    }

    // ---------------- ITransformerProvider ----------------

    @Override
    public Collection<ITransformer> getTransformers() {
        return Collections.emptyList();
    }

    @Override
    public Collection<ITransformer> getDelegatedTransformers() {
        return Collections.emptyList();
    }

    @Override
    public void addTransformerExclusion(String name) {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.addTransformerExclusion", "addTransformerExclusion(String)");
    }

    // ---------------- IClassTracker ----------------

    @Override
    public void registerInvalidClass(String className) {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.registerInvalidClass", "registerInvalidClass(String)");
    }

    @Override
    public boolean isClassLoaded(String className) {
        BehaviorProbe.record("nexus.mixin.NexusMixinService.isClassLoaded", "isClassLoaded(String)");
        return false;
    }

    @Override
    public String getClassRestrictions(String className) {
        return "";
    }

    // ---------------- fabric sponge-mixin fork 扩展（上游接口无此二方法，不加 @Override 保持跨版本可编译） ----------------

    public IFeatureValidator getFeatureValidator() {
        return IFeatureValidator.ALLOW_ALL;
    }

    public IAdviceProvider getAdviceProvider() {
        return new IAdviceProvider() {
            @Override
            public String higherCompatibilityNeeded(int requiredCompatibility, String requiredCompatibilityString) {
                return "Nexus requires a sponge-mixin build supporting compatibility level "
                        + requiredCompatibilityString;
            }
        };
    }

    // ---------------- 内部 ----------------

    private static byte[] readClassBytes(String name) throws IOException {
        String resource = name.replace('.', '/') + ".class";
        // V9.4：Mixin ClassInfo 经此读取宿主目标字节码；必须走带宿主回退的解析器
        try (InputStream in = new NexusMixinService().getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
