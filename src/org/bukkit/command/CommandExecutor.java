package org.bukkit.command;

/** 命令执行器（插件在 onEnable 中 setExecutor 注入真实逻辑）。 */
@FunctionalInterface
public interface CommandExecutor {

    boolean onCommand(CommandSender sender, Command command, String label, String[] args);
}
