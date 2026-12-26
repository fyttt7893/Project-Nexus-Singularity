package org.bukkit.plugin.java;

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
        return true;
    }

    @Override
    public void setNaggable(boolean canNag) {
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return null;
    }
}
