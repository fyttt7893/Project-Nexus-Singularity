// R6-12 继承链归一重做（SA-5.5 回滚后）：真实 Bukkit API 形态定形。
// 真实 API：interface HumanEntity extends LivingEntity, AnimalTamer, InventoryHolder。
// javap 证据（lib 池 InterfaceMethodref · HumanEntity 面）：getInventory()→PlayerInventory ×3、
// getUniqueId ×2、closeInventory ×1、getEnderChest ×1、getLocation ×1、getName ×1、
// getTargetBlockExact(int) ×1——closeInventory/getEnderChest 历史藏在 Player 伪面，
// 本轮按真实层次上收到 HumanEntity（Player 侧同名覆盖不受影响）。
// 冲突消解：hasPermission 等权限面单点声明归 Permissible 链（Player extends
// CommandSender→Permissible）；本类超型不含 Permissible，且不再重复默认声明
// getUniqueId/getName（防 unrelated defaults——SA-5.5 41 错根因①）。
// 状态舱：HumanEntity.__NexusState（本类自持——根因③：历史版引用 Player.__NexusState
// 跨类舱已杜绝）。
package org.bukkit.entity;

import nexus.runtime.BehaviorProbe;

/**
 * 人类实体契约（真实 Bukkit API：org.bukkit.entity.HumanEntity extends LivingEntity,
 * AnimalTamer, InventoryHolder）。
 * R6-12：class→interface 归一；真状态（背包/末影箱/乘客表/持久化容器）迁入本类
 * 嵌套状态舱 __NexusState（WeakHashMap 登记，实例回收即释放）。
 */
public interface HumanEntity extends org.bukkit.entity.LivingEntity,
        org.bukkit.entity.AnimalTamer, org.bukkit.inventory.InventoryHolder {

    /** R6-12：本类自持状态舱（每实例稳定；default 方法内 this 经本类舱取）。 */
    final class __NexusState {
        private static final java.util.Map<HumanEntity, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            org.bukkit.inventory.PlayerInventory inventory;
            org.bukkit.inventory.Inventory enderChest;
            final java.util.List<Object> items = new java.util.ArrayList<>();
            org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer pdc;
        }

        static State of(HumanEntity human) {
            return STATES.computeIfAbsent(human, h -> new State());
        }
    }

    /** 每人类实体真背包（InventoryHolder 契约；PlayerInventory 协变收窄）。 */
    default org.bukkit.inventory.PlayerInventory getInventory() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getInventory", "getInventory()");
        HumanEntity.__NexusState.State s = HumanEntity.__NexusState.of(this);
        if (s.inventory == null) {
            s.inventory = new org.bukkit.inventory.PlayerInventory() {
            };
        }
        return s.inventory;
    }

    /** 每人类实体真末影箱（R6-12 按池内证据从 Player 伪面上收；槽位真存储见 Inventory）。 */
    default org.bukkit.inventory.Inventory getEnderChest() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getEnderChest", "getEnderChest()");
        HumanEntity.__NexusState.State s = HumanEntity.__NexusState.of(this);
        if (s.enderChest == null) {
            s.enderChest = new org.bukkit.inventory.Inventory() {
            };
        }
        return s.enderChest;
    }

    default void closeInventory() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.closeInventory", "closeInventory()");
    }

    default org.bukkit.block.Block getTargetBlockExact(int maxDistance) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getTargetBlockExact",
                "getTargetBlockExact(int)");
        return null;
    }

    default org.bukkit.inventory.ItemStack getItemOnCursor() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getItemOnCursor",
                "getItemOnCursor()");
        return null;
    }

    default boolean setWindowProperty(org.bukkit.inventory.InventoryView$Property prop,
                                      int value) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.setWindowProperty",
                "setWindowProperty(org.bukkit.inventory.InventoryView$Property,int)");
        return false;
    }

    default boolean isInsideVehicle() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.isInsideVehicle",
                "isInsideVehicle()");
        return false;
    }

    default int getEntityId() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getEntityId", "getEntityId()");
        return 0;
    }

    default void sendActionBar(net.kyori.adventure.text.Component message) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.sendActionBar",
                "sendActionBar(net.kyori.adventure.text.Component)");
    }

    default boolean isValid() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.isValid", "isValid()");
        return false;
    }

    default double getX() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getX", "getX()");
        return 0.0d;
    }

    default double getY() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getY", "getY()");
        return 0.0d;
    }

    default double getZ() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getZ", "getZ()");
        return 0.0d;
    }

    default org.bukkit.util.BoundingBox getBoundingBox() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getBoundingBox",
                "getBoundingBox()");
        return null;
    }

    default void setFallDistance(float distance) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.setFallDistance",
                "setFallDistance(float)");
    }

    default void setFireTicks(int ticks) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.setFireTicks",
                "setFireTicks(int)");
    }

    default org.bukkit.entity.Entity getVehicle() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getVehicle", "getVehicle()");
        return null;
    }

    default void setVelocity(org.bukkit.util.Vector velocity) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.setVelocity",
                "setVelocity(org.bukkit.util.Vector)");
    }

    default boolean isDead() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.isDead", "isDead()");
        return false;
    }

    default boolean eject() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.eject", "eject()");
        return false;
    }

    /** 真实持久化容器（每实例稳定，NamespacedKey 键；经本类状态舱取）。 */
    default org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getPersistentDataContainer",
                "getPersistentDataContainer()");
        HumanEntity.__NexusState.State s = HumanEntity.__NexusState.of(this);
        if (s.pdc == null) {
            s.pdc = new org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer();
        }
        return s.pdc;
    }

    default boolean removePassenger(org.bukkit.entity.Entity passenger) {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.removePassenger",
                "removePassenger(org.bukkit.entity.Entity)");
        return HumanEntity.__NexusState.of(this).items.remove((Object) passenger);
    }

    default org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getLocation", "getLocation()");
        return null;
    }

    default org.bukkit.World getWorld() {
        BehaviorProbe.record("org.bukkit.entity.HumanEntity.getWorld", "getWorld()");
        return null;
    }
}
