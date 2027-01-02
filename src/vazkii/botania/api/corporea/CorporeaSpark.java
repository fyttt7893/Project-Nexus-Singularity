// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.corporea.CorporeaSpark extends vazkii.botania.api.item.SparkEntity`
package vazkii.botania.api.corporea;

import java.util.List;
import java.util.Set;

import net.minecraft.world.item.ItemStack;
import vazkii.botania.api.item.SparkEntity;

public interface CorporeaSpark extends SparkEntity {

    void introduceNearbyTo(Set<CorporeaSpark> nodes, CorporeaSpark master);

    CorporeaNode getSparkNode();

    Set<CorporeaSpark> getConnections();

    List<CorporeaSpark> getRelatives();

    CorporeaSpark getMaster();

    void onItemExtracted(ItemStack stack);

    void onItemsRequested(List<ItemStack> stacks);

    boolean isMaster();

    boolean isCreative();
}
