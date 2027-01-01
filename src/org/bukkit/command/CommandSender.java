package org.bukkit.command;

/** 命令发送者（控制台/玩家通用抽象）。 */
public interface CommandSender extends org.bukkit.permissions.Permissible {

    void sendMessage(String message);

    void sendMessage(String[] messages);

    boolean hasPermission(String permission);

    boolean isOp();

    String getName();
}
