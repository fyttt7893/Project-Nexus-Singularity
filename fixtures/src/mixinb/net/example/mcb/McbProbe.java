package net.example.mcb;

/**
 * Mixin 冲突 fixture B（F4）：与 fixture A 同目标、不同优先级。
 */
public final class McbProbe {

    public void onInitialize() {
        System.out.println("[fixture-mixinb] onInitialize invoked (conflict party B)");
    }
}
