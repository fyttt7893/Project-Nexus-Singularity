package nexus.mixin.server;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * F7 presence mixin（专用服务端侧被动确认）。
 *
 * 注入点：net.minecraft.server.dedicated.DedicatedServer 的 &lt;init&gt; RETURN
 * 与 main（旧版本 1.6.4-1.12 的 DedicatedServer 存在 static main 入口）。
 * 任一命中即触发 {@link nexus.load.SideDetector#noteServerLoaded}。
 *
 * 容错语义（nexus-presence.mixins.json defaultRequire=0）：
 *  - 现代宿主无 main 方法：该注入点静默不适用
 *  - 混淆宿主（DedicatedServer 为 obf 短名）：目标类不匹配 -> 静默不适用
 *  - 客户端进程：DedicatedServer 永不加载 -> 静默不适用
 *  - 版本化 server Mixin（nexus-server-obf.mixins.json 按 obf 短名直配目标）为运行时兜底通道
 */
@Mixin(targets = "net.minecraft.server.dedicated.DedicatedServer", remap = false)
public abstract class MixinDedicatedServerPresence {

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void nexus$noteServerPresence(CallbackInfo ci) {
        nexus.load.SideDetector.noteServerLoaded(
                "net.minecraft.server.dedicated.DedicatedServer.<init>");
    }

    /** 旧版本（1.6.4-1.12）专用服务端 static main 入口（现代版本无此方法：require=0 容忍）。 */
    @Inject(method = "main", at = @At("HEAD"), remap = false, require = 0)
    private static void nexus$noteServerMain(CallbackInfo ci) {
        nexus.load.SideDetector.noteServerLoaded(
                "net.minecraft.server.dedicated.DedicatedServer.main");
    }
}
