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

    // SA-8.15 审计结论（未在此落 sendMessage(ComponentLike) default，原因如下，javac 21 实证）：
    //   org.bukkit.entity.Player 同时 extends CommandSender 与 net.kyori.adventure.audience.Audience，
    //   而 Audience 已带同签名 default sendMessage(ComponentLike)。若本接口也声明 default，则
    //   Player「inherits unrelated defaults for sendMessage(ComponentLike) from types CommandSender
    //   and Audience」编译失败（Player.sendMessage(Component) 的显式覆写正是同一原因）；若改为
    //   abstract，则仅实现 String 面的 BlockCommandSender（及任何匿名/桩实现）缺实现编译失败，
    //   Player 侧同样报 Audience/CommandSender 不兼容。
    //   → 须与 Player.java 同步改：Player 增 `@Override default void sendMessage(ComponentLike m)
    //   { sendMessage(m == null ? null : m.asComponent()); }`，随后本接口即可补同体 default。
    //   详见 progress/round_8_agent_15.md REQUESTS。

    /** Spigot 扩展门面（org.bukkit.command.CommandSender$Spigot 真实类）。 */
    default org.bukkit.command.CommandSender$Spigot spigot() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.command.CommandSender.spigot", "spigot()");
        return new org.bukkit.command.CommandSender$Spigot();
    }
}
