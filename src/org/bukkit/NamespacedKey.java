package org.bukkit;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * org.bukkit.NamespacedKey（真实 Bukkit 键形态；R2-7 完整构造/解析）。
 *
 * 行为级契约（真实 NamespacedKey 同构）：
 *   - 命名空间/键字符集校验（namespace [a-z0-9_.-] / key [a-z0-9/._-]），违者 IllegalArgumentException；
 *   - equals/hashCode 值语义（PersistentDataContainer 以本类为键的先决条件，
 *     真实 Bukkit 靠此把 NamespacedKey 用作 Map 键）；
 *   - randomKey()（bukkit 命名空间 + UUID）、fromString(String)（无命名空间 → minecraft）、
 *     fromString(String, Plugin)（无命名空间 → 插件命名空间）；
 *   - {@link Comparable}（真实 1.20.2+ 面：先命名空间后键字典序）+ Serializable
 *     （真实 1.13+ 面，字节往返载荷依赖）；
 *   - getKey() 返回 String（真实 1.13+ 稳定契约，146 jar 引用面沿用——故不实现
 *     {@link org.bukkit.Keyed}（其 getKey() 返回 NamespacedKey，返回类型不相容））。
 */
public final class NamespacedKey implements Comparable<NamespacedKey>, java.io.Serializable {

    private static final long serialVersionUID = 1L;

    /** 命名空间合法字符（真实 Bukkit：[a-z0-9_.-]）。 */
    private static final String VALID_NAMESPACE = "[a-z0-9_\\-.]+";

    /** 键合法字符（真实 Bukkit：[a-z0-9/._-]，允许路径分隔符 '/'）。 */
    private static final String VALID_KEY = "[a-z0-9/._-]+";

    private final String namespace;
    private final String key;

    /** 真实公共构造（全校验；"minecraft" 命名空间经解析路径合法进入）。 */
    public NamespacedKey(String namespace, String key) {
        if (namespace == null || namespace.isEmpty()) {
            throw new IllegalArgumentException("Invalid namespace. Must not be null or empty");
        }
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("Invalid key. Must not be null or empty");
        }
        if (!namespace.matches(VALID_NAMESPACE)) {
            throw new IllegalArgumentException("Invalid namespace. Must be [a-z0-9_.-]: " + namespace);
        }
        if (!key.matches(VALID_KEY)) {
            throw new IllegalArgumentException("Invalid key. Must be [a-z0-9/._-]: " + key);
        }
        this.namespace = namespace;
        this.key = key;
    }

    /**
     * 插件命名空间构造（SlimeFun CustomItemDataService 真实调用面）：
     * 命名空间 = 插件名小写（真实 Bukkit 同构），键仍按全字符集校验。
     */
    public NamespacedKey(org.bukkit.plugin.Plugin plugin, String key) {
        this(plugin.getName().toLowerCase(Locale.ROOT), key);
    }

    /** minecraft 命名空间便捷构造（真实 Bukkit 面）。 */
    public static NamespacedKey minecraft(String key) {
        return new NamespacedKey("minecraft", key);
    }

    /** 随机键（真实 Bukkit 面：bukkit 命名空间 + UUID，防键冲突）。 */
    public static NamespacedKey randomKey() {
        return new NamespacedKey("bukkit", UUID.randomUUID().toString());
    }

    /**
     * 字符串解析（真实契约）：null/空串 → IllegalArgumentException；
     * 无 ':' → minecraft 命名空间；1 个 ':' → (namespace, key)；≥2 个 ':' → IllegalArgumentException。
     * 字符集非法 → IllegalArgumentException（经构造校验抛出）。
     */
    public static NamespacedKey fromString(String string) {
        if (string == null || string.isEmpty()) {
            throw new IllegalArgumentException("Invalid key input: null or empty");
        }
        String[] components = string.split(":", 3);
        if (components.length > 2) {
            throw new IllegalArgumentException("Invalid key input: too many ':' separators: " + string);
        }
        if (components.length == 2) {
            return new NamespacedKey(components[0], components[1]);
        }
        return minecraft(string);
    }

    /**
     * 字符串解析 + 插件默认命名空间（真实 Bukkit 面）：无 ':' 时用插件命名空间；
     * 输入 null/空、≥2 个 ':'、字符集非法或（无 ':' 且 plugin 为 null）→ null（查找失败语义）。
     */
    public static NamespacedKey fromString(String string, org.bukkit.plugin.Plugin plugin) {
        if (string == null || string.isEmpty()) {
            return null;
        }
        String[] components = string.split(":", 3);
        if (components.length > 2) {
            return null;
        }
        if (components.length == 2) {
            try {
                return new NamespacedKey(components[0], components[1]);
            } catch (IllegalArgumentException invalid) {
                return null;
            }
        }
        return plugin == null ? null : new NamespacedKey(plugin, string);
    }

    public String getNamespace() {
        return namespace;
    }

    /** 键名（String 契约；1.13+ 全版本稳定签名）。 */
    public String getKey() {
        return key;
    }

    /** 排序契约（真实 1.20.2+ 面）：先命名空间后键，字典序。 */
    @Override
    public int compareTo(NamespacedKey other) {
        Objects.requireNonNull(other, "other cannot be null");
        int cmp = namespace.compareTo(other.namespace);
        return cmp != 0 ? cmp : key.compareTo(other.key);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof NamespacedKey)) {
            return false;
        }
        NamespacedKey other = (NamespacedKey) obj;
        return namespace.equals(other.namespace) && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return 31 * namespace.hashCode() + key.hashCode();
    }

    @Override
    public String toString() {
        return namespace + ":" + key;
    }
}
