package org.bukkit.command;

/** 命令发送者（控制台/玩家通用抽象）。 */
public interface CommandSender extends org.bukkit.permissions.Permissible {

    void sendMessage(String message);

    void sendMessage(String[] messages);

    boolean hasPermission(String permission);

    boolean isOp();

    String getName();

    /** R3-7：adventure 组件消息面（SlimeFun 引用）。 */
    default void sendMessage(net.kyori.adventure.text.Component message) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.command.CommandSender.sendMessage",
                "sendMessage(Component)");
    }

    /** Spigot 扩展门面（org.bukkit.command.CommandSender$Spigot 真实类）。 */
    default org.bukkit.command.CommandSender$Spigot spigot() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.command.CommandSender.spigot", "spigot()");
        return new org.bukkit.command.CommandSender$Spigot();
    }
}
