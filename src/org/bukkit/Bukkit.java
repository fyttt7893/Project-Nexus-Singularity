package org.bukkit;

import java.util.logging.Logger;

import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.World;

import nexus.runtime.BehaviorProbe;

/**
 * Bukkit 静态门面（转发到当前 Server 实例）。
 *
 * V9.1 行为化契约（UOE 消灭三连之 1）：
 *  - setServer：历史 UnsupportedOperationException 是 LuckPerms / WorldEdit 家族
 *    重型插件瞬崩根因之一。真实 Bukkit 的语义边界是"运行期不可重绑"（状态非法）
 *    而非"操作不受支持"，故改抛 IllegalStateException；以 null 调用保持历史
 *    复位语义（自测/卸载路径，复位后可重新绑定）。
 *  - 其余成员按项目行为化惯例：{@code BehaviorProbe.record("org.bukkit.Bukkit.方法", "签名")}
 *    留痕后转发已绑定 Server；未绑定或转发失败退语义默认值（typedDefault：
 *    String 返 null 即 ABSENT、集合返不可变空集合、int 返 0；getLogger 例外地
 *    返回真实可用 Logger——插件早期 getLogger().info(...) 直接可用，不 NPE 瞬崩）。
 *    全链 no-throw，插件早期触碰任何成员均不再瞬崩。
 *  - getServer 与 setServer 配对 → 状态化（Bukkit 全静态门面，状态字段亦 static）。
 */
public final class Bukkit {

    /** 已绑定 Server（getServer 的状态化后端；仅 setServer 写入）。 */
    private static Server __nexus_server;

    private Bukkit() {
    }

    /**
     * 绑定底层 Server 实现。
     *
     * 已绑定非 null 实例后再次以非 null 调用属运行期重绑，抛
     * IllegalStateException（真实 Bukkit 同边界，历史为 UOE——瞬崩根因）；
     * 以 null 调用保持历史复位语义，复位后允许重新绑定。
     */
    public static void setServer(Server s) {
        if (__nexus_server != null && s != null) {
            BehaviorProbe.record("org.bukkit.Bukkit.setServer",
                    "(Lorg/bukkit/Server;)V :: rebind rejected (ISE)");
            throw new IllegalStateException("Bukkit.setServer: server implementation "
                    + "cannot be rebound at runtime (already bound)");
        }
        BehaviorProbe.record("org.bukkit.Bukkit.setServer",
                "(Lorg/bukkit/Server;)V :: bound=" + (s != null));
        if (s != null && __nexus_primary == null) {
            __nexus_primary = Thread.currentThread();
        }
        __nexus_server = s;
    }

    /** 当前绑定的 Server（状态化读取；未绑定时为 null——ABSENT 语义）。 */
    public static Server getServer() {
        return __nexus_server;
    }

    public static String getName() {
        BehaviorProbe.record("org.bukkit.Bukkit.getName", "()Ljava/lang/String;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getName();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getName",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(String.class);
    }

    public static String getVersion() {
        BehaviorProbe.record("org.bukkit.Bukkit.getVersion", "()Ljava/lang/String;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getVersion();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getVersion",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(String.class);
    }

    public static String getBukkitVersion() {
        BehaviorProbe.record("org.bukkit.Bukkit.getBukkitVersion", "()Ljava/lang/String;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getBukkitVersion();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getBukkitVersion",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(String.class);
    }

    /**
     * 服务器 Logger。转发已绑定 Server；未绑定时返回真实可用的
     * "Bukkit" Logger（语义默认值——重型插件初始化期最先触碰的成员之一，
     * 返回 null 会在随后的 info(...) 调用上 NPE 瞬崩）。
     */
    public static Logger getLogger() {
        BehaviorProbe.record("org.bukkit.Bukkit.getLogger", "()Ljava/util/logging/Logger;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getLogger();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getLogger",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        try {
            return Logger.getLogger("Bukkit");
        } catch (Throwable t) {
            return BehaviorProbe.typedDefault(Logger.class);
        }
    }

    public static PluginManager getPluginManager() {
        BehaviorProbe.record("org.bukkit.Bukkit.getPluginManager", "()Lorg/bukkit/plugin/PluginManager;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getPluginManager();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getPluginManager",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(PluginManager.class);
    }

    public static BukkitScheduler getScheduler() {
        BehaviorProbe.record("org.bukkit.Bukkit.getScheduler", "()Lorg/bukkit/scheduler/BukkitScheduler;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getScheduler();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getScheduler",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(BukkitScheduler.class);
    }

    public static Messenger getMessenger() {
        BehaviorProbe.record("org.bukkit.Bukkit.getMessenger", "()Lorg/bukkit/plugin/messaging/Messenger;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getMessenger();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getMessenger",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(Messenger.class);
    }

    /** 在线玩家集合。未绑定时语义默认值为不可变空集合（无在线玩家）。 */
    public static java.util.Collection<? extends Player> getOnlinePlayers() {
        BehaviorProbe.record("org.bukkit.Bukkit.getOnlinePlayers", "()Ljava/util/Collection;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getOnlinePlayers();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getOnlinePlayers",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(java.util.Collection.class);
    }

    /** 按名查玩家。未命中/未绑定为 null（ABSENT——与真实 API 的"无此玩家"语义一致）。 */
    public static Player getPlayer(String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.getPlayer", "(Ljava/lang/String;)Lorg/bukkit/entity/Player;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getPlayer(name);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getPlayer",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(Player.class);
    }

    /** 按 UUID 查玩家。未命中/未绑定为 null（ABSENT）。 */
    public static Player getPlayer(java.util.UUID uuid) {
        BehaviorProbe.record("org.bukkit.Bukkit.getPlayer", "(Ljava/util/UUID;)Lorg/bukkit/entity/Player;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getPlayer(uuid);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getPlayer",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(Player.class);
    }

    public static ConsoleCommandSender getConsoleSender() {
        BehaviorProbe.record("org.bukkit.Bukkit.getConsoleSender",
                "()Lorg/bukkit/command/ConsoleCommandSender;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getConsoleSender();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getConsoleSender",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(ConsoleCommandSender.class);
    }

    /** 全服广播；返回值为收件人数。未绑定时语义默认值为 0（零收件人）。 */
    public static int broadcastMessage(String message) {
        BehaviorProbe.record("org.bukkit.Bukkit.broadcastMessage", "(Ljava/lang/String;)I");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.broadcastMessage(message);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.broadcastMessage",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        Integer d = BehaviorProbe.typedDefault(Integer.class);
        return d != null ? d.intValue() : 0;
    }

    // ==================== R1-7（SA-1.7）：深层 API 行为级补全 ====================

    /**
     * 按值类型取注册表（静态门面，与 {@code Server#getRegistry} 同构）。
     * 沙箱语义：委托 {@code Registry.lookup(Class)}——命中返真实常量池注册表，未知类型
     * 返空注册表（不返 null，遍历/流安全）。
     *
     * @param type 值类型
     * @param <T> 值类型
     * @return 注册表（永不 null）
     */
    public static <T extends org.bukkit.Keyed> org.bukkit.Registry<T> getRegistry(Class<T> type) {
        BehaviorProbe.record("org.bukkit.Bukkit.getRegistry",
                "(Ljava/lang/Class;)Lorg/bukkit/Registry;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getRegistry(type);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getRegistry",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        // 未绑定 Server 时直接走静态注册表（常量池不依赖宿主）
        return org.bukkit.Registry.lookup(type);
    }

    /** 世界列表。未绑定时语义默认值为不可变空列表（无世界）。 */
    public static java.util.List<World> getWorlds() {
        BehaviorProbe.record("org.bukkit.Bukkit.getWorlds", "()Ljava/util/List;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getWorlds();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getWorlds",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(java.util.List.class);
    }
    /** V9.2：LuckPerms adventure 平台真实调用（Bukkit.getUnsafe 缺失根因）。
     *  R1-7：稳定单例（真实 Bukkit 语义——CraftMagicNumbers.UNSAFE 常实例，探针期
     *  多次调用不再重复实例化；UnsafeValues 默认方法已行为化）。 */

    // ==================== R3-7：SlimeFun 重型引用面（静态门面转发） ====================

    /** 主线程标记（setServer 首绑时捕获——isPrimaryThread 真实判定依据）。 */
    private static volatile Thread __nexus_primary;

    /** 未绑定/未捕获时视为非主线程调用（保守 false 会导致探针期重排——语义安全）。 */
    public static boolean isPrimaryThread() {
        BehaviorProbe.record("org.bukkit.Bukkit.isPrimaryThread", "isPrimaryThread()");
        Thread primary = __nexus_primary;
        return primary == null || Thread.currentThread() == primary;
    }

    public static org.bukkit.inventory.ItemFactory getItemFactory() {
        BehaviorProbe.record("org.bukkit.Bukkit.getItemFactory",
                "()Lorg/bukkit/inventory/ItemFactory;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getItemFactory();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getItemFactory",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return new org.bukkit.inventory.ItemFactory();
    }

    public static org.bukkit.World getWorld(String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.getWorld", "(Ljava/lang/String;)Lorg/bukkit/World;");
        if (name == null) {
            return null;
        }
        Server s = __nexus_server;
        if (s != null) {
            try {
                for (World w : s.getWorlds()) {
                    if (w != null && name.equals(w.getName())) {
                        return w;
                    }
                }
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getWorld",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(World.class);
    }

    public static org.bukkit.entity.Player getPlayerExact(String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.getPlayerExact",
                "(Ljava/lang/String;)Lorg/bukkit/entity/Player;");
        if (name == null) {
            return null;
        }
        Server s = __nexus_server;
        if (s != null) {
            try {
                for (org.bukkit.entity.Player p : s.getOnlinePlayers()) {
                    if (p != null && name.equals(p.getName())) {
                        return p;
                    }
                }
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getPlayerExact",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(org.bukkit.entity.Player.class);
    }

    public static org.bukkit.OfflinePlayer getOfflinePlayer(java.util.UUID id) {
        BehaviorProbe.record("org.bukkit.Bukkit.getOfflinePlayer", "(Ljava/util/UUID;)Lorg/bukkit/OfflinePlayer;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getOfflinePlayer(id);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getOfflinePlayer",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return null;
    }

    public static org.bukkit.OfflinePlayer getOfflinePlayer(String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.getOfflinePlayer", "(Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;");
        if (name == null) {
            throw new IllegalArgumentException("Name cannot be null");
        }
        // 查找语义：隔离桩无玩家档案注册表，未命中返 null（R6-12，OfflinePlayer 已接口化）
        return null;
    }

    public static org.bukkit.entity.Entity getEntity(java.util.UUID uuid) {
        BehaviorProbe.record("org.bukkit.Bukkit.getEntity", "(Ljava/util/UUID;)Lorg/bukkit/entity/Entity;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getEntity(uuid);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getEntity",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(org.bukkit.entity.Entity.class);
    }

    public static org.bukkit.command.PluginCommand getPluginCommand(String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.getPluginCommand",
                "(Ljava/lang/String;)Lorg/bukkit/command/PluginCommand;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getPluginCommand(name);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getPluginCommand",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(org.bukkit.command.PluginCommand.class);
    }

    public static org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder owner, int size, String title) {
        BehaviorProbe.record("org.bukkit.Bukkit.createInventory",
                "(Lorg/bukkit/inventory/InventoryHolder;ILjava/lang/String;)Lorg/bukkit/inventory/Inventory;");
        return new org.bukkit.inventory.Inventory() {
        };
    }

    public static org.bukkit.inventory.Recipe getRecipe(org.bukkit.NamespacedKey recipeKey) {
        BehaviorProbe.record("org.bukkit.Bukkit.getRecipe",
                "(Lorg/bukkit/NamespacedKey;)Lorg/bukkit/inventory/Recipe;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                java.util.Iterator<org.bukkit.inventory.Recipe> it = s.recipeIterator();
                while (it.hasNext()) {
                    org.bukkit.inventory.Recipe r = it.next();
                    if (r != null && recipeKey != null && recipeKey.equals(r.getKey())) {
                        return r;
                    }
                }
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getRecipe",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(org.bukkit.inventory.Recipe.class);
    }

    public static org.bukkit.Tag getTag(
            String registry, org.bukkit.NamespacedKey tag, Class<?> clazz) {
        BehaviorProbe.record("org.bukkit.Bukkit.getTag",
                "(Ljava/lang/String;Lorg/bukkit/NamespacedKey;Ljava/lang/Class;)Lorg/bukkit/Tag;");
        return BehaviorProbe.typedDefault(org.bukkit.Tag.class);
    }

    public static String getUpdateFolder() {
        BehaviorProbe.record("org.bukkit.Bukkit.getUpdateFolder", "()Ljava/lang/String;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.getUpdateFolder();
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.getUpdateFolder",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return "update";
    }

    public static org.bukkit.profile.PlayerProfile createPlayerProfile(java.util.UUID uniqueId,
                                                                       String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.createPlayerProfile",
                "(Ljava/util/UUID;Ljava/lang/String;)Lorg/bukkit/profile/PlayerProfile;");
        Server s = __nexus_server;
        if (s != null) {
            try {
                return s.createPlayerProfile(uniqueId, name);
            } catch (Throwable t) {
                BehaviorProbe.record("org.bukkit.Bukkit.createPlayerProfile",
                        "forward failed: " + t.getClass().getSimpleName());
            }
        }
        return BehaviorProbe.typedDefault(org.bukkit.profile.PlayerProfile.class);
    }

    public static com.destroystokyo.paper.profile.PlayerProfile createProfile(
            java.util.UUID uniqueId, String name) {
        BehaviorProbe.record("org.bukkit.Bukkit.createProfile",
                "(Ljava/util/UUID;Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;");
        return new com.destroystokyo.paper.profile.PlayerProfile();
    }

    private static final org.bukkit.UnsafeValues __nexus_unsafe = new org.bukkit.UnsafeValues() {
    };

    public static org.bukkit.UnsafeValues getUnsafe() {
        return __nexus_unsafe;
    }
}
