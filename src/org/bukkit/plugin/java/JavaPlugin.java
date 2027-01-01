package org.bukkit.plugin.java;

import nexus.runtime.BehaviorProbe;

import java.io.File;
import java.io.InputStream;
import java.util.List;

import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginBase;
import org.bukkit.plugin.PluginDescriptionFile;

/**
 * Java 插件基类（插件主类直接继承；由 NexusLoader BukkitKernel 构造与驱动）。
 */
public abstract class JavaPlugin extends PluginBase {

    protected JavaPlugin() {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.<init>", "<init>()");
        // V9.5-R2：消费构造期 pending description（BukkitKernel 在 newInstance 前
        // 注入）——插件构造器内 getDescription() 不再返回 null（Slimefun 根因）。
        org.bukkit.plugin.PluginDescriptionFile pending =
                org.bukkit.plugin.PluginBase.PENDING_DESCRIPTION.get();
        if (pending != null) {
            init(pending);
            org.bukkit.plugin.PluginBase.PENDING_DESCRIPTION.remove();
        }
    }

    /** V9.5-R2：Slimefun UpdaterService 真实调用面。 */
    public java.io.File getFile() {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.getFile", "getFile()");
        return new java.io.File(getDataFolder().getParentFile(),
                (getDescription() == null ? "plugin" : getDescription().getName()) + ".jar");
    }

    /**
     * R8-10：真实 Bukkit 面——JavaPlugin.getClassLoader()（真实签名 protected final，
     * 返回持有本插件的 ClassLoader）。Slimefun.java:227 构造器尾部 MockBukkit 探测
     * {@code getClassLoader().getClass().getPackageName().startsWith("org.mockbukkit...")}
     * 真实调用——R01-R16 全 16 轮 {@code NSME Slimefun.getClassLoader()} ITE 根因
     * （BukkitKernel.loadPlugin:109 newInstance 链终点）。Nexus 语义：装载本插件
     * 主类的舱加载器（nexus-probe 舱 = 真实 PluginClassLoader 对位）。
     */
    protected final ClassLoader getClassLoader() {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.getClassLoader", "getClassLoader()");
        return getClass().getClassLoader();
    }

    public static JavaPlugin getPlugin(Class<? extends JavaPlugin> clazz) {
        return org.bukkit.Bukkit.getServer().getPluginManager().getPlugin(clazz);
    }

    /** R7-12：真实 Bukkit 面——按类反查所属插件（static；bukkit_gap_report.md
     *  §4-24，AbstractVaultPermission "getProvidingPlugin(getClass())" 引用面）。
     *  查找序：声明链上行（本类/外围类为插件主类）→ 类装载器同舱匹配
     *  （真实 Bukkit 的 PluginClassLoader 语义近似——同一插件舱装载即同插件）；
     *  均未命中返 null（未绑定 Server / 无登记时无所属可报）。 */
    public static JavaPlugin getProvidingPlugin(Class<?> clazz) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin",
                "getProvidingPlugin(" + (clazz == null ? "null" : clazz.getName()) + ")");
        if (clazz == null) {
            throw new IllegalArgumentException("getProvidingPlugin: clazz cannot be null");
        }
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getEnclosingClass()) {
            if (JavaPlugin.class.isAssignableFrom(c)) {
                try {
                    JavaPlugin p = getPlugin(c.asSubclass(JavaPlugin.class));
                    if (p != null) {
                        return p;
                    }
                } catch (Throwable unbound) {
                    break; // Server 未绑定：登记表不可查（兜底路径同样无从查）
                }
            }
        }
        try {
            ClassLoader loader = clazz.getClassLoader();
            if (loader != null) {
                for (org.bukkit.plugin.Plugin p
                        : org.bukkit.Bukkit.getServer().getPluginManager().getPlugins()) {
                    if (p instanceof JavaPlugin && p.getClass().getClassLoader() == loader) {
                        return (JavaPlugin) p;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 未绑定 Server：无插件登记面
        }
        return null;
    }

    @Override
    public void saveResource(String resourcePath, boolean replace) {
        if (resourcePath == null || resourcePath.isEmpty()) {
            throw new IllegalArgumentException("ResourcePath cannot be null or empty");
        }
        File out = new File(getDataFolder(), resourcePath);
        if (out.exists() && !replace) {
            return;
        }
        InputStream in = getResource(resourcePath);
        if (in == null) {
            getLogger().warning("Embedded resource '" + resourcePath + "' not found");
            return;
        }
        getDataFolder().mkdirs();
        try (java.io.OutputStream os = new java.io.FileOutputStream(out)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
        } catch (Exception e) {
            getLogger().warning("saveResource failed: " + e);
        }
    }

    @Override
    public boolean isNaggable() {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.isNaggable", "isNaggable()");
        return true;
    }

    @Override
    public void setNaggable(boolean canNag) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.setNaggable", "setNaggable(boolean)");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPlugin.onTabComplete", "onTabComplete(CommandSender,Command,String,String[])");
        return null;
    }
}
