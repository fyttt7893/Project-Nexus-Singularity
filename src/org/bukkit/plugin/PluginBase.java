package org.bukkit.plugin;

import java.io.File;
import java.io.InputStream;
import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/** Bukkit 插件基类（真实生命周期：onLoad -> onEnable -> onDisable）。 */
public abstract class PluginBase implements Plugin {

    private boolean enabled;
    private boolean initialized;
    private FileConfiguration newConfig;
    private PluginDescriptionFile description;

    @Override
    public final String getName() {
        return description == null ? "unknown" : description.getName();
    }

    @Override
    public final boolean isEnabled() {
        return enabled;
    }

    public final void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            if (enabled) {
                onEnable();
            } else {
                onDisable();
            }
        }
    }

    public final void init(PluginDescriptionFile description) {
        if (!initialized) {
            this.initialized = true;
            this.description = description;
        }
    }

    public final PluginDescriptionFile getDescription() {
        return description;
    }

    public final java.util.logging.Logger getLogger() {
        return org.bukkit.Bukkit.getServer() != null
                ? org.bukkit.Bukkit.getServer().getLogger()
                : java.util.logging.Logger.getLogger("Minecraft");
    }

    public final org.bukkit.Server getServer() {
        return org.bukkit.Bukkit.getServer();
    }

    public final File getDataFolder() {
        return new File("plugins/" + getName() + "/");
    }

    public FileConfiguration getConfig() {
        if (newConfig == null) {
            newConfig = org.bukkit.configuration.file.YamlConfiguration
                    .loadConfiguration(new File(getDataFolder(), "config.yml"));
        }
        return newConfig;
    }

    public void saveConfig() {
        getConfig().save(new File(getDataFolder(), "config.yml"));
    }

    public void saveDefaultConfig() {
        File cfg = new File(getDataFolder(), "config.yml");
        if (!cfg.exists()) {
            InputStream resource = getResource("config.yml");
            if (resource != null) {
                getDataFolder().mkdirs();
                try (java.io.OutputStream out = new java.io.FileOutputStream(cfg)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = resource.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                } catch (Exception e) {
                    getLogger().warning("saveDefaultConfig failed: " + e);
                }
            }
        }
    }

    public InputStream getResource(String filename) {
        return getClass().getClassLoader().getResourceAsStream(filename);
    }

    public final PluginCommand getCommand(String name) {
        PluginCommand cmd = getServer().getPluginManager().getPluginCommand(getName(), name);
        if (cmd == null && description != null) {
            for (String declared : description.getCommands().keySet()) {
                if (declared.equalsIgnoreCase(name)) {
                    return getServer().getPluginManager().getPluginCommand(getName(), declared);
                }
            }
        }
        return cmd;
    }

    // 生命周期默认 no-op（真实 Bukkit 语义：插件按需覆写，未覆写不产生 AbstractMethodError；
    // Round 1 真实案例：Wall_Climbing 未覆写 onLoad）
    @Override
    public void onLoad() {
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return null;
    }
}
