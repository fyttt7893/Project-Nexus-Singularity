package net.minecraftforge.fml.network;

/**
 * Forge NetworkDirection（V9.1 行为级）。
 *
 * 历史空壳：两个方向常量全 null（模组把它们作为 registerMessage /
 * messageBuilder 的方向实参时以 null 传入）。行为化：真实实例，方向名进入
 * 登记留痕与诊断（真实 Forge 为枚举，行为层以带名实例表达同一语义面）。
 */
public class NetworkDirection {

    /** 方向名（诊断/登记留痕用）。 */
    private final String __nexus_name;

    public static net.minecraftforge.fml.network.NetworkDirection PLAY_TO_CLIENT =
            new NetworkDirection("PLAY_TO_CLIENT");
    public static net.minecraftforge.fml.network.NetworkDirection PLAY_TO_SERVER =
            new NetworkDirection("PLAY_TO_SERVER");

    private NetworkDirection(String name) {
        this.__nexus_name = name;
    }

    /** 行为级自检：方向名。 */
    public String __nexus_name() {
        return __nexus_name;
    }
}
