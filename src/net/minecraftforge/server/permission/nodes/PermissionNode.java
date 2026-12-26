package net.minecraftforge.server.permission.nodes;

import java.util.function.Function;

/**
 * PermissionNode（内核 API 面，真实 Forge 语义面）：权限节点
 * （类型化键 + 默认值 + 解析器；JEI 等在链接期引用本族）。
 *
 * Type 参数不透明承载（Player/CommandSource 均为宿主对象）。
 */
public final class PermissionNode<T> {

    /** 真实枚举：权限节点类型。 */
    public enum Type {BOOLEAN, INTEGER, STRING}

    private final String modId;
    private final String node;
    private final Type type;
    private final T defaultValue;
    private final Function<Object, T> resolver;

    public PermissionNode(String modId, String node, Type type, T defaultValue,
            Function<Object, T> resolver) {
        this.modId = modId;
        this.node = node;
        this.type = type;
        this.defaultValue = defaultValue;
        this.resolver = resolver;
    }

    public String getModId() {
        return modId;
    }

    public String getNodeName() {
        return node;
    }

    public Type getType() {
        return type;
    }

    public T getDefault() {
        return defaultValue;
    }

    public T resolve(Object playerOrSource) {
        if (resolver != null) {
            return resolver.apply(playerOrSource);
        }
        return defaultValue;
    }

    @Override
    public String toString() {
        return modId + ":" + node;
    }

    /** 真实 Forge 面：节点解析器（JEI ServerHelper 真实引用）。 */
    public interface PermissionResolver<T> {

        T resolve(Object playerOrSource);
    }

    /** 真实 Forge 面：动态上下文键（JEI 权限节点管线真实引用）。 */
    public static final class PermissionDynamicContextKey<T> {

        private final String name;
        private final Class<T> type;

        public PermissionDynamicContextKey(String name, Class<T> type,
                java.util.function.Function<Object, T> resolver) {
            this.name = name;
            this.type = type;
        }

        public String getName() {
            return name;
        }

        public Class<T> getType() {
            return type;
        }
    }
}
