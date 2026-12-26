package net.minecraft.server;

/**
 * drop-in fixture 的原版替换类（模拟远古文件替换 mod 的行为）：
 * 直接占用 net/minecraft/server/MinecraftServer 类槽位。
 * NexusLoader drop-in 沙箱必须拒绝在舱内 define 本类（重定向宿主原版）。
 */
public class MinecraftServer {

    public String patchMarker() {
        return "DROP-IN-PATCHED-FAKE";
    }
}
