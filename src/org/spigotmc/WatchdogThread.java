// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.spigotmc.WatchdogThread
// 引用面：worldedit-bukkit×3（22 refs；成员级：invokestatic tick()V——看门狗喂狗面）。
package org.spigotmc;

import nexus.runtime.BehaviorProbe;

/**
 * Spigot 看门狗线程。真实 API：WatchdogThread extends Thread；tick() 为静态
 * 喂狗口（worldedit 以 invokestatic 调用，22 处）。
 */
public class WatchdogThread extends java.lang.Thread {

    private static volatile long __nexus_lastTick = 0L;

    public WatchdogThread(long timeout, boolean restart) {
        BehaviorProbe.record("org.spigotmc.WatchdogThread.<init>",
                "<init>(long,boolean)");
    }

    /** 喂狗（真实逻辑：刷新最近活跃时间戳）。 */
    public static void tick() {
        BehaviorProbe.record("org.spigotmc.WatchdogThread.tick", "tick()");
        __nexus_lastTick = System.currentTimeMillis();
    }

    /** 最近一次喂狗时间戳（真实逻辑：喂狗状态回读）。 */
    public static long lastTick() {
        BehaviorProbe.record("org.spigotmc.WatchdogThread.lastTick", "lastTick()");
        return __nexus_lastTick;
    }
}
