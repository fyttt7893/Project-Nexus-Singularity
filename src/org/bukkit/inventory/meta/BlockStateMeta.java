// T3-E 行为化深化：extends ItemMeta；blockState 真实存取 + hasBlockState 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BlockStateMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.block.BlockState __nexus_blockState;

    public void addItemFlags(org.bukkit.inventory.ItemFlag[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BlockStateMeta.addItemFlags", "addItemFlags(org.bukkit.inventory.ItemFlag[])");
        super.addItemFlags(p0);
    }

    public org.bukkit.block.BlockState getBlockState() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BlockStateMeta.getBlockState", "getBlockState()");
        return __nexus_blockState;
    }

    public boolean hasBlockState() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BlockStateMeta.hasBlockState", "hasBlockState()");
        return __nexus_blockState != null;
    }

    public void setBlockState(org.bukkit.block.BlockState p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BlockStateMeta.setBlockState", "setBlockState(org.bukkit.block.BlockState)");
        __nexus_blockState = p0;
    }

    public void setDisplayName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BlockStateMeta.setDisplayName", "setDisplayName(java.lang.String)");
        super.setDisplayName(p0);
    }
}
