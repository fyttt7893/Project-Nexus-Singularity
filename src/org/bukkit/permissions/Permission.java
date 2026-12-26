package org.bukkit.permissions;

/** 权限模型（真实最小面：PluginDescriptionFile 解析 permissions 段）。 */
public final class Permission {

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
    }

    private final String name;
    private final String description;
    private final DefaultPermissionLevel defaultLevel;

    public Permission(String name) {
        this(name, null, null);
    }

    public Permission(String name, String description) {
        this(name, description, null);
    }

    public Permission(String name, String description, DefaultPermissionLevel defaultLevel) {
        this.name = name;
        this.description = description == null ? "" : description;
        this.defaultLevel = defaultLevel == null ? DefaultPermissionLevel.TRUE : defaultLevel;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public DefaultPermissionLevel getDefault() {
        return defaultLevel;
    }
}
