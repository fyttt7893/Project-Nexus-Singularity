// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.configdata.ConfigDataManager extends net.minecraft.server.packs.resources.PreparableReloadListener`
package vazkii.botania.api.configdata;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;

public interface ConfigDataManager extends PreparableReloadListener {

    LooniumStructureConfiguration getEffectiveLooniumStructureConfiguration(ResourceLocation id);
}
