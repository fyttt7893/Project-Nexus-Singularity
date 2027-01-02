// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.corporea.CorporeaRequest`
package vazkii.botania.api.corporea;

import net.minecraft.world.entity.LivingEntity;

public interface CorporeaRequest {

    LivingEntity getEntity();

    CorporeaRequestMatcher getMatcher();

    int getStillNeeded();

    int getFound();

    int getExtracted();

    void trackSatisfied(int amount);

    void trackFound(int amount);

    void trackExtracted(int amount);
}
