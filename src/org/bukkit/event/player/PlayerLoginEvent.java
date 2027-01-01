// R7-12：v9.1 桩升级真实事件形态（bukkit_gap_report.md §4-13/#14）——补
// disallow(Result,String)/getResult()（LuckPerms BukkitConnectionListener 玩家
// join 路径 NSME 源）；并按 SA-6-12 继承归一口径 extends Event
// （BukkitKernel.registerEvents 仅收 Event 子类，原裸 class 形态 @EventHandler
// 方法不入注册链）。既有 v9.1 成员（allow/getAddress/getPlayer/
// kickMessage(Component)/setKickMessage(String)）签名与探针键原样保留。
package org.bukkit.event.player;

import java.net.InetAddress;

import nexus.runtime.BehaviorProbe;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * 玩家登录事件（真实 Bukkit API：extends Event；登录线程完成校验后触发）。
 */
public class PlayerLoginEvent extends Event {

    private static final HandlerList handlers = new HandlerList();

    private PlayerLoginEvent$Result result = PlayerLoginEvent$Result.ALLOWED;
    private String message = "";
    private final Player player;
    private final String hostname;
    private final InetAddress address;
    private final InetAddress realAddress;

    /** 真实 Bukkit 面：废弃单参构造（保留兼容签名）。 */
    @Deprecated
    public PlayerLoginEvent(final Player player) {
        this(player, "", null, null);
    }

    /** 真实 Bukkit 面：废弃双参构造（保留兼容签名）。 */
    @Deprecated
    public PlayerLoginEvent(final Player player, final InetAddress address) {
        this(player, "", address, address);
    }

    /** 真实 Bukkit 面：现代构造（player + hostname + address）。 */
    public PlayerLoginEvent(final Player player, final String hostname, final InetAddress address) {
        this(player, hostname, address, address);
    }

    /** 真实 Bukkit 面：Paper 四参构造（realAddress 与 address 可分离）。 */
    public PlayerLoginEvent(final Player player, final String hostname,
            final InetAddress address, final InetAddress realAddress) {
        this.player = player;
        this.hostname = hostname == null ? "" : hostname;
        this.address = address;
        this.realAddress = realAddress;
    }

    /** 真实 Bukkit 面：允许登录（清拒绝态）。 */
    public void allow() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.allow", "allow()");
        this.result = PlayerLoginEvent$Result.ALLOWED;
        this.message = "";
    }

    /** R7-12：真实 Bukkit 面——拒绝登录并附原因（#13，LuckPerms disallow NSME 源）。 */
    public void disallow(final PlayerLoginEvent$Result result, final String message) {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.disallow",
                "disallow(PlayerLoginEvent$Result,String)");
        this.result = result == null ? PlayerLoginEvent$Result.KICK_OTHER : result;
        this.message = message == null ? "" : message;
    }

    /** R7-12：真实 Bukkit 面——当前登录结果（#14，LuckPerms getResult NSME 源）。 */
    public PlayerLoginEvent$Result getResult() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getResult", "getResult()");
        return result;
    }

    /** 真实 Bukkit 面：拒绝时展示的消息。 */
    public String getMessage() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getMessage", "getMessage()");
        return message;
    }

    /** 真实 Bukkit 面：设置拒绝消息。 */
    public void setMessage(String message) {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.setMessage",
                "setMessage(String)");
        this.message = message == null ? "" : message;
    }

    /** v9.1 引用面保留（旧名兼容：Paper 前 setKickMessage）。 */
    public void setKickMessage(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.setKickMessage", "setKickMessage(java.lang.String)");
        setMessage(p0);
    }

    /** 真实 Bukkit 面：玩家连接时使用的 hostname。 */
    public String getHostname() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getHostname", "getHostname()");
        return hostname;
    }

    public java.net.InetAddress getAddress() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getAddress", "getAddress()");
        return address;
    }

    /** 真实 Bukkit 面：Paper 直连地址（代理场景与 hostname 解析地址分离）。 */
    public java.net.InetAddress getRealAddress() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getRealAddress",
                "getRealAddress()");
        return realAddress;
    }

    public org.bukkit.entity.Player getPlayer() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getPlayer", "getPlayer()");
        return player;
    }

    /** v9.1 引用面保留（Paper adventure 拒绝消息写入——留痕面）。 */
    public void kickMessage(net.kyori.adventure.text.Component p0) {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.kickMessage", "kickMessage(net.kyori.adventure.text.Component)");
    }

    @Override
    public HandlerList getHandlers() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerLoginEvent.getHandlers", "getHandlers()");
        return handlers;
    }

    /** 树内静态登记表惯例（BukkitKernel.handlerListFor 反射键）。 */
    public static HandlerList getHandlerListStatic() {
        return handlers;
    }
}
