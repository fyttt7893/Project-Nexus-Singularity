// R6-12（R4-4 REQUESTS #1 收尾）：valueOf null 占位升级——真实例常量 + values() 真数组
// + 行为级按名解析（真实 API 枚举序：WILD_OCELOT/BLACK_CAT/RED_CAT/SIAMESE_CAT）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

public class Ocelot$Type {

    public static final org.bukkit.entity.Ocelot$Type WILD_OCELOT =
            new org.bukkit.entity.Ocelot$Type("WILD_OCELOT");
    public static final org.bukkit.entity.Ocelot$Type BLACK_CAT =
            new org.bukkit.entity.Ocelot$Type("BLACK_CAT");
    public static final org.bukkit.entity.Ocelot$Type RED_CAT =
            new org.bukkit.entity.Ocelot$Type("RED_CAT");
    public static final org.bukkit.entity.Ocelot$Type SIAMESE_CAT =
            new org.bukkit.entity.Ocelot$Type("SIAMESE_CAT");

    private final java.lang.String __nexus_name;

    private Ocelot$Type(java.lang.String name) {
        __nexus_name = name;
    }

    public static org.bukkit.entity.Ocelot$Type[] values() {
        BehaviorProbe.record("org.bukkit.entity.Ocelot$Type.values", "values()");
        return new org.bukkit.entity.Ocelot$Type[] {
                WILD_OCELOT, BLACK_CAT, RED_CAT, SIAMESE_CAT };
    }

    public java.lang.String name() {
        return __nexus_name;
    }

    /** R6-12：行为级按名解析（真实枚举 valueOf 语义：未命中抛 IllegalArgumentException）。 */
    public static org.bukkit.entity.Ocelot$Type valueOf(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.entity.Ocelot$Type.valueOf",
                "valueOf(java.lang.String)");
        if (name != null) {
            for (org.bukkit.entity.Ocelot$Type t : values()) {
                if (t != null && t.name().equals(name)) {
                    return t;
                }
            }
        }
        throw new IllegalArgumentException(
                "No enum constant org.bukkit.entity.Ocelot$Type." + name);
    }
}
