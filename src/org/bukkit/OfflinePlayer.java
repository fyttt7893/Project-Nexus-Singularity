// R6-12 继承链归一重做（SA-5.5 回滚后）：真实 Bukkit API 形态定形。
// 真实 API：interface OfflinePlayer extends AnimalTamer, ServerOperator（Spigot）；
// PlayerProfile 相关面：getPlayerProfile()（profile.PlayerProfile）。
// javap 证据（lib 池 InterfaceMethodref · OfflinePlayer 面）：getName ×22、
// getUniqueId ×21、getPlayer ×12、isOnline ×5、hasPlayedBefore ×1、isConnected ×1。
// 历史生成版 implements Permissible/Player 伪面剔除——hasPermission 权限面单点
// 归 Permissible 链（SA-5.5 41 错根因②：本类接口化后 Server.getOfflinePlayer
// 仍 new——已同步改 null 查找语义）。
package org.bukkit;

import nexus.runtime.BehaviorProbe;
import java.util.UUID;

/**
 * 离线玩家契约（真实 Bukkit API：org.bukkit.OfflinePlayer extends AnimalTamer,
 * ServerOperator）。
 * 生命周期：纯接口（无实例）；获取途径 Server#getOfflinePlayer 为查找语义——
 * 未命中返 null（R6-12，同 R3 集成模式）。
 */
public interface OfflinePlayer extends org.bukkit.entity.AnimalTamer,
        org.bukkit.permissions.ServerOperator {

    default org.bukkit.entity.Player getPlayer() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getPlayer", "getPlayer()");
        return null;
    }

    default boolean isOnline() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.isOnline", "isOnline()");
        return false;
    }

    default boolean hasPlayedBefore() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.hasPlayedBefore",
                "hasPlayedBefore()");
        return false;
    }

    default boolean isConnected() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.isConnected", "isConnected()");
        return false;
    }

    default boolean isBanned() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.isBanned", "isBanned()");
        return false;
    }

    default void setWhitelisted(boolean value) {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.setWhitelisted",
                "setWhitelisted(boolean)");
    }

    default org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getLocation", "getLocation()");
        return null;
    }

    default org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getWorld", "getWorld()");
        return null;
    }

    default java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.serialize", "serialize()");
        return null;
    }

    /** PlayerProfile 相关面（真实 API 1.18+：经 profile 服务解析；桩环境无档案服务返 null）。 */
    default org.bukkit.profile.PlayerProfile getPlayerProfile() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getPlayerProfile",
                "getPlayerProfile()");
        return null;
    }

    // ---- 既有引用面保留（历史生成版携带；池内 OfflinePlayer 型接收面无此调用，
    //      保留为兼容面——真实 API 不含，超型无 Permissible 故无冲突）----

    default void sendMessage(String message) {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.sendMessage", "sendMessage(String)");
    }

    default void sendMessage(String[] messages) {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.sendMessage", "sendMessage(String[])");
    }

    default boolean hasPermission(String permission) {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.hasPermission",
                "hasPermission(String)");
        return false;
    }

    default boolean isOp() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.isOp", "isOp()");
        return false;
    }

    default String getName() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getName", "getName()");
        return null;
    }

    default UUID getUniqueId() {
        BehaviorProbe.record("org.bukkit.OfflinePlayer.getUniqueId", "getUniqueId()");
        return null;
    }
}
