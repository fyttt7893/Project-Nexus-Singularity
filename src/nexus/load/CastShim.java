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
     * R8-6 lambda 返回桥（SA-8.6）：lambda$* 实现方法的 areturn 前置
     * checkcast &lt;方法声明返回型&gt; —— 跨版本返回型适配的主动管线补丁。
     *
     * 真实案例（v8/v9 B 簇，16 轮在案）：
     *  - Mekanism-1.20.1 `lambda$commonSetup$4(JsonObject)Lcs;`：FullCanteenItemPredicate
     *    （超类链被 FinalSuperclassBreaker 因宿主 final 化 ItemPredicate 降级为 Object）
     *    areturn 到 `cs` → "Bad return type"；
     *  - TConstruct-1.16.5 `lambda$missingFluids$2(String)Lepd/eim;`：ForgeFlowingFluid
     *    （parent-first 内核桩，mojmap 桩链）areturn 到宿主 obf `epd/eim`（命名空间分裂）。
     *
     * 关键接线事实：该 VerifyError 家族发生在 Class.forName 链接期（ForgeKernel.loadMod
     * L137），defineClass 期不验证 —— 下方 apply() 的 define 失败重试钩子对延迟验证
     * 永不触发；故必须在管线期（define 之前）主动补桥。
     *
     * 语义（与 apply() 同一降级哲学）：对已合法代码恒为无操作（栈顶值必为声明返回型的
     * 实例，checkcast 免费通过）；跨版本断链时装载通过、该执行路径降级为真实
     * ClassCastException（NEXUS_LOADED 而非 FAILED_DIAGNOSED）。
     *
     * 触发面（证据约束）：javac/ecj 合成的 lambda 实现方法（ACC_SYNTHETIC + 名字前缀
     * lambda$），声明返回型为对象类型且属跨版本命名空间（宿主 obf 短名 / net.minecraft
     * mojmap 面 / 平台 API 面）。
     *
     * @return 补丁后字节码；无需补桥（无候选方法）返回 null，调用方保持原字节。
     */
    public static byte[] bridgeLambdaReturns(String className, byte[] bytes) {
        try {
            ClassReader scan = new ClassReader(bytes);
            final boolean[] candidate = {false};
            scan.accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    if (isLambdaBridgeTarget(mname, mdesc, access)) {
                        candidate[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
            if (!candidate[0]) {
                return null;
            }
            ClassReader reader = new ClassReader(bytes);
            // 不用 COMPUTE_FRAMES：帧重算经 getCommonSuperClass 有递归定义风险（v6 教训）；
            // checkcast 弹 1 压 1 引用，栈形不变，原 StackMapTable 复用合法（ASM 写出时
            // 自动重算帧偏移）。
            ClassWriter writer = new ClassWriter(0);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc,
                            signature, exceptions);
                    if (!isLambdaBridgeTarget(mname, mdesc, access)) {
                        return parent;
                    }
                    final String declaredReturn = org.objectweb.asm.Type
                            .getReturnType(mdesc).getInternalName();
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitInsn(int opcode) {
                            if (opcode == Opcodes.ARETURN) {
                                visitTypeInsn(Opcodes.CHECKCAST, declaredReturn);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn("CastShim: lambda return bridge skipped for "
                    + className + ": " + t);
            return null; // 补桥失败保持原字节（现状行为，不引入新失败面）
        }
    }

    /** 候选判定：合成 lambda$ 方法 + 对象返回型 + 跨版本命名空间面。 */
    private static boolean isLambdaBridgeTarget(String mname, String mdesc, int access) {
        if (mname == null || mdesc == null || !mname.startsWith("lambda$")) {
            return false;
        }
        if ((access & Opcodes.ACC_SYNTHETIC) == 0) {
            return false;
        }
        org.objectweb.asm.Type ret = org.objectweb.asm.Type.getReturnType(mdesc);
        if (ret.getSort() != org.objectweb.asm.Type.OBJECT) {
            return false;
        }
        String internal = ret.getInternalName();
        if ("java/lang/Object".equals(internal)) {
            return false; // Object 返回型 areturn 恒合法
        }
        // 宿主 obf 短名（cs/epd/eim/ca/cc，无包）或 mojmap/平台命名空间——跨版本面
        return internal.indexOf('/') < 0
                || internal.startsWith("net/minecraft/")
                || internal.startsWith("net/neoforged/")
                || internal.startsWith("net/minecraftforge/");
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
