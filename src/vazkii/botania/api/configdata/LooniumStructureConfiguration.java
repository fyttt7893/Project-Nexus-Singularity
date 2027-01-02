// SA-4.4（Round 4）：形态照抄真实字节码 —— `public class vazkii.botania.api.configdata.LooniumStructureConfiguration`
// 最小行为级：常量 + 简单公共字段照抄；CODEC / Builder / 复杂泛型字段（WeightedRandomList 等深链）未复制（见进度文件 CHANGES）。
package vazkii.botania.api.configdata;

import net.minecraft.resources.ResourceLocation;

public class LooniumStructureConfiguration {

    public static final int DEFAULT_COST = 35000;
    public static final int DEFAULT_MAX_NEARBY_MOBS = 10;
    public static final ResourceLocation DEFAULT_CONFIG_ID = new ResourceLocation("botania", "default");

    public final Integer manaCost;
    public final Integer maxNearbyMobs;
    public final ResourceLocation parent;

    private LooniumStructureConfiguration(ResourceLocation parent, Integer manaCost, Integer maxNearbyMobs) {
        this.parent = parent;
        this.manaCost = manaCost;
        this.maxNearbyMobs = maxNearbyMobs;
    }
}
