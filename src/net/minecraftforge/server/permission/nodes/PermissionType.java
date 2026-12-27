package net.minecraftforge.server.permission.nodes;

/**
 * PermissionType（真实 Forge 1.19.3+ 语义面）：权限节点类型。
 * v6 修复：由空类升级为真实泛型形态（JEI ServerHelper 链接
 * PermissionTypes.BOOLEAN 字段的声明类型）。
 */
public class PermissionType<T> {

    public static final PermissionType<Boolean> BOOLEAN = new PermissionType<>(Boolean.class);
    public static final PermissionType<Integer> INTEGER = new PermissionType<>(Integer.class);
    public static final PermissionType<String> STRING = new PermissionType<>(String.class);

    private final Class<T> typeClass;

    public PermissionType(Class<T> typeClass) {
        this.typeClass = typeClass;
    }

    public Class<T> getTypeClass() {
        return typeClass;
    }

    @Override
    public String toString() {
        return "PermissionType(" + (typeClass == null ? "?" : typeClass.getSimpleName()) + ")";
    }
}
