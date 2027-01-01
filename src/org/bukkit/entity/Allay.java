// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Allay
// 引用面：CoreProtect-CE（类级引用）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 悦灵。真实 API：Allay extends Flying；舞蹈/复制为自有状态面。
 */
public class Allay extends org.bukkit.entity.Flying {
    private boolean __nexus_dancing;
    private boolean __nexus_canDuplicate;
    private long __nexus_duplicateCooldown;

    public boolean isDancing() {
        BehaviorProbe.record("org.bukkit.entity.Allay.isDancing", "isDancing()");
        return __nexus_dancing;
    }

    public void setDancing(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.Allay.setDancing", "setDancing(boolean)");
        __nexus_dancing = p0;
    }

    public boolean canDuplicate() {
        BehaviorProbe.record("org.bukkit.entity.Allay.canDuplicate", "canDuplicate()");
        return __nexus_canDuplicate;
    }

    public void setCanDuplicate(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.Allay.setCanDuplicate", "setCanDuplicate(boolean)");
        __nexus_canDuplicate = p0;
    }

    public long getDuplicateCooldown() {
        BehaviorProbe.record("org.bukkit.entity.Allay.getDuplicateCooldown", "getDuplicateCooldown()");
        return __nexus_duplicateCooldown;
    }

    public void setDuplicateCooldown(long p0) {
        BehaviorProbe.record("org.bukkit.entity.Allay.setDuplicateCooldown",
                "setDuplicateCooldown(long)");
        __nexus_duplicateCooldown = p0;
    }
}
