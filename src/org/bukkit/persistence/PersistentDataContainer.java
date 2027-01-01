package org.bukkit.persistence;

import nexus.runtime.BehaviorProbe;

import org.bukkit.NamespacedKey;

/**
 * org.bukkit.persistence.PersistentDataContainer（R2-7 行为化重写，原生成面 9 默认方法全
 * null/0 假返回 + readFromBytes 空壳）。
 *
 * 持久化容器真实语义（NamespacedKey 键）：
 *   - 接口默认实现经标准引擎 CraftPersistentDataContainer.holderContainer(this) 取得
 *     本实例的稳定后备容器（identity 弱引用登记——同一实例 set 后 get 可见）；
 *   - 全参数校验：null 参数/类型不匹配 → IllegalArgumentException（项目门禁零容忍 UOE/静默）；
 *   - 类型化存取（get 的类型不匹配 = 查找失败 null，真实 NBT 读取同构）。
 *
 * 标准实现（真状态载体）：org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer。
 * 泛型签名（&lt;T, Z&gt;，T = NBT 原始层，Z = 插件友好层）与真实 Bukkit 一致（原始层/友好层经
 * PersistentDataType.getPrimitiveType/getComplexType 暴露）。
 */
public interface PersistentDataContainer {

    default <T, Z> Z get(NamespacedKey key, PersistentDataType<T, Z> type) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.get",
                "get(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).get(key, type);
    }

    default <T, Z> Z getOrDefault(NamespacedKey key, PersistentDataType<T, Z> type, Z def) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getOrDefault",
                "getOrDefault(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).getOrDefault(key, type, def);
    }

    default java.util.Set<NamespacedKey> getKeys() {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getKeys", "getKeys()");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).getKeys();
    }

    default boolean has(NamespacedKey key) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has",
                "has(org.bukkit.NamespacedKey)");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).has(key);
    }

    default boolean has(NamespacedKey key, PersistentDataType<?, ?> type) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has",
                "has(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).has(key, type);
    }

    default boolean isEmpty() {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.isEmpty", "isEmpty()");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).isEmpty();
    }

    default void readFromBytes(byte[] bytes) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.readFromBytes",
                "readFromBytes(byte[])");
        org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).readFromBytes(bytes);
    }

    default void remove(NamespacedKey key) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.remove",
                "remove(org.bukkit.NamespacedKey)");
        org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).remove(key);
    }

    default <T, Z> void set(NamespacedKey key, PersistentDataType<T, Z> type, Z value) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.set",
                "set(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
        org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).set(key, type, value);
    }

    /** 序列化为字节（Paper 面；readFromBytes 往返）。 */
    default byte[] writeToBytes() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer.writeToBytes",
                "writeToBytes()");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this).writeToBytes();
    }
}
