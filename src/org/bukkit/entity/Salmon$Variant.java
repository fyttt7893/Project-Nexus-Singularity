// R6-12（R4-4 REQUESTS #1 收尾）：valueOf null 占位升级——真实例常量 + values() 真数组
// + 行为级按名解析（真实 API 枚举序：SMALL/MEDIUM/LARGE）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

public class Salmon$Variant {

    public static final org.bukkit.entity.Salmon$Variant SMALL =
            new org.bukkit.entity.Salmon$Variant("SMALL");
    public static final org.bukkit.entity.Salmon$Variant MEDIUM =
            new org.bukkit.entity.Salmon$Variant("MEDIUM");
    public static final org.bukkit.entity.Salmon$Variant LARGE =
            new org.bukkit.entity.Salmon$Variant("LARGE");

    private final java.lang.String __nexus_name;

    private Salmon$Variant(java.lang.String name) {
        __nexus_name = name;
    }

    public static org.bukkit.entity.Salmon$Variant[] values() {
        BehaviorProbe.record("org.bukkit.entity.Salmon$Variant.values", "values()");
        return new org.bukkit.entity.Salmon$Variant[] { SMALL, MEDIUM, LARGE };
    }

    public java.lang.String name() {
        return __nexus_name;
    }

    /** R6-12：行为级按名解析（真实枚举 valueOf 语义：未命中抛 IllegalArgumentException）。 */
    public static org.bukkit.entity.Salmon$Variant valueOf(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.entity.Salmon$Variant.valueOf",
                "valueOf(java.lang.String)");
        if (name != null) {
            for (org.bukkit.entity.Salmon$Variant v : values()) {
                if (v != null && v.name().equals(name)) {
                    return v;
                }
            }
        }
        throw new IllegalArgumentException(
                "No enum constant org.bukkit.entity.Salmon$Variant." + name);
    }
}
