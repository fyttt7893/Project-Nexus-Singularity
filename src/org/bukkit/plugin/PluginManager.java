package org.bukkit.plugin;

import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * 插件管理器（真实驱动：enablePlugin 真实调用 onEnable；registerEvents 真实扫描
 * @EventHandler 方法并登记到事件总线）。
 */
public interface PluginManager {

    Plugin getPlugin(String name);

    JavaPlugin getPlugin(Class<? extends JavaPlugin> clazz);

    Plugin[] getPlugins();

    boolean isPluginEnabled(String name);

    boolean isPluginEnabled(Plugin plugin);

    void enablePlugin(Plugin plugin);

    void disablePlugin(Plugin plugin);

    void registerEvents(Listener listener, Plugin plugin);

    void callEvent(Event event);

    void addPermission(Permission perm);

    Permission getPermission(String name);

    org.bukkit.command.PluginCommand getPluginCommand(String pluginName, String commandName);
}
