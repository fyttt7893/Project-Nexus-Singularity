package org.bukkit;

/** org.bukkit.NamespacedKey（内核 API 面，Chunky 引用）。 */
public final class NamespacedKey {

    private final String namespace;
    private final String key;

    public NamespacedKey(String namespace, String key) {
        this.namespace = namespace;
        this.key = key;
    }

    /** V9.4：SlimeFun CustomItemDataService 真实调用。 */
    public NamespacedKey(org.bukkit.plugin.Plugin plugin, String key) {
        this(plugin.getName().toLowerCase(java.util.Locale.ROOT), key);
    }

    public static NamespacedKey minecraft(String key) {
        return new NamespacedKey("minecraft", key);
    }

    public static NamespacedKey fromString(String s) {
        int i = s.indexOf(':');
        return i < 0 ? minecraft(s) : new NamespacedKey(s.substring(0, i), s.substring(i + 1));
    }

    public String getNamespace() {
        return namespace;
    }

    public String getKey() {
        return key;
    }

    @Override
    public String toString() {
        return namespace + ":" + key;
    }
}
