package nexus.translate.nsme;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * ForgePatchMemberBridge（R9-3 / SA-9.3，#R8-6-1 承接）：Forge 补丁成员调用点的
 * 管线期桩重定向——mod 以 mojmap 形态调用的「Forge 对 vanilla 类的补丁成员」在
 * vanilla 宿主（server.jar 无 Forge 补丁）上恒 NSME，重定向到 bay 桩的 Object
 * 容忍重载（装载优先，桩语义 = BehaviorProbe 观测 + no-op 注册）。
 *
 * <p>真实事实链（全部仓库内证据，无一臆造）：
 * <ul>
 *   <li><b>mod 侧</b>（javap data/component_pool/Mekanism-1.20.1-10.4.16.80.jar，
 *       Mekanism.commonSetup bci 126/137，常量池 #1281）：
 *       {@code invokestatic net/minecraft/advancements/critereon/ItemPredicate
 *       .register:(Lnet/minecraft/resources/ResourceLocation;
 *       Ljava/util/function/Function;)V} ×2（FullCanteen + MaxedModuleContainer，
 *       R6-9 字节级定形）；</li>
 *   <li><b>成员面</b>：1.20.1 Proguard 映射 ItemPredicate 无 register 成员 → Forge
 *       补丁成员（vanilla 类上的 Forge 扩展面），宿主侧不存在；</li>
 *   <li><b>宿主侧</b>（R6-9 javap 勘验）：ItemPredicate 映射 cs@1.21.1 /
 *       ca@1.20.4 / cc@24w06a / bq@1.16.5，均 vanilla 形态（final record 或普通类，
 *       无 register）→ 预重映射后 {@code cs.register(Lakr;LFunction;)V} 运行期
 *       NoSuchMethodError（#R8-6-1：lambda 返回桥翻过 VE 层后的下一残层面）。</li>
 * </ul>
 *
 * <p><b>桥形（桩方案，按 1.20.1 形态）</b>：R6-9 已按 mod 的 1.20.1 mojmap 调用面
 * 定形 bay 桩 {@code ItemPredicate.register(RL, Function)} + {@code register(Object,
 * Function)} 双重载（dist/lib/nexus-api.jar 已含，javap 复核）；本桥把调用点 owner
 * 重写为桩名、desc 实参位收宽到 Object——INVOKESTATIC 无 receiver，实参以 Object
 * 上位型入栈恒可验证（宿主 obf RL 实例 / mojmap RL 桩实例两形态同一消解），桩内
 * BehaviorProbe.record 观测后 no-op（真实 Forge 语义即 fire-and-forget 注册）。
 *
 * <p><b>链方案否决记录</b>：NsmeBridgeConsumption 式 bay 影子（宿主 obf owner cs
 * 整类下沉）被否——影子会遮蔽宿主 cs 的其他成员解析（同舱 SRG 侧 m_XXXX 调用面），
 * 只救 register 一点、赔整类；调用点重定向零遮蔽。
 *
 * <p><b>匹配门（证据锁死，双 owner 形态）</b>：INVOKESTATIC + owner ∈
 * {mojmap 桩名, 宿主映射 obfInternal(桩名)} + name = 表内补丁成员名 + desc 形态
 * (L&lt;对象&gt;;Ljava/util/function/Function;)V。非表内成员、非 static、其他 owner
 * 的同名调用（mekanism/minecraftforge 自有 register 一律）零触碰。字节级快扫门：
 * 类内无补丁成员名字符串则零 ASM 开销直通。
 *
 * <p><b>帧安全</b>：desc 收宽不改栈形（arg 槽位数不变、INVOKESTATIC 无 receiver），
 * ClassWriter(0) 复用原 StackMapTable（R8-6 bridgeLambdaReturns 同一论证）。
 */
public final class ForgePatchMemberBridge {

    /** 补丁成员表（证据驱动逐项入表；当前唯一在案 = R6-9/R8-6-1 register）。 */
    private static final class PatchMemberDef {
        /** mod 调用面 mojmap owner（internal 形态）= 重定向目标桩 owner。 */
        final String mojmapOwner;
        /** mojmap owner（dots 形态，宿主映射查询键）。 */
        final String mojmapOwnerDots;
        /** 补丁成员名。 */
        final String member;
        /** 桩侧 Object 容忍描述符（与桩实存重载逐字一致，防解析期 NSME）。 */
        final String tolerantDesc;
        /** desc 形态校验：实参个数 + 尾实参描述符（除首实参收宽外的全等匹配）。 */
        final int argc;
        final String tailArgsDesc;

        PatchMemberDef(String mojmapOwner, String member, String tolerantDesc,
                int argc, String tailArgsDesc) {
            this.mojmapOwner = mojmapOwner;
            this.mojmapOwnerDots = mojmapOwner.replace('/', '.');
            this.member = member;
            this.tolerantDesc = tolerantDesc;
            this.argc = argc;
            this.tailArgsDesc = tailArgsDesc;
        }
    }

    /**
     * 唯一在案条目：ItemPredicate.register(RL, Function)（R6-9 javap；Mekanism-1.20.1
     * commonSetup ×2）。扩展面：新证据条目按同构造入表（成员 + 实参形态 + 桩重载三重对齐）。
     */
    private static final PatchMemberDef[] PATCH_MEMBERS = {
        new PatchMemberDef(
                "net/minecraft/advancements/critereon/ItemPredicate",
                "register",
                "(Ljava/lang/Object;Ljava/util/function/Function;)V",
                2, "Ljava/util/function/Function;"),
    };

    private ForgePatchMemberBridge() {
    }

    /** 宿主 obf owner 解析（懒缓存 per 引擎实例形态；无映射 = null 只走 mojmap 形态）。 */
    private static String hostObfOwner(TranslationEngine engine, PatchMemberDef def) {
        if (engine == null) {
            return null;
        }
        try {
            return engine.hostMappings() == null ? null
                    : engine.hostMappings().obfInternal(def.mojmapOwnerDots);
        } catch (Throwable t) {
            return null; // 映射面异常：保守降级 mojmap 形态门
        }
    }

    /** desc 形态匹配：(L<any-ref>;{tailArgsDesc}...;)V 且实参个数一致、首实参为引用型。 */
    private static boolean descShapeMatches(PatchMemberDef def, String desc) {
        if (desc == null || !desc.endsWith(")V") || desc.length() < 5) {
            return false;
        }
        String args = desc.substring(1, desc.length() - 2); // 去 "(" 与 ")V"
        // 逐实参切分：L...; / [L...; / [prim / prim（'L' 仅在实参起点开启类型——
        // "ResourceLocation" 等类名内嵌大写字母不能误计嵌套，char 级 depth 计数教训）。
        java.util.List<String> parts = new java.util.ArrayList<>(def.argc);
        int i = 0;
        while (i < args.length()) {
            char c = args.charAt(i);
            if (parts.size() >= def.argc) {
                return false; // 实参个数超表
            }
            if (c == 'L') {
                int semi = args.indexOf(';', i);
                if (semi < 0) {
                    return false;
                }
                parts.add(args.substring(i, semi + 1));
                i = semi + 1;
            } else if (c == '[') {
                int j = i;
                while (j < args.length() && args.charAt(j) == '[') {
                    j++;
                }
                if (j < args.length() && args.charAt(j) == 'L') {
                    int semi = args.indexOf(';', j);
                    if (semi < 0) {
                        return false;
                    }
                    parts.add(args.substring(i, semi + 1));
                    i = semi + 1;
                } else {
                    if (j >= args.length()) {
                        return false;
                    }
                    parts.add(args.substring(i, j + 1)); // [I / [[J 等原语数组
                    i = j + 1;
                }
            } else {
                parts.add(String.valueOf(c));
                i++;
            }
        }
        if (parts.size() != def.argc) {
            return false;
        }
        // 首实参：任意对象/数组引用型（收宽面）；其余实参与表尾逐字一致。
        if (!parts.get(0).startsWith("L") && !parts.get(0).startsWith("[")) {
            return false;
        }
        for (int k = 1; k < def.argc; k++) {
            if (!def.tailArgsDesc.equals(parts.get(k))) {
                return false;
            }
        }
        return true;
    }

    /** owner 双形态判定：mod mojmap 形态或 SRG 预重映射后的宿主 obf 形态。 */
    private static boolean ownerMatches(TranslationEngine engine, PatchMemberDef def,
            String obfOwner, String owner) {
        if (def.mojmapOwner.equals(owner)) {
            return true;
        }
        return obfOwner != null && obfOwner.equals(owner);
    }

    /**
     * 管线期重写：命中表内补丁成员调用（INVOKESTATIC）→ 桩 owner + Object 容忍 desc。
     *
     * @return 重写后字节；无命中返回 null（调用方保持原字节，零行为变化）。
     */
    public static byte[] rewrite(String className, byte[] bytes, TranslationEngine engine) {
        if (bytes == null) {
            return null;
        }
        // 字节级快扫门：类内无任一补丁成员名字符串 = 无调用面（省 ASM 全遍历）。
        boolean gate = false;
        String hitMember = null;
        for (PatchMemberDef def : PATCH_MEMBERS) {
            if (indexOfAscii(bytes, def.member)) {
                gate = true;
                hitMember = def.member;
                break;
            }
        }
        if (!gate) {
            return null;
        }
        final String probeMember = hitMember;
        try {
            // 宿主 obf owner（一次解析，跨条目共享无必要——条目独立映射查询）。
            String[] obfOwners = new String[PATCH_MEMBERS.length];
            for (int i = 0; i < PATCH_MEMBERS.length; i++) {
                obfOwners[i] = hostObfOwner(engine, PATCH_MEMBERS[i]);
            }
            ClassReader reader = new ClassReader(bytes);
            // 帧/栈形不变（desc 收宽不改槽位布局）——ClassWriter(0) 复用原 StackMapTable
            // （R8-6 bridgeLambdaReturns 同论证；COMPUTE_FRAMES 有递归定义风险，v6 教训）。
            ClassWriter writer = new ClassWriter(0);
            final boolean[] touched = {false};
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String mname, String mdesc,
                        String signature, String[] exceptions) {
                    MethodVisitor parent = super.visitMethod(access, mname, mdesc,
                            signature, exceptions);
                    return new MethodVisitor(Opcodes.ASM9, parent) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String iname,
                                String idesc, boolean isInterface) {
                            if (opcode == Opcodes.INVOKESTATIC && iname != null) {
                                for (int i = 0; i < PATCH_MEMBERS.length; i++) {
                                    PatchMemberDef def = PATCH_MEMBERS[i];
                                    if (def.member.equals(iname)
                                            && ownerMatches(engine, def, obfOwners[i], owner)
                                            && descShapeMatches(def, idesc)) {
                                        super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                                def.mojmapOwner, def.member,
                                                def.tolerantDesc, false);
                                        touched[0] = true;
                                        NexusLogger.result("FORGE-PATCH-MEMBER-BRIDGE: "
                                                + className + " " + owner + "." + iname
                                                + idesc + " -> " + def.mojmapOwner + "."
                                                + def.member + def.tolerantDesc
                                                + " (vanilla host lacks Forge patch member;"
                                                + " stub observed via BehaviorProbe; R9-3"
                                                + " #R8-6-1)");
                                        return;
                                    }
                                }
                            }
                            super.visitMethodInsn(opcode, owner, iname, idesc, isInterface);
                        }
                    };
                }
            }, 0);
            return touched[0] ? writer.toByteArray() : null;
        } catch (Throwable t) {
            NexusLogger.warn("ForgePatchMemberBridge: rewrite skipped for " + className
                    + " (probe gate hit '" + probeMember + "'): " + t);
            return null; // 失败保持原字节（现状 NSME 可诊断，不引入新失败面）
        }
    }

    /** 类字节内 ASCII 名快速扫描（类/成员名恒 ASCII，含常量池 UTF8 字节段）。 */
    private static boolean indexOfAscii(byte[] bytes, String needle) {
        byte[] pat = needle.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i <= bytes.length - pat.length; i++) {
            for (int j = 0; j < pat.length; j++) {
                if (bytes[i + j] != pat[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** 自检（无宿主映射语境；返回 PASS/FAIL 摘要）。 */
    public static String selfTest() {
        boolean shapeA = descShapeMatches(PATCH_MEMBERS[0],
                "(Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Function;)V");
        boolean shapeB = descShapeMatches(PATCH_MEMBERS[0],
                "(Lakr;Ljava/util/function/Function;)V");
        boolean shapeC = descShapeMatches(PATCH_MEMBERS[0],
                "(Ljava/util/function/Function;)V");
        boolean shapeD = descShapeMatches(PATCH_MEMBERS[0],
                "(Lakr;Ljava/util/function/Supplier;)V");
        boolean shapeE = descShapeMatches(PATCH_MEMBERS[0],
                "(Lakr;Ljava/util/function/Function;)Ljava/lang/String;");
        boolean shapeF = descShapeMatches(PATCH_MEMBERS[0], "(I)V");
        boolean ownerA = ownerMatches(null, PATCH_MEMBERS[0], null,
                "net/minecraft/advancements/critereon/ItemPredicate");
        boolean ownerB = ownerMatches(null, PATCH_MEMBERS[0], "cs", "cs");
        boolean ownerC = ownerMatches(null, PATCH_MEMBERS[0], "cs", "ca");
        boolean ownerD = ownerMatches(null, PATCH_MEMBERS[0], null, "cs");
        boolean ok = shapeA && shapeB && !shapeC && !shapeD && !shapeE && !shapeF
                && ownerA && ownerB && !ownerC && !ownerD;
        return "ForgePatchMemberBridge self-test: " + (ok ? "PASS" : "FAIL")
                + " (descShape=" + shapeA + "/" + shapeB + "/" + !shapeC + "/" + !shapeD
                + "/" + !shapeE + "/" + !shapeF + "; owner=" + ownerA + "/" + ownerB
                + "/" + !ownerC + "/" + !ownerD + ")";
    }
}
