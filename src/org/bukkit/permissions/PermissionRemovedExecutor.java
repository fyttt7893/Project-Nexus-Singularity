// V9.5：LuckPerms PermissionAttachment 移除回调（真实 Bukkit API 面）
package org.bukkit.permissions;

import nexus.runtime.BehaviorProbe;

public interface PermissionRemovedExecutor {

    default void removeAttachment(PermissionAttachment attachment) {
        BehaviorProbe.record("org.bukkit.permissions.PermissionRemovedExecutor.removeAttachment",
                "removeAttachment(org.bukkit.permissions.PermissionAttachment)");
    }
}
