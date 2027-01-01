// R7-12：v9.1 空类升级真实枚举（bukkit_gap_report.md §4-12）——原空 class 形态
// 无任何常量，LuckPerms BukkitConnectionListener 的 getstatic
// PlayerLoginEvent$Result.ALLOWED / KICK_OTHER（连接拒绝链）为 NSFE 源。
// 真实 Bukkit API：PlayerLoginEvent$Result 为 enum（枚举序与真实一致；
// values() 由编译器生成真数组）。单独文件承载二进制名
// org.bukkit.event.player.PlayerLoginEvent$Result（树内 Outer$Inner 惯例）。
package org.bukkit.event.player;

/**
 * 登录结果（真实 Bukkit API：PlayerLoginEvent 嵌套枚举 Result）。
 *
 * <ul>
 *   <li>ALLOWED —— 允许登录</li>
 *   <li>KICK_FULL —— 服务器已满拒绝</li>
 *   <li>KICK_BANNED —— 封禁拒绝</li>
 *   <li>KICK_WHITELIST —— 白名单外拒绝</li>
 *   <li>KICK_OTHER —— 其他原因拒绝</li>
 * </ul>
 */
public enum PlayerLoginEvent$Result {
    /** 真实枚举序（Bukkit 源码同序）。 */
    ALLOWED,
    KICK_FULL,
    KICK_BANNED,
    KICK_WHITELIST,
    KICK_OTHER
}
