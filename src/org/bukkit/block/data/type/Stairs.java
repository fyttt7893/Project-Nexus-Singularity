// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.block.data.type.Stairs
// 引用面：CoreProtect-CE（4 refs——楼梯形状面）；嵌套 Stairs$Shape 桩已存在，
// 本轮补宿主（消除 InnerClasses 外层项解析 NCDFE）。
package org.bukkit.block.data.type;

import nexus.runtime.BehaviorProbe;

/**
 * 楼梯方块数据。真实 API：Stairs extends Bisected, Directional——形状面为自有。
 */
public class Stairs extends org.bukkit.block.data.BlockData {
    private org.bukkit.block.data.type.Stairs$Shape __nexus_shape;

    public org.bukkit.block.data.type.Stairs$Shape getShape() {
        BehaviorProbe.record("org.bukkit.block.data.type.Stairs.getShape", "getShape()");
        return __nexus_shape;
    }

    public void setShape(org.bukkit.block.data.type.Stairs$Shape p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.Stairs.setShape",
                "setShape(Stairs$Shape)");
        __nexus_shape = p0;
    }
}
