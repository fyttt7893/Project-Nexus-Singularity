package net.minecraftforge.server.permission.nodes;

import java.util.ArrayList;
import java.util.List;

/**
 * PermissionNodes（内核 API 面，真实 Forge 语义面）：节点集合构建器。
 * build(PermissionNode...) 注册进内核权限面（真实记账 + F3 菜单可见）。
 */
public final class PermissionNodes {

    /** 真实接口：节点集合（mod 实现；IContext = 不透明宿主对象）。 */
    public interface IPermissionNodes {

        List<PermissionNode<?>> getNodes();
    }

    private final List<PermissionNode<?>> nodes = new ArrayList<>();

    @SafeVarargs
    public static IPermissionNodes build(PermissionNode<?>... nodes) {
        List<PermissionNode<?>> list = new ArrayList<>();
        for (PermissionNode<?> n : nodes) {
            if (n != null) {
                list.add(n);
                REGISTERED.add(n);
            }
        }
        return () -> list;
    }

    /** 内核注册表（诊断菜单 / 验收证据）。 */
    private static final List<PermissionNode<?>> REGISTERED =
            java.util.Collections.synchronizedList(new ArrayList<>());

    public static int registeredCount() {
        return REGISTERED.size();
    }
}
