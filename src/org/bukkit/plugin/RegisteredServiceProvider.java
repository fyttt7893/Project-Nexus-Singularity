package org.bukkit.plugin;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.plugin.RegisteredServiceProvider（真实 Bukkit 类，R2-7 新增）：
 * 服务提供者登记条目（提供者 + 登记插件 + 优先级）。
 *
 * 真实契约：Comparable 按 ServicePriority 降序（HIGHEST 在前）——
 * SimpleServicesManager 按此排序决定 getRegistration/load 取首位。
 */
public class RegisteredServiceProvider<T> implements Comparable<RegisteredServiceProvider<?>> {

    private final Plugin plugin;
    private final T provider;
    private final ServicePriority priority;

    public RegisteredServiceProvider(Plugin plugin, T provider, ServicePriority priority) {
        BehaviorProbe.record("org.bukkit.plugin.RegisteredServiceProvider.<init>",
                "<init>(" + (plugin == null ? "null" : plugin.getName()) + ", "
                        + (provider == null ? "null" : provider.getClass().getName()) + ", " + priority + ")");
        if (plugin == null) {
            throw new IllegalArgumentException("RegisteredServiceProvider: plugin cannot be null");
        }
        if (provider == null) {
            throw new IllegalArgumentException("RegisteredServiceProvider: provider cannot be null");
        }
        this.plugin = plugin;
        this.provider = provider;
        this.priority = priority == null ? ServicePriority.Normal : priority;
    }

    public Plugin getPlugin() {
        BehaviorProbe.record("org.bukkit.plugin.RegisteredServiceProvider.getPlugin", "getPlugin()");
        return plugin;
    }

    public T getProvider() {
        BehaviorProbe.record("org.bukkit.plugin.RegisteredServiceProvider.getProvider", "getProvider()");
        return provider;
    }

    public ServicePriority getPriority() {
        BehaviorProbe.record("org.bukkit.plugin.RegisteredServiceProvider.getPriority", "getPriority()");
        return priority;
    }

    /** 降序（HIGHEST 在前，真实 Bukkit 同构）。 */
    @Override
    public int compareTo(RegisteredServiceProvider<?> other) {
        return other.priority.compareTo(priority);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof RegisteredServiceProvider)) {
            return false;
        }
        RegisteredServiceProvider<?> other = (RegisteredServiceProvider<?>) obj;
        return plugin.equals(other.plugin) && provider.equals(other.provider)
                && priority == other.priority;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(plugin, provider, priority);
    }

    @Override
    public String toString() {
        return "RegisteredServiceProvider{plugin=" + plugin.getName() + ", provider="
                + provider.getClass().getName() + ", priority=" + priority + "}";
    }
}
