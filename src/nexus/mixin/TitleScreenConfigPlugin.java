package nexus.mixin;

import java.util.Set;

import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import nexus.core.NexusLogger;

/**
 * V9.5 F3 GUI 配置插件：TitleScreen 系 mixin 的宿主可见性门控。
 *
 * <p>背景（14:10 真实崩溃复盘）：手写 ASM（COMPUTE_FRAMES 重算全部帧表，而
 * getCommonSuperClass 在混淆宿主上退化为 Object）曾把 {@code fof.c(Lfim;)V}
 * 的帧推成 {@code Object}，导致 {@code VerifyError: Bad type on operand stack}。
 * V9.5 起全部回归 SpongePowered Mixin；本插件按「目标类对 mixin 服务可见性」
 * 选择唯一生效的 mixin：</p>
 *
 * <ul>
 *   <li>混淆宿主（检测到 {@code <version>.target} 映射且该 obf 类在宿主加载器
 *       可见）：仅启用对应版本的 {@code titlescreen.MixinTitleScreen_*}。</li>
 *   <li>mojmap/桩宿主（mojmap TitleScreen 类可见）：仅启用
 *       {@code client.MixinTitleScreen}。</li>
 *   <li>两者都不可见：全部跳过（绝不 PREPARE 失败毒化 transformer 会话）。</li>
 * </ul>
 */
public class TitleScreenConfigPlugin implements IMixinConfigPlugin {

    private static final String MOJMAP_TITLESCREEN =
            "net.minecraft.client.gui.screens.TitleScreen";
    private static final String MOJMAP_RESOURCE =
            "net/minecraft/client/gui/screens/TitleScreen.class";

    @Override
    public void onLoad(String mixinPackage) {
        NexusLogger.info("TitleScreenConfigPlugin loaded (package=" + mixinPackage
                + "; host-visibility-gated F3 GUI mixins)");
    }

    @Override
    public String getRefMapperConfig() {
        nexus.runtime.BehaviorProbe.record("nexus.mixin.TitleScreenConfigPlugin.getRefMapperConfig",
                "getRefMapperConfig()");
        return nexus.runtime.BehaviorProbe.typedDefault(String.class);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        nexus.runtime.BehaviorProbe.record("nexus.mixin.TitleScreenConfigPlugin.acceptTargets",
                "acceptTargets(Set,Set)");
        // 默认语义：接受其他配置声明的目标（不合并、不拒绝）
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // V9.5：版本化 DedicatedServer mixin（server.dedicated.MixinDedicatedServer_*）
        // 与 TitleScreen 系同构门控——仅当前宿主版本的 obf 目标类可见时应用。
        if (mixinClassName != null && mixinClassName.contains(".dedicated.MixinDedicatedServer_")) {
            String dsVersion = hostVersion();
            String dsTarget = dsVersion == null ? null
                    : nexus.mixin.DedicatedServerMappings.target(dsVersion);
            boolean applies = targetClassName != null
                    && targetClassName.equals(dsTarget)
                    && hostResourceVisible(dsTarget.replace('.', '/') + ".class");
            NexusLogger.info("Mixin gate: " + mixinClassName + " target="
                    + targetClassName + " -> " + (applies ? "APPLY" : "skip"));
            return applies;
        }
        if (mixinClassName == null || !mixinClassName.contains("MixinTitleScreen")) {
            return true; // Sentinel 等非 F3 GUI mixin 一律放行
        }
        String obfTarget = obfTargetForCurrentHost();
        boolean versioned = mixinClassName.contains(".titlescreen.MixinTitleScreen_");
        if (versioned) {
            boolean applies = targetClassName != null && targetClassName.equals(obfTarget)
                    && hostResourceVisible(targetClassName.replace('.', '/') + ".class");
            NexusLogger.info("F3 GUI mixin gate: " + mixinClassName + " target="
                    + targetClassName + " -> " + (applies ? "APPLY" : "skip"));
            return applies;
        }
        // mojmap 版本：仅当 mojmap 类可见且无混淆映射生效时应用
        boolean applies = obfTarget == null && hostResourceVisible(MOJMAP_RESOURCE);
        NexusLogger.info("F3 GUI mixin gate: " + mixinClassName + " target="
                + MOJMAP_TITLESCREEN + " -> " + (applies ? "APPLY" : "skip"));
        return applies;
    }

    @Override
    public void preApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {
        nexus.runtime.BehaviorProbe.record("nexus.mixin.TitleScreenConfigPlugin.preApply",
                "preApply(String,ClassNode,String,IMixinInfo)");
        NexusLogger.info("F3 GUI mixin applying: " + mixinClassName + " -> " + targetClassName);
    }

    @Override
    public void postApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {
        nexus.runtime.BehaviorProbe.record("nexus.mixin.TitleScreenConfigPlugin.postApply",
                "postApply(String,ClassNode,String,IMixinInfo)");
        NexusLogger.info("F3 GUI mixin applied: " + mixinClassName + " -> " + targetClassName);
    }

    /** 当前宿主版本（显式属性优先，回退 VersionDetector）。 */
    private static String hostVersion() {
        try {
            String version = System.getProperty("nexus.baseGameVersion");
            if (version == null || version.isEmpty()) {
                version = nexus.core.VersionDetector.detect();
            }
            return (version == null || version.isEmpty() || "unresolved".equals(version))
                    ? null : version;
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== 宿主可见性 ====================

    /** 当前宿主版本对应的 obf TitleScreen 类名（无映射返回 null）。 */
    private static String obfTargetForCurrentHost() {
        try {
            String version = hostVersion();
            if (version == null) {
                return null;
            }
            String target = TitleScreenMappings.target(version);
            return target != null && hostResourceVisible(target.replace('.', '/') + ".class")
                    ? target : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 资源对宿主加载器可见（不触发类初始化）。 */
    private static boolean hostResourceVisible(String resource) {
        ClassLoader cl = TitleScreenConfigPlugin.class.getClassLoader();
        if (cl != null && cl.getResource(resource) != null) {
            return true;
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx.getResource(resource) != null) {
            return true;
        }
        ClassLoader sys = ClassLoader.getSystemClassLoader();
        return sys != null && sys.getResource(resource) != null;
    }

    /** 供测试读取（零 I/O 重放）。 */
    static boolean resourceVisibleForTest(String resource) {
        return hostResourceVisible(resource);
    }
}
