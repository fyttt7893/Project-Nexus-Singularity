package org.bukkit.craftbukkit.persistence;

import nexus.runtime.BehaviorProbe;

import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * CraftPersistentDataAdapterContext：真实 Bukkit 同构面——新容器的工厂上下文。
 */
public class CraftPersistentDataAdapterContext implements PersistentDataAdapterContext {

    public CraftPersistentDataAdapterContext() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataAdapterContext.<init>",
                "<init>()");
    }

    @Override
    public PersistentDataContainer newPersistentDataContainerInstance() {
        BehaviorProbe.record(
                "org.bukkit.craftbukkit.persistence.CraftPersistentDataAdapterContext.newPersistentDataContainerInstance",
                "newPersistentDataContainerInstance()");
        return new CraftPersistentDataContainer();
    }
}
