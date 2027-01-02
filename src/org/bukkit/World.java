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

    /** 世界的难度与安全语义面（预生成流程使用）。 */
    default boolean isChunkLoaded(int x, int z) {
        BehaviorProbe.record("org.bukkit.World.isChunkLoaded", "isChunkLoaded(int,int)");
        return false;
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

    default Chunk[] getLoadedChunks() {
        BehaviorProbe.record("org.bukkit.World.getLoadedChunks", "getLoadedChunks()");
        return new Chunk[0];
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

    default int getMinHeight() {
        BehaviorProbe.record("org.bukkit.World.getMinHeight", "getMinHeight()");
        return -64;
    }

    default int getMaxHeight() {
        BehaviorProbe.record("org.bukkit.World.getMaxHeight", "getMaxHeight()");
        return 320;
    }

    default int getHighestBlockYAt(Location location, HeightMap heightMap) {
        BehaviorProbe.record("org.bukkit.World.getHighestBlockYAt",
                "getHighestBlockYAt(Location,HeightMap)");
        return getMinHeight();
    }

    default long getTime() {
        BehaviorProbe.record("org.bukkit.World.getTime", "getTime()");
        return 0L;
    }

    default boolean hasStorm() {
        BehaviorProbe.record("org.bukkit.World.hasStorm", "hasStorm()");
        return false;
    }

    default boolean isThundering() {
        BehaviorProbe.record("org.bukkit.World.isThundering", "isThundering()");
        return false;
    }

    default boolean getPVP() {
        BehaviorProbe.record("org.bukkit.World.getPVP", "getPVP()");
        return true;
    }

    default Object getGameRuleValue(org.bukkit.GameRule rule) {
        BehaviorProbe.record("org.bukkit.World.getGameRuleValue", "getGameRuleValue(GameRule)");
        return null;
    }

    default Collection<Entity> getNearbyEntities(Location location, double x, double y, double z,
                                                 Predicate<? super Entity> filter) {
        BehaviorProbe.record("org.bukkit.World.getNearbyEntities",
                "getNearbyEntities(Location,double,double,double,Predicate)");
        return Collections.emptyList();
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
