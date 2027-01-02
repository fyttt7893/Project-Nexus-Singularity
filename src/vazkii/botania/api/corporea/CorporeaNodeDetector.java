// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.corporea.CorporeaNodeDetector`
package vazkii.botania.api.corporea;

import net.minecraft.world.level.Level;

public interface CorporeaNodeDetector {

    CorporeaNode getNode(Level level, CorporeaSpark spark);
}
