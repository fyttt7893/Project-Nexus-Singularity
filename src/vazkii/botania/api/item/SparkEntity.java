// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.item.SparkEntity`
package vazkii.botania.api.item;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

public interface SparkEntity {

    BlockPos getAttachPos();

    DyeColor getNetwork();

    void setNetwork(DyeColor network);

    default Entity entity() {
        return (Entity) this;
    }
}
