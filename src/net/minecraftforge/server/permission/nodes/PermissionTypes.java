package net.minecraftforge.server.permission.nodes;

/**
 * PermissionTypes（真实 Forge 1.19.3+ 语义面）：常用类型常量持有者。
 * v6 修复：JEI ServerHelper 真实字节码 getstatic 本类 BOOLEAN 字段
 * （声明类型 net.minecraftforge.server.permission.nodes.PermissionType）。
 */
public final class PermissionTypes {

    public static final PermissionType<Boolean> BOOLEAN = PermissionType.BOOLEAN;
    public static final PermissionType<Integer> INTEGER = PermissionType.INTEGER;
    public static final PermissionType<String> STRING = PermissionType.STRING;

    private PermissionTypes() {
    }
}
