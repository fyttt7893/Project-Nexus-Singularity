// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.corporea.CorporeaRequestMatcher extends java.util.function.Predicate<net.minecraft.world.item.ItemStack>`
// default 体行为级（test=false / no-op / 空名）。真实 jar 的 test(Object) 为编译器桥方法（泛型超接口默认方法
// 桥接），源码层不显式声明（显式声明会与 Predicate.test 的擦除冲突）。
package vazkii.botania.api.corporea;
import nexus.runtime.BehaviorProbe;

import java.util.function.Predicate;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

public interface CorporeaRequestMatcher extends Predicate<ItemStack> {

    @Override
    default boolean test(ItemStack stack) {
        BehaviorProbe.record("vazkii.botania.api.corporea.CorporeaRequestMatcher.test", "test()");
        return false;
    }

    default void writeToNBT(CompoundTag tag) {
        BehaviorProbe.record("vazkii.botania.api.corporea.CorporeaRequestMatcher.writeToNBT", "writeToNBT()");
    }

    default Component getRequestName() {
        return Component.empty();
    }
}
