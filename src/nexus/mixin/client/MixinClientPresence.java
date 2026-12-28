package nexus.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * F7 presence mixin（客户端侧被动确认）。
 *
 * 注入点：net.minecraft.client.Minecraft.&lt;init&gt; RETURN。
 * 类加载构造时即触发 {@link nexus.load.SideDetector#noteClientLoaded}——
 * 双端检测的最强证据（宿主真实构造了客户端实例）。
 *
 * 容错语义（nexus-presence.mixins.json defaultRequire=0）：
 *  - 混淆宿主（类名 obf 短名）：目标类不匹配 -> 静默不适用，绝无崩溃
 *  - dedicated 服务端：目标类永不加载 -> 静默不适用
 *  - 任何注入失败：按 require=0 容忍，其余检测通道（启动参数/HostWeaver）兜底
 */
@Mixin(targets = "net.minecraft.client.Minecraft", remap = false)
public abstract class MixinClientPresence {

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void nexus$noteClientPresence(CallbackInfo ci) {
        nexus.load.SideDetector.noteClientLoaded("net.minecraft.client.Minecraft.<init>");
    }
}
