package org.bukkit.entity;

import org.bukkit.attribute.AttributeInstance;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.ServerOperator;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.util.Vector;
import nexus.runtime.BehaviorProbe;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.plugin.Plugin;

/**
 * Entity（内核 Bukkit API 面）。
 *
 * R3-7：SlimeFun 重型面全量落位——getLocation/getWorld 收紧为真实返回类型
 * （Object→Location/World，跨包描述符契约）、自定义名/可见性真状态（嵌套登记表）、
 * metadata 真存储（Metadatable 契约：键→值列表，按插件删除）、teleport 族
 * （无宿主 false/失败 Future）、PDC 稳定容器。
 */
public interface Entity {

    org.bukkit.Location getLocation();

    org.bukkit.World getWorld();

    java.util.UUID getUniqueId();

    String getName();

    /** R3-7：per-entity 真状态舱（自定义名/可见性 + metadata 注册表）。 */
    final class __NexusEntityState {
        private static final java.util.Map<Entity, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            String customName;
            Boolean customNameVisible;
            final java.util.Map<String, java.util.List<MetadataValue>> metadata =
                    new java.util.LinkedHashMap<>();
        }

        static State of(Entity entity) {
            return STATES.computeIfAbsent(entity, e -> new State());
        }
    }

    default String getCustomName() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getCustomName", "getCustomName()");
        return __NexusEntityState.of(this).customName;
    }

    default void setCustomName(String name) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setCustomName", "setCustomName(String)");
        __NexusEntityState.of(this).customName = name;
    }

    default boolean isCustomNameVisible() {
        BehaviorProbe.record("org.bukkit.entity.Entity.isCustomNameVisible", "isCustomNameVisible()");
        Boolean v = __NexusEntityState.of(this).customNameVisible;
        return v != null && v.booleanValue();
    }

    default void setCustomNameVisible(boolean flag) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setCustomNameVisible",
                "setCustomNameVisible(boolean)");
        __NexusEntityState.of(this).customNameVisible = Boolean.valueOf(flag);
    }

    default org.bukkit.entity.EntityType getType() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getType", "getType()");
        return null;
    }

    default org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getPersistentDataContainer",
                "getPersistentDataContainer()");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this);
    }

    default boolean isValid() {
        BehaviorProbe.record("org.bukkit.entity.Entity.isValid", "isValid()");
        return false;
    }

    default void remove() {
        BehaviorProbe.record("org.bukkit.entity.Entity.remove", "remove()");
    }

    default void setVelocity(Vector velocity) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setVelocity", "setVelocity(Vector)");
    }

    default Vector getVelocity() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getVelocity", "getVelocity()");
        return new Vector(0, 0, 0);
    }

    default boolean teleport(org.bukkit.Location location) {
        BehaviorProbe.record("org.bukkit.entity.Entity.teleport", "teleport(Location)");
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        return false;
    }

    default boolean teleport(org.bukkit.Location location,
                             PlayerTeleportEvent.TeleportCause cause) {
        BehaviorProbe.record("org.bukkit.entity.Entity.teleport", "teleport(Location,TeleportCause)");
        return teleport(location);
    }

    default CompletableFuture<Boolean> teleportAsync(org.bukkit.Location location,
                                                    PlayerTeleportEvent.TeleportCause cause) {
        BehaviorProbe.record("org.bukkit.entity.Entity.teleportAsync",
                "teleportAsync(Location,TeleportCause)");
        return CompletableFuture.completedFuture(Boolean.valueOf(teleport(location, cause)));
    }

    default CompletableFuture<Boolean> teleportAsync(org.bukkit.Location location) {
        BehaviorProbe.record("org.bukkit.entity.Entity.teleportAsync", "teleportAsync(Location)");
        return teleportAsync(location, PlayerTeleportEvent.TeleportCause.UNKNOWN);
    }

    default Entity getVehicle() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getVehicle", "getVehicle()");
        return null;
    }

    default boolean addPassenger(Entity passenger) {
        BehaviorProbe.record("org.bukkit.entity.Entity.addPassenger", "addPassenger(Entity)");
        return false;
    }

    default boolean removePassenger(Entity passenger) {
        BehaviorProbe.record("org.bukkit.entity.Entity.removePassenger", "removePassenger(Entity)");
        return false;
    }

    default boolean setGravity(boolean gravity) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setGravity", "setGravity(boolean)");
        return false;
    }

    default boolean hasGravity() {
        BehaviorProbe.record("org.bukkit.entity.Entity.hasGravity", "hasGravity()");
        return false;
    }

    default void setInvulnerable(boolean flag) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setInvulnerable", "setInvulnerable(boolean)");
    }

    default void setSilent(boolean flag) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setSilent", "setSilent(boolean)");
    }

    default boolean isSilent() {
        BehaviorProbe.record("org.bukkit.entity.Entity.isSilent", "isSilent()");
        return false;
    }

    default boolean isDead() {
        BehaviorProbe.record("org.bukkit.entity.Entity.isDead", "isDead()");
        return false;
    }

    default boolean isInsideVehicle() {
        BehaviorProbe.record("org.bukkit.entity.Entity.isInsideVehicle", "isInsideVehicle()");
        return false;
    }

    default int getEntityId() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getEntityId", "getEntityId()");
        return 0;
    }

    /** Metadatable 契约：键→值列表真存储。 */
    default void setMetadata(String metadataKey, MetadataValue newMetadataValue) {
        BehaviorProbe.record("org.bukkit.entity.Entity.setMetadata",
                "setMetadata(String,MetadataValue)");
        if (metadataKey == null || newMetadataValue == null) {
            throw new IllegalArgumentException("metadata key/value cannot be null");
        }
        __NexusEntityState.of(this).metadata
                .computeIfAbsent(metadataKey, k -> new java.util.ArrayList<>())
                .add(newMetadataValue);
    }

    default List<MetadataValue> getMetadata(String metadataKey) {
        BehaviorProbe.record("org.bukkit.entity.Entity.getMetadata", "getMetadata(String)");
        java.util.List<MetadataValue> values =
                __NexusEntityState.of(this).metadata.get(metadataKey);
        return values == null ? Collections.<MetadataValue>emptyList()
                : Collections.unmodifiableList(values);
    }

    default boolean hasMetadata(String metadataKey) {
        BehaviorProbe.record("org.bukkit.entity.Entity.hasMetadata", "hasMetadata(String)");
        java.util.List<MetadataValue> values =
                __NexusEntityState.of(this).metadata.get(metadataKey);
        return values != null && !values.isEmpty();
    }

    default void removeMetadata(String metadataKey, Plugin owningPlugin) {
        BehaviorProbe.record("org.bukkit.entity.Entity.removeMetadata",
                "removeMetadata(String,Plugin)");
        java.util.List<MetadataValue> values =
                __NexusEntityState.of(this).metadata.get(metadataKey);
        if (values != null) {
            values.removeIf(v -> v != null && v.getOwningPlugin() == owningPlugin);
            if (values.isEmpty()) {
                __NexusEntityState.of(this).metadata.remove(metadataKey);
            }
        }
    }

    /** R7-12：Folia 面（真实 API 为 @ApiStatus.Experimental，按引用证据定形）——
     *  实体专属调度器（bukkit_gap_report.md §4-23，FoliaSchedulerAdapter；
     *  EntityScheduler 目标接口已在树）。 */
    default io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        BehaviorProbe.record("org.bukkit.entity.Entity.getScheduler", "getScheduler()");
        // 接口全 default 成员：匿名承载（无实体调度状态面）
        return new io.papermc.paper.threadedregions.scheduler.EntityScheduler() {
        };
    }
}
