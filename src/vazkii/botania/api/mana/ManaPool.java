// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.mana.ManaPool extends vazkii.botania.api.mana.ManaReceiver`
package vazkii.botania.api.mana;

import java.util.Optional;

import net.minecraft.world.item.DyeColor;

public interface ManaPool extends ManaReceiver {

    boolean isOutputtingPower();

    int getMaxMana();

    Optional<DyeColor> getColor();

    void setColor(Optional<DyeColor> color);
}
