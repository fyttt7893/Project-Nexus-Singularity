package org.bukkit.plugin;

import java.io.File;
import java.io.InputStream;
import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;

/** Bukkit 插件接口（真实签名）。 */
public interface Plugin extends CommandExecutor {

    /** v4：LuckPerms 真实调用形态（NoSuchMethodError 修复，Round 1 热修复 #30）。 */
    org.bukkit.Server getServer();

    File getDataFolder();

    PluginDescriptionFile getDescription();

    FileConfiguration getConfig();

    void saveConfig();

    void saveDefaultConfig();

    void saveResource(String resourcePath, boolean replace);

    InputStream getResource(String filename);

    boolean isEnabled();

    void onDisable();

    void onLoad();

    void onEnable();

    boolean isNaggable();

    void setNaggable(boolean canNag);

    String getName();

    List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args);
    /** V9.2：WorldEdit ClassSourceValidator 真实调用（Plugin.getLogger 缺失根因）。 */
    default java.util.logging.Logger getLogger() {
        return java.util.logging.Logger.getLogger(getName());
    }
}
