package nexus.translate;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * 旧版 API 面生成器：在 mod 隔离加载器内定义 net.minecraft.world.level.material.Material。
 *
 * 44 个枚举常量名逐字提取自 1.16.5 官方 ProGuard 映射
 * （data/mappings/1.16.5_server_mappings.txt 第 51859 行起的 Material 类字段，
 * 由 scripts/fetch_mappings.py 真实下载并 SHA1 校验）。
 * 引擎只生成常量 + Enum 基础设施（name/ordinal/values/valueOf）；
 * 不编造任何标志位方法——需要 isSolid() 等真实 1.16.5 方法的调用将得到
 * 真实 NoSuchMethodError（可诊断、不掩盖）。
 */
public final class LegacySurface {

    /** 1.16.5 官方映射提取的 Material 枚举常量（顺序即映射文件顺序）。 */
    public static final String[] MATERIAL_CONSTANTS_1_16_5 = {
            "AIR", "STRUCTURAL_AIR", "PORTAL", "CLOTH_DECORATION", "PLANT",
            "WATER_PLANT", "REPLACEABLE_PLANT", "REPLACEABLE_FIREPROOF_PLANT",
            "REPLACEABLE_WATER_PLANT", "WATER", "BUBBLE_COLUMN", "LAVA", "TOP_SNOW",
            "FIRE", "DECORATION", "WEB", "BUILDABLE_GLASS", "CLAY", "DIRT", "GRASS",
            "ICE_SOLID", "SAND", "SPONGE", "SHULKER_SHELL", "WOOD", "NETHER_WOOD",
            "BAMBOO_SAPLING", "BAMBOO", "WOOL", "EXPLOSIVE", "LEAVES", "GLASS", "ICE",
            "CACTUS", "STONE", "METAL", "SNOW", "HEAVY_METAL", "BARRIER", "PISTON",
            "CORAL", "VEGETABLE", "EGG", "CAKE",
    };

    public static final String MATERIAL_INTERNAL = "net/minecraft/world/level/material/Material";

    private LegacySurface() {
    }

    /** 生成 Material 枚举字节码（V1_8，无依赖、自包含）。 */
    public static byte[] materialClassBytes() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM | Opcodes.ACC_SUPER,
                MATERIAL_INTERNAL, "Ljava/lang/Enum<Lnet/minecraft/world/level/material/Material;>;",
                "java/lang/Enum", null);
        cw.visitSource("Material.java (1.16.5 legacy surface, constants extracted from official mappings)", null);

        String[] consts = MATERIAL_CONSTANTS_1_16_5;
        for (String c : consts) {
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM,
                    c, "Lnet/minecraft/world/level/material/Material;", null, null).visitEnd();
        }
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC,
                "$VALUES", "[Lnet/minecraft/world/level/material/Material;", null, null).visitEnd();

        // <init>(String name, int ordinal) -> Enum
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>",
                "(Ljava/lang/String;I)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.ILOAD, 2);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(3, 3);
        init.visitEnd();

        // values()
        MethodVisitor values = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "values",
                "()[Lnet/minecraft/world/level/material/Material;", null, null);
        values.visitCode();
        values.visitFieldInsn(Opcodes.GETSTATIC, MATERIAL_INTERNAL, "$VALUES",
                "[Lnet/minecraft/world/level/material/Material;");
        values.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "[Lnet/minecraft/world/level/material/Material;",
                "clone", "()Ljava/lang/Object;", false);
        values.visitTypeInsn(Opcodes.CHECKCAST, "[Lnet/minecraft/world/level/material/Material;");
        values.visitInsn(Opcodes.ARETURN);
        values.visitMaxs(1, 0);
        values.visitEnd();

        // valueOf(String)
        MethodVisitor vof = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "valueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/level/material/Material;", null, null);
        vof.visitCode();
        vof.visitLdcInsn(org.objectweb.asm.Type.getObjectType(MATERIAL_INTERNAL));
        vof.visitVarInsn(Opcodes.ALOAD, 0);
        vof.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Enum", "valueOf",
                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;", false);
        vof.visitTypeInsn(Opcodes.CHECKCAST, MATERIAL_INTERNAL);
        vof.visitInsn(Opcodes.ARETURN);
        vof.visitMaxs(2, 1);
        vof.visitEnd();

        // <clinit>
        MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        for (int i = 0; i < consts.length; i++) {
            clinit.visitTypeInsn(Opcodes.NEW, MATERIAL_INTERNAL);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitLdcInsn(consts[i]);
            clinit.visitLdcInsn(i); // int 走 LDC 常量池（任意序号安全）
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, MATERIAL_INTERNAL, "<init>",
                    "(Ljava/lang/String;I)V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MATERIAL_INTERNAL, consts[i],
                    "Lnet/minecraft/world/level/material/Material;");
        }
        clinit.visitLdcInsn(consts.length);
        clinit.visitTypeInsn(Opcodes.ANEWARRAY, MATERIAL_INTERNAL);
        for (int i = 0; i < consts.length; i++) {
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitLdcInsn(i);
            clinit.visitFieldInsn(Opcodes.GETSTATIC, MATERIAL_INTERNAL, consts[i],
                    "Lnet/minecraft/world/level/material/Material;");
            clinit.visitInsn(Opcodes.AASTORE);
        }
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, MATERIAL_INTERNAL, "$VALUES",
                "[Lnet/minecraft/world/level/material/Material;");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(6, 0);
        clinit.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    static {
        // 自检：常量表必须覆盖功能验收表全部期望值（LegacyApiBridge.VERIFY_TABLE）
        for (String expect : LegacyApiBridge.VERIFY_TABLE.values()) {
            boolean found = false;
            for (String c : MATERIAL_CONSTANTS_1_16_5) {
                if (c.equals(expect)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                throw new IllegalStateException("VERIFY_TABLE 引用了常量表缺失的 Material: " + expect);
            }
        }
    }
}
