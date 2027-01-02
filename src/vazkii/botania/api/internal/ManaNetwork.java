// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.internal.ManaNetwork`
package vazkii.botania.api.internal;

import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import vazkii.botania.api.mana.ManaBlockType;
import vazkii.botania.api.mana.ManaCollector;
import vazkii.botania.api.mana.ManaNetworkAction;
import vazkii.botania.api.mana.ManaPool;
import vazkii.botania.api.mana.ManaReceiver;

public interface ManaNetwork {

    void clear();

    ManaCollector getClosestCollector(BlockPos pos, Level level, int range);

    ManaPool getClosestPool(BlockPos pos, Level level, int range);

    Set<ManaCollector> getAllCollectorsInWorld(Level level);

    Set<ManaPool> getAllPoolsInWorld(Level level);

    void fireManaNetworkEvent(ManaReceiver receiver, ManaBlockType type, ManaNetworkAction action);
}
