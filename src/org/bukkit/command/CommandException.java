// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.command.CommandException
// 引用面：worldedit-bukkit（2 refs——异常捕获面）。
package org.bukkit.command;

/**
 * 指令执行异常。真实 API：CommandException extends RuntimeException——
 * 四构造器全量真实签名（异常链透传）。
 */
public class CommandException extends RuntimeException {

    public CommandException() {
        super();
    }

    public CommandException(String message) {
        super(message);
    }

    public CommandException(String message, Throwable cause) {
        super(message, cause);
    }

    public CommandException(Throwable cause) {
        super(cause);
    }
}
