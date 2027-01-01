// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.event.player.PlayerSignOpenEvent$Cause
// 引用面：EssentialsX（成员级：getstatic Cause.INTERACT）。
package org.bukkit.event.player;

import nexus.runtime.BehaviorProbe;

/**
 * 打开动因（真实枚举面：COMMAND / INTERACT / UNKNOWN / OTHER）。
 * 按本仓嵌套类命名约定以「宿主$成员」顶层类落地，常量为真实例（非 null 占位），
 * values() 返回真数组。
 */
public class PlayerSignOpenEvent$Cause {

    private final java.lang.String __nexus_name;

    private PlayerSignOpenEvent$Cause(java.lang.String name) {
        __nexus_name = name;
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent$Cause.<init>",
                "<init>(String)");
    }

    public static final org.bukkit.event.player.PlayerSignOpenEvent$Cause COMMAND =
            new org.bukkit.event.player.PlayerSignOpenEvent$Cause("COMMAND");

    public static final org.bukkit.event.player.PlayerSignOpenEvent$Cause INTERACT =
            new org.bukkit.event.player.PlayerSignOpenEvent$Cause("INTERACT");

    public static final org.bukkit.event.player.PlayerSignOpenEvent$Cause UNKNOWN =
            new org.bukkit.event.player.PlayerSignOpenEvent$Cause("UNKNOWN");

    public static final org.bukkit.event.player.PlayerSignOpenEvent$Cause OTHER =
            new org.bukkit.event.player.PlayerSignOpenEvent$Cause("OTHER");

    public static org.bukkit.event.player.PlayerSignOpenEvent$Cause[] values() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent$Cause.values",
                "values()");
        return new org.bukkit.event.player.PlayerSignOpenEvent$Cause[] {
                COMMAND, INTERACT, UNKNOWN, OTHER };
    }

    public java.lang.String name() {
        BehaviorProbe.record("org.bukkit.event.player.PlayerSignOpenEvent$Cause.name",
                "name()");
        return __nexus_name;
    }

    @Override
    public java.lang.String toString() {
        return name();
    }
}
