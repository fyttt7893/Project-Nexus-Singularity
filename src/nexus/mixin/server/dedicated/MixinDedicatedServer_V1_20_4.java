package nexus.mixin.server.dedicated;

import nexus.hooks.NexusHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * V9.5：1.20.4 混淆宿主 DedicatedServer（ama）构造器捕获，取代
 * HostWeaver.DedicatedServerHook 的手写 ASM 注入（HostWeaver 已删——R1-1 红线 1：MC 类只允许 Mixin；R1-15 #5 措辞同步）。
 * 注入点 @At("RETURN")——构造器完成时 this 已完全初始化，验证器安全。
 */
@Mixin(targets = "ama", remap = false)
public abstract class MixinDedicatedServer_V1_20_4 {

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void nexus$captureServer(CallbackInfo ci) {
        NexusHooks.onDedicatedServerCtor(this);
        nexus.load.SideDetector.noteServerLoaded(
                "MixinDedicatedServer_V1_20_4.<init>");
    }
}
