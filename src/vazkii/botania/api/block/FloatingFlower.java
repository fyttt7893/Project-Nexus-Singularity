// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.block.FloatingFlower`
package vazkii.botania.api.block;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

public interface FloatingFlower {

    ItemStack getDisplayStack();

    FloatingFlower$IslandType getIslandType();

    void setIslandType(FloatingFlower$IslandType type);

    Tag writeNBT();

    void readNBT(CompoundTag tag);
}
