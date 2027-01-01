// R7-12：v9.1 桩升级真实事件形态（bukkit_gap_report.md §4-30 配套）——
// extends Event + implements Cancellable + 真实构造器 (CommandSender,String)，
// 使 RemoteServerCommandEvent 经继承取得 getSender()/getCommand()（§4-30，
// BukkitPlatformListener 引用面）。既有 v9.1 成员（getCommand/setCommand/
// getSender）签名与探针键原样保留。
package org.bukkit.event.server;

import nexus.runtime.BehaviorProbe;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * 服务端命令事件（真实 Bukkit API：ServerCommandEvent extends Event
 * implements Cancellable——控制台/RCON 命令派发前触发）。
 */
public class ServerCommandEvent extends Event implements Cancellable {

    private static final HandlerList handlers = new HandlerList();

    private String __nexus_command;
    private final CommandSender sender;
    private boolean cancelled;

    /** R7-12：真实 Bukkit 面：构造器（sender + 命令行）。 */
    public ServerCommandEvent(CommandSender sender, String command) {
        this.sender = sender;
        this.__nexus_command = command == null ? "" : command;
    }

    public org.bukkit.command.CommandSender getSender() {
        BehaviorProbe.record("org.bukkit.event.server.ServerCommandEvent.getSender", "getSender()");
        return sender;
    }

    public java.lang.String getCommand() {
        return __nexus_command;
    }

    public void setCommand(java.lang.String p0) {
        __nexus_command = p0;
    }

    /** 真实 Bukkit 面：Cancellable 契约。 */
    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    /** 真实 Bukkit 面：Cancellable 契约。 */
    @Override
    public void setCancelled(boolean cancel) {
        BehaviorProbe.record("org.bukkit.event.server.ServerCommandEvent.setCancelled",
                "setCancelled(boolean)");
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.server.ServerCommandEvent.getHandlers", "getHandlers()");
        return handlers;
    }

    /** 树内静态登记表惯例（BukkitKernel.handlerListFor 反射键）。 */
    public static HandlerList getHandlerListStatic() {
        return handlers;
    }
}
