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
 *       来自官方 ProGuard 文件，SHA1 校验）。SA-7.7 起 mojmap 表 miss 的名字再走
 *       Spigot 类名链（Bukkit 插件按 Spigot 映射编译：RegistryBlockID/BlockPosition/
 *       BiomeBase… -> mojmap -> 宿主 obf；表 data/mappings/spigot_class_names.properties）。
 *       SA-8.10 起 Spigot 命名空间语境（会话置位或类级预扫命中 Spigot-only 名）：与 mojmap
 *       同名异指的 Spigot 名（Fluid=FluidState、MobEffect=MobEffectInstance）先于 mojmap 查
 *       语境冲突表 data/mappings/spigot_class_names_ctx.properties，desc/signature 内嵌类型
 *       与成员链 owner 归一同源切换（Dynmap IBlockData.u:()LFluid; -> dtc.u:()Lepe;）。
 *   [C] InterfaceKindFilter（SA-5.6）：[A] 链最上游的类头守卫——implements 表中
 *       重映射目标在宿主解析为 class/record 的接口（跨版 interface→record 形态变化，
 *       如 1.20.1 ArmorMaterial -> 1.21.1 final record csg）剔除并记
 *       [INTERFACE_KIND_CHANGE] 诊断，避免 JVM 定义期 ICCE 级联；见下方 [C] 节。
 *   [D] ValueConversionBridge（SA-6.1）：[C] 剔除接口后的值形态补全——mod 实现实例
 *       （如 BotaniaAPI$2）流向宿主 record 形态槽（putstatic/putfield/areturn/invoke
 *       实参）时，栈顶改写为 `INVOKESTATIC nexus/bridge/<X>Bridge.toRecord(Object)`
 *       + `CHECKCAST <宿主 record>`：桥按 per-type 配方反射读取 mod 实例的访问器
 *       （SRG/mojmap 名）构造真实宿主 record（规范构造器），见下方 [D] 节。
 *       SA-7.9 Holder 包装桥：宿主目标方法在配方位的真实形参是 Holder<record>（1.21.1
 *       ArmorItem.<init>(Holder<ArmorMaterial>,Type,Properties)）时，record 再经
 *       `<X>Bridge.toHolder(Object)` 包成 Holder（注册表 wrapAsHolder → Holder.direct）
 *       + `CHECKCAST <Holder>`，并把该调用的描述符改写为宿主真实描述符（只读宿主类字节判定）。
 * *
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
        // SA-7.7：Spigot 类名表与宿主映射文件同目录（data/mappings/spigot_class_names.properties），
        // 先记位置再 boot（懒加载面按此定位；-Dnexus.spigotClassNames 显式路径优先）。
        if (mappingsFile != null) {
            spigotClassNamesBeside = mappingsFile.toAbsolutePath().resolveSibling(SPIGOT_CLASS_NAMES_FILE);
            // SA-8.10：Spigot 语境冲突表（Fluid=FluidState 等同名异指条目）与主表同目录。
            spigotContextNamesBeside = mappingsFile.toAbsolutePath().resolveSibling(SPIGOT_CONTEXT_NAMES_FILE);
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
        // SA-8.10：Spigot 命名空间语境（会话显式置位 / 类级预扫命中 Spigot-only 名）——[A] 的 desc
        // 咨询面与 [B] 类名链对本类使用同一判定，两阶段的 Fluid->FluidState 等语境改写保持一致。
        boolean spigotCtx = session.spigotContext(className, bytes);
        byte[] afterCalls = rewriteCalls(className, bytes, session, spigotCtx);
        return remapNamespace(className, afterCalls, session, spigotCtx);
    }

    private byte[] rewriteCalls(String className, byte[] bytes, TranslationSession session,
            boolean spigotCtx) {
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
            // SA-6.1 [D]：宿主 record 形态槽值转换——仅当本宿主有已武装配方且本类字节快扫
            // 命中配方目标名（mojmap / 宿主 obf 双形态）时才付预扫（每方法 maxLocals，
            // 非末位 invoke 实参的暂存槽基址）与 ASM 改写开销；其余类零扰动。
            final Map<String, ArmedRecordRecipe> armedRecipes = armedRecordRecipes();
            final boolean valueBridgeActive = !armedRecipes.isEmpty()
                    && classMightUseRecordSink(bytes, armedRecipes);
            final Map<String, Integer> maxLocals = valueBridgeActive
                    ? scanMaxLocals(bytes) : Collections.<String, Integer>emptyMap();
            final int[] valueBridged = {0};
            final int[] valueStatic = {0};
            final int[] valueHolderWrapped = {0};
            final List<String> valueSkipped = new ArrayList<>();
            ClassVisitor callRewriter = new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc, signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        // R8-12 RL 构造器桥状态（本方法内）：NEW 吞计数 + 刚吞 NEW 标记
                        int rlPendingNew = 0;
                        boolean rlJustNew = false;
                        // SA-6.5：字段 desc 改写咨询用的 [B] 同款重映射器（懒建；仅泄漏 desc 才触发）
                        NamespaceRemapper fieldDescRemapper;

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

                        /**
                         * SA-6.5（SA-5.5 REQUESTS #1 承接）：字段指令 desc 翻译期改写。Dynmap
                         * {@code getstatic net/minecraft/world/level/block/Block.q:Lnet/minecraft/core/RegistryBlockID;}
                         * 经 [B] 标准重映射 owner→dfy、name q 直通，但 Spigot 类名 RegistryBlockID 不在
                         * classToObf 表内而原样泄漏 → 舱内 NSFE。此处先用 [B] 同款 NamespaceRemapper
                         * 预算「标准重映射后形态」：desc 仍含 MC 命名空间（= 标准重映射译不动的泄漏）
                         * 才咨询 SA-5.5 咨询面 {@code hostFieldDescOverride(mappedOwner, mappedName,
                         * mappedDesc)}；非 null → 仅换 desc 发出指令（owner/name 保持原形，仍由 [B]
                         * 做标准重映射；宿主 obf 形 desc 经 map() 直通幂等）。真实类型冲突/无法判定 →
                         * 咨询面 null → 原样直通保留真实诊断。红线：仅改 mod 字节（net/minecraft|
                         * com/mojang 类自身不碰）；全程吞异常。
                         */
                        @Override
                        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                            String emittedDesc = desc;
                            try {
                                if (desc != null && !className.startsWith("net/minecraft/")
                                        && !className.startsWith("com/mojang/")
                                        && (desc.contains("Lnet/minecraft/") || desc.contains("Lcom/mojang/"))) {
                                    if (fieldDescRemapper == null) {
                                        fieldDescRemapper = new NamespaceRemapper(session, spigotCtx);
                                    }
                                    String mappedDesc = fieldDescRemapper.mapDesc(desc);
                                    if (mappedDesc.contains("Lnet/minecraft/")
                                            || mappedDesc.contains("Lcom/mojang/")) {
                                        String mappedOwner = fieldDescRemapper.map(owner);
                                        String mappedName = fieldDescRemapper.mapFieldName(owner, name, desc);
                                        String hostDesc = nexus.translate.nsme.NsmeTopPatternResolver
                                                .hostFieldDescOverride(nexus.translate.nsme.NsmeTopPatternResolver
                                                        .HostContext.live(), mappedOwner, mappedName, mappedDesc);
                                        if (hostDesc != null) {
                                            emittedDesc = hostDesc;
                                            touched[0] = true;
                                            session.recordTranslation(className, owner, name,
                                                    desc + " -> " + hostDesc + " (desc-rewrite)");
                                            NexusLogger.info("[TRANSLATE] FIELD " + className + " :: "
                                                    + owner + "." + name + ":" + desc + " -> " + hostDesc
                                                    + " (desc-rewrite via hostFieldDescOverride; owner/name"
                                                    + " unchanged, [B] remaps them to " + mappedOwner + "."
                                                    + mappedName + ")");
                                        }
                                    }
                                }
                            } catch (Throwable ignored) {
                                emittedDesc = desc; // 咨询面失败即不改写（保留真实 NSFE 诊断）
                            }
                            super.visitFieldInsn(opcode, owner, name, emittedDesc);
                        }
                    };
                }
            };
            // SA-5.6：类头接口表形态守卫挂在本链最上游（零额外 ClassReader 解析——复用本
            // 预存的 reader/writer；见 InterfaceKindFilter）。剔除命中时 touched 置位，
            // 走下方同一 toByteArray 出口。
            int[] kindDropped = {0};
            // SA-6.1 [D]：值转换桥紧随 [C] 之后（仅 [C] 剔除接口的宿主 record 目标才有配方；
            // 接口形态宿主零武装零改写）。仅 valueBridgeActive 时插入 visitor。
            ClassVisitor valueBridge = valueBridgeActive
                    ? new ValueConversionBridge(callRewriter, className, session, touched,
                            armedRecipes, maxLocals, valueBridged, valueStatic, valueSkipped,
                            valueHolderWrapped)
                    : callRewriter;
            reader.accept(new InterfaceKindFilter(valueBridge, className, session, touched,
                    kindDropped, spigotCtx), 0);
            if (rlBridged[0] > 0) {
                NexusLogger.info("RL-CTOR-BRIDGE: " + className + " " + rlBridged[0]
                        + " 'new ResourceLocation(...)' call(s) rewritten to factory bridge");
            }
            if (valueBridged[0] > 0 || !valueSkipped.isEmpty()) {
                NexusLogger.info("[VALUE_CONVERSION] " + className + ": " + valueBridged[0]
                        + " host-record sink(s) rewritten to bridge toRecord(Object)"
                        + "; " + valueStatic[0] + " sink(s) statically already host-typed (no rewrite)"
                        + (valueHolderWrapped[0] > 0 ? "; " + valueHolderWrapped[0]
                                + " Holder<record>-form host sink(s) wrapped (toHolder + call desc rewritten)" : "")
                        + (valueSkipped.isEmpty() ? "" : "; kept original: " + valueSkipped));
            }
            if (touched[0]) {
                byte[] out = writer.toByteArray();
                NexusLogger.info("CallSiteRewriter: " + className
                        + (kindDropped[0] > 0 ? " interface-kind-change: " + kindDropped[0]
                                + " host-non-interface target(s) dropped from implements table"
                                : " legacy calls intercepted")
                        + (valueBridged[0] > 0 ? "; value-conversion: " + valueBridged[0]
                                + " host-record sink(s) bridged" : "")
                        + (valueHolderWrapped[0] > 0 ? "; holder-wrap: " + valueHolderWrapped[0]
                                + " Holder<record> sink(s)" : "") + " -> "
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
        /** SA-8.10：本类 Spigot 命名空间语境（与 [B] 同一判定，接口目标名解析同源）。 */
        private final boolean spigotCtx;

        InterfaceKindFilter(ClassVisitor downstream, String className,
                TranslationSession session, boolean[] touched, int[] kindDropped, boolean spigotCtx) {
            super(Opcodes.ASM9, downstream);
            this.className = className;
            this.session = session;
            this.touched = touched;
            this.kindDropped = kindDropped;
            this.spigotCtx = spigotCtx;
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
            NamespaceRemapper ns = new NamespaceRemapper(session, spigotCtx);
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
        HostClassBytes fetched = hostClassBytes(internalName, bayLoader);
        HostClassForm resolved = fetched == null ? null : readForm(fetched.bytes, fetched.via);
        hostFormCache.put(internalName, resolved == null ? FORM_UNKNOWN : resolved);
        return resolved;
    }

    /** 宿主类字节（资源面同序：host-loader → 舱父链 → classpath-anywhere）；via = 命中面。 */
    static final class HostClassBytes {
        final byte[] bytes;
        final String via;

        HostClassBytes(byte[] bytes, String via) {
            this.bytes = bytes;
            this.via = via;
        }
    }

    private HostClassBytes hostClassBytes(String internalName, ClassLoader bayLoader) {
        // 权威面优先：舱运行期对宿主 obf 名的解析正是 Class.forName(name, false, bridge.hostLoader())
        HostClassBytes fetched = readBytesViaLoader(internalName, bridge.hostLoader(), "host-loader");
        if (fetched == null) {
            fetched = readBytesViaLoader(internalName, bayLoader, "bay-loader-chain");
        }
        if (fetched == null) {
            // R5-1 同源面：bundler 宿主 server jar 的 META-INF/versions/<v>/*.jar 内层条目
            try (java.io.InputStream in = nexus.mixin.NexusMixinService.lookupResourceAnywhere(
                    internalName + ".class")) {
                if (in != null) {
                    fetched = new HostClassBytes(in.readAllBytes(), "classpath-anywhere");
                }
            } catch (Throwable ignored) {
                // 资源面失败 = 不可见（保留原名，真实错误可诊断）
            }
        }
        return fetched;
    }

    private static HostClassBytes readBytesViaLoader(String internalName, ClassLoader loader,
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
                return new HostClassBytes(in.readAllBytes(), via);
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HostClassForm readFormViaLoader(String internalName, ClassLoader loader,
            String via) {
        HostClassBytes fetched = readBytesViaLoader(internalName, loader, via);
        return fetched == null ? null : readForm(fetched.bytes, via);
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

    // ================= [D] VALUE_CONVERSION（接口 → record 跨版值转换桥，SA-6.1） =================

    /**
     * SA-6.1（SA-5.6 REQUESTS #1 承接）：[C] InterfaceKindFilter 把 implements 表里宿主形态为
     * record 的接口剔除后，JVM 定义期 ICCE 消失，但 mod 实现实例（如 Botania@1.20.1
     * {@code BotaniaAPI$2}）仍是"非 csg"类型——凡把它送入 csg 形态槽的字节码在该点
     * VerifyError（Round 4 实证：{@code BotaniaAPI.<clinit> @7 putstatic Lcsg;}，
     * "Type 'vazkii/botania/api/BotaniaAPI$2' is not assignable to 'csg'"）。final record
     * 无法被任何类 implements/extends，唯一有效形态是<b>值转换</b>：在槽前把栈顶改写为
     * {@code INVOKESTATIC nexus/bridge/<X>Bridge.toRecord(Ljava/lang/Object;)Ljava/lang/Object;}
     * + {@code CHECKCAST <宿主 record>}。
     *
     * <p>配方（{@link RecordRecipe}，per 宿主 record 类型；首条 ArmorMaterial 1.20.1→1.21.1）：
     * mod 实现实例的访问器（SRG 名优先、mojmap 名回退、jar 级重映射改名后的宿主 obf 访问器名
     * 再回退、最后名无关唯一签名匹配）→ 宿主 record 规范构造器的按位组件：
     * <ul>
     *   <li>{@code Map<Type,Integer> defense} ← 逐宿主 {@code ArmorItem$Type} 枚举常量调
     *       {@code m_7366_(Type)=getDefenseForType}（1.20.1 的 {@code m_266425_
     *       getDurabilityForType} 无 1.21.1 对应组件——耐久已迁入 ArmorItem.Type，丢弃）；</li>
     *   <li>{@code int enchantmentValue} ← {@code m_6646_}；{@code float toughness} ← {@code m_6651_}；
     *       {@code float knockbackResistance} ← {@code m_6649_}；</li>
     *   <li>{@code Holder<SoundEvent> equipSound} ← {@code m_7344_} + 注册表 {@code wrapAsHolder}
     *       （宿主注册表不可初始化时回退 {@code Holder.direct}）；</li>
     *   <li>{@code Supplier<Ingredient> repairIngredient} ← 惰性委托 {@code m_6230_}；</li>
     *   <li>{@code List<Layer> layers} ← {@code m_6082_=getName()} → {@code new Layer(RL)}（1.20.1
     *       材质纹理路径 {@code minecraft:textures/models/armor/<name>_layer_N.png} 与 1.21.1
     *       {@code Layer(assetName)} 的解析路径同形；name 含 ':' 时按 RL 拆分）。</li>
     * </ul>
     *
     * <p>武装判据（静态、每进程一次、不定义宿主类）：配方目标经 ProGuard / NexusIRemapper 链解析
     * 为宿主名 → 宿主字节形态为 record（接口形态 = 旧版宿主，配方休眠零扰动；非 record class
     * 无法按规范构造器构造 → 不武装）→ 宿主类字节内规范构造器描述符 + 组件字段类型与配方逐位
     * 一致；任一失败 → {@code [VALUE_CONVERSION] recipe X NOT ARMED} 诊断，槽保持原指令
     * （真实 VerifyError 可诊断，不阻断）。
     *
     * <p>槽改写面（{@link ValueConversionBridge}，仅 [C] 之后、仅本类字节快扫命中目标名的类）：
     * putstatic / putfield 的字段类型、areturn 的方法返回类型、invoke/invokedynamic 实参类型
     * （末位实参 = 栈顶直接转换；非末位实参 = 其上实参暂存新局部槽 → 转换 → 原序回载，局部基址
     * 取自预扫 maxLocals）。栈顶若已由 GETFIELD/GETSTATIC/CHECKCAST/INVOKE 返回等静态给出宿主
     * record 类型（如 {@code getstatic DUMMY_ARMOR_MATERIAL; areturn}），不计改写（运行期桥对
     * 已是宿主 record 的值亦原样透传）。接收者形态（invokeinterface csg.xxx 的对象）与
     * checkcast 不在本节范围（需要 invoke→invokevirtual 形态改写，见 REQUESTS）。
     *
     * <p>运行期（{@link #recordValue}，由舱内生成桥调用）：null / 已是宿主 record → 原样；
     * 否则构造；失败 → ERROR（每 mod 类一次）+ 返回 null（槽为 null，使用点真实 NPE 可诊断；
     * 装载不阻断——与 SA-5.6 EVALUATION(c) "零值 record" 不同：失败不伪造零值语义）。
     * 红线：只改 mod 字节；宿主类只读字节头 / 反射调用公有构造器与访问器，不做任何 ASM 改写。
     *
     * <p>SA-7.9 Holder 包装桥（SA-6.1 REQUESTS #2 承接）：值转换后的 record 送入的宿主槽若
     * 实际是 {@code Holder<record>} 形态（1.21.1 {@code ArmorItem.<init>(Holder<ArmorMaterial>,
     * ArmorItem$Type, Item$Properties)}；mod 侧 1.20.1 为 {@code (ArmorMaterial, Type, Properties)}），
     * 仅转换 record 仍在<b>执行期</b> NSME（{@code csf.<init>(Lcsg;...)} 在宿主不存在）。判定
     * （{@link #hostHolderFormDesc}，静态、只读宿主类字节、按 owner.name.desc 缓存）：宿主类中
     * 同名同参个数方法——非配方位与 mod 实参映射到宿主后的类型逐位一致、配方位为
     * {@code L<Holder 宿主名>;} 的唯一候选 = Holder 形态（宿主存在与 mod 描述符完全一致的方法
     * → 无需包装；零命中 / 多义 → 保持原指令，真实 NSME 可诊断）。命中时栈顶在 toRecord +
     * checkcast record 之后追加 {@code INVOKESTATIC <X>Bridge.toHolder(Object)} + {@code CHECKCAST <Holder>}，
     * 并把该调用指令的描述符改写为宿主真实描述符（已是宿主 record 的静态栈顶——如
     * {@code getstatic DUMMY_ARMOR_MATERIAL} 再流入 ArmorItem.<init>——同样需包装，不计入"静态已是
     * 宿主类型"跳过）。运行期（{@link #recordHolder}）：已是 Holder → 原样；否则 record →
     * {@code BuiltInRegistries.<registryField>.wrapAsHolder(record)}（vanilla 语义：已注册 → intrusive
     * Reference，否则 Holder.direct）→ 不可用时 {@code Holder.direct} 回退。mod→mod 调用（owner 为
     * mod 类，宿主无此类字节）永远不命中：mod 侧槽仍为 record 本体。红线同上：不碰 net/minecraft 字节。
     */
    static final String VC_DEFENSE_MAP = "defense-map";
    static final String VC_INT = "int";
    static final String VC_FLOAT = "float";
    static final String VC_HOLDER_SOUND = "holder-sound";
    static final String VC_SUPPLIER_INGREDIENT = "supplier-ingredient";
    static final String VC_LAYERS = "layers";

    static final String ARMOR_MATERIAL_MOJMAP = "net/minecraft/world/item/ArmorMaterial";
    static final String ARMOR_MATERIAL_BRIDGE = "nexus/bridge/ArmorMaterialBridge";
    /** SA-7.9：Holder / Registry / BuiltInRegistries 的 mojmap internal（映射链解析面，斜杠形态）。 */
    static final String HOLDER_MOJMAP = "net/minecraft/core/Holder";
    static final String REGISTRY_MOJMAP = "net/minecraft/core/Registry";
    static final String BUILT_IN_REGISTRIES_MOJMAP = "net/minecraft/core/registries/BuiltInRegistries";
    /** 同上的点号 FQCN 形态（HostBridge.mcClass / mcMethod / ProguardMappings.memberKey 的 owner 键形态）。 */
    static final String HOLDER_FQCN = HOLDER_MOJMAP.replace('/', '.');
    static final String REGISTRY_FQCN = REGISTRY_MOJMAP.replace('/', '.');
    static final String BUILT_IN_REGISTRIES_FQCN = BUILT_IN_REGISTRIES_MOJMAP.replace('/', '.');

    /** 宿主 record 的一个组件 ← mod 实现实例的一个访问器（SRG / mojmap / 宿主 obf 名三形态）。 */
    static final class RecordComponentRecipe {
        final String mojmapName;
        /** 期望组件类型（mojmap 描述符；net/minecraft 类型经映射链解析为宿主形态）。 */
        final String mojmapTypeDesc;
        final String kind;
        final String srgAccessor;
        final String mojmapAccessor;
        /** 宿主 record 同组件访问器的 mojmap 名（jar 级重映射可能把 mod 访问器改成其宿主 obf 名）。 */
        final String hostMojmapAccessor;

        RecordComponentRecipe(String mojmapName, String mojmapTypeDesc, String kind,
                String srgAccessor, String mojmapAccessor, String hostMojmapAccessor) {
            this.mojmapName = mojmapName;
            this.mojmapTypeDesc = mojmapTypeDesc;
            this.kind = kind;
            this.srgAccessor = srgAccessor;
            this.mojmapAccessor = mojmapAccessor;
            this.hostMojmapAccessor = hostMojmapAccessor;
        }
    }

    /** 值转换配方：被剔除接口（mojmap internal）→ 宿主 record 的构造配方 + 舱内桥类名。 */
    static final class RecordRecipe {
        final String id;
        final String legacyInterface;
        final String bridgeInternal;
        /** SA-7.9：该值在 BuiltInRegistries 中的注册表字段 mojmap 名（Holder 包装的 wrapAsHolder 面；null = 仅 Holder.direct）。 */
        final String registryField;
        final List<RecordComponentRecipe> components;

        RecordRecipe(String id, String legacyInterface, String bridgeInternal,
                String registryField, List<RecordComponentRecipe> components) {
            this.id = id;
            this.legacyInterface = legacyInterface;
            this.bridgeInternal = bridgeInternal;
            this.registryField = registryField;
            this.components = components;
        }
    }

    static RecordRecipe armorMaterialRecipe() {
        return new RecordRecipe("ArmorMaterial", ARMOR_MATERIAL_MOJMAP, ARMOR_MATERIAL_BRIDGE,
                "ARMOR_MATERIAL", Arrays.asList(
                        new RecordComponentRecipe("defense", "Ljava/util/Map;", VC_DEFENSE_MAP,
                                "m_7366_", "getDefenseForType", "getDefense"),
                        new RecordComponentRecipe("enchantmentValue", "I", VC_INT,
                                "m_6646_", "getEnchantmentValue", "b"),
                        new RecordComponentRecipe("equipSound", "Lnet/minecraft/core/Holder;",
                                VC_HOLDER_SOUND, "m_7344_", "getEquipSound", "c"),
                        new RecordComponentRecipe("repairIngredient", "Ljava/util/function/Supplier;",
                                VC_SUPPLIER_INGREDIENT, "m_6230_", "getRepairIngredient", "d"),
                        new RecordComponentRecipe("layers", "Ljava/util/List;", VC_LAYERS,
                                "m_6082_", "getName", "e"),
                        new RecordComponentRecipe("toughness", "F", VC_FLOAT,
                                "m_6651_", "getToughness", "f"),
                        new RecordComponentRecipe("knockbackResistance", "F", VC_FLOAT,
                                "m_6649_", "getKnockbackResistance", "g")));
    }

    /** 配方注册表（与 RECIPES 同形态；首条 ArmorMaterial）。 */
    static final List<RecordRecipe> RECORD_RECIPES =
            Collections.singletonList(armorMaterialRecipe());

    /** 已对当前宿主武装的配方（键 = 宿主 record internal 名；运行期缓存反射产物）。 */
    static final class ArmedRecordRecipe {
        final RecordRecipe recipe;
        final String hostTarget;
        final String canonicalCtorDesc;
        final byte[] mojmapBytes;
        final byte[] hostTargetBytes;
        private volatile byte[] bridgeBytes;
        private volatile Class<?> recordClass;
        private volatile java.lang.reflect.Constructor<?> constructor;

        ArmedRecordRecipe(RecordRecipe recipe, String hostTarget, String canonicalCtorDesc) {
            this.recipe = recipe;
            this.hostTarget = hostTarget;
            this.canonicalCtorDesc = canonicalCtorDesc;
            this.mojmapBytes = recipe.legacyInterface
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            this.hostTargetBytes = hostTarget
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        }

        Class<?> recordClass(TranslationEngine engine) throws ClassNotFoundException {
            Class<?> c = recordClass;
            if (c == null) {
                c = Class.forName(hostTarget.replace('/', '.'), false, engine.bridge.hostLoader());
                recordClass = c;
            }
            return c;
        }

        java.lang.reflect.Constructor<?> canonicalConstructor(Class<?> recordClass) {
            java.lang.reflect.Constructor<?> c = constructor;
            if (c == null) {
                int n = recipe.components.size();
                for (java.lang.reflect.Constructor<?> k : recordClass.getDeclaredConstructors()) {
                    if (k.getParameterCount() == n) {
                        c = k;
                        break;
                    }
                }
                if (c == null) {
                    throw new IllegalStateException("canonical constructor with " + n
                            + " parameters not found on host record " + recordClass.getName());
                }
                c.setAccessible(true);
                constructor = c;
            }
            return c;
        }

        /**
         * 舱内桥类字节：{@code public static Object toRecord(Object) → TranslationEngine.recordValue(id, o)}
         * + SA-7.9 {@code public static Object toHolder(Object) → TranslationEngine.recordHolder(id, o)}
         * （record → Holder；两方法同住一个桥类，valueBridgesDefined 幂等面不变）。
         */
        byte[] bridgeBytes() {
            byte[] b = bridgeBytes;
            if (b != null) {
                return b;
            }
            org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(Opcodes.V1_8,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_FINAL,
                    recipe.bridgeInternal, null, "java/lang/Object", null);
            cw.visitSource(recipe.id + "Bridge (generated by TranslationEngine [D] VALUE_CONVERSION)",
                    null);
            org.objectweb.asm.MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "toRecord",
                    "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
            mv.visitCode();
            mv.visitLdcInsn(recipe.id);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/TranslationEngine",
                    "recordValue", "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;", false);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(2, 1);
            mv.visitEnd();
            org.objectweb.asm.MethodVisitor hv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "toHolder",
                    "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
            hv.visitCode();
            hv.visitLdcInsn(recipe.id);
            hv.visitVarInsn(Opcodes.ALOAD, 0);
            hv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/TranslationEngine",
                    "recordHolder", "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;", false);
            hv.visitInsn(Opcodes.ARETURN);
            hv.visitMaxs(2, 1);
            hv.visitEnd();
            org.objectweb.asm.MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE,
                    "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();
            cw.visitEnd();
            b = cw.toByteArray();
            bridgeBytes = b;
            return b;
        }
    }

    /** 宿主 record 类字节形态：规范构造器描述符 + 字段类型表 + 组件数（不定义、不链接）。 */
    static final class HostRecordShape {
        String canonicalCtorDesc;
        int componentCount;
        final Map<String, String> fields = new HashMap<>();
    }

    private final Map<String, HostRecordShape> hostRecordShapeCache = new ConcurrentHashMap<>();
    private volatile Map<String, ArmedRecordRecipe> armedRecordRecipes;

    /** mojmap internal → 宿主 internal（ProGuard 优先 → NexusIRemapper 链；均 miss 返回 null）。 */
    String resolveHostTypeName(String mojmapInternal) {
        if (mojmapInternal == null) {
            return null;
        }
        if (!mojmapInternal.startsWith("net/minecraft/")
                && !mojmapInternal.startsWith("com/mojang/")) {
            return mojmapInternal; // 平台/库类型：宿主同名
        }
        String obf = hostMappings.obfInternal(mojmapInternal.replace('/', '.'));
        if (obf != null) {
            return obf;
        }
        NexusIRemapper remapper = NexusIRemapper.active();
        if (remapper != null) {
            try {
                String mapped = remapper.map(mojmapInternal);
                if (mapped != null && !mapped.equals(mojmapInternal)) {
                    return mapped.replace('.', '/');
                }
            } catch (Throwable ignored) {
                // 链失败 = 不可解析（配方不武装，真实错误可诊断）
            }
        }
        return null;
    }

    /** 单类型描述符（I / F / Lx;）→ 宿主形态；对象类型不可解析返回 null。 */
    String resolveHostTypeDesc(String typeDesc) {
        if (typeDesc == null || typeDesc.isEmpty()) {
            return null;
        }
        if (typeDesc.charAt(0) != 'L') {
            return typeDesc;
        }
        if (typeDesc.charAt(typeDesc.length() - 1) != ';') {
            return null;
        }
        String host = resolveHostTypeName(typeDesc.substring(1, typeDesc.length() - 1));
        return host == null ? null : "L" + host + ";";
    }

    /**
     * 对当前宿主武装配方（每进程一次）：目标可解析 → 宿主字节形态为 record → 规范构造器
     * 描述符与组件字段类型逐位匹配。接口形态宿主（旧版）= 配方休眠零扰动；其余失败 =
     * NOT ARMED 诊断 + 槽保持原指令。
     */
    Map<String, ArmedRecordRecipe> armedRecordRecipes() {
        Map<String, ArmedRecordRecipe> armed = armedRecordRecipes;
        if (armed != null) {
            return armed;
        }
        synchronized (this) {
            if (this.armedRecordRecipes != null) {
                return this.armedRecordRecipes;
            }
            Map<String, ArmedRecordRecipe> out = new HashMap<>();
            for (RecordRecipe recipe : RECORD_RECIPES) {
                String target = resolveHostTypeName(recipe.legacyInterface);
                String reason = null;
                HostClassForm form = null;
                HostRecordShape shape = null;
                if (target == null) {
                    reason = "host type for " + recipe.legacyInterface
                            + " unresolvable via ProGuard/NexusIRemapper";
                } else {
                    form = hostClassForm(target, null);
                    if (form == null) {
                        reason = "host class bytes of " + target
                                + " not visible on any resource face";
                    } else if (form.isInterface) {
                        NexusLogger.info("[VALUE_CONVERSION] recipe " + recipe.id
                                + " dormant: host form of " + recipe.legacyInterface + " -> "
                                + target + " is an interface (legacy shape; zero perturbation)");
                        continue;
                    } else if (!form.isRecord) {
                        reason = "host form of " + target
                                + " is a non-record class (no canonical constructor recipe)";
                    } else {
                        shape = hostRecordShape(target);
                        if (shape == null || shape.canonicalCtorDesc == null) {
                            reason = "host record " + target
                                    + " canonical constructor not found in class bytes";
                        }
                    }
                }
                StringBuilder expected = new StringBuilder("(");
                if (reason == null) {
                    String ownerDot = recipe.legacyInterface.replace('/', '.');
                    for (RecordComponentRecipe c : recipe.components) {
                        String hostDesc = resolveHostTypeDesc(c.mojmapTypeDesc);
                        if (hostDesc == null) {
                            reason = "component " + c.mojmapName + " type " + c.mojmapTypeDesc
                                    + " unresolvable on host";
                            break;
                        }
                        expected.append(hostDesc);
                        String obfField = hostMappings.memberToObf.get(
                                ProguardMappings.memberKey(ownerDot, c.mojmapName, ""));
                        if (obfField != null) {
                            String actual = shape.fields.get(obfField);
                            if (actual == null) {
                                reason = "component field " + obfField + " (" + c.mojmapName
                                        + ") missing on host record " + target;
                                break;
                            }
                            if (!actual.equals(hostDesc)) {
                                reason = "component " + c.mojmapName + " type mismatch: host "
                                        + obfField + ":" + actual + " vs recipe " + hostDesc;
                                break;
                            }
                        }
                    }
                    if (reason == null) {
                        expected.append(")V");
                        if (!expected.toString().equals(shape.canonicalCtorDesc)) {
                            reason = "canonical constructor mismatch: host "
                                    + shape.canonicalCtorDesc + " vs recipe " + expected;
                        }
                    }
                }
                if (reason != null) {
                    NexusLogger.warn("[VALUE_CONVERSION] recipe " + recipe.id + " NOT ARMED for "
                            + "host " + hostVersion + ": " + reason + " — " + recipe.legacyInterface
                            + "-typed sinks kept original (slot VerifyError stays real and "
                            + "diagnosable; load not blocked)");
                    continue;
                }
                ArmedRecordRecipe armedRecipe = new ArmedRecordRecipe(recipe, target,
                        expected.toString());
                out.put(target, armedRecipe);
                NexusLogger.info("[VALUE_CONVERSION] recipe " + recipe.id + " ARMED for host "
                        + hostVersion + ": " + recipe.legacyInterface + " -> record " + target
                        + " (canonical ctor " + expected + "); mod-instance sinks putstatic/"
                        + "putfield/areturn/invoke-args -> " + recipe.bridgeInternal
                        + ".toRecord(Object) + checkcast " + target);
            }
            armedRecordRecipes = Collections.unmodifiableMap(out);
            return armedRecordRecipes;
        }
    }

    /** 已武装配方摘要（id -> 宿主 record），自测/报告断言面。 */
    public List<String> valueConversionRecipes() {
        List<String> out = new ArrayList<>();
        for (ArmedRecordRecipe r : armedRecordRecipes().values()) {
            out.add(r.recipe.id + " -> " + r.hostTarget.replace('/', '.') + " " + r.canonicalCtorDesc);
        }
        Collections.sort(out);
        return out;
    }

    private HostRecordShape hostRecordShape(String internalName) {
        HostRecordShape hit = hostRecordShapeCache.get(internalName);
        if (hit != null) {
            return hit;
        }
        HostRecordShape shape = new HostRecordShape();
        HostClassBytes fetched = hostClassBytes(internalName, null);
        if (fetched != null) {
            try {
                final List<String> ctors = new ArrayList<>();
                new ClassReader(fetched.bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.RecordComponentVisitor visitRecordComponent(
                            String name, String descriptor, String signature) {
                        shape.componentCount++;
                        return null;
                    }

                    @Override
                    public org.objectweb.asm.FieldVisitor visitField(int access, String name,
                            String descriptor, String signature, Object value) {
                        shape.fields.put(name, descriptor);
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor,
                            String signature, String[] exceptions) {
                        if ("<init>".equals(name)) {
                            ctors.add(descriptor);
                        }
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                for (String d : ctors) {
                    if (org.objectweb.asm.Type.getArgumentTypes(d).length == shape.componentCount) {
                        shape.canonicalCtorDesc = d;
                    }
                }
            } catch (Throwable ignored) {
                // 解析失败 = 形态未知（配方不武装）
            }
        }
        hostRecordShapeCache.put(internalName, shape);
        return shape;
    }

    /** 字节快扫：本类是否引用任一已武装配方的目标名（mojmap 形态或宿主 obf 形态）。 */
    private static boolean classMightUseRecordSink(byte[] bytes,
            Map<String, ArmedRecordRecipe> armed) {
        for (ArmedRecordRecipe r : armed.values()) {
            if (indexOf(bytes, r.mojmapBytes) >= 0 || indexOf(bytes, r.hostTargetBytes) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** 预扫：每方法（name+desc）的 maxLocals（非末位 invoke 实参暂存槽基址；无 code 方法无条目）。 */
    private static Map<String, Integer> scanMaxLocals(byte[] bytes) {
        final Map<String, Integer> out = new HashMap<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                final String key = name + descriptor;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMaxs(int maxStack, int maxLocals) {
                        out.put(key, maxLocals);
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return out;
    }

    /** 对象描述符 → internal 名（非对象类型返回 null）。 */
    private static String objectTypeName(String desc) {
        if (desc == null || desc.length() < 3 || desc.charAt(0) != 'L'
                || desc.charAt(desc.length() - 1) != ';') {
            return null;
        }
        return desc.substring(1, desc.length() - 1);
    }

    // ---- [D] SA-7.9 Holder 包装桥：Holder<record> 形态宿主槽的静态判定 ----

    /** owner.name.desc → 宿主真实描述符（"" = 已判定无需/不可包装；见 hostHolderFormDesc）。 */
    private final Map<String, String> holderFormDescCache = new ConcurrentHashMap<>();
    private static final String HOLDER_UNRESOLVED = "";
    private volatile String holderHostCache;

    /** Holder 的宿主 internal 名（1.21.1 = jm）；不可解析返回 null（每进程解析一次）。 */
    String holderHost() {
        String h = holderHostCache;
        if (h == null) {
            h = resolveHostTypeName(HOLDER_MOJMAP);
            holderHostCache = h == null ? HOLDER_UNRESOLVED : h;
            return h;
        }
        return HOLDER_UNRESOLVED.equals(h) ? null : h;
    }

    /**
     * 调用 owner → 宿主 internal 名：已是宿主 obf（ProGuard 反向表命中，jar 级预重映射形态如
     * csf）原样；mojmap 形态经映射链；mod / 平台类（宿主无此类）返回 null = 永不命中 Holder 形态。
     */
    String hostOwnerName(String owner) {
        if (owner == null) {
            return null;
        }
        if (hostMappings.obfToClass.containsKey(owner)) {
            return owner;
        }
        if (!owner.startsWith("net/minecraft/") && !owner.startsWith("com/mojang/")) {
            return null;
        }
        return resolveHostTypeName(owner);
    }

    /**
     * SA-7.9：调用点的宿主 Holder 形态判定（只读宿主类字节，不定义不链接；按 owner.name.desc 缓存）。
     * mod 实参在 {@code recipeArg[i]} 位为 record 本体、宿主同名同参个数方法在该位为
     * {@code L<Holder 宿主名>;}（其余位与 mod 实参映射到宿主后的类型逐位一致）→ 返回该宿主方法的
     * 真实描述符（调用指令改写用）。宿主存在与 mod 描述符完全一致的方法 → null（无需包装）；
     * 零命中 / 多义 / 宿主类不可见 / Holder 不可解析 → null（保持原指令，真实 NSME 可诊断）。
     */
    String hostHolderFormDesc(String owner, String name, String idesc, boolean[] recipeArg) {
        if (owner == null || name == null) {
            return null;
        }
        String key = owner + "." + name + idesc;
        String hit = holderFormDescCache.get(key);
        if (hit != null) {
            return hit.isEmpty() ? null : hit;
        }
        String resolved = resolveHolderFormDesc(owner, name, idesc, recipeArg);
        holderFormDescCache.put(key, resolved == null ? HOLDER_UNRESOLVED : resolved);
        return resolved;
    }

    private String resolveHolderFormDesc(String owner, String name, String idesc, boolean[] recipeArg) {
        try {
            String holderHost = holderHost();
            String hostOwner = hostOwnerName(owner);
            if (holderHost == null || hostOwner == null) {
                return null;
            }
            HostClassBytes hostBytes = hostClassBytes(hostOwner, null);
            if (hostBytes == null) {
                return null;
            }
            final org.objectweb.asm.Type[] args = org.objectweb.asm.Type.getArgumentTypes(idesc);
            final String[] expected = new String[args.length];
            for (int i = 0; i < args.length; i++) {
                expected[i] = resolveHostTypeDesc(args[i].getDescriptor());
                if (expected[i] == null) {
                    return null; // 某实参类型宿主不可解析：无法逐位比对（保守）
                }
            }
            final String holderDesc = "L" + holderHost + ";";
            final String[] matched = {null};
            final int[] exact = {0};
            final int[] holderForm = {0};
            new ClassReader(hostBytes.bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    if (!name.equals(mname)) {
                        return null;
                    }
                    org.objectweb.asm.Type[] hargs = org.objectweb.asm.Type.getArgumentTypes(mdesc);
                    if (hargs.length != args.length) {
                        return null;
                    }
                    boolean same = true;
                    boolean holderShape = true;
                    for (int i = 0; i < hargs.length; i++) {
                        String actual = hargs[i].getDescriptor();
                        if (i < recipeArg.length && recipeArg[i]) {
                            if (!holderDesc.equals(actual)) {
                                holderShape = false;
                            }
                            if (!expected[i].equals(actual)) {
                                same = false;
                            }
                        } else if (!expected[i].equals(actual)) {
                            same = false;
                            holderShape = false;
                        }
                    }
                    if (same) {
                        exact[0]++;
                    } else if (holderShape) {
                        holderForm[0]++;
                        matched[0] = mdesc;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (exact[0] > 0) {
                return null; // 宿主仍有 mod 形态方法：原调用正确，无需包装
            }
            if (holderForm[0] == 1) {
                return matched[0];
            }
            if (holderForm[0] > 1) {
                NexusLogger.info("[VALUE_CONVERSION] holder-wrap: " + owner + "." + name + idesc
                        + " ambiguous (" + holderForm[0] + " Holder-form candidates on host "
                        + hostOwner + "); call site kept original");
            }
            return null;
        } catch (Throwable t) {
            return null; // 判定失败 = 不改写（保持真实 NSME 可诊断）
        }
    }

    private static int storeOp(org.objectweb.asm.Type t) {
        switch (t.getSort()) {
            case org.objectweb.asm.Type.LONG:
                return Opcodes.LSTORE;
            case org.objectweb.asm.Type.DOUBLE:
                return Opcodes.DSTORE;
            case org.objectweb.asm.Type.FLOAT:
                return Opcodes.FSTORE;
            case org.objectweb.asm.Type.ARRAY:
            case org.objectweb.asm.Type.OBJECT:
                return Opcodes.ASTORE;
            default:
                return Opcodes.ISTORE;
        }
    }

    private static int loadOp(org.objectweb.asm.Type t) {
        switch (t.getSort()) {
            case org.objectweb.asm.Type.LONG:
                return Opcodes.LLOAD;
            case org.objectweb.asm.Type.DOUBLE:
                return Opcodes.DLOAD;
            case org.objectweb.asm.Type.FLOAT:
                return Opcodes.FLOAD;
            case org.objectweb.asm.Type.ARRAY:
            case org.objectweb.asm.Type.OBJECT:
                return Opcodes.ALOAD;
            default:
                return Opcodes.ILOAD;
        }
    }

    /** 会话内首次使用某配方桥：生成桥类并 defineGenerated 进舱；失败返回 false（调用方保持原指令）。 */
    private boolean defineRecordBridge(ArmedRecordRecipe r, TranslationSession session) {
        if (session.valueBridgesDefined.contains(r.recipe.bridgeInternal)) {
            return true;
        }
        try {
            if (session.loader() == null) {
                NexusLogger.warn("[VALUE_CONVERSION] bridge " + r.recipe.bridgeInternal
                        + " not definable: session has no isolated loader; sinks kept original");
                return false;
            }
            session.loader().defineGenerated(r.recipe.bridgeInternal, r.bridgeBytes());
            session.valueBridgesDefined.add(r.recipe.bridgeInternal);
            NexusLogger.info("[VALUE_CONVERSION] bridge class " + r.recipe.bridgeInternal
                    + " defined in bay (toRecord(Object) -> TranslationEngine.recordValue(\""
                    + r.recipe.id + "\", o) -> " + r.hostTarget.replace('/', '.') + ")");
            return true;
        } catch (Throwable t) {
            NexusLogger.warn("[VALUE_CONVERSION] bridge class " + r.recipe.bridgeInternal
                    + " could not be defined in bay: " + t + " — sinks kept original");
            return false;
        }
    }

    /**
     * [D] 槽改写 visitor（挂在 InterfaceKindFilter 之后、callRewriter 之前；复用同一
     * reader/writer，COMPUTE_FRAMES/MAXS 重算吸收插入指令与新局部槽）。
     */
    final class ValueConversionBridge extends ClassVisitor {
        private final String className;
        private final TranslationSession session;
        private final boolean[] touched;
        private final Map<String, ArmedRecordRecipe> armed;
        private final Map<String, Integer> maxLocals;
        private final int[] bridged;
        private final int[] staticallyTyped;
        private final List<String> skipped;
        /** SA-7.9：Holder<record> 形态宿主槽改写计数（toHolder + desc 改写）。 */
        private final int[] holderWrapped;
        private final Map<String, Boolean> bridgeReady = new HashMap<>();

        ValueConversionBridge(ClassVisitor downstream, String className,
                TranslationSession session, boolean[] touched,
                Map<String, ArmedRecordRecipe> armed, Map<String, Integer> maxLocals,
                int[] bridged, int[] staticallyTyped, List<String> skipped, int[] holderWrapped) {
            super(Opcodes.ASM9, downstream);
            this.className = className;
            this.session = session;
            this.touched = touched;
            this.armed = armed;
            this.maxLocals = maxLocals;
            this.bridged = bridged;
            this.staticallyTyped = staticallyTyped;
            this.skipped = skipped;
            this.holderWrapped = holderWrapped;
        }

        /** 槽声明类型（internal 名：mod mojmap 形态或宿主 obf 形态）→ 已武装配方。 */
        private ArmedRecordRecipe recipeForTypeName(String typeName) {
            if (typeName == null) {
                return null;
            }
            ArmedRecordRecipe hit = armed.get(typeName);
            if (hit != null) {
                return hit;
            }
            if (typeName.startsWith("net/minecraft/") || typeName.startsWith("com/mojang/")) {
                return armed.get(resolveHostTypeName(typeName));
            }
            return null;
        }

        private ArmedRecordRecipe recipeForTypeDesc(String desc) {
            return recipeForTypeName(objectTypeName(desc));
        }

        @Override
        public MethodVisitor visitMethod(final int access, final String mname,
                final String mdesc, String signature, String[] exceptions) {
            MethodVisitor parent = super.visitMethod(access, mname, mdesc, signature, exceptions);
            return new MethodVisitor(Opcodes.ASM9, parent) {
                /** 上一条产值指令留给栈顶的静态对象类型（internal 名；null = 未知）。 */
                private String lastProducedType;
                private final boolean noCode =
                        (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0;
                private int tmpBase = -1;

                /** 新局部槽基址：max(预扫 maxLocals, 显式实参槽数)。 */
                private int tempBase() {
                    if (tmpBase < 0) {
                        Integer scanned = maxLocals.get(mname + mdesc);
                        int argSlots = (access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
                        for (org.objectweb.asm.Type t
                                : org.objectweb.asm.Type.getArgumentTypes(mdesc)) {
                            argSlots += t.getSize();
                        }
                        tmpBase = Math.max(scanned == null ? 0 : scanned, argSlots);
                    }
                    return tmpBase;
                }

                private boolean ensureBridge(ArmedRecordRecipe r) {
                    Boolean ready = bridgeReady.get(r.recipe.bridgeInternal);
                    if (ready == null) {
                        ready = defineRecordBridge(r, session);
                        bridgeReady.put(r.recipe.bridgeInternal, ready);
                    }
                    return ready;
                }

                /** 栈顶 mod 实例 → 宿主 record（桥 + checkcast），在下游指令之前发出。 */
                private void convertTop(ArmedRecordRecipe r) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, r.recipe.bridgeInternal,
                            "toRecord", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
                    super.visitTypeInsn(Opcodes.CHECKCAST, r.hostTarget);
                }

                /** SA-7.9：栈顶宿主 record → Holder（桥 toHolder + checkcast Holder 宿主名）。 */
                private void wrapTop(ArmedRecordRecipe r, String holderHost) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, r.recipe.bridgeInternal,
                            "toHolder", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
                    super.visitTypeInsn(Opcodes.CHECKCAST, holderHost);
                }

                private void noteBridged(String what, ArmedRecordRecipe r, String holderHost) {
                    bridged[0]++;
                    touched[0] = true;
                    session.recordValueConversion(className + " :: " + mname + mdesc + " "
                            + what + " -> " + r.recipe.bridgeInternal + ".toRecord + checkcast "
                            + r.hostTarget + (holderHost == null ? ""
                                    : " + toHolder + checkcast " + holderHost + " [holder-wrap]"));
                    if (holderHost != null) {
                        holderWrapped[0]++;
                        session.recordValueHolderWrap();
                    }
                }

                /**
                 * 栈顶槽处理：静态已是宿主类型且无需 Holder 包装 → 跳过；桥不可定义 → 保持原指令；
                 * 否则转换（SA-7.9：holderHost 非 null = 宿主槽为 Holder<record> 形态，record 之后再
                 * toHolder 包装——静态已是宿主 record 的栈顶也必须包装，不跳过）。
                 */
                private boolean atSink(String what, ArmedRecordRecipe r, String holderHost) {
                    boolean staticallyHost = r.hostTarget.equals(lastProducedType);
                    if (staticallyHost && holderHost == null) {
                        staticallyTyped[0]++;
                        return true;
                    }
                    if (!ensureBridge(r)) {
                        skipped.add(what + " (bridge class not definable in bay"
                                + (holderHost == null ? "" : "; holder-wrap AND desc rewrite withheld") + ")");
                        return false;
                    }
                    if (!staticallyHost) {
                        convertTop(r);
                    }
                    if (holderHost != null) {
                        wrapTop(r, holderHost);
                    }
                    noteBridged(what, r, holderHost);
                    return true;
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                    if (!noCode && (opcode == Opcodes.PUTSTATIC || opcode == Opcodes.PUTFIELD)) {
                        ArmedRecordRecipe r = recipeForTypeDesc(desc);
                        if (r != null) {
                            atSink((opcode == Opcodes.PUTSTATIC ? "putstatic " : "putfield ")
                                    + owner + "." + name + desc, r, null);
                        }
                    }
                    lastProducedType = (opcode == Opcodes.GETFIELD
                            || opcode == Opcodes.GETSTATIC) ? objectTypeName(desc) : null;
                    super.visitFieldInsn(opcode, owner, name, desc);
                }

                @Override
                public void visitInsn(int opcode) {
                    if (!noCode && opcode == Opcodes.ARETURN) {
                        ArmedRecordRecipe r = recipeForTypeDesc(
                                org.objectweb.asm.Type.getReturnType(mdesc).getDescriptor());
                        if (r != null) {
                            atSink("areturn", r, null);
                        }
                    }
                    lastProducedType = null;
                    super.visitInsn(opcode);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    lastProducedType = opcode == Opcodes.CHECKCAST ? type : null;
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String iname,
                        String idesc, boolean isInterface) {
                    if (!noCode) {
                        // SA-7.9：宿主 Holder<record> 形态调用点返回宿主真实描述符（否则 null = 原 desc）
                        String rewritten = convertCallArgs(owner, iname, idesc,
                                "invoke " + owner + "." + iname + idesc);
                        if (rewritten != null) {
                            idesc = rewritten;
                        }
                    }
                    lastProducedType = objectTypeName(
                            org.objectweb.asm.Type.getReturnType(idesc).getDescriptor());
                    super.visitMethodInsn(opcode, owner, iname, idesc, isInterface);
                }

                @Override
                public void visitInvokeDynamicInsn(String name, String idesc,
                        org.objectweb.asm.Handle bsm, Object... bsmArgs) {
                    if (!noCode) {
                        convertCallArgs(null, name, idesc, "invokedynamic " + name + idesc);
                    }
                    lastProducedType = objectTypeName(
                            org.objectweb.asm.Type.getReturnType(idesc).getDescriptor());
                    super.visitInvokeDynamicInsn(name, idesc, bsm, bsmArgs);
                }

                /**
                 * 调用实参中的宿主 record 形态值：末位实参 = 栈顶直接转换；非末位实参 = 其上
                 * 实参自顶向下暂存到新局部槽 → 转换 → 原序回载。自末向前逐个处理，使暂存只触及
                 * 当前实参之上的值。
                 *
                 * <p>SA-7.9：先判定宿主目标方法在配方位是否为 Holder<record> 形态（{@link #hostHolderFormDesc}，
                 * 仅 owner 为宿主类时有意义）；命中 → 每个配方位实参转换后再 toHolder 包装，并返回宿主
                 * 真实描述符供调用指令改写（桥不可定义时包装与 desc 改写一并放弃——desc 与栈值类型
                 * 必须一致，否则 VerifyError）。返回 null = 调用指令保持原描述符。
                 */
                private String convertCallArgs(String owner, String iname, String idesc, String what) {
                    org.objectweb.asm.Type[] args =
                            org.objectweb.asm.Type.getArgumentTypes(idesc);
                    int n = args.length;
                    ArmedRecordRecipe[] perArg = new ArmedRecordRecipe[n];
                    boolean[] recipeArg = new boolean[n];
                    boolean any = false;
                    ArmedRecordRecipe anyRecipe = null;
                    for (int i = 0; i < n; i++) {
                        perArg[i] = recipeForTypeDesc(args[i].getDescriptor());
                        if (perArg[i] != null) {
                            recipeArg[i] = true;
                            any = true;
                            if (anyRecipe == null) {
                                anyRecipe = perArg[i];
                            }
                        }
                    }
                    if (!any) {
                        return null;
                    }
                    String hostDesc = hostHolderFormDesc(owner, iname, idesc, recipeArg);
                    String holderHost = null;
                    if (hostDesc != null) {
                        holderHost = holderHost();
                        if (holderHost == null) {
                            hostDesc = null;
                        } else {
                            // 全部配方位共用同一桥类：桥不可定义 → 包装与 desc 改写一并放弃
                            for (ArmedRecordRecipe r : perArg) {
                                if (r != null && !ensureBridge(r)) {
                                    skipped.add(what + " (holder-wrap: bridge class not definable in bay;"
                                            + " desc rewrite withheld)");
                                    hostDesc = null;
                                    holderHost = null;
                                    break;
                                }
                            }
                        }
                    }
                    for (int i = n - 1; i >= 0; i--) {
                        ArmedRecordRecipe r = perArg[i];
                        if (r == null) {
                            continue;
                        }
                        String label = what + " arg[" + i + "/" + n + "]";
                        if (i == n - 1) {
                            atSink(label, r, holderHost);
                            continue;
                        }
                        if (!ensureBridge(r)) {
                            skipped.add(label + " (bridge class not definable in bay)");
                            continue;
                        }
                        int base = tempBase();
                        int[] slots = new int[n];
                        int slot = base;
                        for (int j = i + 1; j < n; j++) {
                            slots[j] = slot;
                            slot += args[j].getSize();
                        }
                        for (int j = n - 1; j > i; j--) {
                            super.visitVarInsn(storeOp(args[j]), slots[j]);
                        }
                        convertTop(r);
                        if (holderHost != null) {
                            wrapTop(r, holderHost);
                        }
                        for (int j = i + 1; j < n; j++) {
                            super.visitVarInsn(loadOp(args[j]), slots[j]);
                        }
                        noteBridged(label, r, holderHost);
                    }
                    if (holderHost != null) {
                        StringBuilder positions = new StringBuilder();
                        for (int i = 0; i < n; i++) {
                            if (perArg[i] != null) {
                                positions.append(positions.length() == 0 ? "" : ",").append("arg[").append(i)
                                        .append('/').append(n).append("]");
                            }
                        }
                        NexusLogger.info("[VALUE_CONVERSION] holder-wrap " + className + " :: " + mname + mdesc
                                + " " + what + " " + positions + " host sink form Holder<"
                                + anyRecipe.hostTarget + ">=L" + holderHost + "; (host has no record-typed"
                                + " overload); -> desc rewritten to " + hostDesc + " + "
                                + anyRecipe.recipe.bridgeInternal + ".toHolder + checkcast " + holderHost);
                    }
                    return hostDesc;
                }

                // 其余产值/分支指令：栈顶静态类型未知（保守），不参与"静态已是宿主类型"跳过
                @Override
                public void visitVarInsn(int opcode, int var) {
                    lastProducedType = null;
                    super.visitVarInsn(opcode, var);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    lastProducedType = null;
                    super.visitLdcInsn(value);
                }

                @Override
                public void visitIntInsn(int opcode, int operand) {
                    lastProducedType = null;
                    super.visitIntInsn(opcode, operand);
                }

                @Override
                public void visitJumpInsn(int opcode, org.objectweb.asm.Label label) {
                    lastProducedType = null;
                    super.visitJumpInsn(opcode, label);
                }

                @Override
                public void visitLabel(org.objectweb.asm.Label label) {
                    lastProducedType = null; // 分支目标：前一产值不可信
                    super.visitLabel(label);
                }

                @Override
                public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
                    lastProducedType = null;
                    super.visitMultiANewArrayInsn(descriptor, numDimensions);
                }
            };
        }
    }

    // ---- [D] 运行期值转换（舱内生成桥 → TranslationEngine.recordValue） ----

    private static final java.util.Set<String> VC_RUNTIME_LOGGED =
            ConcurrentHashMap.newKeySet();

    /**
     * [D] 运行期值转换入口（舱内 {@code nexus/bridge/<X>Bridge.toRecord(Object)} 调用；
     * 内核命名空间静态方法，按配方 id 分派）。null / 已是宿主 record → 原样；失败 → ERROR
     * （每 mod 类一次）+ null（槽为 null，使用点真实 NPE 可诊断；装载不阻断）。
     */
    public static Object recordValue(String recipeId, Object modInstance) {
        BehaviorProbe.record("nexus.translate.TranslationEngine.recordValue",
                "recordValue(String,Object)");
        TranslationEngine engine = instance;
        if (engine == null) {
            return modInstance; // 引擎不在（理论不可达：改写只在引擎会话内发生）
        }
        return engine.convertToRecord(recipeId, modInstance);
    }

    Object convertToRecord(String recipeId, Object modInstance) {
        ArmedRecordRecipe r = null;
        for (ArmedRecordRecipe candidate : armedRecordRecipes().values()) {
            if (candidate.recipe.id.equals(recipeId)) {
                r = candidate;
                break;
            }
        }
        if (r == null) {
            logRuntimeOnce(VC_FATAL, "recipe " + recipeId + " not armed", null);
            return null;
        }
        if (modInstance == null) {
            return null;
        }
        try {
            Class<?> recordClass = r.recordClass(this);
            if (recordClass.isInstance(modInstance)) {
                return modInstance; // 已是宿主 record（如 getstatic 槽再流出）：原样透传
            }
            List<RecordComponentRecipe> comps = r.recipe.components;
            Object[] args = new Object[comps.size()];
            for (int i = 0; i < args.length; i++) {
                RecordComponentRecipe c = comps.get(i);
                try {
                    args[i] = buildComponent(r, comps.get(i), modInstance);
                } catch (Throwable componentFailure) {
                    // 单组件失败不拖垮整条记录（装载优先，语义如实标注）：该组件取中性值，
                    // 其余组件保持 mod 真实值；WARN 指名组件与首因（如跨版 API 形态变化）。
                    args[i] = neutralComponent(c.kind);
                    logRuntimeOnce(VC_COMPONENT, "component " + c.mojmapName + " of "
                            + modInstance.getClass().getName() + " -> " + r.hostTarget.replace('/', '.'),
                            componentFailure);
                }
            }
            Object record = r.canonicalConstructor(recordClass).newInstance(args);
            NexusLogger.info("[VALUE_CONVERSION] converted mod instance "
                    + modInstance.getClass().getName() + " -> host record "
                    + recordClass.getName() + " = " + record);
            return record;
        } catch (Throwable t) {
            logRuntimeOnce(VC_FATAL, modInstance.getClass().getName() + " -> "
                    + r.hostTarget.replace('/', '.'), t);
            return null;
        }
    }

    /** 组件中性值（单组件访问器失败时的占位；语义如实标注，不伪装成 mod 真实值）。 */
    private static Object neutralComponent(String kind) {
        switch (kind) {
            case VC_DEFENSE_MAP:
                return new HashMap<>();
            case VC_INT:
                return Integer.valueOf(0);
            case VC_FLOAT:
                return Float.valueOf(0F);
            case VC_LAYERS:
                return new ArrayList<>();
            default:
                return null; // Holder / Supplier：null（使用点真实 NPE 可诊断）
        }
    }

    // ---- [D] SA-7.9 运行期 Holder 包装（舱内生成桥 toHolder → TranslationEngine.recordHolder） ----

    private ArmedRecordRecipe armedRecipe(String recipeId) {
        for (ArmedRecordRecipe candidate : armedRecordRecipes().values()) {
            if (candidate.recipe.id.equals(recipeId)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * [D] SA-7.9 Holder<record> 形态宿主槽的运行期入口（舱内 {@code <X>Bridge.toHolder(Object)} 调用；
     * 内核命名空间静态方法，按配方 id 分派）。已是 Holder → 原样；否则 mod 实例 / 宿主 record →
     * record（{@link #convertToRecord}）→ {@code Holder<record>}。失败 → ERROR（每 mod 类一次）+ null
     * （槽为 null，使用点真实 NPE 可诊断；装载不阻断）。
     */
    public static Object recordHolder(String recipeId, Object value) {
        BehaviorProbe.record("nexus.translate.TranslationEngine.recordHolder",
                "recordHolder(String,Object)");
        TranslationEngine engine = instance;
        if (engine == null) {
            return value; // 引擎不在（理论不可达：改写只在引擎会话内发生）
        }
        return engine.convertToHolder(recipeId, value);
    }

    Object convertToHolder(String recipeId, Object value) {
        ArmedRecordRecipe r = armedRecipe(recipeId);
        if (r == null) {
            logRuntimeOnce(VC_FATAL, "recipe " + recipeId + " not armed (holder wrap)", null);
            return null;
        }
        if (value == null) {
            return null;
        }
        try {
            Class<?> holderClass = hostClass(HOLDER_MOJMAP);
            if (holderClass.isInstance(value)) {
                return value; // 已是 Holder（如 getstatic 已包装字段再流出）：原样透传
            }
            Object record = convertToRecord(recipeId, value);
            if (record == null) {
                return null; // 转换失败已记 ERROR；不伪造空 Holder
            }
            Object wrapped = wrapAsHolder(r.recipe.registryField, record);
            if (VC_WRAP_LOGGED.add(record.getClass().getName() + "<-" + value.getClass().getName())) {
                NexusLogger.info("[VALUE_CONVERSION] wrapped host record " + record.getClass().getName()
                        + " -> Holder " + holderClass.getName() + " = " + wrapped
                        + " (recipe " + recipeId + "; value arrived as " + value.getClass().getName()
                        + "; registry " + r.recipe.registryField + ".wrapAsHolder, Holder.direct fallback)");
            }
            return wrapped;
        } catch (Throwable t) {
            logRuntimeOnce(VC_FATAL, "holder wrap of " + value.getClass().getName() + " -> "
                    + r.hostTarget.replace('/', '.'), t);
            return null;
        }
    }

    /** 运行期包装诊断（每 mod 类一次）。 */
    private static final java.util.Set<String> VC_WRAP_LOGGED = ConcurrentHashMap.newKeySet();

    /** 运行期诊断级别：整条转换失败（ERROR，槽为 null）/ 单组件中性化 / defense 单类型省略（WARN）。 */
    static final String VC_FATAL = "fatal";
    static final String VC_COMPONENT = "component";
    static final String VC_TYPE = "type";

    /** 运行期诊断（每 key 一次；见 VC_* 级别常量）。 */
    private static void logRuntimeOnce(String kind, String key, Throwable t) {
        try {
            // 反射调用包装层剥壳：首因（NoSuchFieldError / IllegalAccess 等）才是可诊断面
            Throwable cause = t;
            while (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (VC_RUNTIME_LOGGED.size() >= 256 || !VC_RUNTIME_LOGGED.add(key)) {
                return;
            }
            boolean fatal = VC_FATAL.equals(kind);
            String line = "[VALUE_CONVERSION] runtime conversion "
                    + (fatal ? "FAILED for " : VC_COMPONENT.equals(kind)
                            ? "component degraded for " : "defense type omitted for ")
                    + key + (fatal
                            ? "; slot becomes null (real NPE at use site; load not blocked)"
                            : VC_COMPONENT.equals(kind)
                                    ? "; that component set to neutral value, other components keep mod values"
                                    : "; host getDefense(type) is 0 for it (vanilla getOrDefault semantics)")
                    + (cause == null ? "" : " :: " + cause);
            if (fatal) {
                NexusLogger.error(line, cause);
            } else {
                NexusLogger.warn(line);
            }
        } catch (Throwable ignored) {
            // 日志失败不影响值路径
        }
    }

    private Class<?> hostClass(String mojmapInternal) throws ClassNotFoundException {
        String host = resolveHostTypeName(mojmapInternal);
        if (host == null) {
            throw new ClassNotFoundException("host type unresolvable: " + mojmapInternal);
        }
        return Class.forName(host.replace('/', '.'), false, bridge.hostLoader());
    }

    /**
     * mod 实现实例的访问器解析：SRG 名 → mojmap 名 → 宿主同组件访问器 obf 名（jar 级重映射
     * 改名情形）→ 名无关唯一签名匹配（多个同签名候选 = 歧义，拒绝猜测）。
     */
    private Method accessor(Class<?> modClass, RecordComponentRecipe c, Class<?>... params)
            throws NoSuchMethodException {
        List<String> names = new ArrayList<>();
        names.add(c.srgAccessor);
        names.add(c.mojmapAccessor);
        // 宿主 record 同组件访问器的 obf 名（按名 + 空实参 / (Type) 实参键两试；jar 级重映射
        // 可能把 mod 访问器改成该名）
        for (String argsKey : new String[] {"()", "(net.minecraft.world.item.ArmorItem$Type)"}) {
            String n = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                    ARMOR_MATERIAL_MOJMAP.replace('/', '.'), c.hostMojmapAccessor, argsKey));
            if (n != null && !names.contains(n)) {
                names.add(n);
            }
        }
        List<Method> named = new ArrayList<>();
        List<Method> bySignature = new ArrayList<>();
        for (Class<?> k = modClass; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (!Arrays.equals(m.getParameterTypes(), params)
                        || !java.lang.reflect.Modifier.isPublic(m.getModifiers())) {
                    continue; // 接口实现访问器必为 public；单字母 obf 名候选不得命中 mod 私有辅助方法
                }
                if (names.contains(m.getName())) {
                    named.add(m);
                } else if (!m.isSynthetic() && !m.isBridge()) {
                    bySignature.add(m);
                }
            }
        }
        Method chosen = null;
        if (!named.isEmpty()) {
            chosen = named.get(0);
            for (Method m : named) { // 名候选按优先序：取候选序最小者
                if (names.indexOf(m.getName()) < names.indexOf(chosen.getName())) {
                    chosen = m;
                }
            }
        } else if (bySignature.size() == 1) {
            chosen = bySignature.get(0);
        }
        if (chosen == null) {
            throw new NoSuchMethodException("accessor " + names + Arrays.toString(params)
                    + " on " + modClass.getName() + " (candidates by signature=" + bySignature.size() + ")");
        }
        chosen.setAccessible(true);
        return chosen;
    }

    /** mod 访问器（无参形态）。 */
    private Method accessor(Class<?> modClass, RecordComponentRecipe c) throws NoSuchMethodException {
        return accessor(modClass, c, new Class<?>[0]);
    }

    private Object buildComponent(ArmedRecordRecipe r, RecordComponentRecipe c, Object mod)
            throws Exception {
        Class<?> modClass = mod.getClass();
        switch (c.kind) {
            case VC_DEFENSE_MAP: {
                Class<?> typeClass = hostClass("net/minecraft/world/item/ArmorItem$Type");
                Method acc = accessor(modClass, c, typeClass);
                Object[] constants = typeClass.getEnumConstants();
                Map<Object, Object> map;
                if (typeClass.isEnum()) {
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Map<Object, Object> enumMap = new java.util.EnumMap(typeClass); // vanilla 同形 EnumMap<Type,Integer>
                    map = enumMap;
                } else {
                    map = new HashMap<>();
                }
                if (constants != null) {
                    for (Object type : constants) {
                        // 1.20.1 mod 实现常为 Map.of(BOOTS..HELMET) 直查（无 BODY 项 → mod 访问器 NPE）；
                        // 1.21.1 宿主语义 getDefense(type)=defense.getOrDefault(type,0)：访问器抛错
                        // 的类型 = 不在表内（省略），不拖垮整个组件；WARN 指名类型（每 mod 类一次）。
                        try {
                            map.put(type, Integer.valueOf(((Number) acc.invoke(mod, type)).intValue()));
                        } catch (Throwable perType) {
                            logRuntimeOnce(VC_TYPE, "defense accessor " + c.srgAccessor + "(" + type + ") of "
                                    + modClass.getName() + " threw", perType);
                        }
                    }
                }
                return map;
            }
            case VC_INT:
                return Integer.valueOf(((Number) accessor(modClass, c).invoke(mod)).intValue());
            case VC_FLOAT:
                return Float.valueOf(((Number) accessor(modClass, c).invoke(mod)).floatValue());
            case VC_HOLDER_SOUND: {
                Object sound = accessor(modClass, c).invoke(mod);
                return sound == null ? null : wrapSoundAsHolder(sound);
            }
            case VC_SUPPLIER_INGREDIENT: {
                final Method acc = accessor(modClass, c);
                final Object receiver = mod;
                return (java.util.function.Supplier<Object>) () -> {
                    try {
                        return acc.invoke(receiver);
                    } catch (Exception e) {
                        throw new IllegalStateException("repairIngredient accessor failed", e);
                    }
                };
            }
            case VC_LAYERS:
                return buildLayers(modClass, c, mod);
            default:
                throw new IllegalStateException("unknown value-conversion component kind " + c.kind);
        }
    }

    /** Holder<SoundEvent>：注册表 wrapAsHolder（vanilla 语义）→ Holder.direct 回退。 */
    private Object wrapSoundAsHolder(Object sound) throws Exception {
        return wrapAsHolder("SOUND_EVENT", sound);
    }

    /**
     * SA-7.9（SA-6.1 equipSound 同源）：值 → Holder。注册表 {@code BuiltInRegistries.<field>.wrapAsHolder}
     * （vanilla 语义：已注册 → intrusive Reference，否则 Holder.direct；MappedRegistry.e 实证）优先，
     * 注册表 / 方法不可用时 {@code Holder.direct} 回退；两者均不可解析 = 异常（调用方如实降级 / 记 ERROR）。
     * 只反射调用宿主公有成员，不改宿主字节。
     */
    private Object wrapAsHolder(String registryFieldMoj, Object value) throws Exception {
        try {
            Class<?> registries = bridge.mcClass(BUILT_IN_REGISTRIES_FQCN);
            String field = registryFieldMoj == null ? null : hostMappings.memberToObf.get(
                    ProguardMappings.memberKey(BUILT_IN_REGISTRIES_FQCN, registryFieldMoj, ""));
            if (registries != null && field != null) {
                java.lang.reflect.Field f = registries.getField(field);
                Object registry = f.get(null);
                Method wrap = bridge.mcMethod(REGISTRY_FQCN, "wrapAsHolder", "java.lang.Object");
                if (registry != null && wrap != null) {
                    return wrap.invoke(registry, value);
                }
            }
        } catch (Throwable t) {
            StringBuilder frames = new StringBuilder();
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            for (StackTraceElement f : root.getStackTrace()) {
                if (frames.length() > 0) {
                    frames.append(" <- ");
                }
                frames.append(f);
                if (frames.length() > 400) {
                    break;
                }
            }
            NexusLogger.info("[VALUE_CONVERSION] Registry.wrapAsHolder unavailable (" + rootCauseName(t)
                    + "); falling back to Holder.direct :: " + frames);
        }
        Method direct = bridge.mcMethod(HOLDER_FQCN, "direct", "java.lang.Object");
        if (direct != null) {
            return direct.invoke(null, value);
        }
        NexusLogger.warn("[VALUE_CONVERSION] Holder.direct unresolvable: hostClass=" + bridge.mcClass(HOLDER_FQCN)
                + " mapped=" + hostMappings.memberToObf.get(ProguardMappings.memberKey(
                        HOLDER_FQCN, "direct", "(Ljava/lang/Object;)")));
        throw new IllegalStateException("host Holder.direct / Registry.wrapAsHolder unresolvable");
    }

    private static String rootCauseName(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) {
            c = c.getCause();
        }
        return c.getClass().getSimpleName() + (c.getMessage() == null ? "" : ": " + c.getMessage());
    }

    /**
     * layers ← getName()：1.20.1 材质纹理 = {@code minecraft:textures/models/armor/<name>_layer_N.png}
     * （HumanoidArmorLayer 原语义）；1.21.1 {@code new Layer(RL)} 的解析路径同形。
     * name 含 ':' 视为完整 RL（namespace:path）。
     */
    private Object buildLayers(Class<?> modClass, RecordComponentRecipe c, Object mod)
            throws Exception {
        String name = (String) accessor(modClass, c).invoke(mod);
        String namespace = "minecraft";
        String path = name;
        if (name != null) {
            int colon = name.indexOf(':');
            if (colon >= 0) {
                namespace = name.substring(0, colon);
                path = name.substring(colon + 1);
            }
        }
        Object assetName = LegacyApiBridge.resourceLocationOf(namespace, path);
        Class<?> layerClass = hostClass("net/minecraft/world/item/ArmorMaterial$Layer");
        java.lang.reflect.Constructor<?> ctor = layerClass.getDeclaredConstructor(assetName.getClass());
        ctor.setAccessible(true);
        return Collections.singletonList(ctor.newInstance(assetName));
    }


    private byte[] remapNamespace(String className, byte[] bytes, TranslationSession session) {
        // SA-8.10：生成类/无预扫调用方按同一会话判定（自动模式 = 对本类字节做 Spigot-only 名预扫）。
        return remapNamespace(className, bytes, session, session.spigotContext(className, bytes));
    }

    private byte[] remapNamespace(String className, byte[] bytes, TranslationSession session,
            boolean spigotCtx) {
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
            NamespaceRemapper nsRemapper = new NamespaceRemapper(session, spigotCtx);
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
        /**
         * SA-8.10：本类是否处于 Spigot 命名空间语境（会话置位 / 类级预扫命中 Spigot-only 名，
         * 由 {@link TranslationSession#spigotContext} 判定）。置位时与 mojmap 同名异指的 Spigot 名
         * （Fluid=FluidState、MobEffect=MobEffectInstance）先于 mojmap 查语境冲突表。
         */
        private final boolean spigotCtx;

        NamespaceRemapper(TranslationSession session) {
            this(session, false);
        }

        NamespaceRemapper(TranslationSession session, boolean spigotCtx) {
            this.session = session;
            this.spigotCtx = spigotCtx;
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
            // SA-8.10：Spigot 语境冲突表先于 mojmap（ASM ClassRemapper 的全部类名出口——owner、
            // desc/signature 内嵌类型、帧、注解、checkcast、ldc type——都经本方法，故 desc 内嵌的
            // `Lnet/minecraft/world/level/material/Fluid;` 在此同源换为 FluidState -> epe，
            // 无需在 mapDesc 前单独改写 desc）。非语境类不进入，mojmap 语义零扰动。
            if (spigotCtx) {
                String ctxMojmap = spigotCtxToMojmap(mojmap);
                if (ctxMojmap != null) {
                    String ctxObf = hostMappings.obfInternal(ctxMojmap);
                    if (ctxObf != null) {
                        logSpigotContextClass(internalName, ctxMojmap, ctxObf);
                        session.recordSpigotContextResolve(internalName, ctxMojmap, ctxObf);
                        return ctxObf;
                    }
                }
            }
            String obf = hostMappings.obfInternal(mojmap);
            if (obf != null) {
                return obf;
            }
            // SA-7.7：Spigot 类名链（Bukkit 插件按 Spigot 映射编译：类名形如
            // net/minecraft/core/RegistryBlockID、BlockAccessAir、BlockPosition、BiomeBase，成员名保持 obf）。
            // mojmap 表 miss 才查 Spigot 表 -> mojmap -> 宿主 obf 两跳；mojmap 已知的名字优先命中
            // （Forge/Fabric mod 零扰动），与 mojmap 同名但异指的 Spigot 名（Fluid↔FluidState）不在此链
            // （表内不收录，见 data/mappings/spigot_class_names.properties 头注与 REQUESTS）。
            String spigotMojmap = spigotToMojmap(mojmap);
            if (spigotMojmap != null) {
                obf = hostMappings.obfInternal(spigotMojmap);
                if (obf != null) {
                    logSpigotClass(internalName, spigotMojmap, obf);
                    session.recordSpigotClassResolve(internalName, spigotMojmap, obf);
                    return obf;
                }
            }
            session.recordUnmapped(internalName);
            return internalName; // 宿主无此类：保留原名（运行时报真实 NoClassDefFoundError，可诊断）
        }

        @Override
        public String mapFieldName(String owner, String name, String desc) {
            if (isLegacyProvided(owner)) {
                return name;
            }
            // SA-7.7：Spigot 类名 owner 归一为 mojmap owner（mojmap 表 miss 才归一），ProGuard/层级回退面按真实类解析。
            owner = spigotOwnerToMojmapOwner(owner);
            if (owner.startsWith("net/minecraft/")) {
                // 字段键不含 desc（ProGuard 字段表按 owner/name 记录），语境仅体现在 owner 归一。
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
            // SA-7.7：Spigot 类名 owner 归一为 mojmap owner（mojmap 表 miss 才归一；类名链 map() 同源），见 mapFieldName。
            owner = spigotOwnerToMojmapOwner(owner);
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
            // SA-8.10：Spigot 语境下实参 desc 内嵌的 Spigot 类名先换成 mojmap 形态（ProGuard 键为 mojmap 实参）。
            String argsOnly = spigotCtxArgsToMojmap(argsOnlyDesc(desc));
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

        /**
         * SA-7.7：成员链 owner 归一——owner 为 mojmap 表未知的 net/minecraft/* 名且命中 Spigot 类名表时，
         * 返回其 mojmap 形态（internal）；其余原样返回（mojmap 已知 owner 零扰动）。Spigot 编译字节的
         * 成员名本就是 obf 名，ProGuard（按 mojmap 名键）天然 miss 后直通即正确；归一只为让
         * walkHierarchy / resolveObfOwnerMojmapName / isObfOwner 等回退面看到真实类。
         */
        private String spigotOwnerToMojmapOwner(String owner) {
            try {
                if (owner == null || !owner.startsWith("net/minecraft/")) {
                    return owner;
                }
                String dotted = owner.replace('/', '.');
                // SA-8.10：Spigot 语境下冲突表先于 mojmap 判定（Spigot Fluid -> FluidState，
                // 即使 Spigot 名同时是 mojmap 表内的另一类）。
                if (spigotCtx) {
                    String ctx = spigotCtxToMojmap(dotted);
                    if (ctx != null && hostMappings.obfInternal(ctx) != null) {
                        return ctx.replace('.', '/');
                    }
                }
                if (hostMappings.obfInternal(dotted) != null) {
                    return owner; // mojmap 已知：类名链 map() 亦走 mojmap 直达，与此处同源
                }
                String moj = spigotToMojmap(dotted);
                return moj == null ? owner : moj.replace('.', '/');
            } catch (Throwable ignored) {
                return owner; // 归一失败绝不影响成员解析
            }
        }

        /**
         * SA-8.10：Spigot 语境下把 desc 内嵌的 Spigot 类名换成 mojmap 名（语境冲突表 -> 主表，均仅
         * net/minecraft/* 名；主表只在 mojmap miss 时参与，故对 mojmap 名零改动）。非语境/无改动返回原串。
         */
        private String spigotCtxArgsToMojmap(String desc) {
            if (!spigotCtx || desc == null || desc.isEmpty() || !desc.contains("Lnet/minecraft/")) {
                return desc;
            }
            try {
                StringBuilder sb = new StringBuilder(desc.length());
                int i = 0;
                while (i < desc.length()) {
                    int start = desc.indexOf("Lnet/minecraft/", i);
                    if (start < 0) {
                        sb.append(desc, i, desc.length());
                        break;
                    }
                    int end = desc.indexOf(';', start);
                    if (end < 0) {
                        sb.append(desc, i, desc.length());
                        break;
                    }
                    String dotted = desc.substring(start + 1, end).replace('/', '.');
                    String moj = spigotCtxToMojmap(dotted);
                    if (moj == null && hostMappings.obfInternal(dotted) == null) {
                        moj = spigotToMojmap(dotted);
                    }
                    sb.append(desc, i, start + 1);
                    sb.append(moj == null ? desc.substring(start + 1, end) : moj.replace('.', '/'));
                    sb.append(';');
                    i = end + 1;
                }
                return sb.toString();
            } catch (Throwable ignored) {
                return desc;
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

    // ================= SA-7.7 Spigot 类名 -> mojmap 类名链 =================

    /**
     * Spigot 类名表文件名（与宿主映射文件同目录：data/mappings/spigot_class_names.properties；
     * 可用 -Dnexus.spigotClassNames=&lt;path&gt; 显式指定）。表为空（文件缺失/不可读）= 本链关闭，
     * 引擎行为与接入前完全一致。
     */
    static final String SPIGOT_CLASS_NAMES_FILE = "spigot_class_names.properties";
    private static final String SPIGOT_CLASS_NAMES_PROP = "nexus.spigotClassNames";
    /** boot 时宿主映射文件旁的表位置（懒加载定位用；null = 仅按属性/默认路径）。 */
    private static volatile Path spigotClassNamesBeside;
    /** dotted Spigot 名 -> dotted mojmap 名；懒加载一次，空表 = 关闭。 */
    private static volatile Map<String, String> spigotClassNames;
    /** SA-7.7：[TRANSLATE] CLASS 日志去重集（每个 Spigot 名一行；有界防刷屏）。 */
    private static final java.util.Set<String> SPIGOT_CLASS_LOGGED =
            ConcurrentHashMap.newKeySet();

    // ================= SA-8.10 Spigot 命名空间语境（同名异指冲突表） =================

    /**
     * SA-8.10：Spigot 语境冲突表文件名（data/mappings/spigot_class_names_ctx.properties，与主表同目录）。
     * 收录「与 mojmap 同名但指向不同类」的 Spigot 名（Spigot Fluid = mojmap FluidState、Spigot MobEffect =
     * mojmap MobEffectInstance），只在 Spigot 命名空间语境下先于 mojmap 查询；空表 = 语境面关闭。
     */
    static final String SPIGOT_CONTEXT_NAMES_FILE = "spigot_class_names_ctx.properties";
    private static final String SPIGOT_CONTEXT_NAMES_PROP = "nexus.spigotClassNamesCtx";
    /** 会话未置位时的全局默认（-Dnexus.spigotNamespace=true|false；未设 = 按类预扫自动判定）。 */
    private static final String SPIGOT_NAMESPACE_PROP = "nexus.spigotNamespace";
    private static volatile Path spigotContextNamesBeside;
    /** dotted Spigot 名 -> dotted mojmap 名（语境冲突表）；懒加载一次，空表 = 关闭。 */
    private static volatile Map<String, String> spigotContextClassNames;
    /** SA-8.10：[TRANSLATE] CLASS 语境日志去重集（每个 Spigot 名一行；有界防刷屏）。 */
    private static final java.util.Set<String> SPIGOT_CTX_LOGGED =
            ConcurrentHashMap.newKeySet();

    /** Spigot 类名表（dotted -> dotted，只读快照）；永不返回 null（自测断言面）。 */
    public static Map<String, String> spigotClassNames() {
        Map<String, String> t = spigotClassNames;
        if (t == null) {
            synchronized (TranslationEngine.class) {
                t = spigotClassNames;
                if (t == null) {
                    t = loadSpigotTable(SPIGOT_CLASS_NAMES_FILE, SPIGOT_CLASS_NAMES_PROP, spigotClassNamesBeside,
                            "Spigot class-name table", "Spigot -> mojmap -> host obf; consulted only when the mojmap table misses");
                    spigotClassNames = t;
                }
            }
        }
        return t;
    }

    /** SA-8.10：Spigot 语境冲突表（dotted -> dotted，只读快照）；永不返回 null（自测断言面）。 */
    public static Map<String, String> spigotContextClassNames() {
        Map<String, String> t = spigotContextClassNames;
        if (t == null) {
            synchronized (TranslationEngine.class) {
                t = spigotContextClassNames;
                if (t == null) {
                    t = loadSpigotTable(SPIGOT_CONTEXT_NAMES_FILE, SPIGOT_CONTEXT_NAMES_PROP,
                            spigotContextNamesBeside, "Spigot context class-name table",
                            "Spigot-namespace context only: consulted BEFORE the mojmap table for same-name classes"
                                    + " (Fluid=FluidState, MobEffect=MobEffectInstance)");
                    spigotContextClassNames = t;
                }
            }
        }
        return t;
    }

    /**
     * 加载一张 Spigot 类名表（SA-7.7 主表 / SA-8.10 语境表同一解析器）：-D 属性 > 宿主映射文件旁 >
     * nexus.home|user.dir 下 data/mappings/<fileName>。仅收 net.minecraft.*=net.minecraft.* 形键值。
     */
    private static Map<String, String> loadSpigotTable(String fileName, String propKey, Path beside,
            String label, String semantics) {
        List<Path> candidates = new ArrayList<>();
        String prop = System.getProperty(propKey);
        if (prop != null && !prop.isBlank()) {
            candidates.add(Path.of(prop.trim()));
        }
        if (beside != null) {
            candidates.add(beside);
        }
        String home = System.getProperty("nexus.home");
        candidates.add(Path.of(home == null || home.isBlank()
                ? System.getProperty("user.dir", ".") : home.trim(), "data", "mappings",
                fileName));
        for (Path p : candidates) {
            if (!java.nio.file.Files.isRegularFile(p)) {
                continue;
            }
            try {
                Map<String, String> table = new HashMap<>();
                int skipped = 0;
                for (String raw : java.nio.file.Files.readAllLines(p, java.nio.charset.StandardCharsets.UTF_8)) {
                    String line = raw.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eq = line.indexOf('=');
                    String key = eq > 0 ? line.substring(0, eq).trim() : "";
                    String val = eq > 0 ? line.substring(eq + 1).trim() : "";
                    if (key.startsWith("net.minecraft.") && val.startsWith("net.minecraft.")) {
                        table.put(key, val);
                    } else {
                        skipped++;
                    }
                }
                Map<String, String> frozen = Collections.unmodifiableMap(table);
                NexusLogger.info(label + " loaded: " + frozen.size() + " entries from " + p
                        + (skipped > 0 ? " (" + skipped + " malformed line(s) skipped)" : "")
                        + " (" + semantics + ")");
                return frozen;
            } catch (Throwable t) {
                NexusLogger.warn(label + " unreadable at " + p + " (" + label + " disabled): " + t);
            }
        }
        NexusLogger.info(label + " absent (looked at " + candidates.size() + " path(s), e.g. "
                + candidates.get(candidates.size() - 1) + "); " + label + " disabled");
        return Collections.emptyMap();
    }

    /**
     * SA-7.7：Spigot 类名 -> mojmap 类名（dotted 进 / dotted 出）；非 Spigot 名或表空返回 null。
     * 解析序：精确键 -> 内部类外层前缀（{@code Foo$Bar -> mojmap(Foo) + "$Bar"}，仅限大写字母开头的
     * 具名内部类后缀）。显式条目优先，因 Spigot 内部类名可与 mojmap 不同（IRegistryCustom$Dimension ↔
     * RegistryAccess$Frozen、HolderLookup$a ↔ HolderLookup$Provider）；匿名/obf 形后缀（$1、$a）不派生——
     * 两套映射的编号顺序无对应保证，派生可能指向错误类，宁可 miss 保留真实 NCDFE 诊断。
     */
    static String spigotToMojmap(String dotted) {
        Map<String, String> t = spigotClassNames();
        if (t.isEmpty() || dotted == null || !dotted.startsWith("net.minecraft.")) {
            return null;
        }
        String hit = t.get(dotted);
        if (hit != null) {
            return hit;
        }
        int dollar = dotted.indexOf('$');
        if (dollar > 0 && dollar + 1 < dotted.length()) {
            char first = dotted.charAt(dollar + 1);
            if (first >= 'A' && first <= 'Z') {
                String outer = t.get(dotted.substring(0, dollar));
                if (outer != null) {
                    return outer + dotted.substring(dollar);
                }
            }
        }
        return null;
    }

    /** SA-7.7：每个 Spigot 名一行 [TRANSLATE] CLASS 日志（from -> mojmap -> obf；有界去重）。 */
    private static void logSpigotClass(String spigotInternal, String mojmap, String obf) {
        try {
            if (SPIGOT_CLASS_LOGGED.size() >= 4096 || !SPIGOT_CLASS_LOGGED.add(spigotInternal)) {
                return;
            }
            NexusLogger.info("[TRANSLATE] CLASS " + spigotInternal + " -> " + mojmap + " -> " + obf
                    + " (spigot-class-name chain: mojmap table miss, Spigot table hit)");
        } catch (Throwable ignored) {
            // 日志失败绝不影响解析
        }
    }

    /**
     * SA-8.10：Spigot 语境冲突表查询（dotted 进 / dotted 出）；非语境表条目或表空返回 null。
     * 仅精确键（语境表条目都是顶层类，不做内部类派生——同名异指的内部类需显式列出）。
     */
    static String spigotCtxToMojmap(String dotted) {
        Map<String, String> t = spigotContextClassNames();
        if (t.isEmpty() || dotted == null || !dotted.startsWith("net.minecraft.")) {
            return null;
        }
        return t.get(dotted);
    }

    /** SA-8.10：每个语境名一行 [TRANSLATE] CLASS 日志（from -> mojmap -> obf；有界去重）。 */
    private static void logSpigotContextClass(String spigotInternal, String mojmap, String obf) {
        try {
            if (SPIGOT_CTX_LOGGED.size() >= 4096 || !SPIGOT_CTX_LOGGED.add(spigotInternal)) {
                return;
            }
            NexusLogger.info("[TRANSLATE] CLASS " + spigotInternal + " -> " + mojmap + " -> " + obf
                    + " (spigot-namespace context: same-name Spigot entry consulted before the mojmap table)");
        } catch (Throwable ignored) {
            // 日志失败绝不影响解析
        }
    }

    /** SA-8.10：类级预扫命中模式（desc/signature 内嵌的类名；不含 `;`/`<`，精确到类名边界）。 */
    private static final java.util.regex.Pattern EMBEDDED_MC_NAME =
            java.util.regex.Pattern.compile("L(net/minecraft/[^;<]+);");

    /**
     * SA-8.10：类级预扫——字节常量池是否精确引用任一主表 Spigot-only 名（如 IBlockData、BlockPosition）。
     * 命中 = 本类按 Spigot 映射编译（Spigot 命名空间语境）。只读常量池 Utf8（CONSTANT_Class 的裸类名 +
     * desc/signature 内嵌的 `Lnet/minecraft/...;`），不解析代码、不定义类；字节级无 net/minecraft 引用直返。
     * 精确匹配（`Chunk` 不命中 `ChunkAccess`），mojmap 编译的 Forge/Fabric mod 不会命中主表任何键。
     *
     * @return 首个命中的 Spigot 名（internal）；未命中 null。
     */
    static String firstSpigotOnlyRef(byte[] bytes) {
        Map<String, String> table = spigotClassNames();
        if (table.isEmpty() || bytes == null || bytes.length < 10
                || indexOf(bytes, NET_MC) < 0
                || bytes[0] != (byte) 0xCA || bytes[1] != (byte) 0xFE
                || bytes[2] != (byte) 0xBA || bytes[3] != (byte) 0xBE) {
            return null;
        }
        try {
            int pos = 8; // magic(4) + minor(2) + major(2)
            int cpCount = ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
            pos += 2;
            for (int i = 1; i < cpCount; i++) {
                int tag = bytes[pos++] & 0xFF;
                if (tag == 1) { // CONSTANT_Utf8（Modified UTF-8：ASCII 类名与 ISO-8859-1 一一对应）
                    int len = ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
                    pos += 2;
                    String s = new String(bytes, pos, len, java.nio.charset.StandardCharsets.ISO_8859_1);
                    pos += len;
                    if (s.startsWith("net/minecraft/")) {
                        if (table.containsKey(s.replace('/', '.'))) {
                            return s;
                        }
                    } else if (s.length() > 32 && s.indexOf("Lnet/minecraft/") >= 0) {
                        java.util.regex.Matcher m = EMBEDDED_MC_NAME.matcher(s);
                        while (m.find()) {
                            if (table.containsKey(m.group(1).replace('/', '.'))) {
                                return m.group(1);
                            }
                        }
                    }
                } else if (tag == 3 || tag == 4) { // Integer / Float
                    pos += 4;
                } else if (tag == 5 || tag == 6) { // Long / Double（占两个常量池槽）
                    pos += 8;
                    i++;
                } else if (tag == 7 || tag == 8 || tag == 16 || tag == 19 || tag == 20) {
                    pos += 2; // Class / String / MethodType / Module / Package
                } else if (tag == 9 || tag == 10 || tag == 11 || tag == 12 || tag == 17 || tag == 18) {
                    pos += 4; // Fieldref / Methodref / InterfaceMethodref / NameAndType / Dynamic / InvokeDynamic
                } else if (tag == 15) {
                    pos += 3; // MethodHandle
                } else {
                    return null; // 未知 tag：保守不判语境（mojmap 语义保持）
                }
            }
        } catch (Throwable ignored) {
            // 预扫失败 = 不判语境（引擎行为与接入前一致）
        }
        return null;
    }

    /** SA-8.10：类级预扫是否命中任一主表 Spigot-only 名（自测断言面）。 */
    static boolean referencesSpigotOnlyName(byte[] bytes) {
        return firstSpigotOnlyRef(bytes) != null;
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
        /** SA-6.1：[VALUE_CONVERSION] 台账（每改写槽一行：mod类 :: 方法 槽 -> 桥；上限防刷屏）。 */
        final List<String> valueConversions = java.util.Collections.synchronizedList(new ArrayList<>());
        /** SA-6.1：本舱已 defineGenerated 的值转换桥类（按桥内部名，幂等面）。 */
        final java.util.Set<String> valueBridgesDefined = ConcurrentHashMap.newKeySet();
        /** SA-7.7：Spigot 类名链台账（每解析一条一行：Spigot 名 -> mojmap -> 宿主 obf；上限防刷屏）。 */
        final List<String> spigotClassResolves = java.util.Collections.synchronizedList(new ArrayList<>());
        /** SA-8.10：Spigot 命名空间语境类台账（每类一行：类名 (reason)；上限防刷屏）。 */
        final List<String> spigotContextClasses = java.util.Collections.synchronizedList(new ArrayList<>());
        /** SA-8.10：语境冲突表解析台账（每条一行：Spigot 名 -> mojmap -> 宿主 obf；上限防刷屏）。 */
        final List<String> spigotContextResolves = java.util.Collections.synchronizedList(new ArrayList<>());
        /** SA-8.10：会话级 Spigot 命名空间模式覆盖（null = 自动按类预扫；TRUE 强制；FALSE 关闭）。 */
        private volatile Boolean spigotNamespaceOverride;
        /** SA-8.10：自动模式的类级判定缓存（类名 -> 语境；有界）。 */
        private final Map<String, Boolean> spigotContextCache =
                java.util.Collections.synchronizedMap(new HashMap<>());
        /** SA-7.9：Holder<record> 形态宿主槽改写计数（toHolder + desc 改写；自测断言面）。 */
        private final java.util.concurrent.atomic.AtomicInteger valueHolderWraps =
                new java.util.concurrent.atomic.AtomicInteger();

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

        /** SA-6.1：值转换槽台账（每改写槽一行；上限防刷屏）。 */
        void recordValueConversion(String line) {
            if (valueConversions.size() < 512) {
                valueConversions.add(line);
            }
        }

        /** SA-6.1：本会话（舱）全部已改写的宿主 record 形态槽（报告/自测断言面）。 */
        public List<String> valueConversions() {
            return new ArrayList<>(valueConversions);
        }

        /** SA-6.1：本会话（舱）已 defineGenerated 的值转换桥类内部名快照（自测断言面）。 */
        public List<String> valueBridges() {
            return new ArrayList<>(valueBridgesDefined);
        }

        /** SA-7.7：Spigot 类名链解析台账（每条一行；上限防刷屏）。 */
        void recordSpigotClassResolve(String spigot, String mojmap, String obf) {
            if (spigotClassResolves.size() < 256) {
                spigotClassResolves.add(spigot + " -> " + mojmap + " -> " + obf);
            }
        }

        /** SA-7.7：本会话（舱）全部 Spigot 类名链解析项（报告/自测断言面）。 */
        public List<String> spigotClassResolves() {
            return new ArrayList<>(spigotClassResolves);
        }

        /**
         * SA-8.10：会话级 Spigot 命名空间模式。Bukkit 插件舱可显式置位（TRUE：舱内所有 mod 类按 Spigot 映射
         * 解释，冲突表先于 mojmap）；FALSE 关闭；null 恢复自动（按类预扫 / -Dnexus.spigotNamespace）。
         */
        public void setSpigotNamespace(Boolean mode) {
            spigotNamespaceOverride = mode;
        }

        /** SA-8.10：会话级覆盖值（null = 自动；自测断言面）。 */
        public Boolean spigotNamespaceOverride() {
            return spigotNamespaceOverride;
        }

        /**
         * SA-8.10：本类是否按 Spigot 命名空间语境重映射。判定序：
         * <ol>
         *   <li>net/minecraft/* 、com/mojang/* 类自身永不进入语境（MC 类字节按 mojmap 解释）；</li>
         *   <li>会话显式置位（{@link #setSpigotNamespace}）> -Dnexus.spigotNamespace；</li>
         *   <li>自动：类级预扫（{@link TranslationEngine#firstSpigotOnlyRef}）——常量池精确引用任一
         *       主表 Spigot-only 名（IBlockData、BlockPosition…）即判为 Spigot 编译类；mojmap 编译的
         *       Forge/Fabric mod 不命中任何 Spigot-only 键，语境关闭 = 引擎行为与接入前一致。</li>
         * </ol>
         * 自动模式结果按类名缓存（同一会话 [A]/[B]/生成类重复咨询零重复预扫）。
         */
        public boolean spigotContext(String className, byte[] bytes) {
            if (className == null || className.startsWith("net/minecraft/") || className.startsWith("com/mojang/")) {
                return false;
            }
            Boolean mode = spigotNamespaceOverride;
            if (mode == null) {
                mode = spigotNamespaceDefault();
            }
            if (mode != null) {
                if (mode) {
                    recordSpigotContextClass(className, "session-forced");
                }
                return mode;
            }
            if (spigotClassNames().isEmpty() && spigotContextClassNames().isEmpty()) {
                return false; // 两表皆空：语境面无数据，关闭
            }
            Boolean cached = spigotContextCache.get(className);
            if (cached != null) {
                return cached;
            }
            String hit = firstSpigotOnlyRef(bytes);
            boolean ctx = hit != null;
            if (spigotContextCache.size() < 4096) {
                spigotContextCache.put(className, ctx);
            }
            if (ctx) {
                recordSpigotContextClass(className, "prescan hit " + hit);
            }
            return ctx;
        }

        /** SA-8.10：-Dnexus.spigotNamespace 全局默认（true/false；未设或非法 = null 自动）。 */
        private static Boolean spigotNamespaceDefault() {
            String v = System.getProperty(SPIGOT_NAMESPACE_PROP);
            if (v == null || v.isBlank()) {
                return null;
            }
            return Boolean.parseBoolean(v.trim());
        }

        /** SA-8.10：语境类台账（每类一行；上限防刷屏）。 */
        private void recordSpigotContextClass(String className, String reason) {
            if (spigotContextClasses.size() < 256) {
                spigotContextClasses.add(className + " (" + reason + ")");
            }
        }

        /** SA-8.10：本会话（舱）全部 Spigot 语境类（报告/自测断言面）。 */
        public List<String> spigotContextClasses() {
            return new ArrayList<>(spigotContextClasses);
        }

        /** SA-8.10：语境冲突表解析台账（每条一行；上限防刷屏）。 */
        void recordSpigotContextResolve(String spigot, String mojmap, String obf) {
            if (spigotContextResolves.size() < 256) {
                spigotContextResolves.add(spigot + " -> " + mojmap + " -> " + obf);
            }
        }

        /** SA-8.10：本会话（舱）全部语境冲突表解析项（报告/自测断言面）。 */
        public List<String> spigotContextResolves() {
            return new ArrayList<>(spigotContextResolves);
        }

        /** SA-7.9：Holder<record> 形态宿主槽改写计数 +1（台账行已含 [holder-wrap] 标记）。 */
        void recordValueHolderWrap() {
            valueHolderWraps.incrementAndGet();
        }

        /** SA-7.9：本会话（舱）Holder 包装改写总数（自测断言面）。 */
        public int valueHolderWrapCount() {
            return valueHolderWraps.get();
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
