package org.bukkit.command;

import java.util.List;

import org.bukkit.plugin.Plugin;

/** 插件命令（plugin.yml commands 段落创建；executor 默认为插件自身）。 */
public final class PluginCommand extends Command {

    private final Plugin owningPlugin;
    private CommandExecutor executor;
    private TabCompleter completer;

    PluginCommand(String name, Plugin owner) {
        super(name);
        this.owningPlugin = owner;
        this.executor = owner instanceof CommandExecutor ? (CommandExecutor) owner : null;
    }

    public static PluginCommand create(String name, Plugin owner) {
        return new PluginCommand(name, owner);
    }

    public Plugin getPlugin() {
        return owningPlugin;
    }

    public CommandExecutor getExecutor() {
        return executor;
    }

    public void setExecutor(CommandExecutor executor) {
        this.executor = executor;
    }

    public TabCompleter getTabCompleter() {
        return completer;
    }

    public void setTabCompleter(TabCompleter completer) {
        this.completer = completer;
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        if (executor == null) {
            sender.sendMessage("This command is not implemented by " + owningPlugin.getName());
            return false;
        }
        if (!testPermission(sender)) {
            return true;
        }
        return executor.onCommand(sender, this, commandLabel, args);
    }

    public java.util.List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        if (completer != null) {
            List<String> out = completer.onTabComplete(sender, this, alias, args);
            return out != null ? out : java.util.Collections.emptyList();
        }
        return java.util.Collections.emptyList();
    }
}
