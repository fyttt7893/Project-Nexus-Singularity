package net.minecraftforge.fml.common;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import nexus.core.NexusLogger;
import nexus.translate.ForgeSrgRemapper;
import nexus.translate.TranslationEngine;

/**
 * Forge ObfuscationReflectionHelper（内核 API 面）：SRG 名反射。
 * V9.6 R2-3（R1-6 REQUEST #3 落地）：SRG 形名（field_/func_ TSRG1、f_/m_ TSRG2）
 * 先经当前翻译会话的 SRG 链（TranslationSession.srgChain() 的
 * ForgeSrgRemapper.resolveField/resolveMethod——srg id 全局唯一，
 * 名称级全局键可独立命中）解析为宿主成员名，再沿父类链 getDeclaredField/
 * getDeclaredMethod；未解析/无会话回退原名（旧纯反射语义保留，日志一行可诊断），
 * 两名皆无命中时抛真实 NoSuchFieldException/IllegalStateException——不静默伪造。
 *
 * 会话定位（本类为 parent-first 共享类，mod 调用方在隔离舱内）：
 * 栈帧调用方类加载器（child-first 的 nexus 隔离加载器持有会话）→ TCCL，
 * 经其 public session() 反射取得（不引编译期依赖，避免可动域→nexus.load 新引用；
 * 本类仅引用 nexus.translate.* / nexus.core.NexusLogger 内核域，方向合法：
 * 内核先加载）。无链/未命中均回退原名，加载绝不因此中断。
 */
public final class ObfuscationReflectionHelper {

    private ObfuscationReflectionHelper() {
    }

    /** 栈帧类引用保留（会话定位：调用方声名类的加载器）。 */
    private static final StackWalker STACK = StackWalker.getInstance(
            java.util.Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE));

    /** 加载器类 -> session() 访问器（或 NO_SESSION 负缓存；键为类不持舱实例，
     * 不阻碍 R-02 卸载）。 */
    private static final ConcurrentHashMap<Class<?>, Object> SESSION_ACCESS =
            new ConcurrentHashMap<>();
    private static final Object NO_SESSION = new Object();

    /** 诊断日志去重限量（镜像 ForgeSrgRemapper.recordMiss 纪律：128 去重 / 32 打印，
     * 防整 jar 千级残留 srg 引用日志风暴）。 */
    private static final Set<String> DIAG_SEEN = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger DIAG_LOGGED = new AtomicInteger();

    // ================= 字段（getPrivateValue/setPrivateValue 泛型包装走同一链） =================

    public static <T, E> T getPrivateValue(Class<? super E> classToAccess, E instance, String name) {
        try {
            Field f = findField(classToAccess, name);
            f.setAccessible(true);
            return (T) f.get(instance);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("ObfuscationReflectionHelper: field '" + name
                    + "' not found on " + classToAccess.getName(), e);
        }
    }

    public static <T, E> void setPrivateValue(Class<? super E> classToAccess, E instance,
            T value, String name) {
        try {
            Field f = findField(classToAccess, name);
            f.setAccessible(true);
            f.set(instance, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("ObfuscationReflectionHelper: field '" + name
                    + "' not found on " + classToAccess.getName(), e);
        }
    }

    /**
     * SRG 名字段定位：srgChain().resolveField(owner, srgName, "") 解析宿主名
     * （srg id 全局唯一，名称级键独立命中；运行期无字段类型 desc 故传 ""），
     * 解析名优先、原名回退，父类链逐级 getDeclaredField。全 miss 抛真实
     * NoSuchFieldException（可诊断，不静默）。
     */
    public static Field findField(Class<?> clazz, String srgName) throws NoSuchFieldException {
        if (clazz == null || srgName == null) {
            throw new NoSuchFieldException(String.valueOf(srgName));
        }
        TranslationEngine.TranslationSession session = isSrgMemberName(srgName)
                ? currentSession() : null;
        ForgeSrgRemapper chain = session != null ? session.srgChain() : null;
        String resolved = null;
        if (chain != null) {
            resolved = safeResolve(false, chain, clazz, srgName, "");
        } else if (isSrgMemberName(srgName)) {
            diag(true, "nosession|field|" + srgName,
                    "ObfuscationReflectionHelper: no SRG chain in translation session"
                            + " (session=" + (session == null ? "absent" : "no srgChain")
                            + ") for field '" + srgName + "' on " + clazz.getName()
                            + " — pure reflection kept (SRG name will miss on obfuscated host)");
        }
        if (chain != null && resolved == null) {
            diag(true, "unresolved|field|" + srgName,
                    "ObfuscationReflectionHelper: SRG chain did not resolve field '"
                            + srgName + "' on " + clazz.getName()
                            + " — falling back to original name");
        } else if (resolved != null && !resolved.equals(srgName)) {
            diag(false, "hit|field|" + srgName,
                    "ObfuscationReflectionHelper: SRG field '" + srgName + "' -> '"
                            + resolved + "' on " + clazz.getName());
        }
        for (String candidate : nameCandidates(srgName, resolved)) {
            for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField(candidate);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException notHere) {
                    // 沿父类链继续（旧语义）
                }
            }
        }
        throw new NoSuchFieldException(srgName);
    }

    // ================= 方法 =================

    /**
     * SRG 名方法定位（真实 Forge 1.12.2 FML 语义面）：参数类型构造 args-only
     * desc（宿主运行期形态；经 srg.mapDescRuntime desc 桥补试 mod 命名空间限定
     * 形态——运行期 Class 形态下通常恒等，桥对宿主形名幂等无害），先
     * srgChain().resolveMethod(owner, srgName, desc)（srg id 全局唯一，desc 失配
     * 时名称级键兜底）解析宿主名，解析名优先、原名回退，父类链逐级
     * getDeclaredMethod。全 miss 抛真实 IllegalStateException（真实 Forge 为
     * UnableToFindMethodException 语义面：unchecked、不静默）。
     */
    public static Method findMethod(Class<?> clazz, String srgName, Class<?>... parameterTypes) {
        if (clazz == null || srgName == null) {
            throw new IllegalStateException("ObfuscationReflectionHelper: method '"
                    + srgName + "' not resolvable (null class/name)");
        }
        Class<?>[] params = parameterTypes == null ? new Class<?>[0] : parameterTypes;
        String argsDesc = argsDescriptor(params);
        TranslationEngine.TranslationSession session = isSrgMemberName(srgName)
                ? currentSession() : null;
        ForgeSrgRemapper chain = session != null ? session.srgChain() : null;
        String resolved = null;
        if (chain != null) {
            for (String desc : descCandidates(chain, argsDesc)) {
                resolved = safeResolve(true, chain, clazz, srgName, desc);
                if (resolved != null) {
                    break;
                }
            }
        } else if (isSrgMemberName(srgName)) {
            diag(true, "nosession|method|" + srgName,
                    "ObfuscationReflectionHelper: no SRG chain in translation session"
                            + " (session=" + (session == null ? "absent" : "no srgChain")
                            + ") for method '" + srgName + argsDesc + "' on "
                            + clazz.getName() + " — pure reflection kept");
        }
        if (chain != null && resolved == null) {
            diag(true, "unresolved|method|" + srgName,
                    "ObfuscationReflectionHelper: SRG chain did not resolve method '"
                            + srgName + argsDesc + "' on " + clazz.getName()
                            + " — falling back to original name");
        } else if (resolved != null && !resolved.equals(srgName)) {
            diag(false, "hit|method|" + srgName,
                    "ObfuscationReflectionHelper: SRG method '" + srgName + "' -> '"
                            + resolved + "' on " + clazz.getName());
        }
        for (String candidate : nameCandidates(srgName, resolved)) {
            for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(candidate, params);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException notHere) {
                    // 沿父类链继续（旧语义）
                }
            }
        }
        throw new IllegalStateException("ObfuscationReflectionHelper: method '" + srgName
                + "' " + argsDesc + " not found on " + clazz.getName());
    }

    /** 方法名存在性检查（Clumps 网络注册路径使用）——SRG 形名同样先经链解析。 */
    public static boolean methodExists(Class<?> clazz, String name) {
        if (clazz == null || name == null) {
            return false;
        }
        String resolved = null;
        if (isSrgMemberName(name)) {
            TranslationEngine.TranslationSession session = currentSession();
            ForgeSrgRemapper chain = session != null ? session.srgChain() : null;
            if (chain != null) {
                resolved = safeResolve(true, chain, clazz, name, "");
            } else {
                diag(true, "nosession|method|" + name,
                        "ObfuscationReflectionHelper: no SRG chain in translation session"
                                + " (session=" + (session == null ? "absent" : "no srgChain")
                                + ") for method '" + name + "' on " + clazz.getName()
                                + " — pure reflection kept");
            }
        }
        for (String candidate : nameCandidates(name, resolved)) {
            for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(candidate)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ================= SRG 链接线（可动域 -> 内核域 nexus.translate，方向合法） =================

    /** resolveMethod/resolveField 自身已全链容错（miss 返 null），此处再兜一层：
     * 反射门面绝不因链缺陷中断加载。 */
    private static String safeResolve(boolean method, ForgeSrgRemapper chain,
            Class<?> owner, String name, String desc) {
        try {
            String ownerInternal = owner.getName().replace('.', '/');
            return method ? chain.resolveMethod(ownerInternal, name, desc)
                    : chain.resolveField(ownerInternal, name, desc);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 当前翻译会话定位：①栈帧调用方类加载器（mod 调用方定义于持有会话的隔离
     * 加载器——child-first，本类 parent-first 共享故自身帧不命中）；②TCCL 及其
     * 父链（ForgeKernel/PluginClassLoader 在 mod 驱动期将 TCCL 设为舱加载器）。
     * 经加载器 public session() 反射取得（无 nexus.load 编译期依赖）。未命中返 null。
     */
    private static TranslationEngine.TranslationSession currentSession() {
        ClassLoader own = ObfuscationReflectionHelper.class.getClassLoader();
        LinkedHashSet<ClassLoader> candidates = new LinkedHashSet<>(8);
        try {
            STACK.walk(stream -> {
                stream.limit(32).forEach(f -> {
                    try {
                        Class<?> dc = f.getDeclaringClass();
                        ClassLoader cl = dc == null ? null : dc.getClassLoader();
                        if (cl != null && cl != own) {
                            candidates.add(cl);
                        }
                    } catch (Throwable ignored) {
                        // 隐藏帧等：跳过，绝不抛
                    }
                });
                return null;
            });
        } catch (Throwable ignored) {
            // 栈遍历缺陷不允许中断加载
        }
        try {
            for (ClassLoader c = Thread.currentThread().getContextClassLoader();
                    c != null; c = c.getParent()) {
                candidates.add(c);
            }
        } catch (Throwable ignored) {
            // 同上
        }
        for (ClassLoader cl : candidates) {
            TranslationEngine.TranslationSession s = sessionOf(cl);
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /** 单加载器会话探取（按加载器类缓存 session() 反射元数据；ClassCastException
     * 等形态不符按无会话处理）。 */
    private static TranslationEngine.TranslationSession sessionOf(ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        try {
            Object access = SESSION_ACCESS.computeIfAbsent(loader.getClass(),
                    ObfuscationReflectionHelper::sessionAccessor);
            if (!(access instanceof Method)) {
                return null;
            }
            Object s = ((Method) access).invoke(loader);
            return (TranslationEngine.TranslationSession) s;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object sessionAccessor(Class<?> loaderClass) {
        try {
            Method m = loaderClass.getMethod("session");
            if (!TranslationEngine.TranslationSession.class.isAssignableFrom(m.getReturnType())) {
                return NO_SESSION;
            }
            return m;
        } catch (Throwable t) {
            return NO_SESSION;
        }
    }

    // ================= 私有工具 =================

    /** 解析名候选序：解析名优先，原名回退（旧语义保留）。 */
    private static String[] nameCandidates(String requested, String resolved) {
        if (resolved == null || resolved.equals(requested)) {
            return new String[] { requested };
        }
        return new String[] { resolved, requested };
    }

    /** desc 候选：运行期构造 desc + mapDescRuntime 桥译形态（mod 命名空间限定
     * -> 宿主 obf；对宿主形名幂等）。 */
    private static List<String> descCandidates(ForgeSrgRemapper chain, String desc) {
        List<String> out = new ArrayList<>(2);
        if (desc != null) {
            out.add(desc);
        }
        try {
            String bridged = chain.mapDescRuntime(desc);
            if (bridged != null && !bridged.equals(desc)) {
                out.add(bridged);
            }
        } catch (Throwable ignored) {
            // 桥缺陷不影响主路径
        }
        return out;
    }

    private static String argsDescriptor(Class<?>[] params) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : params) {
            sb.append(descriptorOf(p));
        }
        return sb.append(')').toString();
    }

    private static String descriptorOf(Class<?> c) {
        if (c == int.class) {
            return "I";
        }
        if (c == long.class) {
            return "J";
        }
        if (c == double.class) {
            return "D";
        }
        if (c == float.class) {
            return "F";
        }
        if (c == boolean.class) {
            return "Z";
        }
        if (c == byte.class) {
            return "B";
        }
        if (c == char.class) {
            return "C";
        }
        if (c == short.class) {
            return "S";
        }
        if (c == void.class) {
            return "V";
        }
        if (c.isArray()) {
            return c.getName().replace('.', '/'); // "[Lfoo.Bar;" -> "[Lfoo/Bar;"
        }
        return "L" + c.getName().replace('.', '/') + ";";
    }

    /**
     * SRG 成员名形态（镜像 ForgeSrgRemapper.isSrgMemberName——彼方法包私有，
     * 本包不可见；两处必须保持同步：func_/field_（TSRG1）+ m_/f_（TSRG2），
     * NsmeBridgeSrgMember 亦同此镜像）。
     */
    private static boolean isSrgMemberName(String name) {
        return name != null && (name.startsWith("func_") || name.startsWith("field_")
                || name.startsWith("m_") || name.startsWith("f_"));
    }

    /** 诊断日志（去重 128 / 打印 32，防风暴；绝不抛）。 */
    private static void diag(boolean warn, String key, String msg) {
        try {
            if (DIAG_SEEN.size() >= 128 || !DIAG_SEEN.add(key)) {
                return;
            }
            if (DIAG_LOGGED.incrementAndGet() > 32) {
                return;
            }
            if (warn) {
                NexusLogger.warn(msg);
            } else {
                NexusLogger.info(msg);
            }
        } catch (Throwable ignored) {
            // 日志路径绝不抛
        }
    }
}
