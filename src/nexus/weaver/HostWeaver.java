package nexus.weaver;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * HostWeaver（R-09 修复）：对宿主 vanilla 类的运行时织入（宿主 jar 零修改）。
 *
 * 织入点：DedicatedServer.<init> 头部注入
 *   nexus/hooks/NexusHooks.onDedicatedServerCtor(this)
 * 用于捕获宿主服务端实例（后续 Commands/Brigadier 桥与 Bukkit 命令分发的锚点）。
 * 目标类名经宿主官方映射解析（net.minecraft.server.dedicated.DedicatedServer
 * 在 1.20.4 为 obf ama，逐版本自动适配），绝不硬编码混淆名。
 */
public final class HostWeaver {

    private static volatile boolean installed;

    private HostWeaver() {
    }

    public static synchronized void install(Instrumentation inst) {
        if (installed || inst == null) {
            return;
        }
        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            NexusLogger.warn("HostWeaver: engine unavailable, host weaving skipped");
            return;
        }
        String target = engine.hostMappings().obfInternal("net.minecraft.server.dedicated.DedicatedServer");
        if (target == null) {
            NexusLogger.warn("HostWeaver: DedicatedServer not in host mappings (host="
                    + engine.hostVersion() + "), weaving skipped");
            return;
        }
        // V9.5-R2 复盘：bundler 服务端（server.jar 内嵌 META-INF/libraries/server-*.jar）
        // 的 obf 类在 Mixin PREPARE 期对 mixin 服务不可见（prepare 需要读目标字节码），
        // 版本化 MixinDedicatedServer_* 在该宿主上无法 PREPARE——暂以既有单调用静态
        // 锚点注入维持（语义等同 @Inject <init> TAIL，仅注入一条 INVOKESTATIC）；
        // Round-3 任务：transformer 缓冲注册表使 Mixin 在 bundler 宿主惰性 PREPARE。
        inst.addTransformer(new DedicatedServerHook(target), true);
        installed = true;
        NexusLogger.info("HostWeaver installed: ctor capture for " + target
                + " (bundler-host anchor; Mixin migration tracked for round 3)");
        // v6 F1 补充织入：宿主 ResourceLocation 构造器可见性放宽（Forge 式补丁——
        // vanilla 的 package-private/private 构造器在 Forge 运行时是 public；
        // Jade/architectury 等 mojmap mod 直调 (String,String) 构造器真实形态，
        // 未放宽时跨加载器 IllegalAccessError，v6 冒烟真实堆栈）。
        try {
            String rl = engine.hostMappings().obfInternal(
                    "net.minecraft.resources.ResourceLocation");
            if (rl != null) {
                inst.addTransformer(new HostAccessPatcher(rl), true);
                NexusLogger.info("HostWeaver: HostAccessPatcher registered for " + rl
                        + " (net.minecraft.resources.ResourceLocation ctors -> public)");
            }
        } catch (Throwable patchFailure) {
            NexusLogger.warn("HostWeaver: HostAccessPatcher registration failed: "
                    + patchFailure);
        }
    }

    static final class DedicatedServerHook implements ClassFileTransformer {
        private final String targetInternal;

        DedicatedServerHook(String targetInternal) {
            this.targetInternal = targetInternal;
        }

        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                ProtectionDomain protectionDomain, byte[] classfileBuffer) {
            if (className == null || !className.equals(targetInternal)) {
                return null;
            }
            try {
                defineHookIntoHostLoader(loader);
                ClassReader reader = new ClassReader(classfileBuffer);
                org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(
                        reader, org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor,
                            String signature, String[] exceptions) {
                        MethodVisitor parent = super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!"<init>".equals(name)) {
                            return parent;
                        }
                        // 修复：super() 构造完成前 this 未初始化，不能作参数传递（VerifyError）。
                        // 注入点改为首个 super-<init> 调用之后（JLS：构造器首指令必为 super 调用）。
                        return new MethodVisitor(Opcodes.ASM9, parent) {
                            private boolean superCtorDone = false;

                            @Override
                            public void visitMethodInsn(int opcode, String owner, String mname,
                                    String desc, boolean isInterface) {
                                super.visitMethodInsn(opcode, owner, mname, desc, isInterface);
                                if (!superCtorDone && opcode == Opcodes.INVOKESPECIAL
                                        && "<init>".equals(mname) && !owner.equals(targetInternal)) {
                                    superCtorDone = true;
                                    super.visitVarInsn(Opcodes.ALOAD, 0);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                            "nexus/hooks/NexusHooks", "onDedicatedServerCtor",
                                            "(Ljava/lang/Object;)V", false);
                                }
                            }
                        };
                    }
                }, 0);
                byte[] out = writer.toByteArray();
                NexusLogger.info("HostWeaver: injected DedicatedServer ctor hook ("
                        + classfileBuffer.length + "B -> " + out.length + "B)");
                return out;
            } catch (Throwable t) {
                NexusLogger.error("HostWeaver transform failed (host class kept original)", t);
                return null;
            }
        }
    }

    /** 宿主（bundler）加载器：DedicatedServer 由其定义，钩子类也定义于此。 */
    private static volatile ClassLoader serverLoader;

    public static ClassLoader serverLoader() {
        return serverLoader;
    }

    /**
     * 把 nexus.hooks.NexusHooks 经反射 defineClass 注入宿主（bundler）加载器：
     * 注入到 DedicatedServer 的调用代码在该加载器内解析钩子类。
     * 字节码来自 agent jar 内的真实类（nexus/hooks/NexusHooks.class）。
     */
    private static void defineHookIntoHostLoader(ClassLoader hostLoader) {
        if (hostLoader == null) {
            return;
        }
        serverLoader = hostLoader;
        try {
            Class.forName("nexus.hooks.NexusHooks", false, hostLoader);
            return; // 已定义（同名父链可见或重复注入）
        } catch (ClassNotFoundException notYet) {
            // 继续 define
        }
        try {
            byte[] bytes;
            try (java.io.InputStream in = HostWeaver.class.getClassLoader()
                    .getResourceAsStream("nexus/hooks/NexusHooks.class")) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                bytes = out.toByteArray();
            }
            java.lang.reflect.Method defineClass = ClassLoader.class.getDeclaredMethod(
                    "defineClass", String.class, byte[].class, int.class, int.class);
            defineClass.setAccessible(true);
            defineClass.invoke(hostLoader, "nexus.hooks.NexusHooks", bytes, 0, bytes.length);
            NexusLogger.info("HostWeaver: hook class defined into host loader "
                    + hostLoader.getClass().getName());
        } catch (Throwable t) {
            NexusLogger.warn("HostWeaver: define hook into host loader failed: " + t);
        }
    }


    /**
     * v6 F1：宿主类访问面补丁（retransform 仅改方法访问位，结构不变——JVM 允许）。
     * 目标：ResourceLocation 构造器全部转 public（Forge 真实补丁语义）。
     */
    static final class HostAccessPatcher implements ClassFileTransformer {
        private final String targetInternal;

        HostAccessPatcher(String targetInternal) {
            this.targetInternal = targetInternal;
        }

        @Override
        public byte[] transform(ClassLoader loader, String className,
                Class<?> classBeingRedefined, ProtectionDomain protectionDomain,
                byte[] classfileBuffer) {
            if (className == null || !className.equals(targetInternal)) {
                return null;
            }
            try {
                ClassReader reader = new ClassReader(classfileBuffer);
                org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(
                        reader, org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor,
                            String signature, String[] exceptions) {
                        if ("<init>".equals(name) && (access & Opcodes.ACC_PUBLIC) == 0) {
                            access = (access & ~Opcodes.ACC_PRIVATE
                                    & ~Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
                            NexusLogger.result("HOST-PATCH: " + targetInternal
                                    + ".<init>" + descriptor + " access -> public"
                                    + " (Forge-patch semantics, cross-loader ctor calls unblocked)");
                        }
                        return super.visitMethod(access, name, descriptor, signature, exceptions);
                    }
                }, 0);
                return writer.toByteArray();
            } catch (Throwable t) {
                NexusLogger.warn("HostAccessPatcher failed on " + className + ": " + t);
                return null; // 补丁失败：宿主原字节继续（真实 IllegalAccessError 会如实暴露）
            }
        }
    }
}
