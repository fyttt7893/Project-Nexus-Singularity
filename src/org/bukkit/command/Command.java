package org.bukkit.command;

/** Bukkit 命令模型（真实 API 面：插件字节码直接引用这些成员）。 */
public abstract class Command {

    private final String name;
    private String description = "";
    private String usageMessage;
    private String permission;
    private String permissionMessage;
    private final java.util.List<String> aliases = new java.util.ArrayList<>();

    protected Command(String name) {
        this.name = name;
        this.usageMessage = "/" + name;
    }

    public String getName() {
        return name;
    }

    /** V9.2：Bukkit 真实 API（LuckPerms commodore 真实调用）。 */
    public String getLabel() {
        return name;
    }

    /** V9.2：Bukkit 真实 API（LuckPerms commodore 真实调用）。 */
    public java.util.List<String> getAliases() {
        return aliases;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description;
    }

    public String getUsage() {
        return usageMessage;
    }

    public void setUsage(String usage) {
        this.usageMessage = usage == null ? "" : usage;
    }

    public String getPermission() {
        return permission;
    }

    public void setPermission(String permission) {
        this.permission = permission;
    }

    public String getPermissionMessage() {
        return permissionMessage;
    }

    public void setPermissionMessage(String permissionMessage) {
        this.permissionMessage = permissionMessage;
    }

    public boolean testPermission(CommandSender target) {
        if (permission == null || permission.isEmpty() || target.hasPermission(permission)) {
            return true;
        }
        if (permissionMessage == null) {
            target.sendMessage("I'm sorry, but you do not have permission to perform this command.");
        } else if (!permissionMessage.isEmpty()) {
            target.sendMessage(permissionMessage);
        }
        return false;
    }

    /** 执行入口（子类实现；PluginCommand 转发到 executor）。 */
    public abstract boolean execute(CommandSender sender, String commandLabel, String[] args);
}
