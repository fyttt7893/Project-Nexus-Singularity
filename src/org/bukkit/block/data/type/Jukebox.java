// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.block.data.type.Jukebox
// 引用面：CoreProtect-CE（类级引用——唱片机判定）。
package org.bukkit.block.data.type;

import nexus.runtime.BehaviorProbe;

/**
 * 唱片机方块数据。真实 API：Jukebox extends Directional——播放态为自有面。
 */
public class Jukebox extends org.bukkit.block.data.BlockData {
    private boolean __nexus_playing;
    private org.bukkit.block.BlockFace __nexus_facing;

    public boolean isPlaying() {
        BehaviorProbe.record("org.bukkit.block.data.type.Jukebox.isPlaying", "isPlaying()");
        return __nexus_playing;
    }

    public org.bukkit.block.BlockFace getFacing() {
        BehaviorProbe.record("org.bukkit.block.data.type.Jukebox.getFacing", "getFacing()");
        return __nexus_facing;
    }

    public void setFacing(org.bukkit.block.BlockFace p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.Jukebox.setFacing",
                "setFacing(BlockFace)");
        __nexus_facing = p0;
    }
}
