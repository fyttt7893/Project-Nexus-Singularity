package net.minecraftforge.server.permission.nodes;

import java.util.function.Function;

/**
 * PermissionNode（内核 API 面，真实 Forge 1.19.3+ 语义面）。
 *
 * v6 修复：JEI 15.75（ServerHelper 真实字节码取证）链接的构造器形态是
 *   PermissionNode(String modId, String node, PermissionType<T> type,
 *                  PermissionResolver<T> resolver, PermissionDynamicContextKey<?>[] context)
 * 旧版 (String,String,Type,T,Function) 形态保留（v4 遗留调用面兼容）。
 *
 * Type 参数不透明承载（Player/CommandSource 均为宿主对象）。
 */
public class PermissionNode<T> {

    /** v4 遗留类型枚举（旧构造器形态）。 */
    public enum Type {BOOLEAN, INTEGER, STRING}

    private final String modId;
    private final String node;
    private final Type legacyType;
    private final T defaultValue;
    private final Function<Object, T> legacyResolver;

    private final PermissionType<T> type;
    private final PermissionResolver<T> resolver;
    private final PermissionDynamicContextKey<?>[] contextKeys;

    /** v4 遗留构造器（旧调用面兼容）。 */
    public PermissionNode(String modId, String node, Type legacyType, T defaultValue,
            Function<Object, T> legacyResolver) {
        this.modId = modId;
        this.node = node;
        this.legacyType = legacyType;
        this.defaultValue = defaultValue;
        this.legacyResolver = legacyResolver;
        this.type = null;
        this.resolver = null;
        this.contextKeys = new PermissionDynamicContextKey<?>[0];
    }

    /** 真实 Forge 1.19.3+ 构造器（JEI/Forge 生态真实链接形态）。 */
    @SafeVarargs
    public PermissionNode(String modId, String node, PermissionType<T> type,
            PermissionResolver<T> resolver, PermissionDynamicContextKey<?>... context) {
        this.modId = modId;
        this.node = node;
        this.legacyType = null;
        this.defaultValue = null;
        this.legacyResolver = null;
        this.type = type;
        this.resolver = resolver;
        this.contextKeys = context == null ? new PermissionDynamicContextKey<?>[0] : context;
    }

    public String getModId() {
        return modId;
    }

    public String getNodeName() {
        return node;
    }

    public Type getLegacyType() {
        return legacyType;
    }

    public PermissionType<T> getType() {
        return type;
    }

    public PermissionDynamicContextKey<?>[] getContextKeys() {
        return contextKeys == null ? new PermissionDynamicContextKey<?>[0] : contextKeys.clone();
    }

    public T getDefault() {
        return defaultValue;
    }

    /** 解析（真实行为：新形态走 resolver，遗留形态走 legacyResolver，缺省返回默认值）。 */
    public T resolve(Object playerOrSource, java.util.Map<PermissionDynamicContextKey<?>, ?> context) {
        if (resolver != null) {
            T resolved = resolver.resolve(context);
            return resolved;
        }
        return resolveLegacy(playerOrSource);
    }

    /** v4 遗留解析入口。 */
    public T resolveLegacy(Object playerOrSource) {
        if (legacyResolver != null) {
            return legacyResolver.apply(playerOrSource);
        }
        return defaultValue;
    }

    @Override
    public String toString() {
        return modId + ":" + node;
    }

    /** 真实 Forge 面：节点解析器函数式接口（JEI lambda 目标类型）。 */
    @FunctionalInterface
    public interface PermissionResolver<T> {

        T resolve(java.util.Map<PermissionDynamicContextKey<?>, ?> context);
    }
}
