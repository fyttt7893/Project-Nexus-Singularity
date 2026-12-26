package org.bukkit.configuration;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 配置节（真实签名；实现：nexus.bukkit 内核 FileConfigurationImpl）。 */
public interface ConfigurationSection {

    Set<String> getKeys(boolean deep);

    Map<String, Object> getValues(boolean deep);

    boolean contains(String path);

    Object get(String path);

    Object get(String path, Object def);

    String getString(String path);

    String getString(String path, String def);

    boolean isString(String path);

    int getInt(String path);

    int getInt(String path, int def);

    boolean getBoolean(String path);

    boolean getBoolean(String path, boolean def);

    double getDouble(String path);

    double getDouble(String path, double def);

    long getLong(String path);

    long getLong(String path, long def);

    List<String> getStringList(String path);

    List<?> getList(String path);

    Object set(String path, Object value);

    boolean isSet(String path);

    void addDefault(String path, Object value);
}
