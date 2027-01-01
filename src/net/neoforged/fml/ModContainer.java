package net.neoforged.fml;

import java.util.ArrayList;
import java.util.List;

import net.neoforged.fml.config.ModConfig;

/**
 * NeoForge ModContainer（内核 API 面）。
 *
 * 真实 NeoForge 中 ModContainer 为公开 CLASS（spark 等以构造器参数/类型引用消费；
 * v4 曾以接口形态导致 IncompatibleClassChangeError——v5 修正为真实类形态）。
 * 内核注入：ForgeKernel 以 modId 直接构造（真实实例，非代理）。
 * v6 补全：registerConfig(Type, IConfigSpec) 真实行为（appleskin-neoforge
 * v5 16 轮 NSME 真实根因——注册配置面 + 触发首载 + 内核记账）。
 */
public class ModContainer {

    private static final List<ModConfig> REGISTERED_CONFIGS = new ArrayList<>();

    private final String modId;

    public ModContainer(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }

    public String getNamespace() {
        return modId;
    }

    /** 真实 NeoForge 面：registerConfig(Type, IConfigSpec)。注册即触发 spec 首载。 */
    public void registerConfig(ModConfig.Type type,
            net.neoforged.fml.config.IConfigSpec spec) {
        String fileName = (modId == null ? "nexus" : modId)
                + "-" + (type == null ? "common" : type.name().toLowerCase()) + ".toml";
        ModConfig cfg = new ModConfig(type, spec, fileName);
        synchronized (REGISTERED_CONFIGS) {
            REGISTERED_CONFIGS.add(cfg);
        }
        try {
            spec.afterReload();
        } catch (Throwable ignored) {
            // spec 首载失败不阻断注册（真实 NeoForge 惰性容错一致）
        }
        nexus.core.NexusLogger.info("NeoForge ModContainer.registerConfig: " + fileName
                + " (" + type + ") recorded for " + modId);
    }

    /** 真实 NeoForge 面：registerConfig(Type, IConfigSpec, String fileName)。 */
    public void registerConfig(ModConfig.Type type,
            net.neoforged.fml.config.IConfigSpec spec, String fileName) {
        ModConfig cfg = new ModConfig(type, spec, fileName);
        synchronized (REGISTERED_CONFIGS) {
            REGISTERED_CONFIGS.add(cfg);
        }
        try {
            spec.afterReload();
        } catch (Throwable ignored) {
            // 同上：惰性容错
        }
        nexus.core.NexusLogger.info("NeoForge ModContainer.registerConfig: " + fileName
                + " (" + type + ") recorded for " + modId);
    }

    /**
     * R8-6（SA-8.6）补员：registerExtensionPoint(Class&lt;T&gt;, T)。
     * 缺员证据：Mekanism-1.21.1 MekanismClient.&lt;init&gt; L12 / balm-neoforge-1.21.1
     * NeoForgeBalmConfig.initializeConfigurationScreen L9
     * invokevirtual ModContainer.registerExtensionPoint:(Ljava/lang/Class;
     * Lnet/neoforged/fml/IExtensionPoint;)V —— 实参为 IConfigScreenFactory lambda
     * （R8-6 已 interface 化并 extends IExtensionPoint）。
     * 泛型形态与真实 NeoForge 一致（&lt;T extends IExtensionPoint&gt;）：lambda 目标型
     * 经 token 类推断为 IConfigScreenFactory（非泛型签名会把目标型钉死在
     * IExtensionPoint 上，javac 报 "no abstract method"）。
     */
    public <T extends net.neoforged.fml.IExtensionPoint> void registerExtensionPoint(
            Class<T> point, T extension) {
        nexus.runtime.BehaviorProbe.record("net.neoforged.fml.ModContainer.registerExtensionPoint",
                "registerExtensionPoint(java.lang.Class,net.neoforged.fml.IExtensionPoint)");
        nexus.core.NexusLogger.info("NeoForge ModContainer.registerExtensionPoint: "
                + (point == null ? "?" : point.getSimpleName()) + " on " + modId);
    }

    /** 已注册配置面（F3 诊断菜单可见）。 */
    public static List<ModConfig> registeredConfigs() {
        synchronized (REGISTERED_CONFIGS) {
            return new ArrayList<>(REGISTERED_CONFIGS);
        }
    }

    @Override
    public String toString() {
        return "ModContainer{" + modId + "}";
    }
}
