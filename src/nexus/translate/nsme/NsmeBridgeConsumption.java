package nexus.translate.nsme;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * NsmeBridgeConsumption（R5-3 / SA-5.3）：NSME 桥运行期消费接线（R4-2 产物落地）。
 *
 * <p>问题（R4-2 遗留）：NsmeBridgeConfigSpec（Builder.configure 缺员桥）与
 * NsmeBridgeForgeLazy（Lazy.of 缺员桥）只有检测器 + Object 容忍实现 + 桩签名规格 +
 * selfTest，{@link NsmeBridgeRegistry#dispatch} 的 BridgePlan 无运行期执行路径
 * （既有消费者仅 R3-6 的 nsmeFabricMemberRetry——Fabric tiny 桥，与本两族无关）。
 *
 * <p>消费链路（本轮接通，全链静态入口，kernel 只两处一行级消费点）：
 * <ol>
 *   <li><b>诊断发生</b>：NexusKernel.runProbes 的 FAILED 诊断（TConstruct
 *       Builder.configure NSME / create Lazy.of ICCE|NSME）进入
 *       annotateNsmeSubfamily；</li>
 *   <li><b>学习</b>：{@link #learnFromDiagnostic} → parse + dispatch（本类静态装配
 *       时把两族注册为 {@link NsmeBridgeRegistry.Bridge}，BridgeContext.empty 下
 *       唯一可解析）→ BridgePlan resolved 且属于可预定义族 → 记入学习集；</li>
 *   <li><b>预定义</b>：后续隔离舱 buildLoader define 时
 *       {@link #predefineInto(TranslationEngine.IsolatedLoaderApi)}——对每个已学习
 *       缺员生成「影子类」（内核桩字节码副本 + 真实签名缺员成员）经
 *       IsolatedLoaderApi.defineGenerated 注入舱内 generated 缓存
 *       （NxAdapters 模式：NexusClassLoader.loadClass 的 generatedClasses 查询先于
 *       net.minecraftforge.* 父优先委派——影子优先于内核桩，舱内一致）；</li>
 *   <li><b>消解</b>：本舱（同 JVM 后续舱：chaos 多轮/后续 mod）mod 字节码的
 *       configure/of 成员引用命中影子，NSME 消解。首轮舱内已失败的常量池解析负缓存
 *       由后续新舱（新加载器）天然规避。</li>
 * </ol>
 *
 * <p>影子成员语义（全部真实实现，绝不臆造）：
 * <ul>
 *   <li>Builder.configure：委托 {@link NsmeBridgeConfigSpec#configureBridge}（Object
 *       容忍桥——apply 消费者 → 反射 build() → commons-lang3 Pair.of；R4-2 selfTest
 *       已验证行为面）。</li>
 *   <li>Lazy.of：内联 {@code new Lazy()} + $bridgeSupplier 持有（R4-2 ofBridge 的
 *       TCCL 反射路径在舱内会构造出父链实例、checkcast 影子类即 CCE——故内联；真实
 *       Forge 语义：惰性容器持有 supplier 不预求值），get() 改写为持有 supplier 时
 *       委托求值（含 BehaviorProbe.record 观测面平价），未持有回退桩语义 null。</li>
 * </ul>
 *
 * <p>红线遵守：不修改既有桩（ForgeConfigSpec.java / Lazy.java 归桩 owner）；影子仅
 * 注入舱内（kernel 桩不动，父链他舱不受影响）；真类优先——可解析副本已含该成员
 * （R4-2 REQUESTS #1/#2 桩根修落地后）自动跳过影子；commons-lang3 Pair 不可达时
 * configure 影子拒装（warn，绝不替代容器）。
 *
 * <p>同舱即时重试（诊断 → 重建舱 + 预定义 → 重探测，对齐 AUTO-CONTENT-INJECTED
 * 重试缝）超出本轮最小可行——见 progress/round_5_agent_3.md ## REQUESTS。
 */
public final class NsmeBridgeConsumption {

    // ================= 缺员定义（R4-2 两桥的 stubSignatureSpec 消费） =================

    /** 可预定义缺员：bridgeId -> 定义（owner internal + 成员名 + 真实签名 desc）。 */
    private static final Map<String, GapDef> GAP_DEFS = new LinkedHashMap<>();

    /** 已学习缺员（JVM 内跨舱存活；chaos 多轮同 JVM 复跑即时受益）。 */
    private static final Set<String> LEARNED_GAPS = ConcurrentHashMap.newKeySet();

    static final class GapDef {
        final String bridgeId;
        final String ownerInternal;
        final String memberName;
        final String memberDesc;

        GapDef(String bridgeId, String ownerInternal, String memberName, String memberDesc) {
            this.bridgeId = bridgeId;
            this.ownerInternal = ownerInternal;
            this.memberName = memberName;
            this.memberDesc = memberDesc;
        }
    }

    static {
        // R4-2 规格 → 消费定义（stubSignatureSpec().get(2) = missingRealDesc）。
        GAP_DEFS.put("configspec-configure", new GapDef("configspec-configure",
                NsmeBridgeConfigSpec.BUILDER_OWNER_INTERNAL, "configure",
                NsmeBridgeConfigSpec.stubSignatureSpec().get(2)));
        GAP_DEFS.put("forge-lazy-of", new GapDef("forge-lazy-of",
                NsmeBridgeForgeLazy.LAZY_OWNER_INTERNAL, "of",
                NsmeBridgeForgeLazy.stubSignatureSpec().get(2)));
        // 静态装配两族桥（dispatch 的执行路径；register 幂等）。任何本类静态方法
        // 调用先触发本 <clinit>——R4-2 ".class 字面量不初始化"教训的对偶面。
        installBridges();
    }

    // ================= 桥注册（dispatch 的两族执行路径） =================

    private static final class ConfigSpecConfigureGapBridge
            implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "configspec-configure";
        }

        @Override
        public NsmeBridgeRegistry.BridgePlan resolve(
                NsmeBridgeRegistry.MissingSymbol symbol,
                NsmeBridgeRegistry.BridgeContext context) {
            GapDef def = GAP_DEFS.get(id());
            if (symbol == null || symbol.field
                    || !def.memberName.equals(symbol.name)
                    || !def.ownerInternal.equals(symbol.owner)
                    || !def.memberDesc.equals(symbol.desc)) {
                return null;
            }
            return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, symbol.name,
                    "predefinable gap: cabin shadow at define time"
                            + " (NsmeBridgeConsumption)");
        }
    }

    private static final class ForgeLazyOfGapBridge implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "forge-lazy-of";
        }

        @Override
        public NsmeBridgeRegistry.BridgePlan resolve(
                NsmeBridgeRegistry.MissingSymbol symbol,
                NsmeBridgeRegistry.BridgeContext context) {
            GapDef def = GAP_DEFS.get(id());
            if (symbol == null || symbol.field
                    || !def.memberName.equals(symbol.name)
                    || !def.ownerInternal.equals(symbol.owner)
                    || !def.memberDesc.equals(symbol.desc)) {
                return null;
            }
            return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, symbol.name,
                    "predefinable gap: cabin shadow at define time"
                            + " (NsmeBridgeConsumption)");
        }
    }

    /** 装配两族桥到 NsmeBridgeRegistry（幂等；静态方法调用触发本类 &lt;clinit&gt;）。 */
    public static void installBridges() {
        NsmeBridgeRegistry.register(new ConfigSpecConfigureGapBridge());
        NsmeBridgeRegistry.register(new ForgeLazyOfGapBridge());
    }

    // ================= 消费点 1：诊断 → 学习 =================

    /**
     * 学习可桥接缺员：诊断解析（NSME 形态 A/E、NSFE 形态 B、ICCE 引号形态均可
     * parse——R4-2 双形态实证）→ dispatch（空上下文，仅可预定义族可解析）→
     * 命中记入学习集。返回学习到的 bridgeId；非本两族/不可解析返回 null（诊断不吞，
     * 由调用方保留原样）。绝不抛出（消费点处于 kernel 诊断路径）。
     */
    public static String learnFromDiagnostic(String diagnostic) {
        try {
            String gapId = resolvePredefinableGap(diagnostic);
            if (gapId == null) {
                return null;
            }
            if (LEARNED_GAPS.add(gapId)) {
                NsmeBridgeRegistry.MissingSymbol symbol =
                        NsmeBridgeRegistry.parse(diagnostic);
                NexusLogger.info("NSME-BRIDGE-GAP-LEARNED: " + gapId + " for " + symbol
                        + " (will be predefined into subsequent cabins at define time)");
            }
            return gapId;
        } catch (Throwable t) {
            NexusLogger.warn("NsmeBridgeConsumption.learnFromDiagnostic: " + t);
            return null;
        }
    }

    /** 无副作用解析（selfTest 用）：返回可预定义 bridgeId 或 null。 */
    static String resolvePredefinableGap(String diagnostic) {
        if (diagnostic == null
                || !(diagnostic.contains("NoSuchMethodError")
                        || diagnostic.contains("NoSuchFieldError")
                        || diagnostic.contains("IncompatibleClassChangeError"))) {
            return null;
        }
        NsmeBridgeRegistry.MissingSymbol symbol = NsmeBridgeRegistry.parse(diagnostic);
        if (symbol == null) {
            return null;
        }
        NsmeBridgeRegistry.BridgePlan plan = NsmeBridgeRegistry.dispatch(symbol,
                NsmeBridgeRegistry.BridgeContext.empty());
        if (plan == null || !plan.resolved() || !GAP_DEFS.containsKey(plan.bridgeId)) {
            return null;
        }
        return plan.bridgeId;
    }

    /** 已学习缺员快照（只读；报告/自检用）。 */
    public static List<String> learnedGapIds() {
        return new ArrayList<>(LEARNED_GAPS);
    }

    // ================= 消费点 2：舱 define 时 → 预定义影子 =================

    /**
     * 把已学习缺员的桥类影子定义进隔离舱（buildLoader define 时调用；NxAdapters
     * 同通道）。每缺员独立 try/catch，单败不阻断装载。返回实际预定义数。
     */
    public static int predefineInto(TranslationEngine.IsolatedLoaderApi bay) {
        if (bay == null || LEARNED_GAPS.isEmpty()) {
            return 0;
        }
        ClassLoader bayLoader = bay.asClassLoader();
        int installed = 0;
        List<String> installedNames = new ArrayList<>();
        for (String bridgeId : LEARNED_GAPS.toArray(new String[0])) {
            GapDef def = GAP_DEFS.get(bridgeId);
            if (def == null) {
                continue;
            }
            try {
                // 真类优先：桩域副本已含该成员（桩 owner 根修落地后）→ 影子让位。
                // 注意：检查必须绕开舱链（stubDomainLoader）——舱内解析会把父链副本
                // 记入舱字典，随后 defineGenerated 静默跳过，影子失效。
                if (memberResolvable(def)) {
                    NexusLogger.info("NsmeBridgeConsumption: gap " + bridgeId
                            + " already covered by resolvable real member on "
                            + def.ownerInternal.replace('/', '.') + " (shadow skipped)");
                    continue;
                }
                byte[] stubBytes = readStub(def.ownerInternal);
                if (stubBytes == null) {
                    NexusLogger.warn("NsmeBridgeConsumption: stub bytes unreachable for "
                            + def.ownerInternal.replace('/', '.') + "; shadow skipped");
                    continue;
                }
                byte[] shadow = generateShadow(def, stubBytes, bayLoader);
                if (shadow == null) {
                    continue;
                }
                bay.defineGenerated(def.ownerInternal, shadow);
                installed++;
                installedNames.add(def.ownerInternal.replace('/', '.')
                        + "+" + def.memberName);
            } catch (Throwable perGap) {
                NexusLogger.warn("NsmeBridgeConsumption: predefine failed for "
                        + bridgeId + ": " + perGap);
            }
        }
        if (installed > 0) {
            NexusLogger.result("NSME-BRIDGE-PREDEFINED: " + installed
                    + " gap shadow(s) defined into bay " + installedNames
                    + " (learned gaps: " + LEARNED_GAPS + ")");
        }
        return installed;
    }

    /**
     * 桩域加载器（本类所在链——生产=kernel jar；伪场景=伪桩同链）：真类优先检查与
     * Pair 可达性检查均在本链完成，绝不在舱（bay）链解析——舱内 Class.forName 会把
     * 父链副本记入舱字典（initiating loader 记账），随后 defineGenerated 的
     * findLoadedClass 命中即静默跳过（NexusClassLoader.defineGenerated 语义），
     * 影子永不生效——R5-3 伪场景 STEP3 实证教训。
     */
    private static ClassLoader stubDomainLoader() {
        return NsmeBridgeConsumption.class.getClassLoader();
    }

    /**
     * 可解析副本是否已含缺员（name + desc 精确）。检查在桩域链（父链真副本）完成；
     * net.minecraftforge.* 为舱父优先前缀，舱内可见副本即本副本。
     */
    private static boolean memberResolvable(GapDef def) {
        try {
            Class<?> owner = Class.forName(def.ownerInternal.replace('/', '.'), false,
                    stubDomainLoader());
            for (Method m : owner.getDeclaredMethods()) {
                if (def.memberName.equals(m.getName())
                        && def.memberDesc.equals(org.objectweb.asm.Type.getMethodDescriptor(m))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable unresolved) {
            return false;
        }
    }

    /** 读内核桩字节（本类加载器资源流——生产=kernel jar 内桩，伪场景=伪桩）。 */
    private static byte[] readStub(String internalName) {
        try (InputStream in = NsmeBridgeConsumption.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException io) {
            return null;
        }
    }

    // ================= 影子生成（ASM9；COMPUTE_MAXS，帧透传/手工，绝不递归定义） =================

    /**
     * 影子类生成：内核桩字节副本 + 缺员成员（真实签名 desc——mod 常量池精确解析）。
     * Lazy 族额外：$bridgeSupplier 字段 + of() 持有 + get() 桥接求值改写。
     * 返回 null = 拒装（Pair 不可达 / 无参 &lt;init&gt; 缺失——绝不臆造）。
     * Pair 检查在桩域链（不经舱，见 stubDomainLoader 注释）。
     */
    static byte[] generateShadow(GapDef def, byte[] stubBytes, ClassLoader bayLoader) {
        boolean lazy = "forge-lazy-of".equals(def.bridgeId);
        if (!lazy && !pairResolvable()) {
            NexusLogger.warn("NsmeBridgeConsumption: commons-lang3 Pair unreachable"
                    + " in stub domain chain; configure shadow refused"
                    + " (no fabricated container)");
            return null;
        }
        boolean[] sawNoArgCtor = {false};
        ClassReader reader = new ClassReader(stubBytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                if (lazy && "get".equals(name) && "()Ljava/lang/Object;".equals(desc)) {
                    return null; // 原始 get() 摘除，由桥接求值版替换
                }
                if (lazy && "<init>".equals(name) && "()V".equals(desc)) {
                    sawNoArgCtor[0] = true;
                }
                return super.visitMethod(access, name, desc, signature, exceptions);
            }

            @Override
            public void visitEnd() {
                addBridgeMembers(writer, def, sawNoArgCtor[0]);
                super.visitEnd();
            }
        }, 0);
        if (lazy && !sawNoArgCtor[0]) {
            NexusLogger.warn("NsmeBridgeConsumption: stub Lazy lacks no-arg <init>"
                    + "; shadow refused (no fabricated construction)");
            return null;
        }
        return writer.toByteArray();
    }

    private static boolean pairResolvable() {
        try {
            Class.forName("org.apache.commons.lang3.tuple.Pair", false,
                    stubDomainLoader());
            return true;
        } catch (Throwable unreachable) {
            return false;
        }
    }

    /** 影子成员注入（visitEnd 时机——此时全部原方法已过访，标志位已定）。 */
    private static void addBridgeMembers(ClassWriter writer, GapDef def,
            boolean noArgCtor) {
        if ("forge-lazy-of".equals(def.bridgeId)) {
            if (!noArgCtor) {
                return; // generateShadow 外层已拒（双保险）
            }
            writer.visitField(Opcodes.ACC_PRIVATE, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;", null, null).visitEnd();
            // public static Lazy of(Supplier) — new Lazy + <init> + 持有 supplier
            // （不预求值）。字节序：NEW/DUP/INVOKESPECIAL <init>/DUP/ALOAD/PUTFIELD
            // ——putfield 前必须完成 <init>（R5-3 伪场景 ScenarioB STEP4 VerifyError
            // "Bad type on operand stack in putfield: uninitialized 0" 实证教训）。
            MethodVisitor of = writer.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    def.memberName, def.memberDesc, null, null);
            of.visitCode();
            of.visitTypeInsn(Opcodes.NEW, def.ownerInternal);
            of.visitInsn(Opcodes.DUP);
            of.visitMethodInsn(Opcodes.INVOKESPECIAL, def.ownerInternal,
                    "<init>", "()V", false);
            of.visitInsn(Opcodes.DUP);
            of.visitVarInsn(Opcodes.ALOAD, 0);
            of.visitFieldInsn(Opcodes.PUTFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            of.visitInsn(Opcodes.ARETURN);
            of.visitMaxs(0, 0);
            of.visitEnd();
            // public Object get() — 持有 supplier 时委托求值；BehaviorProbe 观测平价
            MethodVisitor get = writer.visitMethod(Opcodes.ACC_PUBLIC, "get",
                    "()Ljava/lang/Object;", null, null);
            get.visitCode();
            get.visitLdcInsn("net.minecraftforge.common.util.Lazy.get");
            get.visitLdcInsn("get()");
            get.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/runtime/BehaviorProbe",
                    "record", "(Ljava/lang/String;Ljava/lang/String;)V", false);
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            Label noSupplier = new Label();
            get.visitJumpInsn(Opcodes.IFNULL, noSupplier);
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            get.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Supplier",
                    "get", "()Ljava/lang/Object;", true);
            get.visitInsn(Opcodes.ARETURN);
            get.visitLabel(noSupplier);
            get.visitFrame(Opcodes.F_NEW, 1, new Object[] {def.ownerInternal}, 0,
                    new Object[0]);
            get.visitInsn(Opcodes.ACONST_NULL);
            get.visitInsn(Opcodes.ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();
        } else {
            // public Pair configure(Function) — 委托 R4-2 Object 容忍桥
            // （apply → 反射 build() → TCCL Pair.of；签名=真实 Forge 擦除形态）
            MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC,
                    def.memberName, def.memberDesc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                    "nexus/translate/nsme/NsmeBridgeConfigSpec", "configureBridge",
                    "(Ljava/lang/Object;Ljava/util/function/Function;)"
                            + "Ljava/lang/Object;",
                    false);
            mv.visitTypeInsn(Opcodes.CHECKCAST, "org/apache/commons/lang3/tuple/Pair");
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }

    // ================= 自检 =================

    /** 自检：桥注册（dispatch 两族解析/负例）+ 学习解析（真实正例双形态）+ 影子生成。 */
    public static String selfTest() {
        boolean dispatchOk = "configspec-configure".equals(resolvePredefinableGap(
                "load failed: java.lang.NoSuchMethodError: 'org.apache.commons."
                        + "lang3.tuple.Pair net.minecraftforge.common.ForgeConfigSpec"
                        + "$Builder.configure(java.util.function.Function)'"))
                && "forge-lazy-of".equals(resolvePredefinableGap(
                        "java.lang.IncompatibleClassChangeError: Method 'net."
                                + "minecraftforge.common.util.Lazy net.minecraftforge."
                                + "common.util.Lazy.of(java.util.function.Supplier)'"
                                + " must be Methodref constant"))
                && resolvePredefinableGap("java.lang.NoSuchMethodError: 'int org."
                        + "bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask("
                        + "org.bukkit.plugin.Plugin, java.lang.Runnable)'") == null
                && resolvePredefinableGap("nonsense without quotes") == null
                && resolvePredefinableGap(null) == null;
        boolean registered = false;
        try {
            NsmeBridgeRegistry.MissingSymbol symbol = NsmeBridgeRegistry.parse(
                    "java.lang.NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair "
                            + "net.minecraftforge.common.ForgeConfigSpec$Builder."
                            + "configure(java.util.function.Function)'");
            NsmeBridgeRegistry.BridgePlan plan = NsmeBridgeRegistry.dispatch(symbol,
                    NsmeBridgeRegistry.BridgeContext.empty());
            registered = plan != null && "configspec-configure".equals(plan.bridgeId)
                    && plan.resolved();
        } catch (Throwable t) {
            registered = false;
        }
        boolean generationOk = true;
        String generationNote = "skipped (stub bytes unreachable)";
        GapDef lazyDef = GAP_DEFS.get("forge-lazy-of");
        byte[] lazyStub = readStub(lazyDef.ownerInternal);
        if (lazyStub != null) {
            byte[] shadow = generateShadow(lazyDef, lazyStub,
                    NsmeBridgeConsumption.class.getClassLoader());
            generationOk = shadow != null && shadow.length > lazyStub.length
                    && new ClassReader(shadow).getClassName()
                            .equals(lazyDef.ownerInternal);
            generationNote = generationOk ? "exercised (real Lazy stub shadow)"
                    : "failed (shadow generation)";
        }
        return "NsmeBridgeConsumption self-test: " + (dispatchOk && registered
                && generationOk ? "PASS" : "FAIL") + " (dispatch=" + dispatchOk
                + " registered=" + registered + " generation=" + generationOk
                + "; " + generationNote + "; learned=" + LEARNED_GAPS + ")";
    }

    private NsmeBridgeConsumption() {
    }
}
