// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Ghast
// 引用面：CoreProtect-CE（类级引用）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 恶魂。真实 API：Ghast extends Flying；充能状态为自有面。
 */
public class Ghast extends org.bukkit.entity.Flying {
    private boolean __nexus_charging;

    /** 是否正在充能（真实语义：攻击前摇状态，默认未充能）。 */
    public boolean isCharging() {
        BehaviorProbe.record("org.bukkit.entity.Ghast.isCharging", "isCharging()");
        return __nexus_charging;
    }

    public void setCharging(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.Ghast.setCharging", "setCharging(boolean)");
        __nexus_charging = p0;
    }
}
