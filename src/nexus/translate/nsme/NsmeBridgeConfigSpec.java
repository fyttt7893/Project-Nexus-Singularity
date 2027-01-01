package nexus.translate.nsme;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import nexus.core.NexusLogger;

/**
 * NsmeBridgeConfigSpec（R4-2 / SA-4.2）：ForgeConfigSpec$Builder.configure 缺员桥
 * （V9.6 R4 新建，SA-4.2 名下）。
 *
 * 真实失败面（results/dual_end/dual_1.16.5.json 等 4 宿主 8 端实录，逐字）：
 *  - TConstruct-1.16.5-3.3.4.335.jar（BOTH_FAIL × 4 宿主，两端同根）：
 *      NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair
 *      net.minecraftforge.common.ForgeConfigSpec$Builder.configure(java.util.function.Function)'
 *      @ slimeknights.tconstruct.common.config.Config.&lt;clinit&gt;(Config.java:386)
 *  - 根因：内核桩 ForgeConfigSpec.Builder（src/net/minecraftforge/common/ForgeConfigSpec.java，
 *    既有文件——非本代理领地，禁改）有 define/defineInRange 面，但缺真实 Forge API 成员
 *    {@code <T> Pair<T, ForgeConfigSpec> configure(Function<Builder, T> consumer)}。
 *
 * 本桥（互补定位，与 NsmeBridgeForgeNetwork 同哲学）：
 *  1. {@link #isConfigureGap(String)}：诊断检测器——NSME 命中 Builder.configure 时实锤。
 *  2. {@link #configureBridge(Object, java.util.function.Function)}：Object 容忍实现——
 *     桩侧重载/反射重试可直调：apply 消费者 → builder.build()（反射）→
 *     commons-lang3 Pair.of(result, spec)（Pair 经 TCCL 反射构造——内核域不硬引用
 *     可下沉类，split-kernel-api 硬冲突审计约束）。
 *  3. {@link #stubSignatureSpec()}：桩签名修正规格（桩 owner/主代理按此在 Builder 补
 *     真实泛型成员；R4-2 REQUESTS #1）。
 *
 * 红线遵守：不修改既有桩（ForgeConfigSpec.java 非本任务领地）；本类只新增。
 */
public final class NsmeBridgeConfigSpec {

    /** 缺员 owner（内核桩域，binary FQCN）。 */
    public static final String BUILDER_OWNER =
            "net.minecraftforge.common.ForgeConfigSpec$Builder";

    /** 缺员 owner（internal 形态，NsmeBridgeRegistry.MissingSymbol.owner 同口径）。 */
    public static final String BUILDER_OWNER_INTERNAL =
            "net/minecraftforge/common/ForgeConfigSpec$Builder";

    /** TConstruct 真实 NSME 消息（dual_1.16.5.json 逐字，检测器正例）。 */
    private static final String REAL_DIAGNOSTIC =
            "load failed: java.lang.NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair "
                    + "net.minecraftforge.common.ForgeConfigSpec$Builder.configure("
                    + "java.util.function.Function)' | nexus-probe-tconstruct//slimeknights."
                    + "tconstruct.common.config.Config.<clinit>(Config.java:386)";

    // ================= 缺员检测 =================

    /**
     * 检测诊断是否为 Builder.configure 缺员（NSME 形态，参数泛型擦除后 desc 恒为
     * {@code (Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;}；
     * 检测按 owner+name 实锤、desc 相符加分——与 {@link #configureGapSymbol} 二选一消费）。
     */
    public static boolean isConfigureGap(String diagnostic) {
        return configureGapSymbol(diagnostic) != null;
    }

    /**
     * 解析诊断中的 configure 缺员符号；非本族（name/owner 不符或形态不可解析）返回 null。
     * 返回的 MissingSymbol 可直接入 NsmeBridgeRegistry 家族细分（classify = MODLIB_API
     * 亚族——内核桩域 owner 长路径实测归类）。
     */
    public static NsmeBridgeRegistry.MissingSymbol configureGapSymbol(String diagnostic) {
        NsmeBridgeRegistry.MissingSymbol s = NsmeBridgeRegistry.parse(diagnostic);
        if (s == null || s.field || !"configure".equals(s.name)) {
            return null;
        }
        if (!BUILDER_OWNER_INTERNAL.equals(s.owner)) {
            return null;
        }
        return s;
    }

    // ================= Object 容忍桥（TConstruct 真实调用面） =================

    /**
     * configure 的命名空间/加载器无关实现：
     *  1. consumer.apply(builder) —— 消费者在 builder 上完成 define 面（真实语义：
     *     Forge Builder.configure 由消费者驱动定义树，返回其结果 T）；
     *  2. builder.build()（反射定位无参 build —— 真实语义：封口 spec 并落盘加载）；
     *  3. commons-lang3 Pair.of(T, ForgeConfigSpec)（TCCL 反射构造；Pair 类不可达时
     *     warn + 返回 null —— 绝不臆造替代容器）。
     *
     * @param builder 任意加载器中的 ForgeConfigSpec$Builder 实例（obf/mojmap 桩域均可）
     * @param consumer 定义消费者（Function 形态，参数按 Object 动态接收）
     * @return Pair 实例（commons-lang3 真类）；不可达时 null（日志已落盘）
     */
    public static Object configureBridge(Object builder,
            java.util.function.Function<Object, ?> consumer) {
        if (builder == null || consumer == null) {
            NexusLogger.warn("NsmeBridgeConfigSpec.configureBridge: null builder/consumer "
                    + "(" + (builder == null) + "/" + (consumer == null) + "); returning null");
            return null;
        }
        Object applied;
        try {
            applied = consumer.apply(builder);
        } catch (Throwable consumerFailure) {
            NexusLogger.warn("NsmeBridgeConfigSpec.configureBridge: consumer threw "
                    + consumerFailure);
            return null;
        }
        Object spec = buildReflectively(builder);
        Object pair = pairOf(applied, spec);
        NexusLogger.info("NsmeBridgeConfigSpec.configureBridge: builder="
                + builder.getClass().getName() + " applied="
                + (applied == null ? "null" : applied.getClass().getName())
                + " spec=" + (spec == null ? "unbuilt" : "built") + " pair="
                + (pair == null ? "unavailable(Pair unreachable)" : "ok"));
        return pair;
    }

    /** 反射定位无参 build() 并调用；缺失/失败返回 null（warn 落盘，不吞栈）。 */
    private static Object buildReflectively(Object builder) {
        try {
            Method build = null;
            for (Method m : builder.getClass().getMethods()) {
                if ("build".equals(m.getName()) && m.getParameterCount() == 0) {
                    build = m;
                    break;
                }
            }
            if (build == null) {
                NexusLogger.warn("NsmeBridgeConfigSpec: no no-arg build() on "
                        + builder.getClass().getName());
                return null;
            }
            return build.invoke(builder);
        } catch (Throwable reflectiveFailure) {
            NexusLogger.warn("NsmeBridgeConfigSpec: build() failed ("
                    + reflectiveFailure.getClass().getSimpleName() + ")");
            return null;
        }
    }

    /** commons-lang3 Pair.of(T, U)（TCCL 反射）；不可达返回 null。 */
    private static Object pairOf(Object left, Object right) {
        try {
            Class<?> pair = Thread.currentThread().getContextClassLoader()
                    .loadClass("org.apache.commons.lang3.tuple.Pair");
            Method of = pair.getMethod("of", Object.class, Object.class);
            return of.invoke(null, left, right);
        } catch (Throwable pairUnavailable) {
            NexusLogger.warn("NsmeBridgeConfigSpec: commons-lang3 Pair unreachable ("
                    + pairUnavailable.getClass().getSimpleName() + "); returning null pair");
            return null;
        }
    }

    // ================= 桩签名修正规格（桩 owner/主代理消费） =================

    /**
     * 桩签名修正规格：[stubOwner, methodName, missingRealDesc, bridgeObjectDesc]。
     *  - missingRealDesc：真实 Forge 成员（应在 Builder 上补的泛型方法，形参
     *    Function&lt;Builder,T&gt; 擦除形态，返回 commons-lang3 Pair）；
     *  - bridgeObjectDesc：本桥 Object 容忍形态（桩重载可委托 {@link #configureBridge}）。
     */
    public static List<String> stubSignatureSpec() {
        List<String> spec = new ArrayList<>();
        spec.add(BUILDER_OWNER);
        spec.add("configure");
        spec.add("(Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;");
        spec.add("(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;");
        return spec;
    }

    // ================= 自检 =================

    /** 自检：规格 + 检测器（真实正例/负例）+ 行为子测（桩+Pair 可达时执行，否则跳过）。 */
    public static String selfTest() {
        List<String> spec = stubSignatureSpec();
        boolean specOk = spec.size() == 4 && BUILDER_OWNER.equals(spec.get(0))
                && "configure".equals(spec.get(1))
                && spec.get(2).equals("(Ljava/util/function/Function;"
                        + ")Lorg/apache/commons/lang3/tuple/Pair;")
                && spec.get(3).startsWith("(Ljava/lang/Object;");
        boolean detectorOk = isConfigureGap(REAL_DIAGNOSTIC)
                && !isConfigureGap("java.lang.NoSuchMethodError: 'net.minecraftforge.common."
                        + "ForgeConfigSpec$Builder comment(java.lang.String)'")
                && !isConfigureGap(null)
                && configureGapSymbol(REAL_DIAGNOSTIC) != null
                && configureGapSymbol(REAL_DIAGNOSTIC).desc.equals(
                        "(Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;");
        boolean behaviorOk = true;
        String behaviorNote = "skipped (stub/Pair unreachable)";
        Class<?> builderClass = load(BUILDER_OWNER);
        Class<?> pairClass = load("org.apache.commons.lang3.tuple.Pair");
        if (builderClass != null && pairClass != null) {
            try {
                Object builder = builderClass.getDeclaredConstructor().newInstance();
                final Object[] held = new Object[1];
                java.util.function.Function<Object, Object> defineOne = b -> {
                    try {
                        held[0] = b.getClass().getMethod("define", String.class, Object.class)
                                .invoke(b, "r42.probe", Boolean.TRUE);
                    } catch (ReflectiveOperationException defineFailure) {
                        throw new IllegalStateException(defineFailure);
                    }
                    return held[0];
                };
                Object pair = configureBridge(builder, defineOne);
                boolean leftOk = pair != null && pairClass.isInstance(pair)
                        && pairClass.getMethod("getLeft").invoke(pair) == held[0];
                boolean rightOk = pair != null
                        && pairClass.getMethod("getRight").invoke(pair) != null;
                behaviorOk = leftOk && rightOk;
                behaviorNote = "exercised (real Builder + commons-lang3 Pair)";
            } catch (Throwable behaviorFailure) {
                behaviorOk = false;
                behaviorNote = "failed: " + behaviorFailure;
            }
        }
        return "NsmeBridgeConfigSpec self-test: " + (specOk && detectorOk && behaviorOk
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

    private NsmeBridgeConfigSpec() {
    }
}
