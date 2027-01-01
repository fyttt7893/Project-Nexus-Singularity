// V9.4：CoreProtect ContainerTransactionDispatcher catch 类型（类缺失导致 NoClassDefFoundError）
package org.bukkit.plugin;

public class IllegalPluginAccessException extends RuntimeException {

    public IllegalPluginAccessException(String message) {
        super(message);
    }

    public IllegalPluginAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
