package org.bukkit.configuration.file;

/** YamlConfigurationOptions（内核 API 面，热修复 #30：bstats 协变 options() 描述符）。 */
public class YamlConfigurationOptions extends FileConfigurationOptions {

    protected YamlConfigurationOptions(FileConfiguration configuration) {
        super(configuration);
    }

    /** 热修复 #30b：真实 Bukkit 的协变返回（bstats 调用点描述符）。 */
    @Override
    public YamlConfigurationOptions copyDefaults(boolean value) {
        super.copyDefaults(value);
        return this;
    }

    @Override
    public YamlConfigurationOptions header(String value) {
        super.header(value);
        return this;
    }

    @Override
    public YamlConfigurationOptions copyHeader(boolean value) {
        super.copyHeader(value);
        return this;
    }

    @Override
    public YamlConfigurationOptions pathSeparator(char value) {
        super.pathSeparator(value);
        return this;
    }
}
