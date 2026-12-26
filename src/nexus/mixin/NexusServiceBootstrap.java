package nexus.mixin;

import org.spongepowered.asm.service.IMixinServiceBootstrap;

/**
 * Mixin 引导服务（ServiceLoader 发现入口）。
 * 契约与上游一致（reference_src/Mixin/src/main/java/org/spongepowered/asm/service/IMixinServiceBootstrap.java）：
 * getName / getServiceClassName / bootstrap 三方法。
 * jar 内 META-INF/services/org.spongepowered.asm.service.IMixinServiceBootstrap 声明本类。
 */
public final class NexusServiceBootstrap implements IMixinServiceBootstrap {

    @Override
    public String getName() {
        return "Nexus";
    }

    @Override
    public String getServiceClassName() {
        return NexusMixinService.class.getName();
    }

    @Override
    public void bootstrap() {
        // 无需额外 classloader 预备：agent 已在系统 classpath 上
    }
}
