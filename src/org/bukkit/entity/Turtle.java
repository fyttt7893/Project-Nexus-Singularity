// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Turtle
// 引用面：CoreProtect-CE（类级引用）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 海龟。真实 API：Turtle extends Animals；产卵/归巢为自有状态面。
 */
public class Turtle extends org.bukkit.entity.Animals {
    private boolean __nexus_hasEgg;

    public boolean hasEgg() {
        BehaviorProbe.record("org.bukkit.entity.Turtle.hasEgg", "hasEgg()");
        return __nexus_hasEgg;
    }

    public void setHasEgg(boolean p0) {
        BehaviorProbe.record("org.bukkit.entity.Turtle.setHasEgg", "setHasEgg(boolean)");
        __nexus_hasEgg = p0;
    }

    /** 是否正归巢产卵（无路径层，桩面恒 false——留痕调用事实）。 */
    public boolean isGoingHome() {
        BehaviorProbe.record("org.bukkit.entity.Turtle.isGoingHome", "isGoingHome()");
        return false;
    }

    /** 是否正在挖沙产卵（同上，恒 false）。 */
    public boolean isDigging() {
        BehaviorProbe.record("org.bukkit.entity.Turtle.isDigging", "isDigging()");
        return false;
    }

    /** 是否已有出生点家（无位置层，恒 false）。 */
    public boolean hasHome() {
        BehaviorProbe.record("org.bukkit.entity.Turtle.hasHome", "hasHome()");
        return false;
    }
}
