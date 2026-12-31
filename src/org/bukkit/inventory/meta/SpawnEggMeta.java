// T3-E 行为化深化：extends ItemMeta；spawnedType 真实存取（原已状态化，补继承与留痕）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class SpawnEggMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.entity.EntityType __nexus_spawnedType;

    public org.bukkit.entity.EntityType getSpawnedType() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SpawnEggMeta.getSpawnedType", "getSpawnedType()");
        return __nexus_spawnedType;
    }

    public void setSpawnedType(org.bukkit.entity.EntityType p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SpawnEggMeta.setSpawnedType", "setSpawnedType(org.bukkit.entity.EntityType)");
        __nexus_spawnedType = p0;
    }
}
