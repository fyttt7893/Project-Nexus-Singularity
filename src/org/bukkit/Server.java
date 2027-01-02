package org.bukkit;

import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.World;

/**
 * Bukkit API 内核（NexusLoader BukkitKernel）。
 *
 * 提供真实 org.bukkit.* 运行时：vanilla 宿主 JVM 内加载 Bukkit 插件
 * （跨版本：插件编译期 API 与宿主版本完全解耦，本内核即稳定 API 层）。
 * 实现的每个成员均由池内真实插件的字节码引用面驱动（scripts/scan_bukkit_refs.sh）。
 */
public interface Server {

    String getName();

    String getVersion();

    /** v5：真实 Bukkit API 面（LuckPerms BukkitAudiencesImpl 真实调用，v4 轮 NSME）。 */
    ConsoleCommandSender getConsoleSender();

    /** V9.2：WorldEdit CommandRegistration 真实调用（getHelpMap 缺失根因）。 */
    default org.bukkit.help.HelpMap getHelpMap() {
        return new org.bukkit.help.HelpMap() {
        };
    }

    String getBukkitVersion();

    Logger getLogger();

    PluginManager getPluginManager();

    /** v6：真实 Bukkit 面（LuckPerms BukkitConnectionListener.<init> 真实调用，v6 冒烟 NSME）。 */
    boolean getOnlineMode();

    BukkitScheduler getScheduler();

    Messenger getMessenger();

    Collection<? extends Player> getOnlinePlayers();

    Player getPlayer(String name);

    Player getPlayer(UUID uuid);

    java.util.List<World> getWorlds();

    int broadcastMessage(String message);

    // ==================== R3-7：SlimeFun 重型引用面 ====================

    default org.bukkit.inventory.ItemFactory getItemFactory() {
        return new org.bukkit.inventory.ItemFactory();
    }

    /** R6-12 继承链归一：OfflinePlayer 已定形为接口（纯查找语义——同 R3 集成模式）。 */
    default org.bukkit.OfflinePlayer getOfflinePlayer(UUID id) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOfflinePlayer",
                "getOfflinePlayer(java.util.UUID)");
        // 查找语义：隔离桩无玩家档案注册表，未命中返 null（Bukkit API 契约；
        // OfflinePlayer 为接口不可实例化，历史 new 已按查找语义收敛）
        return null;
    }

    /** R7-12 回归新发现（bukkit_gap_report.md §4 之外：LuckPerms LPBukkitBootstrap
     *  + 池内 8 jar 引用面）：真实 Bukkit 面——按名取离线玩家（真实 API 已
     *  deprecated 但仍在全池引用面，描述符 (Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;）。 */
    @Deprecated
    default org.bukkit.OfflinePlayer getOfflinePlayer(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOfflinePlayer",
                "getOfflinePlayer(java.lang.String)");
        // 查找语义：隔离桩无玩家档案注册表，未命中返 null（与 UUID 形同构）
        return null;
    }

    default org.bukkit.entity.Entity getEntity(UUID uuid) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getEntity",
                "getEntity(java.util.UUID)");
        // 查找语义：隔离桩无实体注册表，未命中返 null（Bukkit API 契约）
        return null;
    }

    default String getUpdateFolder() {
        return "update";
    }

    default int getMaxChainedNeighborUpdates() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getMaxChainedNeighborUpdates",
                "getMaxChainedNeighborUpdates()");
        // Spigot 默认值 1000000（server.properties 默认）
        return 1000000;
    }

    default java.util.Iterator<org.bukkit.inventory.Recipe> recipeIterator() {
        return java.util.Collections.emptyIterator();
    }

    default org.bukkit.profile.PlayerProfile createPlayerProfile(UUID uniqueId, String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.createPlayerProfile",
                "createPlayerProfile(java.util.UUID,java.lang.String)");
        // 桩环境无 Mojang profile 服务，返 null（调用方按可选语义处理）
        return null;
    }

    default org.bukkit.command.PluginCommand getPluginCommand(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getPluginCommand",
                "getPluginCommand(java.lang.String)");
        // 查找语义：按名取插件命令，桩无注册表未命中返 null
        return null;
    }


    /** 热修复 #21（Round 5：Chunky 真实调用）。 */
    org.bukkit.plugin.ServicesManager getServicesManager();

    // ==================== R1-7（SA-1.7）：深层 API 行为级补全 ====================

    /**
     * 按值类型取注册表（1.13+ 注册表面）。
     * 沙箱语义：委托 {@code Registry.lookup(Class)}——命中返真实常量池注册表
     * （MATERIAL/EFFECT/ATTRIBUTE/…），未知类型返空注册表（不返 null，遍历/流安全）。
     *
     * @param type 值类型
     * @param <T> 值类型
     * @return 注册表（永不 null）
     */
    default <T extends org.bukkit.Keyed> org.bukkit.Registry<T> getRegistry(Class<T> type) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getRegistry",
                "getRegistry(java.lang.Class)");
        // 类型 → 常量注册表（未知类型空注册表，避免调用方 NPE）
        return org.bukkit.Registry.lookup(type);
    }

    /**
     * 按名取世界。
     * 沙箱语义：查找语义——隔离桩无世界注册表面时未命中返 null（真实 API 契约）。
     *
     * @param name 世界名
     * @return 世界或 null
     */
    default org.bukkit.World getWorld(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getWorld", "getWorld(java.lang.String)");
        // 查找语义：未命中返 null（与 Bukkit.getWorld 同构）
        return null;
    }

    /**
     * 按 UUID 取世界（1.16+）。
     * 沙箱语义：同 {@link #getWorld(String)}，未命中返 null。
     *
     * @param uuid 世界 UUID
     * @return 世界或 null
     */
    default org.bukkit.World getWorld(UUID uuid) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getWorld", "getWorld(java.util.UUID)");
        // 查找语义：未命中返 null
        return null;
    }

    /**
     * 按键取进度（1.12+）。
     * 沙箱语义：隔离桩无进度数据面，未命中返 null（插件普遍判空后跳过）。
     *
     * @param key 进度键
     * @return 进度或 null
     */
    default org.bukkit.advancement.Advancement getAdvancement(org.bukkit.NamespacedKey key) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getAdvancement",
                "getAdvancement(org.bukkit.NamespacedKey)");
        // 无进度数据面：null（真实 API 契约）
        return null;
    }

    /**
     * 取封禁列表（1.13.4+ 面含嵌套枚举 BanList.Type）。
     * 沙箱语义：返回<strong>有状态</strong>列表实例（add→isBanned→getBanEntry 往返成立，
     * 内存存储不落盘）——原生成面无此方法，插件（EssentialsX/LuckPerms）调用即 NSME。
     *
     * @param type 封禁目标类型
     * @return 封禁列表（永不 null）
     */
    default org.bukkit.BanList getBanList(final org.bukkit.BanList.Type type) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getBanList",
                "getBanList(org.bukkit.BanList$Type)");
        // 有状态承载：每类型独立记录表（内存，不写 banned-*.json）。R4-SA41：记录表迁入 Server 状态舱
        // （按类型持久于本 Server 实例——getBanList 多次调用同一类型共享记录，addBan → isBanned /
        // getIPBans 跨调用往返成立，与真实 CraftServer 单例 BanList 语义一致）。
        final java.util.Map<String, org.bukkit.BanEntry> entries =
                __NexusServerState.of(this).banEntries(type);
        return new org.bukkit.BanList() {
            @Override
            public org.bukkit.BanEntry addBan(String target, String reason, java.util.Date expires,
                    String source) {
                // 真实记录：写入即生效（isBanned/getBanEntry 可读回）
                org.bukkit.BanEntry entry = new org.bukkit.BanEntry(target, reason, expires, source);
                entries.put(target, entry);
                return entry;
            }

            @Override
            public java.util.Set getBanEntries() {
                // 只读快照（遍历安全）
                return java.util.Collections.unmodifiableSet(
                        new java.util.LinkedHashSet<>(entries.values()));
            }

            @Override
            public org.bukkit.BanEntry getBanEntry(String target) {
                // 按目标查记录（未命中 null）
                return target == null ? null : entries.get(target);
            }

            @Override
            public boolean isBanned(String target) {
                // 记录命中即封禁（过期条目视为未封禁，与真实语义一致）
                org.bukkit.BanEntry entry = target == null ? null : entries.get(target);
                return entry != null && !entry.hasExpired();
            }

            @Override
            public void pardon(String target) {
                // 真移除（未命中 no-op）
                if (target != null) {
                    entries.remove(target);
                }
            }
        };
    }

    /**
     * 取计分板管理器。
     * 沙箱语义：返回轻量实现（主计分板/新建计分板均为隔离实例，无持久化面）。
     *
     * @return 计分板管理器（永不 null）
     */
    default org.bukkit.scoreboard.ScoreboardManager getScoreboardManager() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getScoreboardManager",
                "getScoreboardManager()");
        // 接口全 default 成员：匿名承载（无计分板状态面）
        return new org.bukkit.scoreboard.ScoreboardManager() {
        };
    }

    // ==================== R7-12：LuckPerms P2 server/Folia 杂项（bukkit_gap_report.md §4-17~22） ====================

    /** R7-12：真实 Bukkit 面——实体选择器求值（#17，BukkitCommandExecutor）。 */
    default java.util.List<org.bukkit.entity.Entity> selectEntities(
            org.bukkit.command.CommandSender sender, String selector) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.selectEntities",
                "selectEntities(CommandSender,String)");
        // 隔离桩无选择器引擎：无命中（空集语义，调用方按空列表处理）
        return new java.util.ArrayList<>(0);
    }

    /** R7-12：真实 Bukkit 面——精确名取在线玩家（#18，LuckPermsVaultPermission）。 */
    default org.bukkit.entity.Player getPlayerExact(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getPlayerExact",
                "getPlayerExact(String)");
        // 查找语义：无玩家注册表面未命中返 null（与 getPlayer 同构）
        return null;
    }

    /** R7-12：真实 Bukkit 面——命令行派发（#19，BukkitSenderFactory）。 */
    default boolean dispatchCommand(org.bukkit.command.CommandSender sender, String commandLine)
            throws org.bukkit.command.CommandException {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.dispatchCommand",
                "dispatchCommand(CommandSender,String)");
        // 隔离桩无命令派发面：未派发（false，调用方按失败处理）
        return false;
    }

    /** R7-12：真实 Bukkit 面——当前线程是否主服务器线程
     *  （#20，LuckPermsVaultPermission/FoliaSchedulerAdapter）。 */
    default boolean isPrimaryThread() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.isPrimaryThread",
                "isPrimaryThread()");
        // 隔离桩单线程驱动：恒为主线程（无区域化多线程面）
        return true;
    }

    /** R7-12：Folia 面（真实 API 为 @ApiStatus.Experimental，按引用证据定形）——
     *  全局区调度器（#21，FoliaSchedulerAdapter；目标接口已在树）。 */
    default io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getGlobalRegionScheduler",
                "getGlobalRegionScheduler()");
        // 接口全 default 成员：匿名承载（无全局区状态面）
        return new io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler() {
        };
    }

    /** R7-12：Folia 面（真实 API 为 @ApiStatus.Experimental，按引用证据定形）——
     *  区域调度器（#22，FoliaSchedulerAdapter；目标接口已在树）。 */
    default io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getRegionScheduler",
                "getRegionScheduler()");
        return new io.papermc.paper.threadedregions.scheduler.RegionScheduler() {
        };
    }

    // ==================== R8-3：P0 permissions 运行时族补齐（bukkit_gap_report.md §4-11） ====================

    /** R8-3（P0 #11）：真实 Bukkit 面——OP 集合（描述符
     *  {@code ()Ljava/util/Set;}，元素 OfflinePlayer；LuckPerms LPBukkitPlugin
     *  performFinalSetup 真实调用，performFinalSetup 链 v9.5-R2 之后的下一级缺口）。
     *  javap 证据（luckperms-bukkit.jarinjar LPBukkitPlugin 常量池）：
     *  // Method org/bukkit/Server.getOperators:()Ljava/util/Set; */
    default java.util.Set<org.bukkit.OfflinePlayer> getOperators() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOperators",
                "getOperators()");
        // 查找语义：隔离桩无 op 状态注册表，空集（LuckPerms 按集合遍历处理）
        return new java.util.HashSet<>();
    }

    // ==================== R4-SA41：GriefPrevention 服务端 NSME 根修 + 1.20.1 Server 常用面审计补齐 ====================
    // 证据：ASM 扫描 data/component_pool 内 GriefPrevention / Dynmap / EssentialsX / CoreProtect / LuckPerms
    // 五 jar 全部类的 org/bukkit/Server Methodref 面 → 本接口缺 16 个成员（含 getDefaultGameMode 根因）：
    //   [BUKKIT] stage=ON_ENABLE plugin=GriefPrevention :: NoSuchMethodError:
    //   'org.bukkit.GameMode org.bukkit.Server.getDefaultGameMode()'

    /** R4-SA41：Server 级可写状态舱——{@link #setDefaultGameMode} / {@link #getDefaultGameMode}
     * 对称读写的同一源（每 Server 实例独立，弱引用登记，与 World.__NexusIds 同构）。 */
    final class __NexusServerState {
        private static final java.util.Map<Server, __NexusServerState> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        /** null = 插件尚未 set（读取时先问宿主真值，再回退 SURVIVAL）。 */
        GameMode defaultGameMode;

        /** 按封禁类型分表的记录表（getBanList 每次调用取同一张表：addBan → isBanned/getIPBans 跨调用往返）。 */
        private final java.util.Map<org.bukkit.BanList.Type, java.util.Map<String, org.bukkit.BanEntry>> bans =
                new java.util.EnumMap<>(org.bukkit.BanList.Type.class);

        java.util.Map<String, org.bukkit.BanEntry> banEntries(org.bukkit.BanList.Type type) {
            return bans.computeIfAbsent(type, t -> new java.util.LinkedHashMap<>());
        }

        static __NexusServerState of(Server server) {
            return STATES.computeIfAbsent(server, s -> new __NexusServerState());
        }
    }

    /** R4-SA41：宿主 MinecraftServer 实例（经 TranslationEngine 桥；纯 JVM/未就绪返 null）。 */
    private static Object __nexusHostServer() {
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            return engine == null ? null : engine.bridge().dedicatedServer();
        } catch (Throwable t) {
            return null;
        }
    }

    /** R4-SA41：宿主无参方法解析+调用（mojmap owner/name 经桥翻译；无映射/无宿主/失败返 null）。 */
    private static Object __nexusHostCall(Object target, String mojmapOwner, String name) {
        if (target == null) {
            return null;
        }
        try {
            java.lang.reflect.Method m = nexus.translate.TranslationEngine.get().bridge()
                    .mcMethod(mojmapOwner, name, "");
            return m == null ? null : m.invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** R4-SA41：宿主数值读取（Number 以外的结果视为未命中，由调用方给定 server.properties 默认值）。 */
    private static int __nexusHostInt(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    /** R4-SA41：宿主字符串读取（null 以外均真实，含空串——server-ip 默认即空串）。 */
    private static String __nexusHostString(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    /**
     * 服务器默认游戏模式（真实 Bukkit 1.20.1 面；GriefPrevention onEnable 真实调用——Round 4 服务端
     * NSME 根因）。
     * 沙箱语义：三源仲裁，永不 null——①插件经 {@link #setDefaultGameMode} 写入的状态舱值（对称读写
     * 同一源）→ ②宿主 {@code MinecraftServer.getDefaultGameType()}（server.properties {@code gamemode}
     * 的运行时真值，GameType 枚举名与 GameMode 同名直映）→ ③{@link GameMode#SURVIVAL}（Bukkit 契约默认）。
     */
    default GameMode getDefaultGameMode() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getDefaultGameMode", "getDefaultGameMode()");
        GameMode set = __NexusServerState.of(this).defaultGameMode;
        if (set != null) {
            return set;
        }
        Object host = __nexusHostCall(__nexusHostServer(), "net.minecraft.server.MinecraftServer",
                "getDefaultGameType");
        if (host instanceof Enum) {
            try {
                return GameMode.valueOf(((Enum<?>) host).name());
            } catch (IllegalArgumentException ignored) {
                // NOT_SET 等非玩家模式常量：回退契约默认值
            }
        }
        return GameMode.SURVIVAL;
    }

    /** R4-SA41：真实 Bukkit 面——与 {@link #getDefaultGameMode} 对称的状态舱写入（null 入参按
     *  真实契约拒绝：IllegalArgumentException）。 */
    default void setDefaultGameMode(GameMode mode) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.setDefaultGameMode", "setDefaultGameMode(GameMode)");
        if (mode == null) {
            throw new IllegalArgumentException("GameMode cannot be null");
        }
        __NexusServerState.of(this).defaultGameMode = mode;
    }

    /** R4-SA41：真实 Bukkit 面——IP 封禁集合（Dynmap）。有状态：从 {@link #getBanList} 的 IP 列表
     *  投影目标串（addBan → getIPBans 往返成立，与 NAME 列表同源）。 */
    default java.util.Set<String> getIPBans() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getIPBans", "getIPBans()");
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Object entry : getBanList(org.bukkit.BanList.Type.IP).getBanEntries()) {
            if (entry instanceof org.bukkit.BanEntry) {
                out.add(((org.bukkit.BanEntry) entry).getTarget());
            }
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——监听端口（CoreProtect）。宿主 {@code DedicatedServer.getPort()}
     * 真值，未命中回退 server.properties 默认 25565。 */
    default int getPort() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getPort", "getPort()");
        Object server = __nexusHostServer();
        Object value = __nexusHostCall(server, "net.minecraft.server.dedicated.DedicatedServer", "getPort");
        if (value == null) {
            value = __nexusHostCall(server, "net.minecraft.server.MinecraftServer", "getPort");
        }
        return __nexusHostInt(value, 25565);
    }

    /** R4-SA41：真实 Bukkit 面——MOTD（Dynmap）。宿主 {@code DedicatedServer.getMotd()} 真值，
     *  未命中回退 server.properties 默认 "A Minecraft Server"。 */
    default String getMotd() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getMotd", "getMotd()");
        Object server = __nexusHostServer();
        Object value = __nexusHostCall(server, "net.minecraft.server.dedicated.DedicatedServer", "getMotd");
        if (value == null) {
            value = __nexusHostCall(server, "net.minecraft.server.MinecraftServer", "getMotd");
        }
        return __nexusHostString(value, "A Minecraft Server");
    }

    /** R4-SA41：真实 Bukkit 面——绑定地址（Dynmap）。宿主 {@code DedicatedServer.getServerIp()}
     *  真值；server.properties {@code server-ip} 默认为空串（空串即"绑定全部接口"的真实状态，原样返回）。 */
    default String getIp() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getIp", "getIp()");
        return __nexusHostString(__nexusHostCall(__nexusHostServer(),
                "net.minecraft.server.dedicated.DedicatedServer", "getServerIp"), "");
    }

    /** R4-SA41：真实 Bukkit 面——最大在线数（Dynmap/EssentialsX）。宿主 {@code getMaxPlayers()}
     *  真值（MinecraftServer 声明，PlayerList 委托），未命中回退 server.properties 默认 20。 */
    default int getMaxPlayers() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getMaxPlayers", "getMaxPlayers()");
        return __nexusHostInt(__nexusHostCall(__nexusHostServer(),
                "net.minecraft.server.MinecraftServer", "getMaxPlayers"), 20);
    }

    /** R4-SA41：真实 Bukkit 面——服务器显示名（Dynmap）。spigot.yml {@code settings.server-name}
     *  默认值（无 Spigot 配置面，契约默认常量）。 */
    default String getServerName() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getServerName", "getServerName()");
        return "Unknown Server";
    }

    /** R4-SA41：真实 Bukkit 面——离线玩家全集（GriefPrevention）。与 {@link #getOfflinePlayer}
     *  查找语义一致：隔离桩无玩家档案注册表 → 空数组（非 null，遍历/长度读取安全）。 */
    default org.bukkit.OfflinePlayer[] getOfflinePlayers() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getOfflinePlayers", "getOfflinePlayers()");
        return new org.bukkit.OfflinePlayer[0];
    }

    /** R4-SA41：真实 Bukkit 面——按成品取配方（EssentialsX）。与 {@link #recipeIterator} 同源：
     *  隔离桩无配方注册表 → 空列表（非 null）。 */
    default java.util.List<org.bukkit.inventory.Recipe> getRecipesFor(org.bukkit.inventory.ItemStack result) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getRecipesFor", "getRecipesFor(ItemStack)");
        return new java.util.ArrayList<>(0);
    }

    /** R4-SA41：真实 Bukkit 面——前缀匹配在线玩家（CoreProtect/EssentialsX）。真实语义：在线玩家中
     *  名字以给定前缀开头（忽略大小写）者；无注册表面即空列表（可变列表，调用方可排序）。 */
    default java.util.List<Player> matchPlayer(String name) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.matchPlayer", "matchPlayer(String)");
        java.util.List<Player> out = new java.util.ArrayList<>();
        if (name == null) {
            return out;
        }
        String prefix = name.toLowerCase(java.util.Locale.ROOT);
        for (Player p : getOnlinePlayers()) {
            String pn = p == null ? null : p.getName();
            if (pn != null && pn.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                out.add(p);
            }
        }
        return out;
    }

    /** R4-SA41：真实 Bukkit 面——是否正在停服（CoreProtect 消费者退出判定）。隔离桩无停服状态机：
     *  未停服（false；插件按"继续工作"处理，与在线宿主状态一致）。 */
    default boolean isStopping() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.isStopping", "isStopping()");
        return false;
    }

    /** R4-SA41：真实 Bukkit 面——平均刻耗时 ms（CoreProtect TickTimeMonitor 自适应批预算；其自身
     *  对 LinkageError 回退 -1）。宿主 {@code MinecraftServer.getTickTimesNanos()}（1.20.5+，纳秒）
     *  → {@code getTickTimes()}（1.20.1，毫秒）真值均值；无宿主/无映射回退标称 50.0（20 TPS）。 */
    default double getAverageTickTime() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getAverageTickTime", "getAverageTickTime()");
        Object server = __nexusHostServer();
        Object times = __nexusHostCall(server, "net.minecraft.server.MinecraftServer", "getTickTimesNanos");
        if (times instanceof long[]) {
            long[] nanos = (long[]) times;
            if (nanos.length == 0) {
                return 50.0D;
            }
            double sum = 0D;
            for (long n : nanos) {
                sum += n;
            }
            return sum / nanos.length / 1_000_000D;
        }
        times = __nexusHostCall(server, "net.minecraft.server.MinecraftServer", "getTickTimes");
        if (times instanceof float[]) {
            float[] ms = (float[]) times;
            if (ms.length == 0) {
                return 50.0D;
            }
            double sum = 0D;
            for (float v : ms) {
                sum += v;
            }
            return sum / ms.length;
        }
        return 50.0D;
    }

    /** R4-SA41：Paper/Folia 面（CoreProtect 消费者派发）。真实 AsyncScheduler 实例（树内类型；
     *  runNow/runDelayed 任务面由该类承载）。 */
    default io.papermc.paper.threadedregions.scheduler.AsyncScheduler getAsyncScheduler() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getAsyncScheduler", "getAsyncScheduler()");
        return new io.papermc.paper.threadedregions.scheduler.AsyncScheduler();
    }

    /** R4-SA41：真实 Bukkit 面——UnsafeValues（EssentialsX 物品 NBT 修改入口）。树内接口全 default
     *  成员：匿名承载（版本/数据面/legacy 换算均为该接口行为级实现）。 */
    default org.bukkit.UnsafeValues getUnsafe() {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.getUnsafe", "getUnsafe()");
        return new org.bukkit.UnsafeValues() {
        };
    }

    /** R4-SA41：真实 Bukkit 面——按串创建 BlockData（CoreProtect 回滚）。真实语义：入参形如
     *  {@code minecraft:stone[facing=north]} 或 {@code stone}，材质段经 {@link Material#matchMaterial}
     *  解析；无法解析按真实契约抛 IllegalArgumentException（非 null 返回）。 */
    default org.bukkit.block.data.BlockData createBlockData(String data) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.createBlockData", "createBlockData(String)");
        if (data == null) {
            throw new IllegalArgumentException("data cannot be null");
        }
        String base = data.trim();
        int bracket = base.indexOf('[');
        if (bracket >= 0) {
            base = base.substring(0, bracket);
        }
        org.bukkit.Material material = org.bukkit.Material.matchMaterial(base);
        if (material == null) {
            throw new IllegalArgumentException("Could not parse data: " + data);
        }
        return new org.bukkit.block.data.BlockData(material);
    }

    /** R4-SA41：真实 Bukkit 面——自定义容量背包（EssentialsX）。真实语义：size 须为 9 的倍数且
     *  9..54（否则 IllegalArgumentException，与 CraftServer 一致）；返回有状态背包——容量/持有者
     *  为构造入参真实值，槽位内容经 Inventory 自身注册表（setItem → getItem 往返成立）。 */
    default org.bukkit.inventory.Inventory createInventory(org.bukkit.inventory.InventoryHolder holder,
                                                            int size, String title) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.Server.createInventory",
                "createInventory(InventoryHolder,int,String)");
        if (size % 9 != 0 || size < 9 || size > 54) {
            throw new IllegalArgumentException(
                    "Size for custom inventory must be a multiple of 9 between 9 and 54 slots (got " + size + ")");
        }
        final int slots = size;
        return new org.bukkit.inventory.Inventory() {
            @Override
            public int getSize() {
                // 构造入参容量（真实语义）
                return slots;
            }

            @Override
            public org.bukkit.inventory.InventoryHolder getHolder() {
                return holder;
            }

            @Override
            public org.bukkit.inventory.InventoryHolder getHolder(boolean useSnapshot) {
                return holder;
            }
        };
    }
}
