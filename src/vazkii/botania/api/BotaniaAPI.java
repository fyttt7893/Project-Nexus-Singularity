// SA-4.4（Round 4）Botania API 桩 —— 形态照抄真实字节码（Botania-1.20.1-457-FORGE.jar）：
//   javap 判定：public interface BotaniaAPI（实现者：匿名 BotaniaAPI$1 / common.impl.BotaniaAPIImpl）
//   嵌套：BotaniaAPI$1 implements BotaniaAPI（class）、$2 implements ArmorMaterial（class）、
//         $3 implements Tier（class）。真实 jar 不存在 BotaniaAPI$ForgeClientInitializer
//         （Forge 入口是顶层类 vazkii.botania.forge.ForgeCommonInitializer / ForgeClientInitializer）。
// 成员签名逐字照抄；方法体行为级实现（常量 / 空集合 / no-op），与真实 default 体一致。
package vazkii.botania.api;
import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Map;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import vazkii.botania.api.brew.Brew;
import vazkii.botania.api.configdata.ConfigDataManager;
import vazkii.botania.api.corporea.CorporeaNodeDetector;
import vazkii.botania.api.internal.DummyManaNetwork;
import vazkii.botania.api.internal.ManaNetwork;

public interface BotaniaAPI {

    String MODID = "botania";
    String GOG_MODID = "gardenofglass";
    Logger LOGGER = LoggerFactory.getLogger("botania");
    /** 真实 <clinit>：ServiceUtil.findService(BotaniaAPI.class, () -> new BotaniaAPI$1())。 */
    BotaniaAPI INSTANCE = ServiceUtil.findService(BotaniaAPI.class, BotaniaAPI$1::new);
    ArmorMaterial DUMMY_ARMOR_MATERIAL = new BotaniaAPI$2();
    Tier DUMMY_ITEM_TIER = new BotaniaAPI$3();

    static BotaniaAPI instance() {
        return INSTANCE;
    }

    default int apiVersion() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.apiVersion", "apiVersion()");
        return 0;
    }

    default Registry<Brew> getBrewRegistry() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.getBrewRegistry", "getBrewRegistry()");
        return null;
    }

    default Map<ResourceLocation, Function<DyeColor, Block>> getPaintableBlocks() {
        return Collections.emptyMap();
    }

    default void registerPaintableBlock(Block block, Function<DyeColor, Block> transform) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.registerPaintableBlock", "registerPaintableBlock()");
    }

    default void registerPaintableBlock(ResourceLocation id, Function<DyeColor, Block> transform) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.registerPaintableBlock", "registerPaintableBlock()");
    }

    default ArmorMaterial getManasteelArmorMaterial() {
        return DUMMY_ARMOR_MATERIAL;
    }

    default ArmorMaterial getElementiumArmorMaterial() {
        return DUMMY_ARMOR_MATERIAL;
    }

    default ArmorMaterial getManaweaveArmorMaterial() {
        return DUMMY_ARMOR_MATERIAL;
    }

    default ArmorMaterial getTerrasteelArmorMaterial() {
        return DUMMY_ARMOR_MATERIAL;
    }

    default Tier getManasteelItemTier() {
        return DUMMY_ITEM_TIER;
    }

    default Tier getElementiumItemTier() {
        return DUMMY_ITEM_TIER;
    }

    default Tier getTerrasteelItemTier() {
        return DUMMY_ITEM_TIER;
    }

    default ManaNetwork getManaNetworkInstance() {
        return DummyManaNetwork.instance;
    }

    default Container getAccessoriesInventory(Player player) {
        return new SimpleContainer(0);
    }

    default void breakOnAllCursors(Player player, ItemStack stack, BlockPos pos, Direction side) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.breakOnAllCursors", "breakOnAllCursors()");
    }

    default boolean hasSolegnoliaAround(Entity entity) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.hasSolegnoliaAround", "hasSolegnoliaAround()");
        return false;
    }

    default void sparkleFX(Level level, double x, double y, double z, float r, float g, float b, float a, int size) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.sparkleFX", "sparkleFX()");
    }

    default void registerCorporeaNodeDetector(CorporeaNodeDetector detector) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.registerCorporeaNodeDetector", "registerCorporeaNodeDetector()");
    }

    default ConfigDataManager getConfigData() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.getConfigData", "getConfigData()");
        return null;
    }

    default void setConfigData(ConfigDataManager manager) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI.setConfigData", "setConfigData()");
    }
}
