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
 *   [C] InterfaceKindFilter（SA-5.6）：[A] 链最上游的类头守卫——implements 表中
 *       重映射目标在宿主解析为 class/record 的接口（跨版 interface→record 形态变化，
 *       如 1.20.1 ArmorMaterial -> 1.21.1 final record csg）剔除并记
 *       [INTERFACE_KIND_CHANGE] 诊断，避免 JVM 定义期 ICCE 级联；见下方 [C] 节。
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

    // ================= [A2] ResourceLocation 构造器桥（R8-12） =================

    /** mod（mojmap）侧 ResourceLocation owner（internal 形态）。 */
    static final String RL_OWNER = "net/minecraft/resources/ResourceLocation";

    /**
     * R8-12（results/round_1/run.out:4392 逐行归档）：jei@1.21.1 ITE 根因 =
     * `mezz.jei.api.recipe.RecipeType.create` → `new ResourceLocation(String,String)`
     * 经 [B] NamespaceRemapper 译为 1.21.1 obf `akr.<init>(String,String)` 后
     * IllegalAccessError——1.20.5+ Mojang 把 ResourceLocation 构造器私有化 +
     * 静态工厂化（fromNamespaceAndPath/parse）；1.16.5(vk)/24w06a(ajh)/1.20.4(ahg)
     * 均公有构造器形态（jei 三宿主 NEXUS_LOADED 唯 1.21.1 IAE，个体差异面）。
     * 门控判据（映射驱动，不加载宿主类）：宿主官方映射含
     * `fromNamespaceAndPath(String,String)` 成员 = 1.20.5+ 工厂化形态铁证；
     * 旧形态宿主无此成员 → 门控关闭，零扰动（balm/waystones@1.21.1 同签名共害顺带覆盖）。
     */
    private volatile Boolean rlCtorBridgeArmed;

    /**
     * R9-9：宿主运行期 RL obf internal 名（如 1.21.1 "akr"）。srgEra（<1.20.2 Forge）
     * mod 经 remapForgeSrgForHost 预重映射后，bay 内字节码的 RL 引用已是宿主 obf
     * 形态（chaos2 R01 实证：jei 预重映射产物 `new akr`+`INVOKESPECIAL akr.<init>`，
     * R8-12 mojmap 形态桥零命中 → IAE 复发）。armed 时与 mojmap RL_OWNER 双形态匹配。
     */
    private volatile String rlHostObfOwner;
    private volatile byte[] rlHostObfOwnerBytes;

    /** 宿主是否为 RL 构造器私有形态（1.20.5+ 工厂化；懒判定一次性缓存；自验证面公开）。 */
    public boolean rlCtorBridgeNeeded() {
        Boolean armed = rlCtorBridgeArmed;
        if (armed == null) {
            String factory = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                    RL_OWNER.replace('/', '.'), "fromNamespaceAndPath",
                    "(Ljava/lang/String;Ljava/lang/String;)"));
            armed = factory != null;
            if (armed) {
                // R9-9：同步解析宿主 obf RL 名（先写字段再放行 armed，避免半初始化可见）
                rlHostObfOwner = hostMappings.obfInternal(RL_OWNER.replace('/', '.'));
                rlHostObfOwnerBytes = rlHostObfOwner == null ? null
                        : rlHostObfOwner.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                NexusLogger.info("RL-CTOR-BRIDGE armed: host ResourceLocation is 1.20.5+ "
                        + "private-ctor/factory form (fromNamespaceAndPath -> " + factory
                        + "; host obf RL=" + rlHostObfOwner + "); mod-side 'new "
                        + "ResourceLocation(...)' calls (mojmap form + srg-pre-remapped "
                        + "host-obf form) rewritten to NxAdapters factory bridge "
                        + "(R8-12 jei@1.21.1 ITE root cause; R9-9 obf-form gap)");
            }
            rlCtorBridgeArmed = armed;
        }
        return armed;
    }

    /** RL owner 双形态判定：mod mojmap 形态或（armed 宿主）srg 预重映射产物 obf 形态。 */
    private boolean isRlOwner(String owner) {
        if (RL_OWNER.equals(owner)) {
            return true;
        }
        String obf = rlHostObfOwner;
        return obf != null && obf.equals(owner);
    }

    /** R9-9：RL 引用快扫双形态门（mojmap 或宿主 obf 形态字节命中才付 ASM 预扫开销）。 */
    private boolean classMightUseRl(byte[] bytes) {
        if (referencesResourceLocation(bytes)) {
            return true;
        }
        byte[] obfBytes = rlHostObfOwnerBytes;
        return obfBytes != null && indexOf(bytes, obfBytes) >= 0;
    }

    /** 可桥的 RL 构造器形态 → NxAdapters 适配方法（仅 NEW 型构造调用可桥；super() 调用点不可桥，保持原样）。 */
    static final class RlCtorBridge {
        final String adapterName;
        final String adapterDesc;
        RlCtorBridge(String adapterName, String adapterDesc) {
            this.adapterName = adapterName;
            this.adapterDesc = adapterDesc;
        }
    }

    /** mod 形态 RL 构造器描述符 → 适配方法；不可桥形态返回 null。 */
    static RlCtorBridge rlCtorBridgeFor(String initDesc) {
        if ("(Ljava/lang/String;Ljava/lang/String;)V".equals(initDesc)) {
            return new RlCtorBridge("resourceLocationOf$0",
                    "(Ljava/lang/String;Ljava/lang/String;)" + "Lnet/minecraft/resources/ResourceLocation;");
        }
        if ("(Ljava/lang/String;)V".equals(initDesc)) {
            return new RlCtorBridge("resourceLocationParse$0",
                    "(Ljava/lang/String;)Lnet/minecraft/resources/ResourceLocation;");
        }
        return null;
    }

    /**
     * 类内 RL 构造调用形态预扫（门控开启时才付此开销）：
     * 收集全部 `RL.<init>` 描述符 + 校验每个 `NEW RL` 后紧跟 `DUP`（javac 构造调用
     * 恒定形态；非该形态 → 本类保守不桥，报真实可诊断错误）。仅当全部形态可桥
     * 且 NEW/DUP 配对成立时才返回可桥标记。
     */
    private boolean scanRlCtorCallsBridgeable(byte[] bytes) {
        boolean[] bridgeable = {true};
        try {
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        boolean expectDupAfterNewRl = false;

                        void sawCodeInstruction() {
                            // NEW RL 之后除紧随 DUP 外出现任何实际指令 → 配对破裂（保守不桥）
                            if (expectDupAfterNewRl) {
                                expectDupAfterNewRl = false;
                                bridgeable[0] = false;
                            }
                        }

                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            sawCodeInstruction();
                            if (opcode == Opcodes.NEW && isRlOwner(type)) {
                                expectDupAfterNewRl = true;
                            }
                        }

 @Override
                        public void visitInsn(int opcode) {
                            if (expectDupAfterNewRl) {
                                expectDupAfterNewRl = false;
                                if (opcode != Opcodes.DUP) {
                                    bridgeable[0] = false;
                                }
                            }
                        }

                        @Override
                        public void visitIntInsn(int opcode, int operand) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitVarInsn(int opcode, int var) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String name,
                                String desc) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String name,
                                String desc, boolean isInterface) {
                            sawCodeInstruction();
                            if (isRlOwner(owner) && "<init>".equals(name)
                                    && rlCtorBridgeFor(desc) == null) {
                                bridgeable[0] = false; // 不支持的构造器形态（如 (String[])）
                            }
                        }

                        @Override
                        public void visitJumpInsn(int opcode, org.objectweb.asm.Label label) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitLdcInsn(Object value) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String name, String desc,
                                org.objectweb.asm.Handle bsm, Object... bsmArgs) {
                            sawCodeInstruction();
                        }

                        @Override
                        public void visitMultiANewArrayInsn(String desc, int dims) {
                            sawCodeInstruction();
                        }
                    };
                }
            }, 0);
        } catch (Throwable t) {
            return false; // 预扫失败：保守不桥（保持原样，真实报错可诊断）
        }
        return bridgeable[0];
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
            // R8-12：宿主为 1.20.5+ RL 私有构造器形态时，先预扫本类——全部构造调用
            // 可桥且 NEW/DUP 配对成立才启用（否则本类保持原样，真实报错可诊断）。
            // 无 RL 引用的类字节级快扫直跳（零改写零 ASM 预扫开销）。
            boolean rlBridge = false;
            if (rlCtorBridgeNeeded() && classMightUseRl(bytes)) {
                rlBridge = scanRlCtorCallsBridgeable(bytes);
            }
            ClassReader reader = new ClassReader(bytes);
            nexus.load.LoaderAwareClassWriter writer = new nexus.load.LoaderAwareClassWriter(
                    reader, session.loader() == null ? null : session.loader().asClassLoader(),
                    ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            final boolean rlBridgeActive = rlBridge;
            int[] rlBridged = {0};
            ClassVisitor callRewriter = new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc, signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        // R8-12 RL 构造器桥状态（本方法内）：NEW 吞计数 + 刚吞 NEW 标记
                        int rlPendingNew = 0;
                        boolean rlJustNew = false;

                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            if (rlBridgeActive && opcode == Opcodes.NEW && isRlOwner(type)) {
                                // 吞 NEW：引用由工厂 INVOKESTATIC 产出（INVOKESPECIAL 处配对改写）
                                rlPendingNew++;
                                rlJustNew = true;
                                return;
                            }
                            rlJustNew = false;
                            super.visitTypeInsn(opcode, type);
                        }

                        @Override
                        public void visitInsn(int opcode) {
                            if (rlJustNew && opcode == Opcodes.DUP) {
                                // 吞紧随被吞 NEW 的 DUP（NEW+DUP+args+<init> 净栈效与工厂一致）
                                rlJustNew = false;
                                return;
                            }
                            rlJustNew = false;
                            super.visitInsn(opcode);
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String iname,
                                String idesc, boolean isInterface) {
                            if (rlBridgeActive && opcode == Opcodes.INVOKESPECIAL
                                    && rlPendingNew > 0 && isRlOwner(owner)
                                    && "<init>".equals(iname)) {
                                RlCtorBridge rlBridgeMethod = rlCtorBridgeFor(idesc);
                                if (rlBridgeMethod != null) {
                                    // new RL(args) → RL 工厂（宿主形态适配在引擎方法内反射完成）。
                                    // super() 调用点（rlPendingNew==0）不进入本分支，保持原样。
                                    rlPendingNew--;
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                            "nexus/translate/generated/NxAdapters",
                                            rlBridgeMethod.adapterName,
                                            rlBridgeMethod.adapterDesc, false);
                                    session.recordTranslation(className, owner, iname, idesc);
                                    rlBridged[0]++;
                                    touched[0] = true;
                                    return;
                                }
                            }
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
            };
            // SA-5.6：类头接口表形态守卫挂在本链最上游（零额外 ClassReader 解析——复用本
            // 预存的 reader/writer；见 InterfaceKindFilter）。剔除命中时 touched 置位，
            // 走下方同一 toByteArray 出口。
            int[] kindDropped = {0};
            reader.accept(new InterfaceKindFilter(callRewriter, className, session, touched,
                    kindDropped), 0);
            if (rlBridged[0] > 0) {
                NexusLogger.info("RL-CTOR-BRIDGE: " + className + " " + rlBridged[0]
                        + " 'new ResourceLocation(...)' call(s) rewritten to factory bridge");
            }
            if (touched[0]) {
                byte[] out = writer.toByteArray();
                NexusLogger.info("CallSiteRewriter: " + className
                        + (kindDropped[0] > 0 ? " interface-kind-change: " + kindDropped[0]
                                + " host-non-interface target(s) dropped from implements table"
                                : " legacy calls intercepted") + " -> "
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

    // ================= [C] INTERFACE_KIND_CHANGE（接口 → class/record 跨版形态适配） =================

    /**
     * SA-5.6（SA-4.4 REQUESTS #1 承接）：接口形态跨版变化的定义期守卫。
     *
     * 实证（Round 4 Botania@1.20.1 → 宿主 1.21.1）：
     * `vazkii.botania.api.BotaniaAPI$2 implements net.minecraft.world.item.ArmorMaterial`
     * （1.20.1 interface）经 [B] NamespaceRemapper 正确重映射为宿主 `csg`，但 1.21.1 的
     * `csg` 已是 `public final class csg extends java.lang.Record`——JVM 定义期抛
     * `IncompatibleClassChangeError: class BotaniaAPI$2 can not implement csg, because it
     * is not an interface`，再经 `BotaniaAPI.<clinit>`（`DUMMY_ARMOR_MATERIAL = new BotaniaAPI$2()`）
     * 级联成 `NoClassDefFoundError: BotaniaAPI$2` 的误报（Tier=`cwi` 仍为 interface，无此问题）。
     *
     * 策略（装载优先，语义如实标注）：
     * <ol>
     *   <li>类头接口表逐项按 {@link NamespaceRemapper#map} 求宿主目标名——与 [B] 重映射
     *       <b>完全同一映射函数</b>（mojmap → 宿主 obf；srgEra 预重映射产物 obf 形态原样）；</li>
     *   <li>仅对宿主命名空间目标（宿主 ProGuard 反向表内的 obf 名 / net.minecraft/* mojmap 名）
     *       做宿主形态探测——<b>纯字节级</b>读取类头 access/super（不定义、不链接、不初始化，
     *       与 LoaderAwareClassWriter / 热修复 #28 同一"绝不触发类定义"红线）：
     *       宿主加载器（bridge.hostLoader，权威解析面）→ 舱加载器（父链含内核桩）→
     *       NexusMixinService.lookupResourceAnywhere（R5-1 bundler 内层 jar 面）；结果按类名缓存；</li>
     *   <li>ACC_INTERFACE 置位 = 接口：保留（旧版宿主 / Tier 类恒接口面零扰动）；
     *       未置位 = class/record：从 implements 表剔除，记一行 {@code [INTERFACE_KIND_CHANGE]}
     *       诊断，不阻断加载；原实现方法退化为普通方法（接口语义在宿主不可实现——final record
     *       无法被任何类 implements，不存在"生成桥接内部类实现之"的字节码形态）；</li>
     *   <li>字节不可见（宿主缺类/资源面全 miss）= 保留原名（真实 NCDFE 可诊断）；主动面未命中时
     *       由 NexusClassLoader.defineThroughPipeline 的 ICCE 重试兜底（JVM 报文给出精确接口名）。</li>
     * </ol>
     * 非 mod 命名空间目标（mod 自带接口、库接口）不探测、不改动、零额外开销。
     * 过滤器挂在 [A] rewriteCalls 链最上游（复用既有 reader/writer，零额外类解析）；
     * [B] remapNamespace 的 referencesMinecraft 直通快路不影响本守卫。
     */
    final class InterfaceKindFilter extends ClassVisitor {
        private final String className;
        private final TranslationSession session;
        private final boolean[] touched;
        private final int[] kindDropped;

        InterfaceKindFilter(ClassVisitor downstream, String className,
                TranslationSession session, boolean[] touched, int[] kindDropped) {
            super(Opcodes.ASM9, downstream);
            this.className = className;
            this.session = session;
            this.touched = touched;
            this.kindDropped = kindDropped;
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                String superName, String[] interfaces) {
            if (interfaces == null || interfaces.length == 0) {
                super.visit(version, access, name, signature, superName, interfaces);
                return;
            }
            boolean candidate = false;
            for (String iface : interfaces) {
                if (isHostNamespaceTarget(iface)) {
                    candidate = true;
                    break;
                }
            }
            if (!candidate) {
                super.visit(version, access, name, signature, superName, interfaces);
                return;
            }
            NamespaceRemapper ns = new NamespaceRemapper(session);
            ClassLoader bayLoader = session.loader() == null ? null : session.loader().asClassLoader();
            List<String> kept = new ArrayList<>(interfaces.length);
            List<String> droppedTargets = new ArrayList<>();
            for (String iface : interfaces) {
                String target = ns.map(iface);
                HostClassForm form = isHostNamespaceTarget(target)
                        ? hostClassForm(target, bayLoader) : null;
                if (form != null && !form.isInterface) {
                    droppedTargets.add(target);
                    session.recordInterfaceKindChange(className, iface, target, form);
                    NexusLogger.warn("[INTERFACE_KIND_CHANGE] " + className + " 剔除 " + iface
                            + " -> " + target + " (宿主形态=" + form.label() + "; super="
                            + form.superName + "; via=" + form.via + ") implements 表剔除，"
                            + "装载不阻断（宿主该名非接口，跨版形态变化；原实现方法退化为普通方法）");
                    touched[0] = true;
                    kindDropped[0]++;
                    continue;
                }
                kept.add(iface);
            }
            String keptSignature = signature;
            if (!droppedTargets.isEmpty() && signature != null) {
                // 泛型 Signature 仍引用被剔除接口：JVM 不校验该属性，但反射
                // getGenericInterfaces 会解析出未实现的类型——保守丢弃（仅泛型元数据，擦除语义不变）。
                for (String gone : droppedTargets) {
                    if (signature.contains("L" + gone + ";")) {
                        keptSignature = null;
                        break;
                    }
                }
                if (keptSignature == null) {
                    NexusLogger.warn("[INTERFACE_KIND_CHANGE] " + className
                            + " Signature 属性引用已剔除接口，泛型元数据保守丢弃（擦除语义不变）");
                }
            }
            super.visit(version, access, name, keptSignature, superName,
                    kept.toArray(new String[0]));
        }
    }

    /** 宿主形态探测结果（类头 access/super；via = 命中的资源面）。 */
    static final class HostClassForm {
        final boolean isInterface;
        final boolean isRecord;
        final String superName;
        final String via;

        HostClassForm(int access, String superName, String via) {
            this.isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
            this.isRecord = (access & 0x10000 /* ACC_RECORD */) != 0
                    || "java/lang/Record".equals(superName);
            this.superName = superName;
            this.via = via;
        }

        /** 诊断标签：record 形态保持 "class/record"（grep 面 `宿主形态=class` 仍命中）。 */
        String label() {
            if (isInterface) {
                return "interface";
            }
            return isRecord ? "class/record" : "class";
        }
    }

    /** 宿主形态按类名缓存（宿主类形态在进程内恒定；FORM_UNKNOWN 哨兵 = 全资源面 miss）。 */
    private static final HostClassForm FORM_UNKNOWN = new HostClassForm(0, null, "unknown");
    private final Map<String, HostClassForm> hostFormCache = new ConcurrentHashMap<>();

    /** 目标是否属宿主命名空间（宿主 ProGuard 反向表 obf 名 / net.minecraft/* mojmap 名）。 */
    boolean isHostNamespaceTarget(String internalName) {
        return internalName != null && (internalName.startsWith("net/minecraft/")
                || hostMappings.obfToClass.containsKey(internalName));
    }

    /** 宿主形态（字节级，不定义类）；全资源面不可见返回 null（调用方保留原名）。 */
    HostClassForm hostClassForm(String internalName, ClassLoader bayLoader) {
        HostClassForm hit = hostFormCache.get(internalName);
        if (hit != null) {
            return hit == FORM_UNKNOWN ? null : hit;
        }
        HostClassForm resolved = null;
        // 权威面优先：舱运行期对宿主 obf 名的解析正是 Class.forName(name, false, bridge.hostLoader())
        resolved = readFormViaLoader(internalName, bridge.hostLoader(), "host-loader");
        if (resolved == null) {
            resolved = readFormViaLoader(internalName, bayLoader, "bay-loader-chain");
        }
        if (resolved == null) {
            // R5-1 同源面：bundler 宿主 server jar 的 META-INF/versions/<v>/*.jar 内层条目
            try (java.io.InputStream in = nexus.mixin.NexusMixinService.lookupResourceAnywhere(
                    internalName + ".class")) {
                if (in != null) {
                    resolved = readForm(in.readAllBytes(), "classpath-anywhere");
                }
            } catch (Throwable ignored) {
                // 资源面失败 = 不可见（保留原名，真实错误可诊断）
            }
        }
        hostFormCache.put(internalName, resolved == null ? FORM_UNKNOWN : resolved);
        return resolved;
    }

    private static HostClassForm readFormViaLoader(String internalName, ClassLoader loader,
            String via) {
        if (loader == null) {
            return null;
        }
        try {
            java.net.URL url = loader.getResource(internalName + ".class");
            if (url == null) {
                return null;
            }
            try (java.io.InputStream in = url.openStream()) {
                return readForm(in.readAllBytes(), via);
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HostClassForm readForm(byte[] classBytes, String via) {
        ClassReader header = new ClassReader(classBytes); // 仅解析常量池 + 类头，不触碰方法体
        return new HostClassForm(header.getAccess(), header.getSuperName(), via);
    }

    /**
     * 按精确内部名从类头接口表剔除（主动面未命中时的 JVM ICCE 兜底面；
     * NexusClassLoader.defineThroughPipeline 调用）。仅改类头——不重算帧（帧与接口表无耦合，
     * 与 FinalSuperclassBreaker 同策略），无命中返回 null（调用方保持原始失败）。
     */
    public static byte[] dropInterfaces(byte[] bytes, final java.util.Set<String> internalNames) {
        try {
            ClassReader reader = new ClassReader(bytes);
            boolean[] any = {false};
            ClassWriter writer = new ClassWriter(reader, 0);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public void visit(int version, int access, String name, String signature,
                        String superName, String[] interfaces) {
                    String[] kept = interfaces;
                    if (interfaces != null) {
                        List<String> list = new ArrayList<>(interfaces.length);
                        for (String iface : interfaces) {
                            if (internalNames.contains(iface)) {
                                any[0] = true;
                            } else {
                                list.add(iface);
                            }
                        }
                        kept = list.toArray(new String[0]);
                    }
                    String keptSignature = signature;
                    if (any[0] && signature != null) {
                        for (String gone : internalNames) {
                            if (signature.contains("L" + gone + ";")) {
                                keptSignature = null; // 同 InterfaceKindFilter：泛型元数据保守丢弃
                                break;
                            }
                        }
                    }
                    super.visit(version, access, name, keptSignature, superName, kept);
                }
            }, 0);
            return any[0] ? writer.toByteArray() : null;
        } catch (Throwable t) {
            NexusLogger.warn("InterfaceKindChange dropInterfaces failed: " + t);
            return null;
        }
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
            // R8-2（F 簇 carpet 根修）：桥接生成成员去重（同签名唯一桥）。桥接桩
            // （nexus-api.jar 下沉面）按各命名系统引用面生成——同一方法多形态共存
            // （obf 直名 / mojmap / SRG m_ / intermediary method_，如 MinecraftServer 的
            // H / getServerVersion / method_3827）。重映射（含双段 SRG 链跨版桥）逐
            // 形态译名后全部塌缩到同一宿主 obf 名+描述符 -> 同签名多方法 ->
            // defineClass ClassFormatError "Duplicate method name"（Round 3 实证：
            // MinecraftServer "H"；round_15 "a(GameProfile)Z"）。合法类文件本无同名
            // 同描述符双成员（JVMS 4.7 禁止），去重只救不改：首见桥保留，后见丢弃。
            ClassVisitor deduped = new BridgeMemberDedup(writer, className);
            org.objectweb.asm.commons.ClassRemapper remapper =
                    new org.objectweb.asm.commons.ClassRemapper(deduped, nsRemapper);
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

    /**
     * mojmap(目标版本) -> 宿主 obf 的 ASM Remapper（含方法/字段/层级回退）。
     * SA-2.10 起额外放行「obf owner + mojmap 成员名」形态（SA-1.5 REQUESTS #1 兑现）：
     * owner 已是宿主 obf（如 fof）而成员名残留 mojmap（如 init）时，经
     * {@link #resolveObfOwnerMojmapName} 反向归一 owner 后映射成员名（-> aT_），
     * 每符号一行 [TRANSLATE] 日志；未知直通、绝不抛异常。
     */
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
            // SA-2.10（SA-1.5 REQUESTS #1 兑现）：obf owner + mojmap 字段名放行（链序
            // ProGuard→SRG→Fabric→obf-owner-mojmap-name；见 resolveObfOwnerMojmapName）。
            String obfOwnerField = resolveObfOwnerMojmapName(owner, name, desc, true);
            if (obfOwnerField != null) {
                return obfOwnerField;
            }
            if (isObfOwner(owner)) {
                logTranslate(true, owner, name, desc, null, "miss");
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
            // SA-2.10（SA-1.5 REQUESTS #1 兑现）：obf owner + mojmap 成员名形态（NSME
            // 残余模式：mod 字节引用宿主 obf owner 如 fof 却保留 mojmap 成员名如 init）
            // 放行入链——isObfOwner 命中（宿主 ProGuard 反向表或 NexusIRemapper 反向表）
            // 才付解析开销，其余非 MC owner 保持既有零开销直通。
            if (!owner.startsWith("net/minecraft/") && !ForgeSrgRemapper.isSrgMemberName(name)
                    && !isIntermediaryName(name) && !isObfOwner(owner)) {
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
            // SA-2.10（SA-1.5 REQUESTS #1 兑现）：obf owner + mojmap 方法名放行（链序
            // ProGuard→walkHierarchy→SRG→Fabric→obf-owner-mojmap-name→recordUnmapped）。
            // NSME 残余模式：mod 字节引用宿主 obf owner（如 1.21.1 TitleScreen=fof）却
            // 保留 mojmap 成员名（如 init）——此前各链均 miss 直通 → 运行期 NSME；
            // 此处 unmap(owner) 得 mojmap owner，再映射得宿主 obf 成员名（如 aT_）。
            String obfOwnerMethod = resolveObfOwnerMojmapName(owner, name, desc, false);
            if (obfOwnerMethod != null) {
                return obfOwnerMethod;
            }
            if (isObfOwner(owner)) {
                logTranslate(false, owner, name, desc, null, "miss");
            }
            session.recordUnmapped(owner + "." + name);
            return name;
        }

        /**
         * SA-2.10（SA-1.5 REQUESTS #1 兑现）：obf owner + mojmap 成员名的加载期放行。
         * 解析序（任一命中即返回；全程 try-catch 绝不抛异常，未知直通保留真实诊断）：
         * <ol>
         *   <li>宿主 ProGuard 反向表：{@code obfToClass(owner)}（obf internal → mojmap
         *       FQCN）→ {@code memberToObf(mojmapOwner, name, args)}；方法额外经
         *       {@link #walkHierarchy} 沿宿主真实类层级回退（覆盖父类/父接口声明成员）；</li>
         *   <li>{@link NexusIRemapper} 双向表（未挂载即跳过）：{@code unmap(owner)} 得
         *       mojmap owner，再 {@code mapMethodName/mapFieldName(mojmapOwner, name, desc)}
         *       得宿主 obf 成员名；desc 含 obf 类型时先 {@code unmapDesc} 归一为 mojmap
         *       形态双试一次（tiny 表成员 desc 为 mojmap 形态）。</li>
         * </ol>
         * 命中/未解各记一行 {@code [TRANSLATE]} 日志（from→to，每符号一次，供 NSME
         * 报告工具解析）；构造器/{@code <clinit>} 与未知名不参与。
         */
        String resolveObfOwnerMojmapName(String owner, String name, String desc, boolean field) {
            try {
                if (owner == null || owner.isEmpty() || name == null || name.isEmpty()
                        || "<init>".equals(name) || "<clinit>".equals(name)) {
                    return null; // 构造器/类初始化器不参与成员改名（既有语义保持）
                }
                String argsOnly = field ? "" : argsOnlyDesc(desc);
                // 数据源 1：宿主 ProGuard 反向表（owner obf internal → mojmap FQCN）。
                String mojmapOwner = hostMappings.obfToClass.get(owner);
                if (mojmapOwner != null) {
                    String viaProguard = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                            mojmapOwner, name, argsOnly));
                    if (viaProguard != null && !viaProguard.equals(name)) {
                        logTranslate(field, owner, name, desc, viaProguard, "proguard");
                        return viaProguard;
                    }
                    if (!field) {
                        String walked = walkHierarchy(mojmapOwner, name, argsOnly,
                                new java.util.HashSet<>());
                        if (walked != null && !walked.equals(name)) {
                            logTranslate(field, owner, name, desc, walked, "proguard-hierarchy");
                            return walked;
                        }
                    }
                }
                // 数据源 2：NexusIRemapper（未挂载/非反向表内 owner → 未知直通）。
                NexusIRemapper remapper = NexusIRemapper.active();
                if (remapper == null) {
                    return null;
                }
                String moj = remapper.unmap(owner);
                if (moj == null || moj.equals(owner)) {
                    return null;
                }
                String[] descs;
                if (desc == null) {
                    descs = new String[] {null};
                } else {
                    String unmapped = remapper.unmapDesc(desc);
                    descs = unmapped.equals(desc) ? new String[] {desc}
                            : new String[] {desc, unmapped};
                }
                for (String d : descs) {
                    String to = field ? remapper.mapFieldName(moj, name, d)
                            : remapper.mapMethodName(moj, name, d);
                    if (to != null && !to.equals(name)) {
                        logTranslate(field, owner, name, desc, to, "iremapper");
                        return to;
                    }
                }
            } catch (Throwable ignored) {
                // 红线：放行链绝不抛异常，未知直通（真实 NSME 可诊断）
            }
            return null;
        }

        /** SA-2.10：owner 是否为已知宿主 obf 类名（ProGuard 反向表或 IRemapper 反向表）。 */
        private boolean isObfOwner(String owner) {
            try {
                if (owner == null || owner.isEmpty() || owner.startsWith("net/minecraft/")) {
                    return false;
                }
                if (hostMappings.obfToClass.containsKey(owner)) {
                    return true;
                }
                NexusIRemapper remapper = NexusIRemapper.active();
                return remapper != null && !owner.equals(remapper.unmap(owner));
            } catch (Throwable ignored) {
                return false;
            }
        }

        /** SA-2.10：[TRANSLATE] 日志去重集（每符号一行；有界防刷屏）。 */
        private static final java.util.Set<String> TRANSLATE_LOGGED =
                ConcurrentHashMap.newKeySet();

        /** SA-2.10：[TRANSLATE] 单行日志（from→to；to=null 记 MISS，供 NSME 报告工具消费）。 */
        private static void logTranslate(boolean field, String owner, String name,
                String desc, String to, String source) {
            try {
                if (to == null && ("<init>".equals(name) || "<clinit>".equals(name))) {
                    return; // 构造器/类初始化器不参与成员改名：有意跳过，非 MISS
                }
                String key = (field ? "F:" : "M:") + owner + "." + name + desc + "->" + to;
                if (TRANSLATE_LOGGED.size() >= 4096 || !TRANSLATE_LOGGED.add(key)) {
                    return;
                }
                String symbol = field ? owner + "." + name + ":" + desc
                        : owner + "." + name + (desc == null ? "" : desc);
                NexusLogger.info("[TRANSLATE] " + (field ? "FIELD " : "METHOD ") + symbol
                        + " -> " + (to == null ? "MISS" : to)
                        + " (obf-owner + mojmap-name passthrough, via=" + source + ")");
            } catch (Throwable ignored) {
                // 日志失败绝不影响放行
            }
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

    /**
     * R8-2 桥接生成成员去重（同签名唯一桥）：ClassRemapper 输出侧拦截。
     * 同名同描述符成员只保留首见（调用点解析按 name+desc 绑定，幸存桥服务
     * 全部别名调用面；桩成员体等价）。重复仅在重映射塌缩时产生——丢弃重复 =
     * 拒绝发射坏字节码，不改语义。字段同规（同族 "Duplicate field name" 面）。
     */
    static final class BridgeMemberDedup extends ClassVisitor {
        private final String className;
        private final java.util.Set<String> seenMethods = new java.util.HashSet<>();
        private final java.util.Set<String> seenFields = new java.util.HashSet<>();
        private final List<String> dropped = new ArrayList<>();

        BridgeMemberDedup(ClassVisitor downstream, String className) {
            super(Opcodes.ASM9, downstream);
            this.className = className;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc,
                String signature, String[] exceptions) {
            if (!seenMethods.add(name + desc)) {
                dropped.add(name + desc);
                return null; // 重复桥丢弃（首见已发射，调用面同键绑定幸存桥）
            }
            return super.visitMethod(access, name, desc, signature, exceptions);
        }

        @Override
        public org.objectweb.asm.FieldVisitor visitField(int access, String name,
                String desc, String signature, Object value) {
            if (!seenFields.add(name + desc)) {
                dropped.add(name + desc);
                return null;
            }
            return super.visitField(access, name, desc, signature, value);
        }

        @Override
        public void visitEnd() {
            if (!dropped.isEmpty()) {
                NexusLogger.info("BridgeDedup: " + className + " collapsed "
                        + dropped.size() + " duplicate bridge member(s) to unique "
                        + "signatures, first kept, e.g. " + dropped.get(0)
                        + " (multi-namespace alias forms collapsed by remap)");
            }
            super.visitEnd();
        }
    }

    /** 字节级快扫：是否引用 net/minecraft/*（mojmap/官方）或 class_XXXX（intermediary）。 */
    static boolean referencesMinecraft(byte[] bytes) {
        return indexOf(bytes, NET_MC) >= 0 || indexOf(bytes, INTERMEDIARY) >= 0;
    }

    private static final byte[] NET_MC = "net/minecraft".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] INTERMEDIARY = "class_".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    /** R8-12：RL 引用快扫（预扫/改写前的零成本门；无引用的类不付 ClassReader 预扫开销）。 */
    private static final byte[] RL_REF_BYTES =
            RL_OWNER.getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    static boolean referencesResourceLocation(byte[] bytes) {
        return indexOf(bytes, RL_REF_BYTES) >= 0;
    }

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
        // R8-12：RL 构造器桥适配方法（引擎方法反射适配宿主工厂/构造器形态后
        // checkcast 回 mod 期望类型；本类经 rewriteGenerated 走同一 [B] 重映射，
        // desc/checkcast 的 RL 与改写后调用点同步译为宿主 obf 形态）
        RlCtorBridge rlOf = rlCtorBridgeFor("(Ljava/lang/String;Ljava/lang/String;)V");
        RlCtorBridge rlParse = rlCtorBridgeFor("(Ljava/lang/String;)V");
        org.objectweb.asm.MethodVisitor mvOf = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                rlOf.adapterName, rlOf.adapterDesc, null, null);
        mvOf.visitCode();
        mvOf.visitVarInsn(Opcodes.ALOAD, 0);
        mvOf.visitVarInsn(Opcodes.ALOAD, 1);
        mvOf.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/LegacyApiBridge",
                "resourceLocationOf", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/Object;", false);
        mvOf.visitTypeInsn(Opcodes.CHECKCAST, "net/minecraft/resources/ResourceLocation");
        mvOf.visitInsn(Opcodes.ARETURN);
        mvOf.visitMaxs(2, 2);
        mvOf.visitEnd();
        org.objectweb.asm.MethodVisitor mvParse = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                rlParse.adapterName, rlParse.adapterDesc, null, null);
        mvParse.visitCode();
        mvParse.visitVarInsn(Opcodes.ALOAD, 0);
        mvParse.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/LegacyApiBridge",
                "resourceLocationParse", "(Ljava/lang/String;)Ljava/lang/Object;", false);
        mvParse.visitTypeInsn(Opcodes.CHECKCAST, "net/minecraft/resources/ResourceLocation");
        mvParse.visitInsn(Opcodes.ARETURN);
        mvParse.visitMaxs(1, 1);
        mvParse.visitEnd();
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
        /** SA-5.6：[INTERFACE_KIND_CHANGE] 台账（mod类 :: 原接口 -> 宿主目标 (形态)）。 */
        final List<String> kindChanges = java.util.Collections.synchronizedList(new ArrayList<>());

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

        /** SA-5.6：接口形态变化剔除台账（每 剔除项一行；上限防刷屏）。 */
        void recordInterfaceKindChange(String cls, String iface, String target, HostClassForm form) {
            if (kindChanges.size() < 256) {
                kindChanges.add(cls + " :: " + iface + " -> " + target + " (" + form.label()
                        + "; via=" + form.via + ")");
            }
        }

        /** SA-5.6：本会话（舱）全部接口形态变化剔除项（报告/自测断言面）。 */
        public List<String> interfaceKindChanges() {
            return new ArrayList<>(kindChanges);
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
