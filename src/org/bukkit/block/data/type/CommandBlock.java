// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.bukkit.block.data.type.CommandBlock
// 引用面：CoreProtect-CE（类级引用——命令方块判定）。
package org.bukkit.block.data.type;

import nexus.runtime.BehaviorProbe;

/**
 * 命令方块数据。真实 API：CommandBlock extends Directional——指令与条件态为自有面。
 */
public class CommandBlock extends org.bukkit.block.data.BlockData {
    private java.lang.String __nexus_command;
    private boolean __nexus_conditional;
    private org.bukkit.block.BlockFace __nexus_facing;

    public java.lang.String getCommand() {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.getCommand", "getCommand()");
        return __nexus_command;
    }

    public void setCommand(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.setCommand",
                "setCommand(String)");
        __nexus_command = p0;
    }

    /** 是否条件模式（真实语义：条件满足才执行后续指令，默认非条件）。 */
    public boolean isConditional() {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.isConditional",
                "isConditional()");
        return __nexus_conditional;
    }

    public void setConditional(boolean p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.setConditional",
                "setConditional(boolean)");
        __nexus_conditional = p0;
    }

    public org.bukkit.block.BlockFace getFacing() {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.getFacing", "getFacing()");
        return __nexus_facing;
    }

    public void setFacing(org.bukkit.block.BlockFace p0) {
        BehaviorProbe.record("org.bukkit.block.data.type.CommandBlock.setFacing",
                "setFacing(BlockFace)");
        __nexus_facing = p0;
    }
}
