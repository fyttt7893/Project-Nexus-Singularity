package nexus.load;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * HostFieldBridge（R8-4 / SA-8.4）：跨 loader 非公有字段访问桥（V9.6 R8 新建，SA-8.4 名下）。
 *
 * 真实失败面（results/round_1/nexus-loader.log:4026，host=1.21.1，逐字）：
 *  - create-1.20.1-6.0.8.jar：java.lang.IllegalAccessError: class
 *    com.tterrag.registrate.AbstractRegistrate tried to access private field ctb.i
 *    (AbstractRegistrate is in unnamed module of loader 'nexus-probe-create' @347f059c;
 *     ctb is in unnamed module of loader java.net.URLClassLoader @d8fc855)
 *    @ AbstractRegistrate.&lt;init&gt;(181) &larr; CreateRegistrate &larr; Create.&lt;clinit&gt;(91)。
 *  - 字节级源（javap Registrate-MC1.20-1.3.3.jar jarjar）：bci 57 GETSTATIC
 *    CreativeModeTabs.f_256750_（SRG，官方名 SEARCH）。宿主侧（javap 1.21.1 server.jar）：
 *    {@code public class ctb { private static final akq<cta> i; }}——vanilla 宿主无 Forge
 *    access-transformer，SEARCH 在官方映射即 private static final；重映射链（SRG→mojmap→
 *    obf）已正确解析出 ctb.i，仅访问权限失败（24w06a 宿主同机制：cou.g）。
 *
 * 根因：bay（unnamed module of NexusClassLoader）内的 mod 字节经翻译重映射后以直接字段指令
 * 访问宿主 obf 类的非公有字段。JVM 对 private 成员的访问检查与 classloader / runtime package
 * 归并无关（同 loader 归并救不了 private——只能救 package-private），唯一装载器无关通路 =
 * 反射 + setAccessible(true)（双方均在 unnamed module，无模块开放限制）。
 *
 * 本桥（与 NSME 桥族同哲学，NexusClassLoader/CastShim 名下段）：
 *  1. {@link #rewrite(String, byte[], NexusClassLoader)}：defineClass 前置改写。仅当字段
 *     指令的目标类经运行时同序探测解析到<b>宿主加载器</b>（跨 loader）且声明字段<b>非公有</b>
 *     时，把 GETSTATIC/PUTSTATIC/GETFIELD/PUTFIELD 改写为 INVOKESTATIC 本桥访问器
 *     （栈序设计：Class/name 常量一律追加压栈，桥方法按既有栈序取参，零 SWAP）。
 *     bay 自有类（mod jar / 引擎生成类）与 parent-first 委派面一律不改写；宿主层级找不到
 *     字段名不改写（保留真实 NoSuchFieldError 诊断，归 SRG 成员桥族）。
 *  2. 运行时访问器：getStatic/putStatic/getField/putField × Object + 8 原子型，Field 缓存 +
 *     setAccessible(true)。反射静态访问按 JLS 12.4.1 触发目标类初始化（与原 getstatic 语义
 *     一致）。putStatic 对 static final 写入受 JDK 反射限制（真实 IllegalAccessException，
 *     语义如实）。读取路径（getStatic/getField，证据面）无条件放行。
 *
 * 红线遵守：不改写宿主字节（只改写 bay 内 mod 字节）；无 MC/混淆类硬编码字面（owner/name
 * 全部来自被改写字节，运行时反射探测）。
 */
public final class HostFieldBridge {

    /** 本桥 internal 名（改写后的 INVOKESTATIC 目标）。 */
    static final String BRIDGE_INTERNAL = "nexus/load/HostFieldBridge";

    /** Field 解析缓存：owner Class -> (name -> 已 setAccessible 的 Field)。 */
    private static final Map<Class<?>, Map<String, Field>> FIELDS = new ConcurrentHashMap<>();

    // ================= 运行时访问器（改写后 INVOKESTATIC 目标） =================

    /** 读宿主静态 Object/数组字段。 */
    public static Object getStatic(Class<?> owner, String name) {
        try {
            return resolve(owner, name).get(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStatic", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 int 字段。 */
    public static int getStaticI(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getInt(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticI", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 long 字段。 */
    public static long getStaticJ(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getLong(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticJ", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 float 字段。 */
    public static float getStaticF(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getFloat(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticF", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 double 字段。 */
    public static double getStaticD(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getDouble(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticD", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 boolean 字段。 */
    public static boolean getStaticZ(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getBoolean(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticZ", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 byte 字段。 */
    public static byte getStaticB(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getByte(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticB", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 short 字段。 */
    public static short getStaticS(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getShort(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticS", owner, name, accessFailure);
        }
    }

    /** 读宿主静态 char 字段。 */
    public static char getStaticC(Class<?> owner, String name) {
        try {
            return resolve(owner, name).getChar(null);
        } catch (Throwable accessFailure) {
            throw asRuntime("getStaticC", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 Object/数组字段（static final 写入受 JDK 反射限制——真实异常如实抛出）。 */
    public static void putStatic(Object value, Class<?> owner, String name) {
        try {
            resolve(owner, name).set(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStatic", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 int 字段。 */
    public static void putStaticI(int value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setInt(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticI", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 long 字段。 */
    public static void putStaticJ(long value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setLong(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticJ", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 float 字段。 */
    public static void putStaticF(float value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setFloat(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticF", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 double 字段。 */
    public static void putStaticD(double value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setDouble(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticD", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 boolean 字段。 */
    public static void putStaticZ(boolean value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setBoolean(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticZ", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 byte 字段。 */
    public static void putStaticB(byte value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setByte(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticB", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 short 字段。 */
    public static void putStaticS(short value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setShort(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticS", owner, name, accessFailure);
        }
    }

    /** 写宿主静态 char 字段。 */
    public static void putStaticC(char value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setChar(null, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putStaticC", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 Object/数组字段（owner = 常量池声明者，与 JVM 字段解析同序，不受子类同名字段遮蔽）。 */
    public static Object getField(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).get(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getField", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 int 字段。 */
    public static int getFieldI(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getInt(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldI", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 long 字段。 */
    public static long getFieldJ(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getLong(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldJ", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 float 字段。 */
    public static float getFieldF(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getFloat(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldF", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 double 字段。 */
    public static double getFieldD(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getDouble(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldD", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 boolean 字段。 */
    public static boolean getFieldZ(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getBoolean(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldZ", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 byte 字段。 */
    public static byte getFieldB(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getByte(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldB", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 short 字段。 */
    public static short getFieldS(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getShort(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldS", owner, name, accessFailure);
        }
    }

    /** 读宿主实例 char 字段。 */
    public static char getFieldC(Object target, Class<?> owner, String name) {
        try {
            return resolve(owner, name).getChar(target);
        } catch (Throwable accessFailure) {
            throw asRuntime("getFieldC", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 Object/数组字段。 */
    public static void putField(Object target, Object value, Class<?> owner, String name) {
        try {
            resolve(owner, name).set(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putField", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 int 字段。 */
    public static void putFieldI(Object target, int value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setInt(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldI", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 long 字段。 */
    public static void putFieldJ(Object target, long value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setLong(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldJ", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 float 字段。 */
    public static void putFieldF(Object target, float value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setFloat(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldF", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 double 字段。 */
    public static void putFieldD(Object target, double value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setDouble(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldD", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 boolean 字段。 */
    public static void putFieldZ(Object target, boolean value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setBoolean(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldZ", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 byte 字段。 */
    public static void putFieldB(Object target, byte value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setByte(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldB", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 short 字段。 */
    public static void putFieldS(Object target, short value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setShort(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldS", owner, name, accessFailure);
        }
    }

    /** 写宿主实例 char 字段。 */
    public static void putFieldC(Object target, char value, Class<?> owner, String name) {
        try {
            resolve(owner, name).setChar(target, value);
        } catch (Throwable accessFailure) {
            throw asRuntime("putFieldC", owner, name, accessFailure);
        }
    }

    // ================= 反射解析（Field 缓存 + setAccessible） =================

    /**
     * owner 层级解析字段（与 JVM 字段解析同序：声明者起逐级上溯）并 setAccessible(true)。
     * 命中即缓存；层级耗尽抛 IllegalStateException（改写期已验证存在，运行期耗尽 =
     * 宿主类被替换/重定义的病态面）。
     */
    private static Field resolve(Class<?> owner, String name) {
        Map<String, Field> perClass = FIELDS.computeIfAbsent(owner, k -> new ConcurrentHashMap<>());
        Field hit = perClass.get(name);
        if (hit != null) {
            return hit;
        }
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                perClass.put(name, field);
                return field;
            } catch (NoSuchFieldException declaredHigher) {
                // 声明者在上层：继续上溯（与 JVM 字段解析同序）
            } catch (SecurityException moduleDenied) {
                throw new IllegalStateException("HostFieldBridge: setAccessible denied for "
                        + c.getName() + "." + name + " (module not open)", moduleDenied);
            }
        }
        throw new IllegalStateException("HostFieldBridge: field '" + name
                + "' not found on host hierarchy of " + owner.getName());
    }

    private static IllegalStateException asRuntime(String op, Class<?> owner, String name,
            Throwable cause) {
        return new IllegalStateException("HostFieldBridge." + op + " " + owner.getName()
                + "." + name + ": " + cause, cause);
    }

    // ================= 字节码改写（defineClass 前置） =================

    /**
     * 对 bay 内类字节执行跨 loader 非公有字段访问改写（NexusClassLoader.defineThroughPipeline
     * 在 TranslationEngine.rewrite 之后调用——此时字段指令 owner 已是宿主运行时命名）。
     *
     * 判定（运行时同序探测，逐 (owner,name,desc) 每舱缓存）：
     *  ① bay 命名空间自有（mod jar / 引擎生成类 / 已由 bay 定义）→ 同 loader，不改写；
     *  ② parent-first 委派面（java. / org.bukkit. / net.minecraftforge. 等）→ 运行时经
     *     父链解析，宿主副本判定面失真，不改写（保持原样）；
     *  ③ 宿主加载器解析成功（与运行时 hostFallback 同通道）且声明字段非公有 → 改写为
     *     本桥 INVOKESTATIC + checkcast（对象/数组返回值），原子型走类型化访问器；
     *  ④ 宿主层级无此字段 → 不改写（真实 NoSuchFieldError 可诊断，归 SRG 成员桥族）。
     * 失败容错：改写异常时保留原字节（原语义真实报错），首因落日志。
     *
     * @param className 被定义类 binary 名（改写判定排除自类）
     * @param bytes    管线当前字节
     * @param bay      承载本类的 NexusClassLoader（宿主回退探测 + 每舱缓存）
     */
    public static byte[] rewrite(String className, byte[] bytes, NexusClassLoader bay) {
        if (bytes == null || bay == null) {
            return bytes;
        }
        TranslationEngine.TranslationSession session = bay.session();
        if (session == null || !session.active) {
            return bytes;
        }
        ClassLoader hostLoader = hostLoader();
        if (hostLoader == null) {
            return bytes;
        }
        String selfInternal = className.replace('.', '/');
        try {
            ClassReader reader = new ClassReader(bytes);
            // 仅 COMPUTE_MAXS（栈形在原指令边界不变，frames 原样拷贝）——绝无
            // getCommonSuperClass 递归定义面（hot-fix #28 语义）。
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            boolean[] touched = {false};
            int[] count = {0};
            StringBuilder first = new StringBuilder();
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc,
                            signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitFieldInsn(int opcode, String owner, String name,
                                String desc) {
                            if ((opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC
                                    || opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD)
                                    && needsBridge(bay, hostLoader, selfInternal,
                                    owner, name, desc)) {
                                emitBridge(this, opcode, owner, name, desc);
                                if (count[0] == 0) {
                                    first.append(owner).append('.').append(name);
                                }
                                count[0]++;
                                touched[0] = true;
                                return;
                            }
                            super.visitFieldInsn(opcode, owner, name, desc);
                        }
                    };
                }
            }, 0);
            if (!touched[0]) {
                return bytes;
            }
            byte[] out = writer.toByteArray();
            NexusLogger.info("R8-4-HOST-FIELD-BRIDGE: " + className + " " + count[0]
                    + " cross-loader non-public field access(es) routed via setAccessible"
                    + " bridge (first: " + first + ")");
            return out;
        } catch (Throwable rewriteFailure) {
            NexusLogger.error("HostFieldBridge rewrite failed on " + className
                    + " (class kept original: field accesses will throw REAL errors)",
                    rewriteFailure);
            return bytes;
        }
    }

    /**
     * 单条字段指令是否需要桥接（每舱 (owner,name,desc) 缓存）。
     * 自类访问（nestmate/同类 private）永远合法，直接排除。
     */
    private static boolean needsBridge(NexusClassLoader bay, ClassLoader hostLoader,
            String selfInternal, String owner, String name, String desc) {
        if (owner == null || name == null || desc == null || owner.equals(selfInternal)) {
            return false;
        }
        String key = owner + '|' + name + '|' + desc;
        Boolean cached = bay.hostFieldBridgeDecisions.get(key);
        if (cached != null) {
            return cached;
        }
        boolean decision = decide(bay, hostLoader, owner, name);
        bay.hostFieldBridgeDecisions.put(key, decision);
        return decision;
    }

    /** 运行时同序探测：bay 自有 → 不桥；parent-first → 不桥；宿主解析 + 非公有 → 桥。 */
    private static boolean decide(NexusClassLoader bay, ClassLoader hostLoader,
            String owner, String name) {
        String binary = owner.replace('/', '.');
        try {
            if (bay.definesInBay(binary) || NexusClassLoader.isParentFirst(binary)) {
                return false;
            }
            Class<?> hostClass = Class.forName(binary, false, hostLoader);
            if (hostClass.getClassLoader() != hostLoader
                    || hostClass.getClassLoader() == bay) {
                return false; // 非宿主自有解析（委派串面）：不改写
            }
            for (Class<?> c = hostClass; c != null; c = c.getSuperclass()) {
                try {
                    Field declared = c.getDeclaredField(name);
                    return !Modifier.isPublic(declared.getModifiers());
                } catch (NoSuchFieldException declaredHigher) {
                    // 声明者在上层：继续上溯
                }
            }
            return false;
        } catch (ClassNotFoundException notInHost) {
            return false; // 宿主没有：走父链/真实报错，不改写
        } catch (Throwable probeFailure) {
            return false; // 探测失败：保守不改写（原语义保留）
        }
    }

    /**
     * 发射桥接指令序列。栈序设计（零 SWAP，原子型天然合法）：
     *  - GETSTATIC：[] +LDC Class +LDC name → (Class,String)T
     *  - PUTSTATIC：[value] +LDC Class +LDC name → (T,Class,String)V
     *  - GETFIELD：[target] +LDC Class +LDC name → (Object,Class,String)T
     *  - PUTFIELD：[target,value] +LDC Class +LDC name → (Object,T,Class,String)V
     * 对象/数组返回值后接 CHECKCAST 声明类型（校验器栈约束与原指令一致）。
     */
    private static void emitBridge(MethodVisitor mv, int opcode, String owner,
            String name, String desc) {
        String suffix = primitiveSuffix(desc);
        String bridgeName;
        String bridgeDesc;
        if (opcode == Opcodes.GETSTATIC) {
            bridgeName = "getStatic" + suffix;
            bridgeDesc = "(Ljava/lang/Class;Ljava/lang/String;)"
                    + (suffix.isEmpty() ? "Ljava/lang/Object;" : desc);
        } else if (opcode == Opcodes.PUTSTATIC) {
            bridgeName = "putStatic" + suffix;
            bridgeDesc = "(" + desc + "Ljava/lang/Class;Ljava/lang/String;)V";
        } else if (opcode == Opcodes.GETFIELD) {
            bridgeName = "getField" + suffix;
            bridgeDesc = "(Ljava/lang/Object;Ljava/lang/Class;Ljava/lang/String;)"
                    + (suffix.isEmpty() ? "Ljava/lang/Object;" : desc);
        } else {
            bridgeName = "putField" + suffix;
            bridgeDesc = "(Ljava/lang/Object;" + desc + "Ljava/lang/Class;Ljava/lang/String;)V";
        }
        mv.visitLdcInsn(Type.getObjectType(owner));
        mv.visitLdcInsn(name);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE_INTERNAL, bridgeName, bridgeDesc, false);
        boolean readAccess = opcode == Opcodes.GETSTATIC || opcode == Opcodes.GETFIELD;
        if (readAccess && suffix.isEmpty()) {
            mv.visitTypeInsn(Opcodes.CHECKCAST, checkType(desc));
        }
    }

    /** 原子型 desc → 访问器后缀；对象/数组返回 ""。 */
    private static String primitiveSuffix(String desc) {
        switch (desc) {
            case "I": return "I";
            case "J": return "J";
            case "F": return "F";
            case "D": return "D";
            case "Z": return "Z";
            case "B": return "B";
            case "S": return "S";
            case "C": return "C";
            default: return "";
        }
    }

    /** CHECKCAST 操作数：对象 desc 剥 L;，数组 desc 原样（visitTypeInsn 接受数组描述符）。 */
    private static String checkType(String desc) {
        if (desc.startsWith("L") && desc.endsWith(";")) {
            return desc.substring(1, desc.length() - 1);
        }
        return desc;
    }

    /** 宿主加载器（与 NexusClassLoader.hostFallback 同通道：引擎桥的 hostLoader()）。 */
    private static ClassLoader hostLoader() {
        TranslationEngine engine = TranslationEngine.get();
        return engine != null && engine.bridge() != null
                ? engine.bridge().hostLoader() : null;
    }

    private HostFieldBridge() {
    }
}
