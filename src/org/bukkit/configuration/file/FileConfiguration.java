package org.bukkit.configuration.file;

import org.bukkit.configuration.ConfigurationSection;

/** 文件配置（save 到磁盘）。 */
public abstract class FileConfiguration implements ConfigurationSection {

    public abstract void save(java.io.File file);

    public void save(String file) {
        save(new java.io.File(file));
    }

    public abstract void load(java.io.File file);

    public abstract String saveToString();

    public abstract void loadFromString(String contents);

    /** 热修复 #11（Round 1 真实案例：Chunky BukkitConfig 调 options() 得 NoSuchMethodError）。 */
    public FileConfigurationOptions options() {
        return new FileConfigurationOptions(this);
    }
}
