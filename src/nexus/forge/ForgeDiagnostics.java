package nexus.forge;

import java.lang.reflect.InvocationTargetException;

/**
 * Forge 入口链异常分类器（SA-3.5，Round 3：Forge 服务端入口加载链加固）。
 *
 * 真实 FML 的 {@code ModContainer.constructMod()} / {@code ModLoader.finishModLoading()}
 * 以 {@code ModLoadingStage}（CONSTRUCT -> COMMON_SETUP -> ENQUEUE_IMC ->
 * LOAD_REGISTRIES -> COMPLETE）为每个阶段、每个容器单独捕获 Throwable 并归类为
 * ModLoadingException——一个 mod 的构造异常绝不打断同批其它 mod。本类提供与
 * 之同构的**分类面**：所有 Forge 入口链失败统一输出可 grep 的
 * {@code [FORGE] mod=<id> stage=<STAGE> verdict=<CATEGORY> class=<entry> cause=<root> at <frame>}
 * 证据行，并给出类别常量供 verdict 诊断拼接。
 *
 * 类别（verdict 字段取值）：
 *   CLASS_NOT_FOUND          入口类/依赖类缺失（CNFE / NCDFE 非静态初始化形态）
 *   STATIC_INIT_FAILED       类静态初始化失败（ExceptionInInitializerError，根因为 clinit 真实异常）
 *   STATIC_INIT_FOLLOWUP     已失败 clinit 的后续引用（"Could not initialize class X" NCDFE）
 *   LINKAGE_MEMBER_MISSING   NoSuchMethodError / NoSuchFieldError（SRG/映射断链）
 *   LINKAGE_INCOMPATIBLE     IncompatibleClassChangeError / AbstractMethodError（桩形态不兼容）
 *   LINKAGE_VERIFY           VerifyError / ClassFormatError / BadClassFormatException（字节码桥断链）
 *   ACCESS_DENIED            IllegalAccessError / IllegalAccessException
 *   CONSTRUCTOR_THREW        构造器真实执行后抛出（mod 代码异常）
 *   NO_USABLE_CONSTRUCTOR    无可用构造器（无参缺失且参数不可注入）
 *   INSTANTIATION_FAILED     抽象类 / 非静态内部类等实例化失败
 *   HANDLER_THREW            事件处理器 / Supplier 懒加载真实异常（mod 代码）
 *   EXIT_ATTEMPT_BLOCKED     mod 调用 System.exit 被 Nexus ExitGuard 拦截
 *   RESOURCE_EXHAUSTED      OutOfMemoryError / StackOverflowError
 *   UNKNOWN                  其它
 */
public final class ForgeDiagnostics {

    /** 证据行前缀（日志 grep 锚点）。 */
    public static final String PREFIX = "[FORGE]";

    public static final String CLASS_NOT_FOUND = "CLASS_NOT_FOUND";
    public static final String STATIC_INIT_FAILED = "STATIC_INIT_FAILED";
    public static final String STATIC_INIT_FOLLOWUP = "STATIC_INIT_FOLLOWUP";
    public static final String LINKAGE_MEMBER_MISSING = "LINKAGE_MEMBER_MISSING";
    public static final String LINKAGE_INCOMPATIBLE = "LINKAGE_INCOMPATIBLE";
    public static final String LINKAGE_VERIFY = "LINKAGE_VERIFY";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    public static final String CONSTRUCTOR_THREW = "CONSTRUCTOR_THREW";
    public static final String NO_USABLE_CONSTRUCTOR = "NO_USABLE_CONSTRUCTOR";
    public static final String INSTANTIATION_FAILED = "INSTANTIATION_FAILED";
    public static final String HANDLER_THREW = "HANDLER_THREW";
    public static final String EXIT_ATTEMPT_BLOCKED = "EXIT_ATTEMPT_BLOCKED";
    public static final String RESOURCE_EXHAUSTED = "RESOURCE_EXHAUSTED";
    public static final String UNKNOWN = "UNKNOWN";

    /** 阶段名（与 FML ModLoadingStage 同名，便于对照真实堆栈）。 */
    public static final String STAGE_CLASS_LOAD = "CLASS_LOAD";
    public static final String STAGE_CONSTRUCT = "CONSTRUCT";
    public static final String STAGE_STATIC_SUBSCRIBE = "STATIC_SUBSCRIBE";
    public static final String STAGE_COMMON_SETUP = "COMMON_SETUP";
    public static final String STAGE_LOAD_REGISTRIES = "LOAD_REGISTRIES";
    public static final String STAGE_LOAD_COMPLETE = "LOAD_COMPLETE";

    private ForgeDiagnostics() {
    }

    /** 分类（沿 cause 链找第一个可归类异常；外层反射包装不参与判定）。 */
    public static String classify(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 16) {
            String cat = classifySingle(cur);
            if (cat != null) {
                return cat;
            }
            Throwable next = cur.getCause();
            if (next == cur) {
                break;
            }
            cur = next;
            depth++;
        }
        // 链上无链接/初始化族特征：根因为非反射包装的真实异常 -> mod 代码抛出
        Throwable root = rootCause(t);
        if (root != null && !(root instanceof ReflectiveOperationException)
                && !(root instanceof LinkageError)) {
            return HANDLER_THREW;
        }
        return UNKNOWN;
    }

    /** 构造器场景分类：mod 代码真实抛出（无链接/初始化族特征）归 CONSTRUCTOR_THREW。 */
    public static String classifyConstruct(Throwable t) {
        String cat = classify(t);
        return HANDLER_THREW.equals(cat) ? CONSTRUCTOR_THREW : cat;
    }

    private static String classifySingle(Throwable c) {
        if (c instanceof NoClassDefFoundError) {
            String m = c.getMessage();
            if (m != null && m.startsWith("Could not initialize class")) {
                return STATIC_INIT_FOLLOWUP;
            }
            return CLASS_NOT_FOUND;
        }
        if (c instanceof ClassNotFoundException) {
            return CLASS_NOT_FOUND;
        }
        if (c instanceof ExceptionInInitializerError) {
            return STATIC_INIT_FAILED;
        }
        if (c instanceof NoSuchMethodError || c instanceof NoSuchFieldError) {
            return LINKAGE_MEMBER_MISSING;
        }
        if (c instanceof IncompatibleClassChangeError) {
            // AbstractMethodError / IllegalSubclassError 等 ICCE 子族同归
            return LINKAGE_INCOMPATIBLE;
        }
        if (c instanceof VerifyError || c instanceof ClassFormatError) {
            return LINKAGE_VERIFY;
        }
        if (c instanceof IllegalAccessError || c instanceof IllegalAccessException) {
            return ACCESS_DENIED;
        }
        if (c instanceof InstantiationException) {
            return INSTANTIATION_FAILED;
        }
        if (c instanceof OutOfMemoryError || c instanceof StackOverflowError) {
            return RESOURCE_EXHAUSTED;
        }
        if (c instanceof ClassCastException) {
            // 仅当桥接类型（net.minecraft / forge / neoforge 命名空间）出现在消息中才按
            // CastShim 桥断链族归类；mod 自身逻辑 CCE 仍为 HANDLER_THREW
            String m = c.getMessage();
            if (m != null && (m.contains("net.minecraft") || m.contains("net.minecraftforge")
                    || m.contains("net.neoforged"))) {
                return LINKAGE_INCOMPATIBLE;
            }
            return null;
        }
        if (isExitBlocked(c)) {
            return EXIT_ATTEMPT_BLOCKED;
        }
        if (c.getMessage() != null && c.getMessage().startsWith("no usable constructor")) {
            return NO_USABLE_CONSTRUCTOR;
        }
        return null;
    }

    private static boolean isExitBlocked(Throwable c) {
        for (Class<?> k = c.getClass(); k != null && k != Throwable.class; k = k.getSuperclass()) {
            if (k.getName().endsWith("NexusProbeExitException")) {
                return true;
            }
        }
        return false;
    }

    /** 根因：解包 InvocationTargetException / 反射包装 / EIIE 外壳，取链尾真实异常。 */
    public static Throwable rootCause(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 16) {
            Throwable next = cur.getCause();
            if (next == null || next == cur) {
                break;
            }
            // 反射包装（ITE）与静态初始化外壳（EIIE）必须穿透；其它包装保留最外层作为
            // 上下文但继续下探，最终返回链尾（与 EntrypointInvoker.diagnosticOf 同口径）
            cur = next;
            depth++;
        }
        return cur;
    }

    /**
     * 构造器场景的"真实抛出"异常：InvocationTargetException 直接取 cause；
     * ExceptionInInitializerError 取 cause（clinit 真实异常）。
     */
    public static Throwable unwrapInvocation(Throwable t) {
        if (t instanceof InvocationTargetException && t.getCause() != null) {
            return t.getCause();
        }
        if (t instanceof ExceptionInInitializerError && t.getCause() != null) {
            return t.getCause();
        }
        return t;
    }

    /** 首个非内核/非反射帧（mod 代码定位）。 */
    public static String frameOf(Throwable t) {
        Throwable start = t;
        for (int hop = 0; hop < 4 && start != null; hop++) {
            for (StackTraceElement ste : start.getStackTrace()) {
                String cn = ste.getClassName();
                if (cn.startsWith("java.lang.reflect.") || cn.startsWith("jdk.internal.reflect.")
                        || cn.startsWith("sun.reflect.") || cn.startsWith("nexus.")) {
                    continue;
                }
                return ste.getClassName() + "." + ste.getMethodName() + "(" + ste.getFileName() + ":"
                        + ste.getLineNumber() + ")";
            }
            start = start.getCause();
            if (start == t) {
                break;
            }
        }
        return "?";
    }

    /** 短根因描述（类名 + 首行消息，截断 240 字）。 */
    public static String shortCause(Throwable t) {
        Throwable root = rootCause(t);
        if (root == null) {
            return "none";
        }
        String msg = root.getMessage();
        if (msg == null) {
            msg = "";
        }
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.substring(0, nl);
        }
        if (msg.length() > 240) {
            msg = msg.substring(0, 240) + "...";
        }
        String cn = root.getClass().getName();
        // NCDFE 的消息已含类名，避免重复
        return cn + (msg.isEmpty() ? "" : ": " + msg);
    }

    /**
     * 标准证据行：
     * {@code [FORGE] mod=<modId> stage=<stage> verdict=<cat> class=<entry> cause=<root class>: <msg> at <frame>}。
     */
    public static String line(String stage, String modId, String entryClass, Throwable t) {
        return lineWith(stage, modId, entryClass, t, t == null ? null : classify(t));
    }

    /** 带显式类别的证据行（构造器场景用 classifyConstruct 等）。 */
    public static String lineWith(String stage, String modId, String entryClass, Throwable t, String category) {
        Throwable root = t == null ? null : rootCause(t);
        String cause = root == null ? "none"
                : root.getClass().getName() + (root.getMessage() == null ? "" : ": " + firstLine(root.getMessage()));
        if (cause.length() > 300) {
            cause = cause.substring(0, 300) + "...";
        }
        return PREFIX + " mod=" + (modId == null || modId.isEmpty() ? "?" : modId)
                + " stage=" + stage
                + " verdict=" + (t == null ? "OK" : category)
                + (entryClass == null ? "" : " class=" + entryClass)
                + (t == null ? "" : " cause=" + cause + " at " + frameOf(t));
    }

    /** 处理器证据行（总线分发阶段：处理器/Supplier 懒加载异常）。 */
    public static String handlerLine(String bus, String modId, String eventSimpleName, String handler,
            Throwable t) {
        return PREFIX + " bus=" + bus + " mod=" + (modId == null ? "?" : modId)
                + " stage=" + eventSimpleName + " verdict=" + classify(t)
                + " handler=" + (handler == null ? "?" : handler)
                + " cause=" + shortCause(t) + " at " + frameOf(t);
    }

    private static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl >= 0 ? s.substring(0, nl) : s;
    }
}
