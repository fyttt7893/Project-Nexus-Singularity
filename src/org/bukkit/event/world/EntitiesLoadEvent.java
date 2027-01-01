// V9.5：CoreProtect 块组监听真实引用（缺失导致 NoClassDefFoundError）
package org.bukkit.event.world;

import java.util.List;

import nexus.runtime.BehaviorProbe;

public class EntitiesLoadEvent extends ChunkLoadEvent {

    public List<org.bukkit.entity.Entity> getEntities() {
        BehaviorProbe.record("org.bukkit.event.world.EntitiesLoadEvent.getEntities", "getEntities()");
        return new java.util.ArrayList<>();
    }
}
