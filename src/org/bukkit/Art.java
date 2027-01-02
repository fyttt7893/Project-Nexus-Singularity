// R6-12（R4-4 REQUESTS #1 收尾）：values()/getByName null 占位升级真实例 + 真数组 +
// 行为级按名查找（26 幅真实画作面；池内 getByName/values 引用面）。
package org.bukkit;

import nexus.runtime.BehaviorProbe;

public class Art implements org.bukkit.Keyed {

    public static final org.bukkit.Art KEBAB = new org.bukkit.Art("KEBAB");
    public static final org.bukkit.Art AZTEC = new org.bukkit.Art("AZTEC");
    public static final org.bukkit.Art ALBAN = new org.bukkit.Art("ALBAN");
    public static final org.bukkit.Art AZTEC2 = new org.bukkit.Art("AZTEC2");
    public static final org.bukkit.Art BOMB = new org.bukkit.Art("BOMB");
    public static final org.bukkit.Art PLANT = new org.bukkit.Art("PLANT");
    public static final org.bukkit.Art WASTELAND = new org.bukkit.Art("WASTELAND");
    public static final org.bukkit.Art POOL = new org.bukkit.Art("POOL");
    public static final org.bukkit.Art COURBET = new org.bukkit.Art("COURBET");
    public static final org.bukkit.Art SEA = new org.bukkit.Art("SEA");
    public static final org.bukkit.Art SUNSET = new org.bukkit.Art("SUNSET");
    public static final org.bukkit.Art CREEBET = new org.bukkit.Art("CREEBET");
    public static final org.bukkit.Art WANDERER = new org.bukkit.Art("WANDERER");
    public static final org.bukkit.Art GRAHAM = new org.bukkit.Art("GRAHAM");
    public static final org.bukkit.Art MATCH = new org.bukkit.Art("MATCH");
    public static final org.bukkit.Art BUST = new org.bukkit.Art("BUST");
    public static final org.bukkit.Art STAGE = new org.bukkit.Art("STAGE");
    public static final org.bukkit.Art VOID = new org.bukkit.Art("VOID");
    public static final org.bukkit.Art SKULL_AND_ROSES = new org.bukkit.Art("SKULL_AND_ROSES");
    public static final org.bukkit.Art WITHER = new org.bukkit.Art("WITHER");
    public static final org.bukkit.Art FIGHTERS = new org.bukkit.Art("FIGHTERS");
    public static final org.bukkit.Art POINTER = new org.bukkit.Art("POINTER");
    public static final org.bukkit.Art PIGSCENE = new org.bukkit.Art("PIGSCENE");
    public static final org.bukkit.Art BURNING_SKULL = new org.bukkit.Art("BURNING_SKULL");
    public static final org.bukkit.Art SKELETON = new org.bukkit.Art("SKELETON");
    public static final org.bukkit.Art DONKEY_KONG = new org.bukkit.Art("DONKEY_KONG");

    private final java.lang.String __nexus_name;

    private Art(java.lang.String name) {
        __nexus_name = name;
        BehaviorProbe.record("org.bukkit.Art.<init>", "<init>(String)");
    }

    public int getBlockHeight() {
        BehaviorProbe.record("org.bukkit.Art.getBlockHeight", "getBlockHeight()");
        return 0;
    }

    public int getBlockWidth() {
        BehaviorProbe.record("org.bukkit.Art.getBlockWidth", "getBlockWidth()");
        return 0;
    }

    /** R6-12：行为级按名查找（真实 API 语义：未命中返 null）。 */
    public static org.bukkit.Art getByName(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.Art.getByName", "getByName(java.lang.String)");
        if (name == null) {
            return null;
        }
        for (org.bukkit.Art art : values()) {
            if (art != null && art.name().equalsIgnoreCase(name)) {
                return art;
            }
        }
        return null;
    }

    public int getId() {
        BehaviorProbe.record("org.bukkit.Art.getId", "getId()");
        return 0;
    }

    public java.lang.String name() {
        return __nexus_name;
    }

    public java.lang.String toString() {
        BehaviorProbe.record("org.bukkit.Art.toString", "toString()");
        return name();
    }

    public static org.bukkit.Art[] values() {
        BehaviorProbe.record("org.bukkit.Art.values", "values()");
        return new org.bukkit.Art[] {
                KEBAB, AZTEC, ALBAN, AZTEC2, BOMB, PLANT, WASTELAND, POOL, COURBET,
                SEA, SUNSET, CREEBET, WANDERER, GRAHAM, MATCH, BUST, STAGE, VOID,
                SKULL_AND_ROSES, WITHER, FIGHTERS, POINTER, PIGSCENE, BURNING_SKULL,
                SKELETON, DONKEY_KONG };
    }

    /**
     * 画作键（minecraft:<小写名>）。
     * 沙箱语义：由实例名派生（真实 Bukkit 同形，如 minecraft:kebab），插件以它做画作配置键。
     *
     * @return 键（永不 null）
     */
    @Override
    public org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.Art.getKey", "getKey(): " + __nexus_name);
        // 实例名 → minecraft 键（Art 常量名即 vanilla 画作 id 的大写形态）
        return org.bukkit.NamespacedKey.minecraft(
                __nexus_name == null ? "art" : __nexus_name.toLowerCase(java.util.Locale.ROOT));
    }
}
