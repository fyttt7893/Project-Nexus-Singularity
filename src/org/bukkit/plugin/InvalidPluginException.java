package org.bukkit.plugin;

/**
 * org.bukkit.plugin.InvalidPluginException（真实 Bukkit API：PluginLoader.loadPlugin 声明抛出）。
 * R1-7 新增：PluginLoader 接口族补全——v9.1 生成面缺失，插件字节码引用
 * PluginLoader.loadPlugin(File) 签名时需本类型在 catch 表内。
 */
public class InvalidPluginException extends Exception {

    public InvalidPluginException(String message) {
        super(message);
    }

    public InvalidPluginException(Throwable cause) {
        super(cause);
    }

    public InvalidPluginException(String message, Throwable cause) {
        super(message, cause);
    }
}
