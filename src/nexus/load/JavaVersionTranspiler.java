package nexus.load;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.RecordComponentNode;
import org.objectweb.asm.tree.VarInsnNode;

import nexus.compat.ClassFileVersion;
import nexus.core.NexusLogger;

/**
 * F11（v9.6 稳定化）：Java 跨版本字节码降级转译器 —— canonical 实现（nexus.load）。
 *
 * 场景：mod 以比宿主 JVM 更新的 JDK 编译（Java 25 -> class V69，宿主只接受 <= V65 等）。
 * JVM 在 defineClass 时以「文件头 major/minor」直接拒绝（UnsupportedClassVersionError），
 * 与其余字节码内容无关。本转译器把过新的类头安全降到宿主可加载的档位，并对
 * 版本敏感的类结构属性做同步降级（record/sealed/nestmates），使产出类在目标档 JVM
 * 上可装载、可验证、语义可用。
 *
 * ============ 降级矩阵（完整档位） ============
 * 受支持目标档（{@link #TARGET_MATRIX}）：
 *   V52 = Java 8（宿主下限档，远古生态默认）
 *   V55 = Java 11（LTS）
 *   V61 = Java 17（LTS）
 *   V65 = Java 21（LTS）
 *   V69 = Java 25（当前最高语言档）
 * 动态档：{@link ClassFileVersion#jvmMaxMajor()}（当前运行 JVM 的上限，
 * {@link #transpileIfNeeded(String, byte[])} 的默认目标）。
 * 任意 target ∈ [52, 65535] 且 < incoming major 的单档直降（V69 -> V52 一步完成，
 * 不存在也不需要中间档级联）。
 *
 * ============ 特性降级矩阵（v9.6 加固，ASM Tree API 同步处理） ============
 *   record（ACC_RECORD + Record 属性，V60+）-> 普通类（目标 < V60 时）：
 *       清 ACC_RECORD 标志、删除 Record 属性、超类 java/lang/Record -> java/lang/Object
 *       （含构造器 invokespecial 与类级 Signature 前缀同步改写）；javac 生成的
 *       equals/hashCode/toString 是 invokedynamic + java/lang/runtime/ObjectMethods
 *       bootstrap（V16 前宿主无此类 -> 首次调用即 NoSuchMethodError），改写为对
 *       {@link RecordBridge} 的直调（直线码，无跳转、零帧重算）；组件访问器是普通
 *       方法，原样保留即可。用户显式覆写的成员（无 ObjectMethods indy）不动。
 *   sealed（PermittedSubclasses 属性，V61+）-> 普通类/普通接口（目标 < V61 时）：
 *       删除 PermittedSubclasses（permits 移除）。sealed 语义（子类封锁）在旧 JVM
 *       上不存在，降级为「开放但行为可运行」+ 一次性 WARN（透明降级，绝不静默）。
 *   nestmates（NestHost/NestMembers 属性，V55+）：目标 < V55 时两属性【成对原样保留】
 *       ——巢成员的 NestHost 与巢宿主的 NestMembers 必须同步处理（Tree 一等字段
 *       原样回放，绝不单侧删除：半删 = 不一致巢拓扑）。SA-2.11 起在此基础上合成
 *       javac V55 前形态的 access$NNN 静态桥，消除「跨巢私有访问」执行期限制：
 *       声明侧（nest 参与者自身）为私有方法/字段合成包私有 static synthetic 桥并
 *       发布进程级桥表；访问侧把对巢同伴私有成员的 invoke/get/put 指令改写为桥直调
 *       （操作数栈形态逐位不变 -> 原 StackMapTable 帧继续有效，零帧重算）。整巢在
 *       手时（transpileAll / synthesizeNestBridges）整巢可修复；单类路径（类加载器
 *       逐类调用）在「声明者先于访问者被降级」时同样生效，否则保留直访 + 如实 WARN
 *       （桥表不可见时绝不盲改——盲改会把本来合法的调用变成 NoSuchMethodError）。
 *       残余边界（如实）：私有构造器与 MethodHandle/invokedynamic 引用私有成员的
 *       跨巢访问不在本轮桥化范围（NEW/DUP 改写涉及未初始化帧，MethodHandle 需重写
 *       bootstrap 参数）。
 *       历史注：JVM 对 < V55 类文件不启用巢访问检查（属性被版本门禁忽略），且 javac
 *       V55+ 产物不含 access$NNN 桥 —— 未桥化时跨巢私有访问在旧宿主上仍可能
 *       IllegalAccessError（Round 1 实测：datafixerupper 全量 V52 降级 467 类中仅
 *       DSL$Instances/Lifecycle 4 类因此初始化失败），属执行期语义降级，非装载/验证损坏。
 *   switch 模式匹配（java/lang/runtime/SwitchBootstraps 引导的 invokedynamic，
 *       V65+）：目标 < V65 时无法安全去糖（需整链 if-else 重写），降级继续 +
 *       一次性 WARN（相关调用点在旧 JVM 执行期可能 NoSuchMethodError；装载/验证
 *       不受影响——与 nestmates 同属执行期降级口径）。
 *   文本块（text blocks）：纯常量池字符串，无字节码差异 -> 无需处理（确认跳过）。
 *   instanceof 模式匹配：纯 checkcast 字节码，无版本差异 -> 无需处理。
 *   string concat indy（java/lang/invoke/StringConcatFactory，V55+）：目标 < V55
 *       时执行期可能 NoSuchMethodError -> 全局一次性 WARN（装载不受影响）。
 *
 * ============ 只处理模组类（net/minecraft 红线） ============
 * 本类绝不以 ClassWriter/Tree 改写 net/minecraft/** 命名空间（vanilla 类由宿主与
 * 重映射管线负责，F11 仅面向模组类）：按字节内 this_class 与调用方传入类名双重
 * 判定，命中即原字节直通 + 一次性 WARN，不进入任何 ASM 改写路径。
 *
 * ============ 帧表红线（v9.6 教训固化） ============
 * 版本号改动用「最小重写」：ClassReader 原样读入 -> 覆写 version 字段 ->
 * ClassWriter(0)（flags=0：不 COMPUTE_MAXS、不 COMPUTE_FRAMES）-> 原 StackMapTable
 * 帧逐帧原样传递（Tree 路径以 FrameNode 原样回放，等价）。绝不以 COMPUTE_FRAMES
 * 重算整类：getCommonSuperClass 在混合 classpath（部分父类不可加载）上会退化为
 * Object，产出看起来合法、验证期才爆炸的退化帧（VerifyError）。防御层：本类的
 * ClassWriter 覆写 getCommonSuperClass，一旦被调用（说明某处误开了重算）立即抛
 * IllegalStateException 终止改写，宁可退回原字节码也不产出退化帧。
 *
 * ============ 降级安全（不产出损坏类） ============
 * 降级前的特性安全扫描（纯字节级、零 ASM 依赖，见 {@link #scan}）：
 *   condy（CONSTANT_Dynamic，V55+）  ：目标 < V55 时旧 JVM 解析常量池直接
 *       ClassFormatError -> 明确拒绝降级，保留原字节码（condy 无法去糖）；
 *   preview class file（minor=0xFFFF）：预览版字节码与正式版语义不保证一致
 *       -> 一律拒绝。
 * 其余特性（record/sealed/nestmates）走 Tree 同步降级。拒绝永远伴随：明确原因
 * 日志 + REJECTED 计数 + 返回原字节（降级为真实 JVM 诊断路径，绝不"洗白"、绝不
 * 静默吞掉）。同一拒绝指纹只报一次：对同一集合/同一类重复调用不会重复拒绝。
 *
 * ============ 失败降级（绝不抛出） ============
 * {@link #transpile} / {@link #transpileIfNeeded} / {@link #transpileAll} 的任何内部
 * 异常：返回原始字节 + 恰好一行 [F11] WARN（含类名/首因），绝不向类加载管线抛出。
 * 所有日志调用自身亦被包裹（日志器故障不影响降级结果）。
 *
 * ============ CRC32 结果缓存 ============
 * 真实降级/拒绝的 (class 字节 CRC32 + 长度, 目标档) -> 转译结果缓存在进程级 LRU
 * （{@link #CACHE_MAX_ENTRIES} 条）：同一字节重复转译（多舱装载同一 jar、批量入口
 * 重复调用）零重扫零重写。命中时以完整字节比对 + 目标档比对二次确认（CRC32 碰撞
 * 不可能返回错误结果），直通路径（已 <= 目标）零开销不占缓存。
 *
 * ============ 幂等 ============
 * 已 <= 目标档的类原样直通（零拷贝、零日志、零计数副作用），对同一集合重复
 * 调用不产生任何重复降级或重复日志。
 *
 * 语义边界（如实）：版本头改写消除的是 UnsupportedClassVersionError 本身。
 * 类体内引用更新 JVM API 时链接期仍会以真实 NoSuchMethodError 报出，由
 * F1/F2 桩与 API 桥体系处理，本类绝不伪造成功。
 */
public final class JavaVersionTranspiler {

    /** 目标档：Java 8（52）。宿主下限。 */
    public static final int V_JAVA_8 = 52;
    /** 目标档：Java 11（55）。condy 下限。 */
    public static final int V_JAVA_11 = 55;
    /** 目标档：Java 17（61）。sealed 下限。 */
    public static final int V_JAVA_17 = 61;
    /** 目标档：Java 21（65）。 */
    public static final int V_JAVA_21 = 65;
    /** 目标档：Java 25（69）。当前最高语言档。 */
    public static final int V_JAVA_25 = 69;

    /** 降级矩阵：受支持的整数档位（Java 8/11/17/21/25）。 */
    public static final int[] TARGET_MATRIX = {
            V_JAVA_8, V_JAVA_11, V_JAVA_17, V_JAVA_21, V_JAVA_25
    };

    /** 受支持的最小目标档（Java 8 / V52 之下无宿主生态）。 */
    public static final int MIN_TARGET_MAJOR = V_JAVA_8;

    /** class 访问标志 ACC_RECORD（JVM Spec §4.1，V60+）。 */
    private static final int ACC_RECORD = 0x10000;

    /** record 隐式超类（降级时改写为 Object）。 */
    private static final String RECORD_SUPER = "java/lang/Record";
    /** 降级后超类。 */
    private static final String OBJECT_SUPER = "java/lang/Object";
    /** javac record equals/hashCode/toString 的 indy bootstrap owner（V16+）。 */
    private static final String OBJECT_METHODS_OWNER = "java/lang/runtime/ObjectMethods";
    /** 模式匹配 switch 的 indy bootstrap owner（V21+）。 */
    private static final String SWITCH_BOOTSTRAPS_OWNER = "java/lang/runtime/SwitchBootstraps";
    /** indy 字符串拼接的 bootstrap owner（V55+）。 */
    private static final String STRING_CONCAT_OWNER = "java/lang/invoke/StringConcatFactory";
    /** F11 红线：禁止 ASM 改写的 vanilla 命名空间（内部名前缀）。 */
    private static final String VANILLA_PREFIX = "net/minecraft/";

    /** record 降级桥（本类嵌套类，运行期由改写后字节码 INVOKESTATIC 直调）。 */
    private static final String BRIDGE_OWNER =
            JavaVersionTranspiler.class.getName().replace('.', '/') + "$RecordBridge";

    /** 成功降级类计数。 */
    private static final AtomicInteger TRANSPILED = new AtomicInteger();
    /** 拒绝降级类计数（安全特性/preview/损坏/非法目标）。 */
    private static final AtomicInteger REJECTED = new AtomicInteger();
    /** 兼容直通类计数（已 <= 目标，幂等零开销路径）。 */
    private static final AtomicInteger PASSTHROUGH = new AtomicInteger();
    /** 观察到的最高 incoming 版本。 */
    private static final AtomicInteger HIGHEST_INCOMING = new AtomicInteger();
    /** CRC32 缓存命中计数。 */
    private static final AtomicInteger CACHE_HITS = new AtomicInteger();
    /** 已报过的拒绝指纹（class+版本+目标+原因）：同一拒绝不重复日志/计数。 */
    private static final java.util.Set<String> REJECTED_SEEN =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** 已报过的一次性 WARN 指纹（nest/switch/vanilla 等执行期降级告知）。 */
    private static final java.util.Set<String> WARN_SEEN =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    // ---- F11 跨巢访问桥（SA-2.11）状态面 ----

    /** 桥化开关：系统属性 nexus.f11.nestBridges=false|off|0|no 关闭（默认开启）。 */
    private static final boolean NEST_BRIDGES_ENABLED = nestBridgesEnabled();

    /** javac V55 前的合成桥命名前缀（access$NNN）。 */
    private static final String ACCESS_BRIDGE_PREFIX = "access$";

    /** 已合成的 access$NNN 桥总数（describe() 汇总面）。 */
    private static final AtomicInteger NEST_BRIDGES_MADE = new AtomicInteger();
    /** 已改写为桥调用的跨巢私有访问点总数。 */
    private static final AtomicInteger NEST_SITES_REWRITTEN = new AtomicInteger();

    /**
     * 进程级巢桥表：声明者内部名 -> (成员键 -> 桥规格)。
     * 成员键：m:&lt;name&gt;&lt;desc&gt;（方法）、g:&lt;name&gt;&lt;desc&gt;（字段读）、
     * p:&lt;name&gt;&lt;desc&gt;（字段写）。声明侧降级时发布，访问侧据此改写调用点；
     * 单类路径（类加载器逐类 transpile）由此在「声明者先于访问者」时同样生效。
     * 空表也是有效信息：表明声明者已被处理且无私有成员可桥化。
     */
    private static final Map<String, Map<String, NestBridge>> NEST_BRIDGE_TABLES =
            new ConcurrentHashMap<>();

    /**
     * 本线程最近一次降级是否留有「声明者桥表不可见」的未解决跨巢访问点：这类结果不进
     * CRC 缓存（声明者随后在本进程被降级并发布桥表时，同样的字节再次降级即可完成改写；
     * 缓存它会把顺序限制永久固化到进程结束）。
     */
    private static final ThreadLocal<boolean[]> NEST_PENDING =
            ThreadLocal.withInitial(() -> new boolean[1]);

    /** access$NNN 桥规格（访问侧改写调用点所需的全部信息）。 */
    private static final class NestBridge {
        final String name;
        final String desc;

        NestBridge(String name, String desc) {
            this.name = name;
            this.desc = desc;
        }
    }

    /** 读取桥化开关（默认开启；关闭即回到 Round 1 的「成对保留 + WARN」口径）。 */
    private static boolean nestBridgesEnabled() {
        String v = System.getProperty("nexus.f11.nestBridges");
        if (v == null) {
            return true;
        }
        v = v.trim();
        return !(v.equalsIgnoreCase("false") || v.equalsIgnoreCase("off")
                || v.equals("0") || v.equalsIgnoreCase("no"));
    }

    /** 缓存条目上限（LRU；每条持有输入+输出两份字节，512 条约几 MB 上限）。 */
    private static final int CACHE_MAX_ENTRIES = 512;

    /** CRC32 -> 转译结果缓存（access-order LRU，同步 Map；键 = 长度<<32 | CRC32）。 */
    private static final Map<Long, CacheEntry> CACHE =
            Collections.synchronizedMap(new LinkedHashMap<Long, CacheEntry>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, CacheEntry> eldest) {
                    return size() > CACHE_MAX_ENTRIES;
                }
            });

    private JavaVersionTranspiler() {
    }

    // ==================================================================
    // 公共 API
    // ==================================================================

    /**
     * 管线入口（与 nexus.compat.JavaVersionTranspiler 同签名，接线零改动）：
     * 目标 = 当前运行 JVM 的最高可接受版本。无版本问题的类零开销直通。
     * 任何内部异常都返回原字节 + 一行 [F11] WARN（绝不伪造成功、绝不抛出）。
     */
    public static byte[] transpileIfNeeded(String className, byte[] bytes) {
        return transpile(className, bytes, ClassFileVersion.jvmMaxMajor());
    }

    /**
     * 单类显式目标降级（幂等）。规则：
     *  - 非 class 字节 / 长度不足 -> 原样返回（后续管线真实诊断）；
     *  - module-info -> 原样直通（V53 是 module-info 最低合法档，降级头即损坏元数据）；
     *  - incoming <= target -> 原样直通（幂等：不降级、不日志、不计数副作用）；
     *  - 工作路径先查 CRC32 缓存（命中且字节/目标一致 -> 直接返回缓存结果）；
     *  - net/minecraft 类 -> 原样直通 + 一次性 WARN（F11 只改写模组类）；
     *  - condy 目标 < V55 / preview / 损坏 / 非法目标 -> 保留原字节 + REJECTED 计数；
     *  - record/sealed/nestmates 特性按目标档经 ASM Tree API 同步降级；
     *  - 其余 -> 最小重写降级 + 恰好一行 [TRANSPILER] 日志。
     */
    public static byte[] transpile(String className, byte[] bytes, int targetMajor) {
        String cls = className == null ? "<unknown>" : className;
        byte[] original = bytes;
        try {
            if (bytes == null || bytes.length < 8) {
                return bytes;
            }
            // module-info 直通：模块描述符的版本头与 Module/Package 常量池条目是
            // 模块系统语义的一部分（JEP 261：module-info 最低合法档 V53）——降级
            // 版本头会产出任何真实模块系统都不再接受的描述符。接线路径
            // （NexusClassLoader defineClass）永不定义 module-info，此直通属无害
            // 边缘加固（同引用零拷贝、零计数副作用）。
            String simple = cls.endsWith(".class")
                    ? cls.substring(0, cls.length() - 6) : cls;
            if (simple.equals("module-info") || simple.endsWith("/module-info")) {
                return bytes;
            }
            int major = ClassFileVersion.majorOf(bytes);
            if (major == ClassFileVersion.INVALID) {
                return bytes; // 非 class 字节码：交由后续管线的真实诊断
            }
            if (major > HIGHEST_INCOMING.get()) {
                HIGHEST_INCOMING.set(major);
            }
            if (targetMajor < MIN_TARGET_MAJOR) {
                reject(cls, major, targetMajor,
                        "target below minimum supported V" + MIN_TARGET_MAJOR);
                return bytes;
            }
            if (major <= targetMajor) {
                PASSTHROUGH.incrementAndGet();
                return bytes; // 幂等直通：重复调用不重复降级
            }
            // preview class file（minor=0xFFFF）：预览版语义不保证，一律拒绝
            if (ClassFileVersion.minorOf(bytes) == 0xFFFF) {
                reject(cls, major, targetMajor,
                        "preview class file (minor=0xFFFF) cannot be safely downgraded");
                return bytes;
            }
            // CRC32 缓存：同一 (字节, 目标档) 重复转译零重扫零重写
            Long key = cacheKey(bytes);
            CacheEntry hit = CACHE.get(key);
            if (hit != null && hit.targetMajor == targetMajor && Arrays.equals(hit.input, bytes)) {
                CACHE_HITS.incrementAndGet();
                return hit.output;
            }
            byte[] result = transpileWork(cls, bytes, major, targetMajor);
            if (!NEST_PENDING.get()[0]) {
                // 常规缓存；有未解决跨巢访问点的结果不缓存（见 NEST_PENDING 说明）
                CACHE.put(key, new CacheEntry(bytes, result, targetMajor));
            }
            return result;
        } catch (Throwable t) {
            // 失败降级（绝不抛出）：原始字节 + 恰好一行 [F11] WARN
            safeWarn("[F11] transpile failed for " + cls + " (V"
                    + ClassFileVersion.describe(original) + " -> V" + targetMajor + "): "
                    + oneLine(t) + "; original bytecode kept");
            return original;
        }
    }

    /**
     * 批量降级入口（幂等）：对整个类集合按目标档降级，保持键序（LinkedHashMap）。
     * 重复调用同一（已降级）集合 -> 全部直通/缓存命中、零重写、零重复日志。
     *
     * <p>SA-2.11：目标 &lt; V55 且集合里含完整/部分巢（NestHost + NestMembers）时，先做
     * 一次巢桥预通行（{@link #synthesizeNestBridges}）——整巢在手是唯一能完整修复
     * 跨巢私有访问的时机（声明侧合成 access$NNN 桥、访问侧改写调用点，两趟提交，
     * 声明者建表失败则该声明者的访问者一律不改写，绝不产出 NoSuchMethodError）。
     * 预通行只改写真正被桥化/改写过的类（其余保持原 byte[] 引用）。
     */
    public static Map<String, byte[]> transpileAll(Map<String, byte[]> classesByName,
            int targetMajor) {
        if (classesByName == null) {
            return null;
        }
        Map<String, byte[]> prepared = classesByName;
        if (targetMajor < V_JAVA_11 && NEST_BRIDGES_ENABLED) {
            prepared = nestBridgePrePass(classesByName, targetMajor, true);
        }
        Map<String, byte[]> out = new LinkedHashMap<>(classesByName.size() * 2);
        for (Map.Entry<String, byte[]> e : prepared.entrySet()) {
            out.put(e.getKey(), transpile(e.getKey(), e.getValue(), targetMajor));
        }
        return out;
    }

    /**
     * F11 跨巢访问桥 —— 显式请求入口（SA-2.11）：对传入类集合中所有巢（NestHost /
     * NestMembers 成对可见的宿主与成员）合成 access$NNN 静态桥，并把跨巢私有访问
     * （invoke/get/put 指令）改写为桥调用。
     *
     * <p>特性与边界：
     * <ul>
     *   <li>纯巢变换：不改任何版本头（版本降级仍走 transpile/transpileAll）；桥是普通
     *       static synthetic 方法，在任何目标档均合法，故本入口对目标档不敏感。</li>
     *   <li>幂等：桥已存在（含 javac 旧式 access$ 桥）只登记不重复合成；调用点已改写
     *       则不再改动。重复调用同一集合产出逐字节相同的结果。</li>
     *   <li>红线：net/minecraft 命名空间、module-info、preview、非 class 字节一律跳过
     *       （原 byte[] 引用直通）；任何内部异常降级为「该巢不桥化 + 一行 [F11] WARN」。</li>
     *   <li>操作数栈形态逐位不变（getfield -&gt; invokestatic(宿主) 等），原 StackMapTable
     *       帧继续有效，零帧重算（延续 v9.6 帧表红线）。</li>
     *   <li>不处理：私有构造器（NEW/DUP 改写涉及未初始化帧）、接口私有方法
     *       （invokeinterface 桥语义未验证）、final 字段写桥（putfield/putstatic 仅允许
     *       出现在 &lt;init&gt;/&lt;clinit&gt;，合成即 VerifyError）。</li>
     * </ul>
     *
     * @param classesByName 类名 -&gt; class 字节（可含无关类，无关类原样保留）
     * @return 新 Map（保持键序）；无任何可桥化巢时返回原 Map 引用
     */
    public static Map<String, byte[]> synthesizeNestBridges(Map<String, byte[]> classesByName) {
        return nestBridgePrePass(classesByName, -1, false);
    }

    /** F11 就绪摘要（内核 boot 行 / 报告面）。 */
    public static String describe() {
        return "targets=V" + TARGET_MATRIX[0] + "..V" + TARGET_MATRIX[TARGET_MATRIX.length - 1]
                + "+jvmMax(V" + ClassFileVersion.jvmMaxMajor() + ")"
                + " transpiled=" + TRANSPILED.get()
                + " rejected=" + REJECTED.get()
                + " passthrough=" + PASSTHROUGH.get()
                + " cacheHits=" + CACHE_HITS.get()
                + " nestBridges=" + NEST_BRIDGES_MADE.get()
                + "/" + NEST_SITES_REWRITTEN.get()
                + " highestIncoming=" + (HIGHEST_INCOMING.get() == 0
                        ? "none" : "v" + HIGHEST_INCOMING.get());
    }

    public static int transpiledCount() {
        return TRANSPILED.get();
    }

    public static int rejectedCount() {
        return REJECTED.get();
    }

    /** 兼容直通（已 <= 目标，零改写）类计数（R2-12 V8SelfTest 汇总面）。 */
    public static int passthroughCount() {
        return PASSTHROUGH.get();
    }

    /** CRC32 缓存命中计数（v9.6 加固面）。 */
    public static int cacheHitCount() {
        return CACHE_HITS.get();
    }

    /** 已合成的 access$NNN 跨巢访问桥计数（SA-2.11 汇总面）。 */
    public static int nestBridgeCount() {
        return NEST_BRIDGES_MADE.get();
    }

    /** 已改写为桥调用的跨巢私有访问点计数（SA-2.11 汇总面）。 */
    public static int nestRewrittenCount() {
        return NEST_SITES_REWRITTEN.get();
    }

    /**
     * CLI 自测入口：java nexus.load.JavaVersionTranspiler &lt;in.class&gt;
     * &lt;targetMajor&gt; [out.class]。退出码 0=降级/直通完成，3=拒绝（原字节保留）。
     */
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: java nexus.load.JavaVersionTranspiler "
                    + "<input.class> <targetMajor> [output.class]");
            System.exit(2);
            return;
        }
        Path in = Path.of(args[0]);
        int target = Integer.parseInt(args[1]);
        String name = in.getFileName().toString().replaceFirst("\\.class$", "");
        byte[] bytes = Files.readAllBytes(in);
        int before = rejectedCount();
        byte[] out = transpile(name, bytes, target);
        boolean rejected = rejectedCount() > before;
        Path outFile = args.length >= 3 ? Path.of(args[2])
                : in.resolveSibling(name + ".V" + target + ".class");
        Files.createDirectories(outFile.toAbsolutePath().getParent());
        Files.write(outFile, out);
        System.out.println("[TRANSPILER-MAIN] " + in + " (" + ClassFileVersion.describe(bytes)
                + ") -> " + outFile + " (" + ClassFileVersion.describe(out) + ")"
                + (rejected ? " [REJECTED -> original kept]" : ""));
        System.exit(rejected ? 3 : 0);
    }

    // ==================================================================
    // 降级主流程（缓存未命中的工作路径；异常由 transpile 统一降级）
    // ==================================================================

    private static byte[] transpileWork(String cls, byte[] bytes, int major, int targetMajor) {
        NEST_PENDING.get()[0] = false; // 每次降级重新判定（线程内单次调用语义）
        // 纯字节级结构 + 特性安全扫描（不依赖 ASM）
        ClassFileScan scan;
        try {
            scan = scan(bytes);
        } catch (Throwable unparsable) {
            reject(cls, major, targetMajor,
                    "class structure unparsable (" + unparsable.getClass().getSimpleName()
                            + ": " + String.valueOf(unparsable.getMessage()).split("\n")[0]
                            + "); keeping original for real diagnosis");
            return bytes;
        }
        // net/minecraft 红线：F11 只改写模组类，vanilla 命名空间（按字节内 this_class
        // 与调用方类名双重判定）原字节直通，绝不进入 ASM 改写路径。
        if (isVanillaNamespace(cls) || isVanillaNamespace(scan.className)) {
            PASSTHROUGH.incrementAndGet();
            warnOnce("vanilla " + cls,
                    "[F11] " + cls + " is a net/minecraft class; F11 rewrites mod classes "
                            + "only -> original bytecode kept");
            return bytes;
        }
        // condy（目标 < V55）：旧 JVM 常量池解析器直接 ClassFormatError，无法去糖 -> 拒绝
        if (scan.condy && targetMajor < V_JAVA_11) {
            reject(cls, major, targetMajor,
                    "constant-dynamic (condy, CONSTANT_Dynamic) entries require V55+ (Java 11); "
                            + "older JVM constant pool parser rejects tag 17 -> ClassFormatError");
            return bytes;
        }
        boolean recordDowngrade = ((scan.access & ACC_RECORD) != 0 || scan.recordAttr)
                && targetMajor < 60;
        boolean sealedStrip = scan.sealedAttr && targetMajor < V_JAVA_17;
        // SA-2.11 跨巢访问桥：目标 < V55 且本类是 nest 参与者（NestHost 或 NestMembers）
        // -> 走 Tree 路径，声明侧合成 access$NNN + 发布桥表、访问侧改写跨巢私有访问点
        boolean nestBridge = scan.nest && targetMajor < V_JAVA_11 && NEST_BRIDGES_ENABLED;
        // 执行期降级告知（一次性，绝不静默）
        if (scan.nest && targetMajor < V_JAVA_11 && !nestBridge) {
            warnOnce("nest " + cls + ' ' + targetMajor,
                    "[F11] " + cls + " V" + major + " -> V" + targetMajor
                            + ": NestHost/NestMembers kept as a pair (target < V55); "
                            + "cross-nest private access may hit IllegalAccessError on old JVMs "
                            + "(nest bridge synthesis disabled by nexus.f11.nestBridges)");
        }
        if (nestBridge) {
            // 桥化模式：NestHost/NestMembers 仍成对保留，另合成 javac V55 前形态的
            // access$NNN 桥；结果行（合成/改写计数）由 applyNestBridges 按类输出
            warnOnce("nestbridge " + cls + ' ' + targetMajor,
                    "[F11] " + cls + " V" + major + " -> V" + targetMajor
                            + ": nest downgraded below V55; NestHost/NestMembers kept and "
                            + "access$NNN bridges synthesized for cross-nest private access");
        }
        if (scan.switchBootstraps && targetMajor < V_JAVA_21) {
            warnOnce("switch " + cls + ' ' + targetMajor,
                    "[F11] " + cls + " V" + major + " -> V" + targetMajor
                            + ": pattern-matching switch (SwitchBootstraps) call sites require "
                            + "Java 21+ at execution; NoSuchMethodError possible at those sites");
        }
        if (scan.stringConcatBootstrap && targetMajor < V_JAVA_11) {
            warnOnce("stringConcat",
                    "[F11] indy string concatenation (StringConcatFactory, Java 9+) detected in "
                            + "downgraded classes; requires Java 9+ at execution "
                            + "(NoSuchMethodError on Java 8 at those call sites)");
        }
        // 改写路径选择：需要属性同步降级 / 巢桥合成 -> ASM Tree；否则沿用最小重写（原帧直传）
        // （NestHost/NestMembers 两条路径均成对原样保留：单侧删除 = 不一致巢拓扑）
        byte[] rewritten;
        if (recordDowngrade || sealedStrip || nestBridge) {
            rewritten = treeRewrite(bytes, targetMajor, recordDowngrade, sealedStrip, nestBridge);
            if (rewritten == null) {
                if (recordDowngrade) {
                    // record 的 ACC_RECORD/超类改写没有纯字节兜底（头部改写会产出
                    // 旧 JVM 直接 ClassFormatError 的类）-> 明确拒绝，保留原字节
                    reject(cls, major, targetMajor,
                            "record downgrade requires ASM tree rewrite which failed; "
                                    + "keeping original for real diagnosis");
                    return bytes;
                }
                // sealed 属性旧 JVM 本就忽略：头部级降级仍可装载（已告知）；nest 桥
                // 未能合成时跨巢私有访问回到 Round 1 的「执行期限制 + WARN」口径
                safeWarn("[F11] " + cls + " V" + major + " -> V" + targetMajor
                        + ": attribute strip/bridge rewrite unavailable (ASM tree path failed); "
                        + "header-only downgrade applied"
                        + (nestBridge ? " (nest access bridges NOT synthesized; cross-nest "
                                + "private access remains an execution-time limitation)" : ""));
                rewritten = headerRewrite(bytes, targetMajor);
            }
        } else {
            rewritten = minimalRewrite(bytes, targetMajor);
            if (rewritten == null) {
                // ASM 退化路径（不可用/不识别）：纯头部改写 —— 字节层面与原类完全
                // 一致（含原帧表），安全扫描已排除版本不兼容特性
                rewritten = headerRewrite(bytes, targetMajor);
            }
        }
        if (!rewrittenIsValid(rewritten, targetMajor)) {
            reject(cls, major, targetMajor,
                    "post-rewrite validation failed (header/version/ASM parse); "
                            + "keeping original for real diagnosis");
            return bytes;
        }
        TRANSPILED.incrementAndGet();
        StringBuilder applied = new StringBuilder();
        if (recordDowngrade) {
            applied.append("record->plain-class");
        }
        if (sealedStrip) {
            applied.append(applied.length() > 0 ? ", " : "").append("sealed-permits-removed");
        }
        safeResult("[TRANSPILER] " + cls + " V" + major + " -> V" + targetMajor
                + (applied.length() > 0 ? " [downgraded: " + applied + "]" : ""));
        return rewritten;
    }

    // ==================================================================
    // 最小重写 / Tree 同步降级（红线：绝不 COMPUTE_FRAMES）
    // ==================================================================

    /**
     * 最小重写：ClassReader 原样解析 -> ClassVisitor 覆写 version 字段 ->
     * ClassWriter(reader, 0)（flags=0，无任何重算）-> 原帧逐帧传递。
     * 任何失败返回 null（调用方退回纯头部改写，仍传递原帧）。
     */
    private static byte[] minimalRewrite(byte[] bytes, int targetMajor) {
        try {
            ClassReader reader = new ClassReader(bytes);
            // ClassWriter(reader, 0)：常量池按 reader 副本直拷；flags=0 ->
            // 不触发 COMPUTE_MAXS/COMPUTE_FRAMES，maxStack/maxLocals/StackMapTable
            // 全部按 ClassReader 读出的原值原样写回。
            ClassWriter writer = newGuardedWriter(reader);
            ClassVisitor versionRewriter = new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public void visit(int version, int access, String name, String signature,
                        String superName, String[] interfaces) {
                    // 唯一改写点：version 字段。其余结构（含帧）逐项原样转发。
                    super.visit(targetMajor, access, name, signature, superName, interfaces);
                }
            };
            // parsingOptions=0：不跳过帧 —— visitFrame 收到的就是原 StackMapTable 帧，
            // ClassWriter(0) 原样写回（无任何公共父类推断）。
            reader.accept(versionRewriter, 0);
            return writer.toByteArray();
        } catch (Throwable asmPathUnavailable) {
            return null;
        }
    }

    /**
     * Tree 同步降级（record/sealed 属性处理 + 版本头 + SA-2.11 巢桥）：ClassNode 读写
     * （ASM Tree API），帧以 FrameNode 原样回放（等价于 flags=0 直传，绝不重算）。
     * record 降级见 {@link #downgradeRecord}；sealed = permittedSubclasses 置 null
     * （PermittedSubclasses 属性不再写出）；NestHost/NestMembers 作为 ClassNode 一等
     * 字段原样回放（成对保留 —— 单侧删除会产出不一致巢拓扑，Java 11+ 宿主上跨巢
     * 私有访问立即 IllegalAccessError）。nestBridge = true 时进入巢处理分支
     * （{@link #applyNestBridges}）：声明侧合成 access$NNN 桥、访问侧改写调用点。
     * 任何失败返回 null（调用方按特性决定拒绝或头部级兜底）。
     */
    private static byte[] treeRewrite(byte[] bytes, int targetMajor, boolean recordDowngrade,
            boolean sealedStrip, boolean nestBridge) {
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassNode node = new ClassNode(Opcodes.ASM9);
            reader.accept(node, 0); // Tree 读入：帧 -> FrameNode 原样保存
            node.version = targetMajor;
            if (sealedStrip) {
                node.permittedSubclasses = null; // permits 移除：sealed -> 普通类/接口
            }
            if (recordDowngrade) {
                downgradeRecord(node);
            }
            NestBridgeResult nest = null;
            if (nestBridge) {
                nest = applyNestBridges(node); // SA-2.11 巢处理分支（成对保留属性 + 合成桥）
            }
            ClassWriter writer = newGuardedWriter(reader);
            node.accept(writer); // Tree 回放：原帧/巢属性原样写出，无任何重算
            byte[] out = writer.toByteArray();
            if (nest != null) {
                // 序列化成功后才发布桥表：绝不登记「字面上不存在」的桥
                publishNestResult(node.name, nest);
            }
            return out;
        } catch (Throwable treePathUnavailable) {
            return null;
        }
    }

    // ==================================================================
    // SA-2.11 跨巢访问桥：access$NNN 合成 + 调用点改写（javac V55 前桥形态）
    // ==================================================================

    /**
     * 单类路径的巢处理分支（treeRewrite 内，目标 &lt; V55）：本类既是声明侧（为自身私有
     * 方法/字段合成 access$NNN 桥并产出桥表），也是访问侧（按已发布桥表把对巢同伴私有
     * 成员的 invoke/get/put 指令改写为桥调用）。声明侧先于访问侧执行；桥表不可见的
     * 访问点一律不改写（宁可保留 IllegalAccessError，绝不制造 NoSuchMethodError）。
     *
     * <p>注意：本方法只改 Tree 并返回结果，桥表由调用方在<strong>序列化成功后</strong>才
     * 发布（{@link #publishNestResult}）—— 绝不发布「字面上不存在」的桥。
     */
    private static NestBridgeResult applyNestBridges(ClassNode node) {
        Map<String, NestBridge> table = new LinkedHashMap<>();
        int made = synthesizeDeclarerBridges(node, table);
        int[] r = rewriteNestAccesses(node, NEST_BRIDGE_TABLES);
        return new NestBridgeResult(table, made, r[0], r[2]);
    }

    /**
     * 序列化成功后的发布面：登记进程级桥表（此后单独降级的巢成员即可把调用点改写到
     * 本类桥上）、累计计数、输出一行如实结果（含未解决访问点数）。
     */
    private static void publishNestResult(String className, NestBridgeResult result) {
        NEST_BRIDGE_TABLES.put(className, result.table);
        if (result.made == 0 && result.rewritten == 0 && result.unresolved == 0) {
            return; // 无桥、无改写、无未解决点：静默（无可报告事实）
        }
        NEST_BRIDGES_MADE.addAndGet(result.made);
        NEST_SITES_REWRITTEN.addAndGet(result.rewritten);
        StringBuilder msg = new StringBuilder("[F11] ").append(className)
                .append(": access$ bridges synthesized=").append(result.made)
                .append(", cross-nest private sites rewritten=").append(result.rewritten);
        if (result.unresolved > 0) {
            // 有跨巢访问点但声明者桥表不可见（声明者尚未被本进程降级）：如实告知，
            // 绝不盲改（盲改 = 把本来可能合法的调用变成 NoSuchMethodError）
            msg.append(", UNRESOLVED cross-nest sites=").append(result.unresolved)
                    .append(" (declarer bridge table not visible yet in this process;")
                    .append(" private ones may hit IllegalAccessError on old JVMs;")
                    .append(" result not cached so a later retry can resolve)");
            NEST_PENDING.get()[0] = true;
        } else {
            msg.append(" (declarer tables visible; nest attributes kept as a pair)");
        }
        warnOnce("nestbridge-result " + className, msg.toString());
    }

    /** 单次巢处理结果（桥表 + 计数），仅在该类序列化成功后发布。 */
    private static final class NestBridgeResult {
        final Map<String, NestBridge> table;
        final int made;
        final int rewritten;
        final int unresolved;

        NestBridgeResult(Map<String, NestBridge> table, int made, int rewritten, int unresolved) {
            this.table = table;
            this.made = made;
            this.rewritten = rewritten;
            this.unresolved = unresolved;
        }
    }

    /**
     * 声明侧：为 nest 参与者自身的私有方法/字段合成 access$NNN 静态桥（javac V55 前
     * 形态：包私有 + ACC_STATIC|ACC_SYNTHETIC），并把「成员键 -&gt; 桥」登记进 table。
     * 桥体为直线码（无跳转 -&gt; 无 StackMapTable -&gt; 零帧重算），maxStack/maxLocals
     * 按描述符精确计算（flags=0 不重算，必须显式给足）。
     * 幂等：该成员已有合成桥（含 javac 旧式 access$ 桥）则只登记不重复合成。
     *
     * @return 本次新合成的桥数
     */
    private static int synthesizeDeclarerBridges(ClassNode node, Map<String, NestBridge> table) {
        // 接口私有方法需 invokeinterface 桥（语义未验证）且接口字段恒 public：如实跳过
        if ((node.access & Opcodes.ACC_INTERFACE) != 0) {
            return 0;
        }
        int made = 0;
        int[] counter = {0};
        List<MethodNode> bridges = new ArrayList<>();
        for (MethodNode m : node.methods) {
            if ((m.access & Opcodes.ACC_PRIVATE) == 0) {
                continue;
            }
            // <init>/<clinit> 不桥化：私有构造器的跨巢访问是 NEW+DUP+invokespecial 三指令
            // 序列，改写会引入未初始化帧语义（本轮边界，如实告知）
            if (m.name.startsWith("<")) {
                continue;
            }
            MethodNode existing = findExistingBridge(node, false, 0, m.name, m.desc);
            if (existing != null) {
                table.put("m:" + m.name + m.desc, new NestBridge(existing.name, existing.desc));
                continue;
            }
            String name = nextBridgeName(node, counter);
            MethodNode bridge = bridgeForMethod(node, m, name);
            bridges.add(bridge);
            table.put("m:" + m.name + m.desc, new NestBridge(name, bridge.desc));
            made++;
        }
        for (FieldNode f : node.fields) {
            if ((f.access & Opcodes.ACC_PRIVATE) == 0) {
                continue;
            }
            boolean statik = (f.access & Opcodes.ACC_STATIC) != 0;
            // 读桥（final 字段读是合法的）
            MethodNode existingGet = findExistingBridge(node, true,
                    statik ? Opcodes.GETSTATIC : Opcodes.GETFIELD, f.name, f.desc);
            if (existingGet != null) {
                table.put("g:" + f.name + f.desc, new NestBridge(existingGet.name, existingGet.desc));
            } else {
                String name = nextBridgeName(node, counter);
                MethodNode bridge = bridgeForFieldGet(node, f, name);
                bridges.add(bridge);
                table.put("g:" + f.name + f.desc, new NestBridge(name, bridge.desc));
                made++;
            }
            // 写桥：final 字段跳过 —— putfield/putstatic 对 final 字段仅允许出现在
            // 声明类的 <init>/<clinit>，合成写桥 = 验证期直接 VerifyError
            if ((f.access & Opcodes.ACC_FINAL) != 0) {
                continue;
            }
            MethodNode existingPut = findExistingBridge(node, true,
                    statik ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD, f.name, f.desc);
            if (existingPut != null) {
                table.put("p:" + f.name + f.desc, new NestBridge(existingPut.name, existingPut.desc));
            } else {
                String name = nextBridgeName(node, counter);
                MethodNode bridge = bridgeForFieldPut(node, f, name);
                bridges.add(bridge);
                table.put("p:" + f.name + f.desc, new NestBridge(name, bridge.desc));
                made++;
            }
        }
        node.methods.addAll(bridges); // 迭代器外批量追加（避免 CME）
        return made;
    }

    /**
     * 访问侧：把本类方法中对巢同伴私有成员的访问改写为 access$NNN 桥调用。
     * 只改写「声明者桥表可见且该成员确为私有」的访问点（非私有成员直访在旧 JVM 上
     * 本就合法，桥表里也没有它的条目）。
     *
     * @return {改写数, 巢同伴成员访问点总数, 声明者桥表不可见的访问点数}
     */
    private static int[] rewriteNestAccesses(ClassNode node,
            Map<String, Map<String, NestBridge>> localTables) {
        int rewritten = 0;
        int candidates = 0;
        int tableMissing = 0;
        Set<String> peers = nestPeers(node);
        for (MethodNode m : node.methods) {
            List<AbstractInsnNode[]> pending = new ArrayList<>();
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) insn;
                    if (mi.owner.equals(node.name) || !peers.contains(mi.owner)) {
                        continue;
                    }
                    candidates++;
                    Map<String, NestBridge> table = tableFor(mi.owner, localTables);
                    NestBridge b = table == null ? null : table.get("m:" + mi.name + mi.desc);
                    if (b == null) {
                        if (table == null) {
                            tableMissing++;
                        }
                        continue;
                    }
                    // 栈形态不变：[this, args...] -> invokestatic access$NNN(this, args...)
                    pending.add(new AbstractInsnNode[] {mi,
                            new MethodInsnNode(Opcodes.INVOKESTATIC, mi.owner, b.name, b.desc,
                                    false)});
                } else if (insn instanceof FieldInsnNode) {
                    FieldInsnNode fi = (FieldInsnNode) insn;
                    if (fi.owner.equals(node.name) || !peers.contains(fi.owner)) {
                        continue;
                    }
                    candidates++;
                    boolean isGet = fi.getOpcode() == Opcodes.GETFIELD
                            || fi.getOpcode() == Opcodes.GETSTATIC;
                    Map<String, NestBridge> table = tableFor(fi.owner, localTables);
                    NestBridge b = table == null ? null
                            : table.get((isGet ? "g:" : "p:") + fi.name + fi.desc);
                    if (b == null) {
                        if (table == null) {
                            tableMissing++;
                        }
                        continue;
                    }
                    // 栈形态不变：[obj] -> invokestatic access$NNN(obj) /
                    //                 [obj, value] -> invokestatic access$NNN(obj, value)
                    pending.add(new AbstractInsnNode[] {fi,
                            new MethodInsnNode(Opcodes.INVOKESTATIC, fi.owner, b.name, b.desc,
                                    false)});
                }
            }
            for (AbstractInsnNode[] p : pending) {
                m.instructions.set(p[0], p[1]); // 迭代器外替换（避免 CME）
                rewritten++;
            }
        }
        return new int[] {rewritten, candidates, tableMissing};
    }

    /** 本类的巢同伴集合（NestHost 指向的宿主 + NestMembers 列出的成员）。 */
    private static Set<String> nestPeers(ClassNode node) {
        Set<String> peers = new HashSet<>();
        if (node.nestHostClass != null) {
            peers.add(node.nestHostClass);
        }
        if (node.nestMembers != null) {
            peers.addAll(node.nestMembers);
        }
        peers.remove(node.name);
        return peers;
    }

    /** 桥表查找：批量本地表优先，其次进程级注册表（单类路径跨调用可见）。 */
    private static Map<String, NestBridge> tableFor(String owner,
            Map<String, Map<String, NestBridge>> localTables) {
        Map<String, NestBridge> local = localTables.get(owner);
        return local != null ? local : NEST_BRIDGE_TABLES.get(owner);
    }

    /**
     * 已有桥检测（幂等 + 兼容 javac 旧式 access$ 桥）：synthetic static access$NNN 方法体
     * 内恰好引用该成员（字段桥还需匹配 get/put 操作码）即视为该成员的桥。
     */
    private static MethodNode findExistingBridge(ClassNode node, boolean field, int fieldOpcode,
            String memberName, String memberDesc) {
        for (MethodNode m : node.methods) {
            if ((m.access & Opcodes.ACC_SYNTHETIC) == 0 || (m.access & Opcodes.ACC_STATIC) == 0) {
                continue;
            }
            if (!m.name.startsWith(ACCESS_BRIDGE_PREFIX)) {
                continue;
            }
            for (AbstractInsnNode insn : m.instructions) {
                if (!field && insn instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) insn;
                    if (mi.owner.equals(node.name) && mi.name.equals(memberName)
                            && mi.desc.equals(memberDesc)) {
                        return m;
                    }
                } else if (field && insn instanceof FieldInsnNode) {
                    FieldInsnNode fi = (FieldInsnNode) insn;
                    if (fi.getOpcode() == fieldOpcode && fi.owner.equals(node.name)
                            && fi.name.equals(memberName) && fi.desc.equals(memberDesc)) {
                        return m;
                    }
                }
            }
        }
        return null;
    }

    /** 下一个未被占用的 access$NNN 桥名（跳过类内已有同名方法）。 */
    private static String nextBridgeName(ClassNode node, int[] counter) {
        while (true) {
            String candidate = ACCESS_BRIDGE_PREFIX + pad3(counter[0]++);
            boolean taken = false;
            for (MethodNode m : node.methods) {
                if (m.name.equals(candidate)) {
                    taken = true;
                    break;
                }
            }
            if (!taken) {
                return candidate;
            }
        }
    }

    private static String pad3(int value) {
        String s = Integer.toString(value);
        while (s.length() < 3) {
            s = "0" + s;
        }
        return s;
    }

    /**
     * 方法桥：静态直调（私有静态方法）或「接收者前置 + invokespecial」（私有实例方法）。
     * 描述符 = 原描述符前置 L&lt;owner&gt;;（实例方法），调用点栈形态与原指令逐位一致。
     */
    private static MethodNode bridgeForMethod(ClassNode node, MethodNode m, String bridgeName) {
        String args = argsPart(m.desc);
        String ret = retType(m.desc);
        boolean statik = (m.access & Opcodes.ACC_STATIC) != 0;
        String desc = statik ? "(" + args + ")" + ret : "(L" + node.name + ";" + args + ")" + ret;
        MethodNode b = new MethodNode(Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                bridgeName, desc, null, null);
        InsnList il = b.instructions;
        int local = 0;
        if (!statik) {
            il.add(new VarInsnNode(Opcodes.ALOAD, 0)); // 接收者
            local = 1;
        }
        for (String a : argTypes(m.desc)) {
            il.add(new VarInsnNode(loadOp(a), local));
            local += slots(a);
        }
        il.add(new MethodInsnNode(statik ? Opcodes.INVOKESTATIC : Opcodes.INVOKESPECIAL,
                node.name, m.name, m.desc, false));
        il.add(new InsnNode(returnOp(ret)));
        b.maxStack = Math.max(local, retSlots(ret)); // local = 调用点栈深（接收者 + 实参）
        b.maxLocals = local;
        return b;
    }

    /** 字段读桥：[obj] -> invokestatic access$NNN(obj)，返回字段值。 */
    private static MethodNode bridgeForFieldGet(ClassNode node, FieldNode f, String bridgeName) {
        boolean statik = (f.access & Opcodes.ACC_STATIC) != 0;
        String desc = statik ? "()" + f.desc : "(L" + node.name + ";)" + f.desc;
        MethodNode b = new MethodNode(Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                bridgeName, desc, null, null);
        InsnList il = b.instructions;
        int local = 0;
        if (!statik) {
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            local = 1;
        }
        il.add(new FieldInsnNode(statik ? Opcodes.GETSTATIC : Opcodes.GETFIELD,
                node.name, f.name, f.desc));
        il.add(new InsnNode(returnOp(f.desc)));
        b.maxStack = Math.max(local, slots(f.desc));
        b.maxLocals = local;
        return b;
    }

    /** 字段写桥：[obj, value] -> invokestatic access$NNN(obj, value)。 */
    private static MethodNode bridgeForFieldPut(ClassNode node, FieldNode f, String bridgeName) {
        boolean statik = (f.access & Opcodes.ACC_STATIC) != 0;
        String desc = statik ? "(" + f.desc + ")V" : "(L" + node.name + ";" + f.desc + ")V";
        MethodNode b = new MethodNode(Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                bridgeName, desc, null, null);
        InsnList il = b.instructions;
        int local = 0;
        if (!statik) {
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            local = 1;
        }
        il.add(new VarInsnNode(loadOp(f.desc), local)); // long/double 占 2 槽
        il.add(new FieldInsnNode(statik ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD,
                node.name, f.name, f.desc));
        il.add(new InsnNode(Opcodes.RETURN));
        b.maxStack = local + slots(f.desc);
        b.maxLocals = local + slots(f.desc);
        return b;
    }

    // ---- 描述符工具（桥描述符拼装 + maxStack/maxLocals 精确计算） ----

    /** 方法描述符参数段（不含括号）。 */
    private static String argsPart(String methodDesc) {
        return methodDesc.substring(1, methodDesc.indexOf(')'));
    }

    /** 方法描述符返回类型。 */
    private static String retType(String methodDesc) {
        return methodDesc.substring(methodDesc.indexOf(')') + 1);
    }

    /** 方法描述符参数类型列表（"I"、"Ljava/lang/String;"、"[[J" 等）。 */
    private static List<String> argTypes(String methodDesc) {
        List<String> out = new ArrayList<>();
        int i = 1;
        while (methodDesc.charAt(i) != ')') {
            int start = i;
            char c = methodDesc.charAt(i);
            if (c == 'L') {
                while (methodDesc.charAt(i) != ';') {
                    i++;
                }
                i++;
            } else if (c == '[') {
                while (methodDesc.charAt(i) == '[') {
                    i++;
                }
                if (methodDesc.charAt(i) == 'L') {
                    while (methodDesc.charAt(i) != ';') {
                        i++;
                    }
                }
                i++;
            } else {
                i++;
            }
            out.add(methodDesc.substring(start, i));
        }
        return out;
    }

    /** 类型占用的操作数槽（long/double 占 2）。 */
    private static int slots(String typeDesc) {
        char c = typeDesc.charAt(0);
        return (c == 'J' || c == 'D') ? 2 : 1;
    }

    /** 返回值占用的操作数槽（void = 0）。 */
    private static int retSlots(String typeDesc) {
        return "V".equals(typeDesc) ? 0 : slots(typeDesc);
    }

    /** 类型对应的局部变量加载指令。 */
    private static int loadOp(String typeDesc) {
        switch (typeDesc.charAt(0)) {
            case 'I': case 'Z': case 'B': case 'C': case 'S':
                return Opcodes.ILOAD;
            case 'J':
                return Opcodes.LLOAD;
            case 'F':
                return Opcodes.FLOAD;
            case 'D':
                return Opcodes.DLOAD;
            default:
                return Opcodes.ALOAD;
        }
    }

    /** 类型对应的返回指令。 */
    private static int returnOp(String typeDesc) {
        switch (typeDesc.charAt(0)) {
            case 'V':
                return Opcodes.RETURN;
            case 'I': case 'Z': case 'B': case 'C': case 'S':
                return Opcodes.IRETURN;
            case 'J':
                return Opcodes.LRETURN;
            case 'F':
                return Opcodes.FRETURN;
            case 'D':
                return Opcodes.DRETURN;
            default:
                return Opcodes.ARETURN;
        }
    }

    /**
     * 巢桥预通行（批量路径核心）：解析 -&gt; 按巢分组 -&gt; 声明侧合成 + 建表 -&gt;
     * 访问侧改写 -&gt; 仅重写被修改的类。两趟提交保证「声明者建表失败则其访问者
     * 一律不改写」。versionGate = true 时只处理「至少有一个参与者需要降级」的巢
     * （幂等：已全部 &lt;= 目标档的集合不产生任何改动）。
     */
    private static Map<String, byte[]> nestBridgePrePass(Map<String, byte[]> classesByName,
            int targetMajor, boolean versionGate) {
        if (classesByName == null || classesByName.isEmpty()) {
            return classesByName;
        }
        try {
            // 1) 解析（跳过 vanilla / module-info / preview / 非 class 字节）
            Map<String, ClassNode> nodes = new LinkedHashMap<>();
            Map<String, byte[]> bytesByInternal = new LinkedHashMap<>();
            Map<String, String> keyByInternal = new LinkedHashMap<>();
            for (Map.Entry<String, byte[]> e : classesByName.entrySet()) {
                byte[] b = e.getValue();
                if (b == null || b.length < 8 || isVanillaNamespace(e.getKey())) {
                    continue;
                }
                int major = ClassFileVersion.majorOf(b);
                if (major == ClassFileVersion.INVALID
                        || ClassFileVersion.minorOf(b) == 0xFFFF) {
                    continue;
                }
                try {
                    ClassNode n = new ClassNode(Opcodes.ASM9);
                    new ClassReader(b).accept(n, 0);
                    if (n.name == null || n.module != null || isVanillaNamespace(n.name)) {
                        continue;
                    }
                    nodes.put(n.name, n);
                    bytesByInternal.put(n.name, b);
                    keyByInternal.put(n.name, e.getKey());
                } catch (Throwable unparsable) {
                    // 单类解析失败：不参与桥合成（后续 transpile 仍有真实诊断路径）
                }
            }
            // 2) 按巢分组：宿主名 -> 集合内可见的成员（NestMembers 与 NestHost 双向并集）
            Map<String, Set<String>> groups = new LinkedHashMap<>();
            for (ClassNode n : nodes.values()) {
                if (n.nestMembers != null) {
                    for (String member : n.nestMembers) {
                        if (nodes.containsKey(member)) {
                            groups.computeIfAbsent(n.name, k -> new LinkedHashSet<>()).add(member);
                        }
                    }
                }
                if (n.nestHostClass != null && nodes.containsKey(n.nestHostClass)) {
                    groups.computeIfAbsent(n.nestHostClass, k -> new LinkedHashSet<>()).add(n.name);
                }
            }
            // 3) 逐巢：声明侧合成（建表） -> 访问侧改写
            Map<String, Map<String, NestBridge>> localTables = new HashMap<>();
            Map<String, ClassNode> modified = new LinkedHashMap<>();
            int bridges = 0;
            int sites = 0;
            for (Map.Entry<String, Set<String>> g : groups.entrySet()) {
                Set<String> participants = new LinkedHashSet<>(g.getValue());
                if (nodes.containsKey(g.getKey())) {
                    participants.add(g.getKey());
                }
                if (participants.isEmpty()) {
                    continue;
                }
                if (versionGate && !anyNeedsDowngrade(participants, nodes, targetMajor)) {
                    continue; // 幂等：整巢已 <= 目标档 -> 不改动任何字节
                }
                // 3a) 声明侧：合成 access$NNN + 建表（失败则不建表 -> 访问者不改写）
                for (String p : participants) {
                    ClassNode n = nodes.get(p);
                    Map<String, NestBridge> table = new LinkedHashMap<>();
                    int made;
                    try {
                        made = synthesizeDeclarerBridges(n, table);
                    } catch (Throwable declFailure) {
                        safeWarn("[F11] nest bridge synthesis failed for " + p + " ("
                                + oneLine(declFailure) + "); its accessors keep direct access");
                        continue;
                    }
                    if (made > 0) {
                        modified.put(p, n);
                    }
                    localTables.put(p, table); // 仅本地登记：序列化成功后才发布到进程级注册表
                    bridges += made;
                }
                // 3b) 访问侧：只改写「声明者已成功建表」的访问点
                for (String p : participants) {
                    ClassNode n = nodes.get(p);
                    int[] r = rewriteNestAccesses(n, localTables);
                    if (r[0] > 0) {
                        modified.put(p, n);
                    }
                    sites += r[0];
                }
            }
            if (modified.isEmpty()) {
                return classesByName; // 无改动：原 Map 引用直通
            }
            // 4) 仅重序列化被修改的类（其余保持原 byte[] 引用，零风险）
            Map<String, byte[]> out = new LinkedHashMap<>(classesByName);
            for (Map.Entry<String, ClassNode> e : modified.entrySet()) {
                ClassWriter writer = newGuardedWriter(new ClassReader(bytesByInternal.get(e.getKey())));
                e.getValue().accept(writer);
                out.put(keyByInternal.get(e.getKey()), writer.toByteArray());
            }
            // 5) 全部序列化成功后才发布桥表 + 计数（绝不登记「字面上不存在」的桥）
            NEST_BRIDGE_TABLES.putAll(localTables);
            NEST_BRIDGES_MADE.addAndGet(bridges);
            NEST_SITES_REWRITTEN.addAndGet(sites);
            safeResult("[TRANSPILER] nest access bridges: synthesized=" + bridges
                    + ", cross-nest private sites rewritten=" + sites
                    + " (nest attributes kept as a pair; access$NNN form)");
            return out;
        } catch (Throwable t) {
            // 失败降级：整集合原样返回 + 一行 [F11] WARN（既有语义，绝不抛出）
            safeWarn("[F11] nest bridge pre-pass failed (" + oneLine(t)
                    + "); nest classes keep original bytecode");
            return classesByName;
        }
    }

    /** 巢内是否至少有一个参与者需要降级（major &gt; 目标档）。
     *  注意 ASM 的 version 编码是 minor&lt;&lt;16 | major（与 Opcodes.V17 = 0&lt;&lt;16|61 一致），
     *  故 major = version &amp; 0xFFFF。 */
    private static boolean anyNeedsDowngrade(Set<String> participants, Map<String, ClassNode> nodes,
            int targetMajor) {
        for (String p : participants) {
            ClassNode n = nodes.get(p);
            if (n != null && (n.version & 0xFFFF) > targetMajor) {
                return true;
            }
        }
        return false;
    }

    /**
     * record -> 普通类（目标 < V60）：
     *  1. 清 ACC_RECORD（旧 JVM 对 V60 前类文件的该标志位直接 ClassFormatError）；
     *  2. 删除 Record 属性（recordComponents 置 null 即不再写出）；
     *  3. 超类 java/lang/Record -> java/lang/Object（旧 JVM 无 java/lang/Record），
     *     构造器 invokespecial 与类级 Signature 的 Ljava/lang/Record; 前缀同步改写；
     *  4. equals/hashCode/toString（javac 以 ObjectMethods bootstrap 的 indy 实现，
     *     V16 前宿主首次调用即 NoSuchMethodError）改写为对 {@link RecordBridge} 的
     *     INVOKESTATIC 直调（直线码：无跳转 -> 无 StackMapTable -> 零帧重算）；
     *  5. 组件访问器为普通方法，原样保留。
     */
    private static void downgradeRecord(ClassNode node) {
        node.access &= ~ACC_RECORD;
        // 组件名（保持声明序，';' 分隔；组件名是合法标识符，不可能含 ';'）
        StringBuilder names = new StringBuilder();
        if (node.recordComponents != null) {
            for (RecordComponentNode rc : node.recordComponents) {
                if (names.length() > 0) {
                    names.append(';');
                }
                names.append(rc.name == null ? "" : rc.name);
            }
        }
        node.recordComponents = null; // Record 属性删除
        if (RECORD_SUPER.equals(node.superName)) {
            node.superName = OBJECT_SUPER;
            // 类级 Signature 的超类段同步（Ljava/lang/Record; -> Ljava/lang/Object;），
            // 否则旧 JVM 反射解析泛型签名时引用缺失的 java/lang/Record
            if (node.signature != null && node.signature.startsWith("Ljava/lang/Record;")) {
                node.signature = "Ljava/lang/Object;"
                        + node.signature.substring("Ljava/lang/Record;".length());
            }
        }
        // 构造器等处的 java/lang/Record 成员引用（<init> 等）统一改指 Object
        for (MethodNode m : node.methods) {
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) insn;
                    if (RECORD_SUPER.equals(mi.owner)) {
                        mi.owner = OBJECT_SUPER;
                    }
                }
            }
        }
        // ObjectMethods indy 三件套 -> RecordBridge 直调（直线码）
        String namesStr = names.toString();
        for (int i = 0; i < node.methods.size(); i++) {
            MethodNode m = node.methods.get(i);
            if (!usesObjectMethodsBootstrap(m)) {
                continue; // 用户显式实现（普通字节码）不动
            }
            MethodNode replacement = null;
            if ("equals".equals(m.name) && "(Ljava/lang/Object;)Z".equals(m.desc)) {
                replacement = new MethodNode(m.access, "equals", "(Ljava/lang/Object;)Z", null, null);
                replacement.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                replacement.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                replacement.instructions.add(new LdcInsnNode(namesStr));
                replacement.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE_OWNER,
                        "equals", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)Z", false));
                replacement.instructions.add(new InsnNode(Opcodes.IRETURN));
                replacement.maxStack = 3;
                replacement.maxLocals = 2;
            } else if ("hashCode".equals(m.name) && "()I".equals(m.desc)) {
                replacement = new MethodNode(m.access, "hashCode", "()I", null, null);
                replacement.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                replacement.instructions.add(new LdcInsnNode(namesStr));
                replacement.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE_OWNER,
                        "hashCode", "(Ljava/lang/Object;Ljava/lang/String;)I", false));
                replacement.instructions.add(new InsnNode(Opcodes.IRETURN));
                replacement.maxStack = 2;
                replacement.maxLocals = 1;
            } else if ("toString".equals(m.name) && "()Ljava/lang/String;".equals(m.desc)) {
                replacement = new MethodNode(m.access, "toString", "()Ljava/lang/String;", null, null);
                replacement.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                replacement.instructions.add(new LdcInsnNode(namesStr));
                replacement.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE_OWNER,
                        "toString", "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;", false));
                replacement.instructions.add(new InsnNode(Opcodes.ARETURN));
                replacement.maxStack = 2;
                replacement.maxLocals = 1;
            }
            if (replacement != null) {
                node.methods.set(i, replacement);
            }
        }
    }

    /** 方法是否含 ObjectMethods bootstrap 的 invokedynamic（javac record 三件套指纹）。 */
    private static boolean usesObjectMethodsBootstrap(MethodNode m) {
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof InvokeDynamicInsnNode
                    && OBJECT_METHODS_OWNER.equals(
                            ((InvokeDynamicInsnNode) insn).bsm.getOwner())) {
                return true;
            }
        }
        return false;
    }

    /** 带 getCommonSuperClass 红线防御的 ClassWriter(reader, 0)。 */
    private static ClassWriter newGuardedWriter(ClassReader reader) {
        return new ClassWriter(reader, 0) {
            @Override
            protected String getCommonSuperClass(String type1, String type2) {
                // 红线防御：flags=0 路径永不调用本方法。一旦被调用说明某处
                // 误开了帧重算 —— 立即失败，绝不产出 Object 退化帧。
                throw new IllegalStateException(
                        "JavaVersionTranspiler: COMPUTE_FRAMES must never be engaged "
                                + "(getCommonSuperClass invoked for " + type1 + " vs "
                                + type2 + " on mixed classpath)");
            }
        };
    }

    /** 纯头部改写（ASM 退化路径兜底）：仅替换 4 字节版本头，字节与原类逐位一致（含原帧）。 */
    private static byte[] headerRewrite(byte[] bytes, int targetMajor) {
        byte[] out = bytes.clone();
        out[4] = 0;
        out[5] = 0; // minor = 0
        out[6] = (byte) ((targetMajor >>> 8) & 0xFF);
        out[7] = (byte) (targetMajor & 0xFF);
        return out;
    }

    /** 降级结果自证：版本头命中目标 + 结构健全 + ASM 可解析。任何一条不过 -> false。 */
    private static boolean rewrittenIsValid(byte[] out, int targetMajor) {
        if (out == null || out.length < 10) {
            return false;
        }
        if (ClassFileVersion.majorOf(out) != targetMajor) {
            return false;
        }
        if (ClassFileVersion.minorOf(out) != 0) {
            return false;
        }
        if (!ClassFileVersion.structurallyPlausible(out)) {
            return false;
        }
        return parsesWithAsm(out);
    }

    /**
     * ASM 只读解析（不定义类、不改字节）。ASM 不可见的退化环境
     * （NoClassDefFoundError）：降级为头部级守卫（structurallyPlausible +
     * 纯字节安全扫描已先行），绝不拒绝服务。
     */
    private static boolean parsesWithAsm(byte[] bytes) {
        try {
            ClassReader reader = new ClassReader(bytes);
            reader.getClassName(); // 强制头部解析
            return true;
        } catch (NoClassDefFoundError asmUnavailable) {
            safeWarn("[TRANSPILER] ASM unavailable (degenerate classpath): "
                    + "header-only validation mode");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ==================================================================
    // 安全扫描（纯字节级，零 ASM 依赖）
    // ==================================================================

    /**
     * class 文件结构扫描（JVM Spec §4）：完整走常量池（检出 condy/未知 tag）、
     * 访问标志（ACC_RECORD）、this_class（vanilla 红线判定）、字段/方法表（跳过）、
     * 类属性表（Record / PermittedSubclasses / NestHost / NestMembers / BootstrapMethods
     * ——后者解析出 SwitchBootstraps/ObjectMethods/StringConcatFactory 引导依赖）。
     * 任何结构损坏抛 IOException -> 由调用方按「损坏类」拒绝降级并保留原字节。
     */
    private static ClassFileScan scan(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        ClassFileScan s = new ClassFileScan();
        int magic = in.readInt();
        if (magic != ClassFileVersion.MAGIC) {
            throw new IOException("bad magic 0x" + Integer.toHexString(magic));
        }
        s.minor = in.readUnsignedShort();
        s.major = in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount]; // 索引 1..cpCount-1（Long/Double 占双槽）
        int[] classIdx = new int[cpCount];   // CONSTANT_Class -> name utf8 索引
        int[] memberClassIdx = new int[cpCount]; // Field/Methodref -> class 索引
        int[] mhRefIdx = new int[cpCount];   // MethodHandle -> member ref 索引
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            if (tag == 17) {
                s.condy = true; // CONSTANT_Dynamic（condy）
            }
            switch (tag) {
                case 1: { // Utf8
                    int len = in.readUnsignedShort();
                    byte[] raw = new byte[len];
                    in.readFully(raw);
                    utf8[i] = new String(raw, StandardCharsets.UTF_8);
                    break;
                }
                case 3: case 4: // Integer / Float
                    in.skipBytes(4);
                    break;
                case 5: case 6: // Long / Double（占双槽）
                    in.skipBytes(8);
                    i++;
                    break;
                case 7: // Class
                    classIdx[i] = in.readUnsignedShort();
                    break;
                case 8: // String
                case 16: case 19: case 20: // MethodType / Module / Package
                    in.skipBytes(2);
                    break;
                case 9: case 10: case 11: // Fieldref / Methodref / InterfaceMethodref
                    memberClassIdx[i] = in.readUnsignedShort();
                    in.skipBytes(2);
                    break;
                case 12: case 18: // NameAndType / InvokeDynamic
                    in.skipBytes(4);
                    break;
                case 15: // MethodHandle（kind u1 + reference u2）
                    in.skipBytes(1);
                    mhRefIdx[i] = in.readUnsignedShort();
                    break;
                case 17: // Dynamic（condy）
                    in.skipBytes(4);
                    break;
                default:
                    throw new IOException("unknown constant pool tag " + tag + " at index " + i);
            }
        }
        s.access = in.readUnsignedShort();
        int thisClassIdx = in.readUnsignedShort();
        in.skipBytes(2); // super_class
        s.className = resolveClassName(thisClassIdx, classIdx, utf8);
        int interfaces = in.readUnsignedShort();
        in.skipBytes(2 * interfaces);
        skipMembers(in); // fields
        skipMembers(in); // methods
        int classAttrs = in.readUnsignedShort();
        for (int i = 0; i < classAttrs; i++) {
            int nameIndex = in.readUnsignedShort();
            String attrName = attrUtf8(nameIndex, utf8);
            int len = in.readInt();
            switch (attrName) {
                case "Record":
                    s.recordAttr = true;
                    break;
                case "PermittedSubclasses":
                    s.sealedAttr = true;
                    break;
                case "NestHost":
                case "NestMembers":
                    s.nest = true;
                    break;
                case "BootstrapMethods": {
                    // 只解析引导方法 owner（检出 SwitchBootstraps/ObjectMethods/
                    // StringConcatFactory 依赖），参数区跳过
                    int consumed = 2;
                    int count = in.readUnsignedShort();
                    for (int b = 0; b < count; b++) {
                        int ref = in.readUnsignedShort();
                        int argc = in.readUnsignedShort();
                        consumed += 4 + 2 * argc;
                        in.skipBytes(2 * argc);
                        String owner = bootstrapOwner(ref, mhRefIdx, memberClassIdx,
                                classIdx, utf8);
                        if (owner != null) {
                            switch (owner) {
                                case OBJECT_METHODS_OWNER:
                                    s.objectMethodsBootstrap = true;
                                    break;
                                case SWITCH_BOOTSTRAPS_OWNER:
                                    s.switchBootstraps = true;
                                    break;
                                case STRING_CONCAT_OWNER:
                                    s.stringConcatBootstrap = true;
                                    break;
                                default:
                                    break;
                            }
                        }
                    }
                    if (len > consumed) {
                        in.skipBytes(len - consumed);
                    }
                    break;
                }
                default:
                    break;
            }
            if (!"BootstrapMethods".equals(attrName)) {
                in.skipBytes(len);
            }
        }
        return s;
    }

    /** 字段/方法表结构（布局相同）：access/name/descriptor + 属性表。 */
    private static void skipMembers(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.skipBytes(6); // access_flags / name_index / descriptor_index
            int attrs = in.readUnsignedShort();
            for (int j = 0; j < attrs; j++) {
                in.skipBytes(2); // attribute_name_index
                int len = in.readInt();
                in.skipBytes(len);
            }
        }
    }

    private static String attrUtf8(int index, String[] utf8) throws IOException {
        if (index < 1 || index >= utf8.length) {
            throw new IOException("attribute name index out of range: " + index);
        }
        String value = utf8[index];
        if (value == null) {
            throw new IOException("attribute name index " + index + " is not Utf8");
        }
        return value;
    }

    /** CONSTANT_Class 索引 -> 类内部名（任一环节异常返回 null，绝不打断扫描）。 */
    private static String resolveClassName(int classCpIdx, int[] classIdx, String[] utf8) {
        try {
            int nameIdx = classIdx[classCpIdx];
            return nameIdx == 0 ? null : utf8[nameIdx];
        } catch (Throwable t) {
            return null;
        }
    }

    /** BootstrapMethods 条目 ref（MethodHandle CP 索引）-> 引导方法 owner 内部名。 */
    private static String bootstrapOwner(int mhCpIdx, int[] mhRefIdx, int[] memberClassIdx,
            int[] classIdx, String[] utf8) {
        try {
            int memberRef = mhRefIdx[mhCpIdx];
            int classRef = memberClassIdx[memberRef];
            int nameIdx = classIdx[classRef];
            return nameIdx == 0 ? null : utf8[nameIdx];
        } catch (Throwable t) {
            return null;
        }
    }

    /** net/minecraft 红线判定：内部名 / 点分名 / 带 .class 尾任一形态。 */
    private static boolean isVanillaNamespace(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        String n = className;
        if (n.endsWith(".class")) {
            n = n.substring(0, n.length() - 6);
        }
        n = n.replace('.', '/');
        return n.startsWith(VANILLA_PREFIX);
    }

    /**
     * 拒绝路径：明确原因日志 + 计数；调用方各自保留原字节码返回。
     * 同一拒绝指纹只报一次（同一集合重复调用零重复日志/计数 —— 幂等的可观测面）。
     */
    private static void reject(String cls, int major, int targetMajor, String reason) {
        String fingerprint = cls + ' ' + major + ' ' + targetMajor + ' ' + reason;
        if (!REJECTED_SEEN.add(fingerprint)) {
            return; // 已报过：重复调用不重复拒绝日志
        }
        REJECTED.incrementAndGet();
        safeWarn("[TRANSPILER] " + cls + " V" + major + " -> V" + targetMajor
                + " REJECTED: " + reason + " (original bytecode kept)");
    }

    /** 一次性 WARN（指纹去重）：执行期降级告知面，重复调用不刷屏。 */
    private static void warnOnce(String fingerprint, String msg) {
        if (!WARN_SEEN.add(fingerprint)) {
            return;
        }
        safeWarn(msg);
    }

    /** 日志器故障绝不影响降级结果（绝不抛出红线的一部分）。 */
    private static void safeWarn(String msg) {
        try {
            NexusLogger.warn(msg);
        } catch (Throwable ignored) {
            // 日志层异常静默：降级/拒绝结果以字节返回值为准
        }
    }

    private static void safeResult(String msg) {
        try {
            NexusLogger.result(msg);
        } catch (Throwable ignored) {
            // 同上
        }
    }

    /** 异常单行化（首行 + 类型），供 [F11] 一行 WARN 使用。 */
    private static String oneLine(Throwable t) {
        String msg = String.valueOf(t.getMessage());
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.substring(0, nl);
        }
        return t.getClass().getSimpleName() + ": " + msg;
    }

    /** 缓存键：CRC32（低 32 位）| 字节长度（高 32 位）；命中后再做全字节比对确认。 */
    private static Long cacheKey(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return Long.valueOf(((long) bytes.length << 32) | crc.getValue());
    }

    /** 缓存条目：输入字节 + 输出字节 + 目标档（命中需三者全匹配）。 */
    private static final class CacheEntry {
        final byte[] input;
        final byte[] output;
        final int targetMajor;

        CacheEntry(byte[] input, byte[] output, int targetMajor) {
            this.input = input;
            this.output = output;
            this.targetMajor = targetMajor;
        }
    }

    /** class 文件字节级扫描结果。 */
    private static final class ClassFileScan {
        int major;
        int minor;
        int access;
        String className;
        boolean condy;
        boolean recordAttr;
        boolean sealedAttr;
        boolean nest;
        boolean objectMethodsBootstrap;
        boolean switchBootstraps;
        boolean stringConcatBootstrap;
    }

    // ==================================================================
    // record 降级运行期桥（本类嵌套类；改写后字节码 INVOKESTATIC 直调）
    // ==================================================================

    /**
     * record 降级桥：为降级后的原 record 类提供 equals/hashCode/toString 的
     * record 语义实现（组件按名反射读取；record 组件字段是 private final，
     * unnamed module 下 setAccessible 恒可用，named module 非 open 包时优雅
     * 降级为恒等语义并只告警一次）。
     *
     * 生成的调用码是直线码（aload x2/aload + ldc + invokestatic + return）：
     * 无跳转 -> 无 StackMapTable -> 无帧重算（v9.6 帧表红线满足）。
     * 本类所有方法 catch Throwable 桥接自身异常（绝不向 mod 调用方抛出）。
     */
    public static final class RecordBridge {

        private static final Map<Class<?>, Field[]> FIELDS = new ConcurrentHashMap<>();
        private static final AtomicInteger DEGRADED = new AtomicInteger();

        private RecordBridge() {
        }

        /** record equals 语义：同类 + 组件逐个相等。 */
        public static boolean equals(Object self, Object other, String names) {
            if (self == other) {
                return true;
            }
            if (other == null || other.getClass() != self.getClass()) {
                return false;
            }
            try {
                for (Field f : fields(self.getClass(), names)) {
                    if (!Objects.equals(f.get(self), f.get(other))) {
                        return false;
                    }
                }
                return true;
            } catch (Throwable t) {
                return degraded(t, self); // self != other 已确立 -> 恒等语义 false
            }
        }

        /** record hashCode 语义：组件哈希 31 组合（与 equals 一致）。 */
        public static int hashCode(Object self, String names) {
            try {
                int result = 1;
                for (Field f : fields(self.getClass(), names)) {
                    result = 31 * result + Objects.hashCode(f.get(self));
                }
                return result;
            } catch (Throwable t) {
                degraded(t, self);
                return System.identityHashCode(self);
            }
        }

        /** record toString 语义：SimpleName[name=value, ...]。 */
        public static String toString(Object self, String names) {
            String simple = self.getClass().getSimpleName();
            try {
                StringBuilder sb = new StringBuilder(simple).append('[');
                Field[] fs = fields(self.getClass(), names);
                for (int i = 0; i < fs.length; i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(fs[i].getName()).append('=').append(String.valueOf(fs[i].get(self)));
                }
                return sb.append(']').toString();
            } catch (Throwable t) {
                degraded(t, self);
                return simple + '@' + Integer.toHexString(System.identityHashCode(self));
            }
        }

        /** 组件字段解析（按类缓存；names = ';' 分隔的组件名，保持声明序）。 */
        private static Field[] fields(Class<?> c, String names) throws Exception {
            Field[] cached = FIELDS.get(c);
            if (cached != null) {
                return cached;
            }
            String[] parts = (names == null || names.isEmpty())
                    ? new String[0] : names.split(";", -1);
            Field[] out = new Field[parts.length];
            for (int i = 0; i < parts.length; i++) {
                Field f = c.getDeclaredField(parts[i]);
                f.setAccessible(true);
                out[i] = f;
            }
            Field[] prev = FIELDS.putIfAbsent(c, out);
            return prev != null ? prev : out;
        }

        /** 反射不可用（named module 非 open 包等）：一次性告警 + 恒等语义降级。 */
        private static boolean degraded(Throwable t, Object self) {
            if (DEGRADED.incrementAndGet() == 1) {
                try {
                    NexusLogger.warn("[F11] RecordBridge reflective access failed (" + t
                            + "); identity fallback semantics for downgraded record "
                            + self.getClass().getName());
                } catch (Throwable ignored) {
                    // 日志层异常静默
                }
            }
            return false;
        }
    }
}
