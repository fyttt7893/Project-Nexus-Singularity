package org.bukkit;

import nexus.runtime.BehaviorProbe;

/** World 抽象（最小真实面：AdvancedBackups 等插件的 World.getName/save 链经宿主桥实现）。 */
public interface World {

    String getName();

    java.io.File getWorldFolder();

    java.util.List<org.bukkit.entity.Player> getPlayers();

    /** 热修复 #17（Round 4：Chunky BukkitWorld 真实调用）。 */
    WorldBorder getWorldBorder();

    /** Chunky 等预生成插件的世界种子读取。 */
    long getSeed();

    /** 世界的难度与安全语义面（预生成流程使用）。 */
    default boolean isChunkLoaded(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.isChunkLoaded", "isChunkLoaded(int,int)");
        return false;
    }

    /** 维度环境（Chunky 引用）。 */
    enum Environment {
        NORMAL,
        NETHER,
        THE_END
    }
}
