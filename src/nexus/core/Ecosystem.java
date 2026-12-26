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
    UNKNOWN("unknown", "nexus-quarantine", false);

    /** Modrinth API 的 loader 类目标识。 */
    public final String modrinthId;
    /** 该生态 jar 在轮次目录中的原生位置。 */
    public final String dir;
    /** 是否为 Fabric Bootstrap 系（运行在 Knot + Mixin 之上的生态）。 */
    public final boolean fabricLike;

    Ecosystem(String modrinthId, String dir, boolean fabricLike) {
        this.modrinthId = modrinthId;
        this.dir = dir;
        this.fabricLike = fabricLike;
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

    @Override
    public String toString() {
        return modrinthId;
    }
}
