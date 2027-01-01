package org.bukkit.persistence;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.persistence.PersistentDataAdapterContext（R2-7 行为化：原空接口）。
 *
 * 真实语义：标签类型转换时新容器的工厂上下文（嵌套容器创建路径）。
 */
public interface PersistentDataAdapterContext {

    default PersistentDataContainer newPersistentDataContainerInstance() {
        BehaviorProbe.record(
                "org.bukkit.persistence.PersistentDataAdapterContext.newPersistentDataContainerInstance",
                "newPersistentDataContainerInstance()");
        return new org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer();
    }
}
