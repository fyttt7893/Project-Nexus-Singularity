// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.WaterMob
// 引用面：EssentialsX / worldedit-bukkit×3（4j 类级引用——水生分类 instanceof）。
package org.bukkit.entity;

/**
 * 水生生物分类标记（鱿鱼/鱼类宿主链）。真实 API：WaterMob extends Mob，
 * 无自有方法面——分类语义由继承链承载。
 */
public class WaterMob extends org.bukkit.entity.Mob {
}
