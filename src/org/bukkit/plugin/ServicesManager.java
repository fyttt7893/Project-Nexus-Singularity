package org.bukkit.plugin;

/** org.bukkit.plugin.ServicesManager（内核 API 面，热修复 #21：Chunky 真实引用）。 */
public interface ServicesManager {

    <T> void register(Class<T> service, T provider, Plugin plugin, ServicePriority priority);

    <T> T load(Class<T> service);

    <T> T getRegistration(Class<T> service);
}
