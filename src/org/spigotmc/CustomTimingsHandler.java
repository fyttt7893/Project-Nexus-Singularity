// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.spigotmc.CustomTimingsHandler
// 引用面：worldedit-bukkit（成员级：new CustomTimingsHandler(String) +
// startTiming()V + stopTiming()V）。
package org.spigotmc;

import nexus.runtime.BehaviorProbe;

/**
 * Spigot 自定义计时器。真实 API：CustomTimingsHandler——命名计时的启停为
 * 自有面；本桩以 System.nanoTime 累计真实耗时（可回读）。
 */
public class CustomTimingsHandler {

    private final java.lang.String __nexus_name;
    private long __nexus_start;
    private long __nexus_total;
    private long __nexus_count;

    public CustomTimingsHandler(java.lang.String name) {
        __nexus_name = name;
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.<init>", "<init>(String)");
    }

    /** 开始计时（真实逻辑：记录起始纳秒）。 */
    public void startTiming() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.startTiming", "startTiming()");
        __nexus_start = System.nanoTime();
    }

    /** 结束计时（真实逻辑：累计耗时与次数，未启动时幂等）。 */
    public void stopTiming() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.stopTiming", "stopTiming()");
        if (__nexus_start != 0L) {
            __nexus_total += System.nanoTime() - __nexus_start;
            __nexus_count++;
            __nexus_start = 0L;
        }
    }

    /** 累计耗时纳秒（真实逻辑：状态回读）。 */
    public long getTotalTime() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.getTotalTime",
                "getTotalTime()");
        return __nexus_total;
    }

    /** 计时次数（真实逻辑：状态回读）。 */
    public long getTimingCount() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.getTimingCount",
                "getTimingCount()");
        return __nexus_count;
    }

    /** 计时器名（真实逻辑：构造期状态回读）。 */
    public java.lang.String getName() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.getName", "getName()");
        return __nexus_name;
    }

    /** 重置累计（真实逻辑：状态清零）。 */
    public void reset() {
        BehaviorProbe.record("org.spigotmc.CustomTimingsHandler.reset", "reset()");
        __nexus_total = 0L;
        __nexus_count = 0L;
        __nexus_start = 0L;
    }
}
