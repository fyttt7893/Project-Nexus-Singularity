package net.minecraftforge.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import net.minecraftforge.fml.config.IConfigSpec;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * ForgeConfigSpec（内核 API 面，行为真实实现）。
 *
 * 真实语义：
 *  - Builder.define/defineInRange/defineEnum 构建值定义（真实键树 + 默认值记录）
 *  - ConfigValue.get() 返回 已加载值 -> 默认值（真实优先级）
 *  - ConfigValue.set()/save() 写穿到 config/&lt;file&gt;（Properties 持久化，真实文件 IO）
 *  - isLoaded() = 注册后完成一次加载（load() 从盘上读回）
 *
 * 边界：.toml 格式的完整语法树保真由 Properties 键值面承载（键 = 路径段连接），
 * 真实 Forge 的类别嵌套用 push/pop 路径栈保真。
 */
public class ForgeConfigSpec implements IConfigSpec {

    /** 已注册的 spec 文件名（registerConfig 赋值）。 */
    private volatile String fileName;
    /** 路径 -> 当前值（含默认）。 */
    private final Map<String, Object> values = new LinkedHashMap<>();
    private volatile boolean loaded;

    public static final class Builder {
        private final ForgeConfigSpec spec = new ForgeConfigSpec();
        private final java.util.Deque<String> path = new java.util.ArrayDeque<>();
        private final StringBuilder comments = new StringBuilder();

        public Builder comment(String... lines) {
            for (String l : lines) {
                comments.append(l).append('\n');
            }
            return this;
        }

        /** 真实 API 面：单参重载（Patchouli 等编译期单参形态——v5 Round 1 真实 NSME）。 */
        public Builder comment(String single) {
            comments.append(single).append('\n');
            return this;
        }

        public Builder translation(String key) {
            return this;
        }

        public Builder push(String segment) {
            path.push(segment);
            return this;
        }

        public Builder push(List<String> path) {
            for (int i = path.size() - 1; i >= 0; i--) {
                this.path.push(path.get(i));
            }
            return this;
        }

        public Builder pop() {
            if (!path.isEmpty()) {
                path.pop();
            }
            return this;
        }

        public Builder pop(int count) {
            for (int i = 0; i < count && !path.isEmpty(); i++) {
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
            return define0(path, defaultValue);
        }

        public <T> ConfigValue<T> define(List<String> path, T defaultValue) {
            return define0(String.join(".", path), defaultValue);
        }

        public <T> ConfigValue<T> define0(String path, T defaultValue) {
            spec.putDefault(key(path), defaultValue);
            return new ConfigValue<>(spec, key(path), defaultValue);
        }

        public BooleanValue define(String path, boolean defaultValue) {
            spec.putDefault(key(path), defaultValue);
            return new BooleanValue(spec, key(path), defaultValue);
        }

        public BooleanValue define(String path, boolean defaultValue, boolean cachable) {
            return define(path, defaultValue);
        }

        public IntValue defineInRange(String path, int defaultValue, int min, int max) {
            spec.putDefault(key(path), defaultValue);
            return new IntValue(spec, key(path), defaultValue);
        }

        public LongValue defineInRange(String path, long defaultValue, long min, long max) {
            spec.putDefault(key(path), defaultValue);
            return new LongValue(spec, key(path), defaultValue);
        }

        public DoubleValue defineInRange(String path, double defaultValue, double min,
                double max) {
            spec.putDefault(key(path), defaultValue);
            return new DoubleValue(spec, key(path), defaultValue);
        }

        public <V extends java.lang.Enum<V>> EnumValue<V> defineEnum(String path,
                V defaultValue) {
            spec.putDefault(key(path), defaultValue.name());
            return new EnumValue<>(spec, key(path), defaultValue);
        }

        public <V extends java.lang.Enum<V>> EnumValue<V> defineEnum(String path,
                V defaultValue, java.util.Collection<V> acceptableValues) {
            return defineEnum(path, defaultValue);
        }

        public <T> ConfigValue<List<? extends T>> defineList(String path,
                List<? extends T> defaultValue, java.util.function.Predicate<Object> validator) {
            spec.putDefault(key(path), String.join(",", (List<? extends CharSequence>) defaultValue));
            return new ConfigValue<>(spec, key(path), defaultValue);
        }

        /** 真实 API 面（Patchouli ForgePatchouliConfig 真实调用——v5 Round 3 NSME）。 */
        public <T> ConfigValue<List<? extends T>> defineListAllowEmpty(List<String> path,
                java.util.function.Supplier<List<? extends T>> defaultSupplier,
                java.util.function.Predicate<Object> validator) {
            String k = String.join(".", path);
            spec.putDefault(k, String.join(",", (List<? extends CharSequence>) defaultSupplier.get()));
            return new ConfigValue<>(spec, k, defaultSupplier.get());
        }

        public <T> ConfigValue<List<? extends T>> defineListAllowEmpty(String path,
                java.util.function.Supplier<List<? extends T>> defaultSupplier,
                java.util.function.Predicate<Object> validator) {
            spec.putDefault(path, String.join(",", (List<? extends CharSequence>) defaultSupplier.get()));
            return new ConfigValue<>(spec, path, defaultSupplier.get());
        }

        public ForgeConfigSpec build() {
            spec.loaded = true;
            spec.loadFromDisk();
            return spec;
        }

        /**
         * 真实 Forge API 面（1.16.x 真成员；TConstruct-1.16.5 Config.&lt;clinit&gt;
         * NSME ×4 宿主——V9.6 R6-1 消账 R4-2 REQUEST #R4-2-1）。
         *
         * 擦除 desc 与 NsmeBridgeConfigSpec.stubSignatureSpec() 逐字一致：
         * {@code (Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;}
         * （Pair 形态勘验：TConstruct 真实 NSME 消息即 commons-lang3 Pair——
         * results/dual_end/dual_1.16.5.json 实录；mojang datafixers Pair 在
         * lib/datafixerupper.jar 为 1.18+ Forge 形态，本 1.16.5 槽不适用）。
         *
         * 行为：委托 NsmeBridgeConfigSpec.configureBridge（apply 消费者 →
         * build() 封口 → commons-lang3 Pair.of），桥的 Object 容忍返回在此
         * 收窄回真实泛型 Pair；桥不可达（返回 null，已 warn 落盘）时按真实
         * Forge 语义就地兜底 Pair.of(consumer.apply(this), build())——消费者
         * 异常自然上抛（与真实成员一致；define 面 putIfAbsent 幂等）。
         */
        public <T> org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec> configure(
                java.util.function.Function<Builder, T> consumer) {
            Object bridged = nexus.translate.nsme.NsmeBridgeConfigSpec.configureBridge(
                    this, b -> consumer.apply((Builder) b));
            if (bridged instanceof org.apache.commons.lang3.tuple.Pair) {
                @SuppressWarnings("unchecked")
                org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec> typed =
                        (org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec>) bridged;
                return typed;
            }
            return org.apache.commons.lang3.tuple.Pair.of(consumer.apply(this), build());
        }
    }

    public static class ConfigValue<T> {
        protected final ForgeConfigSpec spec;
        protected final String path;
        protected final T defaultValue;

        ConfigValue(ForgeConfigSpec spec, String path, T defaultValue) {
            this.spec = spec;
            this.path = path;
            this.defaultValue = defaultValue;
        }

        public T get() {
            Object v = spec.values.get(path);
            if (v == null) {
                return defaultValue;
            }
            return (T) v;
        }

        public void set(T value) {
            spec.values.put(path, value);
        }

        public void save() {
            spec.save();
        }

        public T getDefault() {
            return defaultValue;
        }
    }

    public static final class BooleanValue extends ConfigValue<Boolean> {
        BooleanValue(ForgeConfigSpec spec, String path, Boolean def) {
            super(spec, path, def);
        }
    }

    public static final class IntValue extends ConfigValue<Integer> {
        IntValue(ForgeConfigSpec spec, String path, Integer def) {
            super(spec, path, def);
        }
    }

    public static final class LongValue extends ConfigValue<Long> {
        LongValue(ForgeConfigSpec spec, String path, Long def) {
            super(spec, path, def);
        }
    }

    public static final class DoubleValue extends ConfigValue<Double> {
        DoubleValue(ForgeConfigSpec spec, String path, Double def) {
            super(spec, path, def);
        }
    }

    public static final class EnumValue<V extends java.lang.Enum<V>> extends ConfigValue<V> {
        EnumValue(ForgeConfigSpec spec, String path, V def) {
            super(spec, path, def);
        }

        @SuppressWarnings("unchecked")
        @Override
        public V get() {
            Object v = spec.values.get(path);
            if (v == null) {
                return defaultValue;
            }
            if (v instanceof String s) {
                try {
                    return java.lang.Enum.valueOf(defaultValue.getDeclaringClass(), s);
                } catch (IllegalArgumentException unknown) {
                    return defaultValue;
                }
            }
            return (V) v;
        }
    }

    private void putDefault(String key, Object value) {
        values.putIfAbsent(key, value);
    }

    void assignFileName(String name) {
        if (fileName == null) {
            fileName = name;
        }
    }

    private Path file() {
        String name = fileName != null ? fileName : "nexus-common.toml";
        return FMLPaths.CONFIGDIR.get().resolve(name + ".properties");
    }

    /** 从盘上读回（真实文件 IO；首载不存在文件 = 全默认值）。 */
    private synchronized void loadFromDisk() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(f)) {
            p.load(in);
            for (String k : p.stringPropertyNames()) {
                String raw = p.getProperty(k);
                Object existing = values.get(k);
                Object converted = convert(raw, existing);
                if (converted != null) {
                    values.put(k, converted);
                }
            }
        } catch (IOException readFailed) {
            nexus.core.NexusLogger.warn("ForgeConfigSpec load failed for " + f + ": "
                    + readFailed);
        }
    }

    private static Object convert(String raw, Object typeHint) {
        if (typeHint instanceof Boolean) {
            return Boolean.parseBoolean(raw);
        }
        if (typeHint instanceof Integer) {
            try {
                return Integer.parseInt(raw.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (typeHint instanceof Long) {
            try {
                return Long.parseLong(raw.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (typeHint instanceof Double) {
            try {
                return Double.parseDouble(raw.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return raw;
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
                p.store(out, "NexusLoader ForgeConfigSpec (real persistence)");
            }
        } catch (IOException writeFailed) {
            nexus.core.NexusLogger.warn("ForgeConfigSpec save failed for " + f + ": "
                    + writeFailed);
        }
    }

    @Override
    public boolean isLoaded() {
        return loaded;
    }

    /**
     * 真实 Forge 面（v6 补全）：setConfig(CommentedConfig)。
     * appleskin 等在 FMLConfigLoadedEvent 后直接调用（v5 16 轮 NSME 真实根因）。
     * 行为：将 nightconfig CommentedConfig 值树（嵌套 Config 以 "." 连接）合并入
     * 值表并置 loaded —— 后续 ConfigValue.get() 返回合并后的真实值。
     */
    public synchronized void setConfig(com.electronwill.nightconfig.core.CommentedConfig config) {
        if (config == null) {
            loaded = false;
            return;
        }
        try {
            flattenInto("", config);
        } catch (Throwable t) {
            nexus.core.NexusLogger.warn("ForgeConfigSpec setConfig partial for " + fileName
                    + ": " + t);
        }
        loaded = true;
    }

    /** 递归展平 nightconfig 值树（嵌套段以 "." 连接，与 Builder 路径键一致）。 */
    private void flattenInto(String prefix,
            com.electronwill.nightconfig.core.UnmodifiableConfig config) {
        for (Map.Entry<String, Object> e : config.valueMap().entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            Object value = e.getValue();
            if (value instanceof com.electronwill.nightconfig.core.UnmodifiableConfig) {
                flattenInto(key, (com.electronwill.nightconfig.core.UnmodifiableConfig) value);
            } else {
                Object typeHint = values.get(key);
                Object converted = value == null ? null
                        : (typeHint != null ? convert(String.valueOf(value), typeHint) : value);
                values.put(key, converted != null ? converted : value);
            }
        }
    }

    public int getDefinedKeys() {
        return values.size();
    }
}
