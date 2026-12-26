package nexus.verifier;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Material;

import nexus.api.NexusContext;
import nexus.api.NexusMod;

/**
 * nexus-verifier：跨版本功能转换的真实验收载体（用户验收场景的端到端实现）。
 *
 * 本类以 1.16.5 mojmap API 签名编译（defaultBlockState/getMaterial/Material 枚举），
 * 在 1.20.4+（Material 类与 getMaterial() 均已移除）的宿主服务端 JVM 中加载：
 *   Blocks.STONE             -> 宿主真实方块（引擎 NamespaceRemapper 重映射）
 *   block.defaultBlockState() -> 宿主真实方法调用（重映射）
 *   state.getMaterial()      -> 已移除旧 API：被 CallSiteRewriter 拦截，
 *                               ASM 生成的 NxAdapters 适配器执行
 *                               宿主 BlockState 属性分析 -> 语义表 ->
 *                               1.16.5 Material 常量（符合旧版逻辑的正确返回值）
 *
 * 任何一块翻译失败 = 该块真实异常（无掩盖）；全部 OK = 用户验收标准达成。
 */
public final class NexusVerifierMod implements NexusMod {

    @Override
    public String onNexusLoad(NexusContext context) {
        return verify();
    }

    /** 逐块真实执行翻译链并返回结果（控制台 nexus-verify 命令同一入口）。 */
    public static String verify() {
        StringBuilder sb = new StringBuilder();
        sb.append("host=").append(hostInfo()).append('\n');
        check(sb, "stone", Blocks.STONE, Material.STONE);
        check(sb, "dirt", Blocks.DIRT, Material.DIRT);
        check(sb, "sand", Blocks.SAND, Material.SAND);
        check(sb, "glass", Blocks.GLASS, Material.GLASS);
        check(sb, "white_wool", Blocks.WHITE_WOOL, Material.WOOL);
        check(sb, "oak_leaves", Blocks.OAK_LEAVES, Material.LEAVES);
        check(sb, "oak_log", Blocks.OAK_LOG, Material.WOOD);
        check(sb, "oak_planks", Blocks.OAK_PLANKS, Material.WOOD);
        check(sb, "water", Blocks.WATER, Material.WATER);
        check(sb, "lava", Blocks.LAVA, Material.LAVA);
        check(sb, "ice", Blocks.ICE, Material.ICE);
        return sb.toString();
    }

    private static void check(StringBuilder sb, String name, Block block, Material expected) {
        try {
            BlockState state = block.defaultBlockState(); // 宿主真实调用（重映射）
            Material actual = state.getMaterial();       // 已移除旧 API（引擎翻译）
            boolean ok = actual == expected;             // 同一隔离加载器内枚举常量恒等
            sb.append(name).append(": getMaterial() -> ").append(actual)
                    .append(" expected ").append(expected)
                    .append(ok ? " [ OK]" : " [ MISMATCH]").append('\n');
        } catch (Throwable t) {
            sb.append(name).append(": TRANSLATION FAILED -> ")
                    .append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');
        }
    }

    private static String hostInfo() {
        return "java=" + System.getProperty("java.version")
                + " (NexusTranslationEngine active)";
    }
}
