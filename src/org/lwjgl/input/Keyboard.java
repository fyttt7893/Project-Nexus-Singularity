package org.lwjgl.input;

import nexus.render.input.InputBridge;
import nexus.runtime.BehaviorProbe;

/**
 * F12: LWJGL2 Keyboard 影子垫片（宿主零修改）。
 *
 * 旧 mod 通过 org.lwjgl.input.Keyboard 读取键盘事件；LWJGL3 已删除该类
 * （GLFW 回调取代轮询模型）。桥接（R3-13 起经 nexus.render.input.InputBridge，
 * 与 R2-2 GLDispatch 同构的 MethodHandle 转发/降级语义）：
 *   - isKeyDown(int)：LWJGL2 键码 → GLFW 键码映射后转发宿主 glfwGetKey；
 *     无宿主/无窗口恒 false + 一次性 F12-INPUT-DEGRADE 日志（静默降级）。
 *   - 事件轮询面（next/getEventKey/getEventKeyState/getEventCharacter/
 *     getEventNanoseconds/isRepeatEvent）：R4-10 起走 GLFW 回调事件流
 *     （glfwSetKeyCallback → InputBridge 键盘事件队列）——next() 按序出队，
 *     事件面返回真实值（LWJGL2 EventKey/press/repeat/char 语义）；
 *     无宿主/宿主无回调面 → 队列恒空，next() 恒 false（快照回退语义不变，
 *     调用方 while 循环首轮自然退出，绝不死循环或 NPE）。
 *   - 键码常量 = 真实 LWJGL2 键码表（与 LWJGL 官方 master
 *     org.lwjgl.input.Keyboard 逐键核对一致，见 progress/round_3_agent_13.md）。
 */
public final class Keyboard {

    // ==================== LWJGL2 官方键码常量（完整保留 mod 字节码引用面） ====================
    // 来源核对：github.com/LWJGL/lwjgl/blob/master/src/java/org/lwjgl/input/Keyboard.java
    // （131 键全量比对一致；R3-13 补齐缺失的 KEY_F19=0x71，其余保持原值零改动）

    /** LWJGL2 事件缓冲单事件字节数（键盘事件布局）。 */
    public static final int EVENT_SIZE = 4 + 1 + 4 + 8 + 1;

    /** 无字符翻译事件标记。 */
    public static final char CHAR_NONE = '\0';

    public static final int KEY_NONE = 0x00;
    public static final int KEY_ESCAPE = 0x01;
    public static final int KEY_1 = 0x02;
    public static final int KEY_2 = 0x03;
    public static final int KEY_3 = 0x04;
    public static final int KEY_4 = 0x05;
    public static final int KEY_5 = 0x06;
    public static final int KEY_6 = 0x07;
    public static final int KEY_7 = 0x08;
    public static final int KEY_8 = 0x09;
    public static final int KEY_9 = 0x0A;
    public static final int KEY_0 = 0x0B;
    public static final int KEY_MINUS = 0x0C;
    public static final int KEY_EQUALS = 0x0D;
    public static final int KEY_BACK = 0x0E;
    public static final int KEY_TAB = 0x0F;
    public static final int KEY_Q = 0x10;
    public static final int KEY_W = 0x11;
    public static final int KEY_E = 0x12;
    public static final int KEY_R = 0x13;
    public static final int KEY_T = 0x14;
    public static final int KEY_Y = 0x15;
    public static final int KEY_U = 0x16;
    public static final int KEY_I = 0x17;
    public static final int KEY_O = 0x18;
    public static final int KEY_P = 0x19;
    public static final int KEY_LBRACKET = 0x1A;
    public static final int KEY_RBRACKET = 0x1B;
    public static final int KEY_RETURN = 0x1C;
    public static final int KEY_LCONTROL = 0x1D;
    public static final int KEY_A = 0x1E;
    public static final int KEY_S = 0x1F;
    public static final int KEY_D = 0x20;
    public static final int KEY_F = 0x21;
    public static final int KEY_G = 0x22;
    public static final int KEY_H = 0x23;
    public static final int KEY_J = 0x24;
    public static final int KEY_K = 0x25;
    public static final int KEY_L = 0x26;
    public static final int KEY_SEMICOLON = 0x27;
    public static final int KEY_APOSTROPHE = 0x28;
    public static final int KEY_GRAVE = 0x29;
    public static final int KEY_LSHIFT = 0x2A;
    public static final int KEY_BACKSLASH = 0x2B;
    public static final int KEY_Z = 0x2C;
    public static final int KEY_X = 0x2D;
    public static final int KEY_C = 0x2E;
    public static final int KEY_V = 0x2F;
    public static final int KEY_B = 0x30;
    public static final int KEY_N = 0x31;
    public static final int KEY_M = 0x32;
    public static final int KEY_COMMA = 0x33;
    public static final int KEY_PERIOD = 0x34;
    public static final int KEY_SLASH = 0x35;
    public static final int KEY_RSHIFT = 0x36;
    public static final int KEY_MULTIPLY = 0x37;
    public static final int KEY_LMENU = 0x38;
    public static final int KEY_SPACE = 0x39;
    public static final int KEY_CAPITAL = 0x3A;
    public static final int KEY_F1 = 0x3B;
    public static final int KEY_F2 = 0x3C;
    public static final int KEY_F3 = 0x3D;
    public static final int KEY_F4 = 0x3E;
    public static final int KEY_F5 = 0x3F;
    public static final int KEY_F6 = 0x40;
    public static final int KEY_F7 = 0x41;
    public static final int KEY_F8 = 0x42;
    public static final int KEY_F9 = 0x43;
    public static final int KEY_F10 = 0x44;
    public static final int KEY_NUMLOCK = 0x45;
    public static final int KEY_SCROLL = 0x46;
    public static final int KEY_NUMPAD7 = 0x47;
    public static final int KEY_NUMPAD8 = 0x48;
    public static final int KEY_NUMPAD9 = 0x49;
    public static final int KEY_SUBTRACT = 0x4A;
    public static final int KEY_NUMPAD4 = 0x4B;
    public static final int KEY_NUMPAD5 = 0x4C;
    public static final int KEY_NUMPAD6 = 0x4D;
    public static final int KEY_ADD = 0x4E;
    public static final int KEY_NUMPAD1 = 0x4F;
    public static final int KEY_NUMPAD2 = 0x50;
    public static final int KEY_NUMPAD3 = 0x51;
    public static final int KEY_NUMPAD0 = 0x52;
    public static final int KEY_DECIMAL = 0x53;
    public static final int KEY_F11 = 0x57;
    public static final int KEY_F12 = 0x58;
    public static final int KEY_F13 = 0x64;
    public static final int KEY_F14 = 0x65;
    public static final int KEY_F15 = 0x66;
    public static final int KEY_F16 = 0x67;
    public static final int KEY_F17 = 0x68;
    public static final int KEY_F18 = 0x69;
    public static final int KEY_KANA = 0x70;
    public static final int KEY_F19 = 0x71;
    public static final int KEY_CONVERT = 0x79;
    public static final int KEY_NOCONVERT = 0x7B;
    public static final int KEY_YEN = 0x7D;
    public static final int KEY_NUMPADEQUALS = 0x8D;
    public static final int KEY_CIRCUMFLEX = 0x90;
    public static final int KEY_AT = 0x91;
    public static final int KEY_COLON = 0x92;
    public static final int KEY_UNDERLINE = 0x93;
    public static final int KEY_KANJI = 0x94;
    public static final int KEY_STOP = 0x95;
    public static final int KEY_AX = 0x96;
    public static final int KEY_UNLABELED = 0x97;
    public static final int KEY_NUMPADENTER = 0x9C;
    public static final int KEY_RCONTROL = 0x9D;
    public static final int KEY_SECTION = 0xA7;
    public static final int KEY_NUMPADCOMMA = 0xB3;
    public static final int KEY_DIVIDE = 0xB5;
    public static final int KEY_SYSRQ = 0xB7;
    public static final int KEY_RMENU = 0xB8;
    public static final int KEY_FUNCTION = 0xC4;
    public static final int KEY_PAUSE = 0xC5;
    public static final int KEY_HOME = 0xC7;
    public static final int KEY_UP = 0xC8;
    public static final int KEY_PRIOR = 0xC9;
    public static final int KEY_LEFT = 0xCB;
    public static final int KEY_RIGHT = 0xCD;
    public static final int KEY_END = 0xCF;
    public static final int KEY_DOWN = 0xD0;
    public static final int KEY_NEXT = 0xD1;
    public static final int KEY_INSERT = 0xD2;
    public static final int KEY_DELETE = 0xD3;
    public static final int KEY_CLEAR = 0xDA;
    public static final int KEY_LMETA = 0xDB;
    public static final int KEY_LWIN = KEY_LMETA;
    public static final int KEY_RMETA = 0xDC;
    public static final int KEY_RWIN = KEY_RMETA;
    public static final int KEY_APPS = 0xDD;
    public static final int KEY_POWER = 0xDE;
    public static final int KEY_SLEEP = 0xDF;

    public static final int KEYBOARD_SIZE = 0x100;

    private static boolean created;
    private static boolean repeatEventsEnabled;

    /** 当前已出队事件（next()==true 后事件 getter 读它；队列空后置 null）。 */
    private static InputBridge.Event currentEvent;

    private Keyboard() {
    }

    // ==================== 生命周期 ====================

    public static void create() throws Exception {
        created = true;
        InputBridge.clearKeyboardEvents(); // LWJGL2 create 重置事件缓冲
        currentEvent = null;
        System.out.println("[F12-Keyboard] created (GLFW callback bridge / headless)");
    }

    public static void destroy() {
        created = false;
        InputBridge.releaseKeyCallback(); // 还原宿主原回调；下次 poll 重注册
        currentEvent = null;
    }

    public static boolean isCreated() {
        return created;
    }

    public static boolean isRepeatEvent() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.isRepeatEvent", "isRepeatEvent()");
        return currentEvent != null && currentEvent.action == InputBridge.GLFW_REPEAT;
    }

    public static void enableRepeatEvents(boolean enable) {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.enableRepeatEvents", "enableRepeatEvents(" + enable + ")");
        repeatEventsEnabled = enable;
    }

    public static boolean areRepeatEventsEnabled() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.areRepeatEventsEnabled", "areRepeatEventsEnabled()");
        return repeatEventsEnabled;
    }

    // ==================== 查询 ====================

    /**
     * 键状态查询（LWJGL2 键码）：键码译为 GLFW 键码后转发宿主 glfwGetKey
     * （GLFW_PRESS=1/GLFW_RELEASE=0）。无宿主/无窗口恒 false + InputBridge
     * 一次性降级日志；未映射到 GLFW 桌面布局的键恒 false（不臆造状态）。
     */
    public static boolean isKeyDown(int lwjgl2Key) {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.isKeyDown", "isKeyDown(" + lwjgl2Key + ")");
        int glfwKey = toGlfwKey(lwjgl2Key);
        if (glfwKey < 0) {
            return false; // 无 GLFW 对应键（Mac/日式专用键等）——安全缺省，非降级
        }
        return InputBridge.isKeyDown(glfwKey);
    }

    /**
     * 状态快照更新（LWJGL2 poll 语义）：GLFW 侧即询即得，仅需泵事件；
     * R4-10：泵前确保键盘回调已注册（本帧事件入队）。
     */
    public static void poll() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.poll", "poll()");
        InputBridge.pollEvents();
    }

    /** LWJGL2 键码 -> GLFW 键码（主键区映射；未映射返回 -1）。 */
    static int toGlfwKey(int key) {
        switch (key) {
            case KEY_ESCAPE: return 256;
            case KEY_TAB: return 258;
            case KEY_BACK: return 259;
            case KEY_RETURN: return 257;
            case KEY_SPACE: return 32;
            case KEY_A: return 65;
            case KEY_B: return 66;
            case KEY_C: return 67;
            case KEY_D: return 68;
            case KEY_E: return 69;
            case KEY_F: return 70;
            case KEY_G: return 71;
            case KEY_H: return 72;
            case KEY_I: return 73;
            case KEY_J: return 74;
            case KEY_K: return 75;
            case KEY_L: return 76;
            case KEY_M: return 77;
            case KEY_N: return 78;
            case KEY_O: return 79;
            case KEY_P: return 80;
            case KEY_Q: return 81;
            case KEY_R: return 82;
            case KEY_S: return 83;
            case KEY_T: return 84;
            case KEY_U: return 85;
            case KEY_V: return 86;
            case KEY_W: return 87;
            case KEY_X: return 88;
            case KEY_Y: return 89;
            case KEY_Z: return 90;
            case KEY_0: return 48;
            case KEY_1: return 49;
            case KEY_2: return 50;
            case KEY_3: return 51;
            case KEY_4: return 52;
            case KEY_5: return 53;
            case KEY_6: return 54;
            case KEY_7: return 55;
            case KEY_8: return 56;
            case KEY_9: return 57;
            case KEY_MINUS: return 45;
            case KEY_EQUALS: return 61;
            case KEY_LBRACKET: return 91;
            case KEY_RBRACKET: return 93;
            case KEY_SEMICOLON: return 59;
            case KEY_APOSTROPHE: return 39;
            case KEY_GRAVE: return 96;
            case KEY_COMMA: return 44;
            case KEY_PERIOD: return 46;
            case KEY_SLASH: return 47;
            case KEY_BACKSLASH: return 92;
            case KEY_LSHIFT: return 340;
            case KEY_RSHIFT: return 344;
            case KEY_LCONTROL: return 341;
            case KEY_RCONTROL: return 345;
            case KEY_LMENU: return 342;
            case KEY_RMENU: return 346;
            case KEY_LMETA: return 343;
            case KEY_RMETA: return 347;
            case KEY_UP: return 265;
            case KEY_DOWN: return 264;
            case KEY_LEFT: return 263;
            case KEY_RIGHT: return 262;
            case KEY_HOME: return 268;
            case KEY_END: return 269;
            case KEY_PRIOR: return 266; // PageUp
            case KEY_NEXT: return 267;  // PageDown
            case KEY_INSERT: return 260;
            case KEY_DELETE: return 261;
            case KEY_F1: return 290;
            case KEY_F2: return 291;
            case KEY_F3: return 292;
            case KEY_F4: return 293;
            case KEY_F5: return 294;
            case KEY_F6: return 295;
            case KEY_F7: return 296;
            case KEY_F8: return 297;
            case KEY_F9: return 298;
            case KEY_F10: return 299;
            case KEY_F11: return 300;
            case KEY_F12: return 301;
            case KEY_NUMPAD0: return 320;
            case KEY_NUMPAD1: return 321;
            case KEY_NUMPAD2: return 322;
            case KEY_NUMPAD3: return 323;
            case KEY_NUMPAD4: return 324;
            case KEY_NUMPAD5: return 325;
            case KEY_NUMPAD6: return 326;
            case KEY_NUMPAD7: return 327;
            case KEY_NUMPAD8: return 328;
            case KEY_NUMPAD9: return 329;
            case KEY_ADD: return 334;
            case KEY_SUBTRACT: return 333;
            case KEY_MULTIPLY: return 332;
            case KEY_DIVIDE: return 331;
            case KEY_DECIMAL: return 330;
            case KEY_NUMPADENTER: return 335;
            case KEY_PAUSE: return 284;
            case KEY_CAPITAL: return 280;
            case KEY_SCROLL: return 281;
            case KEY_NUMLOCK: return 282;
            default: return -1;
        }
    }

    /** GLFW 键码空间上界（GLFW_KEY_LAST=348；表覆盖到 0x160 含小键盘等扩展键）。 */
    private static final int GLFW_KEY_SPACE_SIZE = 0x160;

    /** GLFW 键码 → LWJGL2 键码反查表（toGlfwKey 逆映射；0=KEY_NONE 未映射）。 */
    private static final int[] GLFW_TO_LWJGL2 = buildReverseKeyMap();

    private static int[] buildReverseKeyMap() {
        int[] map = new int[GLFW_KEY_SPACE_SIZE];
        for (int key = 0; key < KEYBOARD_SIZE; key++) {
            int glfwKey = toGlfwKey(key);
            if (glfwKey >= 0 && glfwKey < map.length && map[glfwKey] == 0) {
                map[glfwKey] = key;
            }
        }
        return map;
    }

    /** GLFW 键码 → LWJGL2 键码（事件面消费；未映射 KEY_NONE=0，LWJGL2 未知键语义）。 */
    static int fromGlfwKey(int glfwKey) {
        return glfwKey >= 0 && glfwKey < GLFW_TO_LWJGL2.length
                ? GLFW_TO_LWJGL2[glfwKey]
                : KEY_NONE;
    }

    /** shift+数字行的 US 布局符号（'0'..'9' → ')'!'@#$%^&*('）。 */
    private static final char[] SHIFT_DIGITS =
            {')', '!', '@', '#', '$', '%', '^', '&', '*', '('};

    /**
     * 事件字符推导（LWJGL2 getEventCharacter 语义的 US 布局近似：GLFW 键回调
     * 无 OS 字符翻译，键码+mods 推导；Ctrl/Alt/Super 组合与功能键 → CHAR_NONE）。
     * GLFW 打印键区键码 = ASCII 大写；字母随 shift 大小写，数字/符号走 US 符号表，
     * 小键盘 320..336 直接给数字/运算符。
     */
    static char translateEventChar(int glfwKey, int mods) {
        if ((mods & (InputBridge.GLFW_MOD_CONTROL
                | InputBridge.GLFW_MOD_ALT | InputBridge.GLFW_MOD_SUPER)) != 0) {
            return CHAR_NONE; // 控制组合非打印字符
        }
        boolean shift = (mods & InputBridge.GLFW_MOD_SHIFT) != 0;
        if (glfwKey >= 32 && glfwKey <= 126) { // GLFW 打印键区（键码 == ASCII）
            char c = (char) glfwKey;
            if (c >= 'A' && c <= 'Z') {
                return shift ? c : (char) (c + ('a' - 'A'));
            }
            if (c >= '0' && c <= '9') {
                return shift ? SHIFT_DIGITS[c - '0'] : c;
            }
            if (shift) {
                switch (c) {
                    case '`': return '~';
                    case '-': return '_';
                    case '=': return '+';
                    case '[': return '{';
                    case ']': return '}';
                    case '\\': return '|';
                    case ';': return ':';
                    case '\'': return '"';
                    case ',': return '<';
                    case '.': return '>';
                    case '/': return '?';
                    default: return c; // 空格等 shift 不变换
                }
            }
            return c;
        }
        if (glfwKey >= 320 && glfwKey <= 329) { // 小键盘 0..9
            return (char) ('0' + (glfwKey - 320));
        }
        switch (glfwKey) {
            case 330: return '.';  // KP_DECIMAL
            case 331: return '/';  // KP_DIVIDE
            case 332: return '*';  // KP_MULTIPLY
            case 333: return '-';  // KP_SUBTRACT
            case 334: return '+';  // KP_ADD
            case 335: return '\n'; // KP_ENTER
            case 336: return '=';  // KP_EQUAL
            default: return CHAR_NONE; // 功能/修饰/方向键等非打印键
        }
    }

    // ==================== 事件队列（GLFW 回调事件流，R4-10） ====================

    /**
     * 事件轮询：从 InputBridge 键盘事件队列按序出队（glfwSetKeyCallback 入队）。
     * LWJGL2 语义：repeat 事件默认关闭（enableRepeatEvents(false) 缺省）——
     * 未开启时跳过 GLFW_REPEAT 事件；无回调能力（无宿主/无窗口/宿主无回调面）
     * → 队列恒空，恒返回 false——调用方循环（while (Keyboard.next())）首轮即
     * 自然退出，无死循环、无 NPE（快照回退语义不变）。
     */
    public static boolean next() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.next", "next()");
        InputBridge.ensureEventCallbacks(); // 惰性注册（幂等；无宿主静默）
        InputBridge.Event event;
        while ((event = InputBridge.nextKeyboardEvent()) != null) {
            if (event.action == InputBridge.GLFW_REPEAT && !repeatEventsEnabled) {
                continue; // LWJGL2：repeat 事件默认丢弃
            }
            currentEvent = event;
            return true;
        }
        currentEvent = null;
        return false;
    }

    /**
     * 当前事件键（GLFW 键码 → LWJGL2 键码反查；未映射键 KEY_NONE，
     * 对齐 LWJGL2 未知键语义；无事件安全缺省 KEY_NONE）。
     */
    public static int getEventKey() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getEventKey", "getEventKey()");
        return currentEvent != null ? fromGlfwKey(currentEvent.key) : KEY_NONE;
    }

    /** 当前事件按下态（PRESS/REPEAT 为 true，RELEASE 为 false；无事件 false）。 */
    public static boolean getEventKeyState() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getEventKeyState", "getEventKeyState()");
        return currentEvent != null && currentEvent.action != InputBridge.GLFW_RELEASE;
    }

    /**
     * 当前事件字符（US 布局键码+修饰键推导：shift 变换/小键盘；Ctrl/Alt/Super
     * 组合非打印 → CHAR_NONE；非打印键 → CHAR_NONE；无事件 CHAR_NONE）。
     */
    public static char getEventCharacter() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getEventCharacter", "getEventCharacter()");
        return currentEvent != null
                ? translateEventChar(currentEvent.key, currentEvent.mods)
                : CHAR_NONE;
    }

    /** 当前事件时间戳（入队 System.nanoTime；无事件 0）。 */
    public static long getEventNanoseconds() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getEventNanoseconds", "getEventNanoseconds()");
        return currentEvent != null ? currentEvent.nanoTime : 0L;
    }

    /** 未读事件数（glfwSetKeyCallback 队列深度；无回调能力恒 0）。 */
    public static int getNumKeyboardEvents() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getNumKeyboardEvents", "getNumKeyboardEvents()");
        return InputBridge.keyboardQueueSize();
    }

    // ==================== 键名 ====================

    /** QWERTY 键名表（LWJGL2 真实布局：Q=0x10..P=0x19、A=0x1E..L=0x26、Z=0x2C..M=0x32）。 */
    private static final String[] KEY_NAMES = buildKeyNames();

    private static String[] buildKeyNames() {
        String[] n = new String[KEYBOARD_SIZE];
        java.util.Arrays.fill(n, "NONE");
        n[KEY_NONE] = "NONE";
        n[KEY_ESCAPE] = "ESCAPE";
        n[KEY_1] = "1";
        n[KEY_2] = "2";
        n[KEY_3] = "3";
        n[KEY_4] = "4";
        n[KEY_5] = "5";
        n[KEY_6] = "6";
        n[KEY_7] = "7";
        n[KEY_8] = "8";
        n[KEY_9] = "9";
        n[KEY_0] = "0";
        n[KEY_MINUS] = "MINUS";
        n[KEY_EQUALS] = "EQUALS";
        n[KEY_BACK] = "BACK";
        n[KEY_TAB] = "TAB";
        n[KEY_Q] = "Q";
        n[KEY_W] = "W";
        n[KEY_E] = "E";
        n[KEY_R] = "R";
        n[KEY_T] = "T";
        n[KEY_Y] = "Y";
        n[KEY_U] = "U";
        n[KEY_I] = "I";
        n[KEY_O] = "O";
        n[KEY_P] = "P";
        n[KEY_LBRACKET] = "LBRACKET";
        n[KEY_RBRACKET] = "RBRACKET";
        n[KEY_RETURN] = "RETURN";
        n[KEY_LCONTROL] = "LCONTROL";
        n[KEY_A] = "A";
        n[KEY_S] = "S";
        n[KEY_D] = "D";
        n[KEY_F] = "F";
        n[KEY_G] = "G";
        n[KEY_H] = "H";
        n[KEY_J] = "J";
        n[KEY_K] = "K";
        n[KEY_L] = "L";
        n[KEY_SEMICOLON] = "SEMICOLON";
        n[KEY_APOSTROPHE] = "APOSTROPHE";
        n[KEY_GRAVE] = "GRAVE";
        n[KEY_LSHIFT] = "LSHIFT";
        n[KEY_BACKSLASH] = "BACKSLASH";
        n[KEY_Z] = "Z";
        n[KEY_X] = "X";
        n[KEY_C] = "C";
        n[KEY_V] = "V";
        n[KEY_B] = "B";
        n[KEY_N] = "N";
        n[KEY_M] = "M";
        n[KEY_COMMA] = "COMMA";
        n[KEY_PERIOD] = "PERIOD";
        n[KEY_SLASH] = "SLASH";
        n[KEY_RSHIFT] = "RSHIFT";
        n[KEY_MULTIPLY] = "MULTIPLY";
        n[KEY_LMENU] = "LMENU";
        n[KEY_SPACE] = "SPACE";
        n[KEY_CAPITAL] = "CAPITAL";
        // F1..F10 连续（0x3B..0x44）；F11/F12 有跳档（0x57/0x58）——
        // 旧版 12 连号循环会错写 NUMLOCK/SCROLL 位且漏掉真 F11/F12。
        for (int f = 1; f <= 10; f++) {
            n[KEY_F1 + f - 1] = "F" + f;
        }
        n[KEY_F11] = "F11";
        n[KEY_F12] = "F12";
        for (int f = 13; f <= 18; f++) {
            n[KEY_F13 + f - 13] = "F" + f; // 0x64..0x69 连续
        }
        n[KEY_F19] = "F19";
        n[KEY_NUMLOCK] = "NUMLOCK";
        n[KEY_SCROLL] = "SCROLL";
        n[KEY_NUMPAD7] = "NUMPAD7";
        n[KEY_NUMPAD8] = "NUMPAD8";
        n[KEY_NUMPAD9] = "NUMPAD9";
        n[KEY_NUMPAD4] = "NUMPAD4";
        n[KEY_NUMPAD5] = "NUMPAD5";
        n[KEY_NUMPAD6] = "NUMPAD6";
        n[KEY_NUMPAD1] = "NUMPAD1";
        n[KEY_NUMPAD2] = "NUMPAD2";
        n[KEY_NUMPAD3] = "NUMPAD3";
        n[KEY_NUMPAD0] = "NUMPAD0";
        n[KEY_DECIMAL] = "DECIMAL";
        n[KEY_NUMPADENTER] = "NUMPADENTER";
        n[KEY_RCONTROL] = "RCONTROL";
        n[KEY_DIVIDE] = "DIVIDE";
        n[KEY_RMENU] = "RMENU";
        n[KEY_PAUSE] = "PAUSE";
        n[KEY_HOME] = "HOME";
        n[KEY_UP] = "UP";
        n[KEY_PRIOR] = "PRIOR";
        n[KEY_LEFT] = "LEFT";
        n[KEY_RIGHT] = "RIGHT";
        n[KEY_END] = "END";
        n[KEY_DOWN] = "DOWN";
        n[KEY_NEXT] = "NEXT";
        n[KEY_INSERT] = "INSERT";
        n[KEY_DELETE] = "DELETE";
        n[KEY_LMETA] = "LMETA";
        n[KEY_RMETA] = "RMETA";
        n[KEY_APPS] = "APPS";
        n[KEY_POWER] = "POWER";
        n[KEY_SLEEP] = "SLEEP";
        return n;
    }

    public static String getKeyName(int key) {
        if (key < 0 || key >= KEYBOARD_SIZE) {
            return "NONE";
        }
        return KEY_NAMES[key];
    }

    /**
     * 键名查找（mod 设置键位持久化）。
     * 全表扫描（QWERTY 字母/数字键码不连续——W=0x11、A=0x1E、Z=0x2C、
     * 0=0x0B、1=0x02——旧版"KEY_A + 偏移"快捷算法在 W/X/M/1/0 上算错键，
     * R3-13 修正为键名表精确反查）。
     */
    public static int getKeyIndex(String name) {
        if (name == null || name.isEmpty()) {
            return KEY_NONE;
        }
        String up = name.toUpperCase();
        for (int k = 0; k < KEYBOARD_SIZE; k++) {
            if (getKeyName(k).equals(up)) {
                return k;
            }
        }
        return KEY_NONE;
    }

    /** 支持键位数（快照桩给出键码空间全幅）。 */
    public static int getKeyCount() {
        BehaviorProbe.record("org.lwjgl.input.Keyboard.getKeyCount", "getKeyCount()");
        return KEYBOARD_SIZE;
    }

    public static boolean isKeyDown(String name) {
        return isKeyDown(getKeyIndex(name));
    }
}
