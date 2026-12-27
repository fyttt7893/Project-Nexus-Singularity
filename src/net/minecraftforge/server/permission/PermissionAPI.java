// v6 FIX: static forms (JEI ServerHelper.invokestatic 真实链接形态；v5 实例方法形态致
// NoSuchMethodError)。真实 Forge 语义：PermissionAPI 为静态门面。
package net.minecraftforge.server.permission;

public class PermissionAPI {

    public static java.lang.Object getOfflinePermission(java.util.UUID p0,
            net.minecraftforge.server.permission.nodes.PermissionNode p1,
            net.minecraftforge.server.permission.nodes.PermissionDynamicContext[] p2) {
        if (p1 == null) {
            return null;
        }
        return p1.getDefault();
    }

    public static java.lang.Object getPermission(net.minecraft.server.level.ServerPlayer p0,
            net.minecraftforge.server.permission.nodes.PermissionNode p1,
            net.minecraftforge.server.permission.nodes.PermissionDynamicContext[] p2) {
        if (p1 == null) {
            return null;
        }
        java.util.Map<net.minecraftforge.server.permission.nodes.PermissionDynamicContextKey<?>, Object> ctx =
                new java.util.HashMap<>();
        if (p2 != null) {
            for (net.minecraftforge.server.permission.nodes.PermissionDynamicContext<?> c : p2) {
                if (c != null) {
                    ctx.put(c.getKey(), c.getValue());
                }
            }
        }
        try {
            return p1.resolve(p0, ctx);
        } catch (Throwable t) {
            return p1.getDefault();
        }
    }
}
