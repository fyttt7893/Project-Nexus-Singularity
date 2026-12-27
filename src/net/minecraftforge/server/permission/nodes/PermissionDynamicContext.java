// v6 FIX: real Forge form (PermissionAPI.getPermission 消费 key/value；
// v5 空类形态致运行时 NoSuchMethod)
package net.minecraftforge.server.permission.nodes;

/**
 * PermissionDynamicContext（真实 Forge 1.19.3+ 语义面）：动态权限上下文载荷。
 *
 * @param <T> 载荷类型
 */
public class PermissionDynamicContext<T> {

    private final PermissionDynamicContextKey<T> key;
    private final T value;

    public PermissionDynamicContext(PermissionDynamicContextKey<T> key, T value) {
        this.key = key;
        this.value = value;
    }

    public PermissionDynamicContextKey<T> getKey() {
        return key;
    }

    public T getValue() {
        return value;
    }

    @Override
    public String toString() {
        return "PermissionDynamicContext(" + (key == null ? "?" : key.getName()) + "=" + value + ")";
    }
}
