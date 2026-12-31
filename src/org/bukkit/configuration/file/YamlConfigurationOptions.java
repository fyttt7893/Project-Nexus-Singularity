package org.bukkit.configuration.file;

/**
 * YamlConfigurationOptions（真实 Bukkit 签名 + 行为级状态）。
 *
 * 语料证据：bstats Metrics（YamlConfiguration.options() 协变 ×4、
 * YamlConfigurationOptions.header(String) ×4 / copyDefaults(Z) ×4）、
 * FAWE（width(I) ×1，本任务补齐，K11）。
 */
public class YamlConfigurationOptions extends FileConfigurationOptions {

    /** 行宽（FAWE width 调用面；序列化不截断，保态）。 */
    private int width = 80;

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

    /** FAWE 调用面（协变返回；保态不截断）。 */
    public YamlConfigurationOptions width(int value) {
        this.width = value;
        return this;
    }

    public int width() {
        return width;
    }
}
