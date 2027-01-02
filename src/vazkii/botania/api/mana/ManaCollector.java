// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.mana.ManaCollector extends vazkii.botania.api.mana.ManaReceiver`
package vazkii.botania.api.mana;

import vazkii.botania.api.internal.ManaBurst;

public interface ManaCollector extends ManaReceiver {

    void onClientDisplayTick();

    float getManaYieldMultiplier(ManaBurst burst);

    int getMaxMana();
}
