package nexus.render.opengl;

import nexus.core.NexusLogger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * F12: LWJGL2 固定管线 GL 调用 → 宿主 LWJGL3 转发引擎（编译期零依赖）。
 *
 * 宿主判定：按 profile 依次探测 org.lwjgl.opengl.GLxxC（LWJGL3 core 面，
 * 无上下文断言）→ org.lwjgl.opengl.GLxx（LWJGL3 兼容面 / 远古宿主的
 * LWJGL2 原生面——同名同签名直连）。R2-2 起该兜底候选若解析到自家
 * LWJGL2 垫片（org.lwjgl.opengl.GL11/GL13/GL20，实现 LWJGL2Shim 标记）
 * 则跳过——垫片即"宿主"会形成垫片→桥→GLDispatch→垫片的自转发死循环。
 * 三链全缺/仅自家垫片（dedicated server / headless harness）= 无宿主：
 * 每个方法**首次**调用记一条 WARN 降级日志后安全吞掉调用（模组存活、
 * 绝不抛出），后续同方法静默降级（计数继续累计）。
 *
 * 转发机制：反射解析目标静态方法（按实参类型打分：基本类型/同族引用精确
 * 优先），unreflect 成 MethodHandle 后泛化 (Object[])Object 展开句柄并
 * 按签名缓存——热路径零重复反射，GL 参数装箱由 asType 一次性适配。
 * 宿主侧运行期失败（无 GL 上下文/驱动拒绝）与签名缺失同样走降级，
 * 崩溃面封死在引擎层。
 */
public final class GLDispatch {

    /** GL profile 标识（对应 LWJGL2 的 GL11/GL13/GL20 类面）。 */
    public static final String PROFILE_GL11 = "GL11";
    public static final String PROFILE_GL13 = "GL13";
    public static final String PROFILE_GL20 = "GL20";

    /** profile -> 宿主类候选（GLxxC 优先，GLxx 兜底）。 */
    private static final String[][] HOST_CANDIDATES = {
            {PROFILE_GL11, "org.lwjgl.opengl.GL11C", "org.lwjgl.opengl.GL11"},
            {PROFILE_GL13, "org.lwjgl.opengl.GL13C", "org.lwjgl.opengl.GL13"},
            {PROFILE_GL20, "org.lwjgl.opengl.GL20C", "org.lwjgl.opengl.GL20"},
    };

    /** 无宿主哨兵（ConcurrentHashMap 不接受 null 值）。 */
    private static final Class<?> ABSENT = NoHost.class;

    /** profile -> 已解析宿主类（含 ABSENT 哨兵）。 */
    private static final Map<String, Class<?>> HOSTS = new ConcurrentHashMap<>();

    /** host#method/argc/argTypes -> 展开转发句柄缓存。 */
    private static final Map<String, MethodHandle> HANDLES = new ConcurrentHashMap<>();

    /** 已记过一次性降级日志的 profile#method 键集。 */
    private static final Set<String> DEGRADED_LOGGED = ConcurrentHashMap.newKeySet();

    private static final AtomicLong FORWARDED = new AtomicLong();
    private static final AtomicLong DEGRADED = new AtomicLong();
    private static final AtomicLong DROPPED_AFTER_LOG = new AtomicLong();

    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private GLDispatch() {
    }

    /** 哨兵类型：仅用于 ConcurrentHashMap 的"无宿主"标记。 */
    private static final class NoHost {
        private NoHost() {
        }
    }

    /** 解析结果：目标方法 + 是否需固定元数（调用方显式传变长数组时）。 */
    private static final class Resolution {
        final Method method;
        final boolean explicitVarargsArray;

        Resolution(Method method, boolean explicitVarargsArray) {
            this.method = method;
            this.explicitVarargsArray = explicitVarargsArray;
        }
    }

    // ==================== 宿主探测 ====================

    /** 该 profile 是否有可转发的宿主 GL 类。 */
    public static boolean available(String profile) {
        return host(profile) != ABSENT;
    }

    /** 宿主类（无则 null）——GL_ 常量核对等只读消费方使用。 */
    public static Class<?> hostClass(String profile) {
        Class<?> resolved = host(profile);
        return resolved == ABSENT ? null : resolved;
    }

    /** 探测全部 profile 并返回证据描述（"GL11=org.lwjgl.opengl.GL11C ..."）。 */
    public static String probeAndDescribe() {
        StringBuilder sb = new StringBuilder(64);
        for (String[] candidate : HOST_CANDIDATES) {
            Class<?> resolved = host(candidate[0]);
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(candidate[0]).append('=');
            sb.append(resolved == ABSENT ? "absent" : resolved.getName());
        }
        return sb.toString();
    }

    /** profile -> 宿主类（记忆化；GLxxC 缺则试 GLxx；全缺记 ABSENT）。 */
    private static Class<?> host(String profile) {
        Class<?> resolved = HOSTS.get(profile);
        if (resolved != null) {
            return resolved;
        }
        for (String[] candidate : HOST_CANDIDATES) {
            if (!candidate[0].equals(profile)) {
                continue;
            }
            for (int i = 1; i < candidate.length; i++) {
                try {
                    Class<?> found = Class.forName(candidate[i], false,
                            GLDispatch.class.getClassLoader());
                    if (LWJGL2Shim.class.isAssignableFrom(found)) {
                        continue; // 自家 LWJGL2 垫片（R2-2）非宿主——跳过，防自转发递归
                    }
                    return HOSTS.putIfAbsent(profile, found) == null ? found
                            : HOSTS.get(profile);
                } catch (ClassNotFoundException noLwjgl) {
                    // 候选链继续（GL11C -> GL11）
                } catch (LinkageError brokenHost) {
                    // 损坏的宿主 LWJGL（缺 natives 等）按缺失处理，绝不反噬
                }
            }
        }
        HOSTS.putIfAbsent(profile, ABSENT);
        return ABSENT;
    }

    // ==================== 转发 ====================

    /**
     * void 语义转发：宿主有真实 GL 类则转发（true）；无宿主/签名缺失/
     * 运行期失败则降级（false，调用被安全吞掉，仅首次记 WARN）。
     */
    public static boolean call(String profile, String method, Object... args) {
        Class<?> target = host(profile);
        if (target == ABSENT) {
            degrade(profile, method, "host carries no LWJGL GL class");
            return false;
        }
        try {
            MethodHandle spread = handle(target, method, args);
            if (spread == null) {
                degrade(profile, method, "no matching static signature on " + target.getName());
                return false;
            }
            spread.invoke(args);
            FORWARDED.incrementAndGet();
            return true;
        } catch (Throwable hostRejected) {
            // 无 GL 上下文 / 驱动拒绝 / 句柄调用异常 → 降级而非崩溃
            degrade(profile, method, "host call rejected: " + hostRejected);
            return false;
        }
    }

    /**
     * 带返回值转发：转发成功返回宿主结果；降级路径返回 fallback
     * （宿主合法返回 null 时同样落 fallback，保持调用方安全缺省）。
     */
    @SuppressWarnings("unchecked")
    public static <T> T callFor(String profile, String method, T fallback, Object... args) {
        Class<?> target = host(profile);
        if (target == ABSENT) {
            degrade(profile, method, "host carries no LWJGL GL class");
            return fallback;
        }
        try {
            MethodHandle spread = handle(target, method, args);
            if (spread == null) {
                degrade(profile, method, "no matching static signature on " + target.getName());
                return fallback;
            }
            Object out = spread.invoke(args);
            FORWARDED.incrementAndGet();
            return out == null ? fallback : (T) out;
        } catch (Throwable hostRejected) {
            degrade(profile, method, "host call rejected: " + hostRejected);
            return fallback;
        }
    }

    // ==================== 句柄解析与缓存 ====================

    /** 解析并缓存展开句柄；无兼容静态方法返回 null（调用方走降级）。 */
    private static MethodHandle handle(Class<?> target, String method, Object... args) {
        Class<?>[] argTypes = erasedTypes(args);
        String key = target.getName() + '#' + method + '/' + args.length + keyOf(argTypes);
        MethodHandle cached = HANDLES.get(key);
        if (cached != null) {
            return cached;
        }
        Resolution resolved = findStatic(target, method, argTypes);
        if (resolved == null) {
            return null;
        }
        try {
            MethodHandle direct = LOOKUP.unreflect(resolved.method);
            if (resolved.explicitVarargsArray) {
                // 调用方显式传数组（形如 glShaderSource(shader, CharSequence[])）：
                // 变长收集句柄需固定元数（数组直接作尾参，不做收集）
                direct = direct.asFixedArity();
            }
            MethodHandle spread = direct
                    .asType(MethodType.genericMethodType(args.length))
                    .asSpreader(Object[].class, args.length);
            MethodHandle raced = HANDLES.putIfAbsent(key, spread);
            return raced != null ? raced : spread;
        } catch (Exception typeAdaptationFailed) {
            return null;
        }
    }

    /** 实参类型折叠（包装类→基本类型：GL API 标量参数全为基本类型）。 */
    private static Class<?>[] erasedTypes(Object[] args) {
        if (args.length == 0) {
            return EMPTY_TYPES;
        }
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof Integer) {
                types[i] = int.class;
            } else if (arg instanceof Float) {
                types[i] = float.class;
            } else if (arg instanceof Double) {
                types[i] = double.class;
            } else if (arg instanceof Long) {
                types[i] = long.class;
            } else if (arg instanceof Boolean) {
                types[i] = boolean.class;
            } else if (arg instanceof Byte) {
                types[i] = byte.class;
            } else if (arg instanceof Short) {
                types[i] = short.class;
            } else if (arg instanceof Character) {
                types[i] = char.class;
            } else if (arg == null) {
                types[i] = void.class; // null 实参：通配标记（可承接任意引用形参）
            } else {
                types[i] = arg.getClass();
            }
        }
        return types;
    }

    /** 在宿主类公开静态方法中按实参类型打分选优（精确 3 分；变长收集形态降 1 分）。 */
    private static Resolution findStatic(Class<?> target, String method, Class<?>[] argTypes) {
        Resolution best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Method candidate : target.getMethods()) {
            if (!candidate.getName().equals(method)
                    || !Modifier.isStatic(candidate.getModifiers())) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length != argTypes.length) {
                continue;
            }
            if (!candidate.isVarArgs()) {
                int score = compatibilityScore(params, argTypes);
                if (score > bestScore) {
                    best = new Resolution(candidate, false);
                    bestScore = score;
                }
                continue;
            }
            // 变长形态（LWJGL3 glShaderSource(int, CharSequence...) 之类）：
            // 尾参是实参数组 → asFixedArity 直接入参；尾参是组件类型单值 →
            // unreflect 的收集句柄经 asType 自动收集
            int arrayScore = compatibilityScore(params, argTypes);
            if (arrayScore > bestScore) {
                best = new Resolution(candidate, true);
                bestScore = arrayScore;
            }
            int collectedScore = varargsCollectedScore(params, argTypes);
            if (collectedScore > bestScore) {
                best = new Resolution(candidate, false);
                bestScore = collectedScore;
            }
        }
        return best;
    }

    /** 形参-实参兼容打分；不兼容返回 MIN_VALUE（该候选出局）。 */
    private static int compatibilityScore(Class<?>[] params, Class<?>[] argTypes) {
        int score = 0;
        for (int i = 0; i < params.length; i++) {
            Class<?> param = params[i];
            Class<?> arg = argTypes[i];
            if (arg == void.class) {
                if (param.isPrimitive()) {
                    return Integer.MIN_VALUE; // null 不可落入基本类型形参
                }
                score += 1;
            } else if (param == arg
                    || (!param.isPrimitive() && param.isAssignableFrom(arg))) {
                score += 3;
            } else {
                return Integer.MIN_VALUE;
            }
        }
        return score;
    }

    /** 变长收集形态打分：固定段按 3 分计、收集段按 2 分计并总扣 1（劣于精确签名）。 */
    private static int varargsCollectedScore(Class<?>[] params, Class<?>[] argTypes) {
        int fixed = params.length - 1;
        if (fixed > argTypes.length) {
            return Integer.MIN_VALUE;
        }
        int score = -1;
        for (int i = 0; i < fixed; i++) {
            Class<?> param = params[i];
            Class<?> arg = argTypes[i];
            if (arg == void.class) {
                if (param.isPrimitive()) {
                    return Integer.MIN_VALUE;
                }
                score += 1;
            } else if (param == arg
                    || (!param.isPrimitive() && param.isAssignableFrom(arg))) {
                score += 3;
            } else {
                return Integer.MIN_VALUE;
            }
        }
        Class<?> component = params[fixed].getComponentType();
        for (int i = fixed; i < argTypes.length; i++) {
            Class<?> arg = argTypes[i];
            if (arg == void.class) {
                if (component.isPrimitive()) {
                    return Integer.MIN_VALUE;
                }
                score += 1;
            } else if (component == arg
                    || (!component.isPrimitive() && component.isAssignableFrom(arg))) {
                score += 2;
            } else {
                return Integer.MIN_VALUE;
            }
        }
        return score;
    }

    private static String keyOf(Class<?>[] types) {
        StringBuilder sb = new StringBuilder(types.length * 12);
        for (Class<?> type : types) {
            sb.append(',').append(type.getName());
        }
        return sb.toString();
    }

    // ==================== 降级与证据 ====================

    /** 降级记账 + 每方法一次的明确 WARN（F12-GL-DEGRADE 证据行）。 */
    private static void degrade(String profile, String method, String why) {
        DEGRADED.incrementAndGet();
        String key = profile + '#' + method;
        if (DEGRADED_LOGGED.add(key)) {
            NexusLogger.warn("F12-GL-DEGRADE " + key + ": " + why
                    + "; legacy fixed-pipeline call is a no-op (render mod degrades, not crashes)");
        } else {
            DROPPED_AFTER_LOG.incrementAndGet();
        }
    }

    public static long forwardedCount() {
        return FORWARDED.get();
    }

    public static long degradedCount() {
        return DEGRADED.get();
    }

    /** 已记过一次性日志的方法数（覆盖矩阵降级面规模）。 */
    public static int degradedMethodCount() {
        return DEGRADED_LOGGED.size();
    }

    /** 证据摘要。 */
    public static String describe() {
        return "dispatch profiles[" + probeAndDescribe() + "] forwarded=" + FORWARDED.get()
                + " degraded=" + DEGRADED.get() + " (loggedMethods=" + DEGRADED_LOGGED.size()
                + " silentAfterLog=" + DROPPED_AFTER_LOG.get() + ")";
    }
}
