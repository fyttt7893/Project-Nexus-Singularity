// R6-12 继承链归一重做（SA-5.5 回滚后）：真实 Bukkit API 形态定形。
// 真实 API：interface LivingEntity extends Entity, Damageable。
// javap 证据（lib 池 InterfaceMethodref · LivingEntity 面）：damage/getEquipment/
// getEyeLocation/getKiller/addPotionEffect/hasPotionEffect/removePotionEffect/
// getCanPickupItems/setCanPickupItems/isCollidable/isLeashed/getHealth/setHealth/
// getRemoveWhenFarAway/setRemoveWhenFarAway/getAttribute/getLastDamageCause/
// getNearbyEntities/hasGravity + Entity 公共面（getLocation/getWorld/getUniqueId/
// getName/getType/isValid/isDead/setVelocity/metadata 族）。
// 零证据成员（getDisplayName/isOnline/hasPermission/sendMessage 族/getServer/isOp）
// 为历史生成版 implements Player 伪面——按真实层次剔除：hasPermission 归
// Permissible 链一处声明（经 Player extends CommandSender），本类不再携带。
// 状态舱：LivingEntity.__NexusState（本类自持，default 方法内 this 经本类舱取）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 生物实体契约（真实 Bukkit API：org.bukkit.entity.LivingEntity extends Entity, Damageable）。
 * R6-12：class→interface 归一；per-instance 真状态（生命值/药水/拾取/远离移除/可碰撞）
 * 迁入嵌套状态舱 __NexusState（WeakHashMap 登记，实例回收即释放）。
 */
public interface LivingEntity extends org.bukkit.entity.Entity, org.bukkit.entity.Damageable {

    /** R6-12：本类自持状态舱（杜绝跨类引用）。 */
    final class __NexusState {
        private static final java.util.Map<LivingEntity, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            double health = 20.0d;
            final java.util.Map<org.bukkit.potion.PotionEffectType,
                    org.bukkit.potion.PotionEffect> potionEffects = new java.util.LinkedHashMap<>();
            boolean canPickupItems;
            boolean removeWhenFarAway;
            boolean collidable;
            final java.util.List<Object> items = new java.util.ArrayList<>();
            org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer pdc;
        }

        static State of(LivingEntity entity) {
            return STATES.computeIfAbsent(entity, e -> new State());
        }
    }

    default double getHealth() {
        return __NexusState.of(this).health;
    }

    default void setHealth(double health) {
        if (health < 0.0d) {
            throw new IllegalArgumentException("Health must be greater than or equal to 0");
        }
        __NexusState.of(this).health = health;
    }

    default void damage(double amount) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.damage", "damage(double)");
        if (amount < 0.0d) {
            throw new IllegalArgumentException("Damage amount must be non-negative");
        }
        __NexusState.State s = __NexusState.of(this);
        s.health = Math.max(0.0d, s.health - amount);
    }

    default boolean addPotionEffect(org.bukkit.potion.PotionEffect effect) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.addPotionEffect",
                "addPotionEffect(org.bukkit.potion.PotionEffect)");
        if (effect == null) {
            throw new IllegalArgumentException("Potion effect cannot be null");
        }
        __NexusState.of(this).potionEffects.put(effect.getType(), effect);
        return true;
    }

    default boolean hasPotionEffect(org.bukkit.potion.PotionEffectType type) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.hasPotionEffect",
                "hasPotionEffect(org.bukkit.potion.PotionEffectType)");
        return type != null && __NexusState.of(this).potionEffects.containsKey(type);
    }

    default void removePotionEffect(org.bukkit.potion.PotionEffectType type) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.removePotionEffect",
                "removePotionEffect(org.bukkit.potion.PotionEffectType)");
        if (type != null) {
            __NexusState.of(this).potionEffects.remove(type);
        }
    }

    /**
     * 当前生效的药水效果（真实 Bukkit 面：LivingEntity#getActivePotionEffects）。
     * 沙箱语义：返回状态舱内真实效果的只读快照（addPotionEffect 后即可见）；
     * 树内原缺失该方法，EssentialsX/MythicMobs/mcMMO 调用即 NSME。
     *
     * @return 效果集合（永不 null）
     */
    default java.util.Collection<org.bukkit.potion.PotionEffect> getActivePotionEffects() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getActivePotionEffects",
                "getActivePotionEffects()");
        // 只读快照：状态舱内真实效果（无效果时为空集合，永不 null）
        return java.util.Collections.unmodifiableCollection(
                new java.util.ArrayList<>(__NexusState.of(this).potionEffects.values()));
    }

    default org.bukkit.attribute.AttributeInstance getAttribute(
            org.bukkit.attribute.Attribute attribute) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getAttribute",
                "getAttribute(org.bukkit.attribute.Attribute)");
        // R1-7 行为级：状态舱派发（真实基值 + 修饰器表，同实体同属性恒同一实例）
        return org.bukkit.attribute.AttributeInstance.Holder.of(this, attribute);
    }

    default org.bukkit.inventory.EntityEquipment getEquipment() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getEquipment", "getEquipment()");
        return null;
    }

    default org.bukkit.Location getEyeLocation() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getEyeLocation", "getEyeLocation()");
        org.bukkit.Location loc = getLocation();
        return loc == null ? null : loc.clone().add(0.0d, 1.62d, 0.0d);
    }

    default org.bukkit.entity.Player getKiller() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getKiller", "getKiller()");
        return null;
    }

    default java.util.List<org.bukkit.entity.Entity> getNearbyEntities(double x, double y, double z) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getNearbyEntities",
                "getNearbyEntities(double,double,double)");
        return java.util.Collections.emptyList();
    }

    default org.bukkit.util.BoundingBox getBoundingBox() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getBoundingBox", "getBoundingBox()");
        return null;
    }

    default boolean getCanPickupItems() {
        return __NexusState.of(this).canPickupItems;
    }

    default int getEntityId() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getEntityId", "getEntityId()");
        return 0;
    }

    default double getHeight() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getHeight", "getHeight()");
        return 0.0d;
    }

    default org.bukkit.event.entity.EntityDamageEvent getLastDamageCause() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getLastDamageCause",
                "getLastDamageCause()");
        return null;
    }

    default org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getPersistentDataContainer",
                "getPersistentDataContainer()");
        LivingEntity.__NexusState.State s = __NexusState.of(this);
        if (s.pdc == null) {
            s.pdc = new org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer();
        }
        return s.pdc;
    }

    default boolean getRemoveWhenFarAway() {
        return __NexusState.of(this).removeWhenFarAway;
    }

    default org.bukkit.entity.EntityType getType() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getType", "getType()");
        return null;
    }

    default boolean hasGravity() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.hasGravity", "hasGravity()");
        return false;
    }

    default boolean isCollidable() {
        return __NexusState.of(this).collidable;
    }

    default boolean isDead() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.isDead", "isDead()");
        return false;
    }

    default boolean isInvisible() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.isInvisible", "isInvisible()");
        return false;
    }

    default boolean isLeashed() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.isLeashed", "isLeashed()");
        return false;
    }

    default boolean isValid() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.isValid", "isValid()");
        return false;
    }

    default void setAI(boolean ai) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setAI", "setAI(boolean)");
    }

    default void setAbsorptionAmount(double amount) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setAbsorptionAmount",
                "setAbsorptionAmount(double)");
    }

    default void setCanPickupItems(boolean pickupItems) {
        __NexusState.of(this).canPickupItems = pickupItems;
    }

    default void setCollidable(boolean collidable) {
        __NexusState.of(this).collidable = collidable;
    }

    default void setGliding(boolean gliding) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setGliding", "setGliding(boolean)");
    }

    default void setMaximumAir(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setMaximumAir",
                "setMaximumAir(int)");
    }

    default void setNoDamageTicks(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setNoDamageTicks",
                "setNoDamageTicks(int)");
    }

    default void setRemoveWhenFarAway(boolean removeWhenFarAway) {
        __NexusState.of(this).removeWhenFarAway = removeWhenFarAway;
    }

    default void setSwimming(boolean swimming) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setSwimming", "setSwimming(boolean)");
    }

    default void setVelocity(org.bukkit.util.Vector velocity) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setVelocity",
                "setVelocity(org.bukkit.util.Vector)");
    }

    default boolean isInsideVehicle() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.isInsideVehicle",
                "isInsideVehicle()");
        return false;
    }

    default boolean eject() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.eject", "eject()");
        return false;
    }

    default double getX() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getX", "getX()");
        return 0.0d;
    }

    default double getY() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getY", "getY()");
        return 0.0d;
    }

    default double getZ() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getZ", "getZ()");
        return 0.0d;
    }

    default io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getScheduler", "getScheduler()");
        return null;
    }

    default void setFallDistance(float distance) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setFallDistance",
                "setFallDistance(float)");
    }

    default boolean removePassenger(org.bukkit.entity.Entity passenger) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.removePassenger",
                "removePassenger(org.bukkit.entity.Entity)");
        return __NexusState.of(this).items.remove((Object) passenger);
    }

    default void setFireTicks(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.setFireTicks",
                "setFireTicks(int)");
    }

    default org.bukkit.entity.Entity getVehicle() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getVehicle", "getVehicle()");
        return null;
    }

    default org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getLocation", "getLocation()");
        return null;
    }

    default org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.entity.LivingEntity.getWorld", "getWorld()");
        return null;
    }
}
