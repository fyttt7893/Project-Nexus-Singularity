// R7-12：v9.1 桩升级真实事件形态（bukkit_gap_report.md §4-30）——真实 Bukkit
// API：RemoteServerCommandEvent extends ServerCommandEvent（getSender()/
// getCommand() 经继承解决，BukkitPlatformListener 引用面）；原裸 class 自带
// getCommand() 的平行形态废弃。
package org.bukkit.event.server;

import org.bukkit.command.CommandSender;

/**
 * RCON 远程命令事件（真实 Bukkit API：RemoteServerCommandEvent extends
 * ServerCommandEvent）。
 */
public class RemoteServerCommandEvent extends ServerCommandEvent {

    /** 真实 Bukkit 面：构造器（RCON sender + 命令行）。 */
    public RemoteServerCommandEvent(CommandSender sender, String command) {
        super(sender, command);
    }
}
