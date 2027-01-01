// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Shulker
// 引用面：CoreProtect-CE（类级引用）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 潜影贝。真实 API：Shulker extends Golem；甲壳开合度为自有面。
 */
public class Shulker extends org.bukkit.entity.Golem {
    private float __nexus_peek;

    /** 甲壳开合度（真实语义：0.0 全闭 ~ 1.0 全开，默认全闭）。 */
    public float getPeek() {
        BehaviorProbe.record("org.bukkit.entity.Shulker.getPeek", "getPeek()");
        return __nexus_peek;
    }

    public void setPeek(float p0) {
        BehaviorProbe.record("org.bukkit.entity.Shulker.setPeek", "setPeek(float)");
        __nexus_peek = p0;
    }
}
