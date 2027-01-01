// R6-12 继承链归一重做（SA-5.5 回滚后）：真实 Bukkit API 形态定形。
// javap 证据（lib 池常量池 InterfaceMethodref）：AnimalTamer 仅 getName ×1——
// 真实 API 即最小接口（getName/getUniqueId 两契约），去掉历史生成版带入的
// Player 形成员（hasPermission/getDisplayName/isOnline 等，SA-5.5 41 错根因①：
// 与 LivingEntity/Permissible 链形成 unrelated defaults 冲突）。
package org.bukkit.entity;

import java.util.UUID;

/**
 * 驯服者契约（真实 Bukkit API：org.bukkit.entity.AnimalTamer 最小接口）。
 * 人类玩家（HumanEntity）/离线玩家均以本接口为唯一超型提供属主身份。
 */
public interface AnimalTamer {

    /** 属主名（真实 API 契约；池内 invokeinterface 证据 ×1）。 */
    String getName();

    /** 属主稳定唯一标识（真实 API 契约）。 */
    UUID getUniqueId();
}
