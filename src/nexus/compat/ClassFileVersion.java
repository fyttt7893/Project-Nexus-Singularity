package nexus.compat;

import java.util.Arrays;

/**
 * F11: class 文件版本头的纯字节级解析与安全改写（无外部依赖）。
 *
 * class 文件格式（JVM Spec §4.1）：
 *   u4 magic = 0xCAFEBABE
 *   u2 minor_version  （偏移 4-5，大端）
 *   u2 major_version  （偏移 6-7，大端）
 *   u2 constant_pool_count（偏移 8-9）
 *
 * 版本映射（major = 44 + Java 特性版本号，Java 8 = 52 ... Java 21 = 65）。
 * 本类只做头部级操作，绝不触碰常量池/属性表——major/minor 改写是纯头部替换，
 * 对解析器完全透明（JVM 逐字节读前 8 字节决定是否接受该类）。
 */
public final class ClassFileVersion {

    public static final int MAGIC = 0xCAFEBABE;
    /** 无效哨兵（解析失败/长度不足）。 */
    public static final int INVALID = -1;

    private ClassFileVersion() {
    }

    /** 解析 major_version；非 class 字节码或长度不足返回 INVALID。 */
    public static int majorOf(byte[] bytes) {
        if (bytes == null || bytes.length < 8) {
            return INVALID;
        }
        if ((bytes[0] & 0xFF) != 0xCA || (bytes[1] & 0xFF) != 0xFE
                || (bytes[2] & 0xFF) != 0xBA || (bytes[3] & 0xFF) != 0xBE) {
            return INVALID;
        }
        return ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
    }

    /** 解析 minor_version（同样做 magic 守卫）。 */
    public static int minorOf(byte[] bytes) {
        if (majorOf(bytes) == INVALID) {
            return INVALID;
        }
        return ((bytes[4] & 0xFF) << 8) | (bytes[5] & 0xFF);
    }

    /**
     * 结构健全性校验：magic + 常量池计数的粗一致性
     * （constant_pool_count 必须 >= 1 且剩余字节量在 CP 每项最少 3 字节的范围内）。
     * 用于改写前拒绝明显损坏的输入。
     */
    public static boolean structurallyPlausible(byte[] bytes) {
        if (bytes == null || bytes.length < 10) {
            return false;
        }
        if (majorOf(bytes) == INVALID) {
            return false;
        }
        int cpCount = ((bytes[8] & 0xFF) << 8) | (bytes[9] & 0xFF);
        if (cpCount < 1) {
            return false;
        }
        // 粗界：每个 CP 项最少 3 字节（tag u1 + u2 index），10 + 3*(cpCount-1) <= len
        long minimal = 10L + 3L * (cpCount - 1);
        return bytes.length >= minimal;
    }

    /**
     * 返回改写 major/minor 后的新数组（原数组不变）。
     * 仅当 magic 合法且新值与旧值不同时产生副本，否则原样返回（零拷贝语义）。
     */
    public static byte[] withVersion(byte[] bytes, int major, int minor) {
        if (bytes == null || bytes.length < 8 || majorOf(bytes) == INVALID) {
            return bytes;
        }
        int oldMajor = majorOf(bytes);
        int oldMinor = minorOf(bytes);
        if (oldMajor == major && oldMinor == minor) {
            return bytes;
        }
        byte[] out = Arrays.copyOf(bytes, bytes.length);
        out[4] = (byte) ((minor >>> 8) & 0xFF);
        out[5] = (byte) (minor & 0xFF);
        out[6] = (byte) ((major >>> 8) & 0xFF);
        out[7] = (byte) (major & 0xFF);
        return out;
    }

    /** 当前运行 JVM 可接受的最高 class 文件 major 版本（44 + 特性版本号）。 */
    public static int jvmMaxMajor() {
        return 44 + Runtime.version().feature();
    }

    /** 人类可读形态（"65.0"），报告与日志用。 */
    public static String describe(byte[] bytes) {
        int major = majorOf(bytes);
        if (major == INVALID) {
            return "not-a-class-file";
        }
        return major + "." + minorOf(bytes);
    }
}
