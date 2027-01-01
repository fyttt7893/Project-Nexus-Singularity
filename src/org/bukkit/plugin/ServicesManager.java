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

    /** R7-12：真实 Bukkit 返回形态收正（RegisteredServiceProvider 登记条目，非
     *  provider 实例）——池内 9 jar + LuckPerms LilyPadMessenger 统一 raw 引用
     *  形态（(Ljava/lang/Class;)Lorg/bukkit/plugin/RegisteredServiceProvider;）。
     *  历史声明的泛型返回 &lt;T&gt; T 擦除为 Object，与引用面描述符不符（回归新发现）。 */
    <T> org.bukkit.plugin.RegisteredServiceProvider<T> getRegistration(Class<T> service);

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

    /** R7-12：真实 Bukkit 面——按服务类型 + 提供者反注册（bukkit_gap_report.md
     *  §4-25，VaultHookManager vault 卸载链 NSME 源）。默认实现委托当前 Server
     *  的管理器（与 unregisterAll 同构）；真注册表承载见 SimpleServicesManager
     *  override。 */
    default <T> void unregister(Class<T> service, T provider) {
        BehaviorProbe.record("org.bukkit.plugin.ServicesManager.unregister",
                "unregister(" + (service == null ? "null" : service.getName()) + ", "
                        + (provider == null ? "null" : provider.getClass().getName()) + ")");
        try {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            if (server != null) {
                ServicesManager active = server.getServicesManager();
                if (active != null && active != this) {
                    active.unregister(service, provider); // 交由承载注册表的管理器实现清理
                    return;
                }
            }
        } catch (Throwable ignored) {
            // 未绑定 Server：无外部注册表可委托
        }
        // 本默认实现无注册表状态；标准承载见 org.bukkit.plugin.SimpleServicesManager
        BehaviorProbe.record("org.bukkit.plugin.ServicesManager.unregister",
                "no backing registry on default path (use SimpleServicesManager)");
    }
}
