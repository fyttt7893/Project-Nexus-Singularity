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
        // V9.7 红线 4：按宿主版本返回 refmap 资源名（MixinConfig 在 JSON 无 refmap 键时
        // 以插件值为准——javap 实测 MixinConfig 初始化序）。
        // 混淆宿主：版本化 refmap 提供 init()V -> obf init 名（aT_ 等）的映射——
        // RemappingReferenceMapper.remapWithContext 对 JSON 命中值直接采用（miss 才走
        // RemapperChain.mapMethodName(null,...) 的全局歧义直通），注入点由此可解析。
        // mojmap/桩宿主：空表（链上无 IRemapper，init()V 原名直通）。
        try {
            String version = hostVersion();
            if (version != null && remapPathActive()) {
                String obfInit = TitleScreenMappings.init(version);
                if (obfInit != null) {
                    String name = "nexus-title-mojmap-" + version + ".refmap.json";
                    NexusLogger.info("TitleScreenConfigPlugin: versioned refmap for " + version
                            + " -> " + name + " (init()V -> " + obfInit + " ()V)");
                    return name;
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("TitleScreenConfigPlugin.getRefMapperConfig failed: " + t
                    + " - falling back to identity refmap");
        }
        return "nexus-title-mojmap.refmap.json";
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
        // V9.7 红线 4：混淆宿主上若 IRemapper 重映射路径已激活（remapRefMap=true +
        // RemapperChain 挂载），mojmap 目标名在 PREPARE 期被 DeclaredTarget.of 重映射
        // 为 obf 类（fof）——此时 mojmap mixin 必须放行（旧逻辑 obfTarget!=null 即 skip
        // 是真实客户端菜单缺失的直接根因：插件跳过 -> fof changed=false）。
        if (obfTarget != null) {
            boolean remapPath = remapPathActive();
            NexusLogger.info("F3 GUI mixin gate: " + mixinClassName + " target="
                    + MOJMAP_TITLESCREEN + " -> " + (remapPath
                            ? "APPLY (V9.7 IRemapper remap path: " + MOJMAP_TITLESCREEN
                                    + " -> " + obfTarget + ")"
                            : "skip (obf host, IRemapper path inactive)"));
            return remapPath;
        }
        boolean applies = hostResourceVisible(MOJMAP_RESOURCE);
        NexusLogger.info("F3 GUI mixin gate: " + mixinClassName + " target="
                + MOJMAP_TITLESCREEN + " -> " + (applies ? "APPLY" : "skip"));
        return applies;
    }

    /**
     * V9.7：IRemapper 重映射路径激活判定（remapRefMap 属性 + RemapperChain 挂载）。
     * 与 MixinSupport.boot 的 title 分片三态决策同一前置条件（单一事实源）。
     */
    private static boolean remapPathActive() {
        try {
            return "true".equalsIgnoreCase(System.getProperty("mixin.env.remapRefMap"))
                    && nexus.translate.NexusIRemapper.active() != null;
        } catch (Throwable t) {
            return false;
        }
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
            // V9.6 R5-15：异常静默会伪装成"不可见"致 mixin 静默跳过——必须留痕
            NexusLogger.warn("TitleScreenConfigPlugin.hostVersion failed: "
                    + t.getClass().getSimpleName() + " (" + t.getMessage() + ")"
                    + " - version gate falls back to null");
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
            // V9.6 R5-15：同 hostVersion——静默异常=伪装不可见，必须留痕
            NexusLogger.warn("TitleScreenConfigPlugin.obfTargetForCurrentHost failed: "
                    + t.getClass().getSimpleName() + " (" + t.getMessage() + ")"
                    + " - title mixin gate falls back to null");
            return null;
        }
    }

    /**
     * 资源对宿主加载器可见（不触发类初始化）。
     *
     * <p>R5-1（bundler 根修）：改走 {@link NexusMixinService#lookupResourceAnywhere}
     * ——现有加载器链之外，叠加 java.class.path 各 jar 的直接条目与
     * META-INF/versions/&lt;v&gt;/*.jar 内层 jar 条目查找。真实 1.21.1 bundler 宿主上
     * apn.class 只在 server jar 内层版本 jar 中，旧三层加载器查找不可见 →
     * MixinDedicatedServer_V1_21_1 门控 skip → Mixin transform changed=false →
     * DedicatedServer 永不捕获（13:09 acceptance 实证）。同 jar 同包（nexus.mixin），
     * 无循环加载风险；找不到仍返回 false（不毒化 PREPARE）。</p>
     */
    private static boolean hostResourceVisible(String resource) {
        try (java.io.InputStream in = NexusMixinService.lookupResourceAnywhere(resource)) {
            return in != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 供测试读取（零 I/O 重放）。 */
    static boolean resourceVisibleForTest(String resource) {
        return hostResourceVisible(resource);
    }
}
