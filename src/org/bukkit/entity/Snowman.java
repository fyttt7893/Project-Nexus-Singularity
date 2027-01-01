// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Snowman
// 引用面：EssentialsX / worldedit-bukkit / worldguard（3j 类级引用）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 雪傀儡。真实 API：Snowman extends Golem；无鞘（derp）状态为自有面。
 */
public class Snowman extends org.bukkit.entity.Golem {
    private boolean __nexus_derp;

    /** 是否无南瓜头（真实语义：sheared 状态，默认未剪）。 */
    public boolean isDerp() {
        BehaviorProbe.record("org.bukkit.entity.Snowman.isDerp", "isDerp()");
        return __nexus_derp;
    }

    public void setDerp(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.Snowman.setDerp", "setDerp(boolean)");
        __nexus_derp = p0;
    }
}
