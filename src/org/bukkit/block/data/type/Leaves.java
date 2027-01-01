// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.block.data.type.Leaves
// 引用面：CoreProtect-CE（成员级：invokeinterface Leaves.isPersistent()Z）。
package org.bukkit.block.data.type;

import nexus.runtime.BehaviorProbe;

/**
 * 树叶方块数据。真实 API：interface Leaves extends BlockData——持久态为自有面。
 * 成员级证据为 InterfaceMethodref（invokeinterface）——按真实 API 保持接口形态，
 * default 方法承载行为探针（无状态层：恒非持久，留痕调用事实）。
 */
public interface Leaves {

    /** 是否玩家种植的持久树叶（真实语义：非自然衰减标记，默认非持久）。 */
    default boolean isPersistent() {
        BehaviorProbe.record("org.bukkit.block.data.type.Leaves.isPersistent",
                "isPersistent()");
        return false;
    }

    default void setPersistent(boolean p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.Leaves.setPersistent",
                "setPersistent(boolean)");
    }
}
