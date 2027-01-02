package org.bukkit.configuration.file;

import java.io.File;

import org.bukkit.configuration.MemoryConfiguration;

/**
 * FileConfiguration：文件配置基类（真实层级 YamlConfiguration → FileConfiguration →
 * MemoryConfiguration → MemorySection）。
 *
 * 语料证据：PluginBase.getConfig()/saveConfig() 用 save(File)V；Slimefun dough Config 用
 * options()/copyDefaults/header/setHeader；multiverse 用 load(String)V；
 * options() 惰性缓存 + 工厂（bstats：options().header(..).copyDefaults(true) 后 save 必须
 * 看到该标志——此前每次 new 导致 copyDefaults 永久丢失，K8 修复）。
 *
 * is* 家族说明（SA-6.3）：真实 Bukkit 的 FileConfiguration 自身不声明任何 isBoolean/isInt/...，
 * 它们全部在 MemorySection；字节码以 FileConfiguration 为 owner 的 invokevirtual（GriefPrevention
 * ×2 isBoolean:(Ljava/lang/String;)Z）由 JVM 沿 MemoryConfiguration → MemorySection 上溯解析，
 * 已在 MemorySection 补齐整族（此前链上缺失 → NoSuchMethodError）。本类不重复声明。
 */
public abstract class FileConfiguration extends MemoryConfiguration {

    /** 惰性缓存 options（真实 Bukkit 形态；copyDefaults 标志跨调用存活）。 */
    private FileConfigurationOptions options;

    protected FileConfiguration() {
        super();
    }

    protected FileConfiguration(org.bukkit.configuration.Configuration defaults) {
        super(defaults);
    }

    // ================= 抽象文件面 =================

    /** 保存到文件（真实 Bukkit 声明 throws IOException；行为级：IO 失败留痕吞掉）。 */
    public abstract void save(File file);

    /** 从文件加载。 */
    public abstract void load(File file);

    /** 全量序列化（嵌套缩进两空格；列表内联）。 */
    public abstract String saveToString();

    /** 从字符串加载（YAML 子集）。 */
    public abstract void loadFromString(String contents);

    // ================= 具体便捷面 =================

    public void save(String file) {
        save(new File(file));
    }

    /** multiverse 调用面：YamlConfiguration.load(String)V（K11）。 */
    public void load(String file) {
        load(new File(file));
    }

    /** options 工厂（YamlConfiguration 覆盖为 YamlConfigurationOptions——协变缓存同型）。 */
    protected FileConfigurationOptions createOptions() {
        return new FileConfigurationOptions(this);
    }

    /** 惰性 options（缓存单例；协变描述符见子类覆盖）。 */
    public FileConfigurationOptions options() {
        if (options == null) {
            options = createOptions();
        }
        return options;
    }
}
