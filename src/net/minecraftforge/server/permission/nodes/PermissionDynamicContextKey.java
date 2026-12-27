package net.minecraftforge.server.permission.nodes;

/**
 * PermissionDynamicContextKey（真实 Forge 1.19.3+ 语义面，顶层类形态）。
 * v6 修复：JEI ServerHelper 真实字节码 anewarray 引用顶层类（此前仅存在
 * PermissionNode 的嵌套形态 -> NoClassDefFoundError）。
 *
 * @param <T> 上下文载荷类型
 */
public class PermissionDynamicContextKey<T> {

    private final Class<T> type;
    private final String name;
    private final java.util.function.Function<Object, T> resolver;

    public PermissionDynamicContextKey(Class<T> type, String name,
            java.util.function.Function<Object, T> resolver) {
        this.type = type;
        this.name = name;
        this.resolver = resolver;
    }

    public Class<T> getType() {
        return type;
    }

    public String getName() {
        return name;
    }

    public T resolve(Object player) {
        return resolver == null ? null : resolver.apply(player);
    }

    @Override
    public String toString() {
        return "PermissionDynamicContextKey(" + name + ")";
    }
}
