// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.corporea.CorporeaNode`
package vazkii.botania.api.corporea;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public interface CorporeaNode {

    Level getWorld();

    BlockPos getPos();

    List<ItemStack> countItems(CorporeaRequest request);

    CorporeaSpark getSpark();

    List<ItemStack> extractItems(CorporeaRequest request);
}
