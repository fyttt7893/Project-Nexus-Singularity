// v6 补全：LuckPerms BukkitConnectionListener 真实引用面（v6 冒烟 NCDFE：
// BukkitKernel$SimplePluginManager 注册 AsyncPlayerPreLoginEvent 监听时缺类）。
// 真实 Bukkit API 形态（事件 + 结果枚举 + 名字/UUID/地址访问器）。
package org.bukkit.event.player;

import java.net.InetAddress;
import java.util.UUID;

import nexus.runtime.BehaviorProbe;

/**
 * 异步预登录事件（真实 Bukkit 语义：登录线程先于 PlayerLoginEvent 触发）。
 */
public class AsyncPlayerPreLoginEvent extends org.bukkit.event.Event {

    /** 真实枚举：登录结果。 */
    public enum Result {
        ALLOWED,
        KICK_FULL,
        KICK_BANNED,
        KICK_WHITELIST,
        KICK_OTHER
    }

    private final String name;
    private final InetAddress ipAddress;
    private final UUID uniqueId;
    private Result result;
    private String kickMessage;

    public AsyncPlayerPreLoginEvent(String name, InetAddress ipAddress, UUID uniqueId) {
        this.name = name;
        this.ipAddress = ipAddress;
        this.uniqueId = uniqueId;
        this.result = Result.ALLOWED;
        this.kickMessage = "You are not allowed to log in to this server";
    }

    public AsyncPlayerPreLoginEvent(String name, InetAddress ipAddress) {
        this(name, ipAddress, null);
    }

    public String getName() {
        return name;
    }

    public UUID getUniqueId() {
        return uniqueId;
    }

    public InetAddress getAddress() {
        return ipAddress;
    }

    /** 真实 Bukkit 面：老方法名（兼容引用）。 */
    public InetAddress getIpAddress() {
        return ipAddress;
    }

    /** R7-12：真实 Bukkit 面——现代命名 getLoginResult()（bukkit_gap_report.md
     *  §4-15，LuckPerms BukkitConnectionListener NSME 源）。 */
    public Result getLoginResult() {
        BehaviorProbe.record("org.bukkit.event.player.AsyncPlayerPreLoginEvent.getLoginResult",
                "getLoginResult()");
        return result;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result == null ? Result.ALLOWED : result;
    }

    /** R7-12：真实 Bukkit 面——disallow(Result,String)（bukkit_gap_report.md
     *  §4-16，LuckPerms 连接拒绝链 NSME 源）。 */
    public void disallow(Result result, String message) {
        BehaviorProbe.record("org.bukkit.event.player.AsyncPlayerPreLoginEvent.disallow",
                "disallow(Result,String)");
        this.result = result == null ? Result.KICK_OTHER : result;
        setKickMessage(message);
    }

    /** 真实 Bukkit 面：老方法名（兼容引用）。 */
    public void setLoginResult(Result result) {
        setResult(result);
    }

    public String getKickMessage() {
        return kickMessage;
    }

    public void setKickMessage(String kickMessage) {
        this.kickMessage = kickMessage == null ? this.kickMessage : kickMessage;
    }

    /** 真实 Bukkit 面：老方法名（兼容引用）。 */
    public String getKickMessage(String deprecated) {
        return kickMessage;
    }

    @Override
    public org.bukkit.event.HandlerList getHandlers() {
        return handlers;
    }

    public static org.bukkit.event.HandlerList getHandlerListStatic() {
        return handlers;
    }

    private static final org.bukkit.event.HandlerList handlers = new org.bukkit.event.HandlerList();
}
