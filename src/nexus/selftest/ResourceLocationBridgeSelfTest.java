package nexus.selftest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.util.Printer;

import nexus.translate.TranslationEngine;

/**
 * R8-12 静态自验证（jei@1.21.1 残余 ITE：ResourceLocation 构造器形态桥）。
 *
 * 不启动真实宿主——合成 mojmap 形态字节码走完整 rewrite 管线（[A] 调用点重写 +
 * [B] 命名空间重映射），逐指令断言：
 *  1. 门控：宿主映射含 fromNamespaceAndPath(String,String)（1.20.5+ 私有构造器
 *     形态）→ armed；1.20.4/1.16.5 旧形态宿主 → 不 armed（零扰动面）；
 *  2. armed 宿主：`new RL("jei","thing")` / `new RL("jei:thing")` 的
 *     NEW+DUP+INVOKESPECIAL 全部消失，代之 INVOKESTATIC NxAdapters.
 *     resourceLocationOf$0 / resourceLocationParse$0（desc 已 [B] 译为宿主 obf RL）；
 *  3. armed 宿主不可桥形态（new RL(String[])）：类保持原样（保守门——INVOKESPECIAL
 *     原构造器调用仍在，无 NxAdapters 注入）；
 *  4. 旧形态宿主：构造器调用原样保留（仅 [B] obf 译名），无 NxAdapters 注入。
 *
 * 参数：<mappingsFile> <hostVersion> <expectArmed:true|false>
 * 退出码 0=PASS / 1=FAIL（逐项日志经 stdout）。
 */
public final class ResourceLocationBridgeSelfTest {

    private static final String RL = "net/minecraft/resources/ResourceLocation";
    private static final String NXA = "nexus/translate/generated/NxAdapters";

    public static void main(String[] args) throws Exception {
        if (args.length < 3 || !Files.isRegularFile(Paths.get(args[0]))) {
            System.err.println("usage: ResourceLocationBridgeSelfTest <mappings> <hostVersion> <expectArmed>");
            System.exit(2);
        }
        Path mappings = Paths.get(args[0]);
        String hostVersion = args[1];
        boolean expectArmed = Boolean.parseBoolean(args[2]);

        TranslationEngine engine = TranslationEngine.boot(mappings, hostVersion);
        if (engine == null) {
            System.out.println("SELFTEST rl-bridge: FAIL (engine boot failed)");
            System.exit(1);
        }
        int failures = 0;

        // 1) 门控判定（映射驱动：宿主 fromNamespaceAndPath 成员在位 = 1.20.5+ 形态）
        boolean armed = engine.rlCtorBridgeNeeded();
        if (armed != expectArmed) {
            failures++;
            System.out.println("GATE: FAIL (armed=" + armed + " expected=" + expectArmed + ")");
        } else {
            System.out.println("GATE: PASS (armed=" + armed + ")");
        }

        TranslationEngine.TranslationSession session = engine.newLegacySession(null);

        // 2) 可桥形态：双参 + 单参构造（NEW RL + DUP + args + INVOKESPECIAL RL.<init>）
        byte[] pair = engine.rewrite("synth/RlPair", synthRlPairClass(), session);
        List<String> opsPair = trace(pair);
        if (armed) {
            failures += expectBridged(opsPair);
        } else {
            failures += expectConstructorKept(opsPair);
        }

        // 3) 不可桥形态：new RL(String[])——保守门（类保持原样）
        byte[] arr = engine.rewrite("synth/RlArray", synthRlArrayClass(), session);
        List<String> opsArr = trace(arr);
        failures += expectConstructorKept(opsArr);

        String verdict = failures == 0 ? "PASS" : "FAIL";
        System.out.println("== RL-BRIDGE SELFTEST SUMMARY (" + hostVersion + "): "
                + verdict + " (failures=" + failures + ") ==");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ---------------- 合成 mod（mojmap 形态）字节码 ----------------

    /** `pair()` = new RL("jei","thing")；`single()` = new RL("jei:thing")。 */
    private static byte[] synthRlPairClass() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                "synth/RlPair", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "pair", "()Lnet/minecraft/resources/ResourceLocation;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, RL);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("jei");
        mv.visitLdcInsn("thing");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, RL, "<init>",
                "(Ljava/lang/String;Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(4, 0);
        mv.visitEnd();
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "single", "()Lnet/minecraft/resources/ResourceLocation;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, RL);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("jei:thing");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, RL, "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(3, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** `array()` = new RL(new String[]{"jei","thing"})——1.20.1 存在、1.21.1 缺失的形态。 */
    private static byte[] synthRlArrayClass() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                "synth/RlArray", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "array", "()Lnet/minecraft/resources/ResourceLocation;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, RL);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitLdcInsn("jei");
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitLdcInsn("thing");
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, RL, "<init>", "([Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(8, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // ---------------- 断言 ----------------

    /** armed 宿主：NEW/DUP/INVOKESPECIAL RL.<init> 全消失，两工厂适配调用在位。 */
    private static int expectBridged(List<String> ops) {
        int bad = 0;
        boolean ofBridge = false;
        boolean parseBridge = false;
        for (String op : ops) {
            if (op.startsWith("NEW ")) {
                System.out.println("BRIDGE: FAIL (unexpected NEW survived: " + op + ")");
                bad++;
            } else if (op.startsWith("INVOKESTATIC " + NXA + ".resourceLocationOf$0")) {
                ofBridge = op.contains("(Ljava/lang/String;Ljava/lang/String;)L")
                        && !op.contains(RL);
                if (!ofBridge) {
                    System.out.println("BRIDGE: FAIL (resourceLocationOf$0 desc wrong: " + op + ")");
                    bad++;
                }
            } else if (op.startsWith("INVOKESTATIC " + NXA + ".resourceLocationParse$0")) {
                parseBridge = op.contains("(Ljava/lang/String;)L") && !op.contains(RL);
                if (!parseBridge) {
                    System.out.println("BRIDGE: FAIL (resourceLocationParse$0 desc wrong: " + op + ")");
                    bad++;
                }
            } else if (op.contains(".<init>(")) {
                System.out.println("BRIDGE: FAIL (RL <init> call survived: " + op + ")");
                bad++;
            } else if (op.equals("INSN DUP")) {
                System.out.println("BRIDGE: FAIL (paired DUP survived)");
                bad++;
            }
        }
        if (!ofBridge) {
            System.out.println("BRIDGE: FAIL (resourceLocationOf$0 bridge call missing)");
            bad++;
        }
        if (!parseBridge) {
            System.out.println("BRIDGE: FAIL (resourceLocationParse$0 bridge call missing)");
            bad++;
        }
        if (bad == 0) {
            System.out.println("BRIDGE: PASS (both ctor forms rewritten to factory bridge, "
                    + "desc remapped to host obf)");
        }
        return bad;
    }

    /** 未桥（旧形态宿主或不可桥形态）：RL 构造器调用原样保留，无 NxAdapters 注入。 */
    private static int expectConstructorKept(List<String> ops) {
        int bad = 0;
        boolean ctorKept = false;
        for (String op : ops) {
            if (op.contains(NXA)) {
                System.out.println("KEPT: FAIL (unexpected NxAdapters call: " + op + ")");
                bad++;
            } else if (op.contains(".<init>(")) {
                ctorKept = true;
            }
        }
        if (!ctorKept) {
            System.out.println("KEPT: FAIL (RL <init> call missing entirely)");
            bad++;
        }
        if (bad == 0) {
            System.out.println("KEPT: PASS (RL <init> constructor call kept as-is, no bridge injected)");
        }
        return bad;
    }

    // ---------------- 指令 tracer ----------------

    private static List<String> trace(byte[] bytes) {
        List<String> ops = new ArrayList<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        if (opcode == Opcodes.NEW) {
                            ops.add("NEW " + type);
                        }
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name2,
                            String desc2, boolean isInterface) {
                        // 宿主 obf 名（akr/ahg/vk…）形态不定：按调用名 + NXA owner 过滤
                        if (owner.equals(NXA) || name2.equals("<init>")) {
                            ops.add(opcodeName(opcode) + " " + owner + "." + name2 + desc2);
                        }
                    }

                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.DUP) {
                            ops.add("INSN DUP");
                        }
                    }
                };
            }
        }, 0);
        return ops;
    }

    private static String opcodeName(int opcode) {
        return opcode >= 0 && opcode < Printer.OPCODES.length && Printer.OPCODES[opcode] != null
                ? Printer.OPCODES[opcode] : String.valueOf(opcode);
    }

    private ResourceLocationBridgeSelfTest() {
    }
}
