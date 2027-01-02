package nexus.mixin.client.titlescreen;

import nexus.hooks.NexusHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * V9.5 F3 GUI：1.20.4 混淆宿主 TitleScreen（fdg.aN_()）的 Mixin 注入。
 *
 * <p>回归 Mixin 的原因（14:10 真实崩溃）：手写 ASM 以 COMPUTE_FRAMES 重算整个类
 * 的 StackMapTable，而 getCommonSuperClass 在混淆宿主上退化为 java/lang/Object，
 * 产生了 {@code VerifyError: Bad type on operand stack}。Mixin 的应用器
 * （MixinApplicatorStandard + MixinClassWriter）持有完整目标类信息，帧计算正确，
 * 这也是 Fabric 生态在混淆生产环境的既有验证路径。</p>
 *
 * <p>本 mixin 由 TitleScreenConfigPlugin 按宿主可见性门控：仅当检测到的宿主版本
 * 对应 fdg 且该类在宿主加载器可见时应用。按钮创建由 TitleScreenHook
 * 反射完成（混淆名来自 nexus/obf/titlescreen.properties）。</p>
 */
@Mixin(targets = "fdg", remap = false)
public abstract class MixinTitleScreen_V1_20_4 {

    @Inject(method = "aN_()V", at = @At("TAIL"), remap = false)
    private void nexus$onInit(CallbackInfo ci) {
        // V9.7 红线 1（真实截图+特征日志双重验证）：打印本处理器的运行时证据，
        // 确认注入确实执行在混淆宿主 fdg 上（而非仅凭配置推断）。
        System.out.println("[NEXUS-TITLE-MIXIN] " + this.getClass().getName()
                + " init TAIL reached (mixin=" + "MixinTitleScreen_V1_20_4" + ")");
        NexusHooks.onTitleScreenInit(this);
    }
}
