package org.bukkit.entity;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import nexus.runtime.BehaviorProbe;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/**
 * Bukkit Player 抽象（跨宿主版本经 HostBridge 映射驱动实现）。
 *
 * R3-7：SlimeFun 重型面全量落位（52 引用点）——per-player 真状态舱（血量/饥饿/
 * 饱和/等级/火刻/冻刻 set-get 真往返）、真玩家背包/末影箱实例（槽位真存储）、
 * 药水族（聚合添加/查询/移除经 LivingEntity 侧真实现覆盖）、视线/目标方块（ABSENT
 * 语义）、spigot() 扩展门面（bungeecord 组件消息面）。
 *
 * R6-12 继承链归一：真实 API 形态 Player extends HumanEntity（HumanEntity extends
 * LivingEntity, AnimalTamer, InventoryHolder；Entity 经 LivingEntity 传递继承）。
 * hasPermission 等权限面单点声明归 Permissible 链（本接口 extends CommandSender）。
 *
 * <p>R1-7（SA-1.7 深层 API 补全）：按 Paper 真实形态补 {@code net.kyori.adventure.audience.Audience}
 * 超型——Paper 编译的插件对 {@code Player#sendActionBar(Component)}/{@code sendMessage(Component)}/
 * {@code showTitle(Title)} 的调用为 {@code invokeinterface}，缺少该超型即 NSME。Audience 全部成员
 * 均为 default（无新增抽象方法，现有实现类零改动即可继续编译）。
 */
public interface Player extends HumanEntity, CommandSender,
        net.kyori.adventure.audience.Audience {

    String getDisplayName();

    void setDisplayName(String name);

    boolean isOnline();

    UUID getUniqueId();

    boolean hasPlayedBefore();

    void sendPluginMessage(Plugin source, String channel, byte[] message);

    /** R3-7：per-player 真状态舱（set/get 真往返——行为级，非探针假值）。 */
    final class __NexusState {
        private static final java.util.Map<Player, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            double health = 20.0D;
            int fireTicks;
            int freezeTicks;
            int foodLevel = 20;
            float saturation = 5.0F;
            int level;
            GameMode gameMode = GameMode.SURVIVAL;
            PlayerInventory inventory;
            Inventory enderChest;
        }

        static State of(Player player) {
            return STATES.computeIfAbsent(player, p -> new State());
        }
    }

    default PlayerInventory getInventory() {
        BehaviorProbe.record("org.bukkit.entity.Player.getInventory", "getInventory()");
        __NexusState.State s = __NexusState.of(this);
        if (s.inventory == null) {
            s.inventory = new PlayerInventory() {
            };
        }
        return s.inventory;
    }

    default Inventory getEnderChest() {
        BehaviorProbe.record("org.bukkit.entity.Player.getEnderChest", "getEnderChest()");
        __NexusState.State s = __NexusState.of(this);
        if (s.enderChest == null) {
            s.enderChest = new Inventory() {
            };
        }
        return s.enderChest;
    }

    default EntityEquipment getEquipment() {
        BehaviorProbe.record("org.bukkit.entity.Player.getEquipment", "getEquipment()");
        return null;
    }

    default double getHealth() {
        BehaviorProbe.record("org.bukkit.entity.Player.getHealth", "getHealth()");
        return __NexusState.of(this).health;
    }

    default void setHealth(double health) {
        BehaviorProbe.record("org.bukkit.entity.Player.setHealth", "setHealth(double)");
        if (health < 0.0D) {
            throw new IllegalArgumentException("Health must be greater than or equal to 0");
        }
        __NexusState.of(this).health = health;
    }

    default void damage(double amount) {
        BehaviorProbe.record("org.bukkit.entity.Player.damage", "damage(double)");
        if (amount < 0.0D) {
            throw new IllegalArgumentException("Damage amount must be non-negative");
        }
        __NexusState.State s = __NexusState.of(this);
        s.health = Math.max(0.0D, s.health - amount);
    }

    default int getFireTicks() {
        BehaviorProbe.record("org.bukkit.entity.Player.getFireTicks", "getFireTicks()");
        return __NexusState.of(this).fireTicks;
    }

    default void setFireTicks(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.Player.setFireTicks", "setFireTicks(int)");
        __NexusState.of(this).fireTicks = ticks;
    }

    default int getFreezeTicks() {
        BehaviorProbe.record("org.bukkit.entity.Player.getFreezeTicks", "getFreezeTicks()");
        return __NexusState.of(this).freezeTicks;
    }

    default void setFreezeTicks(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.Player.setFreezeTicks", "setFreezeTicks(int)");
        __NexusState.of(this).freezeTicks = ticks;
    }

    default void setFallDistance(float distance) {
        BehaviorProbe.record("org.bukkit.entity.Player.setFallDistance", "setFallDistance(float)");
    }

    default int getFoodLevel() {
        BehaviorProbe.record("org.bukkit.entity.Player.getFoodLevel", "getFoodLevel()");
        return __NexusState.of(this).foodLevel;
    }

    default void setFoodLevel(int foodLevel) {
        BehaviorProbe.record("org.bukkit.entity.Player.setFoodLevel", "setFoodLevel(int)");
        if (foodLevel < 0) {
            throw new IllegalArgumentException("Food level must be non-negative");
        }
        __NexusState.of(this).foodLevel = foodLevel;
    }

    default float getSaturation() {
        BehaviorProbe.record("org.bukkit.entity.Player.getSaturation", "getSaturation()");
        return __NexusState.of(this).saturation;
    }

    default void setSaturation(float saturation) {
        BehaviorProbe.record("org.bukkit.entity.Player.setSaturation", "setSaturation(float)");
        __NexusState.of(this).saturation = Math.max(0.0F, saturation);
    }

    default int getLevel() {
        BehaviorProbe.record("org.bukkit.entity.Player.getLevel", "getLevel()");
        return __NexusState.of(this).level;
    }

    default void setLevel(int level) {
        BehaviorProbe.record("org.bukkit.entity.Player.setLevel", "setLevel(int)");
        __NexusState.of(this).level = Math.max(0, level);
    }

    default GameMode getGameMode() {
        BehaviorProbe.record("org.bukkit.entity.Player.getGameMode", "getGameMode()");
        return __NexusState.of(this).gameMode;
    }

    default org.bukkit.attribute.AttributeInstance getAttribute(
            org.bukkit.attribute.Attribute attribute) {
        BehaviorProbe.record("org.bukkit.entity.Player.getAttribute", "getAttribute(Attribute)");
        // R1-7 行为级：per-player 属性状态舱派发（真实基值 + 修饰器表，写入可读回）
        return org.bukkit.attribute.AttributeInstance.Holder.of(this, attribute);
    }

    default Location getEyeLocation() {
        BehaviorProbe.record("org.bukkit.entity.Player.getEyeLocation", "getEyeLocation()");
        Location loc = getLocation();
        return loc == null ? null : loc.clone().add(0, 1.62D, 0);
    }

    default List<org.bukkit.entity.Entity> getNearbyEntities(double x, double y, double z) {
        BehaviorProbe.record("org.bukkit.entity.Player.getNearbyEntities",
                "getNearbyEntities(double,double,double)");
        return Collections.<org.bukkit.entity.Entity>emptyList();
    }

    default BlockFace getFacing() {
        BehaviorProbe.record("org.bukkit.entity.Player.getFacing", "getFacing()");
        return BlockFace.SELF;
    }

    default List<org.bukkit.block.Block> getLineOfSight(Set<org.bukkit.Material> transparent,
                                                        int maxDistance) {
        BehaviorProbe.record("org.bukkit.entity.Player.getLineOfSight",
                "getLineOfSight(Set,int)");
        return Collections.<org.bukkit.block.Block>emptyList();
    }

    default org.bukkit.block.Block getTargetBlock(Set<org.bukkit.Material> transparent,
                                                  int maxDistance) {
        BehaviorProbe.record("org.bukkit.entity.Player.getTargetBlock", "getTargetBlock(Set,int)");
        return null;
    }

    default org.bukkit.block.Block getTargetBlockExact(int maxDistance,
                                                      FluidCollisionMode fluidCollisionMode) {
        BehaviorProbe.record("org.bukkit.entity.Player.getTargetBlockExact",
                "getTargetBlockExact(int,FluidCollisionMode)");
        return null;
    }

    default boolean isBlocking() {
        BehaviorProbe.record("org.bukkit.entity.Player.isBlocking", "isBlocking()");
        return false;
    }

    default boolean isGliding() {
        BehaviorProbe.record("org.bukkit.entity.Player.isGliding", "isGliding()");
        return false;
    }

    default boolean isSneaking() {
        BehaviorProbe.record("org.bukkit.entity.Player.isSneaking", "isSneaking()");
        return false;
    }

    default boolean isDead() {
        BehaviorProbe.record("org.bukkit.entity.Player.isDead", "isDead()");
        return getHealth() <= 0.0D;
    }

    /**
     * 当前生效的药水效果。
     * 沙箱语义：与 LivingEntity 同状态舱的只读快照（add→getActive 往返成立）。
     *
     * @return 效果集合（永不 null）
     */
    @Override
    default java.util.Collection<PotionEffect> getActivePotionEffects() {
        BehaviorProbe.record("org.bukkit.entity.Player.getActivePotionEffects",
                "getActivePotionEffects()");
        // 只读快照（与 LivingEntity 同舱，避免双状态不一致）
        return java.util.Collections.unmodifiableCollection(
                new java.util.ArrayList<>(
                        org.bukkit.entity.LivingEntity.__NexusState.of(this).potionEffects.values()));
    }

    default boolean addPotionEffect(PotionEffect effect) {
        BehaviorProbe.record("org.bukkit.entity.Player.addPotionEffect",
                "addPotionEffect(PotionEffect)");
        // R1-7 行为级：真状态舱（与 LivingEntity 侧同舱），hasPotionEffect 可读回
        if (effect == null) {
            throw new IllegalArgumentException("Potion effect cannot be null");
        }
        org.bukkit.entity.LivingEntity.__NexusState.of(this).potionEffects.put(effect.getType(), effect);
        return true;
    }

    default boolean addPotionEffects(Collection<PotionEffect> effects) {
        BehaviorProbe.record("org.bukkit.entity.Player.addPotionEffects",
                "addPotionEffects(Collection)");
        if (effects == null) {
            throw new IllegalArgumentException("Effects cannot be null");
        }
        boolean all = true;
        for (PotionEffect effect : effects) {
            all &= addPotionEffect(effect);
        }
        return all;
    }

    default boolean hasPotionEffect(PotionEffectType type) {
        BehaviorProbe.record("org.bukkit.entity.Player.hasPotionEffect",
                "hasPotionEffect(PotionEffectType)");
        // R1-7 行为级：按类型查真状态舱（原恒 false 使 add→has 往返断裂）
        return type != null
                && org.bukkit.entity.LivingEntity.__NexusState.of(this).potionEffects.containsKey(type);
    }

    default void removePotionEffect(PotionEffectType type) {
        BehaviorProbe.record("org.bukkit.entity.Player.removePotionEffect",
                "removePotionEffect(PotionEffectType)");
        // R1-7 行为级：真移除（未命中 no-op，与真实 API 一致）
        if (type != null) {
            org.bukkit.entity.LivingEntity.__NexusState.of(this).potionEffects.remove(type);
        }
    }

    default <T extends Projectile> T launchProjectile(Class<T> projectile) {
        BehaviorProbe.record("org.bukkit.entity.Player.launchProjectile", "launchProjectile(Class)");
        return null;
    }

    default boolean hasDiscoveredRecipe(NamespacedKey recipe) {
        BehaviorProbe.record("org.bukkit.entity.Player.hasDiscoveredRecipe",
                "hasDiscoveredRecipe(NamespacedKey)");
        return false;
    }

    default void chat(String msg) {
        BehaviorProbe.record("org.bukkit.entity.Player.chat", "chat(String)");
    }

    default void closeInventory() {
        BehaviorProbe.record("org.bukkit.entity.Player.closeInventory", "closeInventory()");
    }

    default InventoryView openInventory(Inventory inventory) {
        BehaviorProbe.record("org.bukkit.entity.Player.openInventory", "openInventory(Inventory)");
        return null;
    }

    default InventoryView openWorkbench(Location location, boolean force) {
        BehaviorProbe.record("org.bukkit.entity.Player.openWorkbench",
                "openWorkbench(Location,boolean)");
        return null;
    }

    default Location getBedSpawnLocation() {
        BehaviorProbe.record("org.bukkit.entity.Player.getBedSpawnLocation",
                "getBedSpawnLocation()");
        return null;
    }

    default Location getPotentialBedLocation() {
        BehaviorProbe.record("org.bukkit.entity.Player.getPotentialBedLocation",
                "getPotentialBedLocation()");
        return null;
    }

    default void playSound(Location location, Sound sound, float volume, float pitch) {
        BehaviorProbe.record("org.bukkit.entity.Player.playSound",
                "playSound(Location,Sound,float,float)");
    }

    default void playSound(Location location, Sound sound, SoundCategory category,
                           float volume, float pitch) {
        BehaviorProbe.record("org.bukkit.entity.Player.playSound",
                "playSound(Location,Sound,SoundCategory,float,float)");
    }

    default void sendTitle(String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        BehaviorProbe.record("org.bukkit.entity.Player.sendTitle",
                "sendTitle(String,String,int,int,int)");
    }

    // ==================== R1-7：adventure 消息面（Paper 真实形态） ====================

    /**
     * action bar 消息（Paper adventure 面）。
     * 沙箱语义：隔离舱无客户端连接，消息静默丢弃（不抛异常——插件把"已发送"当成功继续流程）。
     *
     * @param message 消息组件
     */
    @Override
    default void sendActionBar(net.kyori.adventure.text.Component message) {
        BehaviorProbe.record("org.bukkit.entity.Player.sendActionBar",
                "sendActionBar(net.kyori.adventure.text.Component)");
        // 静默丢弃：无客户端会话（不伪造失败，避免插件中断消息流程）
    }

    /**
     * action bar 消息（ComponentLike 重载）。
     * 沙箱语义：转为 Component 后走同一条静默路径。
     *
     * @param message 消息组件（可为 Component/文本等 ComponentLike）
     */
    @Override
    default void sendActionBar(net.kyori.adventure.text.ComponentLike message) {
        BehaviorProbe.record("org.bukkit.entity.Player.sendActionBar",
                "sendActionBar(net.kyori.adventure.text.ComponentLike)");
        // null 按真实 adventure 语义抛 NPE（调用方能感知入参错误）
        if (message == null) {
            throw new NullPointerException("message");
        }
        sendActionBar(message.asComponent());
    }

    /**
     * 聊天消息（Component 重载）。
     * 沙箱语义：隔离舱无客户端会话，消息静默丢弃（与 sendActionBar 同构）。
     *
     * @param message 消息组件
     */
    @Override
    default void sendMessage(net.kyori.adventure.text.Component message) {
        BehaviorProbe.record("org.bukkit.entity.Player.sendMessage",
                "sendMessage(net.kyori.adventure.text.Component)");
        // 静默丢弃：无客户端会话（记录探针便于行为审计）
    }

    default void swingMainHand() {
        BehaviorProbe.record("org.bukkit.entity.Player.swingMainHand", "swingMainHand()");
    }

    default void swingOffHand() {
        BehaviorProbe.record("org.bukkit.entity.Player.swingOffHand", "swingOffHand()");
    }

    default Player.Spigot spigot() {
        BehaviorProbe.record("org.bukkit.entity.Player.spigot", "spigot()");
        return new Player.Spigot();
    }

    /** R7-12：真实 Bukkit 面——客户端语言标记（bukkit_gap_report.md §4-29，
     *  PlayerLocaleUtil 语言上下文解析）。 */
    default String getLocale() {
        BehaviorProbe.record("org.bukkit.entity.Player.getLocale", "getLocale()");
        // 隔离桩无客户端会话：Bukkit 默认语言标记
        return "en_us";
    }

    /** R7-12 回归新发现（LP PlayerLocaleUtil + multiverse 引用面）：真实
     *  Paper API——Locale 形客户端语言（与 getLocale() 字符串形并存）。 */
    default java.util.Locale locale() {
        BehaviorProbe.record("org.bukkit.entity.Player.locale", "locale()");
        return java.util.Locale.forLanguageTag(getLocale().replace('_', '-'));
    }

    /** R7-12 回归新发现（LP BukkitCommandListUpdater 引用面）：真实 Bukkit
     *  API——命令树重发（权限/命令变更后客户端刷新）。 */
    default void updateCommands() {
        BehaviorProbe.record("org.bukkit.entity.Player.updateCommands", "updateCommands()");
    }

    /** Spigot 扩展门面（R3-7：public 化 + bungeecord 组件消息面——SlimeFun 引用）。 */
    public class Spigot extends org.bukkit.command.CommandSender$Spigot {
        public void sendMessage(net.md_5.bungee.api.chat.BaseComponent... components) {
            BehaviorProbe.record("org.bukkit.entity.Player$Spigot.sendMessage",
                    "sendMessage(BaseComponent[])");
        }

        public void sendMessage(net.md_5.bungee.api.ChatMessageType position,
                                net.md_5.bungee.api.chat.BaseComponent... components) {
            BehaviorProbe.record("org.bukkit.entity.Player$Spigot.sendMessage",
                    "sendMessage(ChatMessageType,BaseComponent[])");
        }
    }
}
