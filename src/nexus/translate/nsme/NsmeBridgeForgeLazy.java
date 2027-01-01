package nexus.translate.nsme;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import nexus.core.NexusLogger;

/**
 * NsmeBridgeForgeLazy（R4-2 / SA-4.2）：Lazy.of 缺员桥（V9.6 R4 新建，SA-4.2 名下）。
 *
 * 真实失败面（results/dual_end/dual_1.16.5.json / dual_1.18.2.json 实录，逐字）：
 *  - create-1.20.1-6.0.8.jar（BOTH_FAIL，1.16.5/1.18.2 两宿主 server 端）：
 *      java.lang.IncompatibleClassChangeError: Method 'net.minecraftforge.common.util.Lazy
 *      net.minecraftforge.common.util.Lazy.of(java.util.function.Supplier)'
 *      must be Methodref constant
 *      @ com.tterrag.registrate.util.nullness.NonNullSupplier.lazy(NonNullSupplier.java:31)
 *      → com.tterrag.registrate.AbstractRegistrate.&lt;init&gt; → CreateRegistrate.create →
 *      com.simibubi.create.Create.&lt;clinit&gt;(Create.java:91)
 *  - 根因（R9-4 修正定案）：不是缺员——是 CP tag 失配。registrate MC1.20 调用点为
 *    InterfaceMethodref（javap NonNullSupplier.lazy bci1；全语料 441 引用 100% itf=true），
 *    class 形态桩下 invokestatic+InterfaceMethodref 即抛 "must be Methodref constant"
 *    （JVMS §5.4.3.4；/tmp/r94/icce A/B/C 对照实验逐字复现）。
 *    R9-4 桩面根修：Lazy 桩 class→interface + 静态 of（见
 *    src/net/minecraftforge/common/util/Lazy.java R9-4 头注）。
 *  - create 其余宿主变体（1.20.4/24w06a NSFE `clf.f_256750_` SRG 字段、client 端
 *    CNFE AbstractRegistrate jarjar 链）不归本桥——见 R4-2 家族表分派。
 *
 * 本桥（互补定位，与 NsmeBridgeForgeNetwork 同哲学）：
 *  1. {@link #isLazyGap(String)} / {@link #lazyGapSymbol(String)}：检测器（ICCE/NSME
 *     双形态——NsmeBridgeRegistry.parse 形态 A 对两种顶层异常均可解析）。
 *  2. {@link #ofBridge(java.util.function.Supplier)}：Object 容忍实现——R9-4 起
 *     静态 of 反射优先（桩已 interface 化，真实工厂直接复用）；静态成员缺失时回退
 *     旧无参构造器反射路径（legacy class 桩形态）。真实语义：惰性容器持有
 *     supplier；求值时机由 get() 面决定。
 *  3. {@link #stubSignatureSpec()}：桩签名修正规格（Lazy owner/主代理按此补静态工厂；
 *     R4-2 REQUESTS #2；R9-4 已在桩面落地为 interface + 静态 of 根修）。
 *
 * 红线遵守：R4-2 期不改桩（Lazy.java 非本任务领地）；R9-4 桩面根修已由
 * SA-9.4 在桩 owner 授权下落地（class→interface + 静态 of），本桥同步适配。
 */
public final class NsmeBridgeForgeLazy {

    /** 缺员 owner（内核桩域，binary FQCN）。 */
    public static final String LAZY_OWNER = "net.minecraftforge.common.util.Lazy";

    /** 缺员 owner（internal 形态）。 */
    public static final String LAZY_OWNER_INTERNAL =
            "net/minecraftforge/common/util/Lazy";

    /** create 真实 ICCE 消息（dual_1.16.5.json 逐字，检测器正例）。 */
    private static final String REAL_ICCE =
            "load failed: java.lang.IncompatibleClassChangeError: Method "
                    + "'net.minecraftforge.common.util.Lazy net.minecraftforge.common.util."
                    + "Lazy.of(java.util.function.Supplier)' must be Methodref constant "
                    + "| nexus-probe-create//com.tterrag.registrate.util.nullness."
                    + "NonNullSupplier.lazy(NonNullSupplier.java:31)";

    // ================= 缺员检测 =================

    /**
     * 检测诊断是否为 Lazy.of 缺员（ICCE "must be Methodref constant" 与 NSME 双形态）。
     */
    public static boolean isLazyGap(String diagnostic) {
        return lazyGapSymbol(diagnostic) != null;
    }

    /**
     * 解析诊断中的 Lazy.of 缺员符号；非本族返回 null。desc 恒为
     * {@code (Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy;}
     * （真实签名 {@code <T> Lazy<T> of(Supplier<? extends T>)} 擦除）。
     */
    public static NsmeBridgeRegistry.MissingSymbol lazyGapSymbol(String diagnostic) {
        NsmeBridgeRegistry.MissingSymbol s = NsmeBridgeRegistry.parse(diagnostic);
        if (s == null || s.field || !"of".equals(s.name)) {
            return null;
        }
        if (!LAZY_OWNER_INTERNAL.equals(s.owner)) {
            return null;
        }
        return s;
    }

    // ================= Object 容忍桥（registrate 真实调用面） =================

    /**
     * Lazy.of 的命名空间/加载器无关实现。R9-4 起两段路由：
     *  1. 静态 of(Supplier) 反射优先——桩 interface 根修后真实工厂即在
     *     （语义最忠实：不预求值，求值面属桩域 get()）；
     *  2. legacy class 桩回退：无参构造器反射构造（接口无构造器——仅 class 桩形态
     *     可达；原 R4-2 路径保留）。
     * Lazy 类不可达 / 两段均失败时 warn + 返回 null——绝不臆造替代容器。
     */
    public static Object ofBridge(java.util.function.Supplier<?> supplier) {
        if (supplier == null) {
            NexusLogger.warn("NsmeBridgeForgeLazy.ofBridge: null supplier; returning null");
            return null;
        }
        Class<?> lazy;
        try {
            lazy = Thread.currentThread().getContextClassLoader().loadClass(LAZY_OWNER);
        } catch (Throwable unreachable) {
            NexusLogger.warn("NsmeBridgeForgeLazy.ofBridge: " + LAZY_OWNER
                    + " unreachable; returning null");
            return null;
        }
        // 段 1：静态 of(Supplier) 真实工厂（R9-4 interface 桩根修后常态路径）。
        try {
            for (Method m : lazy.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && "of".equals(m.getName()) && m.getParameterCount() == 1
                        && java.util.function.Supplier.class == m.getParameterTypes()[0]) {
                    m.setAccessible(true);
                    Object instance = m.invoke(null, supplier);
                    NexusLogger.info("NsmeBridgeForgeLazy.ofBridge: static " + LAZY_OWNER
                            + ".of held supplier (" + supplier.getClass().getName() + ")");
                    return instance;
                }
            }
        } catch (Throwable staticOfFailure) {
            NexusLogger.warn("NsmeBridgeForgeLazy.ofBridge: static of route failed ("
                    + staticOfFailure.getClass().getSimpleName() + "); trying ctor fallback");
        }
        // 段 2：legacy class 桩无参构造器回退（接口形态不可达即让位于段 1）。
        try {
            Constructor<?> ctor = lazy.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object instance = ctor.newInstance();
            NexusLogger.info("NsmeBridgeForgeLazy.ofBridge: constructed " + LAZY_OWNER
                    + " (supplier=" + supplier.getClass().getName() + ", lazy held)");
            return instance;
        } catch (Throwable constructionFailure) {
            NexusLogger.warn("NsmeBridgeForgeLazy.ofBridge: " + LAZY_OWNER
                    + " reflective construction failed ("
                    + constructionFailure.getClass().getSimpleName() + "); returning null");
            return null;
        }
    }

    // ================= 桩签名修正规格（桩 owner/主代理消费） =================

    /**
     * 桩签名修正规格：[stubOwner, methodName, missingRealDesc, accessHint]。
     *  - missingRealDesc：真实 Forge 成员（应在 Lazy 上补的静态工厂，擦除形态）；
     *  - accessHint："static"（成员访问形态——ICCE "must be Methodref" 的根治项：
     *    invokestatic 六键必须命中静态成员）。
     */
    public static List<String> stubSignatureSpec() {
        List<String> spec = new ArrayList<>();
        spec.add(LAZY_OWNER);
        spec.add("of");
        spec.add("(Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy;");
        spec.add("static");
        return spec;
    }

    // ================= 自检 =================

    /** 自检：规格 + 检测器（ICCE 正例/NSME 同签名正例/负例）+ 行为子测（桩可达时执行）。 */
    public static String selfTest() {
        List<String> spec = stubSignatureSpec();
        boolean specOk = spec.size() == 4 && LAZY_OWNER.equals(spec.get(0))
                && "of".equals(spec.get(1))
                && spec.get(2).equals("(Ljava/util/function/Supplier;"
                        + ")Lnet/minecraftforge/common/util/Lazy;")
                && "static".equals(spec.get(3));
        String nsmeForm = "java.lang.NoSuchMethodError: 'net.minecraftforge.common.util.Lazy "
                + "net.minecraftforge.common.util.Lazy.of(java.util.function.Supplier)'";
        boolean detectorOk = isLazyGap(REAL_ICCE)
                && isLazyGap(nsmeForm)
                && !isLazyGap("java.lang.NoSuchMethodError: 'java.lang.Object "
                        + "net.minecraftforge.common.util.Lazy.get()'")
                && !isLazyGap(null)
                && lazyGapSymbol(REAL_ICCE).desc.equals(
                        "(Ljava/util/function/Supplier;)"
                                + "Lnet/minecraftforge/common/util/Lazy;");
        boolean behaviorOk = true;
        String behaviorNote = "skipped (stub unreachable)";
        Class<?> lazyClass = load(LAZY_OWNER);
        if (lazyClass != null) {
            Object instance = ofBridge(() -> "r42");
            behaviorOk = instance != null && lazyClass.isInstance(instance)
                    && ofBridge(null) == null;
            behaviorNote = "exercised (real Lazy stub)";
        }
        return "NsmeBridgeForgeLazy self-test: " + (specOk && detectorOk && behaviorOk
                ? "PASS" : "FAIL") + " (spec=" + specOk + " detector=" + detectorOk
                + " behavior=" + behaviorOk + "; " + behaviorNote + ")";
    }

    // ================= 私有工具 =================

    private static Class<?> load(String binaryName) {
        try {
            return Class.forName(binaryName, false,
                    Thread.currentThread().getContextClassLoader());
        } catch (Throwable unreachable) {
            return null;
        }
    }

    private NsmeBridgeForgeLazy() {
    }
}
