package org.bukkit.command;

/**
 * RCON 远程控制台发送者（真实 Bukkit API：interface extends ConsoleCommandSender）。
 *
 * R7-12 bukkit_gap_report.md §4-27：类缺位补齐——FoliaSchedulerAdapter
 * instanceof 分派（RCON 视同全局区调度）与 BukkitSenderFactory 类引用面。
 * 纯标记接口（真实 Bukkit 同构——无独有成员，身份区分由 instanceof 承载）。
 */
public interface RemoteConsoleCommandSender extends ConsoleCommandSender {
}
