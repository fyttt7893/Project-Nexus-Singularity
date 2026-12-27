package net.minecraft.client.multiplayer;

/**
 * ClientLevel（内核桥接面，最后手段兜底）：客户端世界类。
 *
 * dedicated 宿主上不存在本类（client jar 专属）——但重型 mod（Mekanism 等）
 * 的类签名/字段/instanceof 引用它，链接期需要类存在（v4 轮真实 NCDFE：
 * Mekanism-1.21.1 在 dedicated 宿主 Class.forName 阶段 NCDFE ClientLevel）。
 * 解析顺序保证：客户端 harness（真实 client.jar 类路径）时宿主类优先，
 * 本桥仅在 dedicated 宿主兜底（不透明零行为）。
 */
public class ClientLevel extends net.minecraft.world.level.Level {

    private Object marker;

    public Object getMarker() {
        return marker;
    }
}
