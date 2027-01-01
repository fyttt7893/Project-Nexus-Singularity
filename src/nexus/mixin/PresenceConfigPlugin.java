package nexus.mixin;

import nexus.runtime.BehaviorProbe;


import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

import nexus.core.NexusLogger;

/**
 * F7 presence 配置插件：目标类可见性门控（PREPARE 阶段容错的正确机制）。
 *
 * 问题（真实堆栈驱动）：@Mixin 的 require=0 只容忍注入点失败，不容忍
 * 目标类缺失——混淆宿主上 DedicatedServer 以 obf 短名（如 1.21.1 的 apn）
 * 存在，mojmap 类名不可解析 -> 配置 PREPARE 阶段 InvalidMixinException
 * -> MixinApplyError 粘性污染整个 transformer 会话（Sentinel 织入被连坐）。
 *
 * 修复：shouldApplyMixin 门控——目标类对 mixin 服务不可见时跳过该 mixin
 * （= "absent targets tolerated"），可见时（未混淆/共享类路径宿主）正常应用。
 * 混淆宿主侧由版本化 server Mixin（nexus-server-obf.mixins.json →
 * MixinDedicatedServer_V*，按 obf 短名直配目标；HostWeaver 已删——R1-1 #2 /
 * R1-15 #5 措辞同步）承担
 * DedicatedServer 捕获兜底。
 */
public class PresenceConfigPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {
        NexusLogger.info("PresenceConfigPlugin loaded (package=" + mixinPackage
                + "; visibility-gated presence mixins)");
    }

    @Override
    public String getRefMapperConfig() {
        BehaviorProbe.record("nexus.mixin.PresenceConfigPlugin.getRefMapperConfig", "getRefMapperConfig()");
        return BehaviorProbe.typedDefault(String.class);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        try {
            Class.forName(targetClassName, false, PresenceConfigPlugin.class.getClassLoader());
            NexusLogger.info("presence mixin " + mixinClassName + " WILL apply (target "
                    + targetClassName + " visible to mixin service)");
            return true;
        } catch (Throwable notVisible) {
            NexusLogger.info("presence mixin " + mixinClassName + " SKIPPED (target "
                    + targetClassName + " not visible to mixin service: obfuscated host "
                    + "or dedicated env — versioned server mixins (nexus-server-obf) "
                    + "remain the capture channel)");
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        BehaviorProbe.record("nexus.mixin.PresenceConfigPlugin.acceptTargets", "acceptTargets(Set,Set)");
    }

    @Override
    public List<String> getMixins() {
        BehaviorProbe.record("nexus.mixin.PresenceConfigPlugin.getMixins", "getMixins()");
        return BehaviorProbe.typedDefault(List.class);
    }

    @Override
    public void preApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {
        BehaviorProbe.record("nexus.mixin.PresenceConfigPlugin.preApply", "preApply(String,org.objectweb.asm.tree.ClassNode,String,IMixinInfo)");
    }

    @Override
    public void postApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {
        NexusLogger.result("presence mixin APPLIED: " + mixinClassName + " -> " + targetClassName);
    }
}
