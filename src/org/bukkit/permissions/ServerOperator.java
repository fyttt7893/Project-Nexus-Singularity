// V9.4：Bukkit 真实 API 面——ServerOperator 是接口（LuckPerms CommandBlockServerOperator 实现）
package org.bukkit.permissions;

public interface ServerOperator {

    boolean isOp();

    void setOp(boolean value);
}
