// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.Ambient
// 引用面：EssentialsX / worldedit-bukkit×3 / worldguard（5j 类级引用——instanceof 分类宿主）。
package org.bukkit.entity;

/**
 * 环境型生物分类标记（蝙蝠/幻翼宿主链）。真实 API：Ambient extends Mob，
 * 无自有方法面——分类语义由继承链承载。
 */
public class Ambient extends org.bukkit.entity.Mob {
}
