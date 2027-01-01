package nexus.translate;

import nexus.runtime.BehaviorProbe;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import nexus.core.NexusLogger;

/**
 * DFU-Bytecode 跨版本功能转换引擎（用户需求 R-01 的修复实现）。
 *
 * 管线（在 NexusClassLoader.defineClass 之前执行）：
 *   [A] CallSiteRewriter：按配方拦截已移除/已变更 API 的调用指令
 *       （INVOKEVIRTUAL/INVOKEINTERFACE/INVOKESTATIC），改写为 ASM 动态生成的
 *       适配器方法调用（参数/返回值对象图翻译 + 动态代理）；
 *   [B] NamespaceRemapper：把存活的 net.minecraft.* 引用从 mod 目标命名空间
 *       重映射到宿主运行时命名空间（legacy-mojmap -> 宿主 obf；映射数据全部
 *       来自官方 ProGuard 文件，SHA1 校验）。
 *
 * 引擎配方当前覆盖（数据源：1.16.5 与宿主版本官方映射对比）：
 *   - getMaterial()Lnet/minecraft/world/level/material/Material;
 *     1.16.5 真实存在于 BlockBehaviour$BlockStateBase（obf ceg$a.c）与
 *     net.minecraft.core.BlockSource（obf fy.f）；1.20.4+ 已随 Material 类一并
 *     移除。翻译路径：宿主 BlockState 属性（isAir/getFluidState/is(TagKey)/
 *     canBeReplaced，全部官方映射核实）-> 语义表 -> 1.16.5 Material 枚举常量
 *     （44 个常量名逐字提取自 1.16.5 官方映射文件）。
 */
public final class TranslationEngine {

    /** 引擎在隔离加载器内提供的旧版 API 面（不参与命名空间重映射）。 */
    public static final List<String> LEGACY_PROVIDED = Collections.singletonList(
            "net/minecraft/world/level/material/Material");

    private static TranslationEngine instance;

    private final ProguardMappings hostMappings;
    private final HostBridge bridge;
    private final String hostVersion;
    /** 已生成的适配器类字节码（每个隔离加载器 define 一次）。 */
    private volatile byte[] adapterClassBytes;
    private final Map<String, Boolean> materialFieldCache = new ConcurrentHashMap<>();

    private TranslationEngine(ProguardMappings hostMappings, HostBridge bridge, String hostVersion) {
        this.hostMappings = hostMappings;
        this.bridge = bridge;
        this.hostVersion = hostVersion;
    }

    public static TranslationEngine get() {
        return instance;
    }

    public static synchronized TranslationEngine boot(Path mappingsFile, String hostVersion) {
        return boot(mappingsFile, hostVersion, null);
    }

    /** hostLoader 指定宿主类加载器（独立测试用；null = 宿主 app 加载器）。 */
    public static synchronized TranslationEngine boot(Path mappingsFile, String hostVersion,
            ClassLoader hostLoader) {
        if (instance != null) {
            return instance;
        }
        try {
            ProguardMappings mappings = ProguardMappings.loadCached(mappingsFile);
            HostBridge bridge = hostLoader != null
                    ? new HostBridge(mappings, hostLoader) : new HostBridge(mappings);
            instance = new TranslationEngine(mappings, bridge, hostVersion);
            NexusLogger.info("TranslationEngine booted: host=" + hostVersion
                    + " mappings=" + mappings.sizeSummary() + " classes, "
                    + mappings.memberToObf.size() + " members");
            return instance;
        } catch (Exception e) {
            NexusLogger.error("TranslationEngine boot FAILED (translation disabled: "
                    + "mods will be probed without cross-version rewrite)", e);
            return null;
        }
    }

    public HostBridge bridge() {
        return bridge;
    }

    public ProguardMappings hostMappings() {
        return hostMappings;
    }

    public String hostVersion() {
        return hostVersion;
    }

    // ================= 配方 =================

    /**
     * 一条跨版本调用配方：旧调用 (owner 前缀, name, desc) -> 适配器方法。
     */
    public static final class Recipe {
        public final String ownerPrefix;
        public final String name;
        public final String descNoRet;
        public final String adapterMethod;
        public final String adapterDesc;
        public final String engineMethod;

        Recipe(String ownerPrefix, String name, String descNoRet,
                String adapterMethod, String adapterDesc, String engineMethod) {
            this.ownerPrefix = ownerPrefix;
            this.name = name;
            this.descNoRet = descNoRet;
            this.adapterMethod = adapterMethod;
            this.adapterDesc = adapterDesc;
            this.engineMethod = engineMethod;
        }
    }

    /**
     * 配方注册表：
     * R1（用户验收场景）1.16 的 Mod 调 getMaterial()，1.20.4+ 宿主已移除
     *    （1.20.5+ Material 类也一并移除）-> 适配器返回符合 1.16.5 语义的正确 Material；
     * R2 defaultBlockState() 经反射桥执行——宿主 Block 在 1.20.5 接口化后
     *    直接 INVOKE 会 IncompatibleClassChangeError，反射桥使调用点版本无关。
     */
    static final List<Recipe> RECIPES = java.util.Arrays.asList(
            new Recipe(
                    "net/minecraft/world/level/", "getMaterial",
                    "()Lnet/minecraft/world/level/material/Material;",
                    "getMaterial$0",
                    "(Ljava/lang/Object;)Lnet/minecraft/world/level/material/Material;",
                    "materialOf"),
            new Recipe(
                    "net/minecraft/world/level/block/", "defaultBlockState",
                    "()Lnet/minecraft/world/level/block/state/BlockState;",
                    "defaultBlockState$0",
                    "(Ljava/lang/Object;)Lnet/minecraft/world/level/block/state/BlockState;",
                    "defaultBlockStateOf"));

    static Recipe match(String owner, String name, String desc) {
        for (Recipe r : RECIPES) {
            if (!r.name.equals(name)) {
                continue;
            }
            String retSuffix = r.adapterDesc.substring(r.adapterDesc.indexOf(')') + 1);
            if (owner.startsWith(r.ownerPrefix) && desc.endsWith(retSuffix)) {
                return r;
            }
        }
        return null;
    }

    // ================= [A] 调用点重写 =================

    /** 对隔离舱 mod 字节码执行 [A] 配方拦截 + [B] 命名空间重映射。session=null 直通。 */
    public byte[] rewrite(String className, byte[] bytes, TranslationSession session) {
        if (session == null || !session.active) {
            return bytes;
        }
        byte[] afterCalls = rewriteCalls(className, bytes, session);
        return remapNamespace(className, afterCalls, session);
    }

    private byte[] rewriteCalls(String className, byte[] bytes, TranslationSession session) {
        try {
            boolean[] touched = {false};
            ClassReader reader = new ClassReader(bytes);
            nexus.load.LoaderAwareClassWriter writer = new nexus.load.LoaderAwareClassWriter(
                    reader, session.loader() == null ? null : session.loader().asClassLoader(),
                    ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc, signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String iname,
                                String idesc, boolean isInterface) {
                            Recipe recipe = match(owner, iname, idesc);
                            if (recipe != null && opcode != Opcodes.INVOKESTATIC) {
                                // 栈上：[receiver]（INVOKEVIRTUAL/INTERFACE）
                                // 保留 receiver 作为适配器第一参数，返回值类型与原 desc 完全一致
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                        "nexus/translate/generated/NxAdapters",
                                        recipe.adapterMethod, recipe.adapterDesc, false);
                                session.recordTranslation(className, owner, iname, idesc);
                                touched[0] = true;
                                return;
                            }
                            super.visitMethodInsn(opcode, owner, iname, idesc, isInterface);
                        }
                    };
                }
            }, 0);
            if (touched[0]) {
                byte[] out = writer.toByteArray();
                NexusLogger.info("CallSiteRewriter: " + className + " legacy calls intercepted -> "
                        + bytes.length + "B -> " + out.length + "B");
                return out;
            }
            return bytes;
        } catch (Throwable t) {
            NexusLogger.error("CallSiteRewriter failed on " + className
                    + " (class kept original: cross-version calls will throw REAL errors)", t);
            return bytes;
        }
    }

    /** 生成类（NxAdapters 等）经同一命名空间重映射，保证方法描述符与重写后的调用点一致。 */
    public byte[] rewriteGenerated(String internalName, byte[] bytes, TranslationSession session) {
        if (session == null || !session.active) {
            return bytes;
        }
        return remapNamespace(internalName, bytes, session);
    }

    // ================= [B] 命名空间重映射 =================

    private byte[] remapNamespace(String className, byte[] bytes, TranslationSession session) {
        // 热修复 #28（Round 7 首因日志坐实：ClassCircularityError——COMPUTE_FRAMES 的
        // getCommonSuperClass 在 defineClass 进行中递归 loadClass 未定义的类）：
        // 无 net/minecraft（mojmap）与 class_（intermediary）引用的类直通——
        // ClassRemapper 对其本就零改动，跳过即语义等价，且不触发帧重算的递归加载。
        if (!referencesMinecraft(bytes)) {
            return bytes;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            nexus.load.LoaderAwareClassWriter writer = new nexus.load.LoaderAwareClassWriter(
                    reader, session.loader() == null ? null : session.loader().asClassLoader(),
                    ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            NamespaceRemapper nsRemapper = new NamespaceRemapper(session);
            org.objectweb.asm.commons.ClassRemapper remapper =
                    new org.objectweb.asm.commons.ClassRemapper(writer, nsRemapper);
            reader.accept(remapper, 0);
            byte[] out = writer.toByteArray();
            if (session.recordRemap(className)) {
                NexusLogger.info("NamespaceRemapper: " + className + " remapped to host namespace");
            }
            return out;
        } catch (Throwable t) {
            NexusLogger.error("NamespaceRemapper failed on " + className
                    + " (class kept original namespace: resolution errors will be REAL)", t);
            return bytes;
        }
    }

    /**
     * R3-6：Fabric intermediary 名形态判定（Fabric 惯例：class_/field_/method_ + 纯数字 id，
     * 无尾下划线——与 Forge TSRG1 SRG 形 field_256750_ / m_137492_（尾下划线）区分；
     * com.mojang 生态走 mojmap 名不经此判定）。成员名门用于 mapFieldName /
     * resolveMethodName 的 Fabric 回退；class_ 形态供 owner 侧判定复用（owner 的
     * 双形态解析在 NsmeBridgeFabricMember.resolveIntermediaryMember 内部完成）。
     */
    static boolean isIntermediaryName(String name) {
        if (name == null) {
            return false;
        }
        String digits;
        if (name.startsWith("class_") || name.startsWith("field_")) {
            digits = name.substring(6);
        } else if (name.startsWith("method_")) {
            digits = name.substring(7);
        } else {
            return false;
        }
        if (digits.isEmpty()) {
            return false;
        }
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') {
                return false; // 含尾下划线（SRG 形）或非数字均排除
            }
        }
        return true;
    }

    /** v5：内核 API 面 owner 判定（调用/字段描述符直通——见 remapNamespace 注释）。 */
    static boolean isKernelApiOwner(String owner) {
        return owner != null && (owner.startsWith("net/minecraftforge/")
                || owner.startsWith("net/neoforged/")
                || owner.startsWith("org/bukkit/")
                || owner.startsWith("org/quiltmc/")
                || owner.startsWith("com/destroystokyo/paper/"));
    }

    /** mojmap(目标版本) -> 宿主 obf 的 ASM Remapper（含方法/字段/层级回退）。 */
    final class NamespaceRemapper extends Remapper {
        private final TranslationSession session;
        private final Map<String, String> methodCache = new HashMap<>();

        NamespaceRemapper(TranslationSession session) {
            this.session = session;
        }

        @Override
        public String map(String internalName) {
            if (!internalName.startsWith("net/minecraft/")) {
                return internalName;
            }
            if (isLegacyProvided(internalName)) {
                return internalName;
            }
            String mojmap = internalName.replace('/', '.');
            String obf = hostMappings.obfInternal(mojmap);
            if (obf != null) {
                return obf;
            }
            session.recordUnmapped(internalName);
            return internalName; // 宿主无此类：保留原名（运行时报真实 NoClassDefFoundError，可诊断）
        }

        @Override
        public String mapFieldName(String owner, String name, String desc) {
            if (isLegacyProvided(owner)) {
                return name;
            }
            if (owner.startsWith("net/minecraft/")) {
                String obf = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                        owner.replace('/', '.'), name, ""));
                if (obf != null) {
                    return obf;
                }
            }
            // V9.5-R2→V9.6 R1-6：SRG member-id 回退升级 resolveField（owner 键→
            // 全局 desc 键→名称全局键→mojmap 阶段，miss 记录三元组日志），
            // 未走 jar 级 SRG 重映射的依赖 jar 残留 field_/f_ 引用由此兜底。
            ForgeSrgRemapper srg = session.srgChain();
            if (srg != null && ForgeSrgRemapper.isSrgMemberName(name)) {
                String host = srg.resolveField(owner, name, desc);
                if (host != null) {
                    return host;
                }
            }
            // R3-6（R2-6 REQUEST #1 落地）：Fabric intermediary 成员名回退（SRG 之后——
            // 字段链序 ProGuard→SRG→Fabric）。carpet 实证面：TinyRemapperIntegration
            // 预重映射把 owner 类名译到宿主 obf（dga）但成员名残留 intermediary 形
            // （field_10369——tiny-remapper 对类模型外 owner 静默丢成员改名）。
            // R2-6 已挂载宿主版 tiny 双向表：owner（obf / class_ / net.minecraft.class_
            // 形态）类内按 intermediary id 取宿主 obf 成员名（id 跨版本稳定）。
            // 未挂载/未命中返回 null → 原样返回（保留真实 NSFE 诊断，可被内核重试面消费）。
            if (isIntermediaryName(name)) {
                String host = nexus.translate.nsme.NsmeBridgeFabricMember
                        .resolveIntermediaryMember(hostMappings, owner, name, desc);
                if (host != null) {
                    return host;
                }
            }
            return name;
        }

        @Override
        public String mapMethodName(String owner, String name, String desc) {
            if (isLegacyProvided(owner)) {
                return name;
            }
            // V9.5-R2：非 MC owner 的 srg 形成员名（mod 子类 owner 的继承引用）也需
            // 解析——srg id 全局唯一，全局部键与 owner 无关。
            // R3-6：intermediary 形成员名同样放行（owner 为宿主 obf / class_ 形态时
            // mapFieldName 的 ProGuard/SRG 链均不适用，Fabric 回退在 resolveMethodName 内）。
            if (!owner.startsWith("net/minecraft/") && !ForgeSrgRemapper.isSrgMemberName(name)
                    && !isIntermediaryName(name)) {
                return name;
            }
            String cacheKey = owner + "/" + name + desc;
            String cached = methodCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }
            String resolved = resolveMethodName(owner, name, desc);
            methodCache.put(cacheKey, resolved);
            return resolved;
        }

        private String resolveMethodName(String owner, String name, String desc) {
            String argsOnly = argsOnlyDesc(desc);
            String obf = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                    owner.replace('/', '.'), name, argsOnly));
            if (obf != null) {
                return obf;
            }
            // 声明者可能在父类/父接口（ProGuard 按声明类记录）：
            // 用宿主运行时类的真实层级回退解析。
            String walked = walkHierarchy(owner, name, argsOnly, new java.util.HashSet<>());
            if (walked != null) {
                return walked;
            }
            // V9.5-R2→V9.6 R1-6：SRG member-id 回退升级 resolveMethod；
            // V9.6 R1-5：未命中时接 NsmeBridge 三级解析（全局键→desc 反译→
            // 名称级兜底，覆盖 desc 缺失字段与跨命名空间变体）。
            ForgeSrgRemapper srg = session.srgChain();
            if (srg != null && ForgeSrgRemapper.isSrgMemberName(name)) {
                String host = srg.resolveMethod(owner, name, desc);
                if (host != null) {
                    return host;
                }
                String bridged = nexus.translate.nsme.NsmeBridgeSrgMember
                        .resolveMethodName(srg, hostMappings, owner, name, desc);
                if (bridged != null) {
                    return bridged;
                }
            }
            // R3-6（R2-6 REQUEST #1 落地）：Fabric intermediary 成员名回退（链序
            // ProGuard→walkHierarchy→SRG→Fabric→recordUnmapped）。同 mapFieldName 注释：
            // 类链已译 owner 而成员名残留 intermediary 形时，经 R2-6 挂载的宿主版
            // tiny 双向表解析（resolveIntermediaryMember 内部按 owner 形态自适应：
            // 宿主 obf / class_ / net.minecraft.class_）。
            if (isIntermediaryName(name)) {
                String host = nexus.translate.nsme.NsmeBridgeFabricMember
                        .resolveIntermediaryMember(hostMappings, owner, name, desc);
                if (host != null) {
                    return host;
                }
            }
            session.recordUnmapped(owner + "." + name);
            return name;
        }

        private String walkHierarchy(String mojmapOwner, String name, String argsOnly,
                java.util.Set<String> visited) {
            if (!visited.add(mojmapOwner)) {
                return null;
            }
            String obfInternal = hostMappings.obfInternal(mojmapOwner);
            if (obfInternal == null) {
                return null;
            }
            try {
                Class<?> c = Class.forName(obfInternal.replace('/', '.'),
                        false, bridge.hostLoader());
                List<Class<?>> parents = new ArrayList<>();
                Class<?> sup = c.getSuperclass();
                if (sup != null) {
                    parents.add(sup);
                }
                parents.addAll(Arrays.asList(c.getInterfaces()));
                for (Class<?> p : parents) {
                    String pInternal = p.getName().replace('.', '/');
                    String pMojmap = hostMappings.obfToClass.get(pInternal);
                    if (pMojmap == null) {
                        continue;
                    }
                    String obfMember = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                            pMojmap, name, argsOnly));
                    if (obfMember != null) {
                        return obfMember;
                    }
                    String deeper = walkHierarchy(pMojmap, name, argsOnly, visited);
                    if (deeper != null) {
                        return deeper;
                    }
                }
            } catch (Throwable ignored) {
                // 宿主类未加载/不可达：保留原名（真实报错可诊断）
            }
            return null;
        }

        private String argsOnlyDesc(String desc) {
            int close = desc.indexOf(')');
            return close >= 0 ? desc.substring(0, close + 1) : desc;
        }
    }

    /** 字节级快扫：是否引用 net/minecraft/*（mojmap/官方）或 class_XXXX（intermediary）。 */
    static boolean referencesMinecraft(byte[] bytes) {
        return indexOf(bytes, NET_MC) >= 0 || indexOf(bytes, INTERMEDIARY) >= 0;
    }

    private static final byte[] NET_MC = "net/minecraft".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] INTERMEDIARY = "class_".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private static int indexOf(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    static boolean isLegacyProvided(String internalName) {
        for (String p : LEGACY_PROVIDED) {
            if (p.equals(internalName) || internalName.startsWith(p + "$")) {
                return true;
            }
        }
        return false;
    }

    // ================= 适配器生成（ASM 动态字节码） =================

    /**
     * 生成 nexus/translate/generated/NxAdapters：
     * 每条配方一个静态方法，接收旧版 receiver（Object），调用引擎桥
     * （参数/返回值对象图翻译），checkcast 回旧版期望类型后返回——
     * 调用方得到的返回值类型与旧版 desc 完全一致。
     */
    public synchronized byte[] adapterClassBytes() {
        if (adapterClassBytes != null) {
            return adapterClassBytes;
        }
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                "nexus/translate/generated/NxAdapters", null, "java/lang/Object", null);
        cw.visitSource("NxAdapters (generated by TranslationEngine)", null);
        for (Recipe r : RECIPES) {
            String retDesc = r.adapterDesc.substring(r.adapterDesc.indexOf(')') + 1);
            String retInternal = retDesc.startsWith("L") && retDesc.endsWith(";")
                    ? retDesc.substring(1, retDesc.length() - 1) : retDesc;
            org.objectweb.asm.MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    r.adapterMethod, r.adapterDesc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);                          // receiver
            mv.visitLdcInsn(org.objectweb.asm.Type.getObjectType(retInternal)); // 旧版返回类型 Class 常量
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/LegacyApiBridge",
                    r.engineMethod, "(Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;", false);
            mv.visitTypeInsn(Opcodes.CHECKCAST, retInternal);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(2, 1);
            mv.visitEnd();
        }
        org.objectweb.asm.MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        cw.visitEnd();
        adapterClassBytes = cw.toByteArray();
        return adapterClassBytes;
    }

    // ================= 会话 =================

    /** 单个隔离舱的翻译会话（mod 目标命名空间 + 统计）。 */
    public static final class TranslationSession {
        public final boolean active;
        public final String mode; // LEGACY_MOJMAP / FABRIC_RECIPE_ONLY / NONE
        private volatile IsolatedLoaderApi loader;
        final List<String> translations = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<String> unmapped = java.util.Collections.synchronizedList(new ArrayList<>());

        TranslationSession(boolean active, String mode, IsolatedLoaderApi loader) {
            this.active = active;
            this.mode = mode;
            this.loader = loader;
        }

        /** 构造后回填隔离加载器（buildLoader 先建会话再建加载器的顺序）。 */
        public void attachLoader(IsolatedLoaderApi loader) {
            this.loader = loader;
        }

        public IsolatedLoaderApi loader() {
            return loader;
        }

        /** V9.5-R2：会话附加的 Forge SRG 链（加载期成员名回退数据源；null = 不生效）。 */
        private volatile ForgeSrgRemapper srgChain;

        /** 构造后回填（NexusKernel srgEra 块在 jar 级重映射建链后挂载）。 */
        public void attachSrgChain(ForgeSrgRemapper srgChain) {
            this.srgChain = srgChain;
        }

        public ForgeSrgRemapper srgChain() {
            return srgChain;
        }

        void recordTranslation(String cls, String owner, String name, String desc) {
            translations.add(cls + " :: " + owner + "." + name + desc);
        }

        boolean recordRemap(String cls) {
            BehaviorProbe.record("nexus.translate.TranslationEngine.TranslationSession.recordRemap", "recordRemap(String)");
            return true;
        }

        void recordUnmapped(String what) {
            if (unmapped.size() < 256) {
                unmapped.add(what);
            }
        }

        public List<String> translations() {
            return new ArrayList<>(translations);
        }

        public List<String> unmappedRefs() {
            return new ArrayList<>(unmapped);
        }
    }

    /** 隔离加载器需要向引擎暴露的最小接口（避免引擎依赖具体加载器实现）。 */
    public interface IsolatedLoaderApi {
        ClassLoader asClassLoader();

        void defineGenerated(String internalName, byte[] bytes) throws Exception;
    }

    public TranslationSession newLegacySession(IsolatedLoaderApi loader) {
        return new TranslationSession(true, "LEGACY_MOJMAP", loader);
    }

    public TranslationSession newFabricSession(IsolatedLoaderApi loader) {
        // 真实状态诚实标注：fabric 会话经 TinyRemapperIntegration 完成 intermediary->official 预重映射；存活引用
        // （intermediary -> mojmap -> 宿主 obf，TinyV2 组合器）未激活，
        // intermediary 引用在运行时将抛出真实可诊断的 NoClassDefFoundError。
        return new TranslationSession(true, "FABRIC_CHAIN_TINYREMAPPER", loader);
    }

    public TranslationSession noOpSession() {
        return new TranslationSession(false, "NONE", null);
    }
}
