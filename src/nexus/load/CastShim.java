package nexus.load;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * F1 CastShim —— VerifyError "not assignable" 家族的降级装载补丁。
 *
 * 真实案例（v6 冒烟堆栈，含完整 Location/Reason）：
 *  - Mekanism-1.20.1 lambda$commonSetup$4: `FullCanteenItemPredicate`（超类已被
 *    FinalSuperclassBreaker 改写为 Object）areturn 到 `cs`（宿主 final ItemPredicate）
 *    -> "Type ... is not assignable to 'cs' (from method signature)"
 *  - curios-neoforge CuriosRegistry clinit: `DeferredRegister$DataComponents`
 *    putstatic 到 `DeferredRegister` 字段（同型不匹配）。
 *
 * 策略（语义保真）：目标方法内，在每处匹配的返回/存储指令前插入
 *   checkcast &lt;声明期望类型&gt;
 * —— checkcast 到"签名/字段声明的类型"永远语义等价（真实值不匹配时该执行路径
 * 抛 ClassCastException，即跨版本分支降级；装载与校验通过）。
 */
public final class CastShim {

    /** VerifyError 详情：Location 行（类/方法 @bci: opcode）。 */
    private static final Pattern LOC = Pattern.compile(
            "Location:\\s*\\n\\s*([\\w/$]+)\\.([\\w$<>]+).*@(\\d+):\\s*(\\w+)");
    /** VerifyError 详情：期望类型（from method signature / from field）。 */
    private static final Pattern EXPECTED = Pattern.compile(
            "is not assignable to '([\\w/$]+)'");

    private CastShim() {
    }

    /** 解析 VerifyError 消息 -> 补丁参数；不可解析返回 null。 */
    public static Patch parse(String className, String verifyErrorMessage) {
        if (verifyErrorMessage == null) {
            return null;
        }
        Matcher loc = LOC.matcher(verifyErrorMessage);
        Matcher exp = EXPECTED.matcher(verifyErrorMessage);
        if (!loc.find() || !exp.find()) {
            return null;
        }
        String owner = loc.group(1);
        String method = loc.group(2);
        String opcode = loc.group(4);
        String expected = exp.group(1);
        boolean areturnCase = opcode.startsWith("return") || opcode.startsWith("areturn");
        boolean storeCase = opcode.startsWith("put");
        if (!areturnCase && !storeCase) {
            return null; // invokevirtual 接收者等场景：桩层级锚定负责，不做栈补丁
        }
        return new Patch(owner, method, expected, areturnCase);
    }

    public static final class Patch {
        public final String owner;
        public final String method;
        public final String expectedInternal;
        public final boolean areturnCase;

        Patch(String owner, String method, String expectedInternal, boolean areturnCase) {
            this.owner = owner;
            this.method = method;
            this.expectedInternal = expectedInternal;
            this.areturnCase = areturnCase;
        }
    }

    /**
     * 应用补丁：目标方法内
     *  - areturn 场景：每条 areturn 前插 checkcast 期望类型（方法声明返回类型即期望类型）
     *  - put 场景：每条值类型为期望类型的 putfield/putstatic 前插 checkcast
     */
    public static byte[] apply(byte[] bytes, Patch patch) {
        try {
            ClassReader reader = new ClassReader(bytes);
            // 帧重算（字节级 getCommonSuperClass —— LoaderAwareClassWriter v6，
            // 绝不递归定义）
            nexus.load.LoaderAwareClassWriter writer =
                    new nexus.load.LoaderAwareClassWriter(reader,
                            null, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc,
                            signature, exceptions);
                    if (!mname.equals(patch.method)) {
                        return parent;
                    }
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitInsn(int opcode) {
                            if (opcode == Opcodes.ARETURN && patch.areturnCase) {
                                visitTypeInsn(Opcodes.CHECKCAST, patch.expectedInternal);
                            }
                            super.visitInsn(opcode);
                        }

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fname,
                                String fdesc) {
                            if (!patch.areturnCase
                                    && (opcode == Opcodes.PUTFIELD
                                    || opcode == Opcodes.PUTSTATIC)
                                    && fdesc != null
                                    && ("L" + patch.expectedInternal + ";").equals(fdesc)) {
                                visitTypeInsn(Opcodes.CHECKCAST, patch.expectedInternal);
                            }
                            super.visitFieldInsn(opcode, owner, fname, fdesc);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn("CastShim: rewrite failed: " + t);
            return null;
        }
    }
}
