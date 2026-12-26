package net.minecraftforge.common;

/**
 * ToolActions（内核 API 面）：标准工具动作常量（真实 Forge 常量名的完整集）。
 * 供 mods 侧 GETSTATIC 引用（描述符 = Lnet/minecraftforge/common/ToolAction;）。
 */
public final class ToolActions {

    public static final ToolAction AXE_DIG = ToolAction.get("axe_dig");
    public static final ToolAction AXE_STRIP = ToolAction.get("axe_strip");
    public static final ToolAction AXE_SCRAPE = ToolAction.get("axe_scrape");
    public static final ToolAction AXE_WAX_OFF = ToolAction.get("axe_wax_off");
    public static final ToolAction HOE_DIG = ToolAction.get("hoe_dig");
    public static final ToolAction HOE_TILL = ToolAction.get("hoe_till");
    public static final ToolAction SHOVEL_DIG = ToolAction.get("shovel_dig");
    public static final ToolAction SHOVEL_FLATTEN = ToolAction.get("shovel_flatten");
    public static final ToolAction SHOVEL_FLATTEN_BIG = ToolAction.get("shovel_flatten_big");
    public static final ToolAction PICKAXE_DIG = ToolAction.get("pickaxe_dig");
    public static final ToolAction SWORD_DIG = ToolAction.get("sword_dig");
    public static final ToolAction SHEARS_DIG = ToolAction.get("shears_dig");
    public static final ToolAction SHEARS_CARVE = ToolAction.get("shears_carve");
    public static final ToolAction SHEARS_DISARM = ToolAction.get("shears_disarm");
    public static final ToolAction SHEARS_HARVEST = ToolAction.get("shears_harvest");
    public static final ToolAction SHIELD_BLOCK = ToolAction.get("shield_block");
    public static final ToolAction FISHING_ROD_CAST = ToolAction.get("fishing_rod_cast");
    public static final ToolAction TRIDENT_THROW = ToolAction.get("trident_throw");

    private ToolActions() {
    }
}
