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

    public static JavaPlugin getPlugin(Class<? extends JavaPlugin> clazz) {
        return org.bukkit.Bukkit.getServer().getPluginManager().getPlugin(clazz);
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
