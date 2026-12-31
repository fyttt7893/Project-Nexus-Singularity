package org.bukkit.configuration;

import java.util.Map;

import nexus.runtime.BehaviorProbe;

/**
 * MemoryConfiguration：defaults 层宿主（真实 Bukkit 语义）。
 *
 *   - addDefault/setDefaults 写 defaults 层，不污染主 map；
 *   - 读取回退由 MemorySection.get 承担（本层无值 → 根配置 defaults 全路径查询）；
 *   - copyDefaults 落盘合并由 FileConfiguration 子类的 saveToString 承担。
 *
 * 语料证据：multiverse MemoryConfigurationHandle new MemoryConfiguration() ×11 +
 * set(String,Object)V ×7 + getInt(String)I（此前为 2 方法空壳桩，getInt 恒 0）。
 */
public class MemoryConfiguration extends MemorySection implements Configuration {

    /** defaults 源（根配置持有；子节经 MemorySection.fromDefaults 读取回退）。 */
    Configuration defaults;

    /** 构造（multiverse 直接 new MemoryConfiguration() 作为配置宿主）。 */
    public MemoryConfiguration() {
        super();
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration.<init>", "<init>()");
    }

    /** 携带 defaults 构造（真实 Bukkit 重载）。 */
    public MemoryConfiguration(Configuration defaults) {
        super();
        this.defaults = defaults;
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration.<init>",
                "<init>(defaults)");
    }

    // ================= defaults 层写入 =================

    /** 写 defaults 层（主 map 不受影响；读取时回退可见；bstats addDefault ×20 语义）。 */
    @Override
    public void addDefault(String path, Object value) {
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration#addDefault",
                "addDefault(" + path + ", "
                        + (value == null ? "null" : value.getClass().getSimpleName()) + ")");
        if (path == null || path.isEmpty() || value == null) {
            return; // 真实 Bukkit Validate 语义（行为级静默 + 留痕）
        }
        if (defaults == null) {
            defaults = new MemoryConfiguration();
        }
        defaults.set(path, value);
    }

    /** 批量写 defaults 层。 */
    @Override
    public void addDefaults(Map<String, Object> defaults) {
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration#addDefaults",
                "addDefaults(map[" + (defaults == null ? 0 : defaults.size()) + "])");
        if (defaults == null) {
            return;
        }
        for (Map.Entry<String, Object> e : defaults.entrySet()) {
            addDefault(e.getKey(), e.getValue());
        }
    }

    /** 把另一份配置的全部键值并入 defaults 层（真实 Bukkit：浅拷贝当前值）。 */
    @Override
    public void addDefaults(Configuration defaults) {
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration#addDefaults",
                "addDefaults(Configuration)");
        if (defaults == null) {
            return;
        }
        if (this.defaults == null) {
            this.defaults = new MemoryConfiguration();
        }
        for (String key : defaults.getKeys(true)) {
            Object v = defaults.get(key);
            if (v != null) {
                this.defaults.set(key, v);
            }
        }
    }

    /** 替换 defaults 源（真实 Bukkit 另有 self 引用校验；行为级直接替换）。 */
    @Override
    public void setDefaults(Configuration defaults) {
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration#setDefaults",
                "setDefaults(" + (defaults == null ? "null" : "Configuration") + ")");
        this.defaults = defaults;
    }

    /** 当前 defaults 源（未设置为 null）。 */
    @Override
    public Configuration getDefaults() {
        BehaviorProbe.record("org.bukkit.configuration.MemoryConfiguration#getDefaults",
                "getDefaults() = " + (defaults == null ? "null" : "set"));
        return defaults;
    }
}
