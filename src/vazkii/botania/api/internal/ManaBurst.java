// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.internal.ManaBurst`
// （真实 NO_SOURCE 为 BlockPos 常量；此处行为级取值）。
package vazkii.botania.api.internal;

import net.minecraft.core.BlockPos;

public interface ManaBurst {

    BlockPos NO_SOURCE = new BlockPos(0, -1, 0);

    boolean isFake();

    int getColor();

    void setColor(int color);

    int getMana();

    void setMana(int mana);

    int getStartingMana();

    void setStartingMana(int mana);

    int getMinManaLoss();

    void setMinManaLoss(int loss);

    float getManaLossPerTick();

    void setManaLossPerTick(float loss);

    float getBurstGravity();

    void setGravity(float gravity);
}
