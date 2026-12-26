package org.bukkit.configuration.file;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import nexus.scan.MiniYaml;

/**
 * YamlConfiguration（真实读写：复用 nexus.scan.MiniYaml 解析；save 原样序列化）。
 */
public final class YamlConfiguration extends FileConfiguration
        implements org.bukkit.configuration.ConfigurationSection {

    private final Map<String, Object> data = new LinkedHashMap<>();

    @Override
    public void save(File file) {
        try {
            file.getParentFile().mkdirs();
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Object> e : data.entrySet()) {
                Object v = e.getValue();
                sb.append(e.getKey()).append(": ");
                if (v instanceof List) {
                    sb.append('\n');
                    for (Object item : (List<?>) v) {
                        sb.append("  - ").append(String.valueOf(item).replace("\n", "\\n")).append('\n');
                    }
                } else {
                    sb.append(String.valueOf(v).replace("\n", "\\n")).append('\n');
                }
            }
            Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("cannot save " + file, e);
        }
    }

    @Override
    public void load(File file) {
        data.clear();
        if (file != null && file.isFile()) {
            try {
                data.putAll(MiniYaml.parse(new String(Files.readAllBytes(file.toPath()),
                        StandardCharsets.UTF_8)).flatten());
            } catch (Exception ignored) {
                // 解析失败：保留空配置（真实 Bukkit 同样容忍坏配置并打日志）
            }
        }
    }

    @Override
    public String saveToString() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : data.entrySet()) {
            sb.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    @Override
    public void loadFromString(String contents) {
        data.clear();
        if (contents == null) {
            return;
        }
        data.putAll(MiniYaml.parse(contents).flatten());
    }

    public static YamlConfiguration loadConfiguration(File file) {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.load(file);
        return cfg;
    }

    public static YamlConfiguration loadConfiguration(java.io.InputStream stream) {
        // 热修复 #28（Round 1 v4 真实案例：CoreProtect 调 Reader 版本）：
        // 真实 Bukkit API 三个 loadConfiguration 重载（File/Reader/InputStream）。
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            cfg.loadFromString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // Bukkit 语义：解析失败返回空配置
        }
        return cfg;
    }

    /** v4：Reader 重载（CoreProtect / LuckPerms 真实调用形态）。 */
    public static YamlConfiguration loadConfiguration(java.io.Reader reader) {
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
            cfg.loadFromString(sb.toString());
        } catch (Exception ignored) {
            // Bukkit 语义：解析失败返回空配置
        }
        return cfg;
    }

    // ---------- ConfigurationSection ----------

    /** v4：LuckPerms 真实调用形态（NoSuchMethodError 修复，Round 1 热修复 #29）。 */
    public org.bukkit.configuration.ConfigurationSection getConfigurationSection(String path) {
        Object v = lookup(path);
        if (v == null) {
            // 点路径子树：收集 path.* 键为子视图
            YamlConfiguration sub = new YamlConfiguration();
            boolean any = false;
            for (Map.Entry<String, Object> e : data.entrySet()) {
                if (e.getKey().startsWith(path + ".")) {
                    sub.set(e.getKey().substring(path.length() + 1), e.getValue());
                    any = true;
                }
            }
            return any ? sub : null;
        }
        if (v instanceof Map) {
            YamlConfiguration sub = new YamlConfiguration();
            for (Object k : ((Map<?, ?>) v).keySet()) {
                sub.set(String.valueOf(k), ((Map<?, ?>) v).get(k));
            }
            return sub;
        }
        return null;
    }

    private Object lookup(String path) {
        if (path == null) {
            return null;
        }
        Object cur = data.get(path);
        if (cur != null) {
            return cur;
        }
        // 支持点路径（a.b.c）
        for (String key : data.keySet()) {
            if (key.startsWith(path + ".")) {
                String sub = key.substring(path.length() + 1);
                return data.get(path + "." + sub.split("\\.")[0]);
            }
        }
        return null;
    }

    @Override
    public Set<String> getKeys(boolean deep) {
        return data.keySet();
    }

    @Override
    public Map<String, Object> getValues(boolean deep) {
        return data;
    }

    /** 热修复 #30：真实 Bukkit 的协变覆盖（bstats 调用点描述符为
     * ()Lorg/bukkit/configuration/file/YamlConfigurationOptions;）。 */
    @Override
    public YamlConfigurationOptions options() {
        return new YamlConfigurationOptions(this);
    }

    @Override
    public void addDefault(String path, Object value) {
        if (get(path) == null) {
            set(path, value);
        }
    }

    @Override
    public boolean isSet(String path) {
        return get(path) != null;
    }

    @Override
    public boolean contains(String path) {
        return lookup(path) != null;
    }

    @Override
    public Object get(String path) {
        return lookup(path);
    }

    @Override
    public Object get(String path, Object def) {
        Object v = lookup(path);
        return v != null ? v : def;
    }

    @Override
    public String getString(String path) {
        Object v = lookup(path);
        return v == null ? null : String.valueOf(v);
    }

    @Override
    public String getString(String path, String def) {
        String v = getString(path);
        return v != null ? v : def;
    }

    @Override
    public boolean isString(String path) {
        return lookup(path) instanceof String;
    }

    @Override
    public int getInt(String path) {
        return getInt(path, 0);
    }

    @Override
    public int getInt(String path, int def) {
        Object v = lookup(path);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt((String) v);
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    @Override
    public boolean getBoolean(String path) {
        return getBoolean(path, false);
    }

    @Override
    public boolean getBoolean(String path, boolean def) {
        Object v = lookup(path);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof String) {
            return Boolean.parseBoolean((String) v);
        }
        return def;
    }

    @Override
    public double getDouble(String path) {
        return getDouble(path, 0.0);
    }

    @Override
    public double getDouble(String path, double def) {
        Object v = lookup(path);
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        return def;
    }

    @Override
    public long getLong(String path) {
        return getLong(path, 0L);
    }

    @Override
    public long getLong(String path, long def) {
        Object v = lookup(path);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        return def;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> getStringList(String path) {
        Object v = lookup(path);
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<Object>) v) {
                out.add(String.valueOf(o));
            }
            return out;
        }
        if (v instanceof String) {
            return new ArrayList<>(Collections.singletonList((String) v));
        }
        return new ArrayList<>();
    }

    @Override
    public List<?> getList(String path) {
        Object v = lookup(path);
        return v instanceof List ? (List<?>) v : null;
    }

    @Override
    public Object set(String path, Object value) {
        return data.put(path, value);
    }
}
