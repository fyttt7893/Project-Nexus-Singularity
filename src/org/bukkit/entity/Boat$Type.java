// R6-12（R4-4 REQUESTS #1 收尾）：valueOf null 占位升级——真实例常量 + values() 真数组
// + 行为级按名解析（真实 API 枚举序：OAK/SPRUCE/BIRCH/JUNGLE/ACACIA/DARK_OAK/MANGROVE/CHERRY/BAMBOO）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

public class Boat$Type {

    public static final org.bukkit.entity.Boat$Type OAK = new org.bukkit.entity.Boat$Type("OAK");
    public static final org.bukkit.entity.Boat$Type SPRUCE = new org.bukkit.entity.Boat$Type("SPRUCE");
    public static final org.bukkit.entity.Boat$Type BIRCH = new org.bukkit.entity.Boat$Type("BIRCH");
    public static final org.bukkit.entity.Boat$Type JUNGLE = new org.bukkit.entity.Boat$Type("JUNGLE");
    public static final org.bukkit.entity.Boat$Type ACACIA = new org.bukkit.entity.Boat$Type("ACACIA");
    public static final org.bukkit.entity.Boat$Type DARK_OAK = new org.bukkit.entity.Boat$Type("DARK_OAK");
    public static final org.bukkit.entity.Boat$Type MANGROVE = new org.bukkit.entity.Boat$Type("MANGROVE");
    public static final org.bukkit.entity.Boat$Type CHERRY = new org.bukkit.entity.Boat$Type("CHERRY");
    public static final org.bukkit.entity.Boat$Type BAMBOO = new org.bukkit.entity.Boat$Type("BAMBOO");

    private final java.lang.String __nexus_name;

    private Boat$Type(java.lang.String name) {
        __nexus_name = name;
    }

    public static org.bukkit.entity.Boat$Type[] values() {
        BehaviorProbe.record("org.bukkit.entity.Boat$Type.values", "values()");
        return new org.bukkit.entity.Boat$Type[] {
                OAK, SPRUCE, BIRCH, JUNGLE, ACACIA, DARK_OAK, MANGROVE, CHERRY, BAMBOO };
    }

    public java.lang.String name() {
        return __nexus_name;
    }

    /** R6-12：行为级按名解析（真实枚举 valueOf 语义：未命中抛 IllegalArgumentException）。 */
    public static org.bukkit.entity.Boat$Type valueOf(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.entity.Boat$Type.valueOf", "valueOf(java.lang.String)");
        if (name != null) {
            for (org.bukkit.entity.Boat$Type t : values()) {
                if (t != null && t.name().equals(name)) {
                    return t;
                }
            }
        }
        throw new IllegalArgumentException(
                "No enum constant org.bukkit.entity.Boat$Type." + name);
    }
}
