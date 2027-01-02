// SA-4.4（Round 4）：形态照抄真实字节码 —— `public interface vazkii.botania.api.BotaniaAPIClient`
// 嵌套：BotaniaAPIClient$1 implements BotaniaAPIClient（class）。成员签名逐字照抄；default 体行为级实现。
package vazkii.botania.api;
import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public interface BotaniaAPIClient {

    /** 真实 <clinit>：ServiceUtil.findService(BotaniaAPIClient.class, () -> new BotaniaAPIClient$1())。 */
    BotaniaAPIClient INSTANCE = ServiceUtil.findService(BotaniaAPIClient.class, BotaniaAPIClient$1::new);

    static BotaniaAPIClient instance() {
        return INSTANCE;
    }

    // IslandType 的二进制名为 FloatingFlower$IslandType（独立顶层类源文件），跨包只能用全名引用。
    default void registerIslandTypeModel(vazkii.botania.api.block.FloatingFlower$IslandType type, ResourceLocation model) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPIClient.registerIslandTypeModel", "registerIslandTypeModel()");
    }

    default Map<vazkii.botania.api.block.FloatingFlower$IslandType, ResourceLocation> getRegisteredIslandTypeModels() {
        return Collections.emptyMap();
    }

    default void drawSimpleManaHUD(GuiGraphics gui, int mana, int maxMana, int textX, String text) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPIClient.drawSimpleManaHUD", "drawSimpleManaHUD()");
    }

    default void drawComplexManaHUD(GuiGraphics gui, int mana, int maxMana, int textX, String text,
            ItemStack stack, boolean stackShadow) {
                BehaviorProbe.record("vazkii.botania.api.BotaniaAPIClient.drawComplexManaHUD", "drawComplexManaHUD()");
    }
}
