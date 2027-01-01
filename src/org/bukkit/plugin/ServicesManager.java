package org.bukkit.plugin;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.plugin.ServicesManager（R1-7 REQUESTS #4 落地：补 unregisterAll(Plugin)——
 * 真实 Bukkit disablePlugin 清理链）。
 *
 * 既有签名（register/load/getRegistration）为 146 jar 语料引用面（Chunky 热修复 #21），
 * 保持不变；新增 unregisterAll(Plugin) 为接口默认实现：
 *   - null 参数 → IllegalArgumentException；
 *   - 委托当前 Server 的管理器（kernel 侧 SimpleServicesManager 应 override 本方法
 *     清理自身注册表——R1-7 REQUESTS #4 的 nexus 侧配套，见 REQUESTS 段）；
 *   - 自身即当前管理器（this == sm，防递归）或未绑定 Server 时无外部注册可清
 *     （此时本对象未承载任何服务登记），留痕返回。
 */
public interface ServicesManager {

    <T> void register(Class<T> service, T provider, Plugin plugin, ServicePriority priority);

    <T> T load(Class<T> service);

    <T> T getRegistration(Class<T> service);

    /** 真实 Bukkit 面：按插件整体反注册（disablePlugin 清理链）。 */
    default void unregisterAll(Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.ServicesManager.unregisterAll",
                "unregisterAll(" + (plugin == null ? "null" : plugin.getName()) + ")");
        if (plugin == null) {
            throw new IllegalArgumentException("unregisterAll: plugin cannot be null");
        }
        try {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            if (server != null) {
                ServicesManager active = server.getServicesManager();
                if (active != null && active != this) {
                    active.unregisterAll(plugin); // 交由承载注册表的管理器实现清理
                    return;
                }
            }
        } catch (Throwable ignored) {
            // 未绑定 Server：无外部注册表可委托
        }
        // 本默认实现无注册表状态；标准承载见 org.bukkit.plugin.SimpleServicesManager
        BehaviorProbe.record("org.bukkit.plugin.ServicesManager.unregisterAll",
                "no backing registry on default path (use SimpleServicesManager)");
    }
}
