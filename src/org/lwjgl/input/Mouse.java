package org.lwjgl.input;

import nexus.render.input.InputBridge;
import nexus.runtime.BehaviorProbe;

/**
 * F12: LWJGL2 Mouse 影子垫片（宿主零修改）。
 *
 * 桥接（R3-13 起经 nexus.render.input.InputBridge，与 R2-2 GLDispatch
 * 同构的 MethodHandle 转发/降级语义）：
 *   - isButtonDown(int)：转发宿主 glfwGetMouseButton；无宿主/无窗口恒
 *     false + 一次性 F12-INPUT-DEGRADE 日志（静默降级）。
 *   - getX/getY：转发 glfwGetCursorPos；Y 按 LWJGL2 左下原点语义翻转
 *     （GLFW 左上原点 → height - y）。无宿主居中安全缺省（854x480 中心）。
 *   - getDX/getDY：快照差分（本次查询位置 - 上次查询位置，读后清零，
 *     对齐 LWJGL2 "delta since last call" 语义）；无宿主恒 0。
 *   - 事件面（next/getEventButton/getEventButtonState/getEventX/getEventY/
 *     getEventDX/getEventDY/getEventDWheel/getEventNanoseconds）：R4-10 起
 *     走 GLFW 回调事件流（glfwSetMouseButtonCallback/glfwSetCursorPosCallback
 *     → InputBridge 鼠标事件队列）——next() 按序出队，按钮事件携带按下时
 *     光标位置（Y 左下原点翻转），移动事件给事件间差分；无回调能力 →
 *     队列恒空，next() 恒 false（快照回退语义不变，循环自然退出，
 *     绝不死循环或 NPE），getEventButton 恒 -1。
 *   - setGrabbed/setCursorPosition：转发 GLFW cursor mode / 位置（坐标按
 *     左下原点翻转后下发）；无宿主空转。
 */
public final class Mouse {

    /** LWJGL2 官方事件缓冲单事件字节数（鼠标事件布局）。 */
    public static final int EVENT_SIZE = 1 + 1 + 4 + 4 + 4 + 8;

    // 注：BUTTON_* 三常量为桩侧兼容别名（真实 LWJGL2 Mouse 无此常量，mod
    // 字节码普遍用字面量 0/1/2）；保留避免既有引用面破裂。
    public static final int BUTTON_LEFT = 0;
    public static final int BUTTON_RIGHT = 1;
    public static final int BUTTON_MIDDLE = 2;

    /** 官方按钮名表（真实 LWJGL2 initialize()：16 按钮命名 "BUTTON"+i）。 */
    private static final int BUTTON_NAME_COUNT = 16;

    /** 无头后端的确定性窗口尺寸（与 DisplayBridge 一致）。 */
    private static final int HEADLESS_WIDTH = 854;
    private static final int HEADLESS_HEIGHT = 480;

    private static boolean created;
    private static boolean grabbed;

    /** 当前已出队事件（next()==true 后事件 getter 读它；队列空后置 null）。 */
    private static InputBridge.Event currentEvent;

    /** 上次 getDX/getDY 查询位置（-1 = 尚无快照；读后清零语义的差分基准）。 */
    private static int lastDeltaX = -1;
    private static int lastDeltaY = -1;

    /** 事件间差分基准（getEventDX/getEventDY；-1 = 尚无事件位置）。 */
    private static int lastEventX = -1;
    private static int lastEventY = -1;
    private static int eventDX;
    private static int eventDY;

    private Mouse() {
    }

    // ==================== 生命周期 ====================

    public static void create() throws Exception {
        created = true;
        InputBridge.clearMouseEvents(); // LWJGL2 create 重置事件缓冲
        currentEvent = null;
        lastEventX = -1;
        lastEventY = -1;
        System.out.println("[F12-Mouse] created (GLFW callback bridge / headless)");
    }

    public static void destroy() {
        created = false;
        InputBridge.releaseMouseCallbacks(); // 还原宿主原回调；下次 poll 重注册
        currentEvent = null;
    }

    public static boolean isCreated() {
        return created;
    }

    // ==================== 查询（经 InputBridge 转发宿主 GLFW） ====================

    /** GLFW 鼠标键状态（glfwGetMouseButton == GLFW_PRESS）直询；降级恒 false。 */
    public static boolean isButtonDown(int button) {
        BehaviorProbe.record("org.lwjgl.input.Mouse.isButtonDown", "isButtonDown(" + button + ")");
        if (button < 0) {
            return false;
        }
        return InputBridge.isButtonDown(button);
    }

    /** X（像素；LWJGL2 左下原点同向 X；无头后端居中 427）。 */
    public static int getX() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getX", "getX()");
        return InputBridge.cursorX(HEADLESS_WIDTH / 2);
    }

    /** Y（LWJGL2 左下原点语义：GLFW 顶部 Y 按窗口高度翻转；无头后端居中 240）。 */
    public static int getY() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getY", "getY()");
        return InputBridge.cursorYFlipped(HEADLESS_HEIGHT / 2);
    }

    /** 本次查询相对上次 getDX 的 X 位移（读后清零；首次查询/无宿主恒 0）。 */
    public static int getDX() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDX", "getDX()");
        int now = getX();
        int dx = lastDeltaX < 0 ? 0 : now - lastDeltaX;
        lastDeltaX = now;
        return dx;
    }

    /** 本次查询相对上次 getDY 的 Y 位移（读后清零；首次查询/无宿主恒 0）。 */
    public static int getDY() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDY", "getDY()");
        int now = getY();
        int dy = lastDeltaY < 0 ? 0 : now - lastDeltaY;
        lastDeltaY = now;
        return dy;
    }

    /** 滚轮增量（快照模型无滚轮事件源，恒 0）。 */
    public static int getDWheel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getDWheel", "getDWheel()");
        return 0;
    }

    // ==================== 事件面（GLFW 回调事件流，R4-10） ====================

    /**
     * 事件轮询：从 InputBridge 鼠标事件队列按序出队（glfwSetMouseButtonCallback/
     * glfwSetCursorPosCallback 入队，按钮事件优先携带按下时位置）。移动/按钮
     * 事件出队时刷新事件差分基准（getEventDX/getEventDY）。无回调能力（无宿主/
     * 无窗口/宿主无回调面）→ 队列恒空，恒返回 false——调用方循环
     * （while (Mouse.next())）首轮即自然退出，无死循环、无 NPE（快照回退语义不变）。
     */
    public static boolean next() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.next", "next()");
        InputBridge.ensureEventCallbacks(); // 惰性注册（幂等；无宿主静默）
        InputBridge.Event event = InputBridge.nextMouseEvent();
        if (event == null) {
            currentEvent = null;
            return false;
        }
        currentEvent = event;
        if (event.hasPos) {
            int x = (int) event.x;
            int y = InputBridge.toBottomOriginY(event.y, HEADLESS_HEIGHT / 2);
            eventDX = lastEventX < 0 ? 0 : x - lastEventX;
            eventDY = lastEventY < 0 ? 0 : y - lastEventY;
            lastEventX = x;
            lastEventY = y;
        }
        return true;
    }

    /** 状态快照更新（LWJGL2 poll 语义）：泵事件 + 刷新位置基准。 */
    public static void poll() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.poll", "poll()");
        InputBridge.pollEvents();
        lastDeltaX = getX();
        lastDeltaY = getY();
    }

    /**
     * 当前事件 X（事件携带位置用事件位置；否则当前光标快照——事件位置的最接近
     * 近似，无事件安全缺省同 getX()）。
     */
    public static int getEventX() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventX", "getEventX()");
        return currentEvent != null && currentEvent.hasPos ? (int) currentEvent.x : getX();
    }

    /**
     * 当前事件 Y（LWJGL2 左下原点：GLFW 顶部 Y 按窗口高翻转；事件携带位置用
     * 事件位置，否则当前光标快照）。
     */
    public static int getEventY() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventY", "getEventY()");
        if (currentEvent == null || !currentEvent.hasPos) {
            return getY();
        }
        return InputBridge.toBottomOriginY(currentEvent.y, HEADLESS_HEIGHT / 2);
    }

    /**
     * 当前事件按钮（按钮事件给 GLFW 按钮码，即 LWJGL2 BUTTON0..N；移动事件 -1
     * ——LWJGL2 语义：事件非按钮引起；无事件 -1）。
     */
    public static int getEventButton() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventButton", "getEventButton()");
        return currentEvent != null && currentEvent.type == InputBridge.EVENT_BUTTON
                ? currentEvent.button : -1;
    }

    /** 当前事件按钮按下态（GLFW_PRESS 为 true；移动事件/无事件 false）。 */
    public static boolean getEventButtonState() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventButtonState", "getEventButtonState()");
        return currentEvent != null && currentEvent.type == InputBridge.EVENT_BUTTON
                && currentEvent.action == InputBridge.GLFW_PRESS;
    }

    /** 当前事件 X 位移（事件间差分；首个事件/无事件 0）。 */
    public static int getEventDX() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventDX", "getEventDX()");
        return currentEvent != null && currentEvent.hasPos ? eventDX : 0;
    }

    /** 当前事件 Y 位移（左下原点同向；事件间差分；首个事件/无事件 0）。 */
    public static int getEventDY() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventDY", "getEventDY()");
        return currentEvent != null && currentEvent.hasPos ? eventDY : 0;
    }

    public static int getEventDWHeel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventDWHeel", "getEventDWHeel()");
        return 0;
    }

    /** 滚轮事件增量（本轮未接 glfwSetScrollCallback，恒 0——见 REQUESTS）。 */
    public static int getEventDWheel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventDWheel", "getEventDWheel()");
        return 0;
    }

    /** 当前事件时间戳（入队 System.nanoTime；无事件 0）。 */
    public static long getEventNanoseconds() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getEventNanoseconds", "getEventNanoseconds()");
        return currentEvent != null ? currentEvent.nanoTime : 0L;
    }

    // ==================== 按钮元数据（真实 LWJGL2 命名面） ====================

    /** 按钮名（真实 LWJGL2：BUTTON0..BUTTON15；越界/未命名 null）。 */
    public static String getButtonName(int button) {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getButtonName", "getButtonName(" + button + ")");
        if (button < 0 || button >= BUTTON_NAME_COUNT) {
            return null;
        }
        return "BUTTON" + button;
    }

    /** 按钮名查找（真实 LWJGL2：未识别返回 -1）。 */
    public static int getButtonIndex(String buttonName) {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getButtonIndex", "getButtonIndex(" + buttonName + ")");
        if (buttonName == null || !buttonName.startsWith("BUTTON")) {
            return -1;
        }
        try {
            int index = Integer.parseInt(buttonName.substring("BUTTON".length()));
            return index >= 0 && index < BUTTON_NAME_COUNT ? index : -1;
        } catch (NumberFormatException notANumber) {
            return -1;
        }
    }

    /** 支持按钮数（真实 LWJGL2 initialize() 固定 16）。 */
    public static int getButtonCount() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.getButtonCount", "getButtonCount()");
        return BUTTON_NAME_COUNT;
    }

    /** 滚轮支持（桩侧恒 true——mod 依赖面普遍假设滚轮存在）。 */
    public static boolean hasWheel() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.hasWheel", "hasWheel()");
        return true;
    }

    // ==================== 指针控制 ====================

    public static void setGrabbed(boolean grab) {
        BehaviorProbe.record("org.lwjgl.input.Mouse.setGrabbed", "setGrabbed(" + grab + ")");
        grabbed = grab;
        InputBridge.applyGrabMode(grab); // 无宿主空转 + 一次性降级
    }

    public static boolean isGrabbed() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.isGrabbed", "isGrabbed()");
        return grabbed;
    }

    /**
     * 设置光标位置（LWJGL2 左下原点入参 → GLFW 左上原点翻转后下发；
     * 无宿主空转 + 一次性降级）。
     */
    public static void setCursorPosition(int x, int y) {
        BehaviorProbe.record("org.lwjgl.input.Mouse.setCursorPosition", "setCursorPosition(" + x + "," + y + ")");
        InputBridge.applyCursorPosition(x, y);
    }

    /** 光标是否在窗口内（真实 LWJGL2 方法名；无宿主恒 false）。 */
    public static boolean isInsideWindow() {
        BehaviorProbe.record("org.lwjgl.input.Mouse.isInsideWindow", "isInsideWindow()");
        return InputBridge.available() && InputBridge.currentWindow() != 0L;
    }

    /** 旧名兼容面（早期桩名，保留既有引用）。 */
    public static boolean insideWindow() {
        return isInsideWindow();
    }
}
