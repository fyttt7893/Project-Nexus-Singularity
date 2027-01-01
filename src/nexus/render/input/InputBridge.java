package nexus.render.input;

import nexus.core.NexusLogger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.IntBuffer;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * F12: LWJGL2 Keyboard/Mouse → 宿主 GLFW 转发引擎（R3-13，编译期零 LWJGL 依赖；
 * R4-10 增补 GLFW 回调事件流）。
 *
 * R4-10 事件流（R3-13 REQUESTS #2 消账）：宿主携带 GLFW 类时反射注册
 * glfwSetKeyCallback/glfwSetMouseButtonCallback/glfwSetCursorPosCallback——
 * java.lang.reflect.Proxy 实现 I 回调接口（invoke 入队；其余方法
 * default-invoke 走宿主真实 libffi 闭包语义，绝不返回 0 伪指针破坏宿主既有
 * 回调）；注册优先经官方 GLFWKeyCallback.create(I) 包装（LWJGL 3.1→3.4
 * 签名面全兼容）。事件入每设备各有界队列（512，满丢最旧+计数）。
 * 无宿主/无窗口/宿主无回调面 → 队列恒空，next() false 语义不变（快照回退）。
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

    /** GLFW 常量（glfwGetKey/glfwGetMouseButton/glfwSetKeyCallback 的 action 值）。 */
    public static final int GLFW_RELEASE = 0;
    public static final int GLFW_PRESS = 1;
    public static final int GLFW_REPEAT = 2;

    /** GLFW 修饰键位（回调 mods 位域）。 */
    public static final int GLFW_MOD_SHIFT = 0x0001;
    public static final int GLFW_MOD_CONTROL = 0x0002;
    public static final int GLFW_MOD_ALT = 0x0004;
    public static final int GLFW_MOD_SUPER = 0x0008;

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

    // ==================== GLFW 回调事件流（R4-10） ====================

    /** 每设备事件队列容量（LWJGL2 键盘/鼠标各有独立事件缓冲；满丢最旧+计数）。 */
    public static final int EVENT_QUEUE_CAPACITY = 512;

    /** 事件种类。 */
    public static final int EVENT_KEY = 1;
    public static final int EVENT_BUTTON = 2;
    public static final int EVENT_MOVE = 3;

    /** 键盘事件队列（glfwSetKeyCallback 入队）。 */
    private static final BlockingQueue<Event> KEY_EVENTS =
            new ArrayBlockingQueue<>(EVENT_QUEUE_CAPACITY);

    /** 鼠标事件队列（glfwSetMouseButtonCallback/glfwSetCursorPosCallback 入队）。 */
    private static final BlockingQueue<Event> MOUSE_EVENTS =
            new ArrayBlockingQueue<>(EVENT_QUEUE_CAPACITY);

    private static final AtomicLong QUEUED = new AtomicLong();
    private static final AtomicLong DROPPED_OLDEST = new AtomicLong();

    /** 回调注册状态（成功后幂等；失败记忆化——宿主无回调面则永远走快照回退）。 */
    private static volatile boolean keyCallbackRegistered;
    private static volatile boolean mouseCallbacksRegistered;
    private static volatile boolean keyCallbackFailed;
    private static volatile boolean mouseCallbacksFailed;
    private static volatile boolean buttonCallbackInstalled;
    private static volatile boolean moveCallbackInstalled;

    /** 注册前宿主已挂的回调（释放时还原；null = 原本无）。 */
    private static Object prevKeyCallback;
    private static Object prevButtonCallback;
    private static Object prevMoveCallback;

    /**
     * 输入事件（GLFW 原生域值：键码/按钮码为 GLFW 编码，坐标为左上原点；
     * LWJGL2 域翻译归 org.lwjgl.input.Keyboard/Mouse 桩，本桥只说 GLFW）。
     */
    public static final class Event {
        /** EVENT_KEY / EVENT_BUTTON / EVENT_MOVE。 */
        public final int type;
        /** GLFW 键码（EVENT_KEY）。 */
        public final int key;
        /** GLFW scancode（EVENT_KEY）。 */
        public final int scancode;
        /** GLFW_PRESS / GLFW_RELEASE / GLFW_REPEAT。 */
        public final int action;
        /** GLFW 修饰键位域。 */
        public final int mods;
        /** GLFW 鼠标按钮码（EVENT_BUTTON）。 */
        public final int button;
        /** 光标位置（GLFW 左上原点；hasPos=false 表示事件未携带）。 */
        public final double x;
        public final double y;
        public final boolean hasPos;
        /** 入队时间戳（System.nanoTime）。 */
        public final long nanoTime;

        Event(int type, int key, int scancode, int action, int mods,
                int button, double x, double y, boolean hasPos) {
            this.type = type;
            this.key = key;
            this.scancode = scancode;
            this.action = action;
            this.mods = mods;
            this.button = button;
            this.x = x;
            this.y = y;
            this.hasPos = hasPos;
            this.nanoTime = System.nanoTime();
        }
    }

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

    /**
     * 按值翻转：GLFW 左上原点 Y → LWJGL2 底部原点 Y（height - yTop）。
     * 事件面消费（回调事件坐标无查询语义）；无窗口/窗口高未知返回 fallback。
     */
    public static int toBottomOriginY(double yTop, int fallback) {
        Integer height = windowHeight();
        if (height == null || height <= 0) {
            return fallback;
        }
        return height - (int) yTop;
    }

    /**
     * 事件泵（glfwPollEvents；无宿主空转 + 一次性降级）。
     * R4-10：泵前先确保回调已注册（本轮事件才能入队，无宿主静默跳过）。
     */
    public static void pollEvents() {
        ensureEventCallbacks();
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

    // ==================== 回调注册与事件消费（R4-10） ====================

    /**
     * 确保键盘/鼠标回调已注册（幂等；Keyboard.poll()/Mouse.poll()/next() 均会触达）。
     * 无宿主静默返回（队列恒空，next() false 快照语义不变）；无窗口延迟重试
     * （下一帧可能已有上下文）；宿主无回调面则一次性降级后永远走快照回退。
     */
    public static void ensureEventCallbacks() {
        if (host() == ABSENT) {
            return; // 无宿主：不注册、不降级日志（headless 证据面零增长）
        }
        if (!keyCallbackRegistered && !keyCallbackFailed) {
            registerKeyCallback();
        }
        if (!mouseCallbacksRegistered && !mouseCallbacksFailed) {
            registerMouseCallbacks();
        }
    }

    /**
     * 注册键盘回调：反射定位 org.lwjgl.glfw.GLFWKeyCallbackI，Proxy 实现，
     * 优先经官方 GLFWKeyCallback.create(I) 包装（LWJGL 3.4.x 的 setter 形参是
     * 类而非接口；包装后全版本签名兼容），否则裸代理直传（3.3.x I 接口直收）。
     * 注册时捕获宿主原回调（释放时还原）。
     */
    private static void registerKeyCallback() {
        Object callback = buildCallback("setKeyCallback",
                "org.lwjgl.glfw.GLFWKeyCallbackI", "org.lwjgl.glfw.GLFWKeyCallback");
        if (callback == null) {
            keyCallbackFailed = true; // 已记降级；快照回退
            return;
        }
        Object out = installCallback("setKeyCallback", callback);
        if (out == null) {
            keyCallbackFailed = true; // call 内部已记降级
            return;
        }
        prevKeyCallback = out == VOID ? null : out;
        keyCallbackRegistered = true;
    }

    /** 注册鼠标回调（glfwSetMouseButtonCallback + glfwSetCursorPosCallback）。 */
    private static void registerMouseCallbacks() {
        Object button = buildCallback("setMouseButtonCallback",
                "org.lwjgl.glfw.GLFWMouseButtonCallbackI", "org.lwjgl.glfw.GLFWMouseButtonCallback");
        Object move = button == null ? null : buildCallback("setCursorPosCallback",
                "org.lwjgl.glfw.GLFWCursorPosCallbackI", "org.lwjgl.glfw.GLFWCursorPosCallback");
        if (button == null || move == null) {
            mouseCallbacksFailed = true; // 已记降级；快照回退
            return;
        }
        Object outButton = installCallback("setMouseButtonCallback", button);
        Object outMove = installCallback("setCursorPosCallback", move);
        if (outButton != null) {
            prevButtonCallback = outButton == VOID ? null : outButton;
            buttonCallbackInstalled = true;
        }
        if (outMove != null) {
            prevMoveCallback = outMove == VOID ? null : outMove;
            moveCallbackInstalled = true;
        }
        mouseCallbacksRegistered = buttonCallbackInstalled && moveCallbackInstalled;
        if (!mouseCallbacksRegistered) {
            // 部分成功：已装回调的 prev 已跟踪（释放时还原），事件流整体走快照回退
            mouseCallbacksFailed = true;
        }
    }

    /**
     * 构造回调实参：Proxy 实现 I 接口（invoke → 入队；default 方法 →
     * InvocationHandler.invokeDefault，宿主 address() 等走真实 libffi 闭包），
     * 优先经官方 create(I) 包装类；失败返回 null（调用方记忆化降级）。
     */
    private static Object buildCallback(String op, String ifaceName, String wrapperName) {
        Class<?> host = host();
        if (host == ABSENT) {
            return null;
        }
        try {
            ClassLoader loader = host.getClassLoader();
            Class<?> iface = Class.forName(ifaceName, false, loader);
            Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{iface},
                    InputBridge::dispatchCallback);
            // 官方包装（GLFWKeyCallback.create(GLFWKeyCallbackI)）：3.4.x setter
            // 形参是类；包装后闭包地址稳定且 free() 面可用。无包装类则裸代理直传。
            try {
                Class<?> wrapper = Class.forName(wrapperName, false, loader);
                Method factory = findStatic(wrapper, "create", new Class<?>[]{iface});
                if (factory != null) {
                    return factory.invoke(null, proxy);
                }
            } catch (Throwable wrapperUnavailable) {
                // 包装类/create 工厂不可用 → 裸代理直传（3.3.x 签名面）
            }
            return proxy;
        } catch (Throwable callbackFaceUnavailable) {
            degrade(op, "host carries no " + ifaceName + " (" + callbackFaceUnavailable + ")");
            return null;
        }
    }

    /** 挂载回调（glfwSet*Callback(window, cb)）；返回宿主原回调（null=失败已降级）。 */
    private static Object installCallback(String op, Object callback) {
        long window = currentWindow();
        if (window == 0L) {
            degrade(op, "no GLFW window handle; callback registration deferred");
            return null;
        }
        return call(op, window, callback);
    }

    /**
     * 释放键盘回调（Keyboard.destroy 调用）：还原宿主原回调（无则移除）+ 清空队列。
     * 下次 poll 自动重注册。
     */
    public static void releaseKeyCallback() {
        if (!keyCallbackRegistered) {
            return;
        }
        keyCallbackRegistered = false;
        clearKeyboardEvents();
        long window = host() == ABSENT ? 0L : currentWindow();
        if (window != 0L) {
            call("setKeyCallback", window, prevKeyCallback); // null → 移除（还原初始态）
        }
        prevKeyCallback = null;
    }

    /** 释放鼠标回调（Mouse.destroy 调用）：还原原回调 + 清空队列。 */
    public static void releaseMouseCallbacks() {
        boolean hadButton = buttonCallbackInstalled;
        boolean hadMove = moveCallbackInstalled;
        if (!hadButton && !hadMove) {
            return;
        }
        buttonCallbackInstalled = false;
        moveCallbackInstalled = false;
        mouseCallbacksRegistered = false;
        clearMouseEvents();
        long window = host() == ABSENT ? 0L : currentWindow();
        if (window != 0L) {
            if (hadButton) {
                call("setMouseButtonCallback", window, prevButtonCallback); // null → 移除
            }
            if (hadMove) {
                call("setCursorPosCallback", window, prevMoveCallback); // null → 移除
            }
        }
        prevButtonCallback = null;
        prevMoveCallback = null;
    }

    /** 键盘事件流是否活跃（回调已注册）。 */
    public static boolean keyCallbackActive() {
        return keyCallbackRegistered;
    }

    /** 鼠标事件流是否活跃（回调已注册）。 */
    public static boolean mouseCallbackActive() {
        return mouseCallbacksRegistered;
    }

    /** 出队下一个键盘事件；队列空返回 null（无回调能力时恒 null）。 */
    public static Event nextKeyboardEvent() {
        return KEY_EVENTS.poll();
    }

    /** 出队下一个鼠标事件；队列空返回 null。 */
    public static Event nextMouseEvent() {
        return MOUSE_EVENTS.poll();
    }

    /** 未读键盘事件数（LWJGL2 getNumKeyboardEvents 语义）。 */
    public static int keyboardQueueSize() {
        return KEY_EVENTS.size();
    }

    /** 未读鼠标事件数。 */
    public static int mouseQueueSize() {
        return MOUSE_EVENTS.size();
    }

    /** 清空键盘事件队列（create/destroy 时重置，LWJGL2 缓冲重置语义）。 */
    public static void clearKeyboardEvents() {
        KEY_EVENTS.clear();
    }

    /** 清空鼠标事件队列。 */
    public static void clearMouseEvents() {
        MOUSE_EVENTS.clear();
    }

    /** 已入队事件总数（证据面）。 */
    public static long eventsQueuedCount() {
        return QUEUED.get();
    }

    /** 队满丢最旧事件数（证据面）。 */
    public static long eventsDroppedCount() {
        return DROPPED_OLDEST.get();
    }

    // ==================== 回调分发（宿主事件入口） ====================

    /**
     * Proxy 分发面：invoke(...) 按实参形态路由入队；default 方法
     * （address/getSignature/getCallInterface/callback 等）走
     * InvocationHandler.invokeDefault——宿主经官方 create(I) 包装或 memAddress
     * 直调时获得真实 libffi 闭包，事件原生回流；Object 方法给确定缺省。
     * 任何异常吞掉（回调路径绝不能向宿主抛出）。
     */
    private static Object dispatchCallback(Object proxy, Method method, Object[] args) {
        try {
            String name = method.getName();
            if ("invoke".equals(name) && args != null) {
                dispatchInvoke(args);
                return null;
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            switch (name) {
                case "equals":    return args != null && proxy == args[0];
                case "hashCode":  return System.identityHashCode(proxy);
                case "toString":  return "InputBridge-callback-" + method.getDeclaringClass().getSimpleName();
                default:          return null;
            }
        } catch (Throwable callbackRejected) {
            degrade("callbackDispatch",
                    "host callback rejected: " + callbackRejected);
            return null;
        }
    }

    /** invoke 形态路由：(JIIII) 键 / (JIII) 钮 / (JDD) 移动。 */
    private static void dispatchInvoke(Object[] args) {
        switch (args.length) {
            case 5:
                if (args[1] instanceof Integer && args[2] instanceof Integer
                        && args[3] instanceof Integer && args[4] instanceof Integer) {
                    enqueue(KEY_EVENTS, new Event(EVENT_KEY, (Integer) args[1],
                            (Integer) args[2], (Integer) args[3], (Integer) args[4],
                            -1, 0.0, 0.0, false));
                }
                return;
            case 4:
                if (args[1] instanceof Integer && args[2] instanceof Integer
                        && args[3] instanceof Integer) {
                    double[] pos = cursorPos(); // 按钮事件携带位置（LWJGL2 语义）
                    enqueue(MOUSE_EVENTS, new Event(EVENT_BUTTON, 0, 0,
                            (Integer) args[2], (Integer) args[3], (Integer) args[1],
                            pos == null ? 0.0 : pos[0], pos == null ? 0.0 : pos[1],
                            pos != null));
                }
                return;
            case 3:
                if (args[1] instanceof Double && args[2] instanceof Double) {
                    enqueue(MOUSE_EVENTS, new Event(EVENT_MOVE, 0, 0, 0, 0, -1,
                            (Double) args[1], (Double) args[2], true));
                }
                return;
            default:
                return; // 未知形态：静默忽略（防宿主未来回调面误投）
        }
    }

    /** 入队（满则丢最旧再入；计数入队/丢弃证据面）。 */
    private static void enqueue(BlockingQueue<Event> queue, Event event) {
        while (!queue.offer(event)) {
            Event dropped = queue.poll();
            if (dropped == null) {
                continue; // 并发消费者已取走——重试
            }
            DROPPED_OLDEST.incrementAndGet();
            if (DROPPED_OLDEST.get() == 1L) {
                NexusLogger.warn("F12-INPUT-QUEUE event queue full; dropping oldest events (capacity="
                        + EVENT_QUEUE_CAPACITY + ")");
            }
        }
        QUEUED.incrementAndGet();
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
        // 真实 LWJGL3 签名为 (long, DoubleBuffer, DoubleBuffer)；桩宿主为 double[]。
        // 先探测 Buffer 签名（handle 探测不记降级），兼容两类宿主（R4-10）。
        Class<?> host = host();
        if (host != ABSENT) {
            DoubleBuffer bx = ByteBuffer.allocateDirect(8).asDoubleBuffer();
            DoubleBuffer by = ByteBuffer.allocateDirect(8).asDoubleBuffer();
            if (handle(host, "cursorPosBuf", window, bx, by) != null) {
                if (call("cursorPosBuf", window, bx, by) == null) {
                    return null; // 已记降级
                }
                return new double[]{bx.get(0), by.get(0)};
            }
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
        // 同 cursorPos：真实 LWJGL3 为 (long, IntBuffer, IntBuffer)，先探测后调用。
        Class<?> host = host();
        if (host != ABSENT) {
            IntBuffer bw = ByteBuffer.allocateDirect(4).asIntBuffer();
            IntBuffer bh = ByteBuffer.allocateDirect(4).asIntBuffer();
            if (handle(host, "windowSizeBuf", window, bw, bh) != null) {
                if (call("windowSizeBuf", window, bw, bh) == null) {
                    return null; // 已记降级
                }
                return bh.get(0);
            }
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
            case "cursorPosBuf":    return "glfwGetCursorPos";
            case "windowSize":      return "glfwGetWindowSize";
            case "windowSizeBuf":   return "glfwGetWindowSize";
            case "pollEvents":      return "glfwPollEvents";
            case "grabMode":        return "glfwSetInputMode";
            case "cursorSet":       return "glfwSetCursorPos";
            case "setKeyCallback":       return "glfwSetKeyCallback";
            case "setMouseButtonCallback": return "glfwSetMouseButtonCallback";
            case "setCursorPosCallback":  return "glfwSetCursorPosCallback";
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
                + " silentAfterLog=" + DROPPED_AFTER_LOG.get() + ")"
                + " events=queued:" + QUEUED.get() + " droppedOldest:" + DROPPED_OLDEST.get()
                + " cbKey=" + (keyCallbackRegistered ? "on" : (keyCallbackFailed ? "fail" : "off"))
                + " cbMouse=" + (mouseCallbacksRegistered ? "on" : (mouseCallbacksFailed ? "fail" : "off"));
    }
}
