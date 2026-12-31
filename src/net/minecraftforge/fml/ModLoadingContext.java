package net.minecraftforge.fml;

import nexus.runtime.BehaviorProbe;

import java.util.ArrayList;
import java.util.List;

import net.minecraftforge.fml.config.ModConfig;

/** Forge ModLoadingContext（内核 API 面，v5：registerConfig 真实记账 + 配置生命周期）。 */
public final class ModLoadingContext {

    private static final ModLoadingContext INSTANCE = new ModLoadingContext();

    /** registerConfig 记账（F3 诊断菜单可见：配置面注册数）。 */
    private static final List<ModConfig> registeredConfigs = new ArrayList<>();

    private ModLoadingContext() {
    }

    public static ModLoadingContext get() {
        return INSTANCE;
    }

    public Object getActiveContainer() {
        BehaviorProbe.record("net.minecraftforge.fml.ModLoadingContext.getActiveContainer", "getActiveContainer()");
        return BehaviorProbe.typedDefault(Object.class);
    }

    public void registerExtensionPoint(Class<? extends IExtensionPoint> point,
            java.util.function.Supplier<?> extension) {
        BehaviorProbe.record("net.minecraftforge.fml.ModLoadingContext.registerExtensionPoint", "registerExtensionPoint(Class,java.util.function.Supplier)");
    }

    /** 真实语义：注册 mod 配置（Type + spec）。内核记录 + 触发首载（真实行为）。 */
    public void registerConfig(ModConfig.Type type,
            net.minecraftforge.fml.config.IConfigSpec spec) {
        String caller = inferModId();
        registerConfig(type, spec, caller + "-" + type.name().toLowerCase() + ".toml");
    }

    public void registerConfig(ModConfig.Type type,
            net.minecraftforge.fml.config.IConfigSpec spec, String fileName) {
        ModConfig cfg = new ModConfig(type, spec, fileName);
        synchronized (registeredConfigs) {
            registeredConfigs.add(cfg);
        }
        // 真实行为：注册即触发 spec 首载（若 spec 支持）
        try {
            spec.afterReload();
        } catch (Throwable ignored) {
            // spec 自身加载失败不阻断注册（与真实 Forge 的惰性容错一致）
        }
        nexus.core.NexusLogger.info("FML registerConfig: " + fileName + " ("
                + type + ") recorded");
    }

    public List<ModConfig> getRegisteredConfigs() {
        synchronized (registeredConfigs) {
            return new ArrayList<>(registeredConfigs);
        }
    }

    /** 从调用栈推断 modid（包名末段，真实诊断用途；非二进制安全面）。 */
    private static String inferModId() {
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (StackTraceElement e : st) {
            String cn = e.getClassName();
            if (!cn.startsWith("net.minecraftforge.") && !cn.startsWith("nexus.")
                    && !cn.startsWith("java.")) {
                int dot = cn.lastIndexOf('.');
                String pkg = dot > 0 ? cn.substring(0, dot) : cn;
                int pdot = pkg.lastIndexOf('.');
                return (pdot >= 0 ? pkg.substring(pdot + 1) : pkg)
                        .replaceAll("[^a-z0-9_-]", "");
            }
        }
        return "nexus";
    }
}
