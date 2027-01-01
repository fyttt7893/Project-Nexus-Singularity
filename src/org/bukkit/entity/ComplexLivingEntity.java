// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.entity.ComplexLivingEntity
// 引用面：CoreProtect-CE（类级引用——末影龙宿主链）。
package org.bukkit.entity;

/**
 * 复合生命体分类标记（末影龙宿主）。真实 API：ComplexLivingEntity extends Mob，
 * 无自有方法面——分段实体经 ComplexEntityPart 承载。
 */
public class ComplexLivingEntity extends org.bukkit.entity.Mob {
}
