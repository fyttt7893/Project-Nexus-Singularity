package org.bukkit.plugin;

/**
 * org.bukkit.plugin.UnknownDependencyException（真实 Bukkit API：PluginLoader.loadPlugin 声明
 * 抛出）。R1-7 新增：PluginLoader 接口族补全（硬依赖未加载的契约异常）。
 */
public class UnknownDependencyException extends Exception {

    public UnknownDependencyException(String message) {
        super(message);
    }

    public UnknownDependencyException(Throwable cause) {
        super(cause);
    }

    public UnknownDependencyException(String message, Throwable cause) {
        super(message, cause);
    }
}
