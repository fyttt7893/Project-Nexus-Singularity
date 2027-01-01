// V9.5：LuckPerms PermissionAttachment 移除回调（真实 Bukkit API 面）。
// R7-11 勘误（P0 #7）：原树内方法名 removeAttachment 系错名。javap 实证（LuckPerms-Bukkit
// 5.5.95 jarinjar LuckPermsPermissionAttachment 常量池 + invokeinterface）：
//   // InterfaceMethod org/bukkit/permissions/PermissionRemovedExecutor.attachmentRemoved:
//   //   (Lorg/bukkit/permissions/PermissionAttachment;)V
// 真实 Bukkit API 即 attachmentRemoved（PermissibleBase.removeAttachment 是其触发方，
// 两者为不同成员）。树内按"只留真实引用形态"归一：接口唯一方法 attachmentRemoved，
// 旧错名无任何树内/池内引用方（全仓 grep 零命中），不保留双形态。
package org.bukkit.permissions;

import nexus.runtime.BehaviorProbe;

public interface PermissionRemovedExecutor {

    /** 真实 Bukkit API：PermissionAttachment 移除时由 PermissibleBase.removeAttachment 回调。 */
    default void attachmentRemoved(PermissionAttachment attachment) {
        BehaviorProbe.record(
                "org.bukkit.permissions.PermissionRemovedExecutor.attachmentRemoved",
                "attachmentRemoved(org.bukkit.permissions.PermissionAttachment)");
    }
}
