package nexus.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import nexus.core.NexusLogger;
import nexus.core.Sentinel;

/**
 * Sentinel 织入：nexus.mixins.json 引用本类。
 * 目标是我们自己的 nexus.core.Sentinel（不触碰任何 Minecraft 类，
 * 满足「零修改原版 + 运行时注入」的架构铁律）。
 *
 * 注解均为 Mixin 真实 API（reference_src/Mixin/src/main/java/org/spongepowered/asm/mixin/）：
 *   Mixin / Inject / At / CallbackInfo
 */
@Mixin(Sentinel.class)
public abstract class SentinelMixin {

    @Inject(method = "beat", at = @At("HEAD"))
    private void nexus$onBeat(CallbackInfo ci) {
        // 注入成功即证明：ServiceLoader 引导 -> NexusMixinService -> IMixinTransformer
        // -> MixinApplicatorStandard.apply -> @Inject 织入 的完整链路在宿主 JVM 真实可用
        NexusLogger.info(Sentinel.INJECTED_MARKER + ": runtime Mixin injection verified (MixinPipeline OK)");
    }
}
