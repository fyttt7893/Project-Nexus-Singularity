package org.bukkit.plugin;

/**
 * org.bukkit.plugin.InvalidDescriptionException（真实 Bukkit API：PluginLoader.loadDescription
 * 声明抛出）。R1-7 新增：PluginLoader 接口族补全（plugin.yml 缺失/不可读的契约异常）。
 */
public class InvalidDescriptionException extends Exception {

    public InvalidDescriptionException(String message) {
        super(message);
    }

    public InvalidDescriptionException(Throwable cause) {
        super(cause);
    }

    public InvalidDescriptionException(String message, Throwable cause) {
        super(message, cause);
    }
}
