// R7-11（SA-7.11，Round 7）新建 —— NeoForge 1.21.1 客户端 HUD 图层常量面
// （SA-6.11 REQUESTS #3 P2：Mekanism `ClientRegistration.registerOverlays` getstatic
//   `VanillaGuiLayers.ARMOR_LEVEL / SELECTED_ITEM_NAME / SUBTITLE_OVERLAY` NSFE，
//   仅在真实投递 `RegisterGuiLayersEvent` 时触发；SA-6.11 冒烟曾用 smoke-only 替身，本文件转正）。
// 真实形态：`public final class net.neoforged.neoforge.client.gui.VanillaGuiLayers`，仅静态常量
//   `ResourceLocation`（宿主 HUD 图层 id，命名空间 minecraft），私有构造。
// 字段面两路来源（仓库/机器无 NeoForge 真实 jar：340 jar + 全盘 *neoforge*.jar 搜索零命中，故无法 javap 真类）：
//   ① 语料实证（340 jar 常量池 Fieldref 全扫 /home/z/sa7_11_work/scan_cp.py，17 个，标注 ← jar）：
//      AIR_LEVEL(Pixelmon/Create) ARMOR_LEVEL(Mekanism/Quark) BOSS_OVERLAY(balm) CAMERA_OVERLAYS(Supplementaries)
//      CHAT(Quark/balm) CROSSHAIR(IE/Mekanism/Quark) DEBUG_OVERLAY(IE/Quark/balm/JourneyMap) EFFECTS(Pixelmon/Quark/JourneyMap)
//      EXPERIENCE_BAR(Quark/Create/Supplementaries) EXPERIENCE_LEVEL(Supplementaries) FOOD_LEVEL(FarmersDelight/AppleSkin)
//      HOTBAR(Pixelmon/Quark/Create/Supplementaries) PLAYER_HEALTH(FarmersDelight/AppleSkin/balm)
//      SCOREBOARD_SIDEBAR(JourneyMap) SELECTED_ITEM_NAME(Mekanism) SUBTITLE_OVERLAY(IE/Mekanism) TAB_LIST(balm)
//   ② 知识面补全（NeoForge 1.21.1 GuiLayerManager 对应 1.21.1 Gui.render 的其余宿主图层，语料未引用、未经实证，
//      多余常量对 mod 字节码无副作用）：VIGNETTE SPYGLASS FROSTBITE MOUNT_HEALTH OVERLAY_MESSAGE TITLE_TEXT
//      SLEEP_FADE PUMPKIN SPECTATOR_GUI
// 跨加载器红线：仅调用真实 1.21.1 存在的成员（ResourceLocation.fromNamespaceAndPath(String,String)）。
package net.neoforged.neoforge.client.gui;

import net.minecraft.resources.ResourceLocation;

public final class VanillaGuiLayers {

    // ---- 语料实证面（NeoForge 1.21.1 mod 字节码 Fieldref） ----
    /** Pixelmon / Create：气泡条图层 id。 */
    public static final ResourceLocation AIR_LEVEL = id("air_level");
    /** Mekanism / Quark：护甲条图层 id。 */
    public static final ResourceLocation ARMOR_LEVEL = id("armor_level");
    /** balm：Boss 血条图层 id。 */
    public static final ResourceLocation BOSS_OVERLAY = id("boss_overlay");
    /** Supplementaries：相机叠加层（望远镜/霜冻/南瓜头等）图层 id。 */
    public static final ResourceLocation CAMERA_OVERLAYS = id("camera_overlays");
    /** Quark / balm：聊天区图层 id。 */
    public static final ResourceLocation CHAT = id("chat");
    /** IE / Mekanism / Quark：准星图层 id。 */
    public static final ResourceLocation CROSSHAIR = id("crosshair");
    /** IE / Quark / balm / JourneyMap：F3 调试叠加层图层 id。 */
    public static final ResourceLocation DEBUG_OVERLAY = id("debug_overlay");
    /** Pixelmon / Quark / JourneyMap：状态效果图标图层 id。 */
    public static final ResourceLocation EFFECTS = id("effects");
    /** Quark / Create / Supplementaries：经验条图层 id。 */
    public static final ResourceLocation EXPERIENCE_BAR = id("experience_bar");
    /** Supplementaries：经验等级数字图层 id。 */
    public static final ResourceLocation EXPERIENCE_LEVEL = id("experience_level");
    /** FarmersDelight / AppleSkin：饥饿条图层 id。 */
    public static final ResourceLocation FOOD_LEVEL = id("food_level");
    /** Pixelmon / Quark / Create / Supplementaries：物品栏图层 id。 */
    public static final ResourceLocation HOTBAR = id("hotbar");
    /** FarmersDelight / AppleSkin / balm：生命条图层 id。 */
    public static final ResourceLocation PLAYER_HEALTH = id("player_health");
    /** JourneyMap：计分板侧栏图层 id。 */
    public static final ResourceLocation SCOREBOARD_SIDEBAR = id("scoreboard_sidebar");
    /** Mekanism：手持物品名图层 id。 */
    public static final ResourceLocation SELECTED_ITEM_NAME = id("selected_item_name");
    /** IE / Mekanism：字幕图层 id。 */
    public static final ResourceLocation SUBTITLE_OVERLAY = id("subtitle_overlay");
    /** balm：Tab 玩家列表图层 id。 */
    public static final ResourceLocation TAB_LIST = id("tab_list");

    // ---- 知识面补全（1.21.1 Gui.render 其余宿主图层；语料未引用、未经实证） ----
    /** 暗角叠加层图层 id。 */
    public static final ResourceLocation VIGNETTE = id("vignette");
    /** 望远镜叠加层图层 id。 */
    public static final ResourceLocation SPYGLASS = id("spyglass");
    /** 冰冻叠加层图层 id。 */
    public static final ResourceLocation FROSTBITE = id("frostbite");
    /** 坐骑生命条图层 id。 */
    public static final ResourceLocation MOUNT_HEALTH = id("mount_health");
    /** 动作栏消息（overlay message）图层 id。 */
    public static final ResourceLocation OVERLAY_MESSAGE = id("overlay_message");
    /** 标题文本图层 id。 */
    public static final ResourceLocation TITLE_TEXT = id("title_text");
    /** 睡眠淡入淡出图层 id。 */
    public static final ResourceLocation SLEEP_FADE = id("sleep_fade");
    /** 南瓜头叠加层图层 id。 */
    public static final ResourceLocation PUMPKIN = id("pumpkin");
    /** 旁观者菜单图层 id。 */
    public static final ResourceLocation SPECTATOR_GUI = id("spectator_gui");

    /** 真实语义：宿主图层 id 使用默认命名空间（minecraft）。 */
    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("minecraft", name);
    }

    private VanillaGuiLayers() {
    }
}
