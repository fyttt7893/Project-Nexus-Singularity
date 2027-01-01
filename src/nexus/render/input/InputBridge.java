package nexus.render.input;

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
 * F12: LWJGL2 Keyboard/Mouse → 宿主 GLFW 转发引擎（R3-13，编译期零 LWJGL 依赖）。
 *
 * 与 R2-2 GLDispatch 同构的降级语义，但作用于输入域（独立于 render/opengl 的
 * GL 域，避免与 GLDispatch/DisplayBridge 的 profile 混淆）：
 *   - 宿主判定：类路径存在 org.lwjgl.glfw.GLFW（反射探测一次并记忆；本仓库
 *     全域无 org.lwjgl.glfw 桩类，不存在 GLDispatch 那种"自家垫片自转发"
 *     风险，presence 即宿主）；LinkageError（缺 natives 的破损宿主）按缺失
 *     处理，绝不反噬。
 *   - 转发机制：按实参类型解析 GLFW 公开静态方法（打分制：基本类型装箱
 *     折叠 / 引用精确优先），unreflect 成 MethodHandle 后泛化
 *     (Object[])Object 展开句柄并按 op/argc/argTypes 缓存——热路径零重复
 *     反射。
 *   - 降级：无宿主 / 无窗口句柄 / 签名缺失 / 宿主运行期失败 → 每个 op
 *     **首次**调用记一条 F12-INPUT-DEGRADE WARN 后返回安全缺省（false / 0 /
 *     空转），后续同 op 静默降级（计数继续累计）。输入查询永不抛出、
 *     next() 恒 false——旧 mod 的事件轮询循环自然退出，绝不死循环或 NPE。
 *
 * 坐标语义：LWJGL2 Mouse 原点在左下（OpenGL 约定），GLFW 光标原点在左上；
 * 本桥负责 Y 翻转（cursorYFlipped / applyCursorPosition 均按窗口高度换算）。
 * 本类不持有任何 org.lwjgl.* 类型引用（含 LWJGL2 键码表——键码翻译知识
 * 归 org.lwjgl.input.Keyboard 桩，本桥只说 GLFW 键码）。
 */
public final class InputBridge {

    /** GLFW 常量（glfwGetKey/glfwGetMouseButton 返回值）。 */
    public static final int GLFW_RELEASE = 0;
    public static final int GLFW_PRESS = 1;

    /** GLFW 输入模式（glfwSetInputMode 的 cursor mode 面）。 */
    public static final int GLFW_CURSOR = 0x00033001;
    public static final int GLFW_CURSOR_NORMAL = 0x00033001;
    public static final int GLFW_CURSOR_DISABLED = 0x00033003;

    private static final String GLFW_CLASS = "org.lwjgl.glfw.GLFW";

    /** 无宿主哨兵（ConcurrentHashMap 不接受 null 值）。 */
    private static final Class<?> ABSENT = NoHost.class;

    /** 已解析宿主 GLFW 类（含 ABSENT 哨兵；惰性探测一次）。 */
    private static volatile Class<?> hostClass;
    private static boolean probed;

    /** op/argc/argTypes -> 展开转发句柄缓存。 */
    private static final Map<String, MethodHandle> HANDLES = new ConcurrentHashMap<>();

    /** 已记过一次性降级日志的 op 键集。 */
    private static final Set<String> DEGRADED_LOGGED = ConcurrentHashMap.newKeySet();

    private static final AtomicLong FORWARDED = new AtomicLong();
    private static final AtomicLong DEGRADED = new AtomicLong();
    private static final AtomicLong DROPPED_AFTER_LOG = new AtomicLong();

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    /** void 转发成功的返回哨兵（call 用 null 表达降级，void 成功需区分）。 */
    private static final Object VOID = new Object();

    private InputBridge() {
    }

    private static final class NoHost {
        private NoHost() {
        }
    }

    // ==================== 宿主探测 ====================

    /** 宿主是否携带 GLFW 类（探测一次并记忆；破损宿主按缺失处理）。 */
    public static boolean available() {
        return host() != ABSENT;
    }

    /** 后端名（证据面："glfw" / "headless"）。 */
    public static String backendName() {
        return available() ? "glfw" : "headless";
    }

    private static Class<?> host() {
        Class<?> resolved = hostClass;
        if (resolved != null) {
            return resolved;
        }
        synchronized (InputBridge.class) {
            if (!probed) {
                try {
                    resolved = Class.forName(GLFW_CLASS, false,
                            InputBridge.class.getClassLoader());
                } catch (ClassNotFoundException noGlfw) {
                    resolved = ABSENT; // dedicated server / headless harness
                } catch (LinkageError brokenHost) {
                    resolved = ABSENT; // 缺 natives 的破损宿主按缺失处理
                }
                hostClass = resolved;
                probed = true;
            }
            return hostClass;
        }
    }

    // ==================== 域 API（GLFW 输入面） ====================

    /**
     * 当前 GL 上下文窗口句柄（glfwGetCurrentContext）。
     * 无宿主 / 无上下文（GLFW 返回 0）→ 0；无上下文记一次性降级。
     */
    public static long currentWindow() {
        Object out = call("currentWindow");
        if (!(out instanceof Long)) {
            return 0L; // 已记降级（无宿主）；防御异常返回类型
        }
        long handle = (Long) out;
        if (handle == 0L) {
            degrade("currentWindow", "GLFW reports no current context");
        }
        return handle;
    }

    /** GLFW 键状态（glfwGetKey(window, key) == GLFW_PRESS）；降级恒 false。 */
    public static boolean isKeyDown(int glfwKey) {
        long window = currentWindow();
        if (window == 0L) {
            degrade("isKeyDown", "no GLFW window handle; keyboard query degrades to false");
            return false;
        }
        Object state = call("isKeyDown", window, glfwKey);
        return state instanceof Integer && (Integer) state == GLFW_PRESS;
    }

    /** GLFW 鼠标键状态（glfwGetMouseButton(window, button) == GLFW_PRESS）；降级恒 false。 */
    public static boolean isButtonDown(int button) {
        long window = currentWindow();
        if (window == 0L) {
            degrade("isButtonDown", "no GLFW window handle; mouse query degrades to false");
            return false;
        }
        Object state = call("isButtonDown", window, button);
        return state instanceof Integer && (Integer) state == GLFW_PRESS;
    }

    /** 光标 X（glfwGetCursorPos；GLFW 左上原点即 X 同向）；降级返回 fallback。 */
    public static int cursorX(int fallback) {
        double[] pos = cursorPos();
        return pos == null ? fallback : (int) pos[0];
    }

    /**
     * 光标 Y（LWJGL2 左下原点语义：GLFW 顶部 Y 按窗口高度翻转为 height - y）。
     * 降级返回 fallback。
     */
    public static int cursorYFlipped(int fallback) {
        double[] pos = cursorPos();
        if (pos == null) {
            return fallback;
        }
        Integer height = windowHeight();
        if (height == null || height <= 0) {
            return fallback;
        }
        return height - (int) pos[1];
    }

    /** 事件泵（glfwPollEvents；无宿主空转 + 一次性降级）。 */
    public static void pollEvents() {
        call("pollEvents");
    }

    /** 指针抓取模式（glfwSetInputMode CURSOR DISABLED/NORMAL；无宿主空转）。 */
    public static void applyGrabMode(boolean grab) {
        long window = currentWindow();
        if (window == 0L) {
            degrade("grabMode", "no GLFW window handle; cursor grab is a no-op");
            return;
        }
        call("grabMode", window, GLFW_CURSOR, grab ? GLFW_CURSOR_DISABLED : GLFW_CURSOR_NORMAL);
    }

    /**
     * 设置光标位置（LWJGL2 左下原点入参 → GLFW 左上原点：glfwY = 窗口高 - y）。
     * 无宿主空转 + 一次性降级。
     */
    public static void applyCursorPosition(int x, int yBottomOrigin) {
        long window = currentWindow();
        if (window == 0L) {
            degrade("cursorSet", "no GLFW window handle; cursor move is a no-op");
            return;
        }
        Integer height = windowHeight();
        if (height == null || height <= 0) {
            return; // windowSize 已记降级
        }
        call("cursorSet", window, (double) x, (double) (height - yBottomOrigin));
    }

    // ==================== 转发核心 ====================

    /**
     * 泛化转发：成功返回宿主结果（void 成功返回 VOID 哨兵）；
     * 降级返回 null（调用方给安全缺省）。
     */
    private static Object call(String op, Object... args) {
        Class<?> target = host();
        if (target == ABSENT) {
            degrade(op, "host carries no GLFW class");
            return null;
        }
        try {
            MethodHandle spread = handle(target, op, args);
            if (spread == null) {
                degrade(op, "no matching static signature on " + target.getName());
                return null;
            }
            Object out = spread.invoke(args);
            FORWARDED.incrementAndGet();
            return out == null ? VOID : out;
        } catch (Throwable hostRejected) {
            // 无窗口上下文 / GLFW 断言 / native 拒绝 → 降级而非崩溃
            degrade(op, "host call rejected: " + hostRejected);
            return null;
        }
    }

    /** glfwGetCursorPos 出参封装；降级返回 null。 */
    private static double[] cursorPos() {
        long window = currentWindow();
        if (window == 0L) {
            degrade("cursorPos", "no GLFW window handle; cursor position degrades to center");
            return null;
        }
        double[] x = new double[1];
        double[] y = new double[1];
        if (call("cursorPos", window, x, y) == null) {
            return null; // 已记降级
        }
        return new double[]{x[0], y[0]};
    }

    /** glfwGetWindowSize 高度出参；降级返回 null。 */
    private static Integer windowHeight() {
        long window = currentWindow();
        if (window == 0L) {
            degrade("windowSize", "no GLFW window handle; window size unknown");
            return null;
        }
        int[] w = new int[1];
        int[] h = new int[1];
        if (call("windowSize", window, w, h) == null) {
            return null; // 已记降级
        }
        return h[0];
    }

    /** GLFW op 名（call 消费）与反射方法名的映射。 */
    private static String glfwMethodName(String op) {
        switch (op) {
            case "currentWindow":   return "glfwGetCurrentContext";
            case "isKeyDown":       return "glfwGetKey";
            case "isButtonDown":    return "glfwGetMouseButton";
            case "cursorPos":       return "glfwGetCursorPos";
            case "windowSize":      return "glfwGetWindowSize";
            case "pollEvents":      return "glfwPollEvents";
            case "grabMode":        return "glfwSetInputMode";
            case "cursorSet":       return "glfwSetCursorPos";
            default:                return op;
        }
    }

    /** 解析并缓存展开句柄；无兼容静态方法返回 null（调用方走降级）。 */
    private static MethodHandle handle(Class<?> target, String op, Object... args) {
        Class<?>[] argTypes = erasedTypes(args);
        String key = op + '/' + args.length + keyOf(argTypes);
        MethodHandle cached = HANDLES.get(key);
        if (cached != null) {
            return cached;
        }
        Method found = findStatic(target, glfwMethodName(op), argTypes);
        if (found == null) {
            return null;
        }
        try {
            MethodHandle spread = LOOKUP.unreflect(found)
                    .asType(MethodType.genericMethodType(args.length))
                    .asSpreader(Object[].class, args.length);
            MethodHandle raced = HANDLES.putIfAbsent(key, spread);
            return raced != null ? raced : spread;
        } catch (Exception typeAdaptationFailed) {
            return null;
        }
    }

    /** 在宿主 GLFW 公开静态方法中按实参类型打分选优（精确 3 分；装箱折叠匹配 3 分）。 */
    private static Method findStatic(Class<?> target, String method, Class<?>[] argTypes) {
        Method best = null;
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
            int score = compatibilityScore(params, argTypes);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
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
            if (arg == void.class) { // null 实参通配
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
        return score;
    }

    /** 实参类型折叠（包装类→基本类型；GLFW API 标量参数全为基本类型）。 */
    private static Class<?>[] erasedTypes(Object[] args) {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof Integer) {
                types[i] = int.class;
            } else if (arg instanceof Long) {
                types[i] = long.class;
            } else if (arg instanceof Double) {
                types[i] = double.class;
            } else if (arg instanceof Float) {
                types[i] = float.class;
            } else if (arg instanceof Boolean) {
                types[i] = boolean.class;
            } else if (arg == null) {
                types[i] = void.class;
            } else {
                types[i] = arg.getClass();
            }
        }
        return types;
    }

    private static String keyOf(Class<?>[] types) {
        StringBuilder sb = new StringBuilder(types.length * 12);
        for (Class<?> type : types) {
            sb.append(',').append(type.getName());
        }
        return sb.toString();
    }

    // ==================== 降级与证据 ====================

    /** 降级记账 + 每 op 一次的明确 WARN（F12-INPUT-DEGRADE 证据行）。 */
    private static void degrade(String op, String why) {
        DEGRADED.incrementAndGet();
        if (DEGRADED_LOGGED.add(op)) {
            NexusLogger.warn("F12-INPUT-DEGRADE " + op + ": " + why
                    + "; input query runs with headless semantics (loop stays alive)");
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

    /** 已记过一次性日志的 op 数（降级面规模）。 */
    public static int degradedOpCount() {
        return DEGRADED_LOGGED.size();
    }

    /** 证据摘要。 */
    public static String describe() {
        return "input bridge backend=" + backendName()
                + " forwarded=" + FORWARDED.get() + " degraded=" + DEGRADED.get()
                + " (loggedOps=" + DEGRADED_LOGGED.size()
                + " silentAfterLog=" + DROPPED_AFTER_LOG.get() + ")";
    }
}
