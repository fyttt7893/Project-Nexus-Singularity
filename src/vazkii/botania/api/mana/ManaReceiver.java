// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.mana.ManaReceiver`
package vazkii.botania.api.mana;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

public interface ManaReceiver {

    Level getManaReceiverLevel();

    BlockPos getManaReceiverPos();

    int getCurrentMana();

    boolean isFull();

    void receiveMana(int mana);

    boolean canReceiveManaFromBursts();
}
