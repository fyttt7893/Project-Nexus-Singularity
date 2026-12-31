package nexus.core;

/** Mod 生态分类。modrinthId 与 Modrinth loader 类目一致。 */
public enum Ecosystem {
    FABRIC("fabric", "mods", true),
    QUILT("quilt", "mods", true),
    FORGE("forge", "mods", false),
    NEOFORGE("neoforge", "mods", false),
    BUKKIT("bukkit", "plugins", false),
    SPIGOT("spigot", "plugins", false),
    PAPER("paper", "plugins", false),
    PURPUR("purpur", "plugins", false),
    FOLIA("folia", "plugins", false),
    // ---------- v9 T2-D：历史/小众加载器（候选描述符，识别置信度：candidate，待真实语料闭环） ----------
    /**
     * LiteLoader（Mumfrey）。轻量客户端 mod 引导层，活跃年代约 2012-2017；
     * 对应 MC 版本范围 1.5.2 - 1.12.2（官方发布线：1.5.2/1.6.x/1.7.x/1.8.x/1.9/1.10.2/
     * 1.11.2/1.12.x，末代 1.12.2）。元数据标记 jar 根 litemod.json（格式 verified，
     * 字段 name/mcversion/version/revision）。modrinthId "liteloader" 对应 Modrinth
     * 现有 loader 类目。候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    LITELOADER("liteloader", "mods", false,
            "LiteLoader", "2012-2017", "1.5.2 - 1.12.2"),
    /**
     * Rift（Runemoro/Chocohead）。1.13 时代（Forge 缺位期）的轻量加载器；
     * 活跃年代约 2018-2020（官方仓库 2020-04-28 归档）；对应 MC 版本范围仅
     * 1.13 - 1.13.2。元数据标记 jar 根 riftmod.json（格式 verified：
     * DimensionalDevelopment/Rift RiftLoader 源码 "jars containing a 'riftmod.json'
     * at their root"，字段 id/name/authors/listeners）。modrinthId "rift" 对应
     * Modrinth 现有 loader 类目。候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    RIFT("rift", "mods", false,
            "Rift", "2018-2020", "1.13 - 1.13.2"),
    /**
     * Meddle（FyberOptic）。Launchwrapper TweakClass 直通型加载器，活跃年代
     * 2015-07-30 - 2016-10-01（FTB Wiki 记载）；面向 MC 1.9 - 1.11 快照线（版本无关
     * 设计，跟随快照）。真实标记为 jar 清单 MANIFEST.MF 主属性 TweakClass/
     * TransformerClass（FyberOptic/Meddle 源码核实）+ MeddleMod 注解；原生安装目录
     * 为实例下 Meddle/。候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    MEDDLE("meddle", "mods", false,
            "Meddle", "2015-2016", "1.9 - 1.11 快照线"),
    /**
     * Fish Mod Loader（XiaoYuOvO / Modded MITE 社区）。MITE（Minecraft Is Too Easy，
     * 基于 MC 1.6.4 R196）生态的 Mixin 驱动 Fabric-like 加载器；活跃年代约 2020 年代
     * 至今（v3.x 为当前线；确切起点待语料闭环）；对应 MC 版本范围 MITE R196
     * （基于 MC 1.6.4）。v2+ 复用 fabric-loader 发现机制，mod 携带 fabric.mod.json 且
     * depends 引用 loader modid fishmodloader（源码 Constants.MOD_ID 核实）。
     * 候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    FISH_MOD_LOADER("fishmodloader", "mods", true,
            "Fish Mod Loader", "约 2020 年代至今", "MITE R196（基于 MC 1.6.4）"),
    /**
     * Kaolin（Kaolin Project，kaolinmc.com）。现代化 Java 版 modding 平台，
     * 开发约 4 年，当前 Developer Beta（活跃年代约 2021 至今）；文档示例基于
     * MC 1.21.4 / Java 21（确切版本范围待语料闭环）。元数据标记 extension.toml
     * （官方 docs 证实在项目根目录创建；jar 内打包位置与字段 schema 待语料闭环）。
     * 候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    KAOLIN("kaolin", "mods", false,
            "Kaolin", "约 2021 至今（Developer Beta）", "现代版本（文档示例 1.21.4）"),
    /**
     * Cursed Fabric（Cursed Legacy 项目，minecraft-cursed-legacy）。
     * "Bringing Fabric to beta 1.7.3" —— Fabric Loader 对 Beta 版的移植；
     * 活跃年代约 2019-2021（待语料闭环）；对应 MC 版本范围单点 b1.7.3
     * （其 fabric.mod.json 的 minecraft 约束写作 "1.0.0-beta.7.3"，源码核实）。
     * loader modid 为 cursed-fabric-loader（gradle.properties 核实）。
     * 候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    CURSED_FABRIC("cursed-fabric", "mods", true,
            "Cursed Fabric", "约 2019-2021", "b1.7.3"),
    /**
     * Legacy Fabric（Legacy-Fabric org，legacyfabric.net）。
     * "Bringing Fabric from 1.14 Snapshots to 1.3" —— 1.14 之前版本（1.3.2 - 1.13.2）
     * 的 Fabric 平行移植（FTB Wiki + Modrinth legacy-fabric-api 版本面核实）；
     * 活跃年代约 2020 至今。其 API modid 为 legacy-fabric-api（源码核实）；
     * mod 的 fabric.mod.json 以旧版 minecraft 精确约束（如 "1.8.9"）为特征。
     * 候选描述符，识别置信度：candidate，待真实语料闭环。
     */
    LEGACY_FABRIC("legacy-fabric", "mods", true,
            "Legacy Fabric", "约 2020 至今", "1.3.2 - 1.13.2"),
    UNKNOWN("unknown", "nexus-quarantine", false);

    /** Modrinth API 的 loader 类目标识。 */
    public final String modrinthId;
    /** 该生态 jar 在轮次目录中的原生位置。 */
    public final String dir;
    /** 是否为 Fabric Bootstrap 系（运行在 Knot + Mixin 之上的生态）。 */
    public final boolean fabricLike;
    /** v9 T2-D：展示名（历史/小众加载器的社区通称；既有常量默认取 modrinthId）。 */
    public final String displayName;
    /** v9 T2-D：活跃年代（宽泛区间，语料来源见各常量 javadoc）。 */
    public final String era;
    /** v9 T2-D：对应 MC 版本范围（宽泛区间，宁可宽泛不编造精确数字）。 */
    public final String mcRange;

    Ecosystem(String modrinthId, String dir, boolean fabricLike) {
        this(modrinthId, dir, fabricLike, modrinthId, "", "");
    }

    /** v9 T2-D：带历史元数据（display name、活跃年代、MC 版本范围）的构造器。 */
    Ecosystem(String modrinthId, String dir, boolean fabricLike,
            String displayName, String era, String mcRange) {
        this.modrinthId = modrinthId;
        this.dir = dir;
        this.fabricLike = fabricLike;
        this.displayName = displayName;
        this.era = era;
        this.mcRange = mcRange;
    }

    public static Ecosystem of(String id) {
        if (id != null) {
            for (Ecosystem e : values()) {
                if (e.modrinthId.equalsIgnoreCase(id)) {
                    return e;
                }
            }
        }
        return UNKNOWN;
    }

    public boolean isFabricLike() {
        return fabricLike;
    }

    public boolean isForgeLike() {
        return this == FORGE || this == NEOFORGE;
    }

    public boolean isBukkitLike() {
        return this == BUKKIT || this == SPIGOT || this == PAPER || this == PURPUR || this == FOLIA;
    }

    /** v9 T2-D：是否为历史/小众加载器（7 个候选描述符）。 */
    public boolean isHistoricalLoader() {
        return this == LITELOADER || this == RIFT || this == MEDDLE || this == FISH_MOD_LOADER
                || this == KAOLIN || this == CURSED_FABRIC || this == LEGACY_FABRIC;
    }

    @Override
    public String toString() {
        return modrinthId;
    }
}
