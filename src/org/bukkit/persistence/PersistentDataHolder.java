package org.bukkit.persistence;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.persistence.PersistentDataHolder（R2-7 行为化：原默认实现假返 null）。
 *
 * 真实语义：每持有者一个稳定容器（首次获取创建，此后恒同一实例——
 * set 后 get 可见的先决条件）。默认实现经标准引擎
 * CraftPersistentDataContainer.holderContainer(this)（identity 弱引用登记，
 * 持有者回收即登记失效）。
 */
public interface PersistentDataHolder {

    default PersistentDataContainer getPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataHolder.getPersistentDataContainer",
                "getPersistentDataContainer()");
        return org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer
                .holderContainer(this);
    }
}
