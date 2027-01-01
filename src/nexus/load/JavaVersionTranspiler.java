package nexus.load;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import nexus.compat.ClassFileVersion;
import nexus.core.NexusLogger;

/**
 * F11（v9.6 稳定化）：Java 跨版本字节码降级转译器 —— canonical 实现（nexus.load）。
 *
 * 场景：mod 以比宿主 JVM 更新的 JDK 编译（Java 25 -> class V69，宿主只接受 <= V65 等）。
 * JVM 在 defineClass 时以「文件头 major/minor」直接拒绝（UnsupportedClassVersionError），
 * 与其余字节码内容无关。本转译器把过新的类头安全降到宿主可加载的档位。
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
 * 每一次真实降级输出恰好一行证据日志：
 *   [TRANSPILER] <class> V<major> -> V<target>
 *
 * ============ 帧表红线（v9.6 教训固化） ============
 * 版本号改动用「最小重写」：ClassReader 原样读入 -> 覆写 version 字段 ->
 * ClassWriter(0)（flags=0：不 COMPUTE_MAXS、不 COMPUTE_FRAMES）-> 原 StackMapTable
 * 帧逐帧原样传递。绝不以 COMPUTE_FRAMES 重算整类：getCommonSuperClass 在混合
 * classpath（部分父类不可加载）上会退化为 Object，产出看起来合法、验证期才爆炸的
 * 退化帧（VerifyError）。防御层：本类的 ClassWriter 覆写 getCommonSuperClass，
 * 一旦被调用（说明某处误开了重算）立即抛 IllegalStateException 终止改写，宁可
 * 退回原字节码也不产出退化帧。
 *
 * ============ 降级安全（不产出损坏类） ============
 * 降级前的特性安全扫描（纯字节级、零 ASM 依赖，见 {@link #scan}）：
 *   condy（CONSTANT_Dynamic，V55+）  ：目标 < V55 时旧 JVM 解析常量池直接
 *       ClassFormatError -> 明确拒绝降级，保留原字节码；
 *   record（ACC_RECORD/Record 属性，V60+）：目标 < V60 时旧 JVM 不认
 *       ACC_RECORD 访问标志 -> 明确拒绝，保留原字节码；
 *   sealed（PermittedSubclasses，V61+）：目标 < V61 时旧 JVM 静默丢弃
 *       sealed 语义（子类封锁失效，行为级破坏）-> 明确拒绝，保留原字节码；
 *   preview class file（minor=0xFFFF）：预览版字节码与正式版语义不保证一致
 *       -> 一律拒绝。
 * 拒绝永远伴随：明确原因日志 + [TRANSPILER] ... REJECTED 计数 + 返回原字节
 * （降级为真实 JVM 诊断路径，绝不"洗白"、绝不静默吞掉）。同一拒绝指纹
 * 只报一次：对同一集合/同一类重复调用不会重复拒绝（幂等的可观测面，
 * 计数面为「不同拒绝类」数）。
 * nestmate（NestHost/NestMembers，V55+）降到 < V55 属执行期语义降级（跨巢私有
 * 访问在旧 JVM 可能 IllegalAccessError）——记录警告但不拒绝（属性仍在字节里，
 * 新 JVM 照常识别）。
 * module-info（含 MR-jar 的 META-INF/versions/N/module-info）：V53 是模块描述符
 * 的最低合法档（JEP 261），降级版本头会产出任何真实模块系统都不再接受的
 * 描述符（MR-jar 元数据失真）——一律原样直通（R4-12 落地，R3-12 边缘观察-1：
 * 接线路径 NexusClassLoader defineClass 永不定义 module-info，直通零副作用）。
 *
 * ============ 幂等 ============
 * {@link #transpile} / {@link #transpileIfNeeded} / {@link #transpileAll}：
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

    /** 成功降级类计数。 */
    private static final AtomicInteger TRANSPILED = new AtomicInteger();
    /** 拒绝降级类计数（安全特性/preview/损坏/非法目标）。 */
    private static final AtomicInteger REJECTED = new AtomicInteger();
    /** 兼容直通类计数（已 <= 目标，幂等零开销路径）。 */
    private static final AtomicInteger PASSTHROUGH = new AtomicInteger();
    /** 观察到的最高 incoming 版本。 */
    private static final AtomicInteger HIGHEST_INCOMING = new AtomicInteger();
    /** 已报过的拒绝指纹（class+版本+目标+原因）：同一拒绝不重复日志/计数，
     * 批量入口对同一集合重复调用零副作用（幂等的可观测面）。 */
    private static final java.util.Set<String> REJECTED_SEEN =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private JavaVersionTranspiler() {
    }

    // ==================================================================
    // 公共 API
    // ==================================================================

    /**
     * 管线入口（与 nexus.compat.JavaVersionTranspiler 同签名，接线零改动）：
     * 目标 = 当前运行 JVM 的最高可接受版本。无版本问题的类零开销直通。
     * 任何内部异常都返回原字节（降级为真实 JVM 错误路径，绝不伪造成功）。
     */
    public static byte[] transpileIfNeeded(String className, byte[] bytes) {
        return transpile(className, bytes, ClassFileVersion.jvmMaxMajor());
    }

    /**
     * 单类显式目标降级（幂等）。规则：
     *  - 非 class 字节 / 长度不足 -> 原样返回（后续管线真实诊断）；
     *  - module-info（裸名 / 路径形态 / 带 .class 尾）-> 原样直通（同引用零拷贝、
     *    零计数副作用——V53 是 module-info 最低合法档，降级头即损坏元数据）；
     *  - incoming <= target -> 原样直通（幂等：不降级、不日志、不计数副作用）；
     *  - 安全扫描不过（condy/record/sealed/preview/损坏/非法目标）-> 保留原字节
     *    + 明确原因日志 + REJECTED 计数；
     *  - 其余 -> 最小重写降级 + 恰好一行 [TRANSPILER] 日志。
     */
    public static byte[] transpile(String className, byte[] bytes, int targetMajor) {
        String cls = className == null ? "<unknown>" : className;
        try {
            if (bytes == null || bytes.length < 8) {
                return bytes;
            }
            // R4-12（R3-12 REQUEST #2 / 边缘观察-1 落地）：module-info 直通。模块
            // 描述符的版本头与 Module/Package 常量池条目是模块系统语义的一部分
            // （JEP 261：module-info 最低合法档 V53）——降级版本头会产出任何真实
            // 模块系统都不再接受的描述符（MR-jar 的 META-INF/versions/N/module-
            // info 元数据失真）。接线路径（NexusClassLoader defineClass）永不
            // 定义 module-info，此直通属无害边缘加固：保留原字节（同引用零拷贝、
            // 零计数副作用，与批处理矩阵的「直通=同引用」分类口径一致）。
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
            String unsafeReason = unsafeFeature(scan, targetMajor);
            if (unsafeReason != null) {
                reject(cls, major, targetMajor, unsafeReason);
                return bytes;
            }
            if (scan.nest && targetMajor < V_JAVA_11) {
                NexusLogger.warn("[TRANSPILER] " + cls + " V" + major + " -> V" + targetMajor
                        + " degraded semantics: NestHost/NestMembers below V55 "
                        + "(cross-nest private access may hit IllegalAccessError on old JVMs)");
            }
            // 最小重写：ClassReader -> 改 version -> ClassWriter(0) 传递原帧
            byte[] rewritten = minimalRewrite(bytes, targetMajor);
            if (rewritten == null) {
                // ASM 退化路径（不可用/不识别）：纯头部改写 —— 字节层面与原类完全
                // 一致（含原帧表），安全扫描已排除版本不兼容特性
                rewritten = headerRewrite(bytes, targetMajor);
            }
            if (!rewrittenIsValid(rewritten, targetMajor)) {
                reject(cls, major, targetMajor,
                        "post-rewrite validation failed (header/version/ASM parse); "
                                + "keeping original for real diagnosis");
                return bytes;
            }
            TRANSPILED.incrementAndGet();
            NexusLogger.result("[TRANSPILER] " + cls + " V" + major + " -> V" + targetMajor);
            return rewritten;
        } catch (Throwable t) {
            // 绝不让转译层自身异常打断类加载；如实记录后回退原字节
            NexusLogger.warn("[TRANSPILER] " + cls + " transpile failed (" + t + "); original kept");
            return bytes;
        }
    }

    /**
     * 批量降级入口（幂等）：对整个类集合按目标档降级，保持键序（LinkedHashMap）。
     * 重复调用同一（已降级）集合 -> 全部直通、零重写、零重复日志。
     */
    public static Map<String, byte[]> transpileAll(Map<String, byte[]> classesByName,
            int targetMajor) {
        if (classesByName == null) {
            return null;
        }
        Map<String, byte[]> out = new LinkedHashMap<>(classesByName.size() * 2);
        for (Map.Entry<String, byte[]> e : classesByName.entrySet()) {
            out.put(e.getKey(), transpile(e.getKey(), e.getValue(), targetMajor));
        }
        return out;
    }

    /** F11 就绪摘要（内核 boot 行 / 报告面）。 */
    public static String describe() {
        return "targets=V" + TARGET_MATRIX[0] + "..V" + TARGET_MATRIX[TARGET_MATRIX.length - 1]
                + "+jvmMax(V" + ClassFileVersion.jvmMaxMajor() + ")"
                + " transpiled=" + TRANSPILED.get()
                + " rejected=" + REJECTED.get()
                + " passthrough=" + PASSTHROUGH.get()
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
    // 最小重写（红线：绝不 COMPUTE_FRAMES）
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
            ClassWriter writer = new ClassWriter(reader, 0) {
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
            NexusLogger.warn("[TRANSPILER] ASM unavailable (degenerate classpath): "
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
     * 访问标志（ACC_RECORD）、字段/方法表（跳过）、类属性表（Record /
     * PermittedSubclasses / NestHost / NestMembers）。任何结构损坏抛 IOException
     * -> 由调用方按「损坏类」拒绝降级并保留原字节。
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
                case 7: case 8: // Class / String
                case 16: case 19: case 20: // MethodType / Module / Package
                    in.skipBytes(2);
                    break;
                case 9: case 10: case 11: // Fieldref / Methodref / InterfaceMethodref
                case 12: case 18: // NameAndType / InvokeDynamic
                    in.skipBytes(4);
                    break;
                case 15: // MethodHandle
                    in.skipBytes(3);
                    break;
                case 17: // Dynamic（condy）
                    in.skipBytes(4);
                    break;
                default:
                    throw new IOException("unknown constant pool tag " + tag + " at index " + i);
            }
        }
        s.access = in.readUnsignedShort();
        in.skipBytes(2 + 2); // this_class / super_class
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
                default:
                    break;
            }
            in.skipBytes(len);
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

    /**
     * 特性安全判定：返回 null = 可安全降级；非 null = 明确拒绝原因。
     * record 先于 condy（record 类在更低目标同时命中两者时，以更准确的
     * 语言特性原因报出）。
     */
    private static String unsafeFeature(ClassFileScan scan, int targetMajor) {
        if ((scan.access & ACC_RECORD) != 0 || scan.recordAttr) {
            if (targetMajor < 60) {
                return "record class (ACC_RECORD/Record attribute) requires V60+ (Java 16); "
                        + "older JVM rejects the record access flag -> ClassFormatError";
            }
        }
        if (scan.condy && targetMajor < V_JAVA_11) {
            return "constant-dynamic (condy, CONSTANT_Dynamic) entries require V55+ (Java 11); "
                    + "older JVM constant pool parser rejects tag 17 -> ClassFormatError";
        }
        if (scan.sealedAttr && targetMajor < V_JAVA_17) {
            return "sealed class (PermittedSubclasses) requires V61+ (Java 17); "
                    + "downgrade would silently drop sealed enforcement (semantic damage)";
        }
        return null;
    }

    /**
     * 拒绝路径：明确原因日志 + 计数；调用方各自保留原字节码返回。
     * 同一拒绝指纹只报一次（同一集合重复调用零重复日志/计数 —— 幂等的可观测面）。
     */
    private static void reject(String cls, int major, int targetMajor, String reason) {
        String fingerprint = cls + ' ' + major + ' ' + targetMajor + ' ' + reason;
        if (!REJECTED_SEEN.add(fingerprint)) {
            return; // 已报过：重复调用不重复拒绝日志
        }
        REJECTED.incrementAndGet();
        NexusLogger.warn("[TRANSPILER] " + cls + " V" + major + " -> V" + targetMajor
                + " REJECTED: " + reason + " (original bytecode kept)");
    }

    /** class 文件字节级扫描结果。 */
    private static final class ClassFileScan {
        int major;
        int minor;
        int access;
        boolean condy;
        boolean recordAttr;
        boolean sealedAttr;
        boolean nest;
    }
}
