// V9.2：Bukkit 真实 API 面（SlimeFun 等 PluginClassLoader 构造签名引用）。
package org.bukkit.plugin.java;

import nexus.runtime.BehaviorProbe;

/**
 * JavaPluginLoader：Bukkit 插件加载器。池内插件在 Class.getDeclaredConstructors0
 * 阶段解析该类型；缺失时 NoClassDefFoundError 直接导致插件加载失败。
 */
public class JavaPluginLoader implements org.bukkit.plugin.PluginLoader {

    public JavaPluginLoader() {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.<init>", "<init>()");
    }

    public JavaPluginLoader(org.bukkit.Server server) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.<init>",
                "<init>(org.bukkit.Server)");
    }

    public JavaPluginLoader(org.bukkit.Server server, org.bukkit.plugin.Plugin parent) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.<init>",
                "<init>(org.bukkit.Server,org.bukkit.plugin.Plugin)");
    }

    @Override
    public void disablePlugin(org.bukkit.plugin.Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.disablePlugin",
                "disablePlugin(org.bukkit.plugin.Plugin)");
    }
}
