// SA-4.4（Round 4）：形态照抄真实字节码 —— `public class vazkii.botania.api.internal.DummyManaNetwork implements vazkii.botania.api.internal.ManaNetwork`
// （public static final instance；全部方法行为级：空集合 / null / no-op）。
package vazkii.botania.api.internal;
import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import vazkii.botania.api.mana.ManaBlockType;
import vazkii.botania.api.mana.ManaCollector;
import vazkii.botania.api.mana.ManaNetworkAction;
import vazkii.botania.api.mana.ManaPool;
import vazkii.botania.api.mana.ManaReceiver;

public class DummyManaNetwork implements ManaNetwork {

    public static final DummyManaNetwork instance = new DummyManaNetwork();

    public DummyManaNetwork() {
        BehaviorProbe.record("vazkii.botania.api.internal.DummyManaNetwork.DummyManaNetwork", "DummyManaNetwork()");
    }

    @Override
    public void clear() {
        BehaviorProbe.record("vazkii.botania.api.internal.DummyManaNetwork.clear", "clear()");
    }

    @Override
    public ManaPool getClosestPool(BlockPos pos, Level level, int range) {
        BehaviorProbe.record("vazkii.botania.api.internal.DummyManaNetwork.getClosestPool", "getClosestPool()");
        return null;
    }

    @Override
    public ManaCollector getClosestCollector(BlockPos pos, Level level, int range) {
        BehaviorProbe.record("vazkii.botania.api.internal.DummyManaNetwork.getClosestCollector", "getClosestCollector()");
        return null;
    }

    @Override
    public Set<ManaCollector> getAllCollectorsInWorld(Level level) {
        return Collections.emptySet();
    }

    @Override
    public Set<ManaPool> getAllPoolsInWorld(Level level) {
        return Collections.emptySet();
    }

    @Override
    public void fireManaNetworkEvent(ManaReceiver receiver, ManaBlockType type, ManaNetworkAction action) {
        BehaviorProbe.record("vazkii.botania.api.internal.DummyManaNetwork.fireManaNetworkEvent", "fireManaNetworkEvent()");
    }
}
