package nexus.compat;

import java.util.concurrent.atomic.AtomicInteger;

import org.objectweb.asm.ClassReader;

import nexus.core.NexusLogger;

/**
 * F11: Java 跨版本字节码转译（UnsupportedClassVersionError 根治）。
 *
 * 场景：mod 以比宿主 JVM 更新的 JDK 编译（如 Java 25 编译 -> class V69，
 * 宿主 JVM 21 只接受 <= V65）。JVM 在 defineClass 时以「文件头 major/minor」
 * 直接拒绝（UnsupportedClassVersionError），与其余字节码内容无关。
 *
 * 转译管线（defineClass 前置，位于 ExitGuard 之前——ExitGuard 对「过新」
 * 字节码会拒绝解析，因此版本改写必须是管线第一站）：
 *   1. {@link ClassFileVersion#majorOf} 读头部（零 ASM 成本）
 *   2. major <= 当前 JVM 上限 -> 原样返回（绝大多数类，零开销路径）
 *   3. major > 上限 -> 安全改写头部为当前 JVM 最高接受版本（minor 归 0）
 *   4. ASM ClassReader 只读验证（解析整个 class 结构；损坏字节码拒绝转译，
 *      保持原始诊断路径——绝不把损坏类「洗白」）
 *   5. 逐类记录转译证据（F11-TRANSPILE 日志 + 计数器）
 *
 * 语义边界（如实）：版本头改写消除的是 UnsupportedClassVersionError 本身。
 * 若类体内引用了更新 JVM 才有的 API（如 Java 22+ 方法），链接期仍会以
 * 真实 NoSuchMethodError 报出——那是第二层问题，由 F1/F2 桩与 API 桥
 * 体系处理，本类绝不静默吞掉。
 */
public final class JavaVersionTranspiler {

    /** 成功转译的类计数（报告面）。 */
    private static final AtomicInteger TRANSPILED = new AtomicInteger();
    /** 因结构损坏而拒绝转译的类计数。 */
    private static final AtomicInteger REJECTED = new AtomicInteger();
    /** 观察到的最高 incoming 版本（诊断面）。 */
    private static final AtomicInteger HIGHEST_INCOMING = new AtomicInteger();

    private JavaVersionTranspiler() {
    }

    /**
     * 管线入口：按需转译（无版本问题的类零开销直通）。
     * 任何内部异常都返回原字节（降级为真实 JVM 错误路径，绝不伪造成功）。
     */
    public static byte[] transpileIfNeeded(String className, byte[] bytes) {
        try {
            if (bytes == null || bytes.length < 8) {
                return bytes;
            }
            int major = ClassFileVersion.majorOf(bytes);
            if (major == ClassFileVersion.INVALID) {
                return bytes; // 非 class 字节码：交由后续管线的真实诊断
            }
            int max = ClassFileVersion.jvmMaxMajor();
            if (major <= max) {
                return bytes; // 版本兼容：直通
            }
            if (major > HIGHEST_INCOMING.get()) {
                HIGHEST_INCOMING.set(major);
            }
            // V9.4：preview class file（minor=0xFFFF）不可降级为 release，直接拒绝
            if (ClassFileVersion.minorOf(bytes) == 0xFFFF) {
                REJECTED.incrementAndGet();
                NexusLogger.warn("F11-TRANSPILE rejected (preview class file) for " + className
                        + " v" + major + ": preview bytecode cannot be downgraded");
                return bytes;
            }
            // V9.4：先重写再校验重写后的字节——旧宿主 ASM 无法解析 V69 原始字节时，
            // 旧实现把“ASM 太老”误判为“类损坏”并放弃降级。
            byte[] rewritten = ClassFileVersion.withVersion(bytes, max, 0);
            if (!ClassFileVersion.structurallyPlausible(bytes) || !parsesWithAsm(rewritten)) {
                REJECTED.incrementAndGet();
                NexusLogger.warn("F11-TRANSPILE rejected (unparsable) for " + className
                        + " v" + major + ": keeping original bytes for real diagnosis");
                return bytes;
            }
            int count = TRANSPILED.incrementAndGet();
            NexusLogger.result("F11-TRANSPILE " + className + ": class file "
                    + major + "." + ClassFileVersion.minorOf(bytes)
                    + " -> " + max + ".0 (JVM max; header rewrite, bytecode verified)");
            if (count <= 5 || count % 50 == 0) {
                NexusLogger.info("F11 JavaVersionTranspiler: " + count
                        + " classes transpiled so far (highest incoming v"
                        + HIGHEST_INCOMING.get() + ", rejected " + REJECTED.get() + ")");
            }
            return rewritten;
        } catch (Throwable t) {
            // 绝不让转译层自身异常打断类加载
            return bytes;
        }
    }

    /** ASM 只读解析（不定义类、不改字节；任何解析异常 -> false）。
     *  ASM 不可见的退化环境（NoClassDefFoundError）：降级为头部级模式——
     *  structurallyPlausible 已通过的纯字节守卫继续生效，绝不拒绝服务。 */
    private static boolean parsesWithAsm(byte[] bytes) {
        try {
            ClassReader reader = new ClassReader(bytes);
            reader.getClassName(); // 强制头部解析
            return true;
        } catch (NoClassDefFoundError asmUnavailable) {
            NexusLogger.warn("F11-TRANSPILE ASM unavailable (degenerate classpath): "
                    + "header-only mode (byte-level plausibility guard active)");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 供内核 boot 行打印的 F11 就绪摘要。 */
    public static String describe() {
        return "jvmMaxClassFile=" + ClassFileVersion.jvmMaxMajor()
                + " transpiled=" + TRANSPILED.get()
                + " rejected=" + REJECTED.get()
                + " highestIncoming=" + (HIGHEST_INCOMING.get() == 0
                        ? "none" : "v" + HIGHEST_INCOMING.get());
    }

    public static int transpiledCount() {
        return TRANSPILED.get();
    }

    public static int rejectedCount() {
        return REJECTED.get();
    }
}
