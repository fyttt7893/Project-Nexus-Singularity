package net.example.mca;

/**
 * Mixin 冲突 fixture A（F4）：mixins.json 与 fixture B 命中同一目标类
 * net.minecraft.server.MinecraftServer —— MixinConflictGuard 矩阵必须
 * 检出跨组件冲突，并经 ConflictResolver 持久化决策（禁用一方）。
 */
public final class McaProbe {

    public void onInitialize() {
        System.out.println("[fixture-mixina] onInitialize invoked (conflict party A)");
    }
}
