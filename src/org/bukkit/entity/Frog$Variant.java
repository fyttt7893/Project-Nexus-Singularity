// R6-12（R4-4 REQUESTS #1 收尾）：valueOf null 占位升级——真实例常量 + values() 真数组
// + 行为级按名解析（真实 API 枚举序：TEMPERATE/WARM/COLD）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

public class Frog$Variant {

    public static final org.bukkit.entity.Frog$Variant TEMPERATE =
            new org.bukkit.entity.Frog$Variant("TEMPERATE");
    public static final org.bukkit.entity.Frog$Variant WARM =
            new org.bukkit.entity.Frog$Variant("WARM");
    public static final org.bukkit.entity.Frog$Variant COLD =
            new org.bukkit.entity.Frog$Variant("COLD");

    private final java.lang.String __nexus_name;

    private Frog$Variant(java.lang.String name) {
        __nexus_name = name;
    }

    public static org.bukkit.entity.Frog$Variant[] values() {
        BehaviorProbe.record("org.bukkit.entity.Frog$Variant.values", "values()");
        return new org.bukkit.entity.Frog$Variant[] { TEMPERATE, WARM, COLD };
    }

    public java.lang.String name() {
        return __nexus_name;
    }

    /** R6-12：行为级按名解析（真实枚举 valueOf 语义：未命中抛 IllegalArgumentException）。 */
    public static org.bukkit.entity.Frog$Variant valueOf(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.entity.Frog$Variant.valueOf",
                "valueOf(java.lang.String)");
        if (name != null) {
            for (org.bukkit.entity.Frog$Variant v : values()) {
                if (v != null && v.name().equals(name)) {
                    return v;
                }
            }
        }
        throw new IllegalArgumentException(
                "No enum constant org.bukkit.entity.Frog$Variant." + name);
    }
}
