// SA-4.4（Round 4）：形态照抄真实字节码 —— `public class vazkii.botania.api.brew.Brew`
// 直接公共面照抄；构造体行为级（不入全局注册表）。
package vazkii.botania.api.brew;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;

public class Brew {

    private final Supplier<Integer> color;
    private final int cost;
    private final Supplier<List<MobEffectInstance>> effects;
    private boolean canInfuseBloodPendant = true;
    private boolean canInfuseIncense = true;

    public Brew(int color, int cost, MobEffectInstance... effects) {
        this(color, cost, () -> {
            List<MobEffectInstance> list = new ArrayList<>();
            Collections.addAll(list, effects);
            return list;
        });
    }

    public Brew(int color, int cost, Supplier<List<MobEffectInstance>> effects) {
        this.color = () -> color;
        this.cost = cost;
        this.effects = effects;
    }

    public Brew setNotBloodPendantInfusable() {
        canInfuseBloodPendant = false;
        return this;
    }

    public Brew setNotIncenseInfusable() {
        canInfuseIncense = false;
        return this;
    }

    public boolean canInfuseBloodPendant() {
        return canInfuseBloodPendant;
    }

    public boolean canInfuseIncense() {
        return canInfuseIncense;
    }

    public String getTranslationKey() {
        return "botania.brew." + cost;
    }

    public String getTranslationKey(ItemStack stack) {
        return getTranslationKey();
    }

    public int getColor(ItemStack stack) {
        return color.get();
    }

    public int getManaCost() {
        return cost;
    }

    public int getManaCost(ItemStack stack) {
        return getManaCost();
    }

    public List<MobEffectInstance> getPotionEffects(ItemStack stack) {
        return effects.get();
    }
}
