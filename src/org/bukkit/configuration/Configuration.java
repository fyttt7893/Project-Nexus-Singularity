package org.bukkit.configuration;

import java.util.Map;

/**
 * 配置（真实 Bukkit 签名）：ConfigurationSection + defaults 层契约。
 *
 * 语义（addDefault + copyDefaults 合并链，语料证据：bstats Metrics 四拷贝 ×20 addDefault →
 * options().copyDefaults(true) → save → 回读）：
 *   - addDefault/setDefaults 写入 defaults 层，不污染主 map；
 *   - 读取（get 系）主层无值时回退 defaults 层；
 *   - setDefaults 建立默认源；copyDefaults 标志控制落盘时是否把 defaults 合并进输出。
 */
public interface Configuration extends ConfigurationSection {

    /** 写 defaults 层（主层不受影响；读取时回退可见）。 */
    void addDefault(String path, Object value);

    /** 批量写 defaults 层。 */
    void addDefaults(Map<String, Object> defaults);

    /** 把另一份配置的全部键值并入 defaults 层。 */
    void addDefaults(Configuration defaults);

    /** 替换 defaults 源（真实 Bukkit：defaults 与自身互斥校验，行为级直接替换）。 */
    void setDefaults(Configuration defaults);

    /** 当前 defaults 源（未设置为 null）。 */
    Configuration getDefaults();
}
