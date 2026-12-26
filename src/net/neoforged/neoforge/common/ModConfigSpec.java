package net.neoforged.neoforge.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.loading.FMLPaths;

/**
 * NeoForge ModConfigSpec（内核 API 面，行为真实实现）。
 * 与 Forge 侧 ForgeConfigSpec 同构：Builder 真实构建 + Properties 持久化。
 */
public class ModConfigSpec implements IConfigSpec {

    private volatile String fileName;
    private final Map<String, Object> values = new LinkedHashMap<>();
    private volatile boolean loaded;

    public static final class Builder {
        private final ModConfigSpec spec = new ModConfigSpec();
        private final java.util.Deque<String> path = new java.util.ArrayDeque<>();

        public Builder comment(String... lines) {
            return this;
        }

        /** 真实 API 面：单参重载（appleskin ModConfig <clinit> 真实调用）。 */
        public Builder comment(String single) {
            return this;
        }

        public Builder translation(String key) {
            return this;
        }

        public Builder push(String segment) {
            path.push(segment);
            return this;
        }

        public Builder pop() {
            if (!path.isEmpty()) {
                path.pop();
            }
            return this;
        }

        public Builder worldRestart() {
            return this;
        }

        private String key(String leaf) {
            StringBuilder sb = new StringBuilder();
            java.util.Iterator<String> it = path.descendingIterator();
            while (it.hasNext()) {
                sb.append(it.next()).append('.');
            }
            return sb + leaf;
        }

        public <T> ConfigValue<T> define(String path, T defaultValue) {
            spec.values.putIfAbsent(key(path), defaultValue);
            return new ConfigValue<>(spec, key(path), defaultValue);
        }

        public BooleanValue define(String path, boolean defaultValue) {
            spec.values.putIfAbsent(key(path), defaultValue);
            return new BooleanValue(spec, key(path), defaultValue);
        }

        public IntValue defineInRange(String path, int defaultValue, int min, int max) {
            spec.values.putIfAbsent(key(path), defaultValue);
            return new IntValue(spec, key(path), defaultValue);
        }

        public LongValue defineInRange(String path, long defaultValue, long min, long max) {
            spec.values.putIfAbsent(key(path), defaultValue);
            return new LongValue(spec, key(path), defaultValue);
        }

        public DoubleValue defineInRange(String path, double defaultValue, double min,
                double max) {
            spec.values.putIfAbsent(key(path), defaultValue);
            return new DoubleValue(spec, key(path), defaultValue);
        }

        public <V extends java.lang.Enum<V>> EnumValue<V> defineEnum(String path,
                V defaultValue) {
            spec.values.putIfAbsent(key(path), defaultValue.name());
            return new EnumValue<>(spec, key(path), defaultValue);
        }

        public ModConfigSpec build() {
            spec.loaded = true;
            spec.loadFromDisk();
            return spec;
        }
    }

    public static class ConfigValue<T> {
        protected final ModConfigSpec spec;
        protected final String path;
        protected final T defaultValue;

        ConfigValue(ModConfigSpec spec, String path, T defaultValue) {
            this.spec = spec;
            this.path = path;
            this.defaultValue = defaultValue;
        }

        public T get() {
            Object v = spec.values.get(path);
            return v == null ? defaultValue : (T) v;
        }

        public void set(T value) {
            spec.values.put(path, value);
        }

        public void save() {
            spec.save();
        }
    }

    public static final class BooleanValue extends ConfigValue<Boolean> {
        BooleanValue(ModConfigSpec spec, String path, Boolean def) {
            super(spec, path, def);
        }
    }

    public static final class IntValue extends ConfigValue<Integer> {
        IntValue(ModConfigSpec spec, String path, Integer def) {
            super(spec, path, def);
        }
    }

    public static final class LongValue extends ConfigValue<Long> {
        LongValue(ModConfigSpec spec, String path, Long def) {
            super(spec, path, def);
        }
    }

    public static final class DoubleValue extends ConfigValue<Double> {
        DoubleValue(ModConfigSpec spec, String path, Double def) {
            super(spec, path, def);
        }
    }

    public static final class EnumValue<V extends java.lang.Enum<V>> extends ConfigValue<V> {
        EnumValue(ModConfigSpec spec, String path, V def) {
            super(spec, path, def);
        }

        @SuppressWarnings("unchecked")
        @Override
        public V get() {
            Object v = spec.values.get(path);
            if (v instanceof String s) {
                try {
                    return java.lang.Enum.valueOf(defaultValue.getDeclaringClass(), s);
                } catch (IllegalArgumentException unknown) {
                    return defaultValue;
                }
            }
            return v == null ? defaultValue : (V) v;
        }
    }

    public void assignFileName(String name) {
        if (fileName == null) {
            fileName = name;
        }
    }

    private Path file() {
        String name = fileName != null ? fileName : "nexus-neoforge-common.toml";
        return FMLPaths.CONFIGDIR.get().resolve(name + ".properties");
    }

    private synchronized void loadFromDisk() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(f)) {
            p.load(in);
            for (String k : p.stringPropertyNames()) {
                values.put(k, p.getProperty(k));
            }
        } catch (IOException readFailed) {
            nexus.core.NexusLogger.warn("ModConfigSpec load failed for " + f);
        }
    }

    @Override
    public synchronized void save() {
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            Properties p = new Properties();
            for (Map.Entry<String, Object> e : values.entrySet()) {
                p.setProperty(e.getKey(), String.valueOf(e.getValue()));
            }
            try (OutputStream out = Files.newOutputStream(f)) {
                p.store(out, "NexusLoader ModConfigSpec (real persistence)");
            }
        } catch (IOException writeFailed) {
            nexus.core.NexusLogger.warn("ModConfigSpec save failed for " + f);
        }
    }

    @Override
    public boolean isLoaded() {
        return loaded;
    }

    public int getDefinedKeys() {
        return values.size();
    }
}
