package org.bukkit.permissions;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 权限模型（R7-11：真实 Bukkit API 形态归一）。
 *
 * javap 证据（LuckPerms-Bukkit-5.5.95 jarinjar 常量池引用面）：
 *   // Method org/bukkit/permissions/Permission.getName:()Ljava/lang/String;
 *   // Method org/bukkit/permissions/Permission.getChildren:()Ljava/util/Map;
 *   // Method org/bukkit/permissions/Permission.getDefault:()
 *   //   Lorg/bukkit/permissions/PermissionDefault;
 * getDefault() 返回类型按真实 Bukkit API 定形为 PermissionDefault（原树内返回
 * DefaultPermissionLevel 的错位描述符即 NSME 源——本轮勘误）。
 */
public class Permission {

    /** V9.5-R2 历史形态保留（树内无外部引用方，仅本类兼容面）。 */
    public static enum DefaultPermissionLevel {
        OP("op"),
        NOT_OP("not op"),
        TRUE("true"),
        FALSE("false");

        private final String label;

        DefaultPermissionLevel(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        /** V9.5-R2：PermissionDefault（桩静态域可空）-> 枚举级映射。 */
        public static DefaultPermissionLevel fromPermissionDefault(
                org.bukkit.permissions.PermissionDefault d) {
            if (d == null) {
                return TRUE;
            }
            switch (String.valueOf(d)) {
                case "FALSE": return FALSE;
                case "OP": return OP;
                case "NOT_OP": return NOT_OP;
                default: return TRUE;
            }
        }
    }

    private final String name;
    private final String description;
    private final PermissionDefault defaultLevel;
    /** 子权限表（真实 Bukkit：getChildren() 返回本活表；LuckPermsPermissionMap 包装）。 */
    private final Map<String, Boolean> children = new LinkedHashMap<>();

    public Permission(String name) {
        this(name, (String) null, (PermissionDefault) null);
    }

    /** V9.5-R2：LuckPerms performFinalSetup 真实签名。 */
    public Permission(String name,
            org.bukkit.permissions.PermissionDefault defaultValue) {
        this(name, (String) null, defaultValue);
    }

    public Permission(String name, String description) {
        this(name, description, (PermissionDefault) null);
    }

    /** V9.5-R2 历史三参形态保留（DefaultPermissionLevel -> PermissionDefault 内部映射）。 */
    public Permission(String name, String description, DefaultPermissionLevel defaultLevel) {
        this(name, description, toPermissionDefault(defaultLevel));
    }

    /** 真实 Bukkit API：name/description/defaultValue 三参。 */
    public Permission(String name, String description, PermissionDefault defaultValue) {
        this(name, description, defaultValue, null);
    }

    /** 真实 Bukkit API：children 表随构注入（defensive copy，null 安全）。 */
    public Permission(String name, String description, PermissionDefault defaultValue,
            Map<String, Boolean> children) {
        this.name = name != null ? name : "unknown";
        this.description = description == null ? "" : description;
        this.defaultLevel = defaultValue == null ? PermissionDefault.TRUE : defaultValue;
        if (children != null) {
            this.children.putAll(children);
        }
    }

    private static PermissionDefault toPermissionDefault(DefaultPermissionLevel level) {
        if (level == DefaultPermissionLevel.OP) {
            return PermissionDefault.OP;
        }
        if (level == DefaultPermissionLevel.NOT_OP) {
            return PermissionDefault.NOT_OP;
        }
        if (level == DefaultPermissionLevel.FALSE) {
            return PermissionDefault.FALSE;
        }
        return PermissionDefault.TRUE;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    /** R7-11 描述符勘误：真实 Bukkit API getDefault() → PermissionDefault
     * （LuckPermsPermissible：perm.getDefault().getValue(isOp()) 链）。 */
    public PermissionDefault getDefault() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.permissions.Permission.getDefault",
                "getDefault()");
        return defaultLevel;
    }

    /** R7-11（P0 #3）：LuckPermsPermissionMap 引用（NotifyingChildrenMap 包装本表）。 */
    public Map<String, Boolean> getChildren() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.permissions.Permission.getChildren",
                "getChildren()");
        return children;
    }
}
