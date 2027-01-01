package nexus.load;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.ClassWriter;

/**
 * ExitGuard：ASM 字节码级防护（承袭 ModLauncher ClassTransformer 的
 * ClassReader/ClassNode/ClassWriter 管线模式，nexus-design-reference.md §3）。
 *
 * 隔离舱内所有类在 defineClass 之前经过本变换器：把对
 *   System.exit(I)V / Runtime.exit(I)V / Runtime.halt(I)V
 * 的调用点重写为「弹出参数 -> new NexusProbeExitException -> athrow」。
 *
 * 真实场景驱动：Round 7 中某 Mod 的入口点在探测线程内调用 System.exit(0)
 * 直接杀死了整个宿主 JVM（logs/round_07_server.log 仅 26 行、exit 0）。
 */
public final class ExitGuardTransformer {

    private static final String EXC_TYPE = "nexus/api/NexusProbeExitException";

    private ExitGuardTransformer() {
    }

    /**
     * 字节级快扫：是否存在 java/lang/System.exit、java/lang/Runtime.exit 或
     * java/lang/Runtime.halt 调用（含描述符特征）。
     */
    static boolean hasExitCall(byte[] bytes) {
        // 热修复 #29b：宽匹配 "java/lang/System" 会命中 System.arraycopy（fastutil
        // 到处都是）——精确匹配：owner + 方法名 "exit"/"halt" 同时出现才进重写管线。
        // R1-9：halt-only 类（字节串无 "exit"、仅 "halt" + java/lang/Runtime）此前
        // 直通快扫门——Runtime.halt(I)V 同样杀死宿主 JVM（isExitCall 下游本就覆盖
        // halt，此处快扫门与其对齐；DropInSandbox.exitGuardSelfCheck 的 halt 用例
        // 实证漏拦截）。
        boolean exitOrHaltName = indexOf(bytes, EXIT_NAME) >= 0
                || indexOf(bytes, HALT_NAME) >= 0;
        if (!exitOrHaltName) {
            return false;
        }
        return indexOf(bytes, EXIT_OWNER_1) >= 0 || indexOf(bytes, EXIT_OWNER_2) >= 0;
    }

    private static final byte[] EXIT_NAME = "exit".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] HALT_NAME = "halt".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] EXIT_OWNER_1 = "java/lang/System".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] EXIT_OWNER_2 = "java/lang/Runtime".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private static int indexOf(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    /** 对 mod 字节码做退出防护重写；解析失败（如未来 class 版本）返回 null = 拒绝定义（fail-closed）。
     * R-03 修复：帧计算用 LoaderAwareClassWriter —— 目标类自己的加载器解析公共父类，
     * 避免合法类因 kernel 类路径不可见类型被误判拒载。 */
    public static byte[] transform(String className, byte[] bytes, ClassLoader targetLoader) {
        // 热修复 #29（Round 7 首因坐实：ViaVersion fastutil 的 ClassCircularityError——
        // COMPUTE_FRAMES 的 getCommonSuperClass 在 defineClass 进行中经目标加载器递归
        // loadClass 尚未定义的类）：无 System.exit/Runtime.exit 调用的类零改动直通，
        // 不进帧重算管线（语义等价：此类本就不会被重写）。
        if (!hasExitCall(bytes)) {
            return bytes;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            // COMPUTE_FRAMES：V50+ class 必须携带 StackMapTable，插入控制流(athrow)后
            // 必须全量重算栈帧（Round 7 受控实验：COMPUTE_MAXS 导致 VerifyError）
            LoaderAwareClassWriter writer = new LoaderAwareClassWriter(reader, targetLoader,
                    ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, name, descriptor, signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mname, String desc,
                                boolean isInterface) {
                            if (isExitCall(owner, mname, desc)) {
                                // 调用栈: [int status] 或 [Runtime, int] -> 弹参 -> 抛受控异常
                                if (opcode == Opcodes.INVOKEVIRTUAL) {
                                    // Runtime.exit: 栈上 [receiver, int] -> POP2
                                    super.visitInsn(Opcodes.POP2);
                                } else {
                                    // System.exit: 栈上 [int] -> POP
                                    super.visitInsn(Opcodes.POP);
                                }
                                super.visitTypeInsn(Opcodes.NEW, EXC_TYPE);
                                super.visitInsn(Opcodes.DUP);
                                // 被弹出的 status 无法静态恢复，统一以 0 记录（诊断信息已足够）
                                super.visitLdcInsn(0);
                                super.visitLdcInsn(className);
                                super.visitMethodInsn(Opcodes.INVOKESPECIAL, EXC_TYPE, "<init>",
                                        "(ILjava/lang/String;)V", false);
                                super.visitInsn(Opcodes.ATHROW);
                                return;
                            }
                            super.visitMethodInsn(opcode, owner, mname, desc, isInterface);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (Throwable t) {
            return null; // fail-closed：无法解析/重写的字节码一律拒绝定义，宿主绝对安全
        }
    }

    private static boolean isExitCall(String owner, String name, String desc) {
        if ("exit".equals(name) || "halt".equals(name)) {
            if ("java/lang/System".equals(owner) || "java/lang/Runtime".equals(owner)) {
                return "(I)V".equals(desc);
            }
        }
        return false;
    }
}
