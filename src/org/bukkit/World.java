package org.bukkit;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import nexus.runtime.BehaviorProbe;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LightningStrike;
import org.bukkit.inventory.ItemStack;

/** World 抽象（最小真实面 + R3-7 SlimeFun 重型面全量落位）。 */
public interface World {

    String getName();

    java.io.File getWorldFolder();

    java.util.List<org.bukkit.entity.Player> getPlayers();

    /** 热修复 #17（Round 4：Chunky BukkitWorld 真实调用）。 */
    WorldBorder getWorldBorder();

    /** Chunky 等预生成插件的世界种子读取。 */
    long getSeed();

    /** R4-SA41：World 级可写状态舱——时间/天气/出生点/已加载区块集合的 set/get 对称读写同一源
     *  （每 World 实例独立，弱引用登记，与 __NexusIds 同构；宿主门面覆写的方法不受影响）。 */
    final class __NexusWorldState {
        private static final java.util.Map<World, __NexusWorldState> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        /** 日内时间（setTime 写 / getTime 读）；null = 未写（0，黎明）。 */
        Long time;
        /** 世界总时间（getFullTime 读）；null = 未写（0）。 */
        Long fullTime;
        Boolean storm;
        Boolean thundering;
        Integer weatherDuration;
        Integer thunderDuration;
        Location spawn;
        /** loadChunk 登记 / unloadChunk 注销 / isChunkLoaded 查询 / getLoadedChunks 枚举。 */
        final java.util.Set<Long> loaded = new java.util.HashSet<>();

        static __NexusWorldState of(World world) {
            return STATES.computeIfAbsent(world, w -> new __NexusWorldState());
        }

        static long key(int x, int z) {
            return ((long) x << 32) ^ (z & 0xffffffffL);
        }

        static int keyX(long key) {
            return (int) (key >> 32);
        }

        static int keyZ(long key) {
            return (int) (key & 0xffffffffL);
        }
    }

    /** R4-SA41：区块是否已加载——状态舱 loadChunk 登记 / unloadChunk 注销的查询面。 */
    default boolean isChunkLoaded(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.isChunkLoaded", "isChunkLoaded(int,int)");
        return __NexusWorldState.of(this).loaded.contains(__NexusWorldState.key(x, z));
    }

    /** R4-SA41：真实 Bukkit 面——区块对象形态（CoreProtect）。委托坐标形态（null 区块即未加载）。 */
    default boolean isChunkLoaded(Chunk chunk) {
        BehaviorProbe.record("org.bukkit.World.isChunkLoaded", "isChunkLoaded(Chunk)");
        return chunk != null && isChunkLoaded(chunk.getX(), chunk.getZ());
    }

    /** R4-SA41：真实 Bukkit 面——区块是否被玩家占用（Dynmap，deprecated 面仍在其引用面）。真实语义：
     *  任一在线玩家所在区块坐标命中即占用。 */
    @Deprecated
    default boolean isChunkInUse(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.isChunkInUse", "isChunkInUse(int,int)");
        for (org.bukkit.entity.Player p : getPlayers()) {
            Location loc = p == null ? null : p.getLocation();
            if (loc != null && (loc.getBlockX() >> 4) == x && (loc.getBlockZ() >> 4) == z) {
                return true;
            }
        }
        return false;
    }

    /** R4-SA41：真实 Bukkit 面——同步加载区块（Dynmap）。状态舱登记即加载成功（true），随后
     *  getChunkAt 返回该坐标区块、isChunkLoaded 为真、unloadChunk 可注销——往返自洽。 */
    default boolean loadChunk(int x, int z, boolean generate) {
        BehaviorProbe.record("org.bukkit.World.loadChunk", "loadChunk(int,int,boolean)");
        __NexusWorldState.of(this).loaded.add(__NexusWorldState.key(x, z));
        return true;
    }

    /** R4-SA41：真实 Bukkit 面——同步加载区块（双参形态，generate=true）。 */
    default Chunk loadChunk(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.loadChunk", "loadChunk(int,int)");
        loadChunk(x, z, true);
        return getChunkAt(x, z);
    }

    /** R4-SA41：真实 Bukkit 面——卸载区块（三参形态，safe=false）。委托四参形态。 */
    default boolean unloadChunk(int x, int z, boolean save) {
        BehaviorProbe.record("org.bukkit.World.unloadChunk", "unloadChunk(int,int,boolean)");
        return unloadChunk(x, z, save, false);
    }

    /** R4-SA41：真实 Bukkit 面——卸载区块（Dynmap 渲染后回收）。真实语义：safe 且区块被玩家占用 →
     *  拒绝（false）；已登记区块注销成功 → true；未登记区块无可卸载 → false。 */
    default boolean unloadChunk(int x, int z, boolean save, boolean safe) {
        BehaviorProbe.record("org.bukkit.World.unloadChunk", "unloadChunk(int,int,boolean,boolean)");
        if (safe && isChunkInUse(x, z)) {
            return false;
        }
        return __NexusWorldState.of(this).loaded.remove(__NexusWorldState.key(x, z));
    }

    /** R4-SA41：真实 Bukkit 面——安全卸载请求（deprecated 面，Dynmap 引用）。委托安全卸载形态。 */
    @Deprecated
    default boolean unloadChunkRequest(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.unloadChunkRequest", "unloadChunkRequest(int,int)");
        return unloadChunk(x, z, true, true);
    }

    /** R7-12：真实 Bukkit 面——世界维度环境（bukkit_gap_report.md §4-28，
     *  BukkitPlayerCalculator；Environment 枚举常量已在树）。 */
    default World.Environment getEnvironment() {
        BehaviorProbe.record("org.bukkit.World.getEnvironment", "getEnvironment()");
        // 隔离桩无维度注册表：默认主世界
        return Environment.NORMAL;
    }

    /** R3-7：稳定世界标识（每世界单例 UUID，WeakHashMap 登记——真实 World 契约）。 */
    final class __NexusIds {
        private static final java.util.Map<World, UUID> IDS =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static UUID id(World world) {
            return IDS.computeIfAbsent(world, w -> UUID.randomUUID());
        }
    }

    default UUID getUID() {
        BehaviorProbe.record("org.bukkit.World.getUID", "getUID()");
        return __NexusIds.id(this);
    }

    default java.io.File getChunkFolder() {
        BehaviorProbe.record("org.bukkit.World.getChunkFolder", "getChunkFolder()");
        return new java.io.File(getWorldFolder(), "region");
    }

    default boolean isChunkGenerated(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.isChunkGenerated", "isChunkGenerated(int,int)");
        return false;
    }

    /** R4-SA41：已加载区块枚举——状态舱登记集合 → 区块实例（loadChunk 后可见，往返自洽）。 */
    default Chunk[] getLoadedChunks() {
        BehaviorProbe.record("org.bukkit.World.getLoadedChunks", "getLoadedChunks()");
        java.util.Set<Long> keys = new java.util.HashSet<>(__NexusWorldState.of(this).loaded);
        Chunk[] out = new Chunk[keys.size()];
        int i = 0;
        for (Long key : keys) {
            out[i++] = getChunkAt(__NexusWorldState.keyX(key), __NexusWorldState.keyZ(key));
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——按位置取区块（CoreProtect/GriefPrevention）。坐标 → 区块坐标（>>4）。 */
    default Chunk getChunkAt(Location location) {
        BehaviorProbe.record("org.bukkit.World.getChunkAt", "getChunkAt(Location)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        return getChunkAt(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    default Chunk getChunkAt(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.getChunkAt", "getChunkAt(int,int)");
        // R1-7 行为级：轻量区块实例（坐标/世界真实，方块面经 getBlockAt 派发）——
        // 原返 null，Chunky/WorldEdit 调 getChunkAt(...).getBlock(...) 立刻 NPE
        final World world = this;
        return new Chunk() {
            @Override
            public int getX() {
                // 真实区块坐标（构造入参）
                return x;
            }

            @Override
            public int getZ() {
                // 真实区块坐标
                return z;
            }

            @Override
            public World getWorld() {
                // 归属世界（构造期捕获，稳定引用）
                return world;
            }

            @Override
            public org.bukkit.block.Block getBlock(int localX, int y, int localZ) {
                // 区块内坐标 0..15 → 世界绝对坐标（与真实 CraftChunk 语义一致）
                return world.getBlockAt((x << 4) + (localX & 0xF), y, (z << 4) + (localZ & 0xF));
            }
        };
    }

    default Chunk getChunkAt(int x, int z, boolean generate) {
        BehaviorProbe.record("org.bukkit.World.getChunkAt", "getChunkAt(int,int,boolean)");
        return getChunkAt(x, z);
    }

    /** R4-SA41：真实 Bukkit 面——双参异步取区块（CoreProtect，generate=true）。委托三参形态。 */
    default CompletableFuture<Chunk> getChunkAtAsync(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.getChunkAtAsync", "getChunkAtAsync(int,int)");
        return getChunkAtAsync(x, z, true);
    }

    /** 现代异步取区块面：无宿主时立即以 null（ABSENT）完成。 */
    default java.util.concurrent.CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean gen) {
        BehaviorProbe.record("org.bukkit.World.getChunkAtAsync", "getChunkAtAsync(int,int,boolean)");
        return CompletableFuture.completedFuture(getChunkAt(x, z));
    }

    default java.util.concurrent.CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean gen, boolean urgent) {
        BehaviorProbe.record("org.bukkit.World.getChunkAtAsync", "getChunkAtAsync(int,int,boolean,boolean)");
        return getChunkAtAsync(x, z, gen);
    }

    /** 旧式回调面：同步路径下立即回调（chunk 为 null——无宿主 ABSENT 语义）。 */
    default void getChunkAtAsync(int x, int z, ChunkLoadCallback task) {
        BehaviorProbe.record("org.bukkit.World.getChunkAtAsync", "getChunkAtAsync(int,int,ChunkLoadCallback)");
        if (task != null) {
            task.onLoad(getChunkAt(x, z));
        }
    }

    default org.bukkit.block.Block getBlockAt(int x, int y, int z) {
        BehaviorProbe.record("org.bukkit.World.getBlockAt", "getBlockAt(int,int,int)");
        // R1-7 行为级：轻量方块实例（坐标/世界/位置真实；材质为 AIR——隔离舱无方块
        // 状态层）。原返 null，WorldEdit/CoreProtect 的 getBlockAt(...).getType() 直接 NPE。
        final World world = this;
        final int bx = x;
        final int by = y;
        final int bz = z;
        return new org.bukkit.block.Block() {
            @Override
            public org.bukkit.Material getType() {
                BehaviorProbe.record("org.bukkit.block.Block.getType", "getType()");
                // 无方块状态层：AIR（"空方块"语义，插件判空后跳过）
                return org.bukkit.Material.AIR;
            }

            @Override
            public Location getLocation() {
                // 真实坐标 + 归属世界（每次新实例，与真实语义一致）
                return new Location(world, bx, by, bz);
            }

            @Override
            public World getWorld() {
                // 归属世界
                return world;
            }

            @Override
            public int getX() {
                return bx;
            }

            @Override
            public int getY() {
                return by;
            }

            @Override
            public int getZ() {
                return bz;
            }

            @Override
            public org.bukkit.block.Block getRelative(int modX, int modY, int modZ) {
                // 相对偏移 → 相邻方块（世界坐标系）
                return world.getBlockAt(bx + modX, by + modY, bz + modZ);
            }

            @Override
            public org.bukkit.block.Block getRelative(org.bukkit.block.BlockFace face) {
                // 面向偏移：按 BlockFace 的 modX/Y/Z 派发（null 面 no-op 返自身）
                if (face == null) {
                    return this;
                }
                return world.getBlockAt(bx + face.getModX(), by + face.getModY(), bz + face.getModZ());
            }

            @Override
            public Chunk getChunk() {
                // 世界坐标 → 区块坐标（>>4）
                return world.getChunkAt(bx >> 4, bz >> 4);
            }

            @Override
            public org.bukkit.block.data.BlockData getBlockData() {
                // 真实 BlockData 载体（材质 AIR）
                return new org.bukkit.block.data.BlockData(org.bukkit.Material.AIR);
            }

            @Override
            public boolean isEmpty() {
                // AIR 即空方块（真实语义）
                return true;
            }

            @Override
            public boolean isLiquid() {
                // 非液体
                return false;
            }

            @Override
            public org.bukkit.block.Biome getBiome() {
                // 隔离舱无群系图层：默认平原（稳定值）
                return org.bukkit.block.Biome.PLAINS;
            }
        };
    }

    /** R4-SA41：真实 Bukkit 面——按位置取方块（CoreProtect/Dynmap/GriefPrevention）。委托坐标形态。 */
    default org.bukkit.block.Block getBlockAt(Location location) {
        BehaviorProbe.record("org.bukkit.World.getBlockAt", "getBlockAt(Location)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        return getBlockAt(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    /** R4-SA41：真实 Bukkit 面——空区块快照（Dynmap 未生成区块渲染）。树内 ChunkSnapshot 全 default
     *  成员（空区块：高度/光照为空值语义），按 includeBiome/includeBlockstate 原样承载。 */
    default ChunkSnapshot getEmptyChunkSnapshot(int x, int z, boolean includeBiome,
                                                 boolean includeBlockstate) {
        BehaviorProbe.record("org.bukkit.World.getEmptyChunkSnapshot",
                "getEmptyChunkSnapshot(int,int,boolean,boolean)");
        return new ChunkSnapshot() {
        };
    }

    default int getMinHeight() {
        BehaviorProbe.record("org.bukkit.World.getMinHeight", "getMinHeight()");
        return -64;
    }

    default int getMaxHeight() {
        BehaviorProbe.record("org.bukkit.World.getMaxHeight", "getMaxHeight()");
        return 320;
    }

    /** R4-SA41：真实 Bukkit 面——逻辑高度（EssentialsX：非法 Y 判定）。与真实维度一致：主世界
     *  为 build 高度（320-(-64)=384），下界 128，末地 256。 */
    default int getLogicalHeight() {
        BehaviorProbe.record("org.bukkit.World.getLogicalHeight", "getLogicalHeight()");
        Environment env = getEnvironment();
        if (env == Environment.NETHER) {
            return 128;
        }
        if (env == Environment.THE_END) {
            return 256;
        }
        return getMaxHeight() - getMinHeight();
    }

    /** R4-SA41：真实 Bukkit 面——海平面高度（Dynmap/EssentialsX/GriefPrevention）。原版海平面 63
     *  （维度无关的生成器常量）。 */
    default int getSeaLevel() {
        BehaviorProbe.record("org.bukkit.World.getSeaLevel", "getSeaLevel()");
        return 63;
    }

    /** R4-SA41：真实 Bukkit 面——列最高方块 Y（Dynmap/EssentialsX）。委托 Location+HeightMap 形态。 */
    default int getHighestBlockYAt(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockYAt", "getHighestBlockYAt(int,int)");
        return getHighestBlockYAt(new Location(this, x, 0D, z), HeightMap.MOTION_BLOCKING);
    }

    /** R4-SA41：真实 Bukkit 面——列最高方块 Y（EssentialsX/GriefPrevention）。委托 HeightMap 形态。 */
    default int getHighestBlockYAt(Location location) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockYAt", "getHighestBlockYAt(Location)");
        return getHighestBlockYAt(location, HeightMap.MOTION_BLOCKING);
    }

    /** R4-SA41：真实 Bukkit 面——列最高方块（GriefPrevention）。最高 Y 处的方块实例。 */
    default org.bukkit.block.Block getHighestBlockAt(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockAt", "getHighestBlockAt(int,int)");
        return getBlockAt(x, getHighestBlockYAt(x, z), z);
    }

    /** R4-SA41：真实 Bukkit 面——列最高方块（位置形态）。 */
    default org.bukkit.block.Block getHighestBlockAt(Location location) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockAt", "getHighestBlockAt(Location)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        return getBlockAt(location.getBlockX(), getHighestBlockYAt(location), location.getBlockZ());
    }

    /** R4-SA41：列最高方块 Y——自 build 顶向下逐 Y 扫描首个非空方块（原返 minHeight 常量；宿主门面
     *  一旦提供真实方块面即得真实高度，纯 AIR 舱保持 minHeight）。 */
    default int getHighestBlockYAt(Location location, HeightMap heightMap) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockYAt",
                "getHighestBlockYAt(Location,HeightMap)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        final int bx = location.getBlockX();
        final int bz = location.getBlockZ();
        for (int y = getMaxHeight() - 1; y >= getMinHeight(); y--) {
            if (!getBlockAt(bx, y, bz).isEmpty()) {
                // 最高非空方块 Y（真实 Heightmap 语义：首个阻挡方块的 Y）
                return y;
            }
        }
        // 全空列：保持既有舱语义（minHeight）
        return getMinHeight();
    }

    /** R4-SA41：日内时间读取——状态舱 setTime 写入值（未写为 0，黎明）。 */
    default long getTime() {
        BehaviorProbe.record("org.bukkit.World.getTime", "getTime()");
        Long t = __NexusWorldState.of(this).time;
        return t == null ? 0L : t;
    }

    /** R4-SA41：真实 Bukkit 面——设置日内时间（EssentialsX /time）。状态舱写入，getTime 立即可读回。 */
    default void setTime(long time) {
        BehaviorProbe.record("org.bukkit.World.setTime", "setTime(long)");
        __NexusWorldState.of(this).time = time;
    }

    /** R4-SA41：真实 Bukkit 面——世界总时间（EssentialsX）。状态舱 fullTime（与 setTime 的日内
     *  时间为两条独立时钟，同真实 gameTime/dayTime 模型）；未写为 0。 */
    default long getFullTime() {
        BehaviorProbe.record("org.bukkit.World.getFullTime", "getFullTime()");
        Long t = __NexusWorldState.of(this).fullTime;
        return t == null ? 0L : t;
    }

    /** R4-SA41：真实 Bukkit 面——设置世界总时间（与 getFullTime 对称）。 */
    default void setFullTime(long time) {
        BehaviorProbe.record("org.bukkit.World.setFullTime", "setFullTime(long)");
        __NexusWorldState.of(this).fullTime = time;
    }

    /** R4-SA41：下雨状态读取——状态舱 setStorm 写入值（未写为 false）。 */
    default boolean hasStorm() {
        BehaviorProbe.record("org.bukkit.World.hasStorm", "hasStorm()");
        Boolean v = __NexusWorldState.of(this).storm;
        return v != null && v;
    }

    /** R4-SA41：真实 Bukkit 面——设置下雨（EssentialsX /weather）。状态翻转时按原版区间随机刷新
     *  天气持续时长（半日～一日刻数）；持续时长经 getWeatherDuration 可读回。 */
    default void setStorm(boolean hasStorm) {
        BehaviorProbe.record("org.bukkit.World.setStorm", "setStorm(boolean)");
        __NexusWorldState state = __NexusWorldState.of(this);
        if (state.storm == null || state.storm != hasStorm) {
            state.weatherDuration = 12000 + new java.util.Random().nextInt(24000);
        }
        state.storm = hasStorm;
    }

    /** R4-SA41：真实 Bukkit 面——天气持续刻数读取（与 setWeatherDuration 对称；未写为 0）。 */
    default int getWeatherDuration() {
        BehaviorProbe.record("org.bukkit.World.getWeatherDuration", "getWeatherDuration()");
        Integer v = __NexusWorldState.of(this).weatherDuration;
        return v == null ? 0 : v;
    }

    /** R4-SA41：真实 Bukkit 面——设置天气持续刻数（EssentialsX）。 */
    default void setWeatherDuration(int duration) {
        BehaviorProbe.record("org.bukkit.World.setWeatherDuration", "setWeatherDuration(int)");
        __NexusWorldState.of(this).weatherDuration = duration;
    }

    /** R4-SA41：雷暴状态读取——状态舱 setThundering 写入值（未写为 false）。 */
    default boolean isThundering() {
        BehaviorProbe.record("org.bukkit.World.isThundering", "isThundering()");
        Boolean v = __NexusWorldState.of(this).thundering;
        return v != null && v;
    }

    /** R4-SA41：真实 Bukkit 面——设置雷暴（EssentialsX /weather thunder）。状态翻转时按原版区间
     *  随机刷新雷暴持续时长；持续时长经 getThunderDuration 可读回。 */
    default void setThundering(boolean thundering) {
        BehaviorProbe.record("org.bukkit.World.setThundering", "setThundering(boolean)");
        __NexusWorldState state = __NexusWorldState.of(this);
        if (state.thundering == null || state.thundering != thundering) {
            state.thunderDuration = 3600 + new java.util.Random().nextInt(12000);
        }
        state.thundering = thundering;
    }

    /** R4-SA41：真实 Bukkit 面——雷暴持续刻数读取（与 setThunderDuration 对称；未写为 0）。 */
    default int getThunderDuration() {
        BehaviorProbe.record("org.bukkit.World.getThunderDuration", "getThunderDuration()");
        Integer v = __NexusWorldState.of(this).thunderDuration;
        return v == null ? 0 : v;
    }

    /** R4-SA41：真实 Bukkit 面——设置雷暴持续刻数（EssentialsX）。 */
    default void setThunderDuration(int duration) {
        BehaviorProbe.record("org.bukkit.World.setThunderDuration", "setThunderDuration(int)");
        __NexusWorldState.of(this).thunderDuration = duration;
    }

    /** R4-SA41：真实 Bukkit 面——出生点（Dynmap/EssentialsX）。状态舱 setSpawnLocation 写入值；未写为
     *  原点列最高方块处（真实 (0.5, highestY, 0.5) 契约，中心偏移）。 */
    default Location getSpawnLocation() {
        BehaviorProbe.record("org.bukkit.World.getSpawnLocation", "getSpawnLocation()");
        Location spawn = __NexusWorldState.of(this).spawn;
        return spawn != null ? spawn : new Location(this, 0.5D, getHighestBlockYAt(0, 0), 0.5D);
    }

    /** R4-SA41：真实 Bukkit 面——设置出生点（与 getSpawnLocation 对称；null 按真实契约拒绝）。 */
    default boolean setSpawnLocation(Location location) {
        BehaviorProbe.record("org.bukkit.World.setSpawnLocation", "setSpawnLocation(Location)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        __NexusWorldState.of(this).spawn = location.clone();
        return true;
    }

    /** R4-SA41：真实 Bukkit 面——设置出生点（坐标形态）。委托 Location 形态。 */
    default boolean setSpawnLocation(int x, int y, int z) {
        BehaviorProbe.record("org.bukkit.World.setSpawnLocation", "setSpawnLocation(int,int,int)");
        return setSpawnLocation(new Location(this, x, y, z));
    }

    default boolean getPVP() {
        BehaviorProbe.record("org.bukkit.World.getPVP", "getPVP()");
        return true;
    }

    default Object getGameRuleValue(org.bukkit.GameRule rule) {
        BehaviorProbe.record("org.bukkit.World.getGameRuleValue", "getGameRuleValue(GameRule)");
        return null;
    }

    /** R4-SA41：真实 Bukkit 面——世界实体全集（CoreProtect/EssentialsX/GriefPrevention）。真实语义：
     *  在线玩家 + 已加载区块内实体（隔离舱区块无实体面 → 即玩家集）。 */
    default List<Entity> getEntities() {
        BehaviorProbe.record("org.bukkit.World.getEntities", "getEntities()");
        List<Entity> out = new java.util.ArrayList<>(getPlayers());
        for (Chunk chunk : getLoadedChunks()) {
            if (chunk != null) {
                java.util.Collections.addAll(out, chunk.getEntities());
            }
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——世界生物实体（CoreProtect）。getEntities 的 LivingEntity 子集。 */
    default List<org.bukkit.entity.LivingEntity> getLivingEntities() {
        BehaviorProbe.record("org.bukkit.World.getLivingEntities", "getLivingEntities()");
        List<org.bukkit.entity.LivingEntity> out = new java.util.ArrayList<>(0);
        for (Entity e : getEntities()) {
            if (e instanceof org.bukkit.entity.LivingEntity) {
                out.add((org.bukkit.entity.LivingEntity) e);
            }
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——范围实体（三参形态，CoreProtect）。委托带过滤器形态（null = 全部）。 */
    default Collection<Entity> getNearbyEntities(Location location, double x, double y, double z) {
        BehaviorProbe.record("org.bukkit.World.getNearbyEntities",
                "getNearbyEntities(Location,double,double,double)");
        return getNearbyEntities(location, x, y, z, null);
    }

    /** R4-SA41：范围实体——以 location 为中心、x/y/z 为全宽的包围盒内实体（真实 CraftWorld 语义：
     *  实体位置落入盒内即命中；过滤器 null 视为全部）。原返空列表。 */
    default Collection<Entity> getNearbyEntities(Location location, double x, double y, double z,
                                                 Predicate<? super Entity> filter) {
        BehaviorProbe.record("org.bukkit.World.getNearbyEntities",
                "getNearbyEntities(Location,double,double,double,Predicate)");
        List<Entity> out = new java.util.ArrayList<>(0);
        if (location == null) {
            return out;
        }
        for (Entity e : getEntities()) {
            Location el = e == null ? null : e.getLocation();
            if (el == null) {
                continue;
            }
            if (Math.abs(el.getX() - location.getX()) <= x / 2
                    && Math.abs(el.getY() - location.getY()) <= y / 2
                    && Math.abs(el.getZ() - location.getZ()) <= z / 2
                    && (filter == null || filter.test(e))) {
                out.add(e);
            }
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——生成树（EssentialsX /tree）。隔离舱无世界生成引擎：未生成
     *  （false，真实契约的失败返回值，调用方按失败处理）。 */
    default boolean generateTree(Location location, org.bukkit.TreeType type) {
        BehaviorProbe.record("org.bukkit.World.generateTree", "generateTree(Location,TreeType)");
        if (location == null || type == null) {
            throw new IllegalArgumentException("Location and TreeType cannot be null");
        }
        return false;
    }

    default boolean createExplosion(Location location, float power) {
        BehaviorProbe.record("org.bukkit.World.createExplosion", "createExplosion(Location,float)");
        return false;
    }

    default boolean createExplosion(Location location, float power, boolean setFire) {
        BehaviorProbe.record("org.bukkit.World.createExplosion",
                "createExplosion(Location,float,boolean)");
        return false;
    }

    default Item dropItem(Location location, ItemStack item) {
        BehaviorProbe.record("org.bukkit.World.dropItem", "dropItem(Location,ItemStack)");
        return null;
    }

    default Item dropItemNaturally(Location location, ItemStack item) {
        BehaviorProbe.record("org.bukkit.World.dropItemNaturally",
                "dropItemNaturally(Location,ItemStack)");
        return null;
    }

    default Entity spawnEntity(Location location, EntityType type) {
        BehaviorProbe.record("org.bukkit.World.spawnEntity", "spawnEntity(Location,EntityType)");
        return null;
    }

    default Entity spawn(Location location, Class<? extends Entity> clazz) {
        BehaviorProbe.record("org.bukkit.World.spawn", "spawn(Location,Class)");
        return null;
    }

    default Entity spawn(Location location, Class<? extends Entity> clazz,
                         java.util.function.Consumer<? super Entity> function) {
        BehaviorProbe.record("org.bukkit.World.spawn", "spawn(Location,Class,Consumer)");
        return null;
    }

    default org.bukkit.entity.FallingBlock spawnFallingBlock(Location location,
                                                             org.bukkit.block.data.BlockData data) {
        BehaviorProbe.record("org.bukkit.World.spawnFallingBlock",
                "spawnFallingBlock(Location,BlockData)");
        return null;
    }

    default LightningStrike strikeLightning(Location location) {
        BehaviorProbe.record("org.bukkit.World.strikeLightning", "strikeLightning(Location)");
        return null;
    }

    default LightningStrike strikeLightningEffect(Location location) {
        BehaviorProbe.record("org.bukkit.World.strikeLightningEffect",
                "strikeLightningEffect(Location)");
        return null;
    }

    default void playEffect(Location location, Effect effect, int data) {
        BehaviorProbe.record("org.bukkit.World.playEffect", "playEffect(Location,Effect,int)");
    }

    default void playEffect(Location location, Effect effect, int data, int radius) {
        BehaviorProbe.record("org.bukkit.World.playEffect",
                "playEffect(Location,Effect,int,int)");
    }

    default void playEffect(Location location, Effect effect, Object data) {
        BehaviorProbe.record("org.bukkit.World.playEffect", "playEffect(Location,Effect,Object)");
    }

    default void playSound(Location location, Sound sound, float volume, float pitch) {
        BehaviorProbe.record("org.bukkit.World.playSound", "playSound(Location,Sound,float,float)");
    }

    default void playSound(Location location, Sound sound, SoundCategory category,
                            float volume, float pitch) {
        BehaviorProbe.record("org.bukkit.World.playSound",
                "playSound(Location,Sound,SoundCategory,float,float)");
    }

    default void spawnParticle(Particle particle, double x, double y, double z, int count,
                                double offsetX, double offsetY, double offsetZ) {
        BehaviorProbe.record("org.bukkit.World.spawnParticle",
                "spawnParticle(Particle,double,double,double,int,double,double,double)");
    }

    default void spawnParticle(Particle particle, double x, double y, double z, int count,
                                double offsetX, double offsetY, double offsetZ, Object data) {
        BehaviorProbe.record("org.bukkit.World.spawnParticle",
                "spawnParticle(Particle,double,double,double,int,double,double,double,Object)");
    }

    default void spawnParticle(Particle particle, Location location, int count) {
        BehaviorProbe.record("org.bukkit.World.spawnParticle", "spawnParticle(Particle,Location,int)");
    }

    default void spawnParticle(Particle particle, Location location, int count,
                               double offsetX, double offsetY, double offsetZ) {
        BehaviorProbe.record("org.bukkit.World.spawnParticle",
                "spawnParticle(Particle,Location,int,double,double,double)");
    }

    default void spawnParticle(Particle particle, Location location, int count,
                               double offsetX, double offsetY, double offsetZ, double extra) {
        BehaviorProbe.record("org.bukkit.World.spawnParticle",
                "spawnParticle(Particle,Location,int,double,double,double,double)");
    }

    /** 维度环境（R3-7：public 化——SlimeFun 跨包引用）。 */
    public enum Environment {
        NORMAL,
        NETHER,
        THE_END,
        CUSTOM
    }

    /** 旧式异步区块加载回调（deprecated 面补位——SlimeFun 跨包引用）。 */
    @Deprecated
    public interface ChunkLoadCallback {
        void onLoad(Chunk chunk);
    }
}
