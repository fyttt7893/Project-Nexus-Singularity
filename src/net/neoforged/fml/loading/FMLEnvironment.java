package net.neoforged.fml.loading;

import net.neoforged.api.distmarker.Dist;

/** NeoForge FMLEnvironment（内核 API 面）：进程级环境常量。 */
public final class FMLEnvironment {

    /**
     * 物理侧。内核默认专用服务端；客户端生命周期路径由 ForgeKernel.applyDist 置为 CLIENT
     * （JDK 21 下 static final 引用字段不可反射写，走 Unsafe）。
     * 真实访问面：public static 字段 + getDist()，mod 二者皆可 getstatic/invokestatic 直读
     * （Mekanism 1.21.1：MekanismUtils / FluidUtils / MekanismRecipeType / MekanismContainerType /
     * FramedBlocksIntegration 均 getstatic 本字段，SA-5.15 核对）。
     */
    public static final Dist dist = Dist.DEDICATED_SERVER;

    /**
     * SA-5.15（SA-4.8 REQUEST #4 P1）：生产环境标志，真实语义——仅开发运行态（userdev /
     * 数据生成等非正式启动）为 false，正式启动的游戏进程（客户端或专用服务端）恒为 true。
     * 内核加载的是正式发布的 mod 工件、无 dev 运行态，故恒 true（与 Forge 侧桩
     * net.minecraftforge.fml.loading.FMLEnvironment.production 同值）。
     * 真实 mod 以 getstatic 直读（Mekanism 1.21.1：GeneralConfig / ItemDeferredRegister /
     * TileEntityTypeDeferredRegister），此前缺失 → NoSuchFieldError。
     */
    public static final boolean production = true;

    private FMLEnvironment() {
    }

    public static Dist getDist() {
        return dist;
    }
}
