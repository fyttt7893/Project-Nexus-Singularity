package nexus.load;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

/**
 * F1 FinalSuperclassBreaker —— 跨版本继承冲突的降级装载器。
 *
 * 真实案例（v5 16 轮堆栈）：Mekanism-1.20.1 的 CustomItemPredicate 继承 1.20.1 的
 * ItemPredicate（mojmap），重映射后在宿主 1.21.1 上解析为 obf 类 cs —— 1.21.1 的该类
 * 已 final 化：defineClass 抛 IncompatibleClassChangeError "cannot inherit from final
 * class cs"，mod 整体 FAILED_DIAGNOSED。
 *
 * 策略（Retromod 式 ASM 代理思想的降级形态）：
 *   1. 超类改写 final 类 -> java/lang.Object；
 *   2. <init> 内对原超类构造器的 invokespecial 调用改写为
 *      "弹栈全部实参 + invokespecial java/lang/Object.<init>()V"（GeneratorAdapter
 *      按描述符逐类弹栈，保持操作数栈平衡）；
 *   3. 其余 invokespecial 原超类调用保留（仅在对应执行路径触发 ICCE，装载不受影响）。
 *
 * 语义如实标注：继承链降级后，原覆写方法退化为普通方法；该分支功能在本宿主不可用，
 * 但 mod 其余部分可正常装载（NEXUS_LOADED 而非 FAILED_DIAGNOSED）。
 */
public final class FinalSuperclassBreaker {

    private FinalSuperclassBreaker() {
    }

    /**
     * 把 className 的超类从 finalSuper 改写为 java/lang/Object。
     *
     * @param className  二进制类名（点分）
     * @param bytes       管线处理后的类字节码
     * @param finalSuper  宿主 final 超类（斜杠内部名）
     * @return 改写后的字节码；不可改写返回 null（调用方保持原始失败）
     */
    public static byte[] breakSuperclass(String className, byte[] bytes, String finalSuper) {
        try {
            ClassReader reader = new ClassReader(bytes);
            // 不用 COMPUTE_FRAMES：帧重算会经 LoaderAwareClassWriter 递归加载
            // 未定义类（热修复 #28 语义），而本改写栈语义平衡、帧可保留原值。
            ClassWriter writer = new ClassWriter(0);
            String superInternal = finalSuper.replace('.', '/');

            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public void visit(int version, int access, String name, String signature,
                        String superName, String[] interfaces) {
                    String newSuper = superInternal.equals(superName)
                            ? "java/lang/Object" : superName;
                    String[] newIfaces = interfaces;
                    if (interfaces != null) {
                        java.util.List<String> kept = new java.util.ArrayList<>();
                        for (String i : interfaces) {
                            if (!superInternal.equals(i)) {
                                kept.add(i);
                            }
                        }
                        newIfaces = kept.toArray(new String[0]);
                    }
                    super.visit(version, access, name, signature, newSuper, newIfaces);
                }

                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc,
                            signature, exceptions);
                    return new GeneratorAdapter(Opcodes.ASM9, parent, access, mname, mdesc) {
                        private final boolean isCtor = "<init>".equals(mname);

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String iname,
                                String idesc, boolean isInterface) {
                            if (opcode == Opcodes.INVOKESPECIAL
                                    && superInternal.equals(owner)
                                    && isCtor && "<init>".equals(iname)) {
                                // 弹掉实参（按描述符逆序弹栈；category-2 用 pop2），
                                // 再调用 Object 构造器（receiver/this 仍在栈上）。
                                org.objectweb.asm.Type[] args =
                                        org.objectweb.asm.Type.getArgumentTypes(idesc);
                                for (int i = args.length - 1; i >= 0; i--) {
                                    if (args[i].getSize() == 2) {
                                        pop2();
                                    } else {
                                        pop();
                                    }
                                }
                                visitMethodInsn(Opcodes.INVOKESPECIAL,
                                        "java/lang/Object", "<init>", "()V", false);
                                return;
                            }
                            super.visitMethodInsn(opcode, owner, iname, idesc, isInterface);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn(
                    "FinalSuperclassBreaker: rewrite failed for " + className + ": " + t);
            return null;
        }
    }
}
