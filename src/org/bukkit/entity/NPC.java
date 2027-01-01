// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.NPC
// 引用面：EssentialsX / worldguard（2j 类级引用——村民/商贩 NPC 判定）。
package org.bukkit.entity;

/**
 * 非玩家角色分类标记（村民/流浪商人宿主链）。真实 API：NPC extends Creature，
 * 无自有方法面。
 */
public class NPC extends org.bukkit.entity.Creature {
}
